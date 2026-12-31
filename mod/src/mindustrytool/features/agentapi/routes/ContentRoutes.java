package mindustrytool.features.agentapi.routes;

import mindustrytool.features.agentapi.server.AgentApiParam;
import mindustrytool.features.agentapi.server.AgentApiResult;
import mindustrytool.features.agentapi.server.AgentApiRoute;
import mindustrytool.features.agentapi.server.AgentApiRouter;
import mindustrytool.features.agentapi.services.ContentCatalog;

public final class ContentRoutes implements AgentRouteModule {

    @Override
    public void register(AgentApiRouter router) {
        router.register(AgentApiRoute.builder()
                .method("GET")
                .path("/content")
                .summary("Read content registry index with counts per type")
                .returns("{block, item, liquid, status, unit}")
                .handler(call -> AgentApiResult.ok(ContentCatalog.index()))
                .build());

        router.register(AgentApiRoute.builder()
                .method("GET")
                .path("/content/search")
                .summary("Search loaded content across all types or within one type")
                .params(
                        AgentApiParam.query("type", "string", "Optional content type filter"),
                        AgentApiParam.query("q", "string", "Search query"),
                        AgentApiParam.query("limit", "int", "50", "Maximum results"))
                .returns("array of content summaries")
                .handler(call -> {
                    String type = call.queryParam("type");
                    String query = call.queryString("q", "");
                    int limit = Math.max(1, Math.min(call.queryInt("limit", 50), 500));
                    return AgentApiResult.ok(ContentCatalog.search(type, query, limit));
                })
                .build());

        router.register(AgentApiRoute.builder()
                .method("GET")
                .path("/content/{type}")
                .summary("List loaded content of a type with optional filters")
                .params(
                        AgentApiParam.path("type", "string", "block, item, liquid, status, or unit"),
                        AgentApiParam.query("category", "string", "Block category filter"),
                        AgentApiParam.query("hasLogic", "boolean", "Filter blocks with logic capability"),
                        AgentApiParam.query("q", "string", "Search filter"),
                        AgentApiParam.query("limit", "int", "500", "Maximum results"))
                .returns("array of content summaries")
                .handler(call -> {
                    String type = call.pathParam("type");
                    String category = call.queryParam("category");
                    String hasLogicRaw = call.queryParam("hasLogic");
                    Boolean hasLogic = hasLogicRaw != null && !hasLogicRaw.isEmpty()
                            ? call.queryBool("hasLogic", false)
                            : null;
                    String query = call.queryParam("q");
                    int limit = Math.max(1, Math.min(call.queryInt("limit", 500), 2000));
                    return AgentApiResult.ok(ContentCatalog.list(type, category, hasLogic, query, limit));
                })
                .build());

        router.register(AgentApiRoute.builder()
                .method("GET")
                .path("/content/{type}/{name}")
                .summary("Read detailed stats for a single content entry")
                .params(
                        AgentApiParam.path("type", "string", "block, item, liquid, status, or unit"),
                        AgentApiParam.path("name", "string", "Content internal name"))
                .returns("detailed content object")
                .handler(call -> AgentApiResult.ok(
                        ContentCatalog.detail(ContentCatalog.requireByName(call.pathParam("type"), call.pathParam("name")))))
                .build());
    }
}
