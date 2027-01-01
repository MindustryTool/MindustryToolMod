package mindustrytool.features.agentapi.ai;

import arc.util.Nullable;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import mindustrytool.features.agentapi.AgentApiConfig;
import mindustrytool.features.agentapi.server.AgentApiJson;

public final class GeminiProtocol {

    public static final String SKIP_THOUGHT_SIGNATURE = "skip_thought_signature_validator";

    private GeminiProtocol() {
    }

    public static String endpoint(String baseUrl, String model) {
        if (baseUrl.endsWith(":generateContent")) {
            return baseUrl;
        }
        String cleanModel = model.startsWith("models/") ? model.substring("models/".length()) : model;
        if (hasApiVersionSuffix(baseUrl)) {
            return baseUrl + "/models/" + cleanModel + ":generateContent";
        }
        return baseUrl + "/v1beta/models/" + cleanModel + ":generateContent";
    }

    public static ObjectNode buildRequest(
            String systemPrompt,
            String sessionSummary,
            List<AiChatMessage> history,
            boolean includeImages,
            @Nullable ArrayNode tools,
            int maxTokens,
            double temperature) {
        ObjectNode payload = AgentApiJson.nodes().objectNode();

        String fullSystem = sessionSummary.isEmpty()
                ? systemPrompt
                : systemPrompt + "\n\nSession summary of earlier turns:\n" + sessionSummary;
        if (!fullSystem.isEmpty()) {
            ObjectNode sys = payload.putObject("systemInstruction");
            sys.putArray("parts").addObject().put("text", fullSystem);
        }

        payload.set("contents", buildContents(history, includeImages));

        if (tools != null && tools.size() > 0) {
            ArrayNode declarations = AgentApiJson.nodes().arrayNode();
            for (JsonNode tool : tools) {
                JsonNode fn = tool.path("function");
                String name = fn.path("name").asText("");
                if (name.isEmpty()) {
                    continue;
                }
                ObjectNode decl = declarations.addObject();
                decl.put("name", name);
                String desc = fn.path("description").asText("");
                if (!desc.isEmpty()) {
                    decl.put("description", desc);
                }
                JsonNode params = fn.get("parameters");
                if (params != null && params.isObject()) {
                    decl.set("parameters", params.deepCopy());
                }
            }
            if (declarations.size() > 0) {
                ArrayNode geminiTools = payload.putArray("tools");
                geminiTools.addObject().set("functionDeclarations", declarations);
            }
        }

        ObjectNode genConfig = payload.putObject("generationConfig");
        genConfig.put("temperature", temperature);
        genConfig.put("maxOutputTokens", maxTokens);
        return payload;
    }

    private static ArrayNode buildContents(List<AiChatMessage> history, boolean includeImages) {
        ArrayNode contents = AgentApiJson.nodes().arrayNode();
        ObjectNode currentContent = null;
        String currentRole = null;
        Map<String, String> lastNativeCallIds = new HashMap<>();

        for (AiChatMessage msg : history) {
            if ("error".equals(msg.role)) {
                continue;
            }
            if ("assistant".equals(msg.role)) {
                ArrayNode parts = AgentApiJson.nodes().arrayNode();
                lastNativeCallIds.clear();
                boolean sameProtocol = AgentApiConfig.PROTOCOL_GEMINI.equals(msg.providerProtocol);
                JsonNode savedParts = sameProtocol && msg.providerMetadataJson != null
                        ? AiProxyClient.tryParseJson(msg.providerMetadataJson)
                        : null;
                if (savedParts != null && savedParts.isArray() && savedParts.size() > 0) {
                    int callIdx = 0;
                    for (JsonNode part : savedParts) {
                        parts.add(part.deepCopy());
                        JsonNode fc = part.get("functionCall");
                        if (fc != null && fc.isObject()) {
                            String nativeId = fc.hasNonNull("id") ? fc.get("id").asText() : null;
                            String matchedId = callIdx < msg.toolCalls.size() ? msg.toolCalls.get(callIdx).id : null;
                            if (nativeId != null && matchedId != null) {
                                lastNativeCallIds.put(matchedId, nativeId);
                            }
                            callIdx++;
                        }
                    }
                } else {
                    if (!msg.content.isEmpty()) {
                        parts.addObject().put("text", msg.content);
                    }
                    for (AiChatMessage.ToolCall call : msg.toolCalls) {
                        ObjectNode part = parts.addObject();
                        ObjectNode fc = part.putObject("functionCall");
                        fc.put("name", call.name);
                        fc.set("args", AiProxyClient.parseObjectOrWrap(call.argumentsJson));
                        part.put("thoughtSignature", SKIP_THOUGHT_SIGNATURE);
                    }
                }
                if (parts.size() == 0) {
                    continue;
                }
                currentContent = appendTurn(contents, currentContent, currentRole, "model", parts);
                currentRole = "model";
            } else if ("tool".equals(msg.role)) {
                ArrayNode parts = AgentApiJson.nodes().arrayNode();
                ObjectNode fr = parts.addObject().putObject("functionResponse");
                fr.put("name", msg.toolName != null ? msg.toolName : "tool");
                fr.set("response", AiProxyClient.parseObjectOrWrap(msg.content));
                String nativeId = msg.toolCallId != null ? lastNativeCallIds.get(msg.toolCallId) : null;
                if (nativeId != null) {
                    fr.put("id", nativeId);
                }
                currentContent = appendTurn(contents, currentContent, currentRole, "user", parts);
                currentRole = "user";
            } else if ("user".equals(msg.role)) {
                ArrayNode parts = AgentApiJson.nodes().arrayNode();
                if (includeImages && msg.imageDataUrl != null) {
                    if (!msg.content.isEmpty()) {
                        parts.addObject().put("text", msg.content);
                    }
                    AiProxyClient.DataUrl media = AiProxyClient.parseDataUrl(msg.imageDataUrl);
                    if (media != null) {
                        ObjectNode inline = parts.addObject().putObject("inlineData");
                        inline.put("mimeType", media.mimeType);
                        inline.put("data", media.base64Data);
                    } else if (msg.imageMeta != null) {
                        parts.addObject().put("text", "[Image metadata: " + msg.imageMeta + "]");
                    }
                } else if (msg.imageMeta != null && msg.content.isEmpty()) {
                    parts.addObject().put("text", "[Image metadata: " + msg.imageMeta + "]");
                } else if (msg.imageMeta != null && !includeImages) {
                    parts.addObject().put("text", msg.content + " [Image omitted: text-only fallback, metadata: "
                            + msg.imageMeta + "]");
                } else if (!msg.content.isEmpty()) {
                    parts.addObject().put("text", msg.content);
                }
                if (parts.size() == 0) {
                    continue;
                }
                currentContent = appendTurn(contents, currentContent, currentRole, "user", parts);
                currentRole = "user";
            }
        }
        return contents;
    }

