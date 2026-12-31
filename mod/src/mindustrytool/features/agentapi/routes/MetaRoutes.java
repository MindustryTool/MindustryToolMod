package mindustrytool.features.agentapi.routes;

import arc.func.Prov;
import java.util.LinkedHashMap;
import java.util.Map;
import mindustrytool.features.agentapi.server.AgentApiExecution;
import mindustrytool.features.agentapi.server.AgentApiResult;
import mindustrytool.features.agentapi.server.AgentApiRoute;
import mindustrytool.features.agentapi.server.AgentApiRouter;
import mindustrytool.features.agentapi.services.InstructionProvider;

public final class MetaRoutes implements AgentRouteModule {

    private final Prov<String> baseUrl;
    private final Prov<String> token;
    private final Prov<Boolean> skipAuth;
    private final Prov<Boolean> jsEnabled;
    private final AgentApiRouter router;

    public MetaRoutes(Prov<String> baseUrl, Prov<String> token, AgentApiRouter router) {
        this(baseUrl, token, () -> false, () -> false, router);
    }

    public MetaRoutes(Prov<String> baseUrl, Prov<String> token, Prov<Boolean> skipAuth, AgentApiRouter router) {
        this(baseUrl, token, skipAuth, () -> false, router);
    }

    public MetaRoutes(Prov<String> baseUrl, Prov<String> token, Prov<Boolean> skipAuth, Prov<Boolean> jsEnabled,
            AgentApiRouter router) {
        this.baseUrl = baseUrl;
        this.token = token;
        this.skipAuth = skipAuth;
        this.jsEnabled = jsEnabled;
        this.router = router;
    }

    @Override
    public void register(AgentApiRouter target) {
        target.register(AgentApiRoute.builder()
                .method("GET")
                .path("/routes")
                .summary("List all available API routes and schemas")
                .returns("{version, baseUrl, workflow, routes}")
                .execution(AgentApiExecution.WORKER)
                .batchable(false)
                .handler(call -> AgentApiResult.ok(router.catalog(baseUrl.get(), InstructionProvider.WORKFLOW)))
                .build());

        target.register(AgentApiRoute.builder()
                .method("GET")
                .path("/instruction")
                .summary("Return the rendered markdown agent instruction prompt")
                .returns("{markdown}")
                .execution(AgentApiExecution.WORKER)
                .batchable(false)
                .handler(call -> {
                    Map<String, Object> data = new LinkedHashMap<>();
                    data.put("markdown", InstructionProvider.render(baseUrl.get(), token.get(),
                            Boolean.TRUE.equals(skipAuth.get()),
                            Boolean.TRUE.equals(jsEnabled.get()),
                            router));
                    return AgentApiResult.ok(data);
                })
                .build());
    }
}
