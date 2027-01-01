package mindustrytool.features.agentapi.ai;

import arc.util.Nullable;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.List;
import mindustrytool.features.agentapi.AgentApiConfig;
import mindustrytool.features.agentapi.server.AgentApiJson;

public final class AnthropicProtocol {

    public static final String ANTHROPIC_VERSION = "2023-06-01";

    private AnthropicProtocol() {
    }

    public static String endpoint(String baseUrl) {
        if (baseUrl.endsWith("/messages")) {
            return baseUrl;
        }
        return baseUrl.endsWith("/v1") ? baseUrl + "/messages" : baseUrl + "/v1/messages";
    }

    public static ObjectNode buildRequest(
            String systemPrompt,
            String sessionSummary,
            List<AiChatMessage> history,
            boolean includeImages,
            @Nullable ArrayNode tools,
            String model,
            int maxTokens,
            double temperature) {
        ObjectNode payload = AgentApiJson.nodes().objectNode();
        payload.put("model", model);
        payload.put("max_tokens", maxTokens);
        payload.put("temperature", temperature);

        String fullSystem = sessionSummary.isEmpty()
                ? systemPrompt
                : systemPrompt + "\n\nSession summary of earlier turns:\n" + sessionSummary;
        if (!fullSystem.isEmpty()) {
            payload.put("system", fullSystem);
        }

        if (tools != null && tools.size() > 0) {
            ArrayNode anthropicTools = AgentApiJson.nodes().arrayNode();
            for (JsonNode tool : tools) {
                JsonNode fn = tool.path("function");
                String name = fn.path("name").asText("");
                if (name.isEmpty()) {
                    continue;
                }
                ObjectNode entry = anthropicTools.addObject();
                entry.put("name", name);
                String desc = fn.path("description").asText("");
                if (!desc.isEmpty()) {
                    entry.put("description", desc);
                }
                JsonNode params = fn.get("parameters");
                if (params != null && params.isObject()) {
                    entry.set("input_schema", params.deepCopy());
                } else {
                    entry.putObject("input_schema").put("type", "object");
                }
            }
            if (anthropicTools.size() > 0) {
                payload.set("tools", anthropicTools);
            }
        }

        payload.set("messages", buildMessages(history, includeImages));
        return payload;
    }

    private static ArrayNode buildMessages(List<AiChatMessage> history, boolean includeImages) {
        ArrayNode messages = AgentApiJson.nodes().arrayNode();
        ObjectNode currentMessage = null;
        String currentRole = null;

        for (AiChatMessage msg : history) {
            if ("error".equals(msg.role)) {
                continue;
            }
            if ("assistant".equals(msg.role)) {
                ArrayNode blocks = AgentApiJson.nodes().arrayNode();
                boolean sameProtocol = AgentApiConfig.PROTOCOL_ANTHROPIC.equals(msg.providerProtocol);
                JsonNode savedBlocks = sameProtocol && msg.providerMetadataJson != null
                        ? AiProxyClient.tryParseJson(msg.providerMetadataJson)
                        : null;
                if (savedBlocks != null && savedBlocks.isArray() && savedBlocks.size() > 0) {
                    for (JsonNode block : savedBlocks) {
                        blocks.add(block.deepCopy());
                    }
                } else {
                    if (!msg.content.isEmpty()) {
                        ObjectNode textBlock = blocks.addObject();
                        textBlock.put("type", "text");
                        textBlock.put("text", msg.content);
                    }
                    for (AiChatMessage.ToolCall call : msg.toolCalls) {
                        ObjectNode toolUse = blocks.addObject();
                        toolUse.put("type", "tool_use");
                        toolUse.put("id", call.id);
                        toolUse.put("name", call.name);
                        toolUse.set("input", AiProxyClient.parseObjectOrWrap(call.argumentsJson));
                    }
                }
                if (blocks.size() == 0) {
                    continue;
                }
                currentMessage = appendMessage(messages, currentMessage, currentRole, "assistant", blocks);
                currentRole = "assistant";
            } else if ("tool".equals(msg.role)) {
                ArrayNode blocks = AgentApiJson.nodes().arrayNode();
                ObjectNode toolResult = blocks.addObject();
                toolResult.put("type", "tool_result");
                toolResult.put("tool_use_id", msg.toolCallId != null ? msg.toolCallId : "");
                toolResult.put("content", msg.content);
                currentMessage = appendMessage(messages, currentMessage, currentRole, "user", blocks);
                currentRole = "user";
            } else if ("user".equals(msg.role)) {
                ArrayNode blocks = AgentApiJson.nodes().arrayNode();
                if (includeImages && msg.imageDataUrl != null) {
                    AiProxyClient.DataUrl media = AiProxyClient.parseDataUrl(msg.imageDataUrl);
                    if (media != null) {
                        ObjectNode imgBlock = blocks.addObject();
                        imgBlock.put("type", "image");
                        ObjectNode src = imgBlock.putObject("source");
                        src.put("type", "base64");
                        src.put("media_type", media.mimeType);
                        src.put("data", media.base64Data);
                    } else if (msg.imageMeta != null) {
                        ObjectNode fallback = blocks.addObject();
                        fallback.put("type", "text");
                        fallback.put("text", "[Image metadata: " + msg.imageMeta + "]");
                    }
                    if (!msg.content.isEmpty()) {
                        ObjectNode textBlock = blocks.addObject();
                        textBlock.put("type", "text");
                        textBlock.put("text", msg.content);
                    }
                } else if (msg.imageMeta != null && msg.content.isEmpty()) {
                    ObjectNode textBlock = blocks.addObject();
                    textBlock.put("type", "text");
                    textBlock.put("text", "[Image metadata: " + msg.imageMeta + "]");
                } else if (msg.imageMeta != null && !includeImages) {
                    ObjectNode textBlock = blocks.addObject();
                    textBlock.put("type", "text");
                    textBlock.put("text", msg.content + " [Image omitted: text-only fallback, metadata: "
                            + msg.imageMeta + "]");
                } else if (!msg.content.isEmpty()) {
                    ObjectNode textBlock = blocks.addObject();
                    textBlock.put("type", "text");
                    textBlock.put("text", msg.content);
                }
                if (blocks.size() == 0) {
                    continue;
                }
                currentMessage = appendMessage(messages, currentMessage, currentRole, "user", blocks);
                currentRole = "user";
            }
        }
        return messages;
    }

