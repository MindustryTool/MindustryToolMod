package mindustrytool.features.agentapi.services;

import arc.Core;
import arc.Events;
import arc.func.Boolp;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Fill;
import arc.graphics.g2d.Lines;
import arc.math.Mat;
import arc.math.Mathf;
import arc.scene.ui.layout.Scl;
import arc.util.Nullable;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import mindustry.game.EventType.Trigger;
import mindustry.graphics.Pal;
import mindustry.ui.Fonts;
import mindustrytool.features.agentapi.server.AgentApiException;
import mindustrytool.features.agentapi.server.AgentApiValidation;

public final class AgentOverlayRenderer {

    public static final int MAX_ANNOTATIONS = 256;
    public static final float DEFAULT_TTL_SEC = 10f;
    private static final float FADE_OUT_SEC = 0.6f;
    private static final int MAX_PATH_POINTS = 64;

    public static final String SPACE_WORLD = "world";
    public static final String SPACE_SCREEN = "screen";

    private static final int KIND_BOX = 0;
    private static final int KIND_CIRCLE = 1;
    private static final int KIND_LINE = 2;
    private static final int KIND_ARROW = 3;
    private static final int KIND_PATH = 4;
    private static final int KIND_LABEL = 5;

    private final Boolp enabled;
    private final Annotation[] pool = new Annotation[MAX_ANNOTATIONS];
    private final Color workColor = new Color();
    private final Color textColor = new Color();
    private final Mat previousProj = new Mat();

    private boolean registered;
    private int count;
    private long lastNanoWorld;
    private long lastNanoScreen;
    private long lastScreenFrame = -1L;

    public AgentOverlayRenderer(Boolp enabled) {
        this.enabled = enabled;
        for (int i = 0; i < MAX_ANNOTATIONS; i++) {
            pool[i] = new Annotation();
        }
    }

    public void register() {
        if (registered) {
            return;
        }
        registered = true;
        Events.run(Trigger.drawOver, this::onDrawOver);
        Events.run(Trigger.uiDrawEnd, this::onUiDrawEnd);
    }

    public synchronized Map<String, Object> draw(String groupId, String space, ArrayNode items, float ttlSeconds,
            boolean replace) {
        String resolvedSpace = SPACE_SCREEN.equalsIgnoreCase(space) ? SPACE_SCREEN : SPACE_WORLD;
        float resolvedTtl = Float.isNaN(ttlSeconds) || ttlSeconds < 0f ? DEFAULT_TTL_SEC : ttlSeconds;
        if (replace) {
            clearInternal(groupId, resolvedSpace);
        }
        List<Annotation> staged = new ArrayList<>(items.size());
        for (int i = 0; i < items.size(); i++) {
            ObjectNode item = AgentApiValidation.object(items.get(i), "items[" + i + "]");
            Annotation draft = new Annotation();
            populate(draft, groupId, resolvedSpace, item, resolvedTtl);
            staged.add(draft);
        }
        for (int i = 0; i < staged.size(); i++) {
            Annotation slot = allocateSlot();
            slot.copyFrom(staged.get(i));
        }
        int added = staged.size();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", groupId);
        result.put("space", resolvedSpace);
        result.put("added", added);
        result.put("active", count);
        result.put("ttlSeconds", resolvedTtl);
        return result;
    }

    public synchronized Map<String, Object> clear(@Nullable String groupId, @Nullable String space) {
        int removed = clearInternal(groupId, space);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("removed", removed);
        result.put("active", count);
        return result;
    }

    public synchronized void clear() {
        for (int i = 0; i < count; i++) {
            pool[i].active = false;
            pool[i].text = null;
            pool[i].id = "";
        }
        count = 0;
    }

    public synchronized int activeCount() {
        return count;
    }

    public void tickForTest(float dtSeconds) {
        advance(dtSeconds, SPACE_WORLD);
        advance(dtSeconds, SPACE_SCREEN);
    }

    private int clearInternal(@Nullable String groupId, @Nullable String space) {
        String targetSpace = space != null && !space.trim().isEmpty() ? space.trim().toLowerCase(Locale.ROOT) : null;
        int removed = 0;
        int write = 0;
        for (int i = 0; i < count; i++) {
            Annotation item = pool[i];
            boolean matchId = groupId == null || groupId.isEmpty() || groupId.equals(item.id);
            boolean matchSpace = targetSpace == null || targetSpace.equals(item.space);
            if (matchId && matchSpace) {
                item.active = false;
                item.text = null;
                item.id = "";
                removed++;
            } else {
                if (write != i) {
                    Annotation tmp = pool[write];
                    pool[write] = item;
                    pool[i] = tmp;
                }
                write++;
            }
        }
        count = write;
        return removed;
    }

