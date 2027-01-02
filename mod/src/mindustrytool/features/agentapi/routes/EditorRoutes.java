package mindustrytool.features.agentapi.routes;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import mindustrytool.features.agentapi.server.AgentApiExecution;
import mindustrytool.features.agentapi.server.AgentApiParam;
import mindustrytool.features.agentapi.server.AgentApiResult;
import mindustrytool.features.agentapi.server.AgentApiRoute;
import mindustrytool.features.agentapi.server.AgentApiRouter;
import mindustrytool.features.agentapi.server.AgentApiValidation;
import mindustrytool.features.agentapi.services.MapEditorService;

public final class EditorRoutes implements AgentRouteModule {

    private static final Set<String> OPEN_FIELDS = new HashSet<>(Arrays.asList(
            "name", "width", "height", "floor", "force"));
    private static final Set<String> SAVE_FIELDS = new HashSet<>(Arrays.asList("name", "overwrite"));
    private static final Set<String> RESIZE_FIELDS = new HashSet<>(Arrays.asList("width", "height", "shiftX", "shiftY"));
    private static final Set<String> CLOSE_FIELDS = new HashSet<>(Arrays.asList("force"));
    private static final Set<String> PAINT_FIELDS = new HashSet<>(Arrays.asList(
            "shape", "x", "y", "x2", "y2", "width", "height", "radius", "filled", "points",
            "floor", "wall", "overlay", "block", "team", "rotation"));
    private static final Set<String> ERASE_FIELDS = new HashSet<>(Arrays.asList(
            "shape", "x", "y", "x2", "y2", "width", "height", "radius", "filled", "points",
            "layer", "replacementFloor"));
    private static final Set<String> STEPS_FIELDS = new HashSet<>(Arrays.asList("steps"));
    private static final Set<String> FILTER_FIELDS = new HashSet<>(Arrays.asList("name", "seed", "options"));
    private static final Set<String> MIRROR_FIELDS = new HashSet<>(Arrays.asList("mode", "flip"));
    private static final Set<String> SHIFT_FIELDS = new HashSet<>(Arrays.asList("dx", "dy", "wrap"));
    private static final Set<String> META_FIELDS = new HashSet<>(Arrays.asList("name", "author", "description", "tags"));
    private static final Set<String> RULES_FIELDS = new HashSet<>(Arrays.asList("changes"));
    private static final Set<String> WAVES_FIELDS = new HashSet<>(Arrays.asList("groups"));
    private static final Set<String> CAMERA_FIELDS = new HashSet<>(Arrays.asList(
            "offsetX", "offsetY", "zoom", "tileX", "tileY", "center"));
    private static final Set<String> STAMP_FIELDS = new HashSet<>(Arrays.asList(
            "x", "y", "schematic", "data", "copyRegion", "team", "rotation"));

    private final MapEditorService editor;

    public EditorRoutes(MapEditorService editor) {
        this.editor = editor;
    }

    @Override
    public void register(AgentApiRouter router) {
        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/editor/open")
                .summary("Open the live Mindustry map editor with a blank map or an existing custom map")
                .params(
                        AgentApiParam.body("name", "string", false, null, "Existing custom map name"),
                        AgentApiParam.body("width", "int", false, "128", "Blank map width (16-500)"),
                        AgentApiParam.body("height", "int", false, "128", "Blank map height (16-500)"),
                        AgentApiParam.body("floor", "string", false, "stone", "Blank map base floor"),
                        AgentApiParam.body("force", "boolean", false, "false", "Discard unsaved changes"))
                .returns("editor state")
                .batchable(false)
                .handler(call -> {
                    ObjectNode body = call.body() != null && !call.body().isNull()
                            ? call.bodyObject(OPEN_FIELDS)
                            : null;
                    String name = body != null ? AgentApiValidation.optionalString(body, "name") : null;
                    Integer width = body != null ? AgentApiValidation.optionalInteger(body, "width") : null;
                    Integer height = body != null ? AgentApiValidation.optionalInteger(body, "height") : null;
                    String floor = body != null ? AgentApiValidation.optionalString(body, "floor") : null;
                    boolean force = body != null && Boolean.TRUE.equals(AgentApiValidation.optionalBool(body, "force"));
                    return AgentApiResult.ok(editor.open(name, width, height, floor, force));
                })
                .build());

