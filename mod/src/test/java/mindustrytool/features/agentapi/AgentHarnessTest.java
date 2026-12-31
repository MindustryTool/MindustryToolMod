package mindustrytool.features.agentapi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import mindustrytool.features.agentapi.ai.AgentInProcessClient;
import mindustrytool.features.agentapi.ai.AgentRunner;
import mindustrytool.features.agentapi.ai.AiChatMessage;
import mindustrytool.features.agentapi.ai.AiProxyClient;
import mindustrytool.features.agentapi.ai.AiSessionStore;
import mindustrytool.features.agentapi.routes.ScriptRoutes;
import mindustrytool.features.agentapi.server.AgentApiExecution;
import mindustrytool.features.agentapi.server.AgentApiJson;
import mindustrytool.features.agentapi.server.AgentApiParam;
import mindustrytool.features.agentapi.server.AgentApiResult;
import mindustrytool.features.agentapi.server.AgentApiRoute;
import mindustrytool.features.agentapi.server.AgentApiRouter;
import mindustrytool.features.agentapi.server.AgentMainThreadDispatcher;
import mindustrytool.features.agentapi.services.AgentCommandLog;
import mindustrytool.features.agentapi.services.AgentScriptEngine;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import solim.test.ArcTestEnv;

class AgentHarnessTest extends ArcTestEnv {

    @TempDir
    File tempDir;

    @Test
    void sessionStorePersistsSingleFileStripsImageDataAndClears() {
        AiSessionStore store = new AiSessionStore(tempDir);
        store.addMessage(AiChatMessage.user(store.nextId(), "build a wall"));
        store.addMessage(AiChatMessage.userImage(store.nextId(), "shot", "500x500 PNG", "data:image/png;base64,AAAA"));
        store.applySummary("prior summary", 0);

        AiSessionStore reloaded = new AiSessionStore(tempDir);
        reloaded.load();
        assertEquals("prior summary", reloaded.summary());
        List<AiChatMessage> snap = reloaded.snapshot();
        assertEquals(2, snap.size());
        assertEquals("build a wall", snap.get(0).content);
        assertEquals("500x500 PNG", snap.get(1).imageMeta);
        assertEquals(null, snap.get(1).imageDataUrl);

        reloaded.clear();
        assertTrue(reloaded.snapshot().isEmpty());
        assertEquals("", reloaded.summary());
        assertFalse(store.file().exists());
    }

    @Test
    void inProcessClientDispatchesRoutesHelpAndRespectsJsDisabled() {
        AtomicBoolean jsEnabled = new AtomicBoolean(false);
        AgentScriptEngine engine = new AgentScriptEngine();
        AgentApiRouter router = new AgentApiRouter();
        router.register(AgentApiRoute.builder()
                .method("GET")
                .path("/ping")
                .summary("Ping game state")
                .param(AgentApiParam.query("echo", "string", "", "Echo text"))
                .returns("{ok}")
                .execution(AgentApiExecution.WORKER)
                .batchable(false)
                .handler(call -> AgentApiResult.ok(Collections.singletonMap("echo", call.queryString("echo", ""))))
                .build());
        router.register(AgentApiRoute.builder()
                .method("GET")
                .path("/shot")
                .summary("Fake PNG")
                .execution(AgentApiExecution.WORKER)
                .batchable(false)
                .handler(call -> AgentApiResult.binary(fakePng(40, 20), "image/png"))
                .build());
        new ScriptRoutes(engine, jsEnabled::get).register(router);

        AgentCommandLog log = new AgentCommandLog(tempDir);
        AgentInProcessClient client = new AgentInProcessClient(router, new AgentMainThreadDispatcher(), log);

        AgentInProcessClient.ToolOutcome listed = client.executeTool("list_routes", "{\"filter\":\"ping\"}");
        assertTrue(listed.jsonText.contains("/ping"));

        AgentInProcessClient.ToolOutcome help = client.executeTool("get_route_help",
                "{\"method\":\"GET\",\"path\":\"/ping\"}");
        assertTrue(help.jsonText.contains("echo"));

        AgentInProcessClient.ToolOutcome ping = client.executeTool("api_call",
                "{\"method\":\"GET\",\"path\":\"/ping\",\"query\":{\"echo\":\"hi\"}}");
        assertTrue(ping.jsonText.contains("\"echo\":\"hi\""));

        AgentInProcessClient.ToolOutcome disabled = client.executeTool("api_call",
                "{\"method\":\"POST\",\"path\":\"/js\",\"body\":{\"code\":\"1+1\"}}");
        assertTrue(disabled.jsonText.contains("js_disabled"));

        AgentInProcessClient.ToolOutcome shot = client.executeTool("api_call",
                "{\"method\":\"GET\",\"path\":\"/shot\"}");
        assertEquals(40, AgentInProcessClient.readPngSize(fakePng(40, 20))[0]);
        assertEquals(20, AgentInProcessClient.readPngSize(fakePng(40, 20))[1]);
        assertNotNull(shot.imageMeta);
        assertTrue(shot.imageMeta.contains("40x20"));

        engine.dispose();
    }

