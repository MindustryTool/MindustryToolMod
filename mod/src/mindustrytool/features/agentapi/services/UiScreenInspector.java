package mindustrytool.features.agentapi.services;

import arc.Core;
import arc.graphics.g2d.TextureAtlas.AtlasRegion;
import arc.graphics.g2d.TextureRegion;
import arc.math.geom.Rect;
import arc.math.geom.Vec2;
import arc.scene.Element;
import arc.scene.Group;
import arc.scene.event.EventListener;
import arc.scene.event.Touchable;
import arc.scene.style.Drawable;
import arc.scene.style.TextureRegionDrawable;
import arc.scene.ui.Button;
import arc.scene.ui.CheckBox;
import arc.scene.ui.Dialog;
import arc.scene.ui.Image;
import arc.scene.ui.ImageButton;
import arc.scene.ui.Label;
import arc.scene.ui.ScrollPane;
import arc.scene.ui.Slider;
import arc.scene.ui.TextButton;
import arc.scene.ui.TextField;
import arc.scene.ui.Tooltip;
import arc.scene.utils.Disableable;
import arc.util.Nullable;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import mindustry.Vars;
import mindustry.game.MapObjectives.ObjectiveMarker;
import mindustry.game.MapObjectives.ShapeTextMarker;
import mindustry.game.MapObjectives.TextMarker;
import mindustry.gen.Drawc;
import mindustry.gen.Groups;
import mindustry.gen.Player;
import mindustry.gen.WorldLabel;
import mindustry.world.Tile;
import mindustry.world.blocks.logic.MessageBlock.MessageBuild;

public final class UiScreenInspector {

    public static final int DEFAULT_MAX_ITEMS = 150;
    public static final int HARD_MAX_ITEMS = UiRefRegistry.MAX_REFS;
    private static final int MAX_DEPTH = 36;
    private static final int MAX_TEXT_CHARS = 120;

    private final UiRefRegistry registry;

    public UiScreenInspector(UiRefRegistry registry) {
        this.registry = registry;
    }

    public Map<String, Object> inspect(@Nullable String query, boolean interactiveOnly, int maxItems,
            String coordMode, boolean includeWorld) {
        String resolvedMode = UiCoordMapper.normalizeMode(coordMode);
        int cap = Math.max(1, Math.min(HARD_MAX_ITEMS, maxItems));
        String lowerQuery = query != null ? query.trim().toLowerCase(Locale.ROOT) : "";

        Map<String, Object> response = new LinkedHashMap<>();
        float screenW = UiCoordMapper.screenWidth();
        float screenH = UiCoordMapper.screenHeight();
        float stageW = UiCoordMapper.stageWidth();
        float stageH = UiCoordMapper.stageHeight();
        response.put("screenWidth", screenW);
        response.put("screenHeight", screenH);
        response.put("stageWidth", stageW);
        response.put("stageHeight", stageH);
        response.put("coordMode", resolvedMode);

        List<Map<String, Object>> elements = new ArrayList<>();
        Map<String, Element> snapshotRefs = new LinkedHashMap<>();
        Map<String, String> snapshotLabels = new LinkedHashMap<>();

        if (Core.scene != null && Core.scene.root != null) {
            response.put("dialogOpen", Core.scene.hasDialog());
            Element focused = Core.scene.getKeyboardFocus();
            response.put("focused", focused != null ? focused.getClass().getSimpleName() : null);

            Rect stageClip = new Rect(0f, 0f, stageW, stageH);
            WalkState state = new WalkState(lowerQuery, interactiveOnly, cap, resolvedMode, elements, snapshotRefs,
                    snapshotLabels);
            walk(Core.scene.root, stageClip, 0, false, new IdentityHashMap<>(), state);
            registry.replaceSnapshot(snapshotRefs, snapshotLabels);
        } else {
            response.put("dialogOpen", false);
            response.put("focused", null);
            registry.clear();
        }

        response.put("count", elements.size());
        response.put("elements", elements);

        if (includeWorld) {
            response.put("worldText", collectWorldText(resolvedMode, screenW, screenH, lowerQuery, cap));
        }
        return response;
    }