        router.register(AgentApiRoute.builder()
                .method("GET")
                .path("/editor/state")
                .summary("Read live map editor state, undo/redo availability, brush, and view transform")
                .returns("{open, width?, height?, name?, saved?, canUndo?, canRedo?, view?}")
                .handler(call -> AgentApiResult.ok(editor.state()))
                .build());

        router.register(AgentApiRoute.builder()
                .method("GET")
                .path("/editor/maps")
                .summary("List custom maps available to open in the map editor")
                .returns("array of map summaries")
                .handler(call -> AgentApiResult.ok(editor.listMaps()))
                .build());

        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/editor/save")
                .summary("Save the open editor map to custom maps (requires overwrite=true if colliding)")
                .params(
                        AgentApiParam.body("name", "string", false, null, "Map name override"),
                        AgentApiParam.body("overwrite", "boolean", false, "false", "Allow overwriting existing map"))
                .returns("{name, width, height, saved}")
                .batchable(false)
                .handler(call -> {
                    ObjectNode body = call.body() != null && !call.body().isNull()
                            ? call.bodyObject(SAVE_FIELDS)
                            : null;
                    String name = body != null ? AgentApiValidation.optionalString(body, "name") : null;
                    boolean overwrite = body != null
                            && Boolean.TRUE.equals(AgentApiValidation.optionalBool(body, "overwrite"));
                    return AgentApiResult.ok(editor.save(name, overwrite));
                })
                .build());

        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/editor/resize")
                .summary("Resize and optionally shift the open editor map")
                .params(
                        AgentApiParam.body("width", "int", true, null, "New width (16-500)"),
                        AgentApiParam.body("height", "int", true, null, "New height (16-500)"),
                        AgentApiParam.body("shiftX", "int", false, "0", "Horizontal tile shift"),
                        AgentApiParam.body("shiftY", "int", false, "0", "Vertical tile shift"))
                .returns("{width, height, shiftX, shiftY}")
                .batchable(false)
                .handler(call -> {
                    ObjectNode body = call.bodyObject(RESIZE_FIELDS);
                    int width = AgentApiValidation.integer(body, "width");
                    int height = AgentApiValidation.integer(body, "height");
                    Integer shiftX = AgentApiValidation.optionalInteger(body, "shiftX");
                    Integer shiftY = AgentApiValidation.optionalInteger(body, "shiftY");
                    return AgentApiResult.ok(editor.resize(width, height,
                            shiftX != null ? shiftX : 0, shiftY != null ? shiftY : 0));
                })
                .build());

        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/editor/playtest")
                .summary("Launch a playtest of the currently open editor map")
                .returns("{started, mapName, width, height}")
                .batchable(false)
                .handler(call -> AgentApiResult.ok(editor.playtest()))
                .build());

        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/editor/close")
                .summary("Close the live map editor (requires force=true if unsaved changes exist)")
                .param(AgentApiParam.body("force", "boolean", false, "false", "Discard unsaved changes"))
                .returns("{open}")
                .batchable(false)
                .handler(call -> {
                    ObjectNode body = call.body() != null && !call.body().isNull()
                            ? call.bodyObject(CLOSE_FIELDS)
                            : null;
                    boolean force = body != null && Boolean.TRUE.equals(AgentApiValidation.optionalBool(body, "force"));
                    return AgentApiResult.ok(editor.close(force));
                })
                .build());

        router.register(AgentApiRoute.builder()
                .method("GET")
                .path("/editor/tiles")
                .summary("Read compact tile grid from the open map editor")
                .params(
                        AgentApiParam.query("x", "int", "0", "Start X"),
                        AgentApiParam.query("y", "int", "0", "Start Y"),
                        AgentApiParam.query("w", "int", "map width", "Region width"),
                        AgentApiParam.query("h", "int", "map height", "Region height"),
                        AgentApiParam.query("includeFloor", "boolean", "false", "Include floor IDs"),
                        AgentApiParam.query("includeOverlay", "boolean", "false", "Include overlay IDs"))
                .returns("{x, y, width, height, blockIds, floorIds?, overlayIds?}")
                .handler(call -> AgentApiResult.ok(editor.readTiles(
                        call.queryInt("x", 0),
                        call.queryInt("y", 0),
                        call.queryInt("w", MapEditorService.MAX_SIZE),
                        call.queryInt("h", MapEditorService.MAX_SIZE),
                        call.queryBool("includeFloor", false),
                        call.queryBool("includeOverlay", false))))
                .build());

        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/editor/paint")
                .summary("Paint floor/wall/overlay/block/team in the live editor with animated virtual cursor and undo")
                .params(
                        AgentApiParam.body("shape", "string", true, null,
                                "point, points, line, rect, circle, or floodFill"),
                        AgentApiParam.body("x", "int", false, null, "Start/center tile X"),
                        AgentApiParam.body("y", "int", false, null, "Start/center tile Y"),
                        AgentApiParam.body("x2", "int", false, null, "Line end tile X"),
                        AgentApiParam.body("y2", "int", false, null, "Line end tile Y"),
                        AgentApiParam.body("width", "int", false, null, "Rect width"),
                        AgentApiParam.body("height", "int", false, null, "Rect height"),
                        AgentApiParam.body("radius", "int", false, "1", "Circle radius"),
                        AgentApiParam.body("filled", "boolean", false, "true", "Fill rect/circle"),
                        AgentApiParam.body("points", "array", false, null, "Array of {x, y} for shape=points"),
                        AgentApiParam.body("floor", "string", false, null, "Floor block name"),
                        AgentApiParam.body("wall", "string", false, null, "Wall block name"),
                        AgentApiParam.body("block", "string", false, null, "Block name"),
                        AgentApiParam.body("overlay", "string", false, null, "Overlay block name"),
                        AgentApiParam.body("team", "string", false, null, "Team name or id"),
                        AgentApiParam.body("rotation", "int", false, "0", "Rotation 0-3"))
                .returns("{shape, changed, canUndo, cursorPath}")
                .execution(AgentApiExecution.WORKER)
                .timeout(20_000L)
                .batchable(false)
                .handler(call -> AgentApiResult.ok(editor.paintWorker(call.bodyObject(PAINT_FIELDS), false)))
                .build());

        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/editor/erase")
                .summary("Erase block/overlay/floor/all in the live editor with animated virtual cursor and undo")
                .params(
                        AgentApiParam.body("shape", "string", true, null,
                                "point, points, line, rect, circle, or floodFill"),
                        AgentApiParam.body("layer", "string", false, "block", "block, overlay, floor, or all"),
                        AgentApiParam.body("replacementFloor", "string", false, "space", "Floor when erasing floor"))
                .returns("{shape, layer, changed, canUndo, cursorPath}")
                .execution(AgentApiExecution.WORKER)
                .timeout(20_000L)
                .batchable(false)
                .handler(call -> AgentApiResult.ok(editor.paintWorker(call.bodyObject(ERASE_FIELDS), true)))
                .build());

        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/editor/undo")
                .summary("Undo one or more operations on the live editor stack")
                .param(AgentApiParam.body("steps", "int", false, "1", "Number of steps (1-50)"))
                .returns("{undone, canUndo, canRedo}")
                .batchable(false)
                .handler(call -> {
                    ObjectNode body = call.body() != null && !call.body().isNull()
                            ? call.bodyObject(STEPS_FIELDS)
                            : null;
                    Integer steps = body != null ? AgentApiValidation.optionalInteger(body, "steps") : null;
                    return AgentApiResult.ok(editor.undo(steps != null ? steps : 1));
                })
                .build());

        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/editor/redo")
                .summary("Redo one or more operations on the live editor stack")
                .param(AgentApiParam.body("steps", "int", false, "1", "Number of steps (1-50)"))
                .returns("{redone, canUndo, canRedo}")
                .batchable(false)
                .handler(call -> {
                    ObjectNode body = call.body() != null && !call.body().isNull()
                            ? call.bodyObject(STEPS_FIELDS)
                            : null;
                    Integer steps = body != null ? AgentApiValidation.optionalInteger(body, "steps") : null;
                    return AgentApiResult.ok(editor.redo(steps != null ? steps : 1));
                })
                .build());

        router.register(AgentApiRoute.builder()
                .method("GET")
                .path("/editor/filters")
                .summary("List built-in Mindustry map generator filters and their option schemas")
                .returns("array of filters")
                .handler(call -> AgentApiResult.ok(editor.listFilters()))
                .build());

        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/editor/filter")
                .summary("Run a built-in Mindustry map filter across the open editor map")
                .params(
                        AgentApiParam.body("name", "string", true, null, "Filter name from GET /editor/filters"),
                        AgentApiParam.body("seed", "int", false, null, "Optional deterministic seed"),
                        AgentApiParam.body("options", "object", false, null, "Map of filter option overrides"))
                .returns("{name, seed, width, height, canUndo}")
                .batchable(false)
                .handler(call -> {
                    ObjectNode body = call.bodyObject(FILTER_FIELDS);
                    String name = AgentApiValidation.string(body, "name");
                    Integer seed = AgentApiValidation.optionalInteger(body, "seed");
                    ObjectNode options = AgentApiValidation.optional(body, "options") != null
                            ? AgentApiValidation.object(AgentApiValidation.require(body, "options"), "options")
                            : null;
                    return AgentApiResult.ok(editor.applyFilter(name, seed, options));
                })
                .build());

        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/editor/mirror")
                .summary("Mirror tiles across x, y, xy, diag, or diagReverse axis")
                .params(
                        AgentApiParam.body("mode", "string", true, null, "x, y, xy, diag, or diagReverse"),
                        AgentApiParam.body("flip", "boolean", false, "false", "Mirror from opposite half"))
                .returns("{mode, changed, canUndo}")
                .batchable(false)
                .handler(call -> {
                    ObjectNode body = call.bodyObject(MIRROR_FIELDS);
                    return AgentApiResult.ok(editor.mirror(
                            AgentApiValidation.string(body, "mode"),
                            Boolean.TRUE.equals(AgentApiValidation.optionalBool(body, "flip"))));
                })
                .build());

        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/editor/shift")
                .summary("Shift all editor tiles by (dx, dy), optionally wrapping around edges")
                .params(
                        AgentApiParam.body("dx", "int", true, null, "Horizontal shift"),
                        AgentApiParam.body("dy", "int", true, null, "Vertical shift"),
                        AgentApiParam.body("wrap", "boolean", false, "false", "Wrap overflowing tiles"))
                .returns("{dx, dy, wrap, canUndo}")
                .batchable(false)
                .handler(call -> {
                    ObjectNode body = call.bodyObject(SHIFT_FIELDS);
                    return AgentApiResult.ok(editor.shift(
                            AgentApiValidation.integer(body, "dx"),
                            AgentApiValidation.integer(body, "dy"),
                            Boolean.TRUE.equals(AgentApiValidation.optionalBool(body, "wrap"))));
                })
                .build());

        router.register(AgentApiRoute.builder()
                .method("GET")
                .path("/editor/meta")
                .summary("Read map name, author, description, and custom tags")
                .returns("{name, author, description, tags}")
                .handler(call -> AgentApiResult.ok(editor.readMeta()))
                .build());

        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/editor/meta")
                .summary("Update map name, author, description, or custom tags")
                .params(
                        AgentApiParam.body("name", "string", false, null, "Map name"),
                        AgentApiParam.body("author", "string", false, null, "Author name"),
                        AgentApiParam.body("description", "string", false, null, "Map description"),
                        AgentApiParam.body("tags", "object", false, null, "Additional tag key/value pairs"))
                .returns("{name, author, description, tags}")
                .handler(call -> AgentApiResult.ok(editor.writeMeta(call.bodyObject(META_FIELDS))))
                .build());

        router.register(AgentApiRoute.builder()
                .method("GET")
                .path("/editor/rules")
                .summary("Read map rules stored on the open editor map")
                .returns("rules map")
                .handler(call -> AgentApiResult.ok(editor.readRules()))
                .build());

        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/editor/rules")
                .summary("Update map rules stored on the open editor map")
                .param(AgentApiParam.body("changes", "object", true, null, "Rule field/id changes"))
                .returns("updated rules map")
                .handler(call -> {
                    ObjectNode body = call.bodyObject(RULES_FIELDS);
                    ObjectNode changes = AgentApiValidation.object(
                            AgentApiValidation.require(body, "changes"), "changes");
                    return AgentApiResult.ok(editor.writeRules(changes));
                })
                .build());

        router.register(AgentApiRoute.builder()
                .method("GET")
                .path("/editor/waves")
                .summary("Read wave spawn groups configured on the open editor map")
                .returns("{count, groups}")
                .handler(call -> AgentApiResult.ok(editor.readWaves()))
                .build());

        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/editor/waves")
                .summary("Replace wave spawn groups on the open editor map")
                .param(AgentApiParam.body("groups", "array", true, null, "Array of spawn group objects"))
                .returns("{count, groups}")
                .handler(call -> {
                    ObjectNode body = call.bodyObject(WAVES_FIELDS);
                    ArrayNode groups = AgentApiValidation.array(body, "groups");
                    return AgentApiResult.ok(editor.writeWaves(groups));
                })
                .build());

        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/editor/camera")
                .summary("Pan, zoom, center, or focus a tile in the map editor canvas")
                .params(
                        AgentApiParam.body("offsetX", "number", false, null, "Canvas X offset"),
                        AgentApiParam.body("offsetY", "number", false, null, "Canvas Y offset"),
                        AgentApiParam.body("zoom", "number", false, null, "Canvas zoom factor"),
                        AgentApiParam.body("tileX", "int", false, null, "Tile X to center on"),
                        AgentApiParam.body("tileY", "int", false, null, "Tile Y to center on"),
                        AgentApiParam.body("center", "boolean", false, "false", "Reset view to centered"))
                .returns("{offsetX, offsetY, zoom, grid, tool}")
                .handler(call -> {
                    ObjectNode body = call.bodyObject(CAMERA_FIELDS);
                    return AgentApiResult.ok(editor.setCamera(
                            AgentApiValidation.optionalNumber(body, "offsetX"),
                            AgentApiValidation.optionalNumber(body, "offsetY"),
                            AgentApiValidation.optionalNumber(body, "zoom"),
                            AgentApiValidation.optionalInteger(body, "tileX"),
                            AgentApiValidation.optionalInteger(body, "tileY"),
                            Boolean.TRUE.equals(AgentApiValidation.optionalBool(body, "center"))));
                })
                .build());

        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/editor/stamp")
                .summary("Stamp a saved schematic, base64 schematic, or copied tile region into the editor")
                .params(
                        AgentApiParam.body("x", "int", true, null, "Destination tile X"),
                        AgentApiParam.body("y", "int", true, null, "Destination tile Y"),
                        AgentApiParam.body("schematic", "string", false, null, "Saved schematic name"),
                        AgentApiParam.body("data", "string", false, null, "Base64 schematic string"),
                        AgentApiParam.body("copyRegion", "object", false, null, "{x, y, w, h} source region"),
                        AgentApiParam.body("team", "string", false, "sharded", "Team name or id"),
                        AgentApiParam.body("rotation", "int", false, "0", "Rotation 0-3"))
                .returns("{placed, x, y, width, height, canUndo}")
                .execution(AgentApiExecution.WORKER)
                .timeout(20_000L)
                .batchable(false)
                .handler(call -> AgentApiResult.ok(editor.stampWorker(call.bodyObject(STAMP_FIELDS))))
                .build());

        router.register(AgentApiRoute.builder()
                .method("GET")
                .path("/editor/preview")
                .summary("Capture rendered map preview PNG from the open editor buffer")
                .returns("image/png binary")
                .execution(AgentApiExecution.WORKER)
                .timeout(15_000L)
                .batchable(false)
                .handler(call -> AgentApiResult.binary(editor.capturePreviewPng(), "image/png"))
                .build());
    }
}
