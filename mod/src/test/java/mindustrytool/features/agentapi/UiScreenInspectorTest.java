package mindustrytool.features.agentapi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import arc.Core;
import arc.Input;
import arc.input.KeyCode;
import arc.mock.MockInput;
import arc.scene.Scene;
import arc.scene.ui.Button;
import arc.scene.ui.Button.ButtonStyle;
import arc.scene.ui.Dialog;
import arc.scene.ui.Dialog.DialogStyle;
import arc.scene.ui.Label;
import arc.scene.ui.Label.LabelStyle;
import arc.scene.ui.TextField;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import mindustrytool.features.agentapi.server.AgentApiException;
import mindustrytool.features.agentapi.services.UiCoordMapper;
import mindustrytool.features.agentapi.services.UiInputDispatcher;
import mindustrytool.features.agentapi.services.UiRefRegistry;
import mindustrytool.features.agentapi.services.UiScreenInspector;
import mindustrytool.features.agentapi.services.VirtualCursorOverlay;
import org.junit.jupiter.api.Test;
import solim.test.ArcTestEnv;

class UiScreenInspectorTest extends ArcTestEnv {

    @Test
    @SuppressWarnings("unchecked")
    void inspectorFiltersVisibleElementsAndCapturesButtonText() {
        Scene scene = newScene();
        scene.addStyle(ButtonStyle.class, new ButtonStyle());
        scene.resize(800, 600);

        Button play = new Button();
        play.name = "play";
        play.setBounds(100f, 200f, 160f, 48f);
        play.add(new Label("Play"));
        Core.scene.root.addChild(play);

        Button hidden = new Button();
        hidden.visible = false;
        hidden.setBounds(100f, 100f, 100f, 40f);
        hidden.add(new Label("Hidden"));
        Core.scene.root.addChild(hidden);

        Label info = new Label("Version 160");
        info.setBounds(10f, 10f, 120f, 24f);
        Core.scene.root.addChild(info);

        UiRefRegistry registry = new UiRefRegistry();
        UiScreenInspector inspector = new UiScreenInspector(registry);

        Map<String, Object> all = inspector.inspect(null, false, 100, UiCoordMapper.MODE_SCENE, false);
        List<Map<String, Object>> elements = (List<Map<String, Object>>) all.get("elements");
        assertEquals(2, elements.size());

        Map<String, Object> interactive = inspector.inspect(null, true, 100, UiCoordMapper.MODE_SCENE, false);
        List<Map<String, Object>> interactiveItems = (List<Map<String, Object>>) interactive.get("elements");
        assertEquals(1, interactiveItems.size());
        assertEquals("Play", interactiveItems.get(0).get("text"));
        assertEquals("button", interactiveItems.get(0).get("role"));

        Map<String, Object> queried = inspector.inspect("version", false, 100, UiCoordMapper.MODE_SCENE, false);
        List<Map<String, Object>> queriedItems = (List<Map<String, Object>>) queried.get("elements");
        assertEquals(1, queriedItems.size());
        assertEquals("Version 160", queriedItems.get(0).get("text"));
    }

    @Test
    void dispatcherSendsSyntheticClicksTypingKeysAndBack() {
        Scene scene = newScene();
        scene.addStyle(ButtonStyle.class, new ButtonStyle());
        DialogStyle dialogStyle = new DialogStyle();
        dialogStyle.titleFont = scene.getStyle(LabelStyle.class).font;
        scene.addStyle(DialogStyle.class, dialogStyle);
        scene.resize(800, 600);
        VirtualCursorOverlay cursor = new VirtualCursorOverlay(() -> true);
        UiInputDispatcher dispatcher = new UiInputDispatcher(cursor);

        AtomicInteger clicks = new AtomicInteger();
        Button btn = new Button();
        btn.setBounds(50f, 50f, 100f, 40f);
        btn.clicked(clicks::incrementAndGet);
        Core.scene.root.addChild(btn);

        Map<String, Object> clickResult = dispatcher.click(80f, 70f, btn, "left", true);
        assertTrue(Boolean.TRUE.equals(clickResult.get("clicked")));
        assertEquals(2, clicks.get());

        TextField field = new TextField("old");
        field.setBounds(200f, 200f, 200f, 36f);
        Core.scene.root.addChild(field);
        Map<String, Object> typed = dispatcher.typeText(field, "hello", true, false);
        assertEquals("hello", typed.get("value"));
        assertEquals("hello", field.getText());

        Input prevInput = Core.input;
        Core.input = new MockInput();
        try {
            Map<String, Object> keyResult = dispatcher.dispatchKey("esc", Arrays.asList("ctrl"), "tap");
            assertEquals("escape", keyResult.get("key"));
            assertEquals(KeyCode.escape, UiInputDispatcher.parseKeyCode("ESCAPE"));
            assertEquals(KeyCode.mouseRight, UiInputDispatcher.parseMouseButton("right"));
            assertThrows(AgentApiException.class, () -> UiInputDispatcher.parseKeyCode("nonexistent_key_xyz"));

            Dialog dialog = new Dialog("Test");
            dialog.show(Core.scene);
            Map<String, Object> backClosed = dispatcher.back();
            assertTrue(Boolean.TRUE.equals(backClosed.get("closed")));
            for (int i = 0; i < 4; i++) {
                scene.act(0.25f);
            }
            assertFalse(dialog.isShown());
        } finally {
            Core.input = prevInput;
        }
    }
}
