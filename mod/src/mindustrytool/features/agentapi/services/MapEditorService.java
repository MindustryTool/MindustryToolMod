package mindustrytool.features.agentapi.services;

import arc.func.Boolc;
import arc.func.Boolp;
import arc.func.Cons;
import arc.func.Floatc;
import arc.func.Floatp;
import arc.func.Prov;
import arc.graphics.Pixmap;
import arc.graphics.PixmapIO.PngWriter;
import arc.math.Mathf;
import arc.math.geom.Point2;
import arc.math.geom.Vec2;
import arc.struct.Seq;
import arc.util.Nullable;
import arc.util.Reflect;
import arc.util.Threads;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.ByteArrayOutputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.ctype.ContentType;
import mindustry.editor.MapEditorDialog;
import mindustry.editor.MapView;
import mindustry.game.Gamemode;
import mindustry.game.Rules;
import mindustry.game.Schematic;
import mindustry.game.Schematic.Stile;
import mindustry.game.Schematics;
import mindustry.game.SpawnGroup;
import mindustry.game.Team;
import mindustry.io.JsonIO;
import mindustry.io.MapIO;
import mindustry.maps.Maps;
import mindustry.maps.filters.FilterOption;
import mindustry.maps.filters.GenerateFilter;
import mindustry.maps.filters.GenerateFilter.GenerateInput;
import mindustry.type.Item;
import mindustry.type.ItemStack;
import mindustry.type.StatusEffect;
import mindustry.type.UnitType;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.Tiles;
import mindustry.world.blocks.environment.Floor;
import mindustrytool.features.agentapi.routes.UiRoutes;
import mindustrytool.features.agentapi.server.AgentApiException;
import mindustrytool.features.agentapi.server.AgentApiValidation;

public final class MapEditorService {

    public static final int MIN_SIZE = 16;
    public static final int MAX_SIZE = 500;
    public static final int MAX_PAINT_TILES = 16_384;
    private static final int MAX_STROKE_HOPS = 8;
    private static final long ACTION_TIMEOUT_MS = 15_000L;

    private final VirtualCursorOverlay cursor;
    private boolean dirty;
    private @Nullable String activeMapName;

    public MapEditorService(VirtualCursorOverlay cursor) {
        this.cursor = cursor;
    }

    public boolean isEditorOpen() {
        return Vars.ui != null && Vars.ui.editor != null && Vars.ui.editor.isShown();
    }

    public boolean hasUnsavedChanges() {
        if (!isEditorOpen()) {
            return false;
        }
        try {
            Boolean saved = Reflect.get(Vars.ui.editor, "saved");
            return dirty || Boolean.FALSE.equals(saved);
        } catch (Throwable t) {
            return dirty;
        }
    }

    public Map<String, Object> state() {
        Map<String, Object> result = new LinkedHashMap<>();
        boolean open = isEditorOpen();
        result.put("open", open);
        if (!open || Vars.editor == null) {
            return result;
        }
        result.put("width", Vars.editor.width());
        result.put("height", Vars.editor.height());
        result.put("name", Vars.editor.tags != null ? Vars.editor.tags.get("name", "") : "");
        result.put("saved", !hasUnsavedChanges());
        result.put("canUndo", Vars.editor.canUndo());
        result.put("canRedo", Vars.editor.canRedo());
        result.put("brushSize", Vars.editor.brushSize);
        result.put("rotation", Vars.editor.rotation);
        result.put("drawBlock", Vars.editor.drawBlock != null ? Vars.editor.drawBlock.name : null);
        result.put("drawTeam", Vars.editor.drawTeam != null ? Vars.editor.drawTeam.name : null);
        result.put("view", readViewState());
        return result;
    }

    public List<Map<String, Object>> listMaps() {
        if (Vars.maps == null) {
            return Collections.emptyList();
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (mindustry.maps.Map map : Vars.maps.customMaps()) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("name", map.name());
            entry.put("width", map.width);
            entry.put("height", map.height);
            entry.put("custom", map.custom);
            entry.put("author", map.plainAuthor());
            entry.put("description", map.plainDescription());
            result.add(entry);
        }
        return result;
    }

    public Map<String, Object> open(@Nullable String mapName, @Nullable Integer width, @Nullable Integer height,
            @Nullable String floorName, boolean force) {
        requireEditorAvailable();
        if (isEditorOpen() && hasUnsavedChanges() && !force) {
            throw AgentApiException.conflict("unsaved_changes",
                    "Map editor has unsaved changes; pass force=true to discard them", null);
        }
        MapEditorDialog dialog = Vars.ui.editor;
        if (mapName != null && !mapName.trim().isEmpty()) {
            String trimmed = mapName.trim();
            mindustry.maps.Map target = findCustomMap(trimmed);
            if (target == null) {
                throw AgentApiException.notFound("Custom map not found: " + trimmed);
            }
            if (!dialog.isShown()) {
                dialog.show();
            }
            Vars.editor.beginEdit(target);
            MapView view = dialog.getView();
            if (view != null) {
                view.center();
            }
            activeMapName = target.name();
            dirty = false;
            markDialogSaved(true);
            return state();
        }
        int resolvedW = width != null ? width : 128;
        int resolvedH = height != null ? height : 128;
        validateDimensions(resolvedW, resolvedH);
        Floor floor = floorName != null && !floorName.trim().isEmpty()
                ? requireFloor(floorName.trim())
                : (Floor) Blocks.stone;
        if (!dialog.isShown()) {
            dialog.show();
        }
        Vars.editor.beginEdit(resolvedW, resolvedH);
        if (floor != Blocks.stone) {
            for (int y = 0; y < resolvedH; y++) {
                for (int x = 0; x < resolvedW; x++) {
                    Vars.editor.tile(x, y).setFloor(floor);
                }
            }
            Vars.editor.clearOp();
            Vars.editor.updateRenderer();
        }
        Vars.editor.tags.put("name", "untitled");
        activeMapName = null;
        dirty = false;
        markDialogSaved(true);
        MapView view = dialog.getView();
        if (view != null) {
            view.center();
        }
        return state();
    }

