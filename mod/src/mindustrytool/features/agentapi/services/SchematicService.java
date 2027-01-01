package mindustrytool.features.agentapi.services;

import arc.util.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import mindustry.Vars;
import mindustry.game.Schematic;
import mindustry.game.Schematic.Stile;
import mindustry.game.Schematics;
import mindustry.game.Team;
import mindustry.type.ItemStack;
import mindustrytool.features.agentapi.server.AgentApiException;

public final class SchematicService {

    private SchematicService() {
    }

    public static List<Map<String, Object>> list(@Nullable String query) {
        if (Vars.schematics == null) {
            return Collections.emptyList();
        }
        String lower = query != null ? query.trim().toLowerCase(Locale.ROOT) : "";
        List<Map<String, Object>> out = new ArrayList<>();
        for (Schematic schematic : Vars.schematics.all()) {
            if (!lower.isEmpty() && !schematic.name().toLowerCase(Locale.ROOT).contains(lower)) {
                continue;
            }
            out.add(summary(schematic));
        }
        return out;
    }

    public static Map<String, Object> read(String name) {
        Schematic schematic = requireSchematic(name);
        Map<String, Object> out = summary(schematic);
        List<Map<String, Object>> tiles = new ArrayList<>();
        for (Stile stile : schematic.tiles) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("block", stile.block != null ? stile.block.name : "");
            entry.put("x", (int) stile.x);
            entry.put("y", (int) stile.y);
            entry.put("rotation", (int) stile.rotation);
            Object decoded = BlockConfigCodec.decode(stile.config);
            if (decoded != null) {
                entry.put("config", decoded);
            }
            tiles.add(entry);
        }
        out.put("tiles", tiles);
        List<String> labels = new ArrayList<>();
        if (schematic.labels != null) {
            for (String label : schematic.labels) {
                labels.add(label);
            }
        }
        out.put("labels", labels);
        Map<String, String> tags = new LinkedHashMap<>();
        schematic.tags.each((k, v) -> tags.put(k, v));
        out.put("tags", tags);
        return out;
    }

    public static Map<String, Object> save(int x, int y, int width, int height, String name,
            @Nullable String description, List<String> labels) {
        TileMapper.requireGame();
        if (Vars.schematics == null) {
            throw AgentApiException.unavailable("Schematics library is unavailable");
        }
        if (width <= 0 || height <= 0) {
            throw AgentApiException.badRequest("Schematic width and height must be positive");
        }
        Schematic schematic = Vars.schematics.create(x, y, x + width - 1, y + height - 1);
        if (schematic.tiles.isEmpty()) {
            throw AgentApiException.badRequest("No blocks found in region");
        }
        schematic.tags.put("name", name.trim());
        if (description != null) {
            schematic.tags.put("description", description);
        }
        for (String label : labels) {
            schematic.labels.add(label);
        }
        Vars.schematics.add(schematic);
        return summary(schematic);
    }

    public static Map<String, Object> place(@Nullable String name, @Nullable String base64, int x, int y,
            @Nullable String teamName, int rotation, boolean force) {
        TileMapper.requireGame();
        Schematic schematic = resolve(name, base64);
        int turns = ((rotation % 4) + 4) % 4;
        if (turns != 0) {
            schematic = Schematics.rotate(schematic, turns);
        }
        Team team = WorldMutationService.parseTeam(teamName, WorldMutationService.defaultTeam());
        Schematics.place(schematic, x, y, team, !force);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("placed", schematic.tiles.size);
        out.put("x", x);
        out.put("y", y);
        out.put("width", schematic.width);
        out.put("height", schematic.height);
        out.put("team", team.name);
        return out;
    }

    public static Map<String, Object> importBase64(String data, boolean save, @Nullable String nameOverride) {
        if (Vars.schematics == null) {
            throw AgentApiException.unavailable("Schematics library is unavailable");
        }
        Schematic schematic;
        try {
            schematic = Schematics.readBase64(data.trim());
        } catch (Throwable t) {
            throw AgentApiException.badRequest("Invalid base64 schematic: " + t.getMessage());
        }
        if (nameOverride != null && !nameOverride.trim().isEmpty()) {
            schematic.tags.put("name", nameOverride.trim());
        }
        if (save) {
            Vars.schematics.add(schematic);
        }
        Map<String, Object> out = summary(schematic);
        out.put("saved", save);
        return out;
    }

    public static Map<String, Object> exportBase64(String name) {
        if (Vars.schematics == null) {
            throw AgentApiException.unavailable("Schematics library is unavailable");
        }
        Schematic schematic = requireSchematic(name);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("name", schematic.name());
        out.put("data", Vars.schematics.writeBase64(schematic));
        return out;
    }

    public static Schematic requireSchematic(String name) {
        if (Vars.schematics == null) {
            throw AgentApiException.unavailable("Schematics library is unavailable");
        }
        for (Schematic schematic : Vars.schematics.all()) {
            if (schematic.name().equalsIgnoreCase(name)) {
                return schematic;
            }
        }
        throw AgentApiException.notFound("Schematic not found: " + name);
    }

    private static Schematic resolve(@Nullable String name, @Nullable String base64) {
        if (base64 != null && !base64.trim().isEmpty()) {
            try {
                return Schematics.readBase64(base64.trim());
            } catch (Throwable t) {
                throw AgentApiException.badRequest("Invalid base64 schematic: " + t.getMessage());
            }
        }
        if (name != null && !name.trim().isEmpty()) {
            return requireSchematic(name.trim());
        }
        throw AgentApiException.badRequest("Provide either 'name' or 'data'");
    }

    private static Map<String, Object> summary(Schematic schematic) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("name", schematic.name());
        out.put("description", schematic.description());
        out.put("width", schematic.width);
        out.put("height", schematic.height);
        out.put("tileCount", schematic.tiles.size);
        out.put("hasCore", schematic.hasCore());
        out.put("powerProduction", Math.round(schematic.powerProduction() * 60f * 100f) * 0.01f);
        out.put("powerConsumption", Math.round(schematic.powerConsumption() * 60f * 100f) * 0.01f);
        Map<String, Integer> reqs = new LinkedHashMap<>();
        for (ItemStack stack : schematic.requirements()) {
            reqs.put(stack.item.name, stack.amount);
        }
        out.put("requirements", reqs);
        return out;
    }
}
