package mindustrytool.features.agentapi.server;

import arc.func.Prov;
import arc.util.Log;
import arc.util.Nullable;
import com.fasterxml.jackson.databind.JsonNode;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import mindustrytool.features.agentapi.services.AgentCommandLog;
import mindustrytool.features.agentapi.services.AgentLogEntry;

public final class AgentHttpServer {

    public static final int MAX_BODY_BYTES = 1024 * 1024;
    public static final int MAX_HEADER_BYTES = 64 * 1024;
    public static final int SOCKET_TIMEOUT_MS = 15_000;
    public static final int WORKER_THREADS = 8;
    public static final int QUEUE_CAPACITY = 32;
    private static final int BACKLOG = 32;

    private final AgentApiRouter router;
    private final AgentMainThreadDispatcher dispatcher;
    private final AgentCommandLog commandLog;
    private final Prov<String> tokenProvider;
    private final Prov<Boolean> skipAuthProvider;
    private final int port;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private @Nullable ServerSocket serverSocket;
    private @Nullable ExecutorService executor;
    private @Nullable Thread acceptorThread;
    private volatile int boundPort;

    public AgentHttpServer(AgentApiRouter router, AgentMainThreadDispatcher dispatcher, AgentCommandLog commandLog,
            Prov<String> tokenProvider, int port) {
        this(router, dispatcher, commandLog, tokenProvider, () -> false, port);
    }

    public AgentHttpServer(AgentApiRouter router, AgentMainThreadDispatcher dispatcher, AgentCommandLog commandLog,
            Prov<String> tokenProvider, Prov<Boolean> skipAuthProvider, int port) {
        this.router = router;
        this.dispatcher = dispatcher;
        this.commandLog = commandLog;
        this.tokenProvider = tokenProvider;
        this.skipAuthProvider = skipAuthProvider;
        this.port = port;
        this.boundPort = port;
    }

