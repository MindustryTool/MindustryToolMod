package mindustrytool.features.agentapi.ai;

import arc.Core;
import arc.util.Log;
import arc.util.Nullable;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.List;
import mindustrytool.features.agentapi.server.AgentApiJson;
import solim.reactive.Readable;
import solim.reactive.Signal;

public final class AgentRunner {

    public static final int MAX_STEPS = 200;
    private static final int MAIN_MAX_TOKENS = 8192;
    private static final int SUMMARY_MAX_TOKENS = 1024;
    private static final double MAIN_TEMPERATURE = 0.2;
    private static final double SUMMARY_TEMPERATURE = 0.1;

    private final AiSessionStore store;
    private final AgentInProcessClient tools;
    private final AiProxyClient proxy;

    private final Signal<List<AiChatMessage>> messages = Signal.of(new ArrayList<>());
    private final Signal<String> summary = Signal.of("");
    private final Signal<Integer> contextChars = Signal.of(0);
    private final Signal<Boolean> running = Signal.of(false);
    private final Signal<Boolean> stopping = Signal.of(false);
    private final Signal<Integer> currentStep = Signal.of(0);
    private final Signal<String> status = Signal.of("");
    private final Signal<String> lastError = Signal.of("");
    private final Signal<PendingQuestion> pendingQuestion = Signal.of(null);

    private volatile boolean cancelled;
    private volatile boolean visionDisabledForTurn;
    private volatile @Nullable String lastModel;
    private volatile @Nullable String lastFinishReason;
    private volatile @Nullable PendingQuestion activeQuestion;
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

    public Readable<Integer> contextChars() {
        return contextChars;
    }

    public Readable<Boolean> running() {
        return running;
    }

