package mindustrytool.features.agentapi.ai;

import arc.util.Nullable;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import mindustrytool.features.agentapi.AgentApiConfig;
import mindustrytool.features.agentapi.server.AgentApiJson;

public final class OpenAiProtocol {

    private static final String[] ASSISTANT_METADATA_FIELDS = {
            "extra_content",
            "reasoning_details",
            "reasoning_content"
    };

    private OpenAiProtocol() {
    }

    public static String endpoint(String baseUrl) {
        return baseUrl.endsWith("/chat/completions") ? baseUrl : baseUrl + "/chat/completions";
    }

    public static ObjectNode buildRequest(
            String systemPrompt,
            String sessionSummary,
            List<AiChatMessage> history,
            boolean includeImages,
            @Nullable ArrayNode tools,
            @Nullable String model,
            String baseUrl,
            int maxTokens,
            double temperature) {
        ArrayNode messages = buildMessages(systemPrompt, sessionSummary, history, includeImages, baseUrl);
        return buildPayload(messages, tools, model, maxTokens, temperature);
    }

    public static ObjectNode buildPayload(
            ArrayNode messages,
            @Nullable ArrayNode tools,
            @Nullable String model,
            int maxTokens,
            double temperature) {
        ObjectNode payload = AgentApiJson.nodes().objectNode();
        if (model != null && !model.isEmpty()) {
            payload.put("model", model);
        }
        payload.set("messages", messages);
        if (tools != null && tools.size() > 0) {
            payload.set("tools", tools);
            payload.put("tool_choice", "auto");
        }
        payload.put("temperature", temperature);
        payload.put("max_tokens", maxTokens);
        return payload;
    }