    private Annotation allocateSlot() {
        if (count < MAX_ANNOTATIONS) {
            Annotation slot = pool[count];
            count++;
            slot.reset();
            return slot;
        }
        Annotation oldest = pool[0];
        System.arraycopy(pool, 1, pool, 0, MAX_ANNOTATIONS - 1);
        pool[MAX_ANNOTATIONS - 1] = oldest;
        oldest.reset();
        return oldest;
    }

    private void populate(Annotation slot, String groupId, String space, ObjectNode item, float ttl) {
        String type = AgentApiValidation.string(item, "type").trim().toLowerCase(Locale.ROOT);
        slot.active = true;
        slot.id = groupId;
        slot.space = space;
        slot.ttl = ttl;
        slot.age = 0f;
        slot.persistent = ttl == 0f;
        parseColor(AgentApiValidation.optionalString(item, "color"), slot.color);
        Float stroke = AgentApiValidation.optionalNumber(item, "stroke");
        slot.stroke = stroke != null ? Math.max(0.5f, stroke) : 2f;
        slot.filled = Boolean.TRUE.equals(AgentApiValidation.optionalBool(item, "filled"));
        slot.text = AgentApiValidation.optionalString(item, "text");

        if ("box".equals(type) || "rect".equals(type)) {
            slot.kind = KIND_BOX;
            slot.x = AgentApiValidation.number(item, "x");
            slot.y = AgentApiValidation.number(item, "y");
            slot.x2 = AgentApiValidation.number(item, "w");
            slot.y2 = AgentApiValidation.number(item, "h");
        } else if ("circle".equals(type)) {
            slot.kind = KIND_CIRCLE;
            slot.x = AgentApiValidation.number(item, "x");
            slot.y = AgentApiValidation.number(item, "y");
            slot.radius = AgentApiValidation.number(item, "radius");
        } else if ("line".equals(type)) {
            slot.kind = KIND_LINE;
            slot.x = AgentApiValidation.number(item, "x");
            slot.y = AgentApiValidation.number(item, "y");
            slot.x2 = AgentApiValidation.number(item, "x2");
            slot.y2 = AgentApiValidation.number(item, "y2");
        } else if ("arrow".equals(type)) {
            slot.kind = KIND_ARROW;
            slot.x = AgentApiValidation.number(item, "x");
            slot.y = AgentApiValidation.number(item, "y");
            slot.x2 = AgentApiValidation.number(item, "x2");
            slot.y2 = AgentApiValidation.number(item, "y2");
        } else if ("path".equals(type)) {
            slot.kind = KIND_PATH;
            ArrayNode points = AgentApiValidation.array(item, "points");
            int len = Math.min(MAX_PATH_POINTS, points.size());
            slot.pointCount = len;
            for (int i = 0; i < len; i++) {
                JsonNode pt = points.get(i);
                if (pt.isArray() && pt.size() >= 2) {
                    slot.px[i] = pt.get(0).floatValue();
                    slot.py[i] = pt.get(1).floatValue();
                } else if (pt.isObject()) {
                    slot.px[i] = AgentApiValidation.number((ObjectNode) pt, "x");
                    slot.py[i] = AgentApiValidation.number((ObjectNode) pt, "y");
                } else {
                    throw AgentApiException.badRequest("points[" + i + "] must be [x,y] or {x,y}");
                }
            }
        } else if ("label".equals(type) || "text".equals(type)) {
            slot.kind = KIND_LABEL;
            slot.x = AgentApiValidation.number(item, "x");
            slot.y = AgentApiValidation.number(item, "y");
            if (slot.text == null || slot.text.isEmpty()) {
                throw AgentApiException.badRequest("Label annotation requires 'text'");
            }
        } else {
            throw AgentApiException.badRequest("Unknown annotation type: " + type);
        }
    }

    private void onDrawOver() {
        if (!enabled.get()) {
            return;
        }
        if (count == 0) {
            lastNanoWorld = 0L;
            return;
        }
        long now = System.nanoTime();
        float dt = lastNanoWorld == 0L ? 0f : Mathf.clamp((now - lastNanoWorld) * 1.0e-9f, 0f, 0.1f);
        lastNanoWorld = now;
        advanceAndDraw(dt, SPACE_WORLD, false);
    }

