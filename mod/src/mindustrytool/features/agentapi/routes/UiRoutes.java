package mindustrytool.features.agentapi.routes;

import arc.Core;
import arc.func.Prov;
import arc.math.geom.Rect;
import arc.math.geom.Vec2;
import arc.scene.Element;
import arc.util.Nullable;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import mindustrytool.features.agentapi.server.AgentApiException;
import mindustrytool.features.agentapi.server.AgentApiExecution;
import mindustrytool.features.agentapi.server.AgentApiParam;
import mindustrytool.features.agentapi.server.AgentApiResult;
import mindustrytool.features.agentapi.server.AgentApiRoute;
import mindustrytool.features.agentapi.server.AgentApiRouter;
import mindustrytool.features.agentapi.server.AgentApiValidation;
import mindustrytool.features.agentapi.services.UiCoordMapper;
import mindustrytool.features.agentapi.services.UiInputDispatcher;
import mindustrytool.features.agentapi.services.UiRefRegistry;
import mindustrytool.features.agentapi.services.UiScreenInspector;
import mindustrytool.features.agentapi.services.VirtualCursorOverlay;

public final class UiRoutes implements AgentRouteModule {

    private static final long ACTION_TIMEOUT_MS = 10_000L;
    private static final Set<String> CLICK_FIELDS = new HashSet<>(Arrays.asList(
            "ref", "text", "name", "x", "y", "coordMode", "button", "doubleClick", "animate", "label"));
    private static final Set<String> MOVE_FIELDS = new HashSet<>(Arrays.asList(
            "ref", "text", "name", "x", "y", "coordMode", "animate", "label"));
    private static final Set<String> DRAG_FIELDS = new HashSet<>(Arrays.asList(
            "fromRef", "fromX", "fromY", "toRef", "toX", "toY", "coordMode", "button", "steps",
            "durationMs", "animate", "label"));
    private static final Set<String> SCROLL_FIELDS = new HashSet<>(Arrays.asList(
            "ref", "text", "name", "x", "y", "coordMode", "deltaX", "deltaY", "animate"));
    private static final Set<String> TYPE_FIELDS = new HashSet<>(Arrays.asList(
            "ref", "text", "name", "value", "clear", "submit", "animate"));
    private static final Set<String> KEY_FIELDS = new HashSet<>(Arrays.asList(
            "key", "modifiers", "action", "holdMs"));

    private final UiRefRegistry registry;
    private final UiScreenInspector inspector;
    private final VirtualCursorOverlay cursor;
    private final UiInputDispatcher input;

    public UiRoutes(UiRefRegistry registry, VirtualCursorOverlay cursor) {
        this.registry = registry;
        this.inspector = new UiScreenInspector(registry);
        this.cursor = cursor;
        this.input = new UiInputDispatcher(cursor);
    }

