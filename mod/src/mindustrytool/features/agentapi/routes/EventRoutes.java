package mindustrytool.features.agentapi.routes;

import mindustrytool.features.agentapi.server.AgentApiExecution;
import mindustrytool.features.agentapi.server.AgentApiParam;
import mindustrytool.features.agentapi.server.AgentApiResult;
import mindustrytool.features.agentapi.server.AgentApiRoute;
import mindustrytool.features.agentapi.server.AgentApiRouter;
import mindustrytool.features.agentapi.services.AgentEventLog;

public final class EventRoutes implements AgentRouteModule {

    private final AgentEventLog eventLog;

    public EventRoutes(AgentEventLog eventLog) {
        this.eventLog = eventLog;
    }

    @Override
    public void register(AgentApiRouter router) {
        router.register(AgentApiRoute.builder()
                .method("GET")
                .path("/events/recent")
                .summary("Read bounded ring buffer of recent game events (supports delta polling via since)")
                .params(
                        AgentApiParam.query("since", "int", "0", "Return events with seq greater than this"),
                        AgentApiParam.query("type", "string", "Optional event type filter"),
                        AgentApiParam.query("limit", "int", "50", "Max returned events (1-200)"))
                .returns("{latestSeq, count, events: [{seq, timestamp, type, summary, data}]}")
                .execution(AgentApiExecution.WORKER)
                .handler(call -> AgentApiResult.ok(eventLog.query(
                        call.queryLong("since", 0L),
                        call.queryParam("type"),
                        call.queryInt("limit", 50))))
                .build());
    }
}
