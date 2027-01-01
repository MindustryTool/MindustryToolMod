package mindustrytool.features.agentapi.ai;

import arc.func.Boolp;
import arc.util.Nullable;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;
import mindustrytool.Config;
import mindustrytool.features.agentapi.AgentApiConfig;
import mindustrytool.features.agentapi.server.AgentApiJson;
import mindustrytool.services.HttpException;
import mindustrytool.services.Request;
import mindustrytool.services.auth.MindustryAuthProvider;

public final class AiProxyClient {

    public static final int DEFAULT_MAX_RETRIES = 10;
    public static final long DEFAULT_BASE_BACKOFF_MS = 1000L;
    public static final long MAX_BACKOFF_MS = 8000L;

    public interface RetryListener {
        void onRetry(int attempt, int maxRetries, long delayMs, ProxyException error);
    }

    public static final class ProxyResponse {
        public final String content;
        public final List<AiChatMessage.ToolCall> toolCalls;
        public final @Nullable String model;
        public final @Nullable String finishReason;

        public ProxyResponse(String content, List<AiChatMessage.ToolCall> toolCalls) {
            this(content, toolCalls, null, null);
        }

        public ProxyResponse(String content, List<AiChatMessage.ToolCall> toolCalls,
                @Nullable String model, @Nullable String finishReason) {
            this.content = content;
            this.toolCalls = toolCalls;
            this.model = model;
            this.finishReason = finishReason;
        }
    }

    public static final class ProxyException extends Exception {
        public final int statusCode;
        public final String details;

        public ProxyException(int statusCode, String message) {
            this(statusCode, message, "");
        }

        public ProxyException(int statusCode, String message, @Nullable String details) {
            super(message);
            this.statusCode = statusCode;
            this.details = details != null ? details : "";
        }

        public boolean isVisionUnsupported() {
            if (statusCode != 400 && statusCode != 415 && statusCode != 422) {
                return false;
            }
            String lower = getMessage() != null ? getMessage().toLowerCase(Locale.ROOT) : "";
            return lower.contains("image") || lower.contains("vision") || lower.contains("multimodal")
                    || lower.contains("modality") || lower.contains("content");
        }

        public boolean isRetryable() {
            return statusCode == 0 || statusCode == 408 || statusCode == 429
                    || statusCode == 500 || statusCode == 502 || statusCode == 503 || statusCode == 504;
        }
    }

    public interface Transport {
        String complete(String requestJson) throws ProxyException;
    }

    private final Transport transport;
    private final @Nullable AgentApiConfig config;
    private final int maxRetries;
    private final long baseBackoffMs;

    public AiProxyClient() {
        this((AgentApiConfig) null);
    }

    public AiProxyClient(@Nullable AgentApiConfig config) {
        this(defaultTransport(config), config, DEFAULT_MAX_RETRIES, DEFAULT_BASE_BACKOFF_MS);
    }

    public AiProxyClient(Transport transport) {
        this(transport, null, 0, 0L);
    }

    public AiProxyClient(Transport transport, int maxRetries, long baseBackoffMs) {
        this(transport, null, maxRetries, baseBackoffMs);
    }

    public AiProxyClient(Transport transport, @Nullable AgentApiConfig config, int maxRetries, long baseBackoffMs) {
        this.transport = transport;
        this.config = config;
        this.maxRetries = Math.max(0, maxRetries);
        this.baseBackoffMs = Math.max(0L, baseBackoffMs);
    }

    public ProxyResponse complete(ArrayNode messages, @Nullable ArrayNode tools, int maxTokens, double temperature)
            throws ProxyException {
        return complete(messages, tools, maxTokens, temperature, () -> false, null);
    }

    public ProxyResponse complete(
            ArrayNode messages,
            @Nullable ArrayNode tools,
            int maxTokens,
            double temperature,
            Boolp cancelled,
            @Nullable RetryListener retryListener)
            throws ProxyException {
        ObjectNode payload = AgentApiJson.nodes().objectNode();
        if (config != null && config.isByok()) {
            payload.put("model", config.effectiveModel());
        }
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
            throw new ProxyException(0, "Failed to serialize AI request: " + e.getMessage(),
                    formatCauseChain(e));
        }