    private static void walk(Element element, Rect parentClip, int depth, boolean insideDialog,
            Map<Element, Boolean> visited, WalkState state) {
        if (!element.visible || depth > MAX_DEPTH || state.elements.size() >= state.cap
                || visited.put(element, Boolean.TRUE) != null) {
            return;
        }

        Rect ownStage = stageBounds(element);
        boolean dialogHere = insideDialog || element instanceof Dialog;

        String role = roleOf(element);
        boolean clickable = isClickable(element);
        boolean editable = element instanceof TextField;
        boolean interactive = clickable || editable || element instanceof Slider;
        String text = extractOwnText(element);
        String name = element.name != null && !element.name.isEmpty() ? element.name : null;
        String icon = extractIconName(element);
        String tooltip = extractTooltipText(element);

        if (text == null && element instanceof Button) {
            text = findButtonLabelText((Group) element);
        }

        Rect clipped = clipRect(ownStage, parentClip);
        boolean hasArea = clipped != null && clipped.width > 0.5f && clipped.height > 0.5f;
        boolean interesting = interactive || (text != null && !text.isEmpty()) || tooltip != null
                || (icon != null && element instanceof ImageButton) || dialogHere && element instanceof Dialog;

        if (hasArea && interesting && !(element instanceof Label && element.parent instanceof Button && !editable)) {
            boolean passInteractive = !state.interactiveOnly || interactive;
            boolean passQuery = state.lowerQuery.isEmpty()
                    || containsLower(text, state.lowerQuery)
                    || containsLower(name, state.lowerQuery)
                    || containsLower(tooltip, state.lowerQuery)
                    || containsLower(icon, state.lowerQuery);
            if (passInteractive && passQuery) {
                String ref = "e" + (++state.refCounter);
                state.snapshotRefs.put(ref, element);
                String displayLabel = text != null ? text : (tooltip != null ? tooltip : (name != null ? name : icon));
                if (displayLabel != null && !displayLabel.isEmpty()) {
                    state.snapshotLabels.put(ref, truncate(displayLabel, 28));
                }
                state.elements.add(toElementEntry(ref, role, text, name, tooltip, icon, clickable, editable,
                        isChecked(element), isDisabled(element), dialogHere, clipped, state.coordMode));
            }
        }

        if (element instanceof Group && state.elements.size() < state.cap) {
            Rect childClip = element instanceof ScrollPane && clipped != null ? clipped : parentClip;
            Group group = (Group) element;
            for (int i = 0; i < group.getChildren().size; i++) {
                walk(group.getChildren().get(i), childClip, depth + 1, dialogHere, visited, state);
                if (state.elements.size() >= state.cap) {
                    return;
                }
            }
        }
    }

    private static Map<String, Object> toElementEntry(String ref, String role, @Nullable String text,
            @Nullable String name, @Nullable String tooltip, @Nullable String icon, boolean clickable,
            boolean editable, @Nullable Boolean checked, boolean disabled, boolean inDialog, Rect stageClip,
            String coordMode) {
        Vec2 p1 = UiCoordMapper.toOutput(stageClip.x, stageClip.y, coordMode, new Vec2());
        Vec2 p2 = UiCoordMapper.toOutput(stageClip.x + stageClip.width, stageClip.y + stageClip.height, coordMode,
                new Vec2());
        float minX = Math.min(p1.x, p2.x);
        float minY = Math.min(p1.y, p2.y);
        float width = Math.abs(p2.x - p1.x);
        float height = Math.abs(p2.y - p1.y);

        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("ref", ref);
        entry.put("role", role);
        if (text != null && !text.isEmpty()) {
            entry.put("text", truncate(text, MAX_TEXT_CHARS));
        }
        if (name != null) {
            entry.put("name", name);
        }
        if (tooltip != null && !tooltip.isEmpty()) {
            entry.put("tooltip", truncate(tooltip, MAX_TEXT_CHARS));
        }
        if (icon != null) {
            entry.put("icon", icon);
        }
        entry.put("clickable", clickable);
        if (editable) {
            entry.put("editable", true);
        }
        if (checked != null) {
            entry.put("checked", checked);
        }
        if (disabled) {
            entry.put("disabled", true);
        }
        if (inDialog) {
            entry.put("inDialog", true);
        }
        Map<String, Object> bounds = new LinkedHashMap<>();
        bounds.put("x", round1(minX));
        bounds.put("y", round1(minY));
        bounds.put("w", round1(width));
        bounds.put("h", round1(height));
        entry.put("bounds", bounds);

        Map<String, Object> center = new LinkedHashMap<>();
        center.put("x", round1(minX + width * 0.5f));
        center.put("y", round1(minY + height * 0.5f));
        entry.put("center", center);
        return entry;
    }

