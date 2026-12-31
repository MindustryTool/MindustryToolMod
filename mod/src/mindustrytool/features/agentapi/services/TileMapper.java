package mindustrytool.features.agentapi.services;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import mindustry.Vars;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.world.Tile;
import mindustrytool.features.agentapi.server.AgentApiException;

public final class TileMapper {

    public static final int MAX_REGION = 500;

    private TileMapper() {
    }

    public static void requireGame() {
        if (Vars.state == null || !Vars.state.isGame() || Vars.world == null) {
            throw AgentApiException.noGame();
        }
    }

    public static Tile requireTile(int x, int y) {
        requireGame();
        Tile tile = Vars.world.tile(x, y);
        if (tile == null) {
            throw AgentApiException.notFound("No tile at " + x + "," + y);
        }
        return tile;
    }

    public static Building requireBuilding(int x, int y) {
        Tile tile = requireTile(x, y);
        Building build = tile.build;
        if (build == null) {
            throw AgentApiException.notFound("No building at " + x + "," + y);
        }
        return build;
    }

    public static Map<String, Object> summary(Tile tile) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("x", tile.x);
        result.put("y", tile.y);
        result.put("block", tile.block().name);
        result.put("blockId", tile.blockID());
        result.put("team", teamOf(tile.team()));
        return result;
    }

    public static Map<String, Object> detailed(Tile tile) {
        Map<String, Object> result = summary(tile);
        result.put("floor", tile.floor().name);
        if (tile.overlay() != null && !tile.overlay().isAir()) {
            result.put("overlay", tile.overlay().name);
        }
        Building build = tile.build;
        if (build != null) {
            result.put("rotation", build.rotation);
            result.put("config", build.block != null ? BlockConfigCodec.decode(build.config()) : null);
            result.put("building", BuildingMapper.detailed(build));
        }
        return result;
    }

    public static List<Map<String, Object>> around(int x, int y, int radius, boolean includeAir) {
        return around(x, y, radius, includeAir, true);
    }

    public static List<Map<String, Object>> around(int x, int y, int radius, boolean includeAir, boolean dedupe) {
        List<Map<String, Object>> result = new ArrayList<>();
        Set<Integer> seenBuildings = dedupe ? new HashSet<>() : null;
        int minX = x - radius;
        int minY = y - radius;
        int maxX = x + radius;
        int maxY = y + radius;
        for (int ty = minY; ty <= maxY; ty++) {
            for (int tx = minX; tx <= maxX; tx++) {
                Tile tile = Vars.world.tile(tx, ty);
                if (tile == null) {
                    continue;
                }
                if (!includeAir && tile.block().isAir()) {
                    continue;
                }
                if (seenBuildings != null && tile.build != null && !seenBuildings.add(tile.build.id)) {
                    continue;
                }
                result.add(detailed(tile));
            }
        }
        return result;
    }

    public static Map<String, Object> region(int x, int y, int width, int height, boolean includeFloor,
            boolean includeOverlay) {
        requireGame();
        int mapWidth = Vars.world.width();
        int mapHeight = Vars.world.height();
        int startX = Math.max(0, Math.min(x, mapWidth - 1));
        int startY = Math.max(0, Math.min(y, mapHeight - 1));
        int endX = Math.min(mapWidth - 1, startX + width - 1);
        int endY = Math.min(mapHeight - 1, startY + height - 1);
        int regionWidth = endX - startX + 1;
        int regionHeight = endY - startY + 1;
        if (regionWidth <= 0 || regionHeight <= 0) {
            throw AgentApiException.badRequest("Empty tile region");
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("x", startX);
        result.put("y", startY);
        result.put("width", regionWidth);
        result.put("height", regionHeight);
        List<String> blocks = new ArrayList<>(regionHeight);
        for (int ty = startY; ty <= endY; ty++) {
            StringBuilder row = new StringBuilder(regionWidth * 3);
            for (int tx = startX; tx <= endX; tx++) {
                if (tx > startX) {
                    row.append(',');
                }
                row.append(Vars.world.tile(tx, ty).blockID());
            }
            blocks.add(row.toString());
        }
        result.put("blockIds", blocks);
        if (includeFloor) {
            List<String> floors = new ArrayList<>(regionHeight);
            for (int ty = startY; ty <= endY; ty++) {
                StringBuilder row = new StringBuilder(regionWidth * 3);
                for (int tx = startX; tx <= endX; tx++) {
                    if (tx > startX) {
                        row.append(',');
                    }
                    row.append(Vars.world.tile(tx, ty).floorID());
                }
                floors.add(row.toString());
            }
            result.put("floorIds", floors);
        }
        if (includeOverlay) {
            List<String> overlays = new ArrayList<>(regionHeight);
            for (int ty = startY; ty <= endY; ty++) {
                StringBuilder row = new StringBuilder(regionWidth * 3);
                for (int tx = startX; tx <= endX; tx++) {
                    if (tx > startX) {
                        row.append(',');
                    }
                    row.append(Vars.world.tile(tx, ty).overlayID());
                }
                overlays.add(row.toString());
            }
            result.put("overlayIds", overlays);
        }
        return result;
    }

    public static Map<String, Object> teamOf(Team team) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", team.id);
        result.put("name", team.name);
        return result;
    }
}
