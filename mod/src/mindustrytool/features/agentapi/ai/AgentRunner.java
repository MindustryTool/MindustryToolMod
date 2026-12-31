package mindustrytool.features.agentapi.ai;

import arc.Core;
import arc.util.Nullable;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.List;
import mindustrytool.features.agentapi.server.AgentApiJson;
import solim.reactive.Readable;
import solim.reactive.Signal;

public final class AgentRunner {

    public static final int MAX_STEPS = 20;
    private static final int MAIN_MAX_TOKENS = 8192;
    private static final int SUMMARY_MAX_TOKENS = 1024;
    private static final double MAIN_TEMPERATURE = 0.2;
    private static final double SUMMARY_TEMPERATURE = 0.1;

    private final AiSessionStore store;
    private final AgentInProcessClient tools;
    private final AiProxyClient proxy;

    private final Signal<List<AiChatMessage>> messages = Signal.of(new ArrayList<>());
    private final Signal<String> summary = Signal.of("");
    private final Signal<Boolean> running = Signal.of(false);
    private final Signal<Integer> currentStep = Signal.of(0);
    private final Signal<String> status = Signal.of("");
    private final Signal<String> lastError = Signal.of("");

    private volatile boolean cancelled;
    private volatile boolean visionDisabledForTurn;
    private @Nullable Thread worker;

    public AgentRunner(AiSessionStore store, AgentInProcessClient tools, AiProxyClient proxy) {
        this.store = store;
        this.tools = tools;
        this.proxy = proxy;
        this.store.load();
        syncFromStore();
    }

    public Readable<List<AiChatMessage>> messages() {
        return messages;
    }

    public Readable<String> summary() {
        return summary;
    }

    public Readable<Boolean> running() {
        return running;
    }

    public Readable<Integer> currentStep() {
        return currentStep;
    }

    public Readable<String> status() {
        return status;
    }

    public Readable<String> lastError() {
        return lastError;
    }

    public void send(String prompt) {
        String trimmed = prompt != null ? prompt.trim() : "";
        if (trimmed.isEmpty() || Boolean.TRUE.equals(running.peek())) {
            return;
        }
        store.removeTrailingErrors();
        store.addMessage(AiChatMessage.user(store.nextId(), trimmed));
        store.save();
        syncFromStore();
        startLoop();
    }

    public void retryLast() {
        if (Boolean.TRUE.equals(running.peek())) {
            return;
        }
        store.removeTrailingErrors();
        List<AiChatMessage> snap = store.snapshot();
        if (snap.isEmpty()) {
            return;
        }
        store.save();
        syncFromStore();
        startLoop();
    }

    public void stop() {
        cancelled = true;
        setStatus("stopped");
    }

    public void clearSession() {
        cancelled = true;
        store.clear();
        postUi(() -> {
            messages.set(new ArrayList<>());
            summary.set("");
            lastError.set("");
            currentStep.set(0);
            status.set("");
        });
    }

    public void awaitIdleForTest() throws InterruptedException {
        Thread active = worker;
        if (active != null) {
            active.join(10_000L);
        }
    }

    private void startLoop() {
        cancelled = false;
        visionDisabledForTurn = false;
        postUi(() -> {
            running.set(true);
            currentStep.set(0);
            lastError.set("");
            status.set("thinking");
        });
        Thread thread = new Thread(this::runLoop, "AgentAiRunner");
        thread.setDaemon(true);
        worker = thread;
        thread.start();
    }

