package mindustrytool.features.agentapi.routes;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import mindustrytool.features.agentapi.server.AgentApiExecution;
import mindustrytool.features.agentapi.server.AgentApiParam;
import mindustrytool.features.agentapi.server.AgentApiResult;
import mindustrytool.features.agentapi.server.AgentApiRoute;
import mindustrytool.features.agentapi.server.AgentApiRouter;
import mindustrytool.features.agentapi.services.AgentCommandLog;
import mindustrytool.features.agentapi.services.AgentLogEntry;

public final class LogRoutes implements AgentRouteModule {

    private final AgentCommandLog commandLog;

    public LogRoutes(AgentCommandLog commandLog) {
        this.commandLog = commandLog;
    }

    @Override
    public void register(AgentApiRouter router) {
        router.register(AgentApiRoute.builder()
                .method("GET")
                .path("/logs")
                .summary("Read command log entries oldest to newest (max 2000)")
                .params(
                        AgentApiParam.query("limit", "int", "100", "Maximum entries"),
                        AgentApiParam.query("since", "long", "0", "Epoch millis lower bound"))
                .returns("array of command log entries")
                .execution(AgentApiExecution.WORKER)
                .batchable(false)
                .handler(call -> {
                    int limit = Math.max(1, Math.min(call.queryInt("limit", 100), AgentCommandLog.MAX_ENTRIES));
                    long since = call.queryLong("since", 0L);
                    List<AgentLogEntry> entries = commandLog.snapshot(limit, since);
                    List<Map<String, Object>> result = new ArrayList<>(entries.size());
                    for (AgentLogEntry entry : entries) {
                        result.add(entry.toMap());
                    }
                    return AgentApiResult.ok(result);
                })
                .build());
    }
}
