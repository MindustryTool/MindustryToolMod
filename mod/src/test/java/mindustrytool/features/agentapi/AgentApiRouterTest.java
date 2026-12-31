package mindustrytool.features.agentapi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import mindustrytool.features.agentapi.routes.BatchRoutes;
import mindustrytool.features.agentapi.routes.ScriptRoutes;
import mindustrytool.features.agentapi.server.AgentApiCall;
import mindustrytool.features.agentapi.server.AgentApiException;
import mindustrytool.features.agentapi.server.AgentApiExecution;
import mindustrytool.features.agentapi.server.AgentApiJson;
import mindustrytool.features.agentapi.server.AgentApiParam;
import mindustrytool.features.agentapi.server.AgentApiResult;
import mindustrytool.features.agentapi.server.AgentApiRoute;
import mindustrytool.features.agentapi.server.AgentApiRouter;
import mindustrytool.features.agentapi.services.AgentScriptEngine;
import mindustrytool.features.agentapi.services.InstructionProvider;
import org.junit.jupiter.api.Test;
import solim.test.ArcTestEnv;

class AgentApiRouterTest extends ArcTestEnv {

    @Test
    void staticRouteTakesPrecedenceOverParamRouteAndRejectsDuplicates() {
        AgentApiRouter router = new AgentApiRouter();
        router.register(AgentApiRoute.builder()
                .method("GET")
                .path("/content/{type}")
                .summary("List content")
                .param(AgentApiParam.path("type", "string", "type"))
                .returns("list")
                .handler(call -> AgentApiResult.ok("param"))
                .build());
        router.register(AgentApiRoute.builder()
                .method("GET")
                .path("/content/search")
                .summary("Search content")
                .returns("list")
                .handler(call -> AgentApiResult.ok("static"))
                .build());

        AgentApiRouter.Match searchMatch = router.resolve("GET", "/content/search");
        assertNotNull(searchMatch);
        assertEquals("/content/search", searchMatch.route().path());

        AgentApiRouter.Match typeMatch = router.resolve("GET", "/content/block");
        assertNotNull(typeMatch);
        assertEquals("block", typeMatch.pathParams().get("type"));

        assertThrows(IllegalStateException.class, () -> router.register(AgentApiRoute.builder()
                .method("GET")
                .path("/content/search")
                .summary("Duplicate")
                .handler(call -> AgentApiResult.ok("dup"))
                .build()));
    }

    @Test
    void catalogAndInstructionExposeCompleteRouteMetadata() {
        AgentApiRouter router = new AgentApiRouter();
        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/echo")
                .summary("Echo value")
                .param(AgentApiParam.body("value", "string", true, null, "Value"))
                .returns("{value}")
                .execution(AgentApiExecution.WORKER)
                .timeout(2000L)
                .batchable(false)
                .handler(call -> AgentApiResult.ok(call.body()))
                .build());

        Map<String, Object> catalog = router.catalog("http://127.0.0.1:47800", InstructionProvider.WORKFLOW);
        assertEquals("1", catalog.get("version"));
        assertEquals("http://127.0.0.1:47800", catalog.get("baseUrl"));
        List<?> routes = (List<?>) catalog.get("routes");
        assertEquals(1, routes.size());
        Map<?, ?> entry = (Map<?, ?>) routes.get(0);
        assertEquals("POST", entry.get("method"));
        assertEquals("/echo", entry.get("path"));
        assertEquals("worker", entry.get("execution"));
        assertEquals(2000L, entry.get("timeoutMs"));
        assertEquals(false, entry.get("batchable"));

        String markdown = InstructionProvider.render("http://127.0.0.1:47800", "secret-token", router);
        assertTrue(markdown.contains("http://127.0.0.1:47800"));
        assertTrue(markdown.contains("secret-token"));
        assertTrue(markdown.contains("POST /echo"));

