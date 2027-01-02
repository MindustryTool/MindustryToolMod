package mindustrytool.features.agentapi.routes;

import mindustrytool.features.agentapi.server.AgentApiParam;
import mindustrytool.features.agentapi.server.AgentApiResult;
import mindustrytool.features.agentapi.server.AgentApiRoute;
import mindustrytool.features.agentapi.server.AgentApiRouter;
import mindustrytool.features.agentapi.server.AgentApiValidation;
import mindustrytool.features.agentapi.services.NetworkDiagnosticService;

public final class DiagnosticRoutes implements AgentRouteModule {

    @Override
    public void register(AgentApiRouter router) {
        router.register(AgentApiRoute.builder()
                .method("GET")
                .path("/networks/power")
                .summary("Inspect live power graphs sorted by lowest satisfaction first")
                .param(AgentApiParam.query("team", "string", "Team name or id"))
                .returns("array of power graph diagnostics")
                .handler(call -> AgentApiResult.ok(
                        NetworkDiagnosticService.powerNetworks(call.queryParam("team"))))
                .build());

        router.register(AgentApiRoute.builder()
                .method("GET")
                .path("/blocks/status")
                .summary("Inspect building status, efficiency, and bottlenecks (defaults to problem blocks only)")
                .params(
                        AgentApiParam.query("team", "string", "Team name or id"),
                        AgentApiParam.query("status", "string", "BlockStatus name filter"),
                        AgentApiParam.query("type", "string", "Block name filter"),
                        AgentApiParam.query("x", "number", "World center X"),
                        AgentApiParam.query("y", "number", "World center Y"),
                        AgentApiParam.query("radius", "number", "World radius"),
                        AgentApiParam.query("onlyProblems", "boolean", "true", "Filter out healthy active blocks"),
                        AgentApiParam.query("maxItems", "int", "200", "Max returned blocks (1-500)"))
                .returns("{scanned, countsByStatus, returned, blocks}")
                .handler(call -> AgentApiResult.ok(NetworkDiagnosticService.blockStatus(
                        call.queryParam("team"),
                        call.queryParam("status"),
                        call.queryParam("type"),
                        AgentApiValidation.parseFloat(call.queryString("x", "0"), "x"),
                        AgentApiValidation.parseFloat(call.queryString("y", "0"), "y"),
                        AgentApiValidation.parseFloat(call.queryString("radius", "0"), "radius"),
                        call.queryBool("onlyProblems", true),
                        call.queryInt("maxItems", 200))))
                .build());
    }
}