    private static List<Map<String, Object>> collectWorldText(String coordMode, float screenW, float screenH,
            String lowerQuery, int cap) {
        List<Map<String, Object>> items = new ArrayList<>();
        if (Vars.state == null || !Vars.state.isGame() || Core.camera == null) {
            return items;
        }
        float maxW = UiCoordMapper.MODE_SCENE.equalsIgnoreCase(coordMode) ? UiCoordMapper.stageWidth() : screenW;
        float maxH = UiCoordMapper.MODE_SCENE.equalsIgnoreCase(coordMode) ? UiCoordMapper.stageHeight() : screenH;
        Vec2 scratch = new Vec2();

        if (Groups.player != null) {
            for (Player player : Groups.player) {
                if (items.size() >= cap) {
                    return items;
                }
                if (player == null || player.name == null || player.name.isEmpty()) {
                    continue;
                }
                addWorldEntry(items, "player", player.name, player.x, player.y + 12f, coordMode, maxW, maxH,
                        lowerQuery, scratch);
            }
        }

        if (Vars.world != null) {
            float halfW = Core.camera.width * 0.5f;
            float halfH = Core.camera.height * 0.5f;
            int tileSize = Vars.tilesize > 0 ? Vars.tilesize : 8;
            int minX = Math.max(0, (int) Math.floor((Core.camera.position.x - halfW) / tileSize) - 1);
            int minY = Math.max(0, (int) Math.floor((Core.camera.position.y - halfH) / tileSize) - 1);
            int maxX = Math.min(Vars.world.width() - 1, (int) Math.ceil((Core.camera.position.x + halfW) / tileSize) + 1);
            int maxY = Math.min(Vars.world.height() - 1, (int) Math.ceil((Core.camera.position.y + halfH) / tileSize) + 1);
            if (maxX - minX > 160) {
                int midX = (minX + maxX) / 2;
                minX = Math.max(0, midX - 80);
                maxX = Math.min(Vars.world.width() - 1, midX + 80);
            }
            if (maxY - minY > 160) {
                int midY = (minY + maxY) / 2;
                minY = Math.max(0, midY - 80);
                maxY = Math.min(Vars.world.height() - 1, midY + 80);
            }
            for (int ty = minY; ty <= maxY && items.size() < cap; ty++) {
                for (int tx = minX; tx <= maxX && items.size() < cap; tx++) {
                    Tile tile = Vars.world.tile(tx, ty);
                    if (tile == null || !(tile.build instanceof MessageBuild)) {
                        continue;
                    }
                    MessageBuild msg = (MessageBuild) tile.build;
                    String text = msg.message != null ? msg.message.toString().trim() : "";
                    if (!text.isEmpty()) {
                        addWorldEntry(items, "message", text, msg.x, msg.y, coordMode, maxW, maxH, lowerQuery, scratch);
                    }
                }
            }
        }

        if (Groups.draw != null) {
            for (Drawc entity : Groups.draw) {
                if (items.size() >= cap) {
                    return items;
                }
                if (!(entity instanceof WorldLabel)) {
                    continue;
                }
                WorldLabel label = (WorldLabel) entity;
                if (label.text != null && !label.text.trim().isEmpty()) {
                    addWorldEntry(items, "worldLabel", label.text.trim(), label.x, label.y, coordMode, maxW, maxH,
                            lowerQuery, scratch);
                }
            }
        }

        if (Vars.state.markers != null) {
            for (ObjectiveMarker marker : Vars.state.markers) {
                if (items.size() >= cap) {
                    return items;
                }
                if (marker instanceof TextMarker) {
                    TextMarker textMarker = (TextMarker) marker;
                    if (textMarker.text != null && !textMarker.text.trim().isEmpty()) {
                        addWorldEntry(items, "marker", textMarker.text.trim(), textMarker.pos.x, textMarker.pos.y,
                                coordMode, maxW, maxH, lowerQuery, scratch);
                    }
                } else if (marker instanceof ShapeTextMarker) {
                    ShapeTextMarker shapeMarker = (ShapeTextMarker) marker;
                    if (shapeMarker.text != null && !shapeMarker.text.trim().isEmpty()) {
                        addWorldEntry(items, "marker", shapeMarker.text.trim(), shapeMarker.pos.x, shapeMarker.pos.y,
                                coordMode, maxW, maxH, lowerQuery, scratch);
                    }
                }
            }
        }
        return items;
    }

    private static void addWorldEntry(List<Map<String, Object>> items, String source, String text, float worldX,
            float worldY, String coordMode, float maxW, float maxH, String lowerQuery, Vec2 scratch) {
        if (!lowerQuery.isEmpty() && !text.toLowerCase(Locale.ROOT).contains(lowerQuery)) {
            return;
        }
        UiCoordMapper.worldToOutput(worldX, worldY, coordMode, scratch);
        if (scratch.x < 0f || scratch.y < 0f || scratch.x > maxW || scratch.y > maxH) {
            return;
        }
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("kind", "world");
        entry.put("source", source);
        entry.put("text", truncate(text, MAX_TEXT_CHARS));
        entry.put("x", round1(scratch.x));
        entry.put("y", round1(scratch.y));
        entry.put("worldX", round1(worldX));
        entry.put("worldY", round1(worldY));
        items.add(entry);
    }

    public static Rect stageBounds(Element element) {
        Vec2 origin = element.localToStageCoordinates(new Vec2(0f, 0f));
        return new Rect(origin.x, origin.y, element.getWidth(), element.getHeight());
    }