    public Readable<Boolean> stopping() {
        return stopping;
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

    public Readable<PendingQuestion> pendingQuestion() {
        return pendingQuestion;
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
        if (!Boolean.TRUE.equals(running.peek())) {
            return;
        }
        cancelled = true;
        cancelActiveQuestion();
        Thread active = worker;
        if (active != null) {
            active.interrupt();
        }
        postUi(() -> {
            stopping.set(true);
            status.set("stopping");
        });
    }

    public void clearSession() {
        cancelled = true;
        cancelActiveQuestion();
        Thread active = worker;
        if (active != null) {
            active.interrupt();
        }
        store.clear();
        postUi(() -> {
            messages.set(new ArrayList<>());
            summary.set("");
            contextChars.set(0);
            lastError.set("");
            currentStep.set(0);
            stopping.set(false);
            status.set("");
        });
    }

    private void cancelActiveQuestion() {
        PendingQuestion question = activeQuestion;
        activeQuestion = null;
        if (question != null) {
            question.cancel();
        }
        postUi(() -> pendingQuestion.set(null));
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
            stopping.set(false);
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
        int activeStep = 0;
        lastModel = null;
        lastFinishReason = null;
        try {
            ArrayNode toolSchemas = AgentInProcessClient.toolSchemas();
            for (int step = 1; step <= MAX_STEPS; step++) {
                activeStep = step;
                if (cancelled) {
                    setStatus("stopped");
                    return;
                }
                final int stepNumber = step;
                postUi(() -> {
                    currentStep.set(stepNumber);
                    status.set("thinking");
                });

                maybeSummarize(stepNumber);
                if (cancelled) {
                    setStatus("stopped");
                    return;
                }

                AiProxyClient.ProxyResponse response = callWithVisionFallback(toolSchemas);
                lastModel = response.model;
                lastFinishReason = response.finishReason;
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
                    AgentInProcessClient.ToolOutcome outcome;
                    if ("ask_question".equals(call.name)) {
                        outcome = handleAskQuestion(call.argumentsJson);
                    } else {
                        postUi(() -> status.set("tool:" + call.name));
                        outcome = tools.executeTool(call.name, call.argumentsJson);
                    }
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
                    if (cancelled) {
                        setStatus("stopped");
                        return;
                    }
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
            String limitDetails = buildContextDetails(activeStep, "max-steps", null);
            Log.warn("AI agent reached max step limit (@): @", MAX_STEPS, limitDetails);
            store.addMessage(AiChatMessage.error(store.nextId(), limitMessage, limitDetails));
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
            String headline = formatHeadline(activeStep, "Step", e);
            String details = buildContextDetails(activeStep, "chat", e);
            Log.err("AI agent failed: @\n@", headline, details);
            store.addMessage(AiChatMessage.error(store.nextId(), headline, details));
            store.save();
            syncFromStore();
            postUi(() -> {
                lastError.set(headline);
                status.set("error");
            });
        } catch (Throwable t) {
            if (cancelled) {
                setStatus("stopped");
                return;
            }
            String headline = formatHeadline(activeStep, "Step", t);
            String details = buildContextDetails(activeStep, "chat", t);
            Log.err("AI agent unexpected failure: @\n@", headline, details);
            store.addMessage(AiChatMessage.error(store.nextId(), headline, details));
            store.save();
            syncFromStore();
            postUi(() -> {
                lastError.set(headline);
                status.set("error");
            });
        } finally {
            worker = null;
            postUi(() -> {
                running.set(false);
                stopping.set(false);
            });
        }
    }

    private AiProxyClient.ProxyResponse callWithVisionFallback(ArrayNode toolSchemas)
            throws AiProxyClient.ProxyException {
        boolean includeImages = !visionDisabledForTurn;
        ArrayNode requestMessages = buildRequestMessages(includeImages);
        try {
            return proxy.complete(requestMessages, toolSchemas, MAIN_MAX_TOKENS, MAIN_TEMPERATURE,
                    () -> cancelled, this::onRetry);
        } catch (AiProxyClient.ProxyException e) {
            if (includeImages && hasAttachedImages() && e.isVisionUnsupported()) {
                visionDisabledForTurn = true;
                ArrayNode fallbackMessages = buildRequestMessages(false);
                return proxy.complete(fallbackMessages, toolSchemas, MAIN_MAX_TOKENS, MAIN_TEMPERATURE,
                        () -> cancelled, this::onRetry);
            }
            throw e;
        }
    }

    private void onRetry(int attempt, int maxRetries, long delayMs, AiProxyClient.ProxyException error) {
        int seconds = Math.max(1, Math.round(delayMs / 1000f));
        Log.warn("AI request failed (attempt @/@), retrying in @ms: @",
                attempt, maxRetries, delayMs, error.getMessage());
        postUi(() -> status.set("retrying:" + attempt + ":" + maxRetries + ":" + seconds));
    }

    private boolean hasAttachedImages() {
        for (AiChatMessage msg : store.snapshot()) {
            if (msg.imageDataUrl != null) {
                return true;
            }
        }
        return false;
    }

    private void maybeSummarize(int step) {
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
                    SUMMARY_TEMPERATURE, () -> cancelled, this::onRetry);
            if (resp.content != null && !resp.content.trim().isEmpty()) {
                store.applySummary(resp.content, cut);
                syncFromStore();
            }
        } catch (AiProxyClient.ProxyException e) {
            String headline = formatHeadline(step, "Compaction failed at step", e);
            String details = buildContextDetails(step, "summarize", e) + "\nCut index: " + cut;
            Log.warn("AI session compaction failed: @\n@", headline, details);
            store.addMessage(AiChatMessage.error(store.nextId(), headline, details));
            store.save();
            syncFromStore();
        }
    }

    private String formatHeadline(int step, String label, Throwable err) {
        String base = err.getMessage() != null && !err.getMessage().trim().isEmpty()
                ? err.getMessage().trim()
                : err.getClass().getSimpleName();
        String stepPrefix = step > 0 ? label + " " + step + "/" + MAX_STEPS + " · " : label + " · ";
        if (err instanceof AiProxyClient.ProxyException) {
            int code = ((AiProxyClient.ProxyException) err).statusCode;
            if (code > 0 && !base.startsWith("HTTP " + code)) {
                return stepPrefix + "HTTP " + code + ": " + base;
            }
            return stepPrefix + base;
        }
        String className = err.getClass().getSimpleName();
        return base.startsWith(className) ? stepPrefix + base : stepPrefix + className + ": " + base;
    }

