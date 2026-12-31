package mindustrytool.features.agentapi.routes;

import mindustrytool.features.agentapi.server.AgentApiExecution;
import mindustrytool.features.agentapi.server.AgentApiParam;
import mindustrytool.features.agentapi.server.AgentApiResult;
import mindustrytool.features.agentapi.server.AgentApiRoute;
import mindustrytool.features.agentapi.server.AgentApiRouter;
import mindustrytool.features.agentapi.services.ScreenshotBridge;

public final class ScreenshotRoutes implements AgentRouteModule {

    private final ScreenshotBridge bridge;

    public ScreenshotRoutes(ScreenshotBridge bridge) {
        this.bridge = bridge;
    }

    @Override
    public void register(AgentApiRouter router) {
        router.register(AgentApiRoute.builder()
                .method("GET")
                .path("/screenshot")
                .summary("Capture a fresh rendered frame and return image/png bytes")
                .param(AgentApiParam.query("includeUi", "boolean", "false", "Include UI overlay"))
                .returns("image/png binary")
                .execution(AgentApiExecution.WORKER)
                .timeout(15_000L)
                .batchable(false)
                .handler(call -> AgentApiResult.binary(
                        bridge.capturePng(call.queryBool("includeUi", false)),
                        "image/png"))
                .build());
    }
}
