package mindustrytool.features.agentapi.routes;

import mindustrytool.features.agentapi.server.AgentApiException;
import mindustrytool.features.agentapi.server.AgentApiExecution;
import mindustrytool.features.agentapi.server.AgentApiParam;
import mindustrytool.features.agentapi.server.AgentApiResult;
import mindustrytool.features.agentapi.server.AgentApiRoute;
import mindustrytool.features.agentapi.server.AgentApiRouter;
import mindustrytool.features.agentapi.services.SourceRepository;

public final class SourceRoutes implements AgentRouteModule {

    private final SourceRepository repository;

    public SourceRoutes(SourceRepository repository) {
        this.repository = repository;
    }

    @Override
    public void register(AgentApiRouter router) {
        router.register(AgentApiRoute.builder()
                .method("GET")
                .path("/source/search")
                .summary("Search cached Mindustry source files (first call downloads the archive and may take >30s; falls back to reflection offline)")
                .params(
                        AgentApiParam.query("q", "string", "Search query"),
                        AgentApiParam.query("regex", "boolean", "false", "Treat query as regex"),
                        AgentApiParam.query("path", "string", "Substring filter on relative path"),
                        AgentApiParam.query("limit", "int", "50", "Maximum matches"))
                .returns("{version, source, matches: [{path, line, preview, source?}]}")
                .execution(AgentApiExecution.WORKER)
                .timeout(60_000L)
                .batchable(false)
                .handler(call -> {
                    String query = call.queryParam("q");
                    if (query == null || query.isEmpty()) {
                        throw AgentApiException.badRequest("Query parameter 'q' is required");
                    }
                    boolean regex = call.queryBool("regex", false);
                    String pathFilter = call.queryParam("path");
                    int limit = call.queryInt("limit", 50);
                    return AgentApiResult.ok(repository.search(query, regex, pathFilter, limit));
                })
                .build());

        router.register(AgentApiRoute.builder()
                .method("GET")
                .path("/source/file")
                .summary("Read numbered lines from a cached Mindustry source file")
                .params(
                        AgentApiParam.query("path", "string", "Relative file path inside repo root"),
                        AgentApiParam.query("start", "int", "1", "First line (1-indexed)"),
                        AgentApiParam.query("end", "int", "300", "Last line (inclusive)"))
                .returns("{version, source, path, start, end, totalLines, lines}")
                .execution(AgentApiExecution.WORKER)
                .timeout(60_000L)
                .batchable(false)
                .handler(call -> {
                    String path = call.queryParam("path");
                    if (path == null || path.isEmpty()) {
                        throw AgentApiException.badRequest("Query parameter 'path' is required");
                    }
                    int start = call.queryInt("start", 1);
                    int end = call.queryInt("end", start + 299);
                    return AgentApiResult.ok(repository.readFile(path, start, end));
                })
                .build());
    }
}