    private void onUiDrawEnd() {
        renderScreenNow();
    }

    public void renderScreenNow() {
        if (!enabled.get()) {
            return;
        }
        long frameId = Core.graphics != null ? Core.graphics.getFrameId() : -1L;
        if (frameId >= 0L && frameId == lastScreenFrame) {
            return;
        }
        lastScreenFrame = frameId;
        if (count == 0 || Core.scene == null) {
            lastNanoScreen = 0L;
            return;
        }
        long now = System.nanoTime();
        float dt = lastNanoScreen == 0L ? 0f : Mathf.clamp((now - lastNanoScreen) * 1.0e-9f, 0f, 0.1f);
        lastNanoScreen = now;
        advanceAndDraw(dt, SPACE_SCREEN, true);
    }

    private synchronized void advance(float dt, String space) {
        int write = 0;
        for (int i = 0; i < count; i++) {
            Annotation item = pool[i];
            if (space.equals(item.space) && !item.persistent) {
                item.age += dt;
                if (item.age >= item.ttl) {
                    item.active = false;
                    item.text = null;
                    item.id = "";
                    continue;
                }
            }
            if (write != i) {
                Annotation tmp = pool[write];
                pool[write] = item;
                pool[i] = tmp;
            }
            write++;
        }
        count = write;
    }

    private synchronized void advanceAndDraw(float dt, String space, boolean screenSpace) {
        advance(dt, space);
        if (count == 0) {
            return;
        }
        boolean any = false;
        for (int i = 0; i < count; i++) {
            if (space.equals(pool[i].space)) {
                any = true;
                break;
            }
        }
        if (!any) {
            return;
        }
        if (screenSpace) {
            Draw.flush();
            previousProj.set(Draw.proj());
            Draw.proj(Core.scene.getCamera());
        }
        float scale = screenSpace ? Scl.scl(1f) : 1f;
        float stageH = screenSpace ? Core.scene.getHeight() : 0f;
        float screenH = screenSpace ? UiCoordMapper.screenHeight() : 1f;
        float stageW = screenSpace ? Core.scene.getWidth() : 0f;
        float screenW = screenSpace ? UiCoordMapper.screenWidth() : 1f;
        float sx = screenSpace && screenW > 0f ? stageW / screenW : 1f;
        float sy = screenSpace && screenH > 0f ? stageH / screenH : 1f;

        for (int i = 0; i < count; i++) {
            Annotation item = pool[i];
            if (!space.equals(item.space)) {
                continue;
            }
            float alpha = 1f;
            if (!item.persistent && item.ttl - item.age < FADE_OUT_SEC) {
                alpha = Math.max(0f, (item.ttl - item.age) / FADE_OUT_SEC);
            }
            workColor.set(item.color).a(item.color.a * alpha);
            Draw.color(workColor);
            Lines.stroke(item.stroke * scale);
            drawOne(item, screenSpace, sx, sy, stageH, alpha);
        }
        Draw.reset();
        if (screenSpace) {
            Draw.flush();
            Draw.proj(previousProj);
        }
    }

