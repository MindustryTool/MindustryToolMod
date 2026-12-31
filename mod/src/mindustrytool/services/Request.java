package mindustrytool.services;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;

import arc.util.Log;
import arc.util.Nullable;
import mindustrytool.services.auth.AuthProvider;
import mindustrytool.utils.JsonUtils;

public final class Request {

    private static final AtomicLong THREAD_ID = new AtomicLong(0);
    private static final ExecutorService EXECUTOR = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable);
        thread.setName("Request-Worker-" + THREAD_ID.incrementAndGet());
        thread.setDaemon(true);
        return thread;
    });

    private static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(10);
    public static final String DEFAULT_USER_AGENT = "MindustryToolMod (+https://github.com/MindustryTool/MindustryToolMod)";

    private final String baseUrl;
    private final Duration timeout;
    private final AuthProvider authProvider;
    private final Map<String, String> headers;
    private final RetryStrategy retryStrategy;

    private Request(String baseUrl, Duration timeout, AuthProvider authProvider, Map<String, String> headers,
            @Nullable RetryStrategy retryStrategy) {
        this.baseUrl = baseUrl;
        this.timeout = timeout != null ? timeout : DEFAULT_TIMEOUT;
        this.authProvider = authProvider;
        this.headers = headers;
        this.retryStrategy = retryStrategy != null ? retryStrategy : RetryStrategy.defaultStrategy();
    }

    public RetryStrategy retryStrategy() {
        return retryStrategy;
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private String baseUrl;
        private Duration timeout;
        private AuthProvider authProvider;
        private final Map<String, String> headers = new LinkedHashMap<>();
        private RetryStrategy retryStrategy;

        public Builder header(String name, String value) {
            headers.put(name, value);
            return this;
        }

        public Builder baseUrl(String baseUrl) {
            this.baseUrl = baseUrl;
            return this;
        }

        public Builder timeout(Duration timeout) {
            this.timeout = timeout;
            return this;
        }

        public Builder authProvider(AuthProvider authProvider) {
            this.authProvider = authProvider;
            return this;
        }

        public Builder retryStrategy(@Nullable RetryStrategy retryStrategy) {
            this.retryStrategy = retryStrategy;
            return this;
        }

        public Builder noRetry() {
            this.retryStrategy = RetryStrategy.none();
            return this;
        }

        public Request build() {
            return new Request(baseUrl, timeout, authProvider, headers, retryStrategy);
        }
    }

    public RequestBuilder get(String url) {
        return new RequestBuilder(this, "GET", url);
    }

    public RequestBuilder post(String url) {
        return new RequestBuilder(this, "POST", url);
    }

    public RequestBuilder put(String url) {
        return new RequestBuilder(this, "PUT", url);
    }

    public RequestBuilder delete(String url) {
        return new RequestBuilder(this, "DELETE", url);
    }

    public static final class Response<T> {
        private final int statusCode;
        private final Map<String, List<String>> headers;
        private final T body;

        public Response(int statusCode, Map<String, List<String>> headers, T body) {
            this.statusCode = statusCode;
            this.headers = headers != null ? headers : Collections.emptyMap();
            this.body = body;
        }

        public int statusCode() {
            return statusCode;
        }

        public T body() {
            return body;
        }

        public Map<String, List<String>> headers() {
            return headers;
        }

        public String header(String name) {
            if (headers == null || name == null)
                return null;
            for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
                if (name.equalsIgnoreCase(entry.getKey())) {
                    List<String> values = entry.getValue();
                    return (values != null && !values.isEmpty()) ? values.get(0) : null;
                }
            }
            return null;
        }
    }

    @FunctionalInterface
    public interface BodyHandler<T> {
        T apply(InputStream stream) throws IOException;
    }

    public static final class BodyHandlers {
        private BodyHandlers() {
        }

        public static BodyHandler<String> ofString() {
            return stream -> {
                byte[] bytes = readAllBytes(stream);
                return new String(bytes, StandardCharsets.UTF_8);
            };
        }

        public static BodyHandler<byte[]> ofByteArray() {
            return Request::readAllBytes;
        }

        public static BodyHandler<File> ofFile(File target) {
            return stream -> {
                File parent = target.getParentFile();
                if (parent != null && !parent.exists()) {
                    parent.mkdirs();
                }
                byte[] buffer = new byte[8192];
                try (OutputStream out = new FileOutputStream(target)) {
                    int read;
                    while ((read = stream.read(buffer)) != -1) {
                        out.write(buffer, 0, read);
                    }
                }
                return target;
            };
        }

        public static BodyHandler<Stream<String>> ofLines() {
            return stream -> {
                BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
                return reader.lines().onClose(() -> {
                    try {
                        reader.close();
                    } catch (IOException ignored) {
                    }
                });
            };
        }
    }

    public static final class RequestBuilder {
        private final Request outer;
        private final String method;
        private final String url;
        private Duration timeoutOverride;
        private final Map<String, String> headers = new LinkedHashMap<>();
        private final Map<String, List<String>> queryParams = new LinkedHashMap<>();
        private byte[] bodyBytes;
        private boolean useAuth = true;
        private @Nullable RetryStrategy retryStrategyOverride;
        private @Nullable Boolean retryOverride;

        private RequestBuilder(Request outer, String method, String url) {
            this.outer = outer;
            this.method = method;
            this.url = url;
            this.headers.putAll(outer.headers);
        }

        public RequestBuilder header(String name, String value) {
            headers.put(name, value);
            return this;
        }

        public RequestBuilder timeout(Duration timeout) {
            this.timeoutOverride = timeout;
            return this;
        }

        public RequestBuilder query(String key, String value) {
            if (key == null)
                return this;
            if (value == null || value.isEmpty())
                return this;
            queryParams.computeIfAbsent(key, k -> new ArrayList<>()).add(value);
            return this;
        }

        public RequestBuilder query(String key, int value) {
            if (key == null)
                return this;
            queryParams.computeIfAbsent(key, k -> new ArrayList<>()).add(String.valueOf(value));
            return this;
        }

        public RequestBuilder query(String key, float value) {
            if (key == null)
                return this;
            queryParams.computeIfAbsent(key, k -> new ArrayList<>()).add(String.valueOf(value));
            return this;
        }

        public RequestBuilder query(String key, List<String> values) {
            if (key == null)
                return this;
            if (values == null || values.isEmpty())
                return this;
            List<String> existing = queryParams.computeIfAbsent(key, k -> new ArrayList<>());
            for (String v : values) {
                if (v != null && !v.isEmpty()) {
                    existing.add(v);
                }
            }
            return this;
        }

        public RequestBuilder query(Map<String, String> params) {
            if (params == null || params.isEmpty())
                return this;
            for (Map.Entry<String, String> entry : params.entrySet()) {
                String key = entry.getKey();
                if (key == null)
                    continue;
                String value = entry.getValue();
                if (value != null && !value.isEmpty()) {
                    queryParams.put(key, new ArrayList<>(Collections.singletonList(value)));
                } else {
                    queryParams.remove(key);
                }
            }
            return this;
        }

        private String buildQueryString() {
            if (queryParams.isEmpty())
                return "";
            StringBuilder sb = new StringBuilder(url.contains("?") ? "&" : "?");
            boolean first = true;
            for (Map.Entry<String, List<String>> entry : queryParams.entrySet()) {
                for (String value : entry.getValue()) {
                    if (!first)
                        sb.append("&");
                    first = false;
                    try {
                        sb.append(URLEncoder.encode(entry.getKey(), "UTF-8"));
                        sb.append("=");
                        sb.append(URLEncoder.encode(value, "UTF-8"));
                    } catch (Exception e) {
                        Log.err(e);
                    }
                }
            }
            return sb.toString();
        }

        public RequestBuilder body(String body) {
            this.bodyBytes = body != null ? body.getBytes(StandardCharsets.UTF_8) : new byte[0];
            return this;
        }

        public RequestBuilder json(String json) {
            this.bodyBytes = json != null ? json.getBytes(StandardCharsets.UTF_8) : new byte[0];
            headers.put("Content-Type", "application/json");
            return this;
        }

        public RequestBuilder bytes(byte[] bytes) {
            this.bodyBytes = bytes != null ? bytes : new byte[0];
            return this;
        }

        public RequestBuilder withoutAuth() {
            this.useAuth = false;
            return this;
        }

        public RequestBuilder retryStrategy(@Nullable RetryStrategy retryStrategy) {
            this.retryStrategyOverride = retryStrategy;
            return this;
        }

        public RequestBuilder retry(boolean retry) {
            this.retryOverride = retry;
            return this;
        }

        public RequestBuilder noRetry() {
            return retry(false);
        }

        public CompletableFuture<Response<String>> sendAsync() {
            return sendAsync(BodyHandlers.ofString());
        }

        public <T> CompletableFuture<Response<T>> sendAsync(BodyHandler<T> handler) {
            String queryString = buildQueryString();
            String effectiveUrl = !queryString.isEmpty() ? url + queryString : url;
            String resolvedUrl = resolveUrl(outer.baseUrl, effectiveUrl);
            Duration effectiveTimeout = timeoutOverride != null ? timeoutOverride : outer.timeout;
            RetryStrategy effectiveStrategy = resolveRetryStrategy();

            if (useAuth && outer.authProvider != null) {
                return outer.authProvider.refreshIfNeeded().thenCompose(v -> {
                    String token = outer.authProvider.getAccessToken();
                    if (token != null && !token.trim().isEmpty()) {
                        this.headers.put("Authorization", "Bearer " + token);
                    }
                    return executeAsync(resolvedUrl, effectiveTimeout, this.headers, handler, effectiveStrategy);
                });
            } else {
                return executeAsync(resolvedUrl, effectiveTimeout, this.headers, handler, effectiveStrategy);
            }
        }

        private RetryStrategy resolveRetryStrategy() {
            if (Boolean.FALSE.equals(retryOverride)) {
                return RetryStrategy.none();
            }
            RetryStrategy base = retryStrategyOverride != null ? retryStrategyOverride : outer.retryStrategy;
            if (Boolean.TRUE.equals(retryOverride)) {
                return (base instanceof DefaultRetryStrategy)
                        ? ((DefaultRetryStrategy) base).withRetryPost(true)
                        : (attempt, m, failure) -> base.nextRetryDelay(attempt, "GET", failure);
            }
            return base != null ? base : RetryStrategy.none();
        }

        private <T> CompletableFuture<Response<T>> executeAsync(
                String resolvedUrl, Duration effectiveTimeout, Map<String, String> headers, BodyHandler<T> handler,
                RetryStrategy strategy) {
            CompletableFuture<Response<T>> future = new CompletableFuture<>();
            EXECUTOR.execute(() -> {
                int attempt = 0;
                while (true) {
                    try {
                        Response<T> resp = executeSync(resolvedUrl, effectiveTimeout, headers, handler);
                        future.complete(resp);
                        return;
                    } catch (Throwable t) {
                        attempt++;
                        Duration delay = strategy != null ? strategy.nextRetryDelay(attempt, method, t) : null;
                        if (delay != null) {
                            long delayMillis = delay.toMillis();
                            if (delayMillis > 0) {
                                try {
                                    Thread.sleep(delayMillis);
                                } catch (InterruptedException ie) {
                                    Thread.currentThread().interrupt();
                                    future.completeExceptionally(t);
                                    return;
                                }
                            }
                            int status = (t instanceof HttpException) ? ((HttpException) t).statusCode() : -1;
                            Log.warn("Request @ @ failed (status: @), retrying attempt @ in @ms...",
                                    method, resolvedUrl, status, attempt, delayMillis);
                            continue;
                        }
                        future.completeExceptionally(t);
                        return;
                    }
                }
            });
            return future;
        }

        private <T> Response<T> executeSync(
                String resolvedUrl, Duration effectiveTimeout, Map<String, String> headers, BodyHandler<T> handler)
                throws IOException {
            URL targetUrl = new URL(resolvedUrl);
            HttpURLConnection conn = (HttpURLConnection) targetUrl.openConnection();
            conn.setRequestMethod(method);

            if (effectiveTimeout != null) {
                int timeoutMillis = (int) Math.min(effectiveTimeout.toMillis(), Integer.MAX_VALUE);
                conn.setConnectTimeout(timeoutMillis);
                conn.setReadTimeout(timeoutMillis);
            }

            conn.setInstanceFollowRedirects(true);

            boolean hasUserAgent = false;
            for (Map.Entry<String, String> header : headers.entrySet()) {
                if ("user-agent".equalsIgnoreCase(header.getKey())) {
                    hasUserAgent = true;
                }
                conn.setRequestProperty(header.getKey(), header.getValue());
            }
            if (!hasUserAgent) {
                conn.setRequestProperty("User-Agent", DEFAULT_USER_AGENT);
            }

            byte[] payload = bodyBytes;
            if ("POST".equals(method) || "PUT".equals(method) || (payload != null && payload.length > 0)) {
                byte[] toWrite = payload != null ? payload : new byte[0];
                conn.setDoOutput(true);
                conn.setFixedLengthStreamingMode(toWrite.length);
                try (OutputStream out = conn.getOutputStream()) {
                    if (toWrite.length > 0) {
                        out.write(toWrite);
                    }
                    out.flush();
                }
            }

            int statusCode = conn.getResponseCode();
            Map<String, List<String>> respHeaders = conn.getHeaderFields();

            if (statusCode < 200 || statusCode >= 400) {
                InputStream errIn = conn.getErrorStream();
                if (errIn == null) {
                    try {
                        errIn = conn.getInputStream();
                    } catch (IOException ignored) {
                    }
                }
                byte[] errBytes = errIn != null ? readAllBytes(errIn) : new byte[0];
                String rawBody = errBytes.length > 0 ? new String(errBytes, StandardCharsets.UTF_8) : null;
                JsonNode errorBody = parseErrorBody(rawBody);
                throw new HttpException(resolvedUrl, statusCode, errorBody, rawBody, respHeaders);
            }

            InputStream in;
            try {
                in = conn.getInputStream();
            } catch (IOException e) {
                in = new ByteArrayInputStream(new byte[0]);
            }
            if (in == null) {
                in = new ByteArrayInputStream(new byte[0]);
            }

            T body = handler.apply(in);
            return new Response<>(statusCode, respHeaders, body);
        }

        static @Nullable JsonNode parseErrorBody(@Nullable String rawBody) {
            if (rawBody == null || rawBody.trim().isEmpty()) {
                return null;
            }
            try {
                return JsonUtils.readTree(rawBody);
            } catch (Exception e) {
                return JsonNodeFactory.instance.textNode(rawBody);
            }
        }

        static String resolveUrl(String baseUrl, String url) {
            if (url == null)
                return baseUrl != null ? baseUrl : "";
            if (url.isEmpty())
                return baseUrl != null ? baseUrl : "";
            if (url.startsWith("http://") || url.startsWith("https://")) {
                return url;
            }
            if (baseUrl == null || baseUrl.isEmpty()) {
                return url;
            }

            if (url.startsWith("?") || url.startsWith("#")) {
                return baseUrl + url;
            }
            boolean baseEnds = baseUrl.endsWith("/");
            boolean urlStarts = url.startsWith("/");
            if (baseEnds && urlStarts) {
                return baseUrl + url.substring(1);
            }
            if (!baseEnds && !urlStarts) {
                return baseUrl + "/" + url;
            }
            return baseUrl + url;
        }
    }

    public static byte[] readAllBytes(InputStream in) throws IOException {
        if (in == null) {
            return new byte[0];
        }
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int n;
            while ((n = in.read(buffer)) != -1) {
                out.write(buffer, 0, n);
            }
            return out.toByteArray();
        } finally {
            try {
                in.close();
            } catch (IOException ignored) {
            }
        }
    }

    public static byte[] buildMultipartFormData(String boundary, String fieldName, String fileName, String contentType,
            byte[] fileBytes) {
        String CRLF = "\r\n";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            out.write(("--" + boundary + CRLF).getBytes(StandardCharsets.UTF_8));
            out.write(
                    ("Content-Disposition: form-data; name=\"" + fieldName + "\"; filename=\"" + fileName + "\"" + CRLF)
                            .getBytes(StandardCharsets.UTF_8));
            out.write(("Content-Type: " + contentType + CRLF).getBytes(StandardCharsets.UTF_8));
            out.write(CRLF.getBytes(StandardCharsets.UTF_8));
            out.write(fileBytes);
            out.write(CRLF.getBytes(StandardCharsets.UTF_8));
            out.write(("--" + boundary + "--" + CRLF).getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new RuntimeException("Failed to build multipart body", e);
        }
        return out.toByteArray();
    }

    public static byte[] buildMultipartBody(String boundary, byte[] fileBytes, String fileName, String hash) {
        String CRLF = "\r\n";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            out.write(("--" + boundary + CRLF).getBytes(StandardCharsets.UTF_8));
            out.write(("Content-Disposition: form-data; name=\"hash\"" + CRLF).getBytes(StandardCharsets.UTF_8));
            out.write(CRLF.getBytes(StandardCharsets.UTF_8));
            out.write((hash + CRLF).getBytes(StandardCharsets.UTF_8));

            out.write(("--" + boundary + CRLF).getBytes(StandardCharsets.UTF_8));
            out.write(("Content-Disposition: form-data; name=\"file\"; filename=\"" + fileName + "\"" + CRLF)
                    .getBytes(StandardCharsets.UTF_8));
            out.write(("Content-Type: application/octet-stream" + CRLF).getBytes(StandardCharsets.UTF_8));
            out.write(CRLF.getBytes(StandardCharsets.UTF_8));
            out.write(fileBytes);
            out.write(CRLF.getBytes(StandardCharsets.UTF_8));

            out.write(("--" + boundary + "--" + CRLF).getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new RuntimeException("Failed to build multipart body", e);
        }
        return out.toByteArray();
    }
}
