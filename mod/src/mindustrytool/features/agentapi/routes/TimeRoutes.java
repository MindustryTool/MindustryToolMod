package mindustrytool.features.agentapi.routes;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import mindustry.Vars;
import mindustrytool.features.agentapi.server.AgentApiCall;
import mindustrytool.features.agentapi.server.AgentApiException;
import mindustrytool.features.agentapi.server.AgentApiExecution;
import mindustrytool.features.agentapi.server.AgentApiParam;
import mindustrytool.features.agentapi.server.AgentApiResult;
import mindustrytool.features.agentapi.server.AgentApiRoute;
import mindustrytool.features.agentapi.server.AgentApiRouter;
import mindustrytool.features.agentapi.server.AgentApiValidation;
import mindustrytool.features.agentapi.server.AgentMainThreadDispatcher;
import mindustrytool.features.agentapi.services.TickStepper;
import mindustrytool.features.agentapi.services.TileMapper;

public final class TimeRoutes implements AgentRouteModule {

    private static final Set<String> PAUSE_FIELDS = new HashSet<>(Arrays.asList("paused"));
    private static final Set<String> SPEED_FIELDS = new HashSet<>(Arrays.asList("multiplier"));
    private static final Set<String> TICKS_FIELDS = new HashSet<>(Arrays.asList("ticks"));

    private final TickStepper stepper;
    private final AgentMainThreadDispatcher dispatcher;

    public TimeRoutes(TickStepper stepper, AgentMainThreadDispatcher dispatcher) {
        this.stepper = stepper;
        this.dispatcher = dispatcher;
    }

    @Override
    public void register(AgentApiRouter router) {
        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/pause")
                .summary("Pause or resume the game simulation")
                .param(AgentApiParam.body("paused", "boolean", true, null, "True to pause, false to resume"))
                .returns("{paused, tick}")
                .handler(call -> {
                    ObjectNode body = call.bodyObject(PAUSE_FIELDS);
                    return AgentApiResult.ok(stepper.setPaused(AgentApiValidation.bool(body, "paused")));
                })
                .build());

        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/speed")
                .summary("Set simulation speed multiplier")
                .param(AgentApiParam.body("multiplier", "number", true, null, "Speed multiplier (0.0625 to 16)"))
                .returns("{speed}")
                .handler(call -> {
                    ObjectNode body = call.bodyObject(SPEED_FIELDS);
                    return AgentApiResult.ok(stepper.setSpeed(AgentApiValidation.number(body, "multiplier")));
                })
                .build());

        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/step")
                .summary("Pause and advance exactly N fixed-delta logic ticks")
                .param(AgentApiParam.body("ticks", "int", true, null, "Ticks to advance (1 to 3600)"))
                .returns("{stepped, startTick, tick, paused}")
                .timeout(60_000L)
                .batchable(false)
                .handler(call -> {
                    ObjectNode body = call.bodyObject(TICKS_FIELDS);
                    return AgentApiResult.ok(stepper.step(AgentApiValidation.integer(body, "ticks")));
                })
                .build());

        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/wait")
                .summary("Wait for N natural ticks to elapse (max 60s, 409 if paused)")
                .param(AgentApiParam.body("ticks", "int", true, null, "Ticks to wait"))
                .returns("{startTick, tick, elapsedTicks}")
                .execution(AgentApiExecution.WORKER)
                .timeout(65_000L)
                .batchable(false)
                .handler(this::handleWait)
                .build());
    }

    private AgentApiResult handleWait(AgentApiCall call) throws Exception {
        ObjectNode body = call.bodyObject(TICKS_FIELDS);
        int ticks = AgentApiValidation.integer(body, "ticks");
        if (ticks < 1) {
            throw AgentApiException.badRequest("Field 'ticks' must be >= 1");
        }
        double startTick = readTickAndRequireUnpaused(call);
        double target = startTick + ticks;
        long deadline = System.currentTimeMillis() + TickStepper.MAX_WAIT_MS;
        while (true) {
            if (System.currentTimeMillis() > deadline) {
                throw AgentApiException.timeout("Timed out waiting for ticks", null);
            }
            Thread.sleep(25L);
            double current = readTickAndRequireUnpaused(call);
            if (current >= target) {
                Map<String, Object> result = new LinkedHashMap<>();
                result.put("startTick", startTick);
                result.put("tick", current);
                result.put("elapsedTicks", current - startTick);
                return AgentApiResult.ok(result);
            }
        }
    }

    private double readTickAndRequireUnpaused(AgentApiCall call) throws Exception {
        AgentApiResult result = dispatcher.dispatch(c -> {
            TileMapper.requireGame();
            if (Vars.state.isPaused()) {
                throw AgentApiException.conflict("paused", "Cannot wait while game is paused", null);
            }
            return AgentApiResult.ok(Vars.state.tick);
        }, call, 5_000L);
        return ((Number) result.data()).doubleValue();
    }
}