    private void drawOne(Annotation item, boolean screenSpace, float sx, float sy, float stageH, float alpha) {
        float x = screenSpace ? item.x * sx : item.x;
        float y = screenSpace ? stageH - item.y * sy : item.y;
        switch (item.kind) {
            case KIND_BOX: {
                float w = screenSpace ? item.x2 * sx : item.x2;
                float h = screenSpace ? item.y2 * sy : item.y2;
                float boxY = screenSpace ? y - h : y;
                if (item.filled) {
                    Fill.rect(x + w * 0.5f, boxY + h * 0.5f, w, h);
                } else {
                    Lines.rect(x, boxY, w, h);
                }
                break;
            }
            case KIND_CIRCLE: {
                float r = screenSpace ? item.radius * sx : item.radius;
                if (item.filled) {
                    Fill.circle(x, y, r);
                } else {
                    Lines.circle(x, y, r);
                }
                break;
            }
            case KIND_LINE: {
                float x2 = screenSpace ? item.x2 * sx : item.x2;
                float y2 = screenSpace ? stageH - item.y2 * sy : item.y2;
                Lines.line(x, y, x2, y2);
                break;
            }
            case KIND_ARROW: {
                float x2 = screenSpace ? item.x2 * sx : item.x2;
                float y2 = screenSpace ? stageH - item.y2 * sy : item.y2;
                Lines.line(x, y, x2, y2);
                float angle = Mathf.angle(x2 - x, y2 - y);
                float head = screenSpace ? 10f * Scl.scl(1f) : 6f;
                float lx = x2 + Mathf.cosDeg(angle + 150f) * head;
                float ly = y2 + Mathf.sinDeg(angle + 150f) * head;
                float rx = x2 + Mathf.cosDeg(angle - 150f) * head;
                float ry = y2 + Mathf.sinDeg(angle - 150f) * head;
                Lines.line(x2, y2, lx, ly);
                Lines.line(x2, y2, rx, ry);
                break;
            }
            case KIND_PATH: {
                for (int i = 1; i < item.pointCount; i++) {
                    float ax = screenSpace ? item.px[i - 1] * sx : item.px[i - 1];
                    float ay = screenSpace ? stageH - item.py[i - 1] * sy : item.py[i - 1];
                    float bx = screenSpace ? item.px[i] * sx : item.px[i];
                    float by = screenSpace ? stageH - item.py[i] * sy : item.py[i];
                    Lines.line(ax, ay, bx, by);
                }
                break;
            }
            case KIND_LABEL: {
                if (item.text != null && Fonts.def != null) {
                    textColor.set(item.color).a(item.color.a * alpha);
                    Fonts.def.setColor(textColor);
                    Fonts.def.draw(item.text, x, y);
                    Fonts.def.setColor(Color.white);
                }
                break;
            }
            default:
                break;
        }
    }

    public static void parseColor(@Nullable String raw, Color out) {
        if (raw == null || raw.trim().isEmpty()) {
            out.set(Pal.accent);
            return;
        }
        String key = raw.trim().toLowerCase(Locale.ROOT);
        if ("accent".equals(key)) {
            out.set(Pal.accent);
            return;
        }
        if ("info".equals(key)) {
            out.set(Pal.logicOperations);
            return;
        }
        if ("warning".equals(key) || "warn".equals(key)) {
            out.set(Pal.accent);
            return;
        }
        if ("error".equals(key) || "danger".equals(key)) {
            out.set(Pal.remove);
            return;
        }
        if ("success".equals(key) || "heal".equals(key)) {
            out.set(Pal.heal);
            return;
        }
        String hex = key.startsWith("#") ? key.substring(1) : key;
        if (!isValidHexColor(hex)) {
            throw AgentApiException.badRequest("Invalid color: " + raw);
        }
        out.set(Color.valueOf(hex));
    }

    private static boolean isValidHexColor(String hex) {
        int len = hex.length();
        if (len != 6 && len != 8) {
            return false;
        }
        for (int i = 0; i < len; i++) {
            char c = hex.charAt(i);
            boolean digit = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
            if (!digit) {
                return false;
            }
        }
        return true;
    }

    private static final class Annotation {
        boolean active;
        String id = "";
        String space = SPACE_WORLD;
        int kind;
        float x;
        float y;
        float x2;
        float y2;
        float radius;
        float stroke = 2f;
        boolean filled;
        float ttl = DEFAULT_TTL_SEC;
        float age;
        boolean persistent;
        final Color color = new Color(Pal.accent);
        @Nullable String text;
        final float[] px = new float[MAX_PATH_POINTS];
        final float[] py = new float[MAX_PATH_POINTS];
        int pointCount;

        void reset() {
            active = false;
            id = "";
            space = SPACE_WORLD;
            kind = KIND_BOX;
            x = 0f;
            y = 0f;
            x2 = 0f;
            y2 = 0f;
            radius = 0f;
            stroke = 2f;
            filled = false;
            ttl = DEFAULT_TTL_SEC;
            age = 0f;
            persistent = false;
            color.set(Pal.accent);
            text = null;
            pointCount = 0;
        }

        void copyFrom(Annotation other) {
            active = other.active;
            id = other.id;
            space = other.space;
            kind = other.kind;
            x = other.x;
            y = other.y;
            x2 = other.x2;
            y2 = other.y2;
            radius = other.radius;
            stroke = other.stroke;
            filled = other.filled;
            ttl = other.ttl;
            age = other.age;
            persistent = other.persistent;
            color.set(other.color);
            text = other.text;
            pointCount = other.pointCount;
            if (pointCount > 0) {
                System.arraycopy(other.px, 0, px, 0, pointCount);
                System.arraycopy(other.py, 0, py, 0, pointCount);
            }
        }
    }
}
