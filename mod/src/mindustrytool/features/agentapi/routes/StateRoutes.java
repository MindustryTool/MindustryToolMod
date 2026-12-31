package mindustrytool.features.agentapi.routes;

import arc.Core;
import arc.math.Mathf;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import mindustry.Vars;
import mindustry.game.Team;
import mindustry.world.blocks.storage.CoreBlock.CoreBuild;
import mindustrytool.features.agentapi.server.AgentApiParam;
import mindustrytool.features.agentapi.server.AgentApiResult;
import mindustrytool.features.agentapi.server.AgentApiRoute;
import mindustrytool.features.agentapi.server.AgentApiRouter;
import mindustrytool.features.agentapi.server.AgentApiValidation;
import mindustrytool.features.agentapi.services.RulesCodec;
import mindustrytool.features.agentapi.services.TickStepper;
import mindustrytool.features.agentapi.services.TileMapper;
import mindustrytool.features.agentapi.services.WorldMutationService;

public final class StateRoutes implements AgentRouteModule {

    private static final Set<String> CAMERA_FIELDS = new HashSet<>(Arrays.asList("x", "y", "zoom"));
    private static final Set<String> RULES_FIELDS = new HashSet<>(Arrays.asList("changes"));

    private final TickStepper tickStepper;

    public StateRoutes(TickStepper tickStepper) {
        this.tickStepper = tickStepper;
    }

    @Override
    public void register(AgentApiRouter router) {
        router.register(AgentApiRoute.builder()
                .method("GET")
                .path("/state")
                .summary("Read current game state, map metadata, player, team core items, and rules")
                .returns("{gameLoaded, paused, tick, speed, wave, waveTimer, gameOver, map, player, team, rules}")
                .handler(call -> AgentApiResult.ok(readState()))
                .build());

        router.register(AgentApiRoute.builder()
                .method("GET")
                .path("/player")
                .summary("Read local player position, team, and controlled unit")
                .returns("{present, name, x, y, tileX, tileY, team, admin, unit}")
                .handler(call -> AgentApiResult.ok(WorldMutationService.playerState()))
                .build());

        router.register(AgentApiRoute.builder()
                .method("GET")
                .path("/camera")
                .summary("Read current camera position, zoom, and renderer zoom limits")
                .returns("{x, y, zoom, minZoom, maxZoom}")
                .handler(call -> AgentApiResult.ok(readCamera()))
                .build());

        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/camera")
                .summary("Move camera position and/or zoom (clamped to renderer minZoom-maxZoom)")
                .params(
                        AgentApiParam.body("x", "number", false, null, "World X coordinate"),
                        AgentApiParam.body("y", "number", false, null, "World Y coordinate"),
                        AgentApiParam.body("zoom", "number", false, null, "Camera zoom factor"))
                .returns("{x, y, zoom, minZoom, maxZoom}")
                .handler(call -> {
                    ObjectNode body = call.bodyObject(CAMERA_FIELDS);
                    Float x = AgentApiValidation.optionalNumber(body, "x");
                    Float y = AgentApiValidation.optionalNumber(body, "y");
                    Float zoom = AgentApiValidation.optionalNumber(body, "zoom");
                    if (Core.camera != null && (x != null || y != null)) {
                        Core.camera.position.set(
                                x != null ? x : Core.camera.position.x,
                                y != null ? y : Core.camera.position.y);
                    }
                    if (Vars.renderer != null && zoom != null) {
                        Vars.renderer.setScale(Mathf.clamp(zoom, Vars.renderer.minZoom, Vars.renderer.maxZoom));
                    }
                    return AgentApiResult.ok(readCamera());
                })
                .build());

        router.register(AgentApiRoute.builder()
                .method("GET")
                .path("/rules")
                .summary("Read current game rules")
                .returns("map of rule field names to values")
                .handler(call -> {
                    TileMapper.requireGame();
                    return AgentApiResult.ok(RulesCodec.read(Vars.state.rules));
                })
                .build());

        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/rules")
                .summary("Update one or more game rules")
                .param(AgentApiParam.body("changes", "object", true, null, "Map of rule field/id to new value"))
                .returns("updated rules map")
                .handler(call -> {
                    TileMapper.requireGame();
                    ObjectNode body = call.bodyObject(RULES_FIELDS);
                    ObjectNode changes = AgentApiValidation.object(AgentApiValidation.require(body, "changes"), "changes");
                    return AgentApiResult.ok(RulesCodec.apply(Vars.state.rules, changes));
                })
                .build());
    }

    private Map<String, Object> readState() {
        Map<String, Object> result = new LinkedHashMap<>();
        boolean loaded = Vars.state != null && Vars.state.isGame() && Vars.world != null;
        result.put("gameLoaded", loaded);
        if (!loaded) {
            return result;
        }
        result.put("paused", Vars.state.isPaused());
        result.put("tick", Vars.state.tick);
        result.put("speed", tickStepper.speed());
        result.put("wave", Vars.state.wave);
        result.put("waveTimer", Vars.state.wavetime);
        result.put("gameOver", Vars.state.gameOver);

        Map<String, Object> map = new LinkedHashMap<>();
        map.put("name", Vars.state.map != null ? Vars.state.map.name() : "");
        map.put("width", Vars.world.width());
        map.put("height", Vars.world.height());
        map.put("tileSize", Vars.tilesize);
        result.put("map", map);

        result.put("player", WorldMutationService.playerState());

        Team team = WorldMutationService.defaultTeam();
        Map<String, Object> teamInfo = TileMapper.teamOf(team);
        CoreBuild core = team.core();
        if (core != null && core.items != null) {
            Map<String, Integer> items = new LinkedHashMap<>();
            core.items.each((item, amount) -> {
                if (amount > 0) {
                    items.put(item.name, amount);
                }
            });
            teamInfo.put("coreItems", items);
        }
        result.put("team", teamInfo);
        result.put("rules", RulesCodec.read(Vars.state.rules));
        return result;
    }

    private Map<String, Object> readCamera() {
        Map<String, Object> result = new LinkedHashMap<>();
        if (Core.camera != null) {
            result.put("x", Core.camera.position.x);
            result.put("y", Core.camera.position.y);
        }
        if (Vars.renderer != null) {
            result.put("zoom", Vars.renderer.getScale());
            result.put("minZoom", Vars.renderer.minZoom);
            result.put("maxZoom", Vars.renderer.maxZoom);
        }
        return result;
    }
}
