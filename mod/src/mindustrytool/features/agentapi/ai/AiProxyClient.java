package mindustrytool.features.agentapi.ai;

import arc.util.Nullable;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import mindustrytool.Config;
import mindustrytool.features.agentapi.server.AgentApiJson;
import mindustrytool.services.HttpException;
import mindustrytool.services.Request;
import mindustrytool.services.auth.MindustryAuthProvider;

public final class AiProxyClient {

    public static final class ProxyResponse {
        public final String content;
        public final List<AiChatMessage.ToolCall> toolCalls;

        public ProxyResponse(String content, List<AiChatMessage.ToolCall> toolCalls) {
            this.content = content;
            this.toolCalls = toolCalls;
        }
    }

    public static final class ProxyException extends Exception {
        public final int statusCode;

        public ProxyException(int statusCode, String message) {
            super(message);
            this.statusCode = statusCode;
        }

        public boolean isVisionUnsupported() {
            if (statusCode != 400 && statusCode != 415 && statusCode != 422) {
                return false;
            }
            String lower = getMessage() != null ? getMessage().toLowerCase() : "";
            return lower.contains("image") || lower.contains("vision") || lower.contains("multimodal")
                    || lower.contains("modality") || lower.contains("content");
        }
    }

    public interface Transport {
        String complete(String requestJson) throws ProxyException;
    }

    private final Transport transport;

    public AiProxyClient() {
        this(defaultTransport());
    }

    public AiProxyClient(Transport transport) {
        this.transport = transport;
    }

    public ProxyResponse complete(ArrayNode messages, @Nullable ArrayNode tools, int maxTokens, double temperature)
            throws ProxyException {
        ObjectNode payload = AgentApiJson.nodes().objectNode();
        payload.set("messages", messages);
        if (tools != null && tools.size() > 0) {
            payload.set("tools", tools);
            payload.put("tool_choice", "auto");
        }
        payload.put("temperature", temperature);
        payload.put("max_tokens", maxTokens);

        String requestJson;
        try {
            requestJson = AgentApiJson.mapper().writeValueAsString(payload);
        } catch (Exception e) {
            throw new ProxyException(0, "Failed to serialize AI request: " + e.getMessage());
        }

        String raw = transport.complete(requestJson);
        return parseResponse(raw);
    }

    public static ProxyResponse parseResponse(String raw) throws ProxyException {
        try {
            JsonNode root = AgentApiJson.mapper().readTree(raw);
            JsonNode choices = root.path("choices");
            if (!choices.isArray() || choices.size() == 0) {
                throw new ProxyException(502, "AI response contained no choices");
            }
            JsonNode message = choices.get(0).path("message");
            String content = "";
            JsonNode contentNode = message.get("content");
            if (contentNode != null && contentNode.isTextual()) {
                content = contentNode.asText();
            } else if (contentNode != null && contentNode.isArray()) {
                StringBuilder sb = new StringBuilder();
                for (JsonNode part : contentNode) {
                    if (part.isTextual()) {
                        sb.append(part.asText());
                    } else if ("text".equals(part.path("type").asText())) {
                        sb.append(part.path("text").asText(""));
                    }
                }
                content = sb.toString();
            }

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
                    if (!name.isEmpty()) {
                        calls.add(new AiChatMessage.ToolCall(id, name, argsJson));
                    }
                }
            }
            return new ProxyResponse(content, calls);
        } catch (ProxyException e) {
            throw e;
        } catch (Exception e) {
            throw new ProxyException(502, "Failed to parse AI response: " + e.getMessage());
        }
    }

    private static Transport defaultTransport() {
        Request api = Request.builder()
                .baseUrl(Config.API_URL)
                .timeout(Duration.ofSeconds(75))
                .authProvider(MindustryAuthProvider.getInstance())
                .noRetry()
                .build();
        return requestJson -> {
            try {
                return api.post("/ai/chat/completions")
                        .json(requestJson)
                        .timeout(Duration.ofSeconds(75))
                        .sendAsync()
                        .get()
                        .body();
            } catch (Exception e) {
                Throwable cause = e.getCause() != null ? e.getCause() : e;
                if (cause instanceof HttpException) {
                    HttpException http = (HttpException) cause;
                    String message = extractHttpMessage(http);
                    throw new ProxyException(http.statusCode(), message);
                }
                throw new ProxyException(0, cause.getMessage() != null ? cause.getMessage() : "Network error");
            }
        };
    }

    private static String extractHttpMessage(HttpException http) {
        JsonNode body = http.errorBody();
        if (body != null && body.isObject()) {
            JsonNode msg = body.get("message");
            if (msg != null && msg.isTextual() && !msg.asText().trim().isEmpty()) {
                return msg.asText();
            }
            if (msg != null && msg.isObject() && msg.hasNonNull("message")) {
                return msg.get("message").asText();
            }
            if (body.hasNonNull("error")) {
                JsonNode err = body.get("error");
                if (err.isTextual()) {
                    return err.asText();
                }
                if (err.hasNonNull("message")) {
                    return err.get("message").asText();
                }
            }
        }
        String raw = http.rawBody();
        if (raw != null && !raw.trim().isEmpty()) {
            return raw.length() > 300 ? raw.substring(0, 300) : raw;
        }
        return "HTTP " + http.statusCode();
    }
}