        int payloadBytes = requestJson.getBytes(StandardCharsets.UTF_8).length;
        int messageCount = messages.size();
        int maxAttempts = maxRetries + 1;
        long totalStartedNs = System.nanoTime();
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                String raw = transport.complete(requestJson);
                return parseResponse(raw);
            } catch (ProxyException e) {
                boolean canRetry = attempt < maxAttempts && e.isRetryable() && !cancelled.get();
                if (!canRetry) {
                    long elapsedMs = (System.nanoTime() - totalStartedNs) / 1_000_000L;
                    StringBuilder meta = new StringBuilder();
                    if (e.statusCode > 0) {
                        meta.append("HTTP status: ").append(e.statusCode).append('\n');
                    }
                    meta.append("Attempts: ").append(attempt).append('/').append(maxAttempts).append('\n');
                    meta.append("Messages sent: ").append(messageCount).append('\n');
                    meta.append("Payload bytes: ").append(payloadBytes).append('\n');
                    meta.append("Elapsed ms: ").append(elapsedMs);
                    if (!e.details.isEmpty()) {
                        meta.append('\n').append(e.details);
                    }
                    throw new ProxyException(e.statusCode, e.getMessage(), meta.toString());
                }
                long delayMs = computeBackoffMs(attempt);
                if (retryListener != null) {
                    retryListener.onRetry(attempt, maxRetries, delayMs, e);
                }
                if (!sleepInterruptibly(delayMs, cancelled)) {
                    throw new ProxyException(0, "Cancelled during retry backoff");
                }
            }
        }
        throw new ProxyException(0, "AI request exhausted retries");
    }

    private long computeBackoffMs(int failedAttempt) {
        if (baseBackoffMs <= 0L) {
            return 0L;
        }
        long exp = baseBackoffMs * (1L << Math.min(failedAttempt - 1, 6));
        long capped = Math.min(exp, MAX_BACKOFF_MS);
        long jitter = baseBackoffMs >= 100L ? ThreadLocalRandom.current().nextLong(0L, 300L) : 0L;
        return Math.min(MAX_BACKOFF_MS, capped + jitter);
    }

    private static boolean sleepInterruptibly(long delayMs, Boolp cancelled) {
        long deadline = System.currentTimeMillis() + delayMs;
        while (true) {
            if (cancelled.get()) {
                return false;
            }
            long remaining = deadline - System.currentTimeMillis();
            if (remaining <= 0L) {
                return true;
            }
            try {
                Thread.sleep(Math.min(remaining, 100L));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
    }

    public static ProxyResponse parseResponse(String raw) throws ProxyException {
        try {
            JsonNode root = AgentApiJson.mapper().readTree(raw);
            if (root != null && root.hasNonNull("error")) {
                JsonNode errNode = root.get("error");
                int code = errNode.isObject() ? errNode.path("code").asInt(502) : 502;
                String errMessage = formatErrorNode(errNode);
                String summary = errMessage.isEmpty() ? "AI upstream returned error" : errMessage;
                throw new ProxyException(code, summary, "Raw body:\n" + truncate(raw, 1200));
            }
            JsonNode choices = root.path("choices");
            if (!choices.isArray() || choices.size() == 0) {
                String model = root.hasNonNull("model") ? root.get("model").asText() : "unknown";
                throw new ProxyException(502,
                        "AI response contained no choices (model=" + model + ")",
                        "Raw body:\n" + truncate(raw, 1200));
            }
            JsonNode first = choices.get(0);
            JsonNode message = first.path("message");
            String model = root.hasNonNull("model") ? root.get("model").asText() : null;
            String finishReason = first.hasNonNull("finish_reason") ? first.get("finish_reason").asText() : null;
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
            return new ProxyResponse(content, calls, model, finishReason);
        } catch (ProxyException e) {
            throw e;
        } catch (Exception e) {
            throw new ProxyException(502,
                    "Failed to parse AI response: " + e.getClass().getSimpleName() + ": " + e.getMessage(),
                    "Raw body:\n" + truncate(raw != null ? raw : "", 1200));
        }
    }

    private static Transport defaultTransport(@Nullable AgentApiConfig config) {
        Request proxyApi = Request.builder()
                .baseUrl(Config.API_URL)
                .timeout(Duration.ofSeconds(75))
                .authProvider(MindustryAuthProvider.getInstance())
                .noRetry()
                .build();
        Request directApi = Request.builder()
                .timeout(Duration.ofSeconds(75))
                .noRetry()
                .build();
        return requestJson -> {
            boolean byok = config != null && config.isByok();
            String endpoint;
            Request.RequestBuilder request;
            if (byok) {
                String apiKey = config.effectiveApiKey();
                if (apiKey.isEmpty()) {
                    throw new ProxyException(401, "Custom API key is empty. Set it in Settings -> Cloud tab.");
                }
                String base = config.effectiveBaseUrl();
                endpoint = base.endsWith("/chat/completions") ? base : base + "/chat/completions";
                request = directApi.post(endpoint)
                        .header("Authorization", "Bearer " + apiKey)
                        .header("HTTP-Referer", "https://mindustry-tool.com")
                        .header("X-Title", "MindustryTool");
            } else {
                endpoint = Config.API_URL + "/ai/chat/completions";
                request = proxyApi.post("/ai/chat/completions");
            }
            try {
                return request
                        .json(requestJson)
                        .timeout(Duration.ofSeconds(75))
                        .sendAsync()
                        .get()
                        .body();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new ProxyException(0, "Interrupted while waiting for AI response");
            } catch (Exception e) {
                Throwable cause = e.getCause() != null ? e.getCause() : e;
                if (cause instanceof HttpException) {
                    HttpException http = (HttpException) cause;
                    String extracted = extractHttpMessage(http);
                    String prefix = "HTTP " + http.statusCode();
                    String message = extracted.startsWith(prefix) ? extracted : prefix + ": " + extracted;
                    StringBuilder details = new StringBuilder();
                    details.append("Endpoint: ").append(endpoint);
                    String raw = http.rawBody();
                    if (raw != null && !raw.trim().isEmpty()) {
                        details.append("\nRaw response:\n").append(truncate(raw, 1200));
                    }
                    throw new ProxyException(http.statusCode(), message, details.toString());
                }
                String causeMessage = cause.getMessage() != null && !cause.getMessage().trim().isEmpty()
                        ? cause.getClass().getSimpleName() + ": " + cause.getMessage()
                        : cause.getClass().getSimpleName();
                String details = "Endpoint: " + endpoint + "\nCause chain: " + formatCauseChain(cause);
                throw new ProxyException(0, causeMessage, details);
            }
        };
    }

    private static String extractHttpMessage(HttpException http) {
        JsonNode body = http.errorBody();
        if (body != null && body.isObject()) {
            JsonNode msg = body.get("message");
            if (msg != null && msg.isTextual() && !msg.asText().trim().isEmpty()) {
                return msg.asText().trim();
            }
            if (msg != null && msg.isObject() && msg.hasNonNull("message")) {
                String nested = msg.get("message").asText("").trim();
                if (!nested.isEmpty()) {
                    return nested;
                }
            }
            if (msg != null && msg.isArray() && msg.size() > 0) {
                return formatArrayMessages(msg);
            }
            if (body.hasNonNull("error")) {
                String formatted = formatErrorNode(body.get("error"));
                if (!formatted.isEmpty()) {
                    return formatted;
                }
            }
            if (body.hasNonNull("errors") && body.get("errors").isArray()) {
                String formatted = formatArrayMessages(body.get("errors"));
                if (!formatted.isEmpty()) {
                    return formatted;
                }
            }
        }
        String raw = http.rawBody();
        if (raw != null && !raw.trim().isEmpty()) {
            return truncate(raw.trim(), 400);
        }
        return "HTTP " + http.statusCode();
    }

    private static String formatErrorNode(JsonNode err) {
        if (err == null || err.isNull()) {
            return "";
        }
        if (err.isTextual()) {
            return err.asText().trim();
        }
        if (!err.isObject()) {
            return err.toString();
        }
        StringBuilder sb = new StringBuilder();
        String msg = err.path("message").asText("").trim();
        if (!msg.isEmpty()) {
            sb.append(msg);
        }
        JsonNode meta = err.get("metadata");
        if (meta != null && meta.isObject()) {
            String provider = meta.path("provider_name").asText("").trim();
            if (!provider.isEmpty()) {
                if (sb.length() > 0) {
                    sb.append(" | ");
                }
                sb.append("provider=").append(provider);
            }
            String raw = meta.path("raw").asText("").trim();
            if (!raw.isEmpty()) {
                if (sb.length() > 0) {
                    sb.append(" | ");
                }
                sb.append("raw=").append(truncate(raw, 400));
            }
        }
        return sb.toString();
    }

    private static String formatArrayMessages(JsonNode arr) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < arr.size() && i < 5; i++) {
            JsonNode item = arr.get(i);
            String text = item.isTextual() ? item.asText() : item.path("message").asText(item.toString());
            if (!text.trim().isEmpty()) {
                if (sb.length() > 0) {
                    sb.append("; ");
                }
                sb.append(text.trim());
            }
        }
        return sb.toString();
    }

    private static String formatCauseChain(Throwable error) {
        StringBuilder sb = new StringBuilder();
        Throwable current = error;
        int depth = 0;
        while (current != null && depth < 5) {
            if (sb.length() > 0) {
                sb.append(" -> ");
            }
            sb.append(current.getClass().getSimpleName());
            if (current.getMessage() != null && !current.getMessage().trim().isEmpty()) {
                sb.append(": ").append(current.getMessage().trim());
            }
            current = current.getCause();
            depth++;
        }
        return sb.toString();
    }

    private static String truncate(String text, int maxChars) {
        return text.length() > maxChars ? text.substring(0, maxChars) + "..." : text;
    }
}