    private static ObjectNode appendTurn(
            ArrayNode contents,
            @Nullable ObjectNode currentContent,
            @Nullable String currentRole,
            String role,
            ArrayNode newParts) {
        if (currentContent != null && role.equals(currentRole)) {
            JsonNode existing = currentContent.get("parts");
            ArrayNode target = existing instanceof ArrayNode ? (ArrayNode) existing : currentContent.putArray("parts");
            for (JsonNode part : newParts) {
                target.add(part);
            }
            return currentContent;
        }
        ObjectNode node = contents.addObject();
        node.put("role", role);
        node.set("parts", newParts);
        return node;
    }

    public static AiProxyClient.ProxyResponse parseResponse(String raw) throws AiProxyClient.ProxyException {
        try {
            JsonNode parsed = AgentApiJson.mapper().readTree(raw);
            JsonNode root = parsed != null && parsed.isArray() && parsed.size() > 0 ? parsed.get(0) : parsed;
            if (root != null && root.hasNonNull("error")) {
                JsonNode errNode = root.get("error");
                int code = errNode.isObject() ? errNode.path("code").asInt(502) : 502;
                String errMessage = AiProxyClient.formatErrorNode(errNode);
                String summary = errMessage.isEmpty() ? "Gemini API returned error" : errMessage;
                throw new AiProxyClient.ProxyException(code, summary,
                        "Raw body:\n" + AiProxyClient.truncate(raw, 1200));
            }
            if (root == null) {
                throw new AiProxyClient.ProxyException(502, "Gemini response body was empty");
            }
            JsonNode candidates = root.path("candidates");
            if (!candidates.isArray() || candidates.size() == 0) {
                String blockReason = root.path("promptFeedback").path("blockReason").asText("");
                String message = blockReason.isEmpty()
                        ? "Gemini response contained no candidates"
                        : "Gemini blocked request (" + blockReason + ")";
                throw new AiProxyClient.ProxyException(blockReason.isEmpty() ? 502 : 400, message,
                        "Raw body:\n" + AiProxyClient.truncate(raw, 1200));
            }
            JsonNode first = candidates.get(0);
            JsonNode partsNode = first.path("content").get("parts");
            String model = root.hasNonNull("modelVersion") ? root.get("modelVersion").asText() : null;
            String finishReason = first.hasNonNull("finishReason") ? first.get("finishReason").asText() : null;

            StringBuilder text = new StringBuilder();
            List<AiChatMessage.ToolCall> calls = new ArrayList<>();
            String metadataJson = null;
            if (partsNode != null && partsNode.isArray()) {
                metadataJson = partsNode.toString();
                for (JsonNode part : partsNode) {
                    boolean thought = part.path("thought").asBoolean(false);
                    if (!thought && part.hasNonNull("text")) {
                        text.append(part.get("text").asText());
                    }
                    JsonNode fc = part.get("functionCall");
                    if (fc != null && fc.isObject()) {
                        String name = fc.path("name").asText("");
                        String id = fc.hasNonNull("id") ? fc.get("id").asText() : "call_" + calls.size();
                        JsonNode argsNode = fc.get("args");
                        String argsJson = argsNode == null || argsNode.isNull() ? "{}" : argsNode.toString();
                        if (!name.isEmpty()) {
                            calls.add(new AiChatMessage.ToolCall(id, name, argsJson));
                        }
                    }
                }
            }
            return new AiProxyClient.ProxyResponse(
                    text.toString(), calls, model, finishReason, AgentApiConfig.PROTOCOL_GEMINI, metadataJson);
        } catch (AiProxyClient.ProxyException e) {
            throw e;
        } catch (Exception e) {
            throw new AiProxyClient.ProxyException(502,
                    "Failed to parse Gemini response: " + e.getClass().getSimpleName() + ": " + e.getMessage(),
                    "Raw body:\n" + AiProxyClient.truncate(raw != null ? raw : "", 1200));
        }
    }

    private static boolean hasApiVersionSuffix(String baseUrl) {
        int slash = baseUrl.lastIndexOf('/');
        if (slash < 0 || slash == baseUrl.length() - 1) {
            return false;
        }
        String last = baseUrl.substring(slash + 1);
        return last.startsWith("v1") || last.startsWith("v2");
    }
}
