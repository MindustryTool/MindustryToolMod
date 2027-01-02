package mindustrytool.features.agentapi.services;

import arc.Core;
import arc.input.KeyCode;
import arc.scene.Element;
import arc.scene.event.ChangeListener.ChangeEvent;
import arc.scene.event.InputEvent;
import arc.scene.event.InputEvent.InputEventType;
import arc.scene.ui.Dialog;
import arc.scene.ui.TextField;
import arc.util.Nullable;
import arc.util.pooling.Pools;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import mindustrytool.features.agentapi.server.AgentApiException;

public final class UiInputDispatcher {

    private final VirtualCursorOverlay cursor;
    private @Nullable Element lastHoverElement;

    public UiInputDispatcher(VirtualCursorOverlay cursor) {
        this.cursor = cursor;
    }

    public Map<String, Object> click(float stageX, float stageY, @Nullable Element explicitTarget,
            String buttonName, boolean doubleClick) {
        requireScene();
        KeyCode button = parseMouseButton(buttonName);
        Element target = explicitTarget != null ? explicitTarget : Core.scene.hit(stageX, stageY, true);
        int clicks = doubleClick ? 2 : 1;
        for (int i = 0; i < clicks; i++) {
            dispatchMove(stageX, stageY, target);
            if (target != null) {
                firePointer(target, InputEventType.touchDown, stageX, stageY, button);
                if (target instanceof TextField) {
                    Core.scene.setKeyboardFocus(target);
                }
                firePointer(target, InputEventType.touchUp, stageX, stageY, button);
            }
        }
        cursor.pulseClick(stageX, stageY);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("clicked", target != null);
        result.put("targetClass", target != null ? target.getClass().getSimpleName() : null);
        result.put("targetText", target != null ? UiRefRegistry.extractText(target) : null);
        result.put("button", buttonName);
        result.put("doubleClick", doubleClick);
        return result;
    }

    public Map<String, Object> move(float stageX, float stageY, @Nullable Element explicitTarget) {
        requireScene();
        Element target = explicitTarget != null ? explicitTarget : Core.scene.hit(stageX, stageY, true);
        dispatchMove(stageX, stageY, target);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("moved", true);
        result.put("targetClass", target != null ? target.getClass().getSimpleName() : null);
        return result;
    }