        String openMarkdown = InstructionProvider.render("http://127.0.0.1:47800", "secret-token", true, router);
        assertTrue(openMarkdown.contains("http://127.0.0.1:47800"));
        assertFalse(openMarkdown.contains("secret-token"));
        assertFalse(openMarkdown.contains("Authorization: Bearer"));
        assertTrue(openMarkdown.contains("POST /echo"));
    }

    @Test
    void batchRunsSequentiallyRespectsContinueOnErrorAndBlocksNestedOrWorker() throws Exception {
        AgentApiRouter router = new AgentApiRouter();
        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/ok")
                .summary("Ok")
                .handler(call -> AgentApiResult.ok("done"))
                .build());
        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/fail")
                .summary("Fail")
                .handler(call -> {
                    throw AgentApiException.conflict("boom", "failed", null);
                })
                .build());
        router.register(AgentApiRoute.builder()
                .method("GET")
                .path("/worker")
                .summary("Worker")
                .execution(AgentApiExecution.WORKER)
                .batchable(false)
                .handler(call -> AgentApiResult.ok("no"))
                .build());
        new BatchRoutes(router).register(router);

        AgentApiRoute.Handler batchHandler = router.resolve("POST", "/batch").route().handler();

        ObjectNode stopBody = AgentApiJson.nodes().objectNode();
        ArrayNode stopOps = stopBody.putArray("ops");
        stopOps.addObject().put("method", "POST").put("path", "/ok");
        stopOps.addObject().put("method", "POST").put("path", "/fail");
        stopOps.addObject().put("method", "POST").put("path", "/ok");
        Map<?, ?> stopResult = (Map<?, ?>) batchHandler.handle(
                new AgentApiCall("POST", "/batch", Collections.emptyMap(), Collections.emptyMap(), stopBody)).data();
        assertEquals(1, stopResult.get("succeeded"));
        assertEquals(1, stopResult.get("failed"));
        assertEquals(2, ((List<?>) stopResult.get("results")).size());

        ObjectNode continueBody = AgentApiJson.nodes().objectNode();
        continueBody.put("continueOnError", true);
        ArrayNode continueOps = continueBody.putArray("ops");
        continueOps.addObject().put("method", "POST").put("path", "/batch");
        continueOps.addObject().put("method", "GET").put("path", "/worker");
        continueOps.addObject().put("method", "POST").put("path", "/ok");
        Map<?, ?> continueResult = (Map<?, ?>) batchHandler.handle(
                new AgentApiCall("POST", "/batch", Collections.emptyMap(), Collections.emptyMap(), continueBody)).data();
        assertEquals(1, continueResult.get("succeeded"));
        assertEquals(2, continueResult.get("failed"));
        assertEquals(3, ((List<?>) continueResult.get("results")).size());
    }

    @Test
    void scriptRouteReturns403WhenDisabledAndExecutesWhenEnabled() throws Exception {
        AtomicBoolean jsEnabled = new AtomicBoolean(false);
        AgentScriptEngine engine = new AgentScriptEngine();
        AgentApiRouter router = new AgentApiRouter();
        new ScriptRoutes(engine, jsEnabled::get).register(router);

        AgentApiRoute.Handler handler = router.resolve("POST", "/js").route().handler();
        ObjectNode body = AgentApiJson.nodes().objectNode().put("code", "1 + 2");
        AgentApiCall call = new AgentApiCall("POST", "/js", Collections.emptyMap(), Collections.emptyMap(), body);

        AgentApiException disabled = assertThrows(AgentApiException.class, () -> handler.handle(call));
        assertEquals(403, disabled.status());
        assertEquals("js_disabled", disabled.code());

        String disabledMarkdown = InstructionProvider.render("http://127.0.0.1:47800", "tok", false, false, router);
        assertTrue(disabledMarkdown.contains("currently disabled"));

        jsEnabled.set(true);
        Map<?, ?> result = (Map<?, ?>) handler.handle(call).data();
        assertEquals("3", result.get("result"));

        String enabledMarkdown = InstructionProvider.render("http://127.0.0.1:47800", "tok", false, true, router);
        assertFalse(enabledMarkdown.contains("currently disabled"));

        engine.dispose();
    }
}