    private static @Nullable Rect clipRect(Rect rect, Rect clip) {
        float minX = Math.max(rect.x, clip.x);
        float minY = Math.max(rect.y, clip.y);
        float maxX = Math.min(rect.x + rect.width, clip.x + clip.width);
        float maxY = Math.min(rect.y + rect.height, clip.y + clip.height);
        if (maxX <= minX || maxY <= minY) {
            return null;
        }
        return new Rect(minX, minY, maxX - minX, maxY - minY);
    }

    private static String roleOf(Element element) {
        if (element instanceof Dialog) {
            return "dialog";
        }
        if (element instanceof CheckBox) {
            return "checkbox";
        }
        if (element instanceof TextButton) {
            return "button";
        }
        if (element instanceof ImageButton) {
            return "button";
        }
        if (element instanceof Button) {
            return "button";
        }
        if (element instanceof Slider) {
            return "slider";
        }
        if (element instanceof TextField) {
            return "field";
        }
        if (element instanceof ScrollPane) {
            return "pane";
        }
        if (element instanceof Label) {
            return "label";
        }
        if (element instanceof Image) {
            return "image";
        }
        return "element";
    }

    private static boolean isClickable(Element element) {
        if (element.touchable == Touchable.disabled || isDisabled(element)) {
            return false;
        }
        return element instanceof Button || element instanceof TextField || element instanceof Slider;
    }

    private static @Nullable Boolean isChecked(Element element) {
        return element instanceof Button ? ((Button) element).isChecked() : null;
    }

    private static boolean isDisabled(Element element) {
        return element instanceof Disableable && ((Disableable) element).isDisabled();
    }

    private static @Nullable String extractOwnText(Element element) {
        return UiRefRegistry.extractText(element);
    }

    private static @Nullable String findButtonLabelText(Group group) {
        StringBuilder sb = new StringBuilder();
        collectChildText(group, sb, 0);
        String result = sb.toString().trim();
        return result.isEmpty() ? null : result;
    }

    private static void collectChildText(Group group, StringBuilder sb, int depth) {
        if (depth > 4 || sb.length() >= MAX_TEXT_CHARS) {
            return;
        }
        for (int i = 0; i < group.getChildren().size; i++) {
            Element child = group.getChildren().get(i);
            if (!child.visible) {
                continue;
            }
            if (child instanceof Label) {
                CharSequence text = ((Label) child).getText();
                if (text != null) {
                    String trimmed = text.toString().trim();
                    if (!trimmed.isEmpty()) {
                        if (sb.length() > 0) {
                            sb.append(' ');
                        }
                        sb.append(trimmed);
                    }
                }
            } else if (child instanceof Group) {
                collectChildText((Group) child, sb, depth + 1);
            }
        }
    }

    private static @Nullable String extractIconName(Element element) {
        Drawable drawable = null;
        if (element instanceof Image) {
            drawable = ((Image) element).getDrawable();
        } else if (element instanceof ImageButton) {
            Image image = ((ImageButton) element).getImage();
            drawable = image != null ? image.getDrawable() : null;
        }
        if (drawable instanceof TextureRegionDrawable) {
            TextureRegion region = ((TextureRegionDrawable) drawable).getRegion();
            if (region instanceof AtlasRegion) {
                return ((AtlasRegion) region).name;
            }
        }
        return null;
    }

    private static @Nullable String extractTooltipText(Element element) {
        for (int i = 0; i < element.getListeners().size; i++) {
            EventListener listener = element.getListeners().get(i);
            if (listener instanceof Tooltip) {
                Tooltip tip = (Tooltip) listener;
                if (tip.container != null) {
                    return findButtonLabelText(tip.container);
                }
            }
        }
        return null;
    }

    private static boolean containsLower(@Nullable String value, String lowerQuery) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(lowerQuery);
    }

    private static String truncate(String text, int maxChars) {
        return text.length() <= maxChars ? text : text.substring(0, maxChars - 3) + "...";
    }

    private static float round1(float value) {
        return Math.round(value * 10f) * 0.1f;
    }

    private static final class WalkState {
        final String lowerQuery;
        final boolean interactiveOnly;
        final int cap;
        final String coordMode;
        final List<Map<String, Object>> elements;
        final Map<String, Element> snapshotRefs;
        final Map<String, String> snapshotLabels;
        int refCounter;

        WalkState(String lowerQuery, boolean interactiveOnly, int cap, String coordMode,
                List<Map<String, Object>> elements, Map<String, Element> snapshotRefs,
                Map<String, String> snapshotLabels) {
            this.lowerQuery = lowerQuery;
            this.interactiveOnly = interactiveOnly;
            this.cap = cap;
            this.coordMode = coordMode;
            this.elements = elements;
            this.snapshotRefs = snapshotRefs;
            this.snapshotLabels = snapshotLabels;
        }
    }
}