    public Map<String, Object> beginDrag(float stageX, float stageY, String buttonName) {
        requireScene();
        KeyCode button = parseMouseButton(buttonName);
        Element target = Core.scene.hit(stageX, stageY, true);
        dispatchMove(stageX, stageY, target);
        if (target != null) {
            firePointer(target, InputEventType.touchDown, stageX, stageY, button);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("started", target != null);
        result.put("targetClass", target != null ? target.getClass().getSimpleName() : null);
        return result;
    }

    public void dragStep(@Nullable Element target, float stageX, float stageY, String buttonName) {
        if (target == null) {
            return;
        }
        firePointer(target, InputEventType.touchDragged, stageX, stageY, parseMouseButton(buttonName));
    }

    public void endDrag(@Nullable Element target, float stageX, float stageY, String buttonName) {
        if (target == null) {
            return;
        }
        firePointer(target, InputEventType.touchUp, stageX, stageY, parseMouseButton(buttonName));
        cursor.pulseClick(stageX, stageY);
    }

    public Map<String, Object> scroll(float stageX, float stageY, @Nullable Element explicitTarget,
            float deltaX, float deltaY) {
        requireScene();
        Element target = explicitTarget != null ? explicitTarget : Core.scene.hit(stageX, stageY, true);
        if (target != null) {
            InputEvent event = Pools.obtain(InputEvent.class, InputEvent::new);
            try {
                event.type = InputEventType.scrolled;
                event.stageX = stageX;
                event.stageY = stageY;
                event.scrollAmountX = deltaX;
                event.scrollAmountY = deltaY;
                target.fire(event);
            } finally {
                Pools.free(event);
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("scrolled", target != null);
        result.put("deltaX", deltaX);
        result.put("deltaY", deltaY);
        result.put("targetClass", target != null ? target.getClass().getSimpleName() : null);
        return result;
    }

    public Map<String, Object> typeText(@Nullable Element explicitTarget, String value, boolean clearFirst,
            boolean submit) {
        requireScene();
        Element target = explicitTarget != null ? explicitTarget : Core.scene.getKeyboardFocus();
        if (target == null) {
            throw AgentApiException.conflict("no_focus",
                    "No text field is focused and no target element was provided", null);
        }
        Core.scene.setKeyboardFocus(target);
        if (target instanceof TextField) {
            TextField field = (TextField) target;
            if (clearFirst) {
                field.setText("");
            }
            String nextText = clearFirst ? value : field.getText() + value;
            field.setText(nextText);
            field.setCursorPosition(nextText.length());
            ChangeEvent change = Pools.obtain(ChangeEvent.class, ChangeEvent::new);
            try {
                field.fire(change);
            } finally {
                Pools.free(change);
            }
            if (submit) {
                fireKey(target, InputEventType.keyDown, KeyCode.enter);
                fireChar(target, '\n');
                fireKey(target, InputEventType.keyUp, KeyCode.enter);
            }
        } else {
            for (int i = 0; i < value.length(); i++) {
                fireChar(target, value.charAt(i));
            }
            if (submit) {
                fireKey(target, InputEventType.keyDown, KeyCode.enter);
                fireKey(target, InputEventType.keyUp, KeyCode.enter);
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("typed", true);
        result.put("length", value.length());
        result.put("targetClass", target.getClass().getSimpleName());
        result.put("value", target instanceof TextField ? ((TextField) target).getText() : value);
        return result;
    }

    public Map<String, Object> dispatchKey(String keyName, List<String> modifierNames, String action) {
        requireScene();
        KeyCode key = parseKeyCode(keyName);
        List<KeyCode> modifiers = new ArrayList<>();
        for (String mod : modifierNames) {
            modifiers.add(parseKeyCode(mod));
        }
        Element target = Core.scene.getKeyboardFocus() != null ? Core.scene.getKeyboardFocus() : Core.scene.root;
        String mode = action.toLowerCase(Locale.ROOT);
        if ("down".equals(mode)) {
            for (KeyCode mod : modifiers) {
                fireKey(target, InputEventType.keyDown, mod);
            }
            fireKey(target, InputEventType.keyDown, key);
        } else if ("up".equals(mode)) {
            fireKey(target, InputEventType.keyUp, key);
            for (int i = modifiers.size() - 1; i >= 0; i--) {
                fireKey(target, InputEventType.keyUp, modifiers.get(i));
            }
        } else {
            for (KeyCode mod : modifiers) {
                fireKey(target, InputEventType.keyDown, mod);
            }
            fireKey(target, InputEventType.keyDown, key);
            fireKey(target, InputEventType.keyUp, key);
            for (int i = modifiers.size() - 1; i >= 0; i--) {
                fireKey(target, InputEventType.keyUp, modifiers.get(i));
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("key", key.name());
        result.put("modifiers", modifierNames);
        result.put("action", mode);
        return result;
    }

    public Map<String, Object> back() {
        requireScene();
        Dialog topDialog = null;
        for (int i = Core.scene.root.getChildren().size - 1; i >= 0; i--) {
            Element child = Core.scene.root.getChildren().get(i);
            if (child.visible && child instanceof Dialog) {
                topDialog = (Dialog) child;
                break;
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        if (topDialog != null) {
            String className = topDialog.getClass().getSimpleName();
            topDialog.hide();
            result.put("closed", true);
            result.put("dialogClass", className);
            result.put("dispatchedEscape", false);
            return result;
        }
        Element target = Core.scene.getKeyboardFocus() != null ? Core.scene.getKeyboardFocus() : Core.scene.root;
        fireKey(target, InputEventType.keyDown, KeyCode.escape);
        fireKey(target, InputEventType.keyUp, KeyCode.escape);
        result.put("closed", false);
        result.put("dialogClass", null);
        result.put("dispatchedEscape", true);
        return result;
    }

    public void resetHover() {
        lastHoverElement = null;
    }

    private void dispatchMove(float stageX, float stageY, @Nullable Element target) {
        if (lastHoverElement != target) {
            if (lastHoverElement != null) {
                fireEnterExit(lastHoverElement, InputEventType.exit, stageX, stageY, target);
            }
            if (target != null) {
                fireEnterExit(target, InputEventType.enter, stageX, stageY, lastHoverElement);
            }
            lastHoverElement = target;
        }
        if (target != null) {
            firePointer(target, InputEventType.mouseMoved, stageX, stageY, null);
        }
    }

    private static void fireEnterExit(Element element, InputEventType type, float stageX, float stageY,
            @Nullable Element related) {
        InputEvent event = Pools.obtain(InputEvent.class, InputEvent::new);
        try {
            event.type = type;
            event.stageX = stageX;
            event.stageY = stageY;
            event.pointer = -1;
            event.relatedActor = related;
            element.fire(event);
        } finally {
            Pools.free(event);
        }
    }

    private static void firePointer(Element element, InputEventType type, float stageX, float stageY,
            @Nullable KeyCode button) {
        InputEvent event = Pools.obtain(InputEvent.class, InputEvent::new);
        try {
            event.type = type;
            event.stageX = stageX;
            event.stageY = stageY;
            event.pointer = 0;
            event.keyCode = button != null ? button : KeyCode.mouseLeft;
            element.fire(event);
        } finally {
            Pools.free(event);
        }
    }

    private static void fireKey(Element element, InputEventType type, KeyCode keyCode) {
        InputEvent event = Pools.obtain(InputEvent.class, InputEvent::new);
        try {
            event.type = type;
            event.keyCode = keyCode;
            element.fire(event);
        } finally {
            Pools.free(event);
        }
    }

    private static void fireChar(Element element, char ch) {
        InputEvent event = Pools.obtain(InputEvent.class, InputEvent::new);
        try {
            event.type = InputEventType.keyTyped;
            event.character = ch;
            element.fire(event);
        } finally {
            Pools.free(event);
        }
    }

    private static void requireScene() {
        if (Core.scene == null || Core.scene.root == null) {
            throw AgentApiException.unavailable("UI scene is not available");
        }
    }

    public static KeyCode parseMouseButton(@Nullable String raw) {
        if (raw == null || raw.trim().isEmpty() || "left".equalsIgnoreCase(raw.trim())) {
            return KeyCode.mouseLeft;
        }
        if ("right".equalsIgnoreCase(raw.trim())) {
            return KeyCode.mouseRight;
        }
        if ("middle".equalsIgnoreCase(raw.trim())) {
            return KeyCode.mouseMiddle;
        }
        throw AgentApiException.badRequest("Invalid mouse button: " + raw);
    }

    public static KeyCode parseKeyCode(String raw) {
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        if ("esc".equals(normalized) || "escape".equals(normalized)) {
            return KeyCode.escape;
        }
        if ("return".equals(normalized) || "enter".equals(normalized)) {
            return KeyCode.enter;
        }
        if ("ctrl".equals(normalized) || "control".equals(normalized)) {
            return KeyCode.controlLeft;
        }
        if ("shift".equals(normalized)) {
            return KeyCode.shiftLeft;
        }
        if ("alt".equals(normalized)) {
            return KeyCode.altLeft;
        }
        if ("back".equals(normalized) || "backspace".equals(normalized)) {
            return KeyCode.backspace;
        }
        if ("del".equals(normalized) || "delete".equals(normalized)) {
            return KeyCode.del;
        }
        for (KeyCode code : KeyCode.values()) {
            if (code.name().equalsIgnoreCase(normalized)) {
                return code;
            }
        }
        throw AgentApiException.badRequest("Unknown key code: " + raw);
    }
}
