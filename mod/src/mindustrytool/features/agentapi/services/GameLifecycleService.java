package mindustrytool.features.agentapi.services;

import arc.Events;
import arc.files.Fi;
import arc.struct.StringMap;
import arc.util.Nullable;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.game.EventType.RulesLoadEvent;
import mindustry.game.EventType.Trigger;
import mindustry.game.Rules;
import mindustry.game.Team;
import mindustry.gen.Call;
import mindustry.io.SaveIO;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.blocks.environment.Floor;
import mindustry.world.blocks.storage.CoreBlock;
import mindustry.world.blocks.storage.CoreBlock.CoreBuild;
import mindustrytool.features.agentapi.server.AgentApiException;

public final class GameLifecycleService {

    public static final int MIN_MAP_SIZE = 16;
    public static final int MAX_MAP_SIZE = 500;
    private static final Pattern SAVE_NAME = Pattern.compile("^[A-Za-z0-9_-]{1,64}$");

    private final File savesDir;

    public GameLifecycleService(File savesDir) {
        this.savesDir = savesDir;
    }

    public Map<String, Object> newGame(int width, int height, @Nullable String floorName, @Nullable String name) {
        return newGame(width, height, floorName, name, null);
    }

    public Map<String, Object> newGame(int width, int height, @Nullable String floorName, @Nullable String name,
            @Nullable String coreName) {
        if (width < MIN_MAP_SIZE || width > MAX_MAP_SIZE || height < MIN_MAP_SIZE || height > MAX_MAP_SIZE) {
            throw AgentApiException.badRequest(
                    "Map width and height must be between " + MIN_MAP_SIZE + " and " + MAX_MAP_SIZE);
        }
        String resolvedFloorName = floorName != null && !floorName.trim().isEmpty() ? floorName.trim() : "stone";
        Block block = (Block) ContentCatalog.requireByName("block", resolvedFloorName);
        if (!(block instanceof Floor)) {
            throw AgentApiException.badRequest("Block '" + resolvedFloorName + "' is not a floor block");
        }
        Floor floor = (Floor) block;
        CoreBlock coreBlock = null;
        if (coreName != null && !coreName.trim().isEmpty()) {
            Block candidate = (Block) ContentCatalog.requireByName("block", coreName.trim());
            if (!(candidate instanceof CoreBlock)) {
                throw AgentApiException.badRequest("Block '" + coreName.trim() + "' is not a core block");
            }
            coreBlock = (CoreBlock) candidate;
        }
        String mapName = name != null && !name.trim().isEmpty() ? name.trim() : "agent-map";

        if (Vars.net != null && Vars.net.active()) {
            Vars.net.closeServer();
            Vars.net.disconnect();
        }
        Vars.logic.reset();
        Rules rules = new Rules();
        rules.waves = false;
        rules.canGameOver = false;
        rules.infiniteResources = true;
        Vars.state.rules = rules;
        Vars.world.loadGenerator(width, height, tiles -> {
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    tiles.set(x, y, new Tile(x, y, floor, Blocks.air, Blocks.air));
                }
            }
        });
        Vars.state.map = new mindustry.maps.Map(StringMap.of("name", mapName));
        Events.fire(new RulesLoadEvent(rules));
        Vars.logic.play();
        Events.fire(Trigger.newGame);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("name", mapName);
        result.put("width", width);
        result.put("height", height);
        result.put("floor", floor.name);
        if (coreBlock != null) {
            Tile center = Vars.world.tile(width / 2, height / 2);
            Call.setTile(center, coreBlock, Team.sharded, 0);
            result.put("core", coreBlock.name);
            result.put("coreX", center.x);
            result.put("coreY", center.y);
            if (Vars.player != null && center.build instanceof CoreBuild) {
                ((CoreBuild) center.build).requestSpawn(Vars.player);
            }
        }
        return result;
    }

    public Map<String, Object> save(String name) {
        TileMapper.requireGame();
        File file = saveFile(name);
        if (!savesDir.exists() && !savesDir.mkdirs()) {
            throw AgentApiException.unavailable("Could not create saves directory");
        }
        SaveIO.save(new Fi(file));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("name", name);
        result.put("bytes", file.length());
        return result;
    }

    public Map<String, Object> load(String name) {
        File file = saveFile(name);
        if (!file.exists()) {
            throw AgentApiException.notFound("Save not found: " + name);
        }
        if (Vars.net != null && Vars.net.active()) {
            Vars.net.closeServer();
            Vars.net.disconnect();
        }
        Vars.logic.reset();
        SaveIO.load(new Fi(file));
        Vars.logic.play();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("name", name);
        result.put("loaded", true);
        return result;
    }

    public List<Map<String, Object>> listSaves() {
        List<Map<String, Object>> result = new ArrayList<>();
        if (!savesDir.exists()) {
            return result;
        }
        File[] files = savesDir.listFiles();
        if (files == null) {
            return result;
        }
        for (File file : files) {
            String name = file.getName();
            if (!name.endsWith(".msav") || !file.isFile()) {
                continue;
            }
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("name", name.substring(0, name.length() - 5));
            entry.put("bytes", file.length());
            entry.put("modified", file.lastModified());
            result.add(entry);
        }
        Collections.sort(result, (a, b) -> String.valueOf(a.get("name")).compareTo(String.valueOf(b.get("name"))));
        return result;
    }

    public Map<String, Object> quit() {
        if (Vars.net != null && Vars.net.active()) {
            Vars.net.closeServer();
            Vars.net.disconnect();
        }
        Vars.logic.reset();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("gameLoaded", Vars.state.isGame());
        return result;
    }

    public static String validateSaveName(String name) {
        if (name == null || !SAVE_NAME.matcher(name).matches()) {
            throw AgentApiException.badRequest("Save name must match [A-Za-z0-9_-]{1,64}");
        }
        return name;
    }

    private File saveFile(String name) {
        validateSaveName(name);
        return new File(savesDir, name + ".msav");
    }
}
