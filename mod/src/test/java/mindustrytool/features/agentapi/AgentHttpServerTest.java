package mindustrytool.features.agentapi;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import mindustrytool.features.agentapi.server.AgentApiExecution;
import mindustrytool.features.agentapi.server.AgentApiJson;
import mindustrytool.features.agentapi.server.AgentApiResult;
import mindustrytool.features.agentapi.server.AgentApiRoute;
import mindustrytool.features.agentapi.server.AgentApiRouter;
import mindustrytool.features.agentapi.server.AgentHttpServer;
import mindustrytool.features.agentapi.server.AgentMainThreadDispatcher;
import mindustrytool.features.agentapi.services.AgentCommandLog;
import mindustrytool.features.agentapi.services.AgentLogEntry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import solim.test.ArcTestEnv;

class AgentHttpServerTest extends ArcTestEnv {

    private static final String TOKEN = "test-secret-token-12345";
    private static final byte[] PNG_BYTES = new byte[] { (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A };

    @TempDir
    File tempDir;

    private AgentCommandLog commandLog;
    private AgentHttpServer server;
    private AtomicBoolean skipAuth;

    @BeforeEach
    void startServer() throws IOException {
        skipAuth = new AtomicBoolean(false);
        commandLog = new AgentCommandLog(tempDir);
        commandLog.open();

        AgentApiRouter router = new AgentApiRouter();
        router.register(AgentApiRoute.builder()
                .method("GET")
                .path("/echo")
                .summary("Echo query param")
                .execution(AgentApiExecution.WORKER)
                .batchable(false)
                .handler(call -> {
                    Map<String, Object> data = new LinkedHashMap<>();
                    data.put("q", call.queryString("q", ""));
                    return AgentApiResult.ok(data);
                })
                .build());
        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/echo")
                .summary("Echo JSON body")
                .execution(AgentApiExecution.WORKER)
                .batchable(false)
                .handler(call -> {
                    ObjectNode body = call.bodyObject();
                    Map<String, Object> data = new LinkedHashMap<>();
                    data.put("msg", body.path("msg").asText(""));
                    return AgentApiResult.ok(data);
                })
                .build());
        router.register(AgentApiRoute.builder()
                .method("GET")
                .path("/shot")
                .summary("Binary PNG")
                .execution(AgentApiExecution.WORKER)
                .batchable(false)
                .handler(call -> AgentApiResult.binary(PNG_BYTES, "image/png"))
                .build());

        server = new AgentHttpServer(router, new AgentMainThreadDispatcher(), commandLog, () -> TOKEN,
                skipAuth::get, 0);
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop();
        commandLog.flush();
        commandLog.close();
    }

    @Test
    void rejectsUnauthorizedAndRedactsTokenInLogs() throws Exception {
        RawResponse resp = sendRaw("GET /echo?q=" + TOKEN + " HTTP/1.1\r\n"
                + "Host: 127.0.0.1\r\n"
                + "Authorization: Bearer wrong-token\r\n"
                + "\r\n");

        assertEquals(401, resp.status);
        assertEquals("Bearer", resp.headers.get("www-authenticate"));
        JsonNode json = AgentApiJson.mapper().readTree(resp.body);
        assertFalse(json.path("ok").asBoolean());
        assertEquals("unauthorized", json.path("error").path("code").asText());

        List<AgentLogEntry> entries = awaitLogEntries(1);
        assertEquals(1, entries.size());
        assertEquals(401, entries.get(0).status());
        assertFalse(entries.get(0).path().contains(TOKEN));
        assertFalse(entries.get(0).argsSummary().contains(TOKEN));
    }