    private void runLoop() {
        try {
            ArrayNode toolSchemas = AgentInProcessClient.toolSchemas();
            for (int step = 1; step <= MAX_STEPS; step++) {
                if (cancelled) {
                    setStatus("stopped");
                    return;
                }
                final int stepNumber = step;
                postUi(() -> {
                    currentStep.set(stepNumber);
                    status.set("thinking");
                });

                maybeSummarize();
                if (cancelled) {
                    setStatus("stopped");
                    return;
                }

                AiProxyClient.ProxyResponse response = callWithVisionFallback(toolSchemas);
                if (cancelled) {
                    setStatus("stopped");
                    return;
                }

                String replyText = response.content != null ? response.content.trim() : "";
                List<AiChatMessage.ToolCall> toolCalls = response.toolCalls;
                if (!replyText.isEmpty() || !toolCalls.isEmpty()) {
                    store.addMessage(AiChatMessage.assistant(store.nextId(), replyText, toolCalls));
                    store.save();
                    syncFromStore();
                }

                if (toolCalls.isEmpty()) {
                    setStatus("idle");
                    return;
                }

                List<AiChatMessage> pendingImages = new ArrayList<>();
                for (AiChatMessage.ToolCall call : toolCalls) {
                    if (cancelled) {
                        setStatus("stopped");
                        return;
                    }
                    postUi(() -> status.set("tool:" + call.name));
                    AgentInProcessClient.ToolOutcome outcome = tools.executeTool(call.name, call.argumentsJson);
                    store.addMessage(AiChatMessage.tool(
                            store.nextId(), call.id, call.name, call.argumentsJson, outcome.jsonText,
                            outcome.imageMeta));
                    if (outcome.imageDataUrl != null && !visionDisabledForTurn) {
                        pendingImages.add(AiChatMessage.userImage(
                                store.nextId(),
                                "Screenshot captured by " + call.name + " (" + outcome.imageMeta + ").",
                                outcome.imageMeta != null ? outcome.imageMeta : "PNG image",
                                outcome.imageDataUrl));
                    }
                    store.save();
                    syncFromStore();
                }

                for (AiChatMessage imageMsg : pendingImages) {
                    store.addMessage(imageMsg);
                }
                if (!pendingImages.isEmpty()) {
                    store.save();
                    syncFromStore();
                }
            }
            String limitMessage = "Reached max step limit (" + MAX_STEPS + "). Send a follow-up to continue.";
            store.addMessage(AiChatMessage.error(store.nextId(), limitMessage));
            store.save();
            syncFromStore();
            postUi(() -> {
                lastError.set(limitMessage);
                status.set("error");
            });
        } catch (AiProxyClient.ProxyException e) {
            if (cancelled) {
                setStatus("stopped");
                return;
            }
            String message = e.getMessage() != null ? e.getMessage() : "AI request failed";
            store.addMessage(AiChatMessage.error(store.nextId(), message));
            store.save();
            syncFromStore();
            postUi(() -> {
                lastError.set(message);
                status.set("error");
            });
        } catch (Throwable t) {
            if (cancelled) {
                setStatus("stopped");
                return;
            }
            String message = t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
            store.addMessage(AiChatMessage.error(store.nextId(), message));
            store.save();
            syncFromStore();
            postUi(() -> {
                lastError.set(message);
                status.set("error");
            });
        } finally {
            postUi(() -> running.set(false));
        }
    }

    private AiProxyClient.ProxyResponse callWithVisionFallback(ArrayNode toolSchemas)
            throws AiProxyClient.ProxyException {
        boolean includeImages = !visionDisabledForTurn;
        ArrayNode requestMessages = buildRequestMessages(includeImages);
        try {
            return proxy.complete(requestMessages, toolSchemas, MAIN_MAX_TOKENS, MAIN_TEMPERATURE);
        } catch (AiProxyClient.ProxyException e) {
            if (includeImages && hasAttachedImages() && e.isVisionUnsupported()) {
                visionDisabledForTurn = true;
                ArrayNode fallbackMessages = buildRequestMessages(false);
                return proxy.complete(fallbackMessages, toolSchemas, MAIN_MAX_TOKENS, MAIN_TEMPERATURE);
            }
            throw e;
        }
    }

    private boolean hasAttachedImages() {
        for (AiChatMessage msg : store.snapshot()) {
            if (msg.imageDataUrl != null) {
                return true;
            }
        }
        return false;
    }

    private void maybeSummarize() {
        if (!store.needsSummarization()) {
            return;
        }
        int cut = store.summarizeCutIndex();
        if (cut <= 0) {
            return;
        }
        postUi(() -> status.set("summarizing"));
        List<AiChatMessage> snap = store.snapshot();
        StringBuilder transcript = new StringBuilder();
        String existing = store.summary();
        if (!existing.isEmpty()) {
            transcript.append("Previous summary:\n").append(existing).append("\n\n");
        }
        transcript.append("Older conversation turns to fold into the summary:\n");
        for (int i = 0; i < cut && i < snap.size(); i++) {
            AiChatMessage msg = snap.get(i);
            if ("error".equals(msg.role)) {
                continue;
            }
            transcript.append(msg.role.toUpperCase());
            if (msg.toolName != null) {
                transcript.append('[').append(msg.toolName).append(']');
            }
            transcript.append(": ");
            String snippet = msg.content.length() > 600 ? msg.content.substring(0, 600) + "..." : msg.content;
            transcript.append(snippet).append('\n');
        }
        ArrayNode summaryRequest = AgentApiJson.nodes().arrayNode();
        ObjectNode sys = summaryRequest.addObject();
        sys.put("role", "system");
        sys.put("content", "Summarize the prior Mindustry agent session concisely. Keep coordinates, block names, "
                + "logic processor layouts, memory addresses, user goals, errors fixed, and next steps.");
        ObjectNode user = summaryRequest.addObject();
        user.put("role", "user");
        user.put("content", transcript.toString());
        try {
            AiProxyClient.ProxyResponse resp = proxy.complete(summaryRequest, null, SUMMARY_MAX_TOKENS,
                    SUMMARY_TEMPERATURE);
            if (resp.content != null && !resp.content.trim().isEmpty()) {
                store.applySummary(resp.content, cut);
                syncFromStore();
            }
        } catch (AiProxyClient.ProxyException ignored) {
        }
    }