    public Map<String, Object> save(@Nullable String nameOverride, boolean overwrite) {
        requireEditorOpen();
        String name = nameOverride != null && !nameOverride.trim().isEmpty()
                ? nameOverride.trim()
                : Vars.editor.tags.get("name", "").trim();
        if (name.isEmpty()) {
            throw AgentApiException.badRequest("Map name is required (pass 'name' or set meta.name first)");
        }
        mindustry.maps.Map existing = findCustomMap(name);
        boolean overwritingDifferent = existing != null
                && (activeMapName == null || !activeMapName.equalsIgnoreCase(existing.name()));
        if (overwritingDifferent && !overwrite) {
            throw AgentApiException.conflict("map_exists",
                    "Custom map '" + name + "' already exists; pass overwrite=true to replace it", null);
        }
        if (existing != null && !overwrite && activeMapName == null) {
            throw AgentApiException.conflict("map_exists",
                    "Custom map '" + name + "' already exists; pass overwrite=true to replace it", null);
        }
        Vars.editor.tags.put("name", name);
        mindustry.maps.Map saved = Vars.ui.editor.save();
        if (saved == null) {
            throw AgentApiException.unavailable("Failed to save map");
        }
        activeMapName = saved.name();
        dirty = false;
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("name", saved.name());
        result.put("width", saved.width);
        result.put("height", saved.height);
        result.put("saved", true);
        return result;
    }

