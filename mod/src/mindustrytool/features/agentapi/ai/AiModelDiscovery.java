package mindustrytool.features.agentapi.ai;

import arc.util.Nullable;
import com.fasterxml.jackson.databind.JsonNode;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import mindustrytool.features.agentapi.AgentApiConfig;
import mindustrytool.features.agentapi.server.AgentApiJson;
import mindustrytool.services.HttpException;
import mindustrytool.services.Request;

public final class AiModelDiscovery {

    public static final int MAX_CACHE_ENTRIES = 12;
    public static final int MAX_GEMINI_PAGES = 5;
    private static final Duration TIMEOUT = Duration.ofSeconds(20);

    public static final class ModelInfo {
        public final String id;
        public final String displayName;

        public ModelInfo(String id, @Nullable String displayName) {
            this.id = id;
            String trimmed = displayName != null ? displayName.trim() : "";
            this.displayName = trimmed.isEmpty() ? id : trimmed;
        }

        public String key() {
            return id;
        }
    }

    private static final Map<String, List<ModelInfo>> CACHE = new LinkedHashMap<String, List<ModelInfo>>(
            16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, List<ModelInfo>> eldest) {
            return size() > MAX_CACHE_ENTRIES;
        }
    };

    private static final Request HTTP = Request.builder()
            .timeout(TIMEOUT)
            .noRetry()
            .build();

    private AiModelDiscovery() {
    }

    public static @Nullable List<ModelInfo> getCached(String protocol, String baseUrl, String apiKey) {
        String key = cacheKey(protocol, baseUrl, apiKey);
        synchronized (CACHE) {
            return CACHE.get(key);
        }
    }

    public static void putCached(String protocol, String baseUrl, String apiKey, List<ModelInfo> models) {
        String key = cacheKey(protocol, baseUrl, apiKey);
        synchronized (CACHE) {
            CACHE.put(key, Collections.unmodifiableList(new ArrayList<>(models)));
        }
    }

    public static void clearCache() {
        synchronized (CACHE) {
            CACHE.clear();
        }
    }

    public static CompletableFuture<List<ModelInfo>> fetchModels(
            String protocol,
            String baseUrl,
            String apiKey,
            boolean forceRefresh) {
        String normalizedProtocol = AgentApiConfig.normalizeProtocol(protocol);
        String trimmedUrl = trimTrailingSlashes(baseUrl);
        String trimmedKey = apiKey != null ? apiKey.trim() : "";
        if (trimmedKey.isEmpty()) {
            CompletableFuture<List<ModelInfo>> failed = new CompletableFuture<>();
            failed.completeExceptionally(new IllegalArgumentException("API key is empty"));
            return failed;
        }
        if (!forceRefresh) {
            List<ModelInfo> cached = getCached(normalizedProtocol, trimmedUrl, trimmedKey);
            if (cached != null) {
                return CompletableFuture.completedFuture(cached);
            }
        }

        CompletableFuture<List<ModelInfo>> result = AgentApiConfig.PROTOCOL_GEMINI.equals(normalizedProtocol)
                ? fetchGeminiPages(trimmedUrl, trimmedKey, null, 0, new ArrayList<>())
                : fetchSinglePage(normalizedProtocol, trimmedUrl, trimmedKey);

        return result.thenApply(models -> {
            List<ModelInfo> normalized = normalizeAndSort(models);
            putCached(normalizedProtocol, trimmedUrl, trimmedKey, normalized);
            return normalized;
        });
    }

    private static CompletableFuture<List<ModelInfo>> fetchSinglePage(
            String protocol,
            String baseUrl,
            String apiKey) {
        String endpoint = modelsEndpoint(protocol, baseUrl);
        Request.RequestBuilder request = HTTP.get(endpoint)
                .withoutAuth()
                .timeout(TIMEOUT);
        if (AgentApiConfig.PROTOCOL_ANTHROPIC.equals(protocol)) {
            request.header("x-api-key", apiKey)
                    .header("anthropic-version", AnthropicProtocol.ANTHROPIC_VERSION);
        } else {
            request.header("Authorization", "Bearer " + apiKey)
                    .header("HTTP-Referer", "https://mindustry-tool.com")
                    .header("X-Title", "MindustryTool");
        }
        return request.sendAsync().thenApply(response -> parseModels(protocol, response.body()));
    }

    private static CompletableFuture<List<ModelInfo>> fetchGeminiPages(
            String baseUrl,
            String apiKey,
            @Nullable String pageToken,
            int pageIndex,
            List<ModelInfo> accumulator) {
        String endpoint = modelsEndpoint(AgentApiConfig.PROTOCOL_GEMINI, baseUrl);
        if (pageToken != null && !pageToken.isEmpty()) {
            endpoint = endpoint + "&pageToken=" + encodeQueryValue(pageToken);
        }
        return HTTP.get(endpoint)
                .withoutAuth()
                .timeout(TIMEOUT)
                .header("x-goog-api-key", apiKey)
                .sendAsync()
                .thenCompose(response -> {
                    String body = response.body();
                    accumulator.addAll(parseModels(AgentApiConfig.PROTOCOL_GEMINI, body));
                    String nextToken = extractNextPageToken(body);
                    if (nextToken != null && pageIndex + 1 < MAX_GEMINI_PAGES) {
                        return fetchGeminiPages(baseUrl, apiKey, nextToken, pageIndex + 1, accumulator);
                    }
                    return CompletableFuture.completedFuture(accumulator);
                });
    }

    public static String modelsEndpoint(String protocol, String baseUrl) {
        String clean = trimTrailingSlashes(baseUrl);
        String normalizedProtocol = AgentApiConfig.normalizeProtocol(protocol);
        if (AgentApiConfig.PROTOCOL_GEMINI.equals(normalizedProtocol)) {
            int modelsIdx = clean.indexOf("/models/");
            if (modelsIdx >= 0) {
                clean = clean.substring(0, modelsIdx);
            } else if (clean.endsWith("/models")) {
                clean = clean.substring(0, clean.length() - "/models".length());
            }
            if (!hasApiVersionSuffix(clean)) {
                clean = clean + "/v1beta";
            }
            return clean + "/models?pageSize=200";
        }
        if (AgentApiConfig.PROTOCOL_ANTHROPIC.equals(normalizedProtocol)) {
            if (clean.endsWith("/messages")) {
                clean = clean.substring(0, clean.length() - "/messages".length());
            }
            if (clean.endsWith("/models")) {
                return clean + "?limit=100";
            }
            return clean.endsWith("/v1") ? clean + "/models?limit=100" : clean + "/v1/models?limit=100";
        }
        if (clean.endsWith("/chat/completions")) {
            clean = clean.substring(0, clean.length() - "/chat/completions".length());
        }
        return clean.endsWith("/models") ? clean : clean + "/models";
    }

    public static List<ModelInfo> parseModels(String protocol, String raw) {
        JsonNode root;
        try {
            root = AgentApiJson.mapper().readTree(raw);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to parse models response: " + e.getMessage(), e);
        }
        List<ModelInfo> results = new ArrayList<>();
        String normalizedProtocol = AgentApiConfig.normalizeProtocol(protocol);
        if (AgentApiConfig.PROTOCOL_GEMINI.equals(normalizedProtocol)) {
            JsonNode models = root != null ? root.get("models") : null;
            if (models != null && models.isArray()) {
                for (JsonNode entry : models) {
                    JsonNode methods = entry.get("supportedGenerationMethods");
                    if (methods != null && methods.isArray() && !containsText(methods, "generateContent")) {
                        continue;
                    }
                    String rawName = entry.path("name").asText("").trim();
                    if (rawName.isEmpty()) {
                        continue;
                    }
                    String id = rawName.startsWith("models/") ? rawName.substring("models/".length()) : rawName;
                    String displayName = entry.path("displayName").asText("");
                    results.add(new ModelInfo(id, displayName));
                }
            }
            return results;
        }
        JsonNode data = root != null ? root.get("data") : null;
        if (data != null && data.isArray()) {
            for (JsonNode entry : data) {
                String id = entry.path("id").asText("").trim();
                if (id.isEmpty()) {
                    continue;
                }
                String displayName = AgentApiConfig.PROTOCOL_ANTHROPIC.equals(normalizedProtocol)
                        ? entry.path("display_name").asText("")
                        : entry.path("name").asText("");
                results.add(new ModelInfo(id, displayName));
            }
        }
        return results;
    }

    public static @Nullable String extractNextPageToken(String raw) {
        JsonNode root = AiProxyClient.tryParseJson(raw);
        if (root == null || !root.hasNonNull("nextPageToken")) {
            return null;
        }
        String token = root.get("nextPageToken").asText("").trim();
        return token.isEmpty() ? null : token;
    }

    public static List<ModelInfo> normalizeAndSort(List<ModelInfo> models) {
        Map<String, ModelInfo> unique = new LinkedHashMap<>();
        for (ModelInfo info : models) {
            if (info == null || info.id.trim().isEmpty()) {
                continue;
            }
            ModelInfo existing = unique.get(info.id);
            if (existing == null
                    || (existing.displayName.equals(existing.id) && !info.displayName.equals(info.id))) {
                unique.put(info.id, info);
            }
        }
        List<ModelInfo> sorted = new ArrayList<>(unique.values());
        Collections.sort(sorted, Comparator.comparing(m -> m.id.toLowerCase(Locale.ROOT)));
        return sorted;
    }

    public static String describeError(Throwable error) {
        Throwable cause = error != null && error.getCause() != null ? error.getCause() : error;
        if (cause instanceof HttpException) {
            HttpException http = (HttpException) cause;
            String extracted = AiProxyClient.extractHttpMessage(http);
            String prefix = "HTTP " + http.statusCode();
            return extracted.startsWith(prefix) ? extracted : prefix + ": " + extracted;
        }
        if (cause == null) {
            return "Unknown error";
        }
        String message = cause.getMessage();
        return message != null && !message.trim().isEmpty() ? message.trim() : cause.getClass().getSimpleName();
    }

    static String cacheKey(String protocol, String baseUrl, String apiKey) {
        return AgentApiConfig.normalizeProtocol(protocol)
                + "\n" + trimTrailingSlashes(baseUrl)
                + "\n" + sha256Hex(apiKey != null ? apiKey.trim() : "");
    }

    private static boolean containsText(JsonNode array, String expected) {
        for (JsonNode item : array) {
            if (expected.equals(item.asText(""))) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasApiVersionSuffix(String baseUrl) {
        int slash = baseUrl.lastIndexOf('/');
        if (slash < 0 || slash == baseUrl.length() - 1) {
            return false;
        }
        String last = baseUrl.substring(slash + 1);
        return last.startsWith("v1") || last.startsWith("v2");
    }

    private static String trimTrailingSlashes(String raw) {
        String trimmed = raw != null ? raw.trim() : "";
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }

    private static String encodeQueryValue(String value) {
        try {
            return URLEncoder.encode(value, "UTF-8");
        } catch (Exception e) {
            return value;
        }
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                int v = b & 0xFF;
                sb.append(Character.forDigit(v >>> 4, 16));
                sb.append(Character.forDigit(v & 0x0F, 16));
            }
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(value.hashCode());
        }
    }
}
