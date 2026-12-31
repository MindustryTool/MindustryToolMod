package mindustrytool.features.agentapi.services;

import arc.util.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import mindustry.game.Team;
import mindustry.gen.Groups;
import mindustry.gen.Unit;
import mindustry.type.UnitType;
import mindustrytool.features.agentapi.server.AgentApiException;

public final class UnitMapper {

    private UnitMapper() {
    }

    public static Map<String, Object> summary(Unit unit) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", unit.id());
        result.put("type", unit.type != null ? unit.type.name : null);
        result.put("team", unit.team != null ? unit.team.name : null);
        result.put("x", unit.x);
        result.put("y", unit.y);
        result.put("health", unit.health);
        result.put("maxHealth", unit.maxHealth());
        result.put("rotation", unit.rotation);
        result.put("dead", unit.dead());
        result.put("flying", unit.type != null && unit.type.flying);
        result.put("player", unit.isPlayer());
        return result;
    }

    public static Unit requireUnit(int id) {
        TileMapper.requireGame();
        for (Unit unit : Groups.unit) {
            if (unit.id() == id) {
                if (unit.dead()) {
                    break;
                }
                return unit;
            }
        }
        throw AgentApiException.notFound("No unit with id " + id);
    }

    public static List<Unit> select(@Nullable Team team, @Nullable UnitType type, float x, float y, float radius) {
        List<Unit> result = new ArrayList<>();
        Iterable<Unit> source = team != null ? team.data().units : Groups.unit;
        for (Unit unit : source) {
            if (unit == null || unit.dead()) {
                continue;
            }
            if (type != null && unit.type != type) {
                continue;
            }
            if (radius > 0f && unit.dst(x, y) > radius) {
                continue;
            }
            result.add(unit);
        }
        return result;
    }
}