    public Map<String, Object> resize(int width, int height, int shiftX, int shiftY) {
        requireEditorOpen();
        validateDimensions(width, height);
        Vars.editor.resize(width, height, shiftX, shiftY);
        dirty = true;
        markDialogSaved(false);
        MapView view = Vars.ui.editor.getView();
        if (view != null) {
            view.center();
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("width", Vars.editor.width());
        result.put("height", Vars.editor.height());
        result.put("shiftX", shiftX);
        result.put("shiftY", shiftY);
        return result;
    }

    public Map<String, Object> playtest() {
        requireEditorOpen();
        mindustry.maps.Map map = Vars.ui.editor.save();
        if (map == null) {
            throw AgentApiException.unavailable("Failed to save map before playtest");
        }
        Gamemode mode = Gamemode.survival.valid(map) ? Gamemode.survival
                : (Gamemode.attack.valid(map) ? Gamemode.attack : Gamemode.sandbox);
        activeMapName = map.name();
        dirty = false;
        Vars.ui.editor.hide();
        Vars.control.playMap(map, map.applyRules(mode), true);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("started", true);
        result.put("mode", mode.name());
        result.put("mapName", map.name());
        result.put("width", Vars.editor.width());
        result.put("height", Vars.editor.height());
        return result;
    }

    public Map<String, Object> close(boolean force) {
        requireEditorAvailable();
        if (!isEditorOpen()) {
            Map<String, Object> already = new LinkedHashMap<>();
            already.put("open", false);
            return already;
        }
        if (hasUnsavedChanges() && !force) {
            throw AgentApiException.conflict("unsaved_changes",
                    "Map editor has unsaved changes; pass force=true to close without saving", null);
        }
        Vars.ui.editor.hide();
        dirty = false;
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("open", false);
        return result;
    }

    public Map<String, Object> readTiles(int x, int y, int width, int height, boolean includeFloor,
            boolean includeOverlay) {
        requireEditorOpen();
        int mapW = Vars.editor.width();
        int mapH = Vars.editor.height();
        if (width <= 0 || height <= 0 || width > MAX_SIZE || height > MAX_SIZE) {
            throw AgentApiException.badRequest("Region width and height must be between 1 and " + MAX_SIZE);
        }
        int clampedX = Math.max(0, Math.min(mapW - 1, x));
        int clampedY = Math.max(0, Math.min(mapH - 1, y));
        int maxW = Math.min(width, mapW - clampedX);
        int maxH = Math.min(height, mapH - clampedY);

        int[] blockIds = new int[maxW * maxH];
        int[] floorIds = includeFloor ? new int[maxW * maxH] : null;
        int[] overlayIds = includeOverlay ? new int[maxW * maxH] : null;
        for (int dy = 0; dy < maxH; dy++) {
            for (int dx = 0; dx < maxW; dx++) {
                Tile tile = Vars.editor.tile(clampedX + dx, clampedY + dy);
                int idx = dy * maxW + dx;
                blockIds[idx] = tile.block().id;
                if (floorIds != null) {
                    floorIds[idx] = tile.floor().id;
                }
                if (overlayIds != null) {
                    overlayIds[idx] = tile.overlay().id;
                }
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("x", clampedX);
        result.put("y", clampedY);
        result.put("width", maxW);
        result.put("height", maxH);
        result.put("blockIds", blockIds);
        if (floorIds != null) {
            result.put("floorIds", floorIds);
        }
        if (overlayIds != null) {
            result.put("overlayIds", overlayIds);
        }
        return result;
    }

    public Map<String, Object> paintWorker(ObjectNode body, boolean eraseMode) throws Exception {
        String shape = AgentApiValidation.string(body, "shape").trim().toLowerCase(Locale.ROOT);
        StrokePlan plan = onMain(() -> buildStrokePlan(body, shape, eraseMode));
        animateCursorPath(plan.cursorTiles, eraseMode ? "erase:" + shape : "paint:" + shape);
        return onMain(() -> applyStrokePlan(plan));
    }

    public Map<String, Object> undo(int steps) {
        requireEditorOpen();
        int count = Math.max(1, Math.min(50, steps));
        int done = 0;
        for (int i = 0; i < count && Vars.editor.canUndo(); i++) {
            Vars.editor.undo();
            done++;
        }
        if (done > 0) {
            dirty = true;
            markDialogSaved(false);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("undone", done);
        result.put("canUndo", Vars.editor.canUndo());
        result.put("canRedo", Vars.editor.canRedo());
        return result;
    }

    public Map<String, Object> redo(int steps) {
        requireEditorOpen();
        int count = Math.max(1, Math.min(50, steps));
        int done = 0;
        for (int i = 0; i < count && Vars.editor.canRedo(); i++) {
            Vars.editor.redo();
            done++;
        }
        if (done > 0) {
            dirty = true;
            markDialogSaved(false);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("redone", done);
        result.put("canUndo", Vars.editor.canUndo());
        result.put("canRedo", Vars.editor.canRedo());
        return result;
    }

    public List<Map<String, Object>> listFilters() {
        List<Map<String, Object>> result = new ArrayList<>();
        if (Maps.allFilterTypes == null) {
            return result;
        }
        for (Prov<GenerateFilter> prov : Maps.allFilterTypes) {
            GenerateFilter filter = prov.get();
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("name", filter.simpleName());
            entry.put("buffered", filter.isBuffered());
            entry.put("post", filter.isPost());
            List<Map<String, Object>> opts = new ArrayList<>();
            FilterOption[] options = filter.options();
            if (options != null) {
                for (FilterOption option : options) {
                    opts.add(describeFilterOption(option));
                }
            }
            entry.put("options", opts);
            result.add(entry);
        }
        return result;
    }

    public Map<String, Object> applyFilter(String name, @Nullable Integer seed, @Nullable ObjectNode optionValues) {
        requireEditorOpen();
        GenerateFilter filter = findFilter(name);
        if (seed != null) {
            filter.seed = seed;
        } else {
            filter.randomize();
        }
        if (optionValues != null) {
            applyFilterOptions(filter, optionValues);
        }
        GenerateInput input = new GenerateInput();
        Tiles tiles = Vars.editor.tiles();
        filter.apply(tiles, input);
        Vars.editor.flushOp();
        Vars.editor.updateRenderer();
        dirty = true;
        markDialogSaved(false);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("name", filter.simpleName());
        result.put("seed", filter.seed);
        result.put("width", Vars.editor.width());
        result.put("height", Vars.editor.height());
        result.put("canUndo", Vars.editor.canUndo());
        return result;
    }

    public Map<String, Object> mirror(String mode, boolean flip) {
        requireEditorOpen();
        String resolved = mode.trim().toLowerCase(Locale.ROOT);
        int w = Vars.editor.width();
        int h = Vars.editor.height();
        int changed = 0;

        if ("x".equals(resolved) || "xy".equals(resolved)) {
            int half = w / 2;
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < half; x++) {
                    int srcX = flip ? w - 1 - x : x;
                    int dstX = flip ? x : w - 1 - x;
                    copyTile(Vars.editor.tile(srcX, y), Vars.editor.tile(dstX, y));
                    changed++;
                }
            }
        }
        if ("y".equals(resolved) || "xy".equals(resolved)) {
            int half = h / 2;
            for (int y = 0; y < half; y++) {
                for (int x = 0; x < w; x++) {
                    int srcY = flip ? h - 1 - y : y;
                    int dstY = flip ? y : h - 1 - y;
                    copyTile(Vars.editor.tile(x, srcY), Vars.editor.tile(x, dstY));
                    changed++;
                }
            }
        }
        if ("diag".equals(resolved) || "diagreverse".equals(resolved)) {
            int size = Math.min(w, h);
            boolean reverse = "diagreverse".equals(resolved);
            for (int y = 0; y < size; y++) {
                for (int x = 0; x < size; x++) {
                    boolean copy = reverse ? x + y < size - 1 : x > y;
                    if (!copy) {
                        continue;
                    }
                    int srcX = flip ? (reverse ? size - 1 - y : y) : x;
                    int srcY = flip ? (reverse ? size - 1 - x : x) : y;
                    int dstX = flip ? x : (reverse ? size - 1 - y : y);
                    int dstY = flip ? y : (reverse ? size - 1 - x : x);
                    copyTile(Vars.editor.tile(srcX, srcY), Vars.editor.tile(dstX, dstY));
                    changed++;
                }
            }
        }
        if (changed == 0 && !"x".equals(resolved) && !"y".equals(resolved) && !"xy".equals(resolved)
                && !"diag".equals(resolved) && !"diagreverse".equals(resolved)) {
            throw AgentApiException.badRequest("Invalid mirror mode: " + mode);
        }
        Vars.editor.flushOp();
        Vars.editor.updateRenderer();
        dirty = true;
        markDialogSaved(false);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("mode", resolved);
        result.put("changed", changed);
        result.put("canUndo", Vars.editor.canUndo());
        return result;
    }

    public Map<String, Object> shift(int dx, int dy, boolean wrap) {
        requireEditorOpen();
        int w = Vars.editor.width();
        int h = Vars.editor.height();
        Block[] floors = new Block[w * h];
        Block[] overlays = new Block[w * h];
        Block[] blocks = new Block[w * h];
        byte[] rotations = new byte[w * h];
        Team[] teams = new Team[w * h];

        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                Tile src = Vars.editor.tile(x, y);
                int idx = y * w + x;
                floors[idx] = src.floor();
                overlays[idx] = src.overlay();
                blocks[idx] = src.block();
                rotations[idx] = src.build != null ? (byte) src.build.rotation : 0;
                teams[idx] = src.team();
            }
        }
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                Tile dst = Vars.editor.tile(x, y);
                int sx = x - dx;
                int sy = y - dy;
                if (wrap) {
                    sx = ((sx % w) + w) % w;
                    sy = ((sy % h) + h) % h;
                }
                if (sx < 0 || sx >= w || sy < 0 || sy >= h) {
                    dst.setFloor((Floor) Blocks.space);
                    dst.setOverlay(Blocks.air);
                    dst.setBlock(Blocks.air, Team.derelict, 0);
                } else {
                    int idx = sy * w + sx;
                    if (floors[idx] instanceof Floor) {
                        dst.setFloor((Floor) floors[idx]);
                    }
                    dst.setOverlay(overlays[idx]);
                    dst.setBlock(blocks[idx], teams[idx], rotations[idx]);
                }
            }
        }
        Vars.editor.flushOp();
        Vars.editor.updateRenderer();
        dirty = true;
        markDialogSaved(false);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("dx", dx);
        result.put("dy", dy);
        result.put("wrap", wrap);
        result.put("canUndo", Vars.editor.canUndo());
        return result;
    }

    public Map<String, Object> readMeta() {
        requireEditorOpen();
        Map<String, Object> tags = new LinkedHashMap<>();
        Vars.editor.tags.each((k, v) -> tags.put(k, v));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("name", Vars.editor.tags.get("name", ""));
        result.put("author", Vars.editor.tags.get("author", ""));
        result.put("description", Vars.editor.tags.get("description", ""));
        result.put("tags", tags);
        return result;
    }

    public Map<String, Object> writeMeta(ObjectNode body) {
        requireEditorOpen();
        String name = AgentApiValidation.optionalString(body, "name");
        String author = AgentApiValidation.optionalString(body, "author");
        String description = AgentApiValidation.optionalString(body, "description");
        if (name != null) {
            Vars.editor.tags.put("name", name);
        }
        if (author != null) {
            Vars.editor.tags.put("author", author);
        }
        if (description != null) {
            Vars.editor.tags.put("description", description);
        }
        JsonNode tagsNode = AgentApiValidation.optional(body, "tags");
        if (tagsNode != null) {
            ObjectNode tagsObj = AgentApiValidation.object(tagsNode, "tags");
            Iterator<Map.Entry<String, JsonNode>> fields = tagsObj.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> entry = fields.next();
                if (entry.getValue().isNull()) {
                    Vars.editor.tags.remove(entry.getKey());
                } else {
                    Vars.editor.tags.put(entry.getKey(), entry.getValue().asText());
                }
            }
        }
        dirty = true;
        markDialogSaved(false);
        return readMeta();
    }

    public Map<String, Object> readRules() {
        requireEditorOpen();
        return RulesCodec.read(loadEditorRules());
    }

    public Map<String, Object> writeRules(ObjectNode changes) {
        requireEditorOpen();
        Rules rules = loadEditorRules();
        Map<String, Object> updated = RulesCodec.apply(rules, changes);
        Vars.editor.tags.put("rules", JsonIO.write(rules));
        dirty = true;
        markDialogSaved(false);
        return updated;
    }

    public Map<String, Object> readWaves() {
        requireEditorOpen();
        String raw = Vars.editor.tags.get("waves");
        Seq<SpawnGroup> groups = raw != null && !raw.trim().isEmpty()
                ? Vars.maps.readWaves(raw)
                : new Seq<>();
        List<Map<String, Object>> out = new ArrayList<>();
        for (SpawnGroup group : groups) {
            out.add(serializeSpawnGroup(group));
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("count", out.size());
        result.put("groups", out);
        return result;
    }

    public Map<String, Object> writeWaves(ArrayNode groupsArray) {
        requireEditorOpen();
        Seq<SpawnGroup> groups = new Seq<>();
        for (int i = 0; i < groupsArray.size(); i++) {
            ObjectNode node = AgentApiValidation.object(groupsArray.get(i), "groups[" + i + "]");
            groups.add(parseSpawnGroup(node, i));
        }
        Vars.editor.tags.put("waves", Vars.maps.writeWaves(groups));
        dirty = true;
        markDialogSaved(false);
        return readWaves();
    }

    public Map<String, Object> setCamera(@Nullable Float offsetX, @Nullable Float offsetY, @Nullable Float zoom,
            @Nullable Integer tileX, @Nullable Integer tileY, boolean center) {
        requireEditorOpen();
        MapView view = Vars.ui.editor.getView();
        if (view == null) {
            throw AgentApiException.unavailable("Editor view is unavailable");
        }
        if (center) {
            view.center();
        }
        if (zoom != null) {
            Reflect.set(view, "zoom", Mathf.clamp(zoom, 0.25f, 10f));
        }
        if (offsetX != null) {
            Reflect.set(view, "offsetx", offsetX);
        }
        if (offsetY != null) {
            Reflect.set(view, "offsety", offsetY);
        }
        if (tileX != null && tileY != null) {
            Vec2 local = Reflect.invoke(view, "unproject", new Object[] { tileX, tileY }, int.class, int.class);
            if (local != null) {
                float curX = Reflect.get(view, "offsetx");
                float curY = Reflect.get(view, "offsety");
                Reflect.set(view, "offsetx", curX - (local.x - view.getWidth() * 0.5f));
                Reflect.set(view, "offsety", curY - (local.y - view.getHeight() * 0.5f));
            }
        }
        return readViewState();
    }

    public Map<String, Object> stampWorker(ObjectNode body) throws Exception {
        int x = AgentApiValidation.integer(body, "x");
        int y = AgentApiValidation.integer(body, "y");
        String schemName = AgentApiValidation.optionalString(body, "schematic");
        String base64 = AgentApiValidation.optionalString(body, "data");
        JsonNode copyNode = AgentApiValidation.optional(body, "copyRegion");
        String teamName = AgentApiValidation.optionalString(body, "team");
        Integer rotationRaw = AgentApiValidation.optionalInteger(body, "rotation");
        int rotation = rotationRaw != null ? ((rotationRaw % 4) + 4) % 4 : 0;

        onMain(() -> {
            requireEditorOpen();
            return null;
        });
        List<Point2> path = Collections.singletonList(new Point2(x, y));
        animateCursorPath(path, schemName != null ? "stamp:" + schemName : "stamp");

        return onMain(() -> {
            requireEditorOpen();
            Team team = WorldMutationService.parseTeam(teamName, Team.sharded);
            if (copyNode != null) {
                ObjectNode region = AgentApiValidation.object(copyNode, "copyRegion");
                int rx = AgentApiValidation.integer(region, "x");
                int ry = AgentApiValidation.integer(region, "y");
                int rw = AgentApiValidation.integer(region, "w");
                int rh = AgentApiValidation.integer(region, "h");
                return stampCopyRegion(rx, ry, rw, rh, x, y);
            }
            Schematic schematic;
            if (base64 != null && !base64.trim().isEmpty()) {
                schematic = Schematics.readBase64(base64.trim());
            } else if (schemName != null && !schemName.trim().isEmpty()) {
                schematic = SchematicService.requireSchematic(schemName.trim());
            } else {
                throw AgentApiException.badRequest("Provide 'schematic', 'data', or 'copyRegion'");
            }
            if (rotation != 0) {
                schematic = Schematics.rotate(schematic, rotation);
            }
            int placed = 0;
            for (Stile stile : schematic.tiles) {
                int tx = x + stile.x;
                int ty = y + stile.y;
                if (tx < 0 || ty < 0 || tx >= Vars.editor.width() || ty >= Vars.editor.height()) {
                    continue;
                }
                Tile tile = Vars.editor.tile(tx, ty);
                tile.setBlock(stile.block, team, stile.rotation);
                placed++;
            }
            Vars.editor.flushOp();
            Vars.editor.updateRenderer();
            dirty = true;
            markDialogSaved(false);
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("placed", placed);
            result.put("x", x);
            result.put("y", y);
            result.put("width", schematic.width);
            result.put("height", schematic.height);
            result.put("canUndo", Vars.editor.canUndo());
            return result;
        });
    }

    public byte[] capturePreviewPng() throws Exception {
        Pixmap pixmap = onMain(() -> {
            requireEditorOpen();
            return MapIO.generatePreview(Vars.editor.tiles());
        });
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<byte[]> bytesRef = new AtomicReference<>();
        AtomicReference<Exception> errorRef = new AtomicReference<>();
        Threads.daemon(() -> {
            PngWriter writer = new PngWriter();
            try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                writer.setFlipY(false);
                writer.write(out, pixmap);
                bytesRef.set(out.toByteArray());
            } catch (Exception e) {
                errorRef.set(e);
            } finally {
                writer.dispose();
                pixmap.dispose();
                latch.countDown();
            }
        });
        if (!latch.await(ACTION_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
            throw AgentApiException.timeout("Timed out encoding map preview", null);
        }
        if (errorRef.get() != null) {
            throw errorRef.get();
        }
        return bytesRef.get();
    }

    private Map<String, Object> stampCopyRegion(int rx, int ry, int rw, int rh, int dstX, int dstY) {
        if (rw <= 0 || rh <= 0 || rw * rh > MAX_PAINT_TILES) {
            throw AgentApiException.badRequest("copyRegion dimensions invalid or exceed " + MAX_PAINT_TILES + " tiles");
        }
        Block[] floors = new Block[rw * rh];
        Block[] overlays = new Block[rw * rh];
        Block[] blocks = new Block[rw * rh];
        byte[] rotations = new byte[rw * rh];
        Team[] teams = new Team[rw * rh];
        for (int dy = 0; dy < rh; dy++) {
            for (int dx = 0; dx < rw; dx++) {
                int sx = rx + dx;
                int sy = ry + dy;
                if (sx < 0 || sy < 0 || sx >= Vars.editor.width() || sy >= Vars.editor.height()) {
                    continue;
                }
                Tile tile = Vars.editor.tile(sx, sy);
                int idx = dy * rw + dx;
                floors[idx] = tile.floor();
                overlays[idx] = tile.overlay();
                blocks[idx] = tile.block();
                rotations[idx] = tile.build != null ? (byte) tile.build.rotation : 0;
                teams[idx] = tile.team();
            }
        }
        int placed = 0;
        for (int dy = 0; dy < rh; dy++) {
            for (int dx = 0; dx < rw; dx++) {
                int tx = dstX + dx;
                int ty = dstY + dy;
                int idx = dy * rw + dx;
                if (floors[idx] == null || tx < 0 || ty < 0 || tx >= Vars.editor.width()
                        || ty >= Vars.editor.height()) {
                    continue;
                }
                Tile dst = Vars.editor.tile(tx, ty);
                if (floors[idx] instanceof Floor) {
                    dst.setFloor((Floor) floors[idx]);
                }
                dst.setOverlay(overlays[idx]);
                dst.setBlock(blocks[idx], teams[idx], rotations[idx]);
                placed++;
            }
        }
        Vars.editor.flushOp();
        Vars.editor.updateRenderer();
        dirty = true;
        markDialogSaved(false);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("placed", placed);
        result.put("x", dstX);
        result.put("y", dstY);
        result.put("width", rw);
        result.put("height", rh);
        result.put("canUndo", Vars.editor.canUndo());
        return result;
    }

    private StrokePlan buildStrokePlan(ObjectNode body, String shape, boolean eraseMode) {
        requireEditorOpen();
        int w = Vars.editor.width();
        int h = Vars.editor.height();
        List<Point2> tiles;
        List<Point2> cursorTiles = new ArrayList<>();

        if ("point".equals(shape)) {
            int x = AgentApiValidation.integer(body, "x");
            int y = AgentApiValidation.integer(body, "y");
            tiles = Collections.singletonList(new Point2(x, y));
            cursorTiles.add(new Point2(x, y));
        } else if ("points".equals(shape)) {
            ArrayNode arr = AgentApiValidation.array(body, "points");
            tiles = new ArrayList<>();
            for (int i = 0; i < arr.size(); i++) {
                ObjectNode pt = AgentApiValidation.object(arr.get(i), "points[" + i + "]");
                tiles.add(new Point2(AgentApiValidation.integer(pt, "x"), AgentApiValidation.integer(pt, "y")));
            }
            if (tiles.isEmpty()) {
                throw AgentApiException.badRequest("points array must not be empty");
            }
            if (tiles.size() > MAX_PAINT_TILES) {
                throw AgentApiException.badRequest("Too many points; max is " + MAX_PAINT_TILES);
            }
            samplePath(tiles, cursorTiles, MAX_STROKE_HOPS);
        } else if ("line".equals(shape)) {
            int x1 = AgentApiValidation.integer(body, "x");
            int y1 = AgentApiValidation.integer(body, "y");
            int x2 = AgentApiValidation.integer(body, "x2");
            int y2 = AgentApiValidation.integer(body, "y2");
            tiles = bresenhamLine(x1, y1, x2, y2);
            cursorTiles.add(new Point2(x1, y1));
            cursorTiles.add(new Point2(x2, y2));
        } else if ("rect".equals(shape)) {
            int x = AgentApiValidation.integer(body, "x");
            int y = AgentApiValidation.integer(body, "y");
            int rw = AgentApiValidation.integer(body, "width");
            int rh = AgentApiValidation.integer(body, "height");
            boolean filled = !Boolean.FALSE.equals(AgentApiValidation.optionalBool(body, "filled"));
            tiles = rectTiles(x, y, rw, rh, filled);
            cursorTiles.add(new Point2(x, y));
            cursorTiles.add(new Point2(x + Math.max(0, rw - 1), y + Math.max(0, rh - 1)));
        } else if ("circle".equals(shape)) {
            int cx = AgentApiValidation.integer(body, "x");
            int cy = AgentApiValidation.integer(body, "y");
            Integer radiusRaw = AgentApiValidation.optionalInteger(body, "radius");
            int radius = radiusRaw != null ? radiusRaw : 1;
            boolean filled = !Boolean.FALSE.equals(AgentApiValidation.optionalBool(body, "filled"));
            tiles = circleTiles(cx, cy, radius, filled);
            cursorTiles.add(new Point2(cx, cy));
            cursorTiles.add(new Point2(cx + radius, cy));
        } else if ("floodfill".equals(shape)) {
            int sx = AgentApiValidation.integer(body, "x");
            int sy = AgentApiValidation.integer(body, "y");
            String matchLayer = eraseMode
                    ? AgentApiValidation.optionalString(body, "layer")
                    : (AgentApiValidation.optionalString(body, "floor") != null ? "floor"
                            : (AgentApiValidation.optionalString(body, "overlay") != null ? "overlay" : "block"));
            tiles = floodFillTiles(sx, sy, matchLayer != null ? matchLayer : "floor", w, h);
            cursorTiles.add(new Point2(sx, sy));
        } else {
            throw AgentApiException.badRequest("Unknown paint shape: " + shape);
        }

        if (tiles.size() > MAX_PAINT_TILES) {
            throw AgentApiException.badRequest("Stroke exceeds max " + MAX_PAINT_TILES + " tiles");
        }

        String floorName = eraseMode ? AgentApiValidation.optionalString(body, "replacementFloor")
                : AgentApiValidation.optionalString(body, "floor");
        String wallName = eraseMode ? null : AgentApiValidation.optionalString(body, "wall");
        String blockName = eraseMode ? null : AgentApiValidation.optionalString(body, "block");
        String overlayName = eraseMode ? null : AgentApiValidation.optionalString(body, "overlay");
        String teamName = eraseMode ? null : AgentApiValidation.optionalString(body, "team");
        Integer rotationRaw = eraseMode ? null : AgentApiValidation.optionalInteger(body, "rotation");
        String eraseLayer = eraseMode ? AgentApiValidation.optionalString(body, "layer") : null;

        Floor floor = floorName != null && !floorName.trim().isEmpty() ? requireFloor(floorName.trim()) : null;
        Block block = blockName != null && !blockName.trim().isEmpty()
                ? WorldMutationService.requireBlock(blockName.trim())
                : (wallName != null && !wallName.trim().isEmpty()
                        ? WorldMutationService.requireBlock(wallName.trim())
                        : null);
        Block overlay = overlayName != null && !overlayName.trim().isEmpty()
                ? WorldMutationService.requireBlock(overlayName.trim())
                : null;
        Team team = teamName != null && !teamName.trim().isEmpty()
                ? WorldMutationService.parseTeam(teamName, Team.sharded)
                : null;
        int rotation = rotationRaw != null ? ((rotationRaw % 4) + 4) % 4 : 0;

        if (!eraseMode && floor == null && block == null && overlay == null && team == null) {
            throw AgentApiException.badRequest("Provide at least one of floor, wall, block, overlay, or team");
        }

        return new StrokePlan(shape, tiles, cursorTiles, eraseMode,
                eraseLayer != null ? eraseLayer.trim().toLowerCase(Locale.ROOT) : "block",
                floor, block, overlay, team, rotation);
    }

    private void animateCursorPath(List<Point2> tilePoints, String label) throws Exception {
        if (tilePoints.isEmpty()) {
            return;
        }
        long perHop = tilePoints.size() == 1 ? VirtualCursorOverlay.DEFAULT_GLIDE_MS
                : Math.max(110L, 480L / tilePoints.size());
        for (int i = 0; i < tilePoints.size(); i++) {
            Point2 pt = tilePoints.get(i);
            Vec2 stage = onMain(() -> tileToStage(pt.x, pt.y));
            cursor.moveAndWait(stage.x, stage.y, perHop, label, true, ACTION_TIMEOUT_MS);
            if (i == tilePoints.size() - 1) {
                cursor.pulseClick(stage.x, stage.y);
            }
        }
    }

    private Map<String, Object> applyStrokePlan(StrokePlan plan) {
        requireEditorOpen();
        int w = Vars.editor.width();
        int h = Vars.editor.height();
        int changed = 0;
        for (Point2 pt : plan.tiles) {
            if (pt.x < 0 || pt.y < 0 || pt.x >= w || pt.y >= h) {
                continue;
            }
            Tile tile = Vars.editor.tile(pt.x, pt.y);
            if (plan.eraseMode) {
                if ("all".equals(plan.eraseLayer)) {
                    tile.setFloor(plan.floor != null ? plan.floor : (Floor) Blocks.space);
                    tile.setOverlay(Blocks.air);
                    tile.setBlock(Blocks.air, Team.derelict, 0);
                } else if ("floor".equals(plan.eraseLayer)) {
                    tile.setFloor(plan.floor != null ? plan.floor : (Floor) Blocks.space);
                } else if ("overlay".equals(plan.eraseLayer)) {
                    tile.setOverlay(Blocks.air);
                } else {
                    tile.setBlock(Blocks.air, Team.derelict, 0);
                }
            } else {
                if (plan.floor != null) {
                    tile.setFloor(plan.floor);
                }
                if (plan.overlay != null) {
                    tile.setOverlay(plan.overlay);
                }
                if (plan.block != null) {
                    Team resolvedTeam = plan.team != null ? plan.team : tile.team();
                    tile.setBlock(plan.block, resolvedTeam, plan.rotation);
                } else if (plan.team != null) {
                    tile.setTeam(plan.team);
                }
            }
            changed++;
        }
        Vars.editor.flushOp();
        Vars.editor.updateRenderer();
        if (changed > 0) {
            dirty = true;
            markDialogSaved(false);
        }

        List<Map<String, Integer>> cursorPath = new ArrayList<>();
        for (Point2 pt : plan.cursorTiles) {
            Map<String, Integer> entry = new LinkedHashMap<>();
            entry.put("x", pt.x);
            entry.put("y", pt.y);
            cursorPath.add(entry);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("shape", plan.shape);
        if (plan.eraseMode) {
            result.put("layer", plan.eraseLayer);
        }
        result.put("changed", changed);
        result.put("canUndo", Vars.editor.canUndo());
        result.put("cursorPath", cursorPath);
        return result;
    }

    private Vec2 tileToStage(int tileX, int tileY) {
        MapView view = Vars.ui.editor.getView();
        if (view == null) {
            return new Vec2(UiCoordMapper.stageWidth() * 0.5f, UiCoordMapper.stageHeight() * 0.5f);
        }
        try {
            Vec2 local = Reflect.invoke(view, "unproject", new Object[] { tileX, tileY }, int.class, int.class);
            float sx = Mathf.clamp(view.x + local.x, view.x, view.x + view.getWidth());
            float sy = Mathf.clamp(view.y + local.y, view.y, view.y + view.getHeight());
            return new Vec2(sx, sy);
        } catch (Throwable t) {
            return new Vec2(view.x + view.getWidth() * 0.5f, view.y + view.getHeight() * 0.5f);
        }
    }

    private Map<String, Object> readViewState() {
        Map<String, Object> result = new LinkedHashMap<>();
        MapView view = Vars.ui.editor.getView();
        if (view == null) {
            return result;
        }
        try {
            result.put("offsetX", Reflect.get(view, "offsetx"));
            result.put("offsetY", Reflect.get(view, "offsety"));
            result.put("zoom", Reflect.get(view, "zoom"));
        } catch (Throwable ignored) {
        }
        result.put("grid", view.isGrid());
        result.put("tool", view.getTool() != null ? view.getTool().name() : null);
        return result;
    }

    private static Rules loadEditorRules() {
        String raw = Vars.editor.tags.get("rules");
        if (raw == null || raw.trim().isEmpty()) {
            return new Rules();
        }
        Rules rules = JsonIO.read(Rules.class, raw);
        return rules != null ? rules : new Rules();
    }

    private void markDialogSaved(boolean saved) {
        try {
            Reflect.set(Vars.ui.editor, "saved", saved);
        } catch (Throwable ignored) {
        }
    }

    private void requireEditorAvailable() {
        if (Vars.ui == null || Vars.ui.editor == null || Vars.editor == null) {
            throw AgentApiException.unavailable("Map editor is not available");
        }
    }

    private void requireEditorOpen() {
        requireEditorAvailable();
        if (!Vars.ui.editor.isShown()) {
            throw AgentApiException.conflict("editor_not_open",
                    "Map editor is not open; call POST /editor/open first", null);
        }
    }

    private static void validateDimensions(int width, int height) {
        if (width < MIN_SIZE || width > MAX_SIZE || height < MIN_SIZE || height > MAX_SIZE) {
            throw AgentApiException.badRequest("Map dimensions must be between " + MIN_SIZE + " and " + MAX_SIZE);
        }
    }

    private static Floor requireFloor(String name) {
        Block block = WorldMutationService.requireBlock(name);
        if (!(block instanceof Floor)) {
            throw AgentApiException.badRequest("Block '" + name + "' is not a floor");
        }
        return (Floor) block;
    }

    private static @Nullable mindustry.maps.Map findCustomMap(String name) {
        if (Vars.maps == null) {
            return null;
        }
        for (mindustry.maps.Map map : Vars.maps.customMaps()) {
            if (map.name().equalsIgnoreCase(name)) {
                return map;
            }
        }
        return null;
    }

    private static void copyTile(Tile src, Tile dst) {
        dst.setFloor(src.floor());
        dst.setOverlay(src.overlay());
        dst.setBlock(src.block(), src.team(), src.build != null ? src.build.rotation : 0);
    }

    private static GenerateFilter findFilter(String name) {
        if (Maps.allFilterTypes == null) {
            throw AgentApiException.notFound("No map filters available");
        }
        String query = name.trim().toLowerCase(Locale.ROOT);
        for (Prov<GenerateFilter> prov : Maps.allFilterTypes) {
            GenerateFilter filter = prov.get();
            if (filter.simpleName().equalsIgnoreCase(query)
                    || filter.getClass().getSimpleName().equalsIgnoreCase(query)
                    || filter.getClass().getSimpleName().toLowerCase(Locale.ROOT).equals(query + "filter")) {
                return filter;
            }
        }
        throw AgentApiException.notFound("Unknown map filter: " + name);
    }

    private static Map<String, Object> describeFilterOption(FilterOption option) {
        Map<String, Object> out = new LinkedHashMap<>();
        String simple = option.getClass().getSimpleName();
        try {
            out.put("name", Reflect.get(option, "name"));
        } catch (Throwable ignored) {
            out.put("name", simple);
        }
        if (simple.contains("Slider")) {
            out.put("type", "slider");
            out.put("min", Reflect.get(option, "min"));
            out.put("max", Reflect.get(option, "max"));
            out.put("step", Reflect.get(option, "step"));
            Floatp getter = Reflect.get(option, "getter");
            out.put("value", getter.get());
        } else if (simple.contains("Toggle")) {
            out.put("type", "toggle");
            Boolp getter = Reflect.get(option, "getter");
            out.put("value", getter.get());
        } else if (simple.contains("Block")) {
            out.put("type", "block");
            Prov<Block> supplier = Reflect.get(option, "supplier");
            Block current = supplier.get();
            out.put("value", current != null ? current.name : null);
        } else {
            out.put("type", simple);
        }
        return out;
    }

    private static void applyFilterOptions(GenerateFilter filter, ObjectNode values) {
        FilterOption[] options = filter.options();
        if (options == null) {
            return;
        }
        Map<String, FilterOption> byName = new LinkedHashMap<>();
        for (FilterOption option : options) {
            String key = Reflect.get(option, "name");
            if (key != null) {
                byName.put(key.toLowerCase(Locale.ROOT), option);
            }
        }
        Iterator<Map.Entry<String, JsonNode>> fields = values.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> entry = fields.next();
            FilterOption option = byName.get(entry.getKey().toLowerCase(Locale.ROOT));
            if (option == null) {
                throw AgentApiException.badRequest("Unknown filter option: " + entry.getKey());
            }
            String simple = option.getClass().getSimpleName();
            JsonNode val = entry.getValue();
            if (simple.contains("Slider")) {
                if (!val.isNumber()) {
                    throw AgentApiException.badRequest("Option '" + entry.getKey() + "' must be a number");
                }
                Floatc setter = Reflect.get(option, "setter");
                setter.get(val.floatValue());
            } else if (simple.contains("Toggle")) {
                if (!val.isBoolean()) {
                    throw AgentApiException.badRequest("Option '" + entry.getKey() + "' must be a boolean");
                }
                Boolc setter = Reflect.get(option, "setter");
                setter.get(val.asBoolean());
            } else if (simple.contains("Block")) {
                if (!val.isTextual()) {
                    throw AgentApiException.badRequest("Option '" + entry.getKey() + "' must be a block name");
                }
                Cons<Block> consumer = Reflect.get(option, "consumer");
                consumer.get(WorldMutationService.requireBlock(val.asText()));
            }
        }
    }

    private static Map<String, Object> serializeSpawnGroup(SpawnGroup group) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("type", group.type != null ? group.type.name : null);
        map.put("begin", group.begin);
        map.put("end", group.end);
        map.put("spacing", group.spacing);
        map.put("max", group.max);
        map.put("unitAmount", group.unitAmount);
        map.put("unitScaling", group.unitScaling);
        map.put("shields", group.shields);
        map.put("shieldScaling", group.shieldScaling);
        map.put("spawn", group.spawn);
        map.put("effect", group.effect != null ? group.effect.name : null);
        map.put("team", group.team != null ? group.team.name : null);
        if (group.items != null && group.items.item != null) {
            Map<String, Object> items = new LinkedHashMap<>();
            items.put("item", group.items.item.name);
            items.put("amount", group.items.amount);
            map.put("items", items);
        }
        return map;
    }

    private static SpawnGroup parseSpawnGroup(ObjectNode node, int index) {
        String typeName = AgentApiValidation.string(node, "type");
        UnitType unitType = WorldMutationService.requireUnitType(typeName);
        SpawnGroup group = new SpawnGroup(unitType);
        Integer begin = AgentApiValidation.optionalInteger(node, "begin");
        Integer end = AgentApiValidation.optionalInteger(node, "end");
        Integer spacing = AgentApiValidation.optionalInteger(node, "spacing");
        Integer max = AgentApiValidation.optionalInteger(node, "max");
        Integer amount = AgentApiValidation.optionalInteger(node, "unitAmount");
        Float scaling = AgentApiValidation.optionalNumber(node, "unitScaling");
        Float shields = AgentApiValidation.optionalNumber(node, "shields");
        Float shieldScaling = AgentApiValidation.optionalNumber(node, "shieldScaling");
        Integer spawn = AgentApiValidation.optionalInteger(node, "spawn");
        String effectName = AgentApiValidation.optionalString(node, "effect");
        String teamName = AgentApiValidation.optionalString(node, "team");

        if (begin != null) {
            group.begin = begin;
        }
        if (end != null) {
            group.end = end;
        }
        if (spacing != null) {
            group.spacing = Math.max(1, spacing);
        }
        if (max != null) {
            group.max = max;
        }
        if (amount != null) {
            group.unitAmount = Math.max(1, amount);
        }
        if (scaling != null) {
            group.unitScaling = scaling;
        }
        if (shields != null) {
            group.shields = shields;
        }
        if (shieldScaling != null) {
            group.shieldScaling = shieldScaling;
        }
        if (spawn != null) {
            group.spawn = spawn;
        }
        if (effectName != null && !effectName.trim().isEmpty()) {
            StatusEffect effect = Vars.content.getByName(ContentType.status, effectName.trim());
            if (effect == null) {
                throw AgentApiException.badRequest("groups[" + index + "].effect unknown: " + effectName);
            }
            group.effect = effect;
        }
        if (teamName != null && !teamName.trim().isEmpty()) {
            group.team = WorldMutationService.parseTeam(teamName, Team.crux);
        }
        JsonNode itemsNode = AgentApiValidation.optional(node, "items");
        if (itemsNode != null) {
            ObjectNode itemsObj = AgentApiValidation.object(itemsNode, "groups[" + index + "].items");
            Item item = (Item) ContentCatalog.requireByName("item", AgentApiValidation.string(itemsObj, "item"));
            int itemAmount = AgentApiValidation.integer(itemsObj, "amount");
            group.items = new ItemStack(item, itemAmount);
        }
        return group;
    }

    public static List<Point2> bresenhamLine(int x0, int y0, int x1, int y1) {
        List<Point2> out = new ArrayList<>();
        int dx = Math.abs(x1 - x0);
        int dy = Math.abs(y1 - y0);
        int sx = x0 < x1 ? 1 : -1;
        int sy = y0 < y1 ? 1 : -1;
        int err = dx - dy;
        int x = x0;
        int y = y0;
        while (out.size() <= MAX_PAINT_TILES) {
            out.add(new Point2(x, y));
            if (x == x1 && y == y1) {
                break;
            }
            int e2 = err * 2;
            if (e2 > -dy) {
                err -= dy;
                x += sx;
            }
            if (e2 < dx) {
                err += dx;
                y += sy;
            }
        }
        return out;
    }

    public static List<Point2> rectTiles(int x, int y, int width, int height, boolean filled) {
        if (width <= 0 || height <= 0) {
            throw AgentApiException.badRequest("Rectangle width and height must be positive");
        }
        long estimate = filled ? (long) width * height : (long) (width + height) * 2L;
        if (estimate > MAX_PAINT_TILES && filled) {
            throw AgentApiException.badRequest("Rectangle exceeds max " + MAX_PAINT_TILES + " tiles");
        }
        List<Point2> out = new ArrayList<>();
        for (int dy = 0; dy < height; dy++) {
            for (int dx = 0; dx < width; dx++) {
                boolean border = dx == 0 || dy == 0 || dx == width - 1 || dy == height - 1;
                if (filled || border) {
                    out.add(new Point2(x + dx, y + dy));
                    if (out.size() > MAX_PAINT_TILES) {
                        return out;
                    }
                }
            }
        }
        return out;
    }

    public static List<Point2> circleTiles(int cx, int cy, int radius, boolean filled) {
        if (radius < 0 || radius > 128) {
            throw AgentApiException.badRequest("Circle radius must be between 0 and 128");
        }
        List<Point2> out = new ArrayList<>();
        int r2 = radius * radius;
        int inner2 = Math.max(0, radius - 1) * Math.max(0, radius - 1);
        for (int dy = -radius; dy <= radius; dy++) {
            for (int dx = -radius; dx <= radius; dx++) {
                int d2 = dx * dx + dy * dy;
                if (d2 <= r2 && (filled || d2 >= inner2)) {
                    out.add(new Point2(cx + dx, cy + dy));
                    if (out.size() > MAX_PAINT_TILES) {
                        return out;
                    }
                }
            }
        }
        return out;
    }

    private static List<Point2> floodFillTiles(int sx, int sy, String layer, int w, int h) {
        if (sx < 0 || sy < 0 || sx >= w || sy >= h) {
            throw AgentApiException.badRequest("Start tile out of bounds: " + sx + "," + sy);
        }
        Tile start = Vars.editor.tile(sx, sy);
        Block target = layerBlock(start, layer);
        boolean[] visited = new boolean[w * h];
        Deque<Point2> queue = new ArrayDeque<>();
        List<Point2> out = new ArrayList<>();
        queue.add(new Point2(sx, sy));
        visited[sy * w + sx] = true;
        while (!queue.isEmpty() && out.size() <= MAX_PAINT_TILES) {
            Point2 pt = queue.poll();
            out.add(pt);
            int[] nx = { pt.x + 1, pt.x - 1, pt.x, pt.x };
            int[] ny = { pt.y, pt.y, pt.y + 1, pt.y - 1 };
            for (int i = 0; i < 4; i++) {
                int tx = nx[i];
                int ty = ny[i];
                if (tx < 0 || ty < 0 || tx >= w || ty >= h) {
                    continue;
                }
                int idx = ty * w + tx;
                if (visited[idx]) {
                    continue;
                }
                if (layerBlock(Vars.editor.tile(tx, ty), layer) == target) {
                    visited[idx] = true;
                    queue.add(new Point2(tx, ty));
                }
            }
        }
        return out;
    }

    private static Block layerBlock(Tile tile, String layer) {
        if ("floor".equalsIgnoreCase(layer)) {
            return tile.floor();
        }
        if ("overlay".equalsIgnoreCase(layer)) {
            return tile.overlay();
        }
        return tile.block();
    }

    private static void samplePath(List<Point2> source, List<Point2> dest, int maxHops) {
        if (source.size() <= maxHops) {
            dest.addAll(source);
            return;
        }
        for (int i = 0; i < maxHops; i++) {
            int idx = (int) Math.round((double) i * (source.size() - 1) / (maxHops - 1));
            dest.add(source.get(idx));
        }
    }

    private static <T> T onMain(Prov<T> task) throws Exception {
        return UiRoutes.onMain(task);
    }

    private static final class StrokePlan {
        final String shape;
        final List<Point2> tiles;
        final List<Point2> cursorTiles;
        final boolean eraseMode;
        final String eraseLayer;
        final @Nullable Floor floor;
        final @Nullable Block block;
        final @Nullable Block overlay;
        final @Nullable Team team;
        final int rotation;

        StrokePlan(String shape, List<Point2> tiles, List<Point2> cursorTiles, boolean eraseMode, String eraseLayer,
                @Nullable Floor floor, @Nullable Block block, @Nullable Block overlay, @Nullable Team team,
                int rotation) {
            this.shape = shape;
            this.tiles = tiles;
            this.cursorTiles = cursorTiles;
            this.eraseMode = eraseMode;
            this.eraseLayer = eraseLayer;
            this.floor = floor;
            this.block = block;
            this.overlay = overlay;
            this.team = team;
            this.rotation = rotation;
        }
    }
}