    @Test
    void servesGetPostJsonAndBinaryResponses() throws Exception {
        RawResponse getResp = sendRaw("GET /echo?q=hello%20world HTTP/1.1\r\n"
                + "Host: 127.0.0.1\r\n"
                + "Authorization: Bearer " + TOKEN + "\r\n"
                + "\r\n");
        assertEquals(200, getResp.status);
        assertEquals("no-store", getResp.headers.get("cache-control"));
        assertEquals("close", getResp.headers.get("connection"));
        JsonNode getJson = AgentApiJson.mapper().readTree(getResp.body);
        assertTrue(getJson.path("ok").asBoolean());
        assertEquals("hello world", getJson.path("data").path("q").asText());

        byte[] payload = "{\"msg\":\"from-post\"}".getBytes(StandardCharsets.UTF_8);
        RawResponse postResp = sendRaw("POST /echo HTTP/1.1\r\n"
                + "Host: 127.0.0.1\r\n"
                + "Authorization: Bearer " + TOKEN + "\r\n"
                + "Content-Type: application/json\r\n"
                + "Content-Length: " + payload.length + "\r\n"
                + "\r\n"
                + new String(payload, StandardCharsets.UTF_8));
        assertEquals(200, postResp.status);
        JsonNode postJson = AgentApiJson.mapper().readTree(postResp.body);
        assertEquals("from-post", postJson.path("data").path("msg").asText());

        RawResponse binResp = sendRaw("GET /shot HTTP/1.1\r\n"
                + "Host: 127.0.0.1\r\n"
                + "Authorization: Bearer " + TOKEN + "\r\n"
                + "\r\n");
        assertEquals(200, binResp.status);
        assertEquals("image/png", binResp.headers.get("content-type"));
        assertArrayEquals(PNG_BYTES, binResp.body);
    }

    @Test
    void supportsChunkedRequestBodies() throws Exception {
        String part1 = "{\"msg\":\"chun";
        String part2 = "ked-ok\"}";
        String chunked = Integer.toHexString(part1.length()) + "\r\n" + part1 + "\r\n"
                + Integer.toHexString(part2.length()) + "\r\n" + part2 + "\r\n"
                + "0\r\n\r\n";

        RawResponse resp = sendRaw("POST /echo HTTP/1.1\r\n"
                + "Host: 127.0.0.1\r\n"
                + "Authorization: Bearer " + TOKEN + "\r\n"
                + "Transfer-Encoding: chunked\r\n"
                + "\r\n"
                + chunked);

        assertEquals(200, resp.status);
        JsonNode json = AgentApiJson.mapper().readTree(resp.body);
        assertEquals("chunked-ok", json.path("data").path("msg").asText());
    }

    @Test
    void enforcesBodyHeaderAndRequestLimits() throws Exception {
        RawResponse tooLarge = sendRaw("POST /echo HTTP/1.1\r\n"
                + "Host: 127.0.0.1\r\n"
                + "Authorization: Bearer " + TOKEN + "\r\n"
                + "Content-Length: " + (AgentHttpServer.MAX_BODY_BYTES + 1) + "\r\n"
                + "\r\n");
        assertEquals(413, tooLarge.status);

        StringBuilder hugeHeader = new StringBuilder();
        for (int i = 0; i < AgentHttpServer.MAX_HEADER_BYTES + 64; i++) {
            hugeHeader.append('a');
        }
        RawResponse headerTooLarge = sendRaw("GET /echo HTTP/1.1\r\n"
                + "X-Huge: " + hugeHeader + "\r\n"
                + "\r\n");
        assertEquals(431, headerTooLarge.status);

        RawResponse malformed = sendRaw("BADREQUEST\r\n\r\n");
        assertEquals(400, malformed.status);

        RawResponse missingRoute = sendRaw("GET /nope HTTP/1.1\r\n"
                + "Authorization: Bearer " + TOKEN + "\r\n"
                + "\r\n");
        assertEquals(404, missingRoute.status);
    }

    @Test
    void bypassesAuthWhenSkipAuthToggledOnAndRedactsToken() throws Exception {
        skipAuth.set(true);
        RawResponse allowed = sendRaw("GET /echo?q=" + TOKEN + " HTTP/1.1\r\n"
                + "Host: 127.0.0.1\r\n"
                + "\r\n");
        assertEquals(200, allowed.status);
        List<AgentLogEntry> entries = awaitLogEntries(1);
        assertFalse(entries.get(0).path().contains(TOKEN));
        assertFalse(entries.get(0).argsSummary().contains(TOKEN));
        assertFalse(entries.get(0).responsePreview().contains(TOKEN));

        skipAuth.set(false);
        RawResponse rejected = sendRaw("GET /echo?q=hi HTTP/1.1\r\n"
                + "Host: 127.0.0.1\r\n"
                + "\r\n");
        assertEquals(401, rejected.status);
    }

