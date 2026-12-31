package mindustrytool.features.agentapi.routes;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import mindustrytool.features.agentapi.server.AgentApiParam;
import mindustrytool.features.agentapi.server.AgentApiResult;
import mindustrytool.features.agentapi.server.AgentApiRoute;
import mindustrytool.features.agentapi.server.AgentApiRouter;
import mindustrytool.features.agentapi.server.AgentApiValidation;
import mindustrytool.features.agentapi.services.PlayerInputOverride;
import mindustrytool.features.agentapi.services.WorldMutationService;

public final class EntityRoutes implements AgentRouteModule {

    private static final Set<String> MOVE_FIELDS = new HashSet<>(Arrays.asList("x", "y", "tileX", "tileY"));
    private static final Set<String> INPUT_FIELDS = new HashSet<>(
            Arrays.asList("x", "y", "tileX", "tileY", "shooting", "ticks", "clear"));
    private static final Set<String> RESPAWN_FIELDS = new HashSet<>(Arrays.asList("team"));
    private static final Set<String> SPAWN_FIELDS = new HashSet<>(Arrays.asList("type", "x", "y", "team", "count"));
    private static final Set<String> KILL_FIELDS = new HashSet<>(
            Arrays.asList("ids", "type", "team", "x", "y", "radius"));
    private static final Set<String> ITEMS_FIELDS = new HashSet<>(Arrays.asList("team", "item", "amount", "mode"));

    private final PlayerInputOverride inputOverride;

    public EntityRoutes() {
        this(new PlayerInputOverride(() -> false));
    }

    public EntityRoutes(PlayerInputOverride inputOverride) {
        this.inputOverride = inputOverride;
    }