    public static ArrayNode buildMessages(
            String systemPrompt,
            String sessionSummary,
            List<AiChatMessage> history,
            boolean includeImages,
            String baseUrl) {
        ArrayNode arr = AgentApiJson.nodes().arrayNode();
        ObjectNode sys = arr.addObject();
        sys.put("role", "system");
        sys.put("content", systemPrompt);

        if (!sessionSummary.isEmpty()) {
            ObjectNode sum = arr.addObject();
            sum.put("role", "system");
            sum.put("content", "Session summary of earlier turns:\n" + sessionSummary);
        }

        boolean googleCompat = isGoogleOpenAiEndpoint(baseUrl);
        for (AiChatMessage msg : history) {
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

                boolean sameProtocol = AgentApiConfig.PROTOCOL_OPENAI.equals(msg.providerProtocol);
                if (sameProtocol && msg.providerMetadataJson != null) {
                    copyAssistantMetadata(node, msg.providerMetadataJson);
                }

                if (!msg.toolCalls.isEmpty()) {
                    boolean injectGeminiSkip = googleCompat
                            && (!sameProtocol || !hasAnyThoughtSignature(msg.toolCalls));
                    ArrayNode calls = node.putArray("tool_calls");
                    for (AiChatMessage.ToolCall call : msg.toolCalls) {
                        ObjectNode entry = calls.addObject();
                        entry.put("id", call.id);
                        entry.put("type", "function");
                        ObjectNode fn = entry.putObject("function");
                        fn.put("name", call.name);
                        fn.put("arguments", call.argumentsJson);
                        if (sameProtocol && call.extraContentJson != null) {
                            JsonNode extra = AiProxyClient.tryParseJson(call.extraContentJson);
                            if (extra != null) {
                                entry.set("extra_content", extra);
                            }
                        } else if (injectGeminiSkip) {
                            ObjectNode extra = entry.putObject("extra_content");
                            extra.putObject("google").put("thought_signature", GeminiProtocol.SKIP_THOUGHT_SIGNATURE);
                        }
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

    public static AiProxyClient.ProxyResponse parseResponse(String raw) throws AiProxyClient.ProxyException {
        try {
            JsonNode parsed = AgentApiJson.mapper().readTree(raw);
            JsonNode root = parsed != null && parsed.isArray() && parsed.size() > 0 ? parsed.get(0) : parsed;
            if (root != null && root.hasNonNull("error")) {
                JsonNode errNode = root.get("error");
                int code = errNode.isObject() ? errNode.path("code").asInt(502) : 502;
                String errMessage = AiProxyClient.formatErrorNode(errNode);
                String summary = errMessage.isEmpty() ? "AI upstream returned error" : errMessage;
                throw new AiProxyClient.ProxyException(code, summary,
                        "Raw body:\n" + AiProxyClient.truncate(raw, 1200));
            }
            if (root == null) {
                throw new AiProxyClient.ProxyException(502, "AI response body was empty");
            }
            JsonNode choices = root.path("choices");
            if (!choices.isArray() || choices.size() == 0) {
                String model = root.hasNonNull("model") ? root.get("model").asText() : "unknown";
                throw new AiProxyClient.ProxyException(502,
                        "AI response contained no choices (model=" + model + ")",
                        "Raw body:\n" + AiProxyClient.truncate(raw, 1200));
            }
            JsonNode first = choices.get(0);
            JsonNode message = first.path("message");
            String model = root.hasNonNull("model") ? root.get("model").asText() : null;
            String finishReason = first.hasNonNull("finish_reason") ? first.get("finish_reason").asText() : null;
            String content = extractMessageContent(message.get("content"));
            String metadataJson = extractAssistantMetadata(message);

            List<AiChatMessage.ToolCall> calls = new ArrayList<>();
            JsonNode callsNode = message.get("tool_calls");
            if (callsNode != null && callsNode.isArray()) {
                for (int i = 0; i < callsNode.size(); i++) {
                    JsonNode entry = callsNode.get(i);
                    String id = entry.path("id").asText("call_" + i);
                    JsonNode fn = entry.path("function");
                    String name = fn.path("name").asText("");
                    JsonNode argsNode = fn.get("arguments");
                    String argsJson = argsNode == null ? "{}"
                            : argsNode.isTextual() ? argsNode.asText() : argsNode.toString();
                    JsonNode extraNode = entry.get("extra_content");
                    String extraJson = extraNode != null && !extraNode.isNull() ? extraNode.toString() : null;
                    if (!name.isEmpty()) {
                        calls.add(new AiChatMessage.ToolCall(id, name, argsJson, extraJson));
                    }
                }
            }
            return new AiProxyClient.ProxyResponse(
                    content, calls, model, finishReason, AgentApiConfig.PROTOCOL_OPENAI, metadataJson);
        } catch (AiProxyClient.ProxyException e) {
            throw e;
        } catch (Exception e) {
            throw new AiProxyClient.ProxyException(502,
                    "Failed to parse AI response: " + e.getClass().getSimpleName() + ": " + e.getMessage(),
                    "Raw body:\n" + AiProxyClient.truncate(raw != null ? raw : "", 1200));
        }
    }

    private static String extractMessageContent(@Nullable JsonNode contentNode) {
        if (contentNode == null || contentNode.isNull()) {
            return "";
        }
        if (contentNode.isTextual()) {
            return contentNode.asText();
        }
        if (contentNode.isArray()) {
            StringBuilder sb = new StringBuilder();
            for (JsonNode part : contentNode) {
                if (part.isTextual()) {
                    sb.append(part.asText());
                } else if ("text".equals(part.path("type").asText())) {
                    sb.append(part.path("text").asText(""));
                }
            }
            return sb.toString();
        }
        return "";
    }

    private static @Nullable String extractAssistantMetadata(JsonNode message) {
        ObjectNode metadata = AgentApiJson.nodes().objectNode();
        for (String field : ASSISTANT_METADATA_FIELDS) {
            JsonNode value = message.get(field);
            if (value != null && !value.isNull()) {
                metadata.set(field, value.deepCopy());
            }
        }
        return metadata.size() > 0 ? metadata.toString() : null;
    }

    private static void copyAssistantMetadata(ObjectNode target, String metadataJson) {
        JsonNode parsed = AiProxyClient.tryParseJson(metadataJson);
        if (parsed == null || !parsed.isObject()) {
            return;
        }
        for (String field : ASSISTANT_METADATA_FIELDS) {
            JsonNode value = parsed.get(field);
            if (value != null && !value.isNull()) {
                target.set(field, value.deepCopy());
            }
        }
    }

    private static boolean isGoogleOpenAiEndpoint(String baseUrl) {
        return baseUrl.toLowerCase(Locale.ROOT).contains("generativelanguage.googleapis.com");
    }

    private static boolean hasAnyThoughtSignature(List<AiChatMessage.ToolCall> calls) {
        for (AiChatMessage.ToolCall call : calls) {
            if (call.extraContentJson == null) {
                continue;
            }
            JsonNode extra = AiProxyClient.tryParseJson(call.extraContentJson);
            if (extra != null && extra.path("google").hasNonNull("thought_signature")) {
                return true;
            }
        }
        return false;
    }
}