    private String buildContextDetails(int step, String phase, @Nullable Throwable err) {
        StringBuilder sb = new StringBuilder();
        sb.append("Phase: ").append(phase).append('\n');
        sb.append("Step: ").append(step).append('/').append(MAX_STEPS).append('\n');
        sb.append("Stored messages: ").append(store.snapshot().size()).append('\n');
        sb.append("Estimated context chars: ").append(store.estimatedContextChars());
        if (lastModel != null && !lastModel.isEmpty()) {
            sb.append("\nLast model: ").append(lastModel);
        }
        if (lastFinishReason != null && !lastFinishReason.isEmpty()) {
            sb.append("\nLast finish reason: ").append(lastFinishReason);
        }
        if (err instanceof AiProxyClient.ProxyException) {
            AiProxyClient.ProxyException proxyErr = (AiProxyClient.ProxyException) err;
            if (!proxyErr.details.isEmpty()) {
                sb.append('\n').append(proxyErr.details);
            }
        } else if (err != null) {
            sb.append("\nException: ").append(err.getClass().getName());
            Throwable cause = err.getCause();
            int depth = 0;
            while (cause != null && depth < 4) {
                sb.append("\nCaused by: ").append(cause.getClass().getName());
                if (cause.getMessage() != null && !cause.getMessage().trim().isEmpty()) {
                    sb.append(": ").append(cause.getMessage().trim());
                }
                cause = cause.getCause();
                depth++;
            }
            StackTraceElement[] frames = err.getStackTrace();
            int limit = Math.min(frames.length, 5);
            for (int i = 0; i < limit; i++) {
                sb.append("\n  at ").append(frames[i]);
            }
        }
        return sb.toString();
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

    private AgentInProcessClient.ToolOutcome handleAskQuestion(String argumentsJson) {
        JsonNode args;
        try {
            args = argumentsJson == null || argumentsJson.trim().isEmpty()
                    ? AgentApiJson.nodes().objectNode()
                    : AgentApiJson.mapper().readTree(argumentsJson);
        } catch (Exception e) {
            return new AgentInProcessClient.ToolOutcome(
                    "{\"error\":{\"code\":\"invalid_args\",\"message\":\"ask_question arguments are not valid JSON\"}}",
                    null, null);
        }
        PendingQuestion question = PendingQuestion.parse(args);
        if (question == null) {
            return new AgentInProcessClient.ToolOutcome(
                    "{\"error\":{\"code\":\"invalid_args\",\"message\":\"Provide 1 to 8 non-empty questions\"}}",
                    null, null);
        }
        activeQuestion = question;
        postUi(() -> {
            pendingQuestion.set(question);
            status.set("waiting-input");
        });
        try {
            String resultJson = question.awaitResult();
            return new AgentInProcessClient.ToolOutcome(resultJson, null, null);
        } finally {
            if (activeQuestion == question) {
                activeQuestion = null;
            }
            postUi(() -> {
                if (pendingQuestion.peek() == question) {
                    pendingQuestion.set(null);
                }
            });
        }
    }

    private String buildSystemPrompt() {
        return "You are the in-game AI agent running inside MindustryToolMod on the user's device.\n"
                + "You control the live game through 4 tools: api_call, list_routes, get_route_help, and ask_question.\n"
                + "Use ask_question when requirements are ambiguous or when the user should pick between choices or enter custom input.\n"
                + "Workflow: inspect /state first; if writing or debugging mlog, call GET /logic/guide first (pass ?instruction=<name> for opcode enums/examples); "
                + "use get_route_help before calling unfamiliar routes; "
                + "prefer /blocks/fill, /batch, /logic/write with strict=true, /memory, /display/capture, "
                + "and /screenshot to verify visually. POST /js is disabled by default unless the user enables it.\n"
                + "Keep responses concise and report exact coordinates and errors.\n\n"
                + "Available routes:\n"
                + tools.compactRouteIndex();
    }

    private void syncFromStore() {
        List<AiChatMessage> snap = store.snapshot();
        String currentSummary = store.summary();
        int estimatedChars = store.estimatedContextChars();
        postUi(() -> {
            messages.set(snap);
            summary.set(currentSummary);
            contextChars.set(estimatedChars);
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
