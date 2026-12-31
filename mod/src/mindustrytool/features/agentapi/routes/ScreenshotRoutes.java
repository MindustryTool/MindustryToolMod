package mindustrytool.features.agentapi.routes;

import mindustrytool.features.agentapi.server.AgentApiException;
import mindustrytool.features.agentapi.server.AgentApiExecution;
import mindustrytool.features.agentapi.server.AgentApiParam;
import mindustrytool.features.agentapi.server.AgentApiResult;
import mindustrytool.features.agentapi.server.AgentApiRoute;
import mindustrytool.features.agentapi.server.AgentApiRouter;
import mindustrytool.features.agentapi.services.DisplayCaptureBridge;
import mindustrytool.features.agentapi.services.ScreenshotBridge;

public final class ScreenshotRoutes implements AgentRouteModule {

    private final ScreenshotBridge bridge;
    private final DisplayCaptureBridge displayBridge;

    public ScreenshotRoutes(ScreenshotBridge bridge) {
        this(bridge, new DisplayCaptureBridge(() -> false));
    }

    public ScreenshotRoutes(ScreenshotBridge bridge, DisplayCaptureBridge displayBridge) {
        this.bridge = bridge;
        this.displayBridge = displayBridge;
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

        router.register(AgentApiRoute.builder()
                .method("GET")
                .path("/display/capture")
                .summary("Capture a logic display framebuffer directly as image/png (flushes pending commands)")
                .params(
                        AgentApiParam.query("x", "int", "Display tile X"),
                        AgentApiParam.query("y", "int", "Display tile Y"),
                        AgentApiParam.query("ensureBuffer", "boolean", "false",
                                "Allocate buffer if uninitialized (otherwise returns 409 buffer_not_initialized)"))
                .returns("image/png binary")
                .execution(AgentApiExecution.WORKER)
                .timeout(15_000L)
                .batchable(false)
                .handler(call -> {
                    if (call.queryParam("x") == null || call.queryParam("y") == null) {
                        throw AgentApiException.badRequest("Query parameters 'x' and 'y' are required");
                    }
                    int x = call.queryInt("x", 0);
                    int y = call.queryInt("y", 0);
                    boolean ensureBuffer = call.queryBool("ensureBuffer", false);
                    return AgentApiResult.binary(displayBridge.capturePng(x, y, ensureBuffer), "image/png");
                })
                .build());
    }
}