    private static ObjectNode appendMessage(
            ArrayNode messages,
            @Nullable ObjectNode currentMessage,
            @Nullable String currentRole,
            String role,
            ArrayNode newBlocks) {
        if (currentMessage != null && role.equals(currentRole)) {
            JsonNode existing = currentMessage.get("content");
            ArrayNode target = existing instanceof ArrayNode ? (ArrayNode) existing : currentMessage.putArray("content");
            for (JsonNode block : newBlocks) {
                target.add(block);
            }
            return currentMessage;
        }
        ObjectNode node = messages.addObject();
        node.put("role", role);
        node.set("content", newBlocks);
        return node;
    }

    public static AiProxyClient.ProxyResponse parseResponse(String raw) throws AiProxyClient.ProxyException {
        try {
            JsonNode root = AgentApiJson.mapper().readTree(raw);
            if (root != null && (root.hasNonNull("error") || "error".equals(root.path("type").asText()))) {
                JsonNode errNode = root.get("error");
                String errMessage = AiProxyClient.formatErrorNode(errNode);
                String summary = errMessage.isEmpty() ? "Anthropic API returned error" : errMessage;
                throw new AiProxyClient.ProxyException(502, summary,
                        "Raw body:\n" + AiProxyClient.truncate(raw, 1200));
            }
            if (root == null) {
                throw new AiProxyClient.ProxyException(502, "Anthropic response body was empty");
            }
            JsonNode contentNode = root.get("content");
            if (contentNode == null || !contentNode.isArray()) {
                throw new AiProxyClient.ProxyException(502, "Anthropic response contained no content blocks",
                        "Raw body:\n" + AiProxyClient.truncate(raw, 1200));
            }
            String model = root.hasNonNull("model") ? root.get("model").asText() : null;
            String finishReason = root.hasNonNull("stop_reason") ? root.get("stop_reason").asText() : null;

            StringBuilder text = new StringBuilder();
            List<AiChatMessage.ToolCall> calls = new ArrayList<>();
            for (JsonNode block : contentNode) {
                String type = block.path("type").asText("");
                if ("text".equals(type)) {
                    String piece = block.path("text").asText("");
                    if (!piece.isEmpty()) {
                        if (text.length() > 0) {
                            text.append('\n');
                        }
                        text.append(piece);
                    }
                } else if ("tool_use".equals(type)) {
                    String name = block.path("name").asText("");
                    String id = block.path("id").asText("call_" + calls.size());
                    JsonNode inputNode = block.get("input");
                    String argsJson = inputNode == null || inputNode.isNull() ? "{}" : inputNode.toString();
                    if (!name.isEmpty()) {
                        calls.add(new AiChatMessage.ToolCall(id, name, argsJson));
                    }
                }
            }
            return new AiProxyClient.ProxyResponse(
                    text.toString(), calls, model, finishReason, AgentApiConfig.PROTOCOL_ANTHROPIC,
                    contentNode.toString());
        } catch (AiProxyClient.ProxyException e) {
            throw e;
        } catch (Exception e) {
            throw new AiProxyClient.ProxyException(502,
                    "Failed to parse Anthropic response: " + e.getClass().getSimpleName() + ": " + e.getMessage(),
                    "Raw body:\n" + AiProxyClient.truncate(raw != null ? raw : "", 1200));
        }
    }
}
