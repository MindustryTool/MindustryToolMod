package mindustrytool.features.agentapi.routes;

import arc.func.Prov;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import mindustrytool.features.agentapi.server.AgentApiException;
import mindustrytool.features.agentapi.server.AgentApiParam;
import mindustrytool.features.agentapi.server.AgentApiResult;
import mindustrytool.features.agentapi.server.AgentApiRoute;
import mindustrytool.features.agentapi.server.AgentApiRouter;
import mindustrytool.features.agentapi.server.AgentApiValidation;
import mindustrytool.features.agentapi.services.AgentScriptEngine;

public final class ScriptRoutes implements AgentRouteModule {

    private static final Set<String> SCRIPT_FIELDS = new HashSet<>(Arrays.asList("code"));

    private final AgentScriptEngine engine;
    private final Prov<Boolean> jsEnabled;

    public ScriptRoutes(AgentScriptEngine engine) {
        this(engine, () -> false);
    }

    public ScriptRoutes(AgentScriptEngine engine, Prov<Boolean> jsEnabled) {
        this.engine = engine;
        this.jsEnabled = jsEnabled;
    }

    @Override
    public void register(AgentApiRouter router) {
        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/js")
                .summary("Execute JavaScript in a dedicated persistent Rhino context (5s timeout; disabled by default)")
                .param(AgentApiParam.body("code", "string", true, null, "JavaScript source (max 256 KB)"))
                .returns("{result, stdout}")
                .timeout(10_000L)
                .handler(call -> {
                    if (!Boolean.TRUE.equals(jsEnabled.get())) {
                        throw AgentApiException.routeDisabled("js_disabled",
                                "JavaScript execution route is disabled in AI Agent API settings");
                    }
                    ObjectNode body = call.bodyObject(SCRIPT_FIELDS);
                    return AgentApiResult.ok(engine.execute(AgentApiValidation.string(body, "code")));
                })
                .build());
    }
}