    @Override
    public void register(AgentApiRouter router) {
        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/player/move")
                .summary("Move the local player to world or tile coordinates")
                .params(
                        AgentApiParam.body("x", "number", false, null, "World X"),
                        AgentApiParam.body("y", "number", false, null, "World Y"),
                        AgentApiParam.body("tileX", "int", false, null, "Tile X"),
                        AgentApiParam.body("tileY", "int", false, null, "Tile Y"))
                .returns("updated player state")
                .handler(call -> {
                    ObjectNode body = call.bodyObject(MOVE_FIELDS);
                    Float x = AgentApiValidation.optionalNumber(body, "x");
                    Float y = AgentApiValidation.optionalNumber(body, "y");
                    Integer tileX = AgentApiValidation.optionalInteger(body, "tileX");
                    Integer tileY = AgentApiValidation.optionalInteger(body, "tileY");
                    return AgentApiResult.ok(WorldMutationService.movePlayer(x, y, tileX, tileY));
                })
                .build());

        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/player/input")
                .summary("Override local player aim and shooting for N game ticks (clear=true releases early)")
                .params(
                        AgentApiParam.body("x", "number", false, null, "World aim X"),
                        AgentApiParam.body("y", "number", false, null, "World aim Y"),
                        AgentApiParam.body("tileX", "int", false, null, "Tile aim X"),
                        AgentApiParam.body("tileY", "int", false, null, "Tile aim Y"),
                        AgentApiParam.body("shooting", "boolean", false, null, "Override shooting flag"),
                        AgentApiParam.body("ticks", "int", false, "3", "Unpaused game ticks to hold (1-600)"),
                        AgentApiParam.body("clear", "boolean", false, "false", "Release active override immediately"))
                .returns("{active, remainingTicks, hasAim, x, y, hasShooting, shooting, player}")
                .handler(call -> {
                    ObjectNode body = call.bodyObject(INPUT_FIELDS);
                    Float x = AgentApiValidation.optionalNumber(body, "x");
                    Float y = AgentApiValidation.optionalNumber(body, "y");
                    Integer tileX = AgentApiValidation.optionalInteger(body, "tileX");
                    Integer tileY = AgentApiValidation.optionalInteger(body, "tileY");
                    Boolean shooting = AgentApiValidation.optionalBool(body, "shooting");
                    Integer ticks = AgentApiValidation.optionalInteger(body, "ticks");
                    Boolean clear = AgentApiValidation.optionalBool(body, "clear");
                    return AgentApiResult.ok(inputOverride.apply(
                            x, y, tileX, tileY, shooting, ticks, Boolean.TRUE.equals(clear)));
                })
                .build());

        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/player/respawn")
                .summary("Request player unit spawn at the team's core")
                .param(AgentApiParam.body("team", "string", false, "player team", "Team name or id"))
                .returns("updated player state")
                .handler(call -> {
                    String team = null;
                    if (call.body() != null && !call.body().isNull()) {
                        ObjectNode body = call.bodyObject(RESPAWN_FIELDS);
                        team = AgentApiValidation.optionalString(body, "team");
                    }
                    return AgentApiResult.ok(WorldMutationService.respawnPlayer(team));
                })
                .build());

        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/units/spawn")
                .summary("Spawn one or more units at world coordinates")
                .params(
                        AgentApiParam.body("type", "string", true, null, "Unit type name"),
                        AgentApiParam.body("x", "number", true, null, "World X"),
                        AgentApiParam.body("y", "number", true, null, "World Y"),
                        AgentApiParam.body("team", "string", false, "player team", "Team name or id"),
                        AgentApiParam.body("count", "int", false, "1", "Number of units (1-100)"))
                .returns("array of spawned units")
                .handler(call -> {
                    ObjectNode body = call.bodyObject(SPAWN_FIELDS);
                    String type = AgentApiValidation.string(body, "type");
                    float x = AgentApiValidation.number(body, "x");
                    float y = AgentApiValidation.number(body, "y");
                    String team = AgentApiValidation.optionalString(body, "team");
                    Integer count = AgentApiValidation.optionalInteger(body, "count");
                    return AgentApiResult.ok(WorldMutationService.spawnUnits(type, x, y, team, count != null ? count : 1));
                })
                .build());

        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/units/kill")
                .summary("Kill units by IDs or by type, team, and optional world radius")
                .params(
                        AgentApiParam.body("ids", "array", false, null, "Array of unit IDs"),
                        AgentApiParam.body("type", "string", false, null, "Unit type name"),
                        AgentApiParam.body("team", "string", false, null, "Team name or id"),
                        AgentApiParam.body("x", "number", false, null, "World center X"),
                        AgentApiParam.body("y", "number", false, null, "World center Y"),
                        AgentApiParam.body("radius", "number", false, null, "World radius"))
                .returns("{killed}")
                .handler(call -> {
                    ObjectNode body = call.bodyObject(KILL_FIELDS);
                    ArrayNode ids = AgentApiValidation.optionalArray(body, "ids");
                    String type = AgentApiValidation.optionalString(body, "type");
                    String team = AgentApiValidation.optionalString(body, "team");
                    Float x = AgentApiValidation.optionalNumber(body, "x");
                    Float y = AgentApiValidation.optionalNumber(body, "y");
                    Float radius = AgentApiValidation.optionalNumber(body, "radius");
                    return AgentApiResult.ok(WorldMutationService.killUnits(ids, type, team, x, y, radius));
                })
                .build());

        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/team/items")
                .summary("Add or set items in a team's core")
                .params(
                        AgentApiParam.body("team", "string", false, "player team", "Team name or id"),
                        AgentApiParam.body("item", "string", true, null, "Item name"),
                        AgentApiParam.body("amount", "int", true, null, "Item amount"),
                        AgentApiParam.body("mode", "string", true, null, "add or set"))
                .returns("{team, item, amount}")
                .handler(call -> {
                    ObjectNode body = call.bodyObject(ITEMS_FIELDS);
                    String team = AgentApiValidation.optionalString(body, "team");
                    String item = AgentApiValidation.string(body, "item");
                    int amount = AgentApiValidation.integer(body, "amount");
                    String mode = AgentApiValidation.string(body, "mode");
                    return AgentApiResult.ok(WorldMutationService.updateTeamItems(team, item, amount, mode));
                })
                .build());
    }
}
