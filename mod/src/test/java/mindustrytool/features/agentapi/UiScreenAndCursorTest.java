package mindustrytool.features.agentapi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import arc.Core;
import arc.math.geom.Vec2;
import arc.scene.Element;
import arc.scene.Scene;
import arc.scene.ui.Button;
import arc.scene.ui.Button.ButtonStyle;
import arc.scene.ui.Label;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import mindustrytool.features.agentapi.services.UiCoordMapper;
import mindustrytool.features.agentapi.services.UiRefRegistry;
import mindustrytool.features.agentapi.services.VirtualCursorOverlay;
import org.junit.jupiter.api.Test;
import solim.test.ArcTestEnv;

class UiScreenAndCursorTest extends ArcTestEnv {

    @Test
    void coordMapperConvertsScreenAndSceneDeterministically() {
        Scene scene = newScene();
        scene.resize(1280, 720);

        Vec2 stage = UiCoordMapper.toStage(100f, 50f, UiCoordMapper.MODE_SCREEN, new Vec2());
        Vec2 roundTrip = UiCoordMapper.toOutput(stage.x, stage.y, UiCoordMapper.MODE_SCREEN, new Vec2());
        assertEquals(100f, roundTrip.x, 1.0f);
        assertEquals(50f, roundTrip.y, 1.0f);

        Vec2 scenePass = UiCoordMapper.toStage(123f, 456f, UiCoordMapper.MODE_SCENE, new Vec2());
        assertEquals(123f, scenePass.x, 0.01f);
        assertEquals(456f, scenePass.y, 0.01f);
    }

    @Test
    void refRegistryBoundsSnapshotsAndResolvesSelectors() {
        UiRefRegistry registry = new UiRefRegistry();
        Map<String, Element> snapshot = new LinkedHashMap<>();
        Map<String, String> labels = new LinkedHashMap<>();
        for (int i = 0; i < UiRefRegistry.MAX_REFS + 50; i++) {
            Element el = new Element();
            el.name = "item-" + i;
            String ref = "e" + i;
            snapshot.put(ref, el);
            labels.put(ref, "Item " + i);
        }
        registry.replaceSnapshot(snapshot, labels);
        assertEquals(UiRefRegistry.MAX_REFS, registry.size());
        assertNotNull(registry.lookupRef("e0"));
        assertNull(registry.lookupRef("e" + (UiRefRegistry.MAX_REFS + 10)));
        assertEquals("Item 0", registry.labelForRef("e0"));

        Scene scene = newScene();
        scene.addStyle(ButtonStyle.class, new ButtonStyle());
        Button btn = new Button();
        btn.name = "playBtn";
        btn.add(new Label("Start Game"));
        btn.setSize(120f, 40f);
        Core.scene.root.addChild(btn);

        assertEquals(btn, registry.resolve(null, "playBtn", null));
        assertEquals(btn, registry.resolve(null, null, "start game"));
        assertEquals(btn, registry.resolve(null, null, "start"));

        registry.clear();
        assertEquals(0, registry.size());
    }

    @Test
    void virtualCursorGlidesPulsesAndFadesAfterTenSeconds() throws Exception {
        AtomicBoolean enabled = new AtomicBoolean(true);
        VirtualCursorOverlay cursor = new VirtualCursorOverlay(enabled::get);
        cursor.showAtImmediate(10f, 20f, "Click Play");
        assertEquals(1f, cursor.alpha(), 0.001f);
        assertEquals(10f, cursor.currentX(), 0.001f);

        cursor.tickForTest(9.9f);
        assertEquals(1f, cursor.alpha(), 0.001f);

        cursor.tickForTest(0.4f);
        assertTrue(cursor.alpha() < 1f && cursor.alpha() > 0f);

        cursor.tickForTest(0.5f);
        assertEquals(0f, cursor.alpha(), 0.001f);

        cursor.pulseClick(50f, 60f);
        assertEquals(0f, cursor.rippleElapsed(), 0.001f);
        cursor.tickForTest(VirtualCursorOverlay.RIPPLE_DURATION_SEC + 0.1f);
        assertEquals(VirtualCursorOverlay.RIPPLE_DURATION_SEC, cursor.rippleElapsed(), 0.001f);

        cursor.clear();
        assertEquals(0f, cursor.alpha(), 0.001f);
        assertFalse(cursor.isGliding());
    }
}