    @Test
    void runnerExecutesToolLoopFallsBackFromVisionAndSummarizes() throws Exception {
        AgentApiRouter router = new AgentApiRouter();
        router.register(AgentApiRoute.builder()
                .method("GET")
                .path("/state")
                .summary("State")
                .execution(AgentApiExecution.WORKER)
                .batchable(false)
                .handler(call -> AgentApiResult.ok(Collections.singletonMap("gameLoaded", true)))
                .build());

        AiSessionStore store = new AiSessionStore(tempDir);
        AgentCommandLog log = new AgentCommandLog(tempDir);
        AgentInProcessClient tools = new AgentInProcessClient(router, new AgentMainThreadDispatcher(), log);

        AtomicInteger calls = new AtomicInteger(0);
        AiProxyClient proxy = new AiProxyClient(requestJson -> {
            int idx = calls.incrementAndGet();
            if (idx == 1) {
                return "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"\",\"tool_calls\":["
                        + "{\"id\":\"tc1\",\"type\":\"function\",\"function\":{\"name\":\"api_call\","
                        + "\"arguments\":\"{\\\"method\\\":\\\"GET\\\",\\\"path\\\":\\\"/state\\\"}\"}}]}}]}";
            }
            return "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"Game is loaded.\"}}]}";
        });

        AgentRunner runner = new AgentRunner(store, tools, proxy);
        runner.send("Check state");
        runner.awaitIdleForTest();

        assertEquals(2, calls.get());
        List<AiChatMessage> msgs = store.snapshot();
        assertEquals("user", msgs.get(0).role);
        assertEquals("assistant", msgs.get(1).role);
        assertEquals("tool", msgs.get(2).role);
        assertTrue(msgs.get(2).content.contains("gameLoaded"));
        assertEquals("assistant", msgs.get(3).role);
        assertEquals("Game is loaded.", msgs.get(3).content);
    }