    @Test
    void stopsAndRestartsCleanlyOnSamePort() throws Exception {
        int port = server.port();
        server.stop();

        AgentApiRouter router = new AgentApiRouter();
        router.register(AgentApiRoute.builder()
                .method("GET")
                .path("/ping")
                .summary("Ping")
                .execution(AgentApiExecution.WORKER)
                .batchable(false)
                .handler(call -> AgentApiResult.ok("pong"))
                .build());
        AgentHttpServer restarted = new AgentHttpServer(router, new AgentMainThreadDispatcher(), commandLog,
                () -> TOKEN, port);
        restarted.start();
        try {
            RawResponse resp = sendRawTo(port, "GET /ping HTTP/1.1\r\n"
                    + "Authorization: Bearer " + TOKEN + "\r\n"
                    + "\r\n");
            assertEquals(200, resp.status);
            JsonNode json = AgentApiJson.mapper().readTree(resp.body);
            assertEquals("pong", json.path("data").asText());
        } finally {
            restarted.stop();
        }
    }

    private List<AgentLogEntry> awaitLogEntries(int expectedCount) throws InterruptedException {
        Object monitor = new Object();
        AgentCommandLog.Listener listener = new AgentCommandLog.Listener() {
            @Override
            public void onEntry(AgentLogEntry entry) {
                synchronized (monitor) {
                    monitor.notifyAll();
                }
            }

            @Override
            public void onCleared() {
            }
        };
        commandLog.addListener(listener);
        try {
            long deadline = System.currentTimeMillis() + 2000L;
            synchronized (monitor) {
                while (commandLog.size() < expectedCount) {
                    long remaining = deadline - System.currentTimeMillis();
                    if (remaining <= 0L) {
                        break;
                    }
                    monitor.wait(remaining);
                }
            }
            return commandLog.snapshot(10, 0L);
        } finally {
            commandLog.removeListener(listener);
        }
    }

    private RawResponse sendRaw(String request) throws IOException {
        return sendRawTo(server.port(), request);
    }

    private RawResponse sendRawTo(int port, String request) throws IOException {
        try (Socket socket = new Socket("127.0.0.1", port)) {
            socket.setSoTimeout(5000);
            OutputStream out = socket.getOutputStream();
            out.write(request.getBytes(StandardCharsets.UTF_8));
            out.flush();

            InputStream in = socket.getInputStream();
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] temp = new byte[4096];
            int read;
            while ((read = in.read(temp)) != -1) {
                buffer.write(temp, 0, read);
            }
            return parseResponse(buffer.toByteArray());
        }
    }

    private RawResponse parseResponse(byte[] raw) {
        int split = -1;
        for (int i = 0; i <= raw.length - 4; i++) {
            if (raw[i] == '\r' && raw[i + 1] == '\n' && raw[i + 2] == '\r' && raw[i + 3] == '\n') {
                split = i;
                break;
            }
        }
        assertTrue(split >= 0, "Expected HTTP header terminator");
        String head = new String(raw, 0, split, StandardCharsets.ISO_8859_1);
        String[] lines = head.split("\r\n");
        String[] statusParts = lines[0].split(" ");
        int status = Integer.parseInt(statusParts[1]);
        Map<String, String> headers = new LinkedHashMap<>();
        for (int i = 1; i < lines.length; i++) {
            int colon = lines[i].indexOf(':');
            if (colon > 0) {
                headers.put(lines[i].substring(0, colon).trim().toLowerCase(),
                        lines[i].substring(colon + 1).trim());
            }
        }
        byte[] body = new byte[raw.length - split - 4];
        System.arraycopy(raw, split + 4, body, 0, body.length);
        return new RawResponse(status, headers, body);
    }

    private static final class RawResponse {
        final int status;
        final Map<String, String> headers;
        final byte[] body;

        RawResponse(int status, Map<String, String> headers, byte[] body) {
            this.status = status;
            this.headers = headers;
            this.body = body;
        }
    }
}