    private ArrayNode buildRequestMessages(boolean includeImages) {
        ArrayNode arr = AgentApiJson.nodes().arrayNode();
        ObjectNode sys = arr.addObject();
        sys.put("role", "system");
        sys.put("content", buildSystemPrompt());

        String currentSummary = store.summary();
        if (!currentSummary.isEmpty()) {
            ObjectNode sum = arr.addObject();
            sum.put("role", "system");
            sum.put("content", "Session summary of earlier turns:\n" + currentSummary);
        }

        for (AiChatMessage msg : store.snapshot()) {
            if ("error".equals(msg.role)) {
                continue;
            }
            if ("user".equals(msg.role)) {
                ObjectNode node = arr.addObject();
                node.put("role", "user");
                if (includeImages && msg.imageDataUrl != null) {
                    ArrayNode parts = node.putArray("content");
                    ObjectNode textPart = parts.addObject();
                    textPart.put("type", "text");
                    textPart.put("text", msg.content);
                    ObjectNode imgPart = parts.addObject();
                    imgPart.put("type", "image_url");
                    imgPart.putObject("image_url").put("url", msg.imageDataUrl);
                } else if (msg.imageMeta != null && msg.content.isEmpty()) {
                    node.put("content", "[Image metadata: " + msg.imageMeta + "]");
                } else if (msg.imageMeta != null && !includeImages) {
                    node.put("content", msg.content + " [Image omitted: text-only fallback, metadata: "
                            + msg.imageMeta + "]");
                } else {
                    node.put("content", msg.content);
                }
            } else if ("assistant".equals(msg.role)) {
                ObjectNode node = arr.addObject();
                node.put("role", "assistant");
                if (!msg.content.isEmpty()) {
                    node.put("content", msg.content);
                } else if (!msg.toolCalls.isEmpty()) {
                    node.putNull("content");
                } else {
                    node.put("content", "");
                }
                if (!msg.toolCalls.isEmpty()) {
                    ArrayNode calls = node.putArray("tool_calls");
                    for (AiChatMessage.ToolCall call : msg.toolCalls) {
                        ObjectNode entry = calls.addObject();
                        entry.put("id", call.id);
                        entry.put("type", "function");
                        ObjectNode fn = entry.putObject("function");
                        fn.put("name", call.name);
                        fn.put("arguments", call.argumentsJson);
                    }
                }
            } else if ("tool".equals(msg.role)) {
                ObjectNode node = arr.addObject();
                node.put("role", "tool");
                node.put("tool_call_id", msg.toolCallId != null ? msg.toolCallId : "");
                if (msg.toolName != null) {
                    node.put("name", msg.toolName);
                }
                node.put("content", msg.content);
            }
        }
        return arr;
    }

    private String buildSystemPrompt() {
        return "You are the in-game AI agent running inside MindustryToolMod on the user's device.\n"
                + "You control the live game through 3 tools: api_call, list_routes, and get_route_help.\n"
                + "Workflow: inspect /state first; use get_route_help before calling unfamiliar routes; "
                + "prefer /blocks/fill, /batch, /logic/write with strict=true, /memory, /display/capture, "
                + "and /screenshot to verify visually. POST /js is disabled by default unless the user enables it.\n"
                + "Keep responses concise and report exact coordinates and errors.\n\n"
                + "Available routes:\n"
                + tools.compactRouteIndex();
    }

    private void syncFromStore() {
        List<AiChatMessage> snap = store.snapshot();
        String currentSummary = store.summary();
        postUi(() -> {
            messages.set(snap);
            summary.set(currentSummary);
        });
    }

    private void setStatus(String value) {
        postUi(() -> status.set(value));
    }

    private static void postUi(Runnable runnable) {
        if (Core.app != null) {
            Core.app.post(runnable);
        } else {
            runnable.run();
        }
    }
}