    @Test
    void runnerFallsBackWhenVisionUnsupportedAndStopsAtMaxSteps() throws Exception {
        AgentApiRouter router = new AgentApiRouter();
        router.register(AgentApiRoute.builder()
                .method("GET")
                .path("/state")
                .summary("State")
                .execution(AgentApiExecution.WORKER)
                .batchable(false)
                .handler(call -> AgentApiResult.ok(Collections.singletonMap("ok", true)))
                .build());

        AiSessionStore store = new AiSessionStore(tempDir);
        AgentCommandLog log = new AgentCommandLog(tempDir);
        AgentInProcessClient tools = new AgentInProcessClient(router, new AgentMainThreadDispatcher(), log);

        List<Boolean> sawImageUrl = new ArrayList<>();
        AiProxyClient fallbackProxy = new AiProxyClient(requestJson -> {
            boolean hasImage = requestJson.contains("image_url");
            sawImageUrl.add(hasImage);
            if (hasImage) {
                throw new AiProxyClient.ProxyException(400, "Images not supported by this model");
            }
            return "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"Fallback worked\"}}]}";
        });

        AgentRunner runner = new AgentRunner(store, tools, fallbackProxy);
        store.addMessage(AiChatMessage.userImage(store.nextId(), "see", "10x10 PNG", "data:image/png;base64,AAAA"));
        runner.send("Describe");
        runner.awaitIdleForTest();

        assertEquals(2, sawImageUrl.size());
        assertTrue(sawImageUrl.get(0));
        assertFalse(sawImageUrl.get(1));
        List<AiChatMessage> msgs = store.snapshot();
        assertEquals("Fallback worked", msgs.get(msgs.size() - 1).content);

        AiSessionStore loopStore = new AiSessionStore(new File(tempDir, "loop"));
        AtomicInteger loopCount = new AtomicInteger(0);
        AiProxyClient loopingProxy = new AiProxyClient(requestJson -> {
            loopCount.incrementAndGet();
            return "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"\",\"tool_calls\":["
                    + "{\"id\":\"t" + loopCount.get() + "\",\"type\":\"function\",\"function\":{\"name\":\"api_call\","
                    + "\"arguments\":\"{\\\"method\\\":\\\"GET\\\",\\\"path\\\":\\\"/state\\\"}\"}}]}}]}";
        });
        AgentRunner loopRunner = new AgentRunner(loopStore, tools, loopingProxy);
        loopRunner.send("Loop forever");
        loopRunner.awaitIdleForTest();
        assertEquals(AgentRunner.MAX_STEPS, loopCount.get());
        List<AiChatMessage> loopMsgs = loopStore.snapshot();
        assertEquals("error", loopMsgs.get(loopMsgs.size() - 1).role);
    }

    @Test
    void runnerAutoSummarizesLongHistory() throws Exception {
        AgentApiRouter router = new AgentApiRouter();
        AiSessionStore store = new AiSessionStore(tempDir);
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < 4000; i++) {
            big.append('x');
        }
        String chunk = big.toString();
        for (int i = 0; i < 12; i++) {
            store.addMessage(AiChatMessage.user(store.nextId(), "turn " + i + " " + chunk));
        }
        store.save();

        AgentCommandLog log = new AgentCommandLog(tempDir);
        AgentInProcessClient tools = new AgentInProcessClient(router, new AgentMainThreadDispatcher(), log);
        AtomicInteger calls = new AtomicInteger(0);
        AiProxyClient proxy = new AiProxyClient(requestJson -> {
            int n = calls.incrementAndGet();
            JsonNode node;
            try {
                node = AgentApiJson.mapper().readTree(requestJson);
            } catch (Exception e) {
                throw new AiProxyClient.ProxyException(400, e.getMessage());
            }
            String sys = node.path("messages").get(0).path("content").asText("");
            if (n == 1 && sys.contains("Summarize")) {
                return "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"compact summary\"}}]}";
            }
            return "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"done\"}}]}";
        });

        AgentRunner runner = new AgentRunner(store, tools, proxy);
        runner.send("Continue");
        runner.awaitIdleForTest();

        assertEquals("compact summary", store.summary());
        assertTrue(store.snapshot().size() < 13);
    }

    private static byte[] fakePng(int width, int height) {
        byte[] bytes = new byte[24];
        bytes[0] = (byte) 0x89;
        bytes[1] = 'P';
        bytes[2] = 'N';
        bytes[3] = 'G';
        bytes[16] = (byte) ((width >> 24) & 0xFF);
        bytes[17] = (byte) ((width >> 16) & 0xFF);
        bytes[18] = (byte) ((width >> 8) & 0xFF);
        bytes[19] = (byte) (width & 0xFF);
        bytes[20] = (byte) ((height >> 24) & 0xFF);
        bytes[21] = (byte) ((height >> 16) & 0xFF);
        bytes[22] = (byte) ((height >> 8) & 0xFF);
        bytes[23] = (byte) (height & 0xFF);
        return bytes;
    }
}
