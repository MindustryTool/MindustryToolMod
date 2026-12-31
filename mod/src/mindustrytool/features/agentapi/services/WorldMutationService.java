package mindustrytool.features.agentapi.services;

import arc.math.geom.Point2;
import arc.struct.Seq;
import arc.util.Nullable;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import mindustry.Vars;
import mindustry.ctype.UnlockableContent;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Call;
import mindustry.gen.Groups;
import mindustry.gen.Player;
import mindustry.gen.Unit;
import mindustry.logic.LAssembler;
import mindustry.logic.LExecutor;
import mindustry.logic.LStatement;
import mindustry.logic.LStatements.InvalidStatement;
import mindustry.logic.LVar;
import mindustry.type.Item;
import mindustry.type.UnitType;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.logic.LogicBlock.LogicLink;
import mindustry.world.blocks.logic.MemoryBlock;
import mindustry.world.blocks.logic.MemoryBlock.MemoryBuild;
import mindustry.world.blocks.power.PowerNode.PowerNodeBuild;
import mindustry.world.blocks.storage.CoreBlock.CoreBuild;
import mindustrytool.features.agentapi.server.AgentApiException;
import mindustrytool.features.agentapi.server.AgentApiValidation;

public final class WorldMutationService {

    private WorldMutationService() {
    }

    public static Team parseTeam(@Nullable String name, Team fallback) {
        if (name == null || name.trim().isEmpty()) {
            return fallback;
        }
        String target = name.trim();
        for (Team team : Team.all) {
            if (team.name.equalsIgnoreCase(target)) {
                return team;
            }
        }
        try {
            int id = Integer.parseInt(target);
            Team team = Team.get(id);
            if (team != null) {
                return team;
            }
        } catch (NumberFormatException ignored) {
        }
        throw AgentApiException.badRequest("Unknown team: " + name);
    }

    public static Team defaultTeam() {
        return Vars.player != null && Vars.player.team() != null ? Vars.player.team() : Team.sharded;
    }

    public static Block requireBlock(String name) {
        return (Block) ContentCatalog.requireByName("block", name);
    }

    public static Item requireItem(String name) {
        return (Item) ContentCatalog.requireByName("item", name);
    }

    public static UnitType requireUnitType(String name) {
        return (UnitType) ContentCatalog.requireByName("unit", name);
    }

    public static Map<String, Object> placeBlocks(ArrayNode items) {
        TileMapper.requireGame();
        List<Map<String, Object>> results = new ArrayList<>();
        int placed = 0;
        int failed = 0;

        for (int i = 0; i < items.size(); i++) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("index", i);
            try {
                ObjectNode spec = AgentApiValidation.object(items.get(i), "blocks[" + i + "]");
                int x = AgentApiValidation.integer(spec, "x");
                int y = AgentApiValidation.integer(spec, "y");
                String blockName = AgentApiValidation.string(spec, "block");
                Integer rotOpt = AgentApiValidation.optionalInteger(spec, "rotation");
                int rotation = rotOpt != null ? Math.floorMod(rotOpt, 4) : 0;
                Team team = parseTeam(AgentApiValidation.optionalString(spec, "team"), defaultTeam());
                Boolean replaceOpt = AgentApiValidation.optionalBool(spec, "replace");
                boolean replace = Boolean.TRUE.equals(replaceOpt);
                JsonNode configNode = AgentApiValidation.optional(spec, "config");

                row.put("x", x);
                row.put("y", y);
                row.put("block", blockName);

                Tile tile = TileMapper.requireTile(x, y);
                Block block = requireBlock(blockName);
                Block current = tile.block();

                if (!current.isAir() && current != block && !replace) {
                    row.put("ok", false);
                    row.put("error", "occupied");
                    row.put("existing", current.name);
                    failed++;
                    results.add(row);
                    continue;
                }

                if (current != block || tile.team() != team || (tile.build != null && tile.build.rotation != rotation)) {
                    Call.setTile(tile, block, team, rotation);
                }

                Building build = tile.build;
                if (build != null && configNode != null) {
                    Object encoded = BlockConfigCodec.encode(block, configNode);
                    build.configure(encoded);
                }

                row.put("ok", true);
                row.put("replaced", !current.isAir() && current != block);
                placed++;
            } catch (AgentApiException e) {
                row.put("ok", false);
                row.put("error", e.code());
                row.put("message", e.getMessage());
                failed++;
            }
            results.add(row);
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("placed", placed);
        summary.put("failed", failed);
        summary.put("results", results);
        if (failed > 0) {
            throw AgentApiException.conflict("place_failed", "One or more blocks failed to place", summary);
        }
        return summary;
    }