    public void start() throws IOException {
        if (running.get()) {
            return;
        }
        ServerSocket socket = new ServerSocket();
        socket.setReuseAddress(true);
        try {
            socket.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), BACKLOG);
        } catch (IOException e) {
            closeQuietly(socket);
            throw e;
        }

        AtomicInteger index = new AtomicInteger();
        ExecutorService pool = new ThreadPoolExecutor(
                WORKER_THREADS,
                WORKER_THREADS,
                0L,
                TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(QUEUE_CAPACITY),
                runnable -> {
                    Thread thread = new Thread(runnable, "AgentApiHttp-" + index.incrementAndGet());
                    thread.setDaemon(true);
                    return thread;
                },
                new ThreadPoolExecutor.AbortPolicy());

        this.serverSocket = socket;
        this.executor = pool;
        this.boundPort = socket.getLocalPort();
        this.running.set(true);

        Thread acceptor = new Thread(() -> acceptLoop(socket, pool), "AgentApiHttp-Acceptor");
        acceptor.setDaemon(true);
        this.acceptorThread = acceptor;
        acceptor.start();
    }

    public void stop() {
        running.set(false);
        ServerSocket socket = serverSocket;
        serverSocket = null;
        if (socket != null) {
            closeQuietly(socket);
        }
        ExecutorService pool = executor;
        executor = null;
        if (pool != null) {
            pool.shutdownNow();
        }
        Thread acceptor = acceptorThread;
        acceptorThread = null;
        if (acceptor != null && acceptor != Thread.currentThread()) {
            acceptor.interrupt();
        }
    }

    public int port() {
        return boundPort;
    }

    private void acceptLoop(ServerSocket socket, ExecutorService pool) {
        while (running.get()) {
            Socket client;
            try {
                client = socket.accept();
            } catch (IOException e) {
                if (running.get()) {
                    Log.warn("Agent API accept failed: @", e.getMessage());
                }
                continue;
            }
            try {
                pool.execute(() -> handle(client));
            } catch (RejectedExecutionException e) {
                rejectBusy(client);
            }
        }
    }

    private void rejectBusy(Socket client) {
        try {
            client.setSoTimeout(1000);
            OutputStream output = client.getOutputStream();
            byte[] bytes = errorBytes(503, "server_busy", "Server worker queue is full", null);
            writeResponse(output, 503, "application/json; charset=utf-8", bytes, false);
            commandLog.append(new AgentLogEntry(System.currentTimeMillis(), "", "", "", 503, 0L,
                    new String(bytes, StandardCharsets.UTF_8)));
        } catch (Exception ignored) {
        } finally {
            closeQuietly(client);
        }
    }

    private void handle(Socket socket) {
        long start = System.currentTimeMillis();
        String method = "";
        String logPath = "";
        String token = tokenProvider.get();
        String argsSummary = "";
        int status = 500;
        String responsePreview = "";
        boolean shouldLog = true;

        try (Socket client = socket) {
            client.setSoTimeout(SOCKET_TIMEOUT_MS);
            BufferedInputStream input = new BufferedInputStream(client.getInputStream());
            OutputStream output = client.getOutputStream();
            try {
                HeaderState headerState = new HeaderState();
                String requestLine = readLine(input, headerState);
                if (requestLine == null) {
                    shouldLog = false;
                    return;
                }
                if (requestLine.isEmpty()) {
                    throw AgentApiException.badRequest("invalid_request", "Empty request line", null);
                }

                String[] requestParts = requestLine.split(" ");
                if (requestParts.length != 3 || requestParts[0].isEmpty() || requestParts[1].isEmpty()
                        || !requestParts[2].startsWith("HTTP/")) {
                    throw AgentApiException.badRequest("invalid_request", "Malformed HTTP request line", null);
                }
                method = requestParts[0].toUpperCase(Locale.ROOT);
                String target = requestParts[1];
                URI uri = parseTarget(target);
                String path = uri.getPath() != null ? uri.getPath() : "/";
                String query = uri.getRawQuery();
                logPath = query == null || query.isEmpty() ? path : path + "?" + query;
                argsSummary = query == null || query.isEmpty() ? "" : "query: " + query;

                Map<String, String> headers = readHeaders(input, headerState);

                boolean skipAuth = Boolean.TRUE.equals(skipAuthProvider.get());
                if (!skipAuth && !authorized(headers, token)) {
                    throw AgentApiException.forbidden("Missing or invalid bearer token");
                }

                Map<String, String> queryParams = AgentApiQuery.parse(query);
                byte[] rawBody = readBody(input, headers);
                JsonNode body = null;
                if (rawBody.length > 0) {
                    argsSummary = new String(rawBody, StandardCharsets.UTF_8);
                    try {
                        body = AgentApiJson.mapper().readTree(rawBody);
                    } catch (Exception e) {
                        throw AgentApiException.badRequest("invalid_json", "Request body is not valid JSON", null);
                    }
                }

                AgentApiRouter.Match match = router.resolve(method, path);
                if (match == null) {
                    throw AgentApiException.notFound("Unknown route: " + method + " " + path);
                }

                AgentApiCall call = new AgentApiCall(method, path, match.pathParams(), queryParams, body);
                AgentApiRoute route = match.route();
                AgentApiResult result = route.execution() == AgentApiExecution.WORKER
                        ? route.handler().handle(call)
                        : dispatcher.dispatch(route.handler(), call, route.timeoutMs());

                if (result.isBinary()) {
                    byte[] bytes = result.binary() != null ? result.binary() : new byte[0];
                    String contentType = result.contentType() != null
                            ? result.contentType()
                            : "application/octet-stream";
                    status = 200;
                    writeResponse(output, 200, contentType, bytes, false);
                    responsePreview = "[" + contentType + " " + bytes.length + " bytes]";
                } else {
                    Map<String, Object> envelope = new LinkedHashMap<>();
                    envelope.put("ok", true);
                    envelope.put("data", result.data());
                    byte[] bytes = AgentApiJson.mapper().writeValueAsBytes(envelope);
                    status = 200;
                    writeResponse(output, 200, "application/json; charset=utf-8", bytes, false);
                    responsePreview = new String(bytes, StandardCharsets.UTF_8);
                }
            } catch (AgentApiException e) {
                status = e.status();
                responsePreview = writeError(output, status, e.code(), e.getMessage(), e.details());
            } catch (SocketTimeoutException e) {
                status = 408;
                responsePreview = writeError(output, 408, "request_timeout", "Request read timed out", null);
            } catch (IOException e) {
                Log.debug("Agent API client disconnected during @ @: @", method, logPath, e.getMessage());
                status = status > 0 ? status : 499;
                responsePreview = "[client_disconnected]";
            } catch (Throwable t) {
                if (isClientDisconnect(t)) {
                    Log.debug("Agent API client disconnected during @ @: @", method, logPath, t.getMessage());
                    status = status > 0 ? status : 499;
                    responsePreview = "[client_disconnected]";
                } else {
                    Log.err("Agent API request failed: " + method + " " + logPath, t);
                    status = 500;
                    responsePreview = writeError(output, 500, "internal_error", "Internal server error", null);
                }
            }
        } catch (IOException ignored) {
            shouldLog = !method.isEmpty();
        } finally {
            if (shouldLog) {
                long duration = System.currentTimeMillis() - start;
                if (token != null && !token.isEmpty()) {
                    logPath = logPath.replace(token, "***");
                    argsSummary = argsSummary.replace(token, "***");
                    responsePreview = responsePreview.replace(token, "***");
                }
                commandLog.append(new AgentLogEntry(start, method, logPath, argsSummary, status, duration,
                        responsePreview));
            }
        }
    }

    private URI parseTarget(String target) {
        if (!target.startsWith("/")) {
            throw AgentApiException.badRequest("invalid_request", "Request target must start with '/'", null);
        }
        try {
            URI uri = new URI(target);
            if (uri.getPath() == null || uri.getPath().isEmpty()) {
                throw AgentApiException.badRequest("invalid_request", "Invalid request path", null);
            }
            return uri;
        } catch (URISyntaxException e) {
            throw AgentApiException.badRequest("invalid_request", "Malformed request URI", null);
        }
    }

    private Map<String, String> readHeaders(InputStream input, HeaderState state) throws IOException {
        Map<String, String> headers = new LinkedHashMap<>();
        String line;
        while ((line = readLine(input, state)) != null) {
            if (line.isEmpty()) {
                return headers;
            }
            int colon = line.indexOf(':');
            if (colon <= 0) {
                throw AgentApiException.badRequest("invalid_header", "Malformed HTTP header", null);
            }
            String name = line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
            String value = line.substring(colon + 1).trim();
            if ("content-length".equals(name)) {
                String existing = headers.get(name);
                if (existing != null && !existing.equals(value)) {
                    throw AgentApiException.badRequest("invalid_header", "Conflicting Content-Length headers", null);
                }
            }
            String existing = headers.get(name);
            headers.put(name, existing == null ? value : existing + ", " + value);
        }
        throw AgentApiException.badRequest("invalid_request", "Unexpected end of HTTP headers", null);
    }

    private @Nullable String readLine(InputStream input, HeaderState state) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream(128);
        int value = input.read();
        if (value == -1) {
            return null;
        }
        while (value != -1) {
            state.bytesRead++;
            if (state.bytesRead > MAX_HEADER_BYTES) {
                throw new AgentApiException(431, "headers_too_large", "HTTP headers exceed 64 KiB");
            }
            if (value == '\n') {
                byte[] bytes = line.toByteArray();
                int length = bytes.length > 0 && bytes[bytes.length - 1] == '\r' ? bytes.length - 1 : bytes.length;
                return new String(bytes, 0, length, StandardCharsets.ISO_8859_1);
            }
            line.write(value);
            value = input.read();
        }
        byte[] bytes = line.toByteArray();
        int length = bytes.length > 0 && bytes[bytes.length - 1] == '\r' ? bytes.length - 1 : bytes.length;
        return new String(bytes, 0, length, StandardCharsets.ISO_8859_1);
    }

    private @Nullable String readChunkLine(InputStream input) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream(64);
        int value = input.read();
        while (value != -1) {
            if (value == '\n') {
                byte[] bytes = line.toByteArray();
                int length = bytes.length > 0 && bytes[bytes.length - 1] == '\r' ? bytes.length - 1 : bytes.length;
                return new String(bytes, 0, length, StandardCharsets.ISO_8859_1);
            }
            if (line.size() >= MAX_HEADER_BYTES) {
                throw AgentApiException.badRequest("invalid_chunk", "Chunk line exceeds limit", null);
            }
            line.write(value);
            value = input.read();
        }
        return null;
    }

    private boolean authorized(Map<String, String> headers, @Nullable String token) {
        if (token == null || token.isEmpty()) {
            return false;
        }
        String header = headers.get("authorization");
        if (header == null) {
            return false;
        }
        return MessageDigest.isEqual(("Bearer " + token).getBytes(StandardCharsets.UTF_8),
                header.getBytes(StandardCharsets.UTF_8));
    }

    private byte[] readBody(InputStream input, Map<String, String> headers) throws IOException {
        String transferEncoding = headers.get("transfer-encoding");
        String contentLength = headers.get("content-length");
        boolean chunked = transferEncoding != null
                && transferEncoding.toLowerCase(Locale.ROOT).contains("chunked");

        if (chunked && contentLength != null) {
            throw AgentApiException.badRequest("invalid_request",
                    "Cannot combine Transfer-Encoding and Content-Length", null);
        }
        if (chunked) {
            return readChunkedBody(input);
        }
        if (contentLength == null) {
            return new byte[0];
        }
        long length;
        try {
            length = Long.parseLong(contentLength);
        } catch (NumberFormatException e) {
            throw AgentApiException.badRequest("invalid_header", "Invalid Content-Length header", null);
        }
        if (length < 0) {
            throw AgentApiException.badRequest("invalid_header", "Negative Content-Length header", null);
        }
        if (length > MAX_BODY_BYTES) {
            throw AgentApiException.tooLarge("Request body exceeds 1 MiB");
        }
        return readExact(input, (int) length);
    }

    private byte[] readChunkedBody(InputStream input) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        while (true) {
            String sizeLine = readChunkLine(input);
            if (sizeLine == null) {
                throw AgentApiException.badRequest("invalid_chunk", "Unexpected end of chunked body", null);
            }
            int semi = sizeLine.indexOf(';');
            String sizeToken = (semi >= 0 ? sizeLine.substring(0, semi) : sizeLine).trim();
            int chunkSize;
            try {
                chunkSize = Integer.parseInt(sizeToken, 16);
            } catch (NumberFormatException e) {
                throw AgentApiException.badRequest("invalid_chunk", "Invalid chunk size", null);
            }
            if (chunkSize < 0) {
                throw AgentApiException.badRequest("invalid_chunk", "Negative chunk size", null);
            }
            if (chunkSize == 0) {
                consumeTrailers(input);
                return output.toByteArray();
            }
            if (output.size() + chunkSize > MAX_BODY_BYTES) {
                throw AgentApiException.tooLarge("Request body exceeds 1 MiB");
            }
            byte[] chunk = readExact(input, chunkSize);
            output.write(chunk);
            String trailing = readChunkLine(input);
            if (trailing == null || !trailing.isEmpty()) {
                throw AgentApiException.badRequest("invalid_chunk", "Missing CRLF after chunk data", null);
            }
        }
    }

    private void consumeTrailers(InputStream input) throws IOException {
        String line;
        while ((line = readChunkLine(input)) != null) {
            if (line.isEmpty()) {
                return;
            }
        }
    }

    private byte[] readExact(InputStream input, int length) throws IOException {
        byte[] buffer = new byte[length];
        int offset = 0;
        while (offset < length) {
            int read = input.read(buffer, offset, length - offset);
            if (read == -1) {
                throw AgentApiException.badRequest("invalid_body", "Truncated request body", null);
            }
            offset += read;
        }
        return buffer;
    }

    private void writeResponse(OutputStream output, int status, String contentType, byte[] bytes,
            boolean unauthorized) throws IOException {
        StringBuilder header = new StringBuilder(192);
        header.append("HTTP/1.1 ").append(status).append(' ').append(reasonPhrase(status)).append("\r\n");
        if (unauthorized) {
            header.append("WWW-Authenticate: Bearer\r\n");
        }
        header.append("Content-Type: ").append(contentType).append("\r\n");
        header.append("Cache-Control: no-store\r\n");
        header.append("Content-Length: ").append(bytes.length).append("\r\n");
        header.append("Connection: close\r\n\r\n");
        output.write(header.toString().getBytes(StandardCharsets.ISO_8859_1));
        if (bytes.length > 0) {
            output.write(bytes);
        }
        output.flush();
    }

    private String writeError(OutputStream output, int status, String code, String message,
            @Nullable Object details) {
        byte[] bytes = errorBytes(status, code, message, details);
        try {
            writeResponse(output, status, "application/json; charset=utf-8", bytes, status == 401);
        } catch (IOException ignored) {
        }
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private byte[] errorBytes(int status, String code, String message, @Nullable Object details) {
        Map<String, Object> error = new LinkedHashMap<>();
        error.put("code", code);
        error.put("message", message != null ? message : code);
        if (details != null) {
            error.put("details", details);
        }
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("ok", false);
        envelope.put("error", error);
        try {
            return AgentApiJson.mapper().writeValueAsBytes(envelope);
        } catch (Exception e) {
            String fallback = "{\"ok\":false,\"error\":{\"code\":\"" + code + "\"}}";
            return fallback.getBytes(StandardCharsets.UTF_8);
        }
    }

    public static boolean isClientDisconnect(Throwable throwable) {
        Throwable cursor = throwable;
        while (cursor != null) {
            if (cursor instanceof SocketException) {
                return true;
            }
            if (cursor instanceof IOException) {
                String message = cursor.getMessage();
                if (message != null) {
                    String lower = message.toLowerCase(Locale.ROOT);
                    if (lower.contains("broken pipe")
                            || lower.contains("connection reset")
                            || lower.contains("connection was aborted")) {
                        return true;
                    }
                }
            }
            cursor = cursor.getCause();
        }
        return false;
    }

    private static String reasonPhrase(int status) {
        switch (status) {
            case 200:
                return "OK";
            case 400:
                return "Bad Request";
            case 401:
                return "Unauthorized";
            case 403:
                return "Forbidden";
            case 404:
                return "Not Found";
            case 408:
                return "Request Timeout";
            case 409:
                return "Conflict";
            case 413:
                return "Payload Too Large";
            case 429:
                return "Too Many Requests";
            case 431:
                return "Request Header Fields Too Large";
            case 500:
                return "Internal Server Error";
            case 503:
                return "Service Unavailable";
            case 504:
                return "Gateway Timeout";
            default:
                return "Status";
        }
    }

    private static void closeQuietly(Socket socket) {
        try {
            socket.close();
        } catch (IOException ignored) {
        }
    }

    private static void closeQuietly(ServerSocket socket) {
        try {
            socket.close();
        } catch (IOException ignored) {
        }
    }

    private static final class HeaderState {
        int bytesRead;
    }
}
