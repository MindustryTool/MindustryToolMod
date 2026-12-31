package mindustrytool.features.agentapi.routes;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import mindustry.Vars;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.gen.Unit;
import mindustry.type.UnitType;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustrytool.features.agentapi.server.AgentApiException;
import mindustrytool.features.agentapi.server.AgentApiParam;
import mindustrytool.features.agentapi.server.AgentApiResult;
import mindustrytool.features.agentapi.server.AgentApiRoute;
import mindustrytool.features.agentapi.server.AgentApiRouter;
import mindustrytool.features.agentapi.server.AgentApiValidation;
import mindustrytool.features.agentapi.services.BuildingMapper;
import mindustrytool.features.agentapi.services.TileMapper;
import mindustrytool.features.agentapi.services.UnitMapper;
import mindustrytool.features.agentapi.services.WorldMutationService;

public final class WorldRoutes implements AgentRouteModule {

    private static final int MAX_AROUND_RADIUS = 64;

    @Override
    public void register(AgentApiRouter router) {
        router.register(AgentApiRoute.builder()
                .method("GET")
                .path("/world/tiles")
                .summary("Read compact tile grid for a map region (max 500x500)")
                .params(
                        AgentApiParam.query("x", "int", "0", "Start tile X"),
                        AgentApiParam.query("y", "int", "0", "Start tile Y"),
                        AgentApiParam.query("w", "int", "map width", "Region width"),
                        AgentApiParam.query("h", "int", "map height", "Region height"),
                        AgentApiParam.query("includeFloor", "boolean", "false", "Include floor IDs"),
                        AgentApiParam.query("includeOverlay", "boolean", "false", "Include overlay IDs"))
                .returns("{x, y, width, height, blockIds, floorIds?, overlayIds?}")
                .handler(call -> {
                    TileMapper.requireGame();
                    int x = call.queryInt("x", 0);
                    int y = call.queryInt("y", 0);
                    int w = call.queryInt("w", Vars.world.width());
                    int h = call.queryInt("h", Vars.world.height());
                    if (w <= 0 || h <= 0 || w > TileMapper.MAX_REGION || h > TileMapper.MAX_REGION) {
                        throw AgentApiException.badRequest(
                                "Region width and height must be between 1 and " + TileMapper.MAX_REGION);
                    }
                    boolean includeFloor = call.queryBool("includeFloor", false);
                    boolean includeOverlay = call.queryBool("includeOverlay", false);
                    return AgentApiResult.ok(TileMapper.region(x, y, w, h, includeFloor, includeOverlay));
                })
                .build());

        router.register(AgentApiRoute.builder()
                .method("GET")
                .path("/world/buildings")
                .summary("List buildings filtered by team, block type, and optional world radius")
                .params(
                        AgentApiParam.query("team", "string", "Team name or id"),
                        AgentApiParam.query("type", "string", "Block name"),
                        AgentApiParam.query("x", "number", "World center X"),
                        AgentApiParam.query("y", "number", "World center Y"),
                        AgentApiParam.query("radius", "number", "World radius"))
                .returns("array of building summaries")
                .handler(call -> {
                    TileMapper.requireGame();
                    String teamName = call.queryParam("team");
                    String typeName = call.queryParam("type");
                    Team team = teamName != null && !teamName.isEmpty()
                            ? WorldMutationService.parseTeam(teamName, WorldMutationService.defaultTeam())
                            : null;
                    Block block = typeName != null && !typeName.isEmpty()
                            ? WorldMutationService.requireBlock(typeName)
                            : null;
                    float x = AgentApiValidation.parseFloat(call.queryString("x", "0"), "x");
                    float y = AgentApiValidation.parseFloat(call.queryString("y", "0"), "y");
                    float radius = AgentApiValidation.parseFloat(call.queryString("radius", "0"), "radius");
                    List<Map<String, Object>> result = new ArrayList<>();
                    for (Building build : Groups.build) {
                        if (team != null && build.team != team) {
                            continue;
                        }
                        if (block != null && build.block != block) {
                            continue;
                        }
                        if (radius > 0f && build.dst(x, y) > radius) {
                            continue;
                        }
                        result.add(BuildingMapper.detailed(build));
                    }
                    return AgentApiResult.ok(result);
                })
                .build());

        router.register(AgentApiRoute.builder()
                .method("GET")
                .path("/world/units")
                .summary("List units filtered by team, unit type, and optional world radius")
                .params(
                        AgentApiParam.query("team", "string", "Team name or id"),
                        AgentApiParam.query("type", "string", "Unit type name"),
                        AgentApiParam.query("x", "number", "World center X"),
                        AgentApiParam.query("y", "number", "World center Y"),
                        AgentApiParam.query("radius", "number", "World radius"))
                .returns("array of unit summaries")
                .handler(call -> {
                    TileMapper.requireGame();
                    String teamName = call.queryParam("team");
                    String typeName = call.queryParam("type");
                    Team team = teamName != null && !teamName.isEmpty()
                            ? WorldMutationService.parseTeam(teamName, WorldMutationService.defaultTeam())
                            : null;
                    UnitType type = typeName != null && !typeName.isEmpty()
                            ? WorldMutationService.requireUnitType(typeName)
                            : null;
                    float x = AgentApiValidation.parseFloat(call.queryString("x", "0"), "x");
                    float y = AgentApiValidation.parseFloat(call.queryString("y", "0"), "y");
                    float radius = AgentApiValidation.parseFloat(call.queryString("radius", "0"), "radius");
                    List<Map<String, Object>> result = new ArrayList<>();
                    for (Unit unit : UnitMapper.select(team, type, x, y, radius)) {
                        result.add(UnitMapper.summary(unit));
                    }
                    return AgentApiResult.ok(result);
                })
                .build());

        router.register(AgentApiRoute.builder()
                .method("GET")
                .path("/world/logic")
                .summary("List all logic processors with source lines and links")
                .returns("array of logic processors")
                .handler(call -> AgentApiResult.ok(WorldMutationService.listLogicProcessors()))
                .build());

        router.register(AgentApiRoute.builder()
                .method("GET")
                .path("/blocks/around")
                .summary("Read blocks in a Chebyshev square around tile (x,y), cap radius 64")
                .params(
                        AgentApiParam.query("x", "int", "Center tile X"),
                        AgentApiParam.query("y", "int", "Center tile Y"),
                        AgentApiParam.query("radius", "int", "1", "Square radius (0 to 64)"),
                        AgentApiParam.query("includeAir", "boolean", "false", "Include air tiles"),
                        AgentApiParam.query("dedupe", "boolean", "true", "Deduplicate multi-tile buildings"))
                .returns("array of detailed tiles")
                .handler(call -> {
                    TileMapper.requireGame();
                    int x = call.queryInt("x", 0);
                    int y = call.queryInt("y", 0);
                    int radius = call.queryInt("radius", 1);
                    if (radius < 0 || radius > MAX_AROUND_RADIUS) {
                        throw AgentApiException.badRequest("radius must be between 0 and " + MAX_AROUND_RADIUS);
                    }
                    boolean includeAir = call.queryBool("includeAir", false);
                    boolean dedupe = call.queryBool("dedupe", true);
                    return AgentApiResult.ok(TileMapper.around(x, y, radius, includeAir, dedupe));
                })
                .build());

        router.register(AgentApiRoute.builder()
                .method("GET")
                .path("/blocks/at")
                .summary("Read detailed tile and building info at tile (x,y)")
                .params(
                        AgentApiParam.query("x", "int", "Tile X"),
                        AgentApiParam.query("y", "int", "Tile Y"))
                .returns("detailed tile object")
                .handler(call -> {
                    String xRaw = call.queryParam("x");
                    String yRaw = call.queryParam("y");
                    if (xRaw == null || yRaw == null) {
                        throw AgentApiException.badRequest("Query parameters 'x' and 'y' are required");
                    }
                    Tile tile = TileMapper.requireTile(call.queryInt("x", 0), call.queryInt("y", 0));
                    return AgentApiResult.ok(TileMapper.detailed(tile));
                })
                .build());

        router.register(AgentApiRoute.builder()
                .method("GET")
                .path("/blocks/find")
                .summary("Find tiles matching a block name, team, and optional tile radius")
                .params(
                        AgentApiParam.query("block", "string", "Block name"),
                        AgentApiParam.query("team", "string", "Team name or id"),
                        AgentApiParam.query("x", "int", "Optional center tile X"),
                        AgentApiParam.query("y", "int", "Optional center tile Y"),
                        AgentApiParam.query("radius", "int", "Optional tile radius"),
                        AgentApiParam.query("all", "boolean", "false", "Return all matches instead of first"))
                .returns("array of tile summaries")
                .handler(call -> {
                    TileMapper.requireGame();
                    String blockName = call.queryParam("block");
                    if (blockName == null || blockName.isEmpty()) {
                        throw AgentApiException.badRequest("Query parameter 'block' is required");
                    }
                    Block block = WorldMutationService.requireBlock(blockName);
                    String teamName = call.queryParam("team");
                    Team team = teamName != null && !teamName.isEmpty()
                            ? WorldMutationService.parseTeam(teamName, WorldMutationService.defaultTeam())
                            : null;
                    int x = call.queryInt("x", 0);
                    int y = call.queryInt("y", 0);
                    int radius = call.queryInt("radius", 0);
                    boolean all = call.queryBool("all", false);
                    List<Map<String, Object>> result = new ArrayList<>();
                    int width = Vars.world.width();
                    int height = Vars.world.height();
                    int minX = radius > 0 ? Math.max(0, x - radius) : 0;
                    int minY = radius > 0 ? Math.max(0, y - radius) : 0;
                    int maxX = radius > 0 ? Math.min(width - 1, x + radius) : width - 1;
                    int maxY = radius > 0 ? Math.min(height - 1, y + radius) : height - 1;
                    for (int ty = minY; ty <= maxY; ty++) {
                        for (int tx = minX; tx <= maxX; tx++) {
                            Tile tile = Vars.world.tile(tx, ty);
                            if (tile.block() != block) {
                                continue;
                            }
                            if (team != null && tile.team() != team) {
                                continue;
                            }
                            result.add(TileMapper.detailed(tile));
                            if (!all) {
                                return AgentApiResult.ok(result);
                            }
                        }
                    }
                    return AgentApiResult.ok(result);
                })
                .build());
    }
}