    @Override
    public void register(AgentApiRouter router) {
        router.register(AgentApiRoute.builder()
                .method("GET")
                .path("/ui/screen")
                .summary("Read visible Arc UI text, roles, interactive flags, and screen bounds")
                .params(
                        AgentApiParam.query("query", "string", "Filter by substring in text, name, tooltip, or icon"),
                        AgentApiParam.query("interactiveOnly", "boolean", "false", "Only buttons, fields, sliders"),
                        AgentApiParam.query("maxItems", "int", "150", "Max returned elements (1-512)"),
                        AgentApiParam.query("coordMode", "string", "screen", "screen (top-left) or scene"),
                        AgentApiParam.query("includeWorld", "boolean", "false", "Include projected world text"))
                .returns("{screenWidth, screenHeight, stageWidth, stageHeight, coordMode, dialogOpen, focused, elements, worldText?}")
                .handler(call -> AgentApiResult.ok(inspector.inspect(
                        call.queryParam("query"),
                        call.queryBool("interactiveOnly", false),
                        call.queryInt("maxItems", UiScreenInspector.DEFAULT_MAX_ITEMS),
                        call.queryString("coordMode", UiCoordMapper.MODE_SCREEN),
                        call.queryBool("includeWorld", false))))
                .build());

        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/ui/click")
                .summary("Animate virtual mouse cursor to target and dispatch synthetic click without moving OS mouse")
                .params(
                        AgentApiParam.body("ref", "string", false, null, "Element ref from GET /ui/screen"),
                        AgentApiParam.body("text", "string", false, null, "Visible text selector"),
                        AgentApiParam.body("name", "string", false, null, "Arc element name selector"),
                        AgentApiParam.body("x", "number", false, null, "Target X coordinate"),
                        AgentApiParam.body("y", "number", false, null, "Target Y coordinate"),
                        AgentApiParam.body("coordMode", "string", false, "screen", "screen or scene"),
                        AgentApiParam.body("button", "string", false, "left", "left, right, or middle"),
                        AgentApiParam.body("doubleClick", "boolean", false, "false", "Fire double click"),
                        AgentApiParam.body("animate", "boolean", false, "true", "Wait for cursor glide before clicking"),
                        AgentApiParam.body("label", "string", false, null, "Optional cursor action label"))
                .returns("{clicked, x, y, coordMode, targetClass, targetText, ref?}")
                .execution(AgentApiExecution.WORKER)
                .timeout(ACTION_TIMEOUT_MS)
                .batchable(false)
                .handler(call -> AgentApiResult.ok(handleClick(call.bodyObject(CLICK_FIELDS))))
                .build());

        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/ui/move")
                .summary("Move and hover the virtual mouse cursor over a UI target or coordinate")
                .params(
                        AgentApiParam.body("ref", "string", false, null, "Element ref from GET /ui/screen"),
                        AgentApiParam.body("text", "string", false, null, "Visible text selector"),
                        AgentApiParam.body("name", "string", false, null, "Arc element name selector"),
                        AgentApiParam.body("x", "number", false, null, "Target X coordinate"),
                        AgentApiParam.body("y", "number", false, null, "Target Y coordinate"),
                        AgentApiParam.body("coordMode", "string", false, "screen", "screen or scene"),
                        AgentApiParam.body("animate", "boolean", false, "true", "Animate glide movement"),
                        AgentApiParam.body("label", "string", false, null, "Optional cursor action label"))
                .returns("{moved, x, y, coordMode, targetClass, ref?}")
                .execution(AgentApiExecution.WORKER)
                .timeout(ACTION_TIMEOUT_MS)
                .batchable(false)
                .handler(call -> AgentApiResult.ok(handleMove(call.bodyObject(MOVE_FIELDS))))
                .build());

        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/ui/drag")
                .summary("Drag the virtual mouse cursor between two UI points or elements")
                .params(
                        AgentApiParam.body("fromRef", "string", false, null, "Source element ref"),
                        AgentApiParam.body("fromX", "number", false, null, "Source X"),
                        AgentApiParam.body("fromY", "number", false, null, "Source Y"),
                        AgentApiParam.body("toRef", "string", false, null, "Destination element ref"),
                        AgentApiParam.body("toX", "number", false, null, "Destination X"),
                        AgentApiParam.body("toY", "number", false, null, "Destination Y"),
                        AgentApiParam.body("coordMode", "string", false, "screen", "screen or scene"),
                        AgentApiParam.body("button", "string", false, "left", "Mouse button"),
                        AgentApiParam.body("steps", "int", false, "10", "Interpolated drag steps (1-60)"),
                        AgentApiParam.body("durationMs", "int", false, "350", "Drag duration in ms (0-3000)"),
                        AgentApiParam.body("animate", "boolean", false, "true", "Animate cursor glide"),
                        AgentApiParam.body("label", "string", false, null, "Optional cursor action label"))
                .returns("{dragged, fromX, fromY, toX, toY, steps}")
                .execution(AgentApiExecution.WORKER)
                .timeout(15_000L)
                .batchable(false)
                .handler(call -> AgentApiResult.ok(handleDrag(call.bodyObject(DRAG_FIELDS))))
                .build());

        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/ui/scroll")
                .summary("Dispatch synthetic scroll wheel event at a UI element or coordinate")
                .params(
                        AgentApiParam.body("ref", "string", false, null, "Element ref"),
                        AgentApiParam.body("text", "string", false, null, "Visible text selector"),
                        AgentApiParam.body("name", "string", false, null, "Element name selector"),
                        AgentApiParam.body("x", "number", false, null, "Target X"),
                        AgentApiParam.body("y", "number", false, null, "Target Y"),
                        AgentApiParam.body("coordMode", "string", false, "screen", "screen or scene"),
                        AgentApiParam.body("deltaX", "number", false, "0", "Horizontal scroll delta"),
                        AgentApiParam.body("deltaY", "number", true, null, "Vertical scroll delta"),
                        AgentApiParam.body("animate", "boolean", false, "true", "Animate cursor glide"))
                .returns("{scrolled, x, y, deltaX, deltaY, targetClass}")
                .execution(AgentApiExecution.WORKER)
                .timeout(ACTION_TIMEOUT_MS)
                .batchable(false)
                .handler(call -> AgentApiResult.ok(handleScroll(call.bodyObject(SCROLL_FIELDS))))
                .build());

        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/ui/type")
                .summary("Type text into the focused or targeted TextField")
                .params(
                        AgentApiParam.body("ref", "string", false, null, "Target element ref"),
                        AgentApiParam.body("text", "string", false, null, "Target visible text"),
                        AgentApiParam.body("name", "string", false, null, "Target element name"),
                        AgentApiParam.body("value", "string", true, null, "Text value to enter"),
                        AgentApiParam.body("clear", "boolean", false, "false", "Clear field before typing"),
                        AgentApiParam.body("submit", "boolean", false, "false", "Press Enter after typing"),
                        AgentApiParam.body("animate", "boolean", false, "true", "Glide cursor to field first"))
                .returns("{typed, length, targetClass, value}")
                .execution(AgentApiExecution.WORKER)
                .timeout(ACTION_TIMEOUT_MS)
                .batchable(false)
                .handler(call -> AgentApiResult.ok(handleType(call.bodyObject(TYPE_FIELDS))))
                .build());

        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/ui/key")
                .summary("Dispatch synthetic key tap, down, up, or modifier shortcut to the UI scene")
                .params(
                        AgentApiParam.body("key", "string", true, null, "Arc KeyCode name or alias"),
                        AgentApiParam.body("modifiers", "array", false, null, "Optional modifier key names"),
                        AgentApiParam.body("action", "string", false, "tap", "tap, down, or up"),
                        AgentApiParam.body("holdMs", "int", false, "50", "Hold delay in ms for tap (0-2000)"))
                .returns("{key, modifiers, action}")
                .execution(AgentApiExecution.WORKER)
                .timeout(ACTION_TIMEOUT_MS)
                .batchable(false)
                .handler(call -> AgentApiResult.ok(handleKey(call.bodyObject(KEY_FIELDS))))
                .build());

        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/ui/back")
                .summary("Close the top visible Dialog or dispatch Escape if no dialog is open")
                .returns("{closed, dialogClass?, dispatchedEscape}")
                .batchable(false)
                .handler(call -> AgentApiResult.ok(input.back()))
                .build());
    }

    private Map<String, Object> handleClick(ObjectNode body) throws Exception {
        String coordMode = UiCoordMapper.normalizeMode(AgentApiValidation.optionalString(body, "coordMode"));
        String button = AgentApiValidation.optionalString(body, "button");
        String resolvedButton = button != null && !button.trim().isEmpty() ? button.trim() : "left";
        UiInputDispatcher.parseMouseButton(resolvedButton);
        boolean doubleClick = Boolean.TRUE.equals(AgentApiValidation.optionalBool(body, "doubleClick"));
        boolean animate = !Boolean.FALSE.equals(AgentApiValidation.optionalBool(body, "animate"));
        String labelOverride = AgentApiValidation.optionalString(body, "label");

        ResolvedTarget target = resolveOnMain(
                AgentApiValidation.optionalString(body, "ref"),
                AgentApiValidation.optionalString(body, "name"),
                AgentApiValidation.optionalString(body, "text"),
                AgentApiValidation.optionalNumber(body, "x"),
                AgentApiValidation.optionalNumber(body, "y"),
                coordMode);
        String cursorLabel = labelOverride != null ? labelOverride : target.label;
        cursor.moveAndWait(target.stageX, target.stageY, VirtualCursorOverlay.DEFAULT_GLIDE_MS, cursorLabel,
                animate, ACTION_TIMEOUT_MS);

        Map<String, Object> result = onMain(() -> input.click(
                target.stageX, target.stageY, target.element, resolvedButton, doubleClick));
        Vec2 out = onMain(() -> UiCoordMapper.toOutput(target.stageX, target.stageY, coordMode, new Vec2()));
        result.put("x", out.x);
        result.put("y", out.y);
        result.put("coordMode", coordMode);
        if (target.ref != null) {
            result.put("ref", target.ref);
        }
        return result;
    }

    private Map<String, Object> handleMove(ObjectNode body) throws Exception {
        String coordMode = UiCoordMapper.normalizeMode(AgentApiValidation.optionalString(body, "coordMode"));
        boolean animate = !Boolean.FALSE.equals(AgentApiValidation.optionalBool(body, "animate"));
        String labelOverride = AgentApiValidation.optionalString(body, "label");

        ResolvedTarget target = resolveOnMain(
                AgentApiValidation.optionalString(body, "ref"),
                AgentApiValidation.optionalString(body, "name"),
                AgentApiValidation.optionalString(body, "text"),
                AgentApiValidation.optionalNumber(body, "x"),
                AgentApiValidation.optionalNumber(body, "y"),
                coordMode);
        String cursorLabel = labelOverride != null ? labelOverride : target.label;
        cursor.moveAndWait(target.stageX, target.stageY, VirtualCursorOverlay.DEFAULT_GLIDE_MS, cursorLabel,
                animate, ACTION_TIMEOUT_MS);

        Map<String, Object> result = onMain(() -> input.move(target.stageX, target.stageY, target.element));
        Vec2 out = onMain(() -> UiCoordMapper.toOutput(target.stageX, target.stageY, coordMode, new Vec2()));
        result.put("x", out.x);
        result.put("y", out.y);
        result.put("coordMode", coordMode);
        if (target.ref != null) {
            result.put("ref", target.ref);
        }
        return result;
    }

    private Map<String, Object> handleDrag(ObjectNode body) throws Exception {
        String coordMode = UiCoordMapper.normalizeMode(AgentApiValidation.optionalString(body, "coordMode"));
        String buttonRaw = AgentApiValidation.optionalString(body, "button");
        String button = buttonRaw != null && !buttonRaw.trim().isEmpty() ? buttonRaw.trim() : "left";
        UiInputDispatcher.parseMouseButton(button);
        Integer stepsRaw = AgentApiValidation.optionalInteger(body, "steps");
        int steps = Math.max(1, Math.min(60, stepsRaw != null ? stepsRaw : 10));
        Integer durationRaw = AgentApiValidation.optionalInteger(body, "durationMs");
        int durationMs = Math.max(0, Math.min(3000, durationRaw != null ? durationRaw : 350));
        boolean animate = !Boolean.FALSE.equals(AgentApiValidation.optionalBool(body, "animate"));
        String label = AgentApiValidation.optionalString(body, "label");

        ResolvedTarget from = resolveOnMain(
                AgentApiValidation.optionalString(body, "fromRef"), null, null,
                AgentApiValidation.optionalNumber(body, "fromX"),
                AgentApiValidation.optionalNumber(body, "fromY"), coordMode);
        ResolvedTarget to = resolveOnMain(
                AgentApiValidation.optionalString(body, "toRef"), null, null,
                AgentApiValidation.optionalNumber(body, "toX"),
                AgentApiValidation.optionalNumber(body, "toY"), coordMode);

        cursor.moveAndWait(from.stageX, from.stageY, VirtualCursorOverlay.DEFAULT_GLIDE_MS, label, animate,
                ACTION_TIMEOUT_MS);

        Element capturedTarget = onMain(() -> {
            input.beginDrag(from.stageX, from.stageY, button);
            return Core.scene != null ? Core.scene.hit(from.stageX, from.stageY, true) : null;
        });

        long stepMs = animate ? Math.max(0L, durationMs / steps) : 0L;
        for (int i = 1; i <= steps; i++) {
            float t = (float) i / steps;
            float sx = from.stageX + (to.stageX - from.stageX) * t;
            float sy = from.stageY + (to.stageY - from.stageY) * t;
            cursor.moveAndWait(sx, sy, stepMs, label, animate && stepMs > 0L, ACTION_TIMEOUT_MS);
            onMain(() -> {
                input.dragStep(capturedTarget, sx, sy, button);
                return null;
            });
        }
        onMain(() -> {
            input.endDrag(capturedTarget, to.stageX, to.stageY, button);
            return null;
        });

        Vec2 outFrom = onMain(() -> UiCoordMapper.toOutput(from.stageX, from.stageY, coordMode, new Vec2()));
        Vec2 outTo = onMain(() -> UiCoordMapper.toOutput(to.stageX, to.stageY, coordMode, new Vec2()));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("dragged", true);
        result.put("fromX", outFrom.x);
        result.put("fromY", outFrom.y);
        result.put("toX", outTo.x);
        result.put("toY", outTo.y);
        result.put("steps", steps);
        return result;
    }

    private Map<String, Object> handleScroll(ObjectNode body) throws Exception {
        String coordMode = UiCoordMapper.normalizeMode(AgentApiValidation.optionalString(body, "coordMode"));
        Float deltaXRaw = AgentApiValidation.optionalNumber(body, "deltaX");
        float deltaX = deltaXRaw != null ? deltaXRaw : 0f;
        float deltaY = AgentApiValidation.number(body, "deltaY");
        boolean animate = !Boolean.FALSE.equals(AgentApiValidation.optionalBool(body, "animate"));

        ResolvedTarget target = resolveOnMain(
                AgentApiValidation.optionalString(body, "ref"),
                AgentApiValidation.optionalString(body, "name"),
                AgentApiValidation.optionalString(body, "text"),
                AgentApiValidation.optionalNumber(body, "x"),
                AgentApiValidation.optionalNumber(body, "y"),
                coordMode);
        cursor.moveAndWait(target.stageX, target.stageY, VirtualCursorOverlay.DEFAULT_GLIDE_MS, target.label,
                animate, ACTION_TIMEOUT_MS);

        Map<String, Object> result = onMain(() -> input.scroll(target.stageX, target.stageY, target.element,
                deltaX, deltaY));
        Vec2 out = onMain(() -> UiCoordMapper.toOutput(target.stageX, target.stageY, coordMode, new Vec2()));
        result.put("x", out.x);
        result.put("y", out.y);
        return result;
    }

    private Map<String, Object> handleType(ObjectNode body) throws Exception {
        String value = AgentApiValidation.string(body, "value");
        boolean clear = Boolean.TRUE.equals(AgentApiValidation.optionalBool(body, "clear"));
        boolean submit = Boolean.TRUE.equals(AgentApiValidation.optionalBool(body, "submit"));
        boolean animate = !Boolean.FALSE.equals(AgentApiValidation.optionalBool(body, "animate"));
        String ref = AgentApiValidation.optionalString(body, "ref");
        String name = AgentApiValidation.optionalString(body, "name");
        String text = AgentApiValidation.optionalString(body, "text");

        Element target = null;
        if (ref != null || name != null || text != null) {
            ResolvedTarget resolved = resolveOnMain(ref, name, text, null, null, UiCoordMapper.MODE_SCREEN);
            target = resolved.element;
            cursor.moveAndWait(resolved.stageX, resolved.stageY, VirtualCursorOverlay.DEFAULT_GLIDE_MS,
                    resolved.label, animate, ACTION_TIMEOUT_MS);
        }
        final Element finalTarget = target;
        return onMain(() -> input.typeText(finalTarget, value, clear, submit));
    }

    private Map<String, Object> handleKey(ObjectNode body) throws Exception {
        String key = AgentApiValidation.string(body, "key");
        String actionRaw = AgentApiValidation.optionalString(body, "action");
        String action = actionRaw != null && !actionRaw.trim().isEmpty() ? actionRaw.trim() : "tap";
        Integer holdRaw = AgentApiValidation.optionalInteger(body, "holdMs");
        int holdMs = Math.max(0, Math.min(2000, holdRaw != null ? holdRaw : 50));

        List<String> modifiers = new ArrayList<>();
        ArrayNode modArray = AgentApiValidation.optionalArray(body, "modifiers");
        if (modArray != null) {
            for (int i = 0; i < modArray.size(); i++) {
                JsonNode item = modArray.get(i);
                if (!item.isTextual()) {
                    throw AgentApiException.badRequest("modifiers[" + i + "] must be a string");
                }
                modifiers.add(item.asText());
            }
        }
        UiInputDispatcher.parseKeyCode(key);
        for (String mod : modifiers) {
            UiInputDispatcher.parseKeyCode(mod);
        }

        if ("tap".equalsIgnoreCase(action) && holdMs > 0) {
            onMain(() -> input.dispatchKey(key, modifiers, "down"));
            Thread.sleep(holdMs);
            return onMain(() -> input.dispatchKey(key, modifiers, "up"));
        }
        return onMain(() -> input.dispatchKey(key, modifiers, action));
    }

    private ResolvedTarget resolveOnMain(@Nullable String ref, @Nullable String name, @Nullable String text,
            @Nullable Float x, @Nullable Float y, String coordMode) throws Exception {
        return onMain(() -> {
            if (ref != null || name != null || text != null) {
                Element element = registry.resolve(ref, name, text);
                if (element == null) {
                    throw AgentApiException.notFound("UI element not found for selector");
                }
                Rect bounds = UiScreenInspector.stageBounds(element);
                float cx = bounds.x + bounds.width * 0.5f;
                float cy = bounds.y + bounds.height * 0.5f;
                String label = ref != null ? registry.labelForRef(ref) : null;
                if (label == null) {
                    label = UiRefRegistry.extractText(element);
                }
                if (label == null) {
                    label = element.name;
                }
                return new ResolvedTarget(element, cx, cy, ref, label);
            }
            if ((x != null) != (y != null)) {
                throw AgentApiException.badRequest("Provide both 'x' and 'y', or a selector (ref/name/text)");
            }
            if (x == null) {
                throw AgentApiException.badRequest("Provide either selector (ref/name/text) or {x, y}");
            }
            Vec2 stage = UiCoordMapper.toStage(x, y, coordMode, new Vec2());
            return new ResolvedTarget(null, stage.x, stage.y, null, null);
        });
    }

    public static <T> T onMain(Prov<T> task) throws Exception {
        if (Core.app == null) {
            return task.get();
        }
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<T> resultRef = new AtomicReference<>();
        AtomicReference<Throwable> errorRef = new AtomicReference<>();
        Core.app.post(() -> {
            try {
                resultRef.set(task.get());
            } catch (Throwable t) {
                errorRef.set(t);
            } finally {
                latch.countDown();
            }
        });
        if (!latch.await(ACTION_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
            throw AgentApiException.timeout("Timed out waiting for main thread UI action", null);
        }
        Throwable err = errorRef.get();
        if (err != null) {
            if (err instanceof Exception) {
                throw (Exception) err;
            }
            if (err instanceof Error) {
                throw (Error) err;
            }
            throw new RuntimeException(err);
        }
        return resultRef.get();
    }

    private static final class ResolvedTarget {
        final @Nullable Element element;
        final float stageX;
        final float stageY;
        final @Nullable String ref;
        final @Nullable String label;

        ResolvedTarget(@Nullable Element element, float stageX, float stageY, @Nullable String ref,
                @Nullable String label) {
            this.element = element;
            this.stageX = stageX;
            this.stageY = stageY;
            this.ref = ref;
            this.label = label;
        }
    }
}
