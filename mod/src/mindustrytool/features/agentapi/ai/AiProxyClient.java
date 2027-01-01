package mindustrytool.features.agentapi.ai;

import arc.func.Boolp;
import arc.util.Nullable;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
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
        public final @Nullable String providerProtocol;
        public final @Nullable String providerMetadataJson;

        public ProxyResponse(String content, List<AiChatMessage.ToolCall> toolCalls) {
            this(content, toolCalls, null, null, null, null);
        }

        public ProxyResponse(String content, List<AiChatMessage.ToolCall> toolCalls,
                @Nullable String model, @Nullable String finishReason) {
            this(content, toolCalls, model, finishReason, null, null);
        }

        public ProxyResponse(
                String content,
                List<AiChatMessage.ToolCall> toolCalls,
                @Nullable String model,
                @Nullable String finishReason,
                @Nullable String providerProtocol,
                @Nullable String providerMetadataJson) {
            this.content = content;
            this.toolCalls = toolCalls;
            this.model = model;
            this.finishReason = finishReason;
            this.providerProtocol = providerProtocol;
            this.providerMetadataJson = providerMetadataJson;
        }
    }

    static final class DataUrl {
        final String mimeType;
        final String base64Data;

        DataUrl(String mimeType, String base64Data) {
            this.mimeType = mimeType;
            this.base64Data = base64Data;
        }
    }

    static final class RequestTarget {
        final boolean byok;
        final String protocol;
        final String model;
        final String baseUrl;

        RequestTarget(boolean byok, String protocol, String model, String baseUrl) {
            this.byok = byok;
            this.protocol = protocol;
            this.model = model;
            this.baseUrl = baseUrl;
        }
    }

    interface TargetTransport {
        String complete(RequestTarget target, String requestJson) throws ProxyException;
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

    private final TargetTransport transport;
    private final @Nullable AgentApiConfig config;
    private final int maxRetries;
    private final long baseBackoffMs;

    public AiProxyClient() {
        this((AgentApiConfig) null);
    }

    public AiProxyClient(@Nullable AgentApiConfig config) {
        this(defaultTargetTransport(config), config, DEFAULT_MAX_RETRIES, DEFAULT_BASE_BACKOFF_MS);
    }

    public AiProxyClient(Transport transport) {
        this(transport, null, 0, 0L);
    }

    public AiProxyClient(Transport transport, int maxRetries, long baseBackoffMs) {
        this(transport, null, maxRetries, baseBackoffMs);
    }

    public AiProxyClient(Transport transport, @Nullable AgentApiConfig config, int maxRetries, long baseBackoffMs) {
        this((target, requestJson) -> transport.complete(requestJson), config, maxRetries, baseBackoffMs);
    }

    private AiProxyClient(TargetTransport transport, @Nullable AgentApiConfig config, int maxRetries,
            long baseBackoffMs) {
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
        RequestTarget target = resolveTarget();
        ObjectNode payload = OpenAiProtocol.buildPayload(
                messages, tools, target.byok ? target.model : null, maxTokens, temperature);
        return executeWithRetry(target, payload, messages.size(), cancelled, retryListener);
    }

    public ProxyResponse complete(
            String systemPrompt,
            String sessionSummary,
            List<AiChatMessage> history,
            boolean includeImages,
            @Nullable ArrayNode tools,
            int maxTokens,
            double temperature,
            Boolp cancelled,
            @Nullable RetryListener retryListener)
            throws ProxyException {
        RequestTarget target = resolveTarget();
        ObjectNode payload;
        int messageCount;
        if (AgentApiConfig.PROTOCOL_GEMINI.equals(target.protocol)) {
            payload = GeminiProtocol.buildRequest(
                    systemPrompt, sessionSummary, history, includeImages, tools, maxTokens, temperature);
            messageCount = payload.path("contents").size();
        } else if (AgentApiConfig.PROTOCOL_ANTHROPIC.equals(target.protocol)) {
            payload = AnthropicProtocol.buildRequest(
                    systemPrompt, sessionSummary, history, includeImages, tools, target.model, maxTokens, temperature);
            messageCount = payload.path("messages").size();
        } else {
            payload = OpenAiProtocol.buildRequest(
                    systemPrompt, sessionSummary, history, includeImages, tools,
                    target.byok ? target.model : null, target.baseUrl, maxTokens, temperature);
            messageCount = payload.path("messages").size();
        }
        return executeWithRetry(target, payload, messageCount, cancelled, retryListener);
    }

    private RequestTarget resolveTarget() {
        if (config == null || !config.isByok()) {
            return new RequestTarget(false, AgentApiConfig.PROTOCOL_OPENAI, "", Config.API_URL);
        }
        String protocol = config.activeProtocol();
        return new RequestTarget(true, protocol, config.effectiveModel(protocol), config.effectiveBaseUrl(protocol));
    }

    private ProxyResponse executeWithRetry(
            RequestTarget target,
            ObjectNode payload,
            int messageCount,
            Boolp cancelled,
            @Nullable RetryListener retryListener)
            throws ProxyException {
        String requestJson;
        try {
            requestJson = AgentApiJson.mapper().writeValueAsString(payload);
        } catch (Exception e) {
            throw new ProxyException(0, "Failed to serialize AI request: " + e.getMessage(),
                    formatCauseChain(e));
        }

        int payloadBytes = requestJson.getBytes(StandardCharsets.UTF_8).length;
        int maxAttempts = maxRetries + 1;
        long totalStartedNs = System.nanoTime();
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                String raw = transport.complete(target, requestJson);
                return parseResponse(target.protocol, raw);
            } catch (ProxyException e) {
                boolean canRetry = attempt < maxAttempts && e.isRetryable() && !cancelled.get();
                if (!canRetry) {
                    long elapsedMs = (System.nanoTime() - totalStartedNs) / 1_000_000L;
                    StringBuilder meta = new StringBuilder();
                    meta.append("Protocol: ").append(target.protocol).append('\n');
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
        return OpenAiProtocol.parseResponse(raw);
    }

    public static ProxyResponse parseResponse(String protocol, String raw) throws ProxyException {
        if (AgentApiConfig.PROTOCOL_GEMINI.equals(protocol)) {
            return GeminiProtocol.parseResponse(raw);
        }
        if (AgentApiConfig.PROTOCOL_ANTHROPIC.equals(protocol)) {
            return AnthropicProtocol.parseResponse(raw);
        }
        return OpenAiProtocol.parseResponse(raw);
    }

    private static TargetTransport defaultTargetTransport(@Nullable AgentApiConfig config) {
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
        return (target, requestJson) -> {
            String endpoint;
            Request.RequestBuilder request;
            if (target.byok && config != null) {
                String apiKey = config.effectiveApiKey(target.protocol);
                if (apiKey.isEmpty()) {
                    throw new ProxyException(401,
                            "Custom API key is empty for " + target.protocol + ". Set it in Settings -> Cloud tab.");
                }
                if (AgentApiConfig.PROTOCOL_GEMINI.equals(target.protocol)) {
                    endpoint = GeminiProtocol.endpoint(target.baseUrl, target.model);
                    request = directApi.post(endpoint)
                            .header("x-goog-api-key", apiKey);
                } else if (AgentApiConfig.PROTOCOL_ANTHROPIC.equals(target.protocol)) {
                    endpoint = AnthropicProtocol.endpoint(target.baseUrl);
                    request = directApi.post(endpoint)
                            .header("x-api-key", apiKey)
                            .header("anthropic-version", AnthropicProtocol.ANTHROPIC_VERSION);
                } else {
                    endpoint = OpenAiProtocol.endpoint(target.baseUrl);
                    request = directApi.post(endpoint)
                            .header("Authorization", "Bearer " + apiKey)
                            .header("HTTP-Referer", "https://mindustry-tool.com")
                            .header("X-Title", "MindustryTool");
                }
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

    static String extractHttpMessage(HttpException http) {
        JsonNode body = http.errorBody();
        JsonNode objectBody = body != null && body.isArray() && body.size() > 0 ? body.get(0) : body;
        if (objectBody != null && objectBody.isObject()) {
            JsonNode msg = objectBody.get("message");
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
            if (objectBody.hasNonNull("error")) {
                String formatted = formatErrorNode(objectBody.get("error"));
                if (!formatted.isEmpty()) {
                    return formatted;
                }
            }
            if (objectBody.hasNonNull("errors") && objectBody.get("errors").isArray()) {
                String formatted = formatArrayMessages(objectBody.get("errors"));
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

    static @Nullable JsonNode tryParseJson(@Nullable String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return null;
        }
        try {
            return AgentApiJson.mapper().readTree(raw);
        } catch (Exception e) {
            return null;
        }
    }

    static ObjectNode parseObjectOrWrap(@Nullable String raw) {
        JsonNode parsed = tryParseJson(raw);
        if (parsed != null && parsed.isObject()) {
            return (ObjectNode) parsed;
        }
        ObjectNode wrapped = AgentApiJson.nodes().objectNode();
        if (parsed != null) {
            wrapped.set("result", parsed);
        } else {
            wrapped.put("result", raw != null ? raw : "");
        }
        return wrapped;
    }

    static @Nullable DataUrl parseDataUrl(String dataUrl) {
        if (!dataUrl.startsWith("data:")) {
            return null;
        }
        int comma = dataUrl.indexOf(',');
        if (comma < 0) {
            return null;
        }
        String header = dataUrl.substring("data:".length(), comma);
        if (!header.endsWith(";base64")) {
            return null;
        }
        String mimeType = header.substring(0, header.length() - ";base64".length()).trim();
        if (mimeType.isEmpty()) {
            mimeType = "image/png";
        }
        String data = dataUrl.substring(comma + 1).trim();
        if (data.isEmpty()) {
            return null;
        }
        return new DataUrl(mimeType, data);
    }

    static String formatErrorNode(@Nullable JsonNode err) {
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

    static String truncate(String text, int maxChars) {
        return text.length() > maxChars ? text.substring(0, maxChars) + "..." : text;
    }
}