    public static Map<String, Object> destroyBlocks(ArrayNode items) {
        TileMapper.requireGame();
        int removed = 0;
        List<Map<String, Object>> results = new ArrayList<>();

        for (int i = 0; i < items.size(); i++) {
            ObjectNode spec = AgentApiValidation.object(items.get(i), "blocks[" + i + "]");
            int x = AgentApiValidation.integer(spec, "x");
            int y = AgentApiValidation.integer(spec, "y");
            Tile tile = TileMapper.requireTile(x, y);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("x", x);
            row.put("y", y);
            if (!tile.block().isAir()) {
                row.put("previous", tile.block().name);
                Call.removeTile(tile);
                row.put("removed", true);
                removed++;
            } else {
                row.put("removed", false);
            }
            results.add(row);
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("removed", removed);
        summary.put("results", results);
        return summary;
    }

    public static Map<String, Object> configureBuilding(ObjectNode body) {
        int x = AgentApiValidation.integer(body, "x");
        int y = AgentApiValidation.integer(body, "y");
        Building build = TileMapper.requireBuilding(x, y);

        if (body.has("rotation") && !body.get("rotation").isNull()) {
            int rotation = Math.floorMod(AgentApiValidation.integer(body, "rotation"), 4);
            build.rotation = rotation;
        }
        if (body.has("enabled") && !body.get("enabled").isNull()) {
            build.enabled = AgentApiValidation.bool(body, "enabled");
        }
        if (body.has("config")) {
            JsonNode configNode = body.get("config");
            Object encoded = configNode.isNull() ? null : BlockConfigCodec.encode(build.block, configNode);
            build.configure(encoded);
        }
        return BuildingMapper.detailed(build);
    }

    public static Map<String, Object> createLink(ObjectNode from, ObjectNode to) {
        return createLink(from, to, null);
    }

    public static Map<String, Object> createLink(ObjectNode from, ObjectNode to, @Nullable String explicitName) {
        int fx = AgentApiValidation.integer(from, "x");
        int fy = AgentApiValidation.integer(from, "y");
        int tx = AgentApiValidation.integer(to, "x");
        int ty = AgentApiValidation.integer(to, "y");
        Building source = TileMapper.requireBuilding(fx, fy);
        Building target = TileMapper.requireBuilding(tx, ty);

        if (source instanceof LogicBuild) {
            return addLogicLink((LogicBuild) source, target, explicitName);
        }
        if (source instanceof PowerNodeBuild) {
            return togglePowerLink((PowerNodeBuild) source, target, true);
        }
        throw AgentApiException.badRequest("Block '" + source.block.name + "' does not support links");
    }

    public static Map<String, Object> removeLink(ObjectNode from, ObjectNode to) {
        int fx = AgentApiValidation.integer(from, "x");
        int fy = AgentApiValidation.integer(from, "y");
        int tx = AgentApiValidation.integer(to, "x");
        int ty = AgentApiValidation.integer(to, "y");
        Building source = TileMapper.requireBuilding(fx, fy);
        Building target = TileMapper.requireBuilding(tx, ty);

        if (source instanceof LogicBuild) {
            return removeLogicLink((LogicBuild) source, target);
        }
        if (source instanceof PowerNodeBuild) {
            return togglePowerLink((PowerNodeBuild) source, target, false);
        }
        throw AgentApiException.badRequest("Block '" + source.block.name + "' does not support links");
    }

    public static Map<String, Object> writeLogic(int x, int y, ArrayNode codeLines) {
        return writeLogic(x, y, codeLines, false);
    }

    public static Map<String, Object> writeLogic(int x, int y, ArrayNode codeLines, boolean strict) {
        Building build = TileMapper.requireBuilding(x, y);
        if (!(build instanceof LogicBuild)) {
            throw AgentApiException.badRequest("Building at " + x + "," + y + " is not a logic processor");
        }
        LogicBuild logic = (LogicBuild) build;
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < codeLines.size(); i++) {
            JsonNode line = codeLines.get(i);
            if (!line.isTextual()) {
                throw AgentApiException.badRequest("code[" + i + "] must be a string");
            }
            if (i > 0) {
                builder.append('\n');
            }
            builder.append(line.asText());
        }
        String code = builder.toString();
        boolean privileged = logic.executor != null && logic.executor.privileged;
        Seq<LStatement> statements = LAssembler.read(code, privileged);
        List<Map<String, Object>> invalidLines = new ArrayList<>();
        for (int i = 0; i < statements.size; i++) {
            LStatement statement = statements.get(i);
            if (statement instanceof InvalidStatement) {
                Map<String, Object> bad = new LinkedHashMap<>();
                bad.put("line", i);
                bad.put("text", i < codeLines.size() ? codeLines.get(i).asText() : "");
                invalidLines.add(bad);
            }
        }
        if (strict && !invalidLines.isEmpty()) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("invalidLines", invalidLines);
            throw AgentApiException.badRequest("invalid_mlog", "Logic code contains invalid instructions", details);
        }
        logic.updateCode(code);
        Map<String, Object> result = readLogicProcessor(logic);
        result.put("instructionCount", statements.size);
        result.put("invalidLines", invalidLines);
        return result;
    }

    public static Map<String, Object> readMemory(int x, int y, int start, int count) {
        Building build = TileMapper.requireBuilding(x, y);
        if (!(build instanceof MemoryBuild) || !(build.block instanceof MemoryBlock)) {
            throw AgentApiException.badRequest("Building at " + x + "," + y + " is not a memory block");
        }
        MemoryBuild memory = (MemoryBuild) build;
        int capacity = ((MemoryBlock) build.block).memoryCapacity;
        int from = Math.max(0, Math.min(start, capacity));
        int requested = count <= 0 ? capacity - from : count;
        int end = Math.min(capacity, from + requested);

        LVar addr = new LVar("addr");
        LVar value = new LVar("val");
        List<Object> values = new ArrayList<>(Math.max(0, end - from));
        for (int i = from; i < end; i++) {
            addr.setnum(i);
            value.setnum(0);
            memory.read(addr, value);
            if (value.isobj) {
                values.add(value.objval != null ? String.valueOf(value.objval) : null);
            } else {
                values.add(value.numval);
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("x", memory.tile.x);
        result.put("y", memory.tile.y);
        result.put("block", memory.block.name);
        result.put("capacity", capacity);
        result.put("start", from);
        result.put("count", values.size());
        result.put("values", values);
        return result;
    }

    public static Map<String, Object> writeMemory(int x, int y, ObjectNode values) {
        Building build = TileMapper.requireBuilding(x, y);
        if (!(build instanceof MemoryBuild) || !(build.block instanceof MemoryBlock)) {
            throw AgentApiException.badRequest("Building at " + x + "," + y + " is not a memory block");
        }
        MemoryBuild memory = (MemoryBuild) build;
        int capacity = ((MemoryBlock) build.block).memoryCapacity;
        LVar addr = new LVar("addr");
        LVar slotValue = new LVar("val");
        int written = 0;
        Iterator<Map.Entry<String, JsonNode>> iterator = values.fields();
        while (iterator.hasNext()) {
            Map.Entry<String, JsonNode> entry = iterator.next();
            int index = AgentApiValidation.parseInt(entry.getKey(), "address");
            if (index < 0 || index >= capacity) {
                throw AgentApiException.badRequest("Memory address out of bounds: " + index
                        + " (0 to " + (capacity - 1) + ")");
            }
            JsonNode node = entry.getValue();
            addr.setnum(index);
            if (node == null || node.isNull()) {
                slotValue.setobj(null);
            } else if (node.isNumber()) {
                slotValue.setnum(node.doubleValue());
            } else if (node.isBoolean()) {
                slotValue.setbool(node.asBoolean());
            } else if (node.isTextual()) {
                slotValue.setobj(node.asText());
            } else {
                throw AgentApiException.badRequest("Memory value at " + index
                        + " must be a number, string, boolean, or null");
            }
            memory.write(addr, slotValue);
            written++;
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("x", memory.tile.x);
        result.put("y", memory.tile.y);
        result.put("capacity", capacity);
        result.put("written", written);
        return result;
    }

    public static Map<String, Object> respawnPlayer(@Nullable String teamName) {
        TileMapper.requireGame();
        Player player = Vars.player;
        if (player == null) {
            throw AgentApiException.unavailable("No local player available");
        }
        Team team = parseTeam(teamName, defaultTeam());
        CoreBuild core = team.core();
        if (core == null) {
            throw AgentApiException.conflict("no_core", "Team '" + team.name + "' has no core", null);
        }
        core.requestSpawn(player);
        return playerState();
    }

    public static final int MAX_FILL_AREA = 4096;

    public static Map<String, Object> fillBlocks(int x, int y, int width, int height, String blockName,
            @Nullable Integer rotationOpt, @Nullable String teamName, boolean replace) {
        TileMapper.requireGame();
        if (width < 1 || height < 1) {
            throw AgentApiException.badRequest("Field 'width' and 'height' must be at least 1");
        }
        long area = (long) width * (long) height;
        if (area > MAX_FILL_AREA) {
            throw AgentApiException.badRequest("Fill area exceeds max of " + MAX_FILL_AREA + " tiles");
        }
        Block block = requireBlock(blockName);
        int rotation = rotationOpt != null ? Math.floorMod(rotationOpt, 4) : 0;
        Team team = parseTeam(teamName, defaultTeam());
        int step = Math.max(1, block.size);
        int placed = 0;
        int skipped = 0;

        for (int dy = 0; dy < height; dy += step) {
            for (int dx = 0; dx < width; dx += step) {
                Tile tile = TileMapper.requireTile(x + dx, y + dy);
                Block current = tile.block();
                if (!current.isAir() && current != block && !replace) {
                    skipped++;
                    continue;
                }
                if (current != block || tile.team() != team
                        || (tile.build != null && tile.build.rotation != rotation)) {
                    Call.setTile(tile, block, team, rotation);
                }
                placed++;
            }
        }
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("x", x);
        summary.put("y", y);
        summary.put("width", width);
        summary.put("height", height);
        summary.put("block", block.name);
        summary.put("team", team.name);
        summary.put("placed", placed);
        summary.put("skipped", skipped);
        return summary;
    }

    public static Map<String, Object> readLogicDetail(int x, int y, boolean includeBuiltins) {
        Building build = TileMapper.requireBuilding(x, y);
        if (!(build instanceof LogicBuild)) {
            throw AgentApiException.badRequest("Building at " + x + "," + y + " is not a logic processor");
        }
        LogicBuild logic = (LogicBuild) build;
        Map<String, Object> entry = readLogicProcessor(logic);
        entry.put("ipt", logic.ipt);
        LExecutor executor = logic.executor;
        entry.put("privileged", executor != null && executor.privileged);
        entry.put("counter", executor != null && executor.counter != null ? executor.counter.numi() : 0);
        entry.put("textBuffer", executor != null && executor.textBuffer != null ? executor.textBuffer.toString() : "");
        Map<String, Object> vars = new LinkedHashMap<>();
        if (executor != null && executor.vars != null) {
            for (LVar var : executor.vars) {
                if (var == null || var.name == null || var.name.isEmpty()) {
                    continue;
                }
                boolean isBuiltin = var.constant || var.name.startsWith("@");
                if (isBuiltin && !includeBuiltins) {
                    continue;
                }
                if (var.name.startsWith("___")) {
                    continue;
                }
                vars.put(var.name, serializeLogicVar(var));
            }
        }
        entry.put("vars", vars);
        return entry;
    }

    public static @Nullable Object serializeLogicVar(LVar var) {
        if (!var.isobj) {
            double num = var.numval;
            if (Double.isNaN(num) || Double.isInfinite(num)) {
                return String.valueOf(num);
            }
            return num;
        }
        return serializeLogicObject(var.objval);
    }

    public static @Nullable Object serializeLogicObject(@Nullable Object obj) {
        if (obj == null) {
            return null;
        }
        if (obj instanceof String || obj instanceof Boolean || obj instanceof Number) {
            return obj;
        }
        if (obj instanceof Building) {
            Building building = (Building) obj;
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("type", "building");
            map.put("block", building.block != null ? building.block.name : null);
            map.put("x", building.tile != null ? building.tile.x : -1);
            map.put("y", building.tile != null ? building.tile.y : -1);
            map.put("team", building.team != null ? building.team.name : null);
            return map;
        }
        if (obj instanceof Unit) {
            Unit unit = (Unit) obj;
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("type", "unit");
            map.put("id", unit.id());
            map.put("unitType", unit.type != null ? unit.type.name : null);
            map.put("x", unit.x);
            map.put("y", unit.y);
            map.put("team", unit.team != null ? unit.team.name : null);
            return map;
        }
        if (obj instanceof UnlockableContent) {
            UnlockableContent content = (UnlockableContent) obj;
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("type", content.getContentType().name());
            map.put("name", content.name);
            return map;
        }
        return String.valueOf(obj);
    }

    public static Map<String, Object> readLogicProcessor(LogicBuild logic) {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("x", logic.tile.x);
        entry.put("y", logic.tile.y);
        entry.put("block", logic.block.name);
        entry.put("team", logic.team.name);
        List<String> lines = new ArrayList<>();
        if (logic.code != null && !logic.code.isEmpty()) {
            String[] split = logic.code.split("\\r?\\n", -1);
            for (String line : split) {
                lines.add(line);
            }
        }
        entry.put("code", lines);
        entry.put("links", BuildingMapper.logicLinks(logic));
        return entry;
    }

    public static List<Map<String, Object>> listLogicProcessors() {
        TileMapper.requireGame();
        List<Map<String, Object>> result = new ArrayList<>();
        for (Building build : Groups.build) {
            if (build instanceof LogicBuild) {
                result.add(readLogicProcessor((LogicBuild) build));
            }
        }
        return result;
    }

    public static List<String> parseLogicStatements(String code, boolean privileged) {
        Seq<LStatement> statements = LAssembler.read(code, privileged);
        List<String> result = new ArrayList<>(statements.size);
        for (LStatement statement : statements) {
            result.add(statement.toString());
        }
        return result;
    }

    public static Map<String, Object> movePlayer(@Nullable Float x, @Nullable Float y, @Nullable Integer tileX,
            @Nullable Integer tileY) {
        TileMapper.requireGame();
        Player player = Vars.player;
        if (player == null) {
            throw AgentApiException.unavailable("No local player available");
        }
        float targetX;
        float targetY;
        if (tileX != null && tileY != null) {
            targetX = tileX * Vars.tilesize;
            targetY = tileY * Vars.tilesize;
        } else if (x != null && y != null) {
            targetX = x;
            targetY = y;
        } else {
            throw AgentApiException.badRequest("Provide either {x,y} or {tileX,tileY}");
        }
        Unit unit = player.unit();
        if (unit != null && !unit.dead()) {
            unit.set(targetX, targetY);
            unit.snapInterpolation();
        }
        player.set(targetX, targetY);
        return playerState();
    }

    public static Map<String, Object> playerState() {
        Player player = Vars.player;
        Map<String, Object> result = new LinkedHashMap<>();
        if (player == null) {
            result.put("present", false);
            return result;
        }
        result.put("present", true);
        result.put("name", player.name);
        result.put("x", player.x);
        result.put("y", player.y);
        result.put("tileX", player.tileX());
        result.put("tileY", player.tileY());
        result.put("team", player.team() != null ? TileMapper.teamOf(player.team()) : null);
        result.put("admin", player.admin);
        Unit unit = player.unit();
        if (unit != null) {
            result.put("unit", UnitMapper.summary(unit));
        }
        return result;
    }

    public static List<Map<String, Object>> spawnUnits(String typeName, float x, float y, @Nullable String teamName,
            int count) {
        TileMapper.requireGame();
        UnitType type = requireUnitType(typeName);
        Team team = parseTeam(teamName, defaultTeam());
        int capped = Math.max(1, Math.min(count, 100));
        List<Map<String, Object>> spawned = new ArrayList<>(capped);
        for (int i = 0; i < capped; i++) {
            Unit unit = type.spawn(team, x, y);
            spawned.add(UnitMapper.summary(unit));
        }
        return spawned;
    }

    public static Map<String, Object> killUnits(@Nullable ArrayNode ids, @Nullable String typeName,
            @Nullable String teamName, @Nullable Float x, @Nullable Float y, @Nullable Float radius) {
        TileMapper.requireGame();
        List<Unit> targets = new ArrayList<>();
        if (ids != null) {
            for (int i = 0; i < ids.size(); i++) {
                JsonNode idNode = ids.get(i);
                if (!idNode.isIntegralNumber()) {
                    throw AgentApiException.badRequest("ids[" + i + "] must be an integer");
                }
                int id = idNode.asInt();
                for (Unit unit : Groups.unit) {
                    if (unit.id() == id && !unit.dead()) {
                        targets.add(unit);
                        break;
                    }
                }
            }
        } else {
            Team team = teamName != null && !teamName.isEmpty() ? parseTeam(teamName, defaultTeam()) : null;
            UnitType type = typeName != null && !typeName.isEmpty() ? requireUnitType(typeName) : null;
            float cx = x != null ? x : 0f;
            float cy = y != null ? y : 0f;
            float r = radius != null ? radius : 0f;
            targets.addAll(UnitMapper.select(team, type, cx, cy, r));
        }
        int killed = 0;
        for (Unit unit : targets) {
            unit.kill();
            killed++;
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("killed", killed);
        return result;
    }

    public static Map<String, Object> updateTeamItems(@Nullable String teamName, String itemName, int amount,
            String mode) {
        TileMapper.requireGame();
        Team team = parseTeam(teamName, defaultTeam());
        Item item = requireItem(itemName);
        CoreBuild core = team.core();
        if (core == null) {
            throw AgentApiException.conflict("no_core", "Team '" + team.name + "' has no core", null);
        }
        int next;
        if ("set".equals(mode)) {
            next = Math.max(0, amount);
        } else if ("add".equals(mode)) {
            next = Math.max(0, core.items.get(item) + amount);
        } else {
            throw AgentApiException.badRequest("Field 'mode' must be 'add' or 'set'");
        }
        core.items.set(item, next);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("team", team.name);
        result.put("item", item.name);
        result.put("amount", core.items.get(item));
        return result;
    }

    private static Map<String, Object> addLogicLink(LogicBuild source, Building target, @Nullable String explicitName) {
        int tx = target.tile.x;
        int ty = target.tile.y;
        String requestedName = explicitName != null ? explicitName.trim() : null;
        if (requestedName != null && requestedName.isEmpty()) {
            throw AgentApiException.badRequest("Link name must not be empty");
        }
        boolean exists = false;
        for (LogicLink link : source.links) {
            if (link.x == tx && link.y == ty) {
                if (requestedName != null && !requestedName.equals(link.name)) {
                    ensureUniqueLinkName(source, requestedName, link);
                    link.name = requestedName;
                }
                link.valid = true;
                link.lastBuild = target;
                exists = true;
                break;
            }
        }
        if (!exists) {
            String name = requestedName != null ? requestedName : nextLinkName(source, target.block);
            ensureUniqueLinkName(source, name, null);
            LogicLink link = new LogicLink(tx, ty, name, true);
            link.lastBuild = target;
            source.links.add(link);
        }
        source.updateLinks();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("from", point(source.tile.x, source.tile.y));
        result.put("to", point(tx, ty));
        result.put("links", BuildingMapper.logicLinks(source));
        return result;
    }

    private static void ensureUniqueLinkName(LogicBuild source, String name, @Nullable LogicLink self) {
        for (LogicLink link : source.links) {
            if (link != self && name.equals(link.name)) {
                throw AgentApiException.conflict("link_name_exists", "Link name already exists: " + name, null);
            }
        }
    }

    private static Map<String, Object> removeLogicLink(LogicBuild source, Building target) {
        int tx = target.tile.x;
        int ty = target.tile.y;
        int removed = 0;
        for (int i = source.links.size - 1; i >= 0; i--) {
            LogicLink link = source.links.get(i);
            if (link.x == tx && link.y == ty) {
                source.links.remove(i);
                removed++;
            }
        }
        source.updateLinks();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("from", point(source.tile.x, source.tile.y));
        result.put("to", point(tx, ty));
        result.put("removed", removed);
        result.put("links", BuildingMapper.logicLinks(source));
        return result;
    }

    private static Map<String, Object> togglePowerLink(PowerNodeBuild source, Building target, boolean connect) {
        int packed = target.pos();
        boolean currentlyLinked = source.power != null && source.power.links != null
                && source.power.links.contains(packed);
        if (currentlyLinked != connect) {
            source.configure(packed);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("from", point(source.tile.x, source.tile.y));
        result.put("to", point(target.tile.x, target.tile.y));
        result.put("connected", connect);
        return result;
    }

    private static String nextLinkName(LogicBuild source, Block block) {
        String candidate = source.findLinkName(block);
        if (candidate != null && !candidate.isEmpty()) {
            return candidate;
        }
        String base = block.name.replace('-', '_');
        int index = 1;
        while (true) {
            String fallback = base + index;
            boolean used = false;
            for (LogicLink link : source.links) {
                if (fallback.equals(link.name)) {
                    used = true;
                    break;
                }
            }
            if (!used) {
                return fallback;
            }
            index++;
        }
    }

    private static Map<String, Integer> point(int x, int y) {
        Map<String, Integer> map = new LinkedHashMap<>();
        map.put("x", x);
        map.put("y", y);
        return map;
    }
}
