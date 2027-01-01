package mindustrytool.features.agentapi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import arc.Core;
import arc.Settings;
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
import mindustrytool.features.agentapi.ai.AiModelDiscovery;
import mindustrytool.features.agentapi.ai.AiModelDiscovery.ModelInfo;
import mindustrytool.features.agentapi.ai.AiProxyClient;
import mindustrytool.features.agentapi.ai.AiSessionStore;
import mindustrytool.features.agentapi.ai.AnthropicProtocol;
import mindustrytool.features.agentapi.ai.GeminiProtocol;
import mindustrytool.features.agentapi.ai.OpenAiProtocol;
import mindustrytool.features.agentapi.ai.PendingQuestion;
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
import solim.config.ConfigGroup;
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
        assertEquals(store.estimatedContextChars(), runner.contextChars().peek());
        assertTrue(runner.contextChars().peek() > 0);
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
        for (int i = 0; i < 5000; i++) {
            big.append('x');
        }
        String chunk = big.toString();
        for (int i = 0; i < 45; i++) {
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
        assertTrue(store.snapshot().size() < 46);
    }

    @Test
    void proxyClientCapturesEmbeddedErrorAndDetailedFailureMetadata() throws Exception {
        boolean threwEmbedded = false;
        try {
            AiProxyClient.parseResponse(
                    "{\"error\":{\"code\":429,\"message\":\"Rate limited\",\"metadata\":"
                            + "{\"provider_name\":\"Acme\",\"raw\":\"quota exceeded\"}}}");
        } catch (AiProxyClient.ProxyException e) {
            threwEmbedded = true;
            assertEquals(429, e.statusCode);
            assertTrue(e.getMessage().contains("Rate limited"));
            assertTrue(e.getMessage().contains("Acme"));
            assertTrue(e.getMessage().contains("quota exceeded"));
            assertTrue(e.details.contains("Raw body"));
        }
        assertTrue(threwEmbedded);

        AgentApiRouter router = new AgentApiRouter();
        AiSessionStore store = new AiSessionStore(new File(tempDir, "compaction-fail"));
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < 5000; i++) {
            big.append('y');
        }
        String chunk = big.toString();
        for (int i = 0; i < 45; i++) {
            store.addMessage(AiChatMessage.user(store.nextId(), "turn " + i + " " + chunk));
        }
        store.save();

        AgentCommandLog log = new AgentCommandLog(new File(tempDir, "compaction-fail"));
        AgentInProcessClient tools = new AgentInProcessClient(router, new AgentMainThreadDispatcher(), log);
        AtomicInteger calls = new AtomicInteger(0);
        AiProxyClient proxy = new AiProxyClient(requestJson -> {
            if (calls.incrementAndGet() == 1) {
                throw new AiProxyClient.ProxyException(502, "Upstream timeout", "Endpoint: /ai/chat/completions");
            }
            return "{\"choices\":[{\"model\":\"test-free\",\"finish_reason\":\"stop\","
                    + "\"message\":{\"role\":\"assistant\",\"content\":\"continued\"}}]}";
        });
        AgentRunner runner = new AgentRunner(store, tools, proxy);
        runner.send("Keep going");
        runner.awaitIdleForTest();

        List<AiChatMessage> snap = store.snapshot();
        boolean sawCompactionError = false;
        for (AiChatMessage msg : snap) {
            if ("error".equals(msg.role) && msg.content.contains("Compaction failed")) {
                sawCompactionError = true;
                assertNotNull(msg.errorDetails);
                assertTrue(msg.errorDetails.contains("Phase: summarize"));
                assertTrue(msg.errorDetails.contains("HTTP status: 502"));
                assertTrue(msg.errorDetails.contains("Payload bytes:"));
            }
        }
        assertTrue(sawCompactionError);
        assertEquals("continued", snap.get(snap.size() - 1).content);

        AiSessionStore reloaded = new AiSessionStore(new File(tempDir, "compaction-fail"));
        reloaded.load();
        boolean persistedDetails = false;
        for (AiChatMessage msg : reloaded.snapshot()) {
            if ("error".equals(msg.role) && msg.errorDetails != null && msg.errorDetails.contains("Phase: summarize")) {
                persistedDetails = true;
            }
        }
        assertTrue(persistedDetails);
    }

    @Test
    void runnerHandlesAskQuestionAndReturnsStructuredAnswers() throws Exception {
        AgentApiRouter router = new AgentApiRouter();
        AiSessionStore store = new AiSessionStore(new File(tempDir, "ask-question"));
        AgentCommandLog log = new AgentCommandLog(new File(tempDir, "ask-question"));
        AgentInProcessClient tools = new AgentInProcessClient(router, new AgentMainThreadDispatcher(), log);

        AtomicInteger calls = new AtomicInteger(0);
        StringBuilder toolResultSeen = new StringBuilder();
        AiProxyClient proxy = new AiProxyClient(requestJson -> {
            int n = calls.incrementAndGet();
            if (n == 1) {
                return "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"\",\"tool_calls\":["
                        + "{\"id\":\"q1\",\"type\":\"function\",\"function\":{\"name\":\"ask_question\","
                        + "\"arguments\":\"{\\\"questions\\\":["
                        + "{\\\"question\\\":\\\"Defense style?\\\",\\\"options\\\":[\\\"Turrets\\\",\\\"Walls\\\"]},"
                        + "{\\\"question\\\":\\\"Resources?\\\",\\\"options\\\":[\\\"Copper\\\",\\\"Lead\\\"],"
                        + "\\\"is_multi_select\\\":true}]}\"}}]}}]}";
            }
            toolResultSeen.append(requestJson);
            return "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"Got your answers.\"}}]}";
        });

        AgentRunner runner = new AgentRunner(store, tools, proxy);
        runner.send("Build defense");

        long deadline = System.currentTimeMillis() + 5000L;
        PendingQuestion pending = null;
        while (System.currentTimeMillis() < deadline) {
            pending = runner.pendingQuestion().peek();
            if (pending != null) {
                break;
            }
            Thread.sleep(10L);
        }
        assertNotNull(pending);
        assertEquals(2, pending.items.size());
        assertFalse(pending.items.get(0).multiSelect);
        assertTrue(pending.items.get(1).multiSelect);

        List<PendingQuestion.Answer> answers = new ArrayList<>();
        answers.add(new PendingQuestion.Answer("Defense style?",
                Collections.singletonList("Turrets"), "Focus north"));
        List<String> multi = new ArrayList<>();
        multi.add("Copper");
        multi.add("Lead");
        answers.add(new PendingQuestion.Answer("Resources?", multi, ""));
        pending.submit(answers);

        runner.awaitIdleForTest();
        assertEquals(null, runner.pendingQuestion().peek());
        assertTrue(toolResultSeen.toString().contains("Turrets"));
        assertTrue(toolResultSeen.toString().contains("Focus north"));
        assertTrue(toolResultSeen.toString().contains("Lead"));
        assertEquals("Got your answers.", store.snapshot().get(store.snapshot().size() - 1).content);

        AiSessionStore skipStore = new AiSessionStore(new File(tempDir, "ask-skip"));
        AtomicInteger skipCalls = new AtomicInteger(0);
        StringBuilder skipResult = new StringBuilder();
        AiProxyClient skipProxy = new AiProxyClient(requestJson -> {
            if (skipCalls.incrementAndGet() == 1) {
                return "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"\",\"tool_calls\":["
                        + "{\"id\":\"q2\",\"type\":\"function\",\"function\":{\"name\":\"ask_question\","
                        + "\"arguments\":\"{\\\"questions\\\":[{\\\"question\\\":\\\"Any note?\\\"}]}\"}}]}}]}";
            }
            skipResult.append(requestJson);
            return "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"Proceeding.\"}}]}";
        });
        AgentRunner skipRunner = new AgentRunner(skipStore, tools, skipProxy);
        skipRunner.send("Plan");
        deadline = System.currentTimeMillis() + 5000L;
        PendingQuestion skipPending = null;
        while (System.currentTimeMillis() < deadline) {
            skipPending = skipRunner.pendingQuestion().peek();
            if (skipPending != null) {
                break;
            }
            Thread.sleep(10L);
        }
        assertNotNull(skipPending);
        assertTrue(skipPending.items.get(0).options.isEmpty());
        skipPending.cancel();
        skipRunner.awaitIdleForTest();
        assertTrue(skipResult.toString().contains("cancelled"));
        assertEquals("Proceeding.", skipStore.snapshot().get(skipStore.snapshot().size() - 1).content);
    }

    @Test
    void proxyClientRetriesTransientErrorsWithBackoffAndStopsOnClientErrors() throws Exception {
        AtomicInteger attempts = new AtomicInteger(0);
        List<Integer> retryCallbacks = new ArrayList<>();
        AiProxyClient retryProxy = new AiProxyClient(requestJson -> {
            int n = attempts.incrementAndGet();
            if (n <= 2) {
                throw new AiProxyClient.ProxyException(n == 1 ? 429 : 503, "Temporary error");
            }
            return "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"recovered\"}}]}";
        }, 3, 5L);

        AiProxyClient.ProxyResponse ok = retryProxy.complete(
                AgentApiJson.nodes().arrayNode(),
                null,
                128,
                0.2,
                () -> false,
                (attempt, max, delayMs, err) -> retryCallbacks.add(attempt));
        assertEquals("recovered", ok.content);
        assertEquals(3, attempts.get());
        assertEquals(2, retryCallbacks.size());

        AtomicInteger clientAttempts = new AtomicInteger(0);
        AiProxyClient noRetry400 = new AiProxyClient(requestJson -> {
            clientAttempts.incrementAndGet();
            throw new AiProxyClient.ProxyException(400, "Bad request");
        }, 3, 5L);
        boolean threw400 = false;
        try {
            noRetry400.complete(AgentApiJson.nodes().arrayNode(), null, 128, 0.2);
        } catch (AiProxyClient.ProxyException e) {
            threw400 = true;
            assertEquals(400, e.statusCode);
            assertTrue(e.details.contains("Attempts: 1/4"));
        }
        assertTrue(threw400);
        assertEquals(1, clientAttempts.get());

        AtomicInteger cancelAttempts = new AtomicInteger(0);
        AtomicBoolean cancelFlag = new AtomicBoolean(false);
        AiProxyClient cancelProxy = new AiProxyClient(requestJson -> {
            cancelAttempts.incrementAndGet();
            throw new AiProxyClient.ProxyException(502, "Gateway down");
        }, 3, 2000L);
        boolean threwCancel = false;
        long start = System.currentTimeMillis();
        try {
            cancelProxy.complete(
                    AgentApiJson.nodes().arrayNode(),
                    null,
                    128,
                    0.2,
                    cancelFlag::get,
                    (attempt, max, delayMs, err) -> cancelFlag.set(true));
        } catch (AiProxyClient.ProxyException e) {
            threwCancel = true;
            assertTrue(e.getMessage().contains("Cancelled"));
        }
        assertTrue(threwCancel);
        assertEquals(1, cancelAttempts.get());
        assertTrue(System.currentTimeMillis() - start < 1000L);
    }

    @Test
    void runnerInterruptsBlockedWorkerOnStopAndSetsStoppingIndicator() throws Exception {
        AgentApiRouter router = new AgentApiRouter();
        AiSessionStore store = new AiSessionStore(new File(tempDir, "stop-interrupt"));
        AgentCommandLog log = new AgentCommandLog(new File(tempDir, "stop-interrupt"));
        AgentInProcessClient tools = new AgentInProcessClient(router, new AgentMainThreadDispatcher(), log);

        AtomicBoolean started = new AtomicBoolean(false);
        AiProxyClient blockingProxy = new AiProxyClient(requestJson -> {
            started.set(true);
            try {
                Thread.sleep(10_000L);
                return "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"too late\"}}]}";
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AiProxyClient.ProxyException(0, "Interrupted while waiting for AI response");
            }
        });

        AgentRunner runner = new AgentRunner(store, tools, blockingProxy);
        runner.send("Wait forever");
        long deadline = System.currentTimeMillis() + 5000L;
        while (!started.get() && System.currentTimeMillis() < deadline) {
            Thread.sleep(10L);
        }
        assertTrue(started.get());

        long stopStart = System.currentTimeMillis();
        runner.stop();
        runner.awaitIdleForTest();
        assertTrue(System.currentTimeMillis() - stopStart < 2000L);
        assertFalse(Boolean.TRUE.equals(runner.running().peek()));
        assertFalse(Boolean.TRUE.equals(runner.stopping().peek()));
        assertEquals("stopped", runner.status().peek());
    }

    @Test
    void agentApiConfigDefaultsAndByokHelpersWork() {
        Settings previous = Core.settings;
        Core.settings = new Settings();
        try {
            ConfigGroup group = ConfigGroup.of("agent-api-test");
            AgentApiConfig cfg = new AgentApiConfig(group);
            assertEquals(AgentApiConfig.TAB_CLOUD, cfg.settingsTab.get());
            assertEquals(AgentApiConfig.PROVIDER_PROXY, cfg.cloudProvider.get());
            assertFalse(cfg.isByok());
            assertEquals("nvidia/nemotron-3.5-super-vl:free", cfg.effectiveModel());
            assertEquals("https://openrouter.ai/api/v1", cfg.effectiveBaseUrl());

            cfg.cloudProvider.set(AgentApiConfig.PROVIDER_BYOK);
            cfg.byokApiKey.set("  sk-or-test  ");
            cfg.byokModel.set("  custom/model  ");
            cfg.byokBaseUrl.set("https://example.com/v1///");
            assertTrue(cfg.isByok());
            assertEquals("sk-or-test", cfg.effectiveApiKey());
            assertEquals("custom/model", cfg.effectiveModel());
            assertEquals("https://example.com/v1", cfg.effectiveBaseUrl());
            assertEquals(AgentApiConfig.PROTOCOL_OPENAI, cfg.activeProtocol());

            cfg.byokProtocol.set(AgentApiConfig.PROTOCOL_GEMINI);
            cfg.geminiApiKey.set("  gm-key  ");
            cfg.geminiModel.set("  gemini-2.5-pro  ");
            cfg.geminiBaseUrl.set("https://generativelanguage.googleapis.com/v1beta/");
            assertEquals(AgentApiConfig.PROTOCOL_GEMINI, cfg.activeProtocol());
            assertEquals("gm-key", cfg.effectiveApiKey());
            assertEquals("gemini-2.5-pro", cfg.effectiveModel());
            assertEquals("https://generativelanguage.googleapis.com/v1beta", cfg.effectiveBaseUrl());

            cfg.byokProtocol.set(AgentApiConfig.PROTOCOL_ANTHROPIC);
            cfg.anthropicApiKey.set("  sk-ant-test  ");
            assertEquals(AgentApiConfig.PROTOCOL_ANTHROPIC, cfg.activeProtocol());
            assertEquals("sk-ant-test", cfg.effectiveApiKey());
            assertEquals(AgentApiConfig.DEFAULT_ANTHROPIC_MODEL, cfg.effectiveModel());
            assertEquals(AgentApiConfig.DEFAULT_ANTHROPIC_BASE_URL, cfg.effectiveBaseUrl());

            cfg.byokProtocol.set(AgentApiConfig.PROTOCOL_OPENAI);
            assertEquals("sk-or-test", cfg.effectiveApiKey());
            assertEquals("custom/model", cfg.effectiveModel());
            assertEquals("https://example.com/v1", cfg.effectiveBaseUrl());

            cfg.cloudProvider.set(AgentApiConfig.PROVIDER_PROXY);
            assertEquals(AgentApiConfig.PROTOCOL_OPENAI, cfg.activeProtocol());
        } finally {
            Core.settings = previous;
        }
    }

    @Test
    void openAiProtocolRoundTripsProviderMetadataAndHandlesGoogleFallback() throws Exception {
        String raw = "{\"model\":\"gemini-2.5-flash\",\"choices\":[{\"finish_reason\":\"tool_calls\","
                + "\"message\":{\"role\":\"assistant\",\"content\":\"\",\"reasoning_content\":\"think step\","
                + "\"reasoning_details\":[{\"type\":\"reasoning.encrypted\",\"data\":\"enc1\"}],"
                + "\"extra_content\":{\"google\":{\"thought_signature\":\"msgSig\"}},"
                + "\"tool_calls\":["
                + "{\"id\":\"c1\",\"type\":\"function\",\"function\":{\"name\":\"api_call\","
                + "\"arguments\":\"{\\\"method\\\":\\\"GET\\\",\\\"path\\\":\\\"/state\\\"}\"},"
                + "\"extra_content\":{\"google\":{\"thought_signature\":\"sig1\"}}},"
                + "{\"id\":\"c2\",\"type\":\"function\",\"function\":{\"name\":\"list_routes\","
                + "\"arguments\":\"{}\"}}]}}]}";

        AiProxyClient.ProxyResponse resp = OpenAiProtocol.parseResponse(raw);
        assertEquals(AgentApiConfig.PROTOCOL_OPENAI, resp.providerProtocol);
        assertNotNull(resp.providerMetadataJson);
        assertEquals(2, resp.toolCalls.size());
        assertNotNull(resp.toolCalls.get(0).extraContentJson);
        assertEquals(null, resp.toolCalls.get(1).extraContentJson);

        AiSessionStore store = new AiSessionStore(new File(tempDir, "openai-meta"));
        store.addMessage(AiChatMessage.user(store.nextId(), "Check"));
        store.addMessage(AiChatMessage.assistant(
                store.nextId(), resp.content, resp.toolCalls, resp.providerProtocol, resp.providerMetadataJson));
        store.addMessage(AiChatMessage.tool(store.nextId(), "c1", "api_call", "{}", "{\"ok\":true}", null));
        store.addMessage(AiChatMessage.tool(store.nextId(), "c2", "list_routes", "{}", "[]", null));
        store.save();

        AiSessionStore reloaded = new AiSessionStore(new File(tempDir, "openai-meta"));
        reloaded.load();
        JsonNode req = OpenAiProtocol.buildRequest(
                "sys", "", reloaded.snapshot(), false, null, "gemini-2.5-flash",
                "https://generativelanguage.googleapis.com/v1beta/openai", 1024, 0.2);
        JsonNode assistant = req.path("messages").get(2);
        assertEquals("think step", assistant.path("reasoning_content").asText());
        assertEquals("enc1", assistant.path("reasoning_details").get(0).path("data").asText());
        assertEquals("msgSig", assistant.path("extra_content").path("google").path("thought_signature").asText());
        assertEquals("sig1", assistant.path("tool_calls").get(0).path("extra_content").path("google")
                .path("thought_signature").asText());
        assertFalse(assistant.path("tool_calls").get(1).has("extra_content"));

        List<AiChatMessage> legacy = new ArrayList<>();
        legacy.add(AiChatMessage.user("u1", "hi"));
        legacy.add(AiChatMessage.assistant("a1", "",
                Collections.singletonList(new AiChatMessage.ToolCall("c9", "api_call", "{}"))));
        legacy.add(AiChatMessage.tool("t1", "c9", "api_call", "{}", "{}", null));

        JsonNode googleLegacy = OpenAiProtocol.buildRequest(
                "sys", "", legacy, false, null, "gemini-2.5-flash",
                "https://generativelanguage.googleapis.com/v1beta/openai", 1024, 0.2);
        assertEquals(GeminiProtocol.SKIP_THOUGHT_SIGNATURE, googleLegacy.path("messages").get(2).path("tool_calls")
                .get(0).path("extra_content").path("google").path("thought_signature").asText());

        JsonNode openRouterLegacy = OpenAiProtocol.buildRequest(
                "sys", "", legacy, false, null, "openai/gpt-4o-mini",
                "https://openrouter.ai/api/v1", 1024, 0.2);
        assertFalse(openRouterLegacy.path("messages").get(2).path("tool_calls").get(0).has("extra_content"));

        boolean threwArrayErr = false;
        try {
            OpenAiProtocol.parseResponse(
                    "[{\"error\":{\"code\":400,\"message\":\"missing thought_signature\"}}]");
        } catch (AiProxyClient.ProxyException e) {
            threwArrayErr = true;
            assertEquals(400, e.statusCode);
            assertTrue(e.getMessage().contains("missing thought_signature"));
        }
        assertTrue(threwArrayErr);
    }

    @Test
    void geminiProtocolRoundTripsPartsAndFallsBackAcrossProviders() throws Exception {
        assertEquals("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent",
                GeminiProtocol.endpoint("https://generativelanguage.googleapis.com/v1beta", "gemini-2.5-flash"));
        assertEquals("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent",
                GeminiProtocol.endpoint("https://generativelanguage.googleapis.com", "models/gemini-2.5-flash"));

        String raw = "{\"modelVersion\":\"gemini-2.5-flash\",\"candidates\":[{\"finishReason\":\"STOP\","
                + "\"content\":{\"role\":\"model\",\"parts\":["
                + "{\"text\":\"internal reasoning\",\"thought\":true},"
                + "{\"text\":\"Checking state.\"},"
                + "{\"functionCall\":{\"id\":\"fc-1\",\"name\":\"api_call\","
                + "\"args\":{\"method\":\"GET\",\"path\":\"/state\"}},\"thoughtSignature\":\"gemSig1\"},"
                + "{\"functionCall\":{\"name\":\"list_routes\",\"args\":{}}}]}}]}";

        AiProxyClient.ProxyResponse resp = GeminiProtocol.parseResponse(raw);
        assertEquals("Checking state.", resp.content);
        assertEquals("gemini-2.5-flash", resp.model);
        assertEquals(AgentApiConfig.PROTOCOL_GEMINI, resp.providerProtocol);
        assertEquals(2, resp.toolCalls.size());
        assertEquals("fc-1", resp.toolCalls.get(0).id);

        AiSessionStore store = new AiSessionStore(new File(tempDir, "gemini-meta"));
        store.addMessage(AiChatMessage.user(store.nextId(), "Inspect"));
        store.addMessage(AiChatMessage.assistant(
                store.nextId(), resp.content, resp.toolCalls, resp.providerProtocol, resp.providerMetadataJson));
        store.addMessage(AiChatMessage.tool(store.nextId(), "fc-1", "api_call", "{}", "{\"ok\":true}", null));
        store.addMessage(AiChatMessage.tool(store.nextId(), "call_1", "list_routes", "{}", "[{\"path\":\"/state\"}]",
                null));
        store.addMessage(AiChatMessage.userImage(
                store.nextId(), "Screenshot", "10x10 PNG", "data:image/png;base64,QUFB"));
        store.save();

        AiSessionStore reloaded = new AiSessionStore(new File(tempDir, "gemini-meta"));
        reloaded.load();
        List<AiChatMessage> historyWithImage = new ArrayList<>(reloaded.snapshot());
        historyWithImage.set(historyWithImage.size() - 1,
                AiChatMessage.userImage("img", "Screenshot", "10x10 PNG", "data:image/png;base64,QUFB"));

        JsonNode req = GeminiProtocol.buildRequest(
                "system text", "prior sum", historyWithImage, true, AgentInProcessClient.toolSchemas(), 2048, 0.2);
        assertTrue(req.path("systemInstruction").path("parts").get(0).path("text").asText().contains("prior sum"));
        assertTrue(req.path("tools").get(0).path("functionDeclarations").size() == 4);

        JsonNode modelParts = req.path("contents").get(1).path("parts");
        assertEquals(4, modelParts.size());
        assertTrue(modelParts.get(0).path("thought").asBoolean());
        assertEquals("gemSig1", modelParts.get(2).path("thoughtSignature").asText());
        assertFalse(modelParts.get(3).has("thoughtSignature"));

        JsonNode userReplyParts = req.path("contents").get(2).path("parts");
        assertEquals("user", req.path("contents").get(2).path("role").asText());
        assertEquals("fc-1", userReplyParts.get(0).path("functionResponse").path("id").asText());
        assertTrue(userReplyParts.get(0).path("functionResponse").path("response").path("ok").asBoolean());
        assertFalse(userReplyParts.get(1).path("functionResponse").has("id"));
        assertTrue(userReplyParts.get(1).path("functionResponse").path("response").path("result").isArray());
        assertEquals("image/png", userReplyParts.get(3).path("inlineData").path("mimeType").asText());
        assertEquals("QUFB", userReplyParts.get(3).path("inlineData").path("data").asText());

        List<AiChatMessage> crossProvider = new ArrayList<>();
        crossProvider.add(AiChatMessage.user("u1", "hi"));
        crossProvider.add(AiChatMessage.assistant(
                "a1",
                "calling",
                Collections.singletonList(new AiChatMessage.ToolCall("tu1", "api_call", "{\"path\":\"/state\"}")),
                AgentApiConfig.PROTOCOL_ANTHROPIC,
                "[{\"type\":\"thinking\",\"thinking\":\"secret\",\"signature\":\"antSig\"},"
                        + "{\"type\":\"tool_use\",\"id\":\"tu1\",\"name\":\"api_call\",\"input\":{\"path\":\"/state\"}}]"));
        JsonNode fallbackReq = GeminiProtocol.buildRequest("sys", "", crossProvider, false, null, 512, 0.2);
        JsonNode fallbackParts = fallbackReq.path("contents").get(1).path("parts");
        assertEquals("calling", fallbackParts.get(0).path("text").asText());
        assertEquals(GeminiProtocol.SKIP_THOUGHT_SIGNATURE, fallbackParts.get(1).path("thoughtSignature").asText());
    }

    @Test
    void anthropicProtocolRoundTripsThinkingBlocksAndMergesToolResults() throws Exception {
        assertEquals("https://api.anthropic.com/v1/messages",
                AnthropicProtocol.endpoint("https://api.anthropic.com/v1"));
        assertEquals("https://api.anthropic.com/v1/messages",
                AnthropicProtocol.endpoint("https://api.anthropic.com"));

        String raw = "{\"model\":\"claude-sonnet-4-6\",\"stop_reason\":\"tool_use\",\"content\":["
                + "{\"type\":\"thinking\",\"thinking\":\"plan it\",\"signature\":\"antSig1\"},"
                + "{\"type\":\"redacted_thinking\",\"data\":\"redacted1\"},"
                + "{\"type\":\"text\",\"text\":\"Calling tool.\"},"
                + "{\"type\":\"tool_use\",\"id\":\"toolu_1\",\"name\":\"api_call\","
                + "\"input\":{\"method\":\"GET\",\"path\":\"/state\"}}]}";

        AiProxyClient.ProxyResponse resp = AnthropicProtocol.parseResponse(raw);
        assertEquals("Calling tool.", resp.content);
        assertEquals("claude-sonnet-4-6", resp.model);
        assertEquals("tool_use", resp.finishReason);
        assertEquals(AgentApiConfig.PROTOCOL_ANTHROPIC, resp.providerProtocol);
        assertEquals(1, resp.toolCalls.size());
        assertEquals("toolu_1", resp.toolCalls.get(0).id);

        AiSessionStore store = new AiSessionStore(new File(tempDir, "anthropic-meta"));
        store.addMessage(AiChatMessage.user(store.nextId(), "Inspect"));
        store.addMessage(AiChatMessage.assistant(
                store.nextId(), resp.content, resp.toolCalls, resp.providerProtocol, resp.providerMetadataJson));
        store.addMessage(AiChatMessage.tool(store.nextId(), "toolu_1", "api_call", "{}", "{\"ok\":true}", null));
        store.addMessage(AiChatMessage.userImage(
                store.nextId(), "Screenshot", "10x10 PNG", "data:image/png;base64,QkJC"));
        store.save();

        AiSessionStore reloaded = new AiSessionStore(new File(tempDir, "anthropic-meta"));
        reloaded.load();
        List<AiChatMessage> historyWithImage = new ArrayList<>(reloaded.snapshot());
        historyWithImage.set(historyWithImage.size() - 1,
                AiChatMessage.userImage("img", "Screenshot", "10x10 PNG", "data:image/png;base64,QkJC"));

        JsonNode req = AnthropicProtocol.buildRequest(
                "sys", "sum", historyWithImage, true, AgentInProcessClient.toolSchemas(),
                "claude-sonnet-4-6", 2048, 0.2);
        assertTrue(req.path("system").asText().contains("sum"));
        assertTrue(req.path("tools").get(0).has("input_schema"));

        JsonNode assistantBlocks = req.path("messages").get(1).path("content");
        assertEquals(4, assistantBlocks.size());
        assertEquals("thinking", assistantBlocks.get(0).path("type").asText());
        assertEquals("antSig1", assistantBlocks.get(0).path("signature").asText());
        assertEquals("redacted_thinking", assistantBlocks.get(1).path("type").asText());
        assertEquals("tool_use", assistantBlocks.get(3).path("type").asText());

        JsonNode userBlocks = req.path("messages").get(2).path("content");
        assertEquals("user", req.path("messages").get(2).path("role").asText());
        assertEquals("tool_result", userBlocks.get(0).path("type").asText());
        assertEquals("toolu_1", userBlocks.get(0).path("tool_use_id").asText());
        assertEquals("image", userBlocks.get(1).path("type").asText());
        assertEquals("QkJC", userBlocks.get(1).path("source").path("data").asText());

        List<AiChatMessage> crossProvider = new ArrayList<>();
        crossProvider.add(AiChatMessage.user("u1", "hi"));
        crossProvider.add(AiChatMessage.assistant(
                "a1",
                "from gemini",
                Collections.singletonList(new AiChatMessage.ToolCall("g1", "api_call", "{\"path\":\"/state\"}")),
                AgentApiConfig.PROTOCOL_GEMINI,
                "[{\"text\":\"secret\",\"thought\":true},"
                        + "{\"functionCall\":{\"name\":\"api_call\",\"args\":{\"path\":\"/state\"}},"
                        + "\"thoughtSignature\":\"gemSig\"}]"));
        JsonNode fallbackReq = AnthropicProtocol.buildRequest(
                "sys", "", crossProvider, false, null, "claude-sonnet-4-6", 512, 0.2);
        JsonNode fallbackBlocks = fallbackReq.path("messages").get(1).path("content");
        assertEquals(2, fallbackBlocks.size());
        assertEquals("text", fallbackBlocks.get(0).path("type").asText());
        assertEquals("from gemini", fallbackBlocks.get(0).path("text").asText());
        assertEquals("tool_use", fallbackBlocks.get(1).path("type").asText());
    }

    @Test
    void runnerReplaysGeminiThoughtSignatureEndToEnd() throws Exception {
        Settings previous = Core.settings;
        Core.settings = new Settings();
        try {
            ConfigGroup group = ConfigGroup.of("agent-api-gemini-e2e");
            AgentApiConfig cfg = new AgentApiConfig(group);
            cfg.cloudProvider.set(AgentApiConfig.PROVIDER_BYOK);
            cfg.byokProtocol.set(AgentApiConfig.PROTOCOL_GEMINI);
            cfg.geminiApiKey.set("gm-test");

            AgentApiRouter router = new AgentApiRouter();
            router.register(AgentApiRoute.builder()
                    .method("GET")
                    .path("/state")
                    .summary("State")
                    .execution(AgentApiExecution.WORKER)
                    .batchable(false)
                    .handler(call -> AgentApiResult.ok(Collections.singletonMap("ok", true)))
                    .build());
            AiSessionStore store = new AiSessionStore(new File(tempDir, "gemini-e2e"));
            AgentCommandLog log = new AgentCommandLog(new File(tempDir, "gemini-e2e"));
            AgentInProcessClient tools = new AgentInProcessClient(router, new AgentMainThreadDispatcher(), log);

            AtomicInteger calls = new AtomicInteger(0);
            StringBuilder secondRequest = new StringBuilder();
            AiProxyClient proxy = new AiProxyClient(requestJson -> {
                if (calls.incrementAndGet() == 1) {
                    return "{\"modelVersion\":\"gemini-2.5-flash\",\"candidates\":[{\"finishReason\":\"STOP\","
                            + "\"content\":{\"role\":\"model\",\"parts\":["
                            + "{\"functionCall\":{\"name\":\"api_call\","
                            + "\"args\":{\"method\":\"GET\",\"path\":\"/state\"}},"
                            + "\"thoughtSignature\":\"realGemSig\"}]}}]}";
                }
                secondRequest.append(requestJson);
                return "{\"modelVersion\":\"gemini-2.5-flash\",\"candidates\":[{\"finishReason\":\"STOP\","
                        + "\"content\":{\"role\":\"model\",\"parts\":[{\"text\":\"Done.\"}]}}]}";
            }, cfg, 0, 0L);

            AgentRunner runner = new AgentRunner(store, tools, proxy);
            runner.send("Check state");
            runner.awaitIdleForTest();

            assertEquals(2, calls.get());
            assertTrue(secondRequest.toString().contains("realGemSig"));
            assertFalse(secondRequest.toString().contains(GeminiProtocol.SKIP_THOUGHT_SIGNATURE));
            assertEquals("Done.", store.snapshot().get(store.snapshot().size() - 1).content);
        } finally {
            Core.settings = previous;
        }
    }

    @Test
    void modelDiscoveryNormalizesEndpointsFiltersGeminiSortsAndBoundsCache() {
        assertEquals("https://openrouter.ai/api/v1/models",
                AiModelDiscovery.modelsEndpoint(AgentApiConfig.PROTOCOL_OPENAI,
                        "https://openrouter.ai/api/v1/chat/completions"));
        assertEquals("https://generativelanguage.googleapis.com/v1beta/models?pageSize=200",
                AiModelDiscovery.modelsEndpoint(AgentApiConfig.PROTOCOL_GEMINI,
                        "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent"));
        assertEquals("https://generativelanguage.googleapis.com/v1beta/models?pageSize=200",
                AiModelDiscovery.modelsEndpoint(AgentApiConfig.PROTOCOL_GEMINI,
                        "https://generativelanguage.googleapis.com"));
        assertEquals("https://api.anthropic.com/v1/models?limit=100",
                AiModelDiscovery.modelsEndpoint(AgentApiConfig.PROTOCOL_ANTHROPIC,
                        "https://api.anthropic.com/v1/messages"));

        List<ModelInfo> openAi = AiModelDiscovery.normalizeAndSort(AiModelDiscovery.parseModels(
                AgentApiConfig.PROTOCOL_OPENAI,
                "{\"data\":[{\"id\":\"z-model\",\"name\":\"Z Model\"},{\"id\":\"a-model\"},"
                        + "{\"id\":\"a-model\",\"name\":\"Alpha\"}]}"));
        assertEquals(2, openAi.size());
        assertEquals("a-model", openAi.get(0).id);
        assertEquals("Alpha", openAi.get(0).displayName);
        assertEquals("z-model", openAi.get(1).id);

        String geminiJson = "{\"models\":["
                + "{\"name\":\"models/gemini-2.5-flash\",\"displayName\":\"Gemini 2.5 Flash\","
                + "\"supportedGenerationMethods\":[\"generateContent\"]},"
                + "{\"name\":\"models/text-embedding-004\",\"displayName\":\"Embedding\","
                + "\"supportedGenerationMethods\":[\"embedContent\"]}"
                + "],\"nextPageToken\":\"tok-2\"}";
        List<ModelInfo> gemini = AiModelDiscovery.parseModels(AgentApiConfig.PROTOCOL_GEMINI, geminiJson);
        assertEquals(1, gemini.size());
        assertEquals("gemini-2.5-flash", gemini.get(0).id);
        assertEquals("Gemini 2.5 Flash", gemini.get(0).displayName);
        assertEquals("tok-2", AiModelDiscovery.extractNextPageToken(geminiJson));

        List<ModelInfo> anthropic = AiModelDiscovery.parseModels(
                AgentApiConfig.PROTOCOL_ANTHROPIC,
                "{\"data\":[{\"id\":\"claude-sonnet-4-6\",\"display_name\":\"Claude Sonnet 4.6\"}]}");
        assertEquals(1, anthropic.size());
        assertEquals("claude-sonnet-4-6", anthropic.get(0).id);
        assertEquals("Claude Sonnet 4.6", anthropic.get(0).displayName);

        AiModelDiscovery.clearCache();
        for (int i = 0; i < AiModelDiscovery.MAX_CACHE_ENTRIES + 3; i++) {
            AiModelDiscovery.putCached(AgentApiConfig.PROTOCOL_OPENAI, "https://example.com/v1", "k" + i, openAi);
        }
        assertEquals(null, AiModelDiscovery.getCached(AgentApiConfig.PROTOCOL_OPENAI, "https://example.com/v1", "k0"));
        assertNotNull(AiModelDiscovery.getCached(AgentApiConfig.PROTOCOL_OPENAI, "https://example.com/v1",
                "k" + (AiModelDiscovery.MAX_CACHE_ENTRIES + 2)));
        AiModelDiscovery.clearCache();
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
