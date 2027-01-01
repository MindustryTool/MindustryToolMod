package mindustrytool.features;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import arc.Core;
import arc.input.KeyBind;
import arc.input.KeyCode;
import arc.scene.style.TextureRegionDrawable;
import arc.struct.Seq;
import java.util.List;
import mindustry.gen.Icon;
import mindustrytool.features.agentapi.AgentApiFeature;
import mindustrytool.features.autoplay.AutoplayFeature;
import mindustrytool.features.displaygroup.DisplayGroupFeature;
import mindustrytool.features.quickaccess.QuickAccessFeature;
import mindustrytool.features.settings.ModSettings;
import mindustrytool.features.translation.TranslationFeature;
import mindustrytool.test.MindustryTestEnv;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import solim.reactive.Readable;

class NoAiFlagTest extends MindustryTestEnv {

    private static final String ENABLED_FEATURES_KEY = "mindustrytool.enabled-features";

    static class TestFeature extends Feature {
        boolean onEnableCalled;
        boolean onDisableCalled;

        TestFeature(String id, int order, boolean ai, boolean quickAccess, boolean displayGroup) {
            super(FeatureMetadata.builder()
                    .id(id)
                    .icon(Icon.book)
                    .order(order)
                    .enabledByDefault(false)
                    .quickAccess(quickAccess)
                    .displayGroup(displayGroup)
                    .ai(ai)
                    .build());
        }

        KeyBind addToggleBind(String name) {
            return bindToggle(name, KeyCode.unset);
        }

        @Override
        public void onEnable() {
            onEnableCalled = true;
        }

        @Override
        public void onDisable() {
            onDisableCalled = true;
        }
    }

    @BeforeAll
    static void initIcons() {
        Icon.book = new TextureRegionDrawable();
        Icon.eye = new TextureRegionDrawable();
        Icon.play = new TextureRegionDrawable();
        Icon.defense = new TextureRegionDrawable();
        Icon.units = new TextureRegionDrawable();
        Icon.crafting = new TextureRegionDrawable();
        Icon.chat = new TextureRegionDrawable();
    }

    @BeforeEach
    void setUp() {
        ModSettings.noAi.set(false);
        ModSettings.featureOrder.set(new Seq<>());
        Core.settings.remove(ENABLED_FEATURES_KEY);
    }

    @AfterEach
    void tearDown() {
        ModSettings.noAi.set(false);
        ModSettings.featureOrder.set(new Seq<>());
        Core.settings.remove(ENABLED_FEATURES_KEY);
    }

    @Test
    void metadataDefaultsToNotAiAndSetsAiTrue() {
        FeatureMetadata defaultMeta = FeatureMetadata.builder()
                .id("meta-default")
                .icon(Icon.book)
                .build();
        FeatureMetadata aiMeta = FeatureMetadata.builder()
                .id("meta-ai")
                .icon(Icon.book)
                .ai(true)
                .build();

        assertFalse(defaultMeta.isAi());
        assertTrue(aiMeta.isAi());
    }

    @Test
    void onlyAgentApiIsMarkedAsAiFeature() {
        AgentApiFeature agentApi = new AgentApiFeature();
        AutoplayFeature autoplay = new AutoplayFeature();
        TranslationFeature translation = new TranslationFeature();

        assertTrue(agentApi.getMetadata().isAi());
        assertFalse(autoplay.getMetadata().isAi());
        assertFalse(translation.getMetadata().isAi());
    }

    @Test
    void enablingNoAiImmediatelyDisablesActiveAiFeature() {
        TestFeature ai = new TestFeature("noai-active", 1, true, true, false);
        TestFeature normal = new TestFeature("normal-active", 2, false, true, false);
        FeatureManager.register(ai, normal);
        ai.enable();
        normal.enable();

        assertTrue(ai.isEnabled());
        assertTrue(normal.isEnabled());

        ModSettings.noAi.set(true);

        assertFalse(ai.isEnabled());
        assertTrue(ai.onDisableCalled);
        assertFalse(Core.settings.getBool(ai.getSettingKey(), true));
        assertTrue(normal.isEnabled());
    }

    @Test
    void enableAndSetEnabledAreBlockedWhileNoAiIsOn() {
        TestFeature ai = new TestFeature("noai-block", 1, true, false, false);
        TestFeature normal = new TestFeature("normal-allow", 2, false, false, false);
        FeatureManager.register(ai, normal);
        ModSettings.noAi.set(true);

        ai.enable();
        ai.setEnabled(true);
        normal.enable();

        assertFalse(ai.isEnabled());
        assertFalse(ai.onEnableCalled);
        assertFalse(Core.settings.getBool(ai.getSettingKey(), false));
        assertTrue(normal.isEnabled());
    }

    @Test
    void agentApiEnableIsBlockedWhileNoAiIsOn() {
        AgentApiFeature agentApi = new AgentApiFeature();
        FeatureManager.register(agentApi);
        ModSettings.noAi.set(true);

        agentApi.enable();
        agentApi.onEnable();

        assertFalse(agentApi.isEnabled());
        assertFalse(Core.settings.getBool(agentApi.getSettingKey(), false));
    }

    @Test
    void initDisablesPersistedAiFeatureAndSkipsOnEnableWhenNoAiIsOn() {
        TestFeature ai = new TestFeature("noai-init", 1, true, false, false);
        TestFeature normal = new TestFeature("normal-init", 2, false, false, false);
        Core.settings.put(ai.getSettingKey(), true);
        Core.settings.put(normal.getSettingKey(), true);
        ModSettings.noAi.set(true);
        FeatureManager.register(ai, normal);

        FeatureManager.init();

        assertFalse(ai.onEnableCalled);
        assertFalse(ai.isEnabled());
        assertFalse(Core.settings.getBool(ai.getSettingKey(), true));
        assertTrue(normal.onEnableCalled);
        assertTrue(normal.isEnabled());
    }

    @Test
    void reenableSkipsHiddenAiFeatures() {
        TestFeature ai = new TestFeature("noai-reenable", 1, true, false, false);
        TestFeature normal = new TestFeature("normal-reenable", 2, false, false, false);
        FeatureManager.register(ai, normal);
        ai.enable();
        normal.enable();

        FeatureManager.disableAll();
        ModSettings.noAi.set(true);

        FeatureManager.reenable();

        assertFalse(ai.isEnabled());
        assertTrue(normal.isEnabled());
    }

    @Test
    void featureOrderPreservesAiIdAndSkipsItWhenMovingAdjacent() {
        TestFeature a = new TestFeature("ord-a", 1, false, false, false);
        TestFeature ai = new TestFeature("ord-ai", 2, true, false, false);
        TestFeature b = new TestFeature("ord-b", 3, false, false, false);
        FeatureManager.register(a, ai, b);
        ModSettings.featureOrder.set(Seq.with("ord-a", "ord-ai", "ord-b"));
        FeatureManager.init();

        Readable<Boolean> canRightA = FeatureManager.canMoveRightSignal(a);
        Readable<Boolean> canLeftB = FeatureManager.canMoveLeftSignal(b);

        ModSettings.noAi.set(true);
        assertTrue(FeatureManager.canMoveRight(a));
        assertTrue(FeatureManager.canMoveLeft(b));
        assertTrue(canRightA.get());
        assertTrue(canLeftB.get());
        assertFalse(FeatureManager.canMoveLeft(ai));
        assertFalse(FeatureManager.canMoveRight(ai));

        assertTrue(FeatureManager.moveRight(a));
        assertEquals(Seq.with("ord-b", "ord-ai", "ord-a"), ModSettings.featureOrder.get());

        ModSettings.featureOrder.set(Seq.with("ord-ai", "ord-a", "ord-b"));
        FeatureManager.init();
        assertFalse(FeatureManager.canMoveLeft(a));
        assertFalse(FeatureManager.moveLeft(a));
        assertFalse(FeatureManager.canMoveLeftSignal(a).get());
    }

    @Test
    void keybindShouldTriggerBlocksHiddenAiFeature() {
        TestFeature ai = new TestFeature("noai-key", 1, true, false, false);
        ai.addToggleBind("test.noai.toggle");
        FeatureKeybind bind = ai.getKeybinds().first();

        assertTrue(FeatureKeybindManager.shouldTrigger(ai, bind, false, true));

        ModSettings.noAi.set(true);
        assertFalse(FeatureKeybindManager.shouldTrigger(ai, bind, false, true));

        ModSettings.noAi.set(false);
        assertTrue(FeatureKeybindManager.shouldTrigger(ai, bind, false, true));
    }

    @Test
    void quickAccessHidesAiPreservesOrderAndSkipsAiWhenMoving() {
        TestFeature a = new TestFeature("qa-a", 1, false, true, false);
        TestFeature ai = new TestFeature("qa-ai", 2, true, true, false);
        TestFeature b = new TestFeature("qa-b", 3, false, true, false);
        FeatureManager.register(a, ai, b);
        QuickAccessFeature qa = new QuickAccessFeature();
        qa.displayOrderConfig.set(Seq.with("qa-a", "qa-ai", "qa-b"));

        Readable<List<Feature>> orderedSignal = qa.orderedFeaturesSignal();
        assertEquals(3, orderedSignal.get().size());

        ModSettings.noAi.set(true);

        List<Feature> visibleWhenNoAi = orderedSignal.get();
        assertEquals(2, visibleWhenNoAi.size());
        assertEquals("qa-a", visibleWhenNoAi.get(0).getMetadata().getId());
        assertEquals("qa-b", visibleWhenNoAi.get(1).getMetadata().getId());
        assertEquals(Seq.with("qa-a", "qa-ai", "qa-b"), qa.getDisplayOrder());

        assertTrue(qa.canMoveDown("qa-a"));
        assertTrue(qa.canMoveDownSignal("qa-a").get());
        assertTrue(qa.moveDown("qa-a"));
        assertEquals(Seq.with("qa-b", "qa-ai", "qa-a"), qa.getDisplayOrder());

        qa.displayOrderConfig.set(Seq.with("qa-ai", "qa-a", "qa-b"));
        assertFalse(qa.canMoveUp("qa-a"));
        assertFalse(qa.moveUp("qa-a"));

        qa.showAllFeatures();
        assertFalse(qa.shownFeaturesConfig.get().contains("qa-ai"));
        assertTrue(qa.shownFeaturesConfig.get().contains("qa-a"));

        qa.hideAllFeatures();
        assertFalse(qa.hiddenFeaturesConfig.get().contains("qa-ai"));
        assertTrue(qa.hiddenFeaturesConfig.get().contains("qa-a"));

        ModSettings.noAi.set(false);
        assertEquals(3, orderedSignal.get().size());
    }

    @Test
    void displayGroupHidesAiWhilePreservingSavedOrder() {
        TestFeature a = new TestFeature("dg-a", 1, false, false, true);
        TestFeature ai = new TestFeature("dg-ai", 2, true, false, true);
        FeatureManager.register(a, ai);
        DisplayGroupFeature dg = new DisplayGroupFeature();
        dg.displayOrderConfig.set(Seq.with("dg-ai", "dg-a"));

        Readable<List<Feature>> orderedSignal = dg.orderedFeaturesSignal();
        assertEquals(2, orderedSignal.get().size());

        ModSettings.noAi.set(true);

        List<Feature> visible = dg.computeVisibleItems(dg.getDisplayOrder(), null, null);
        assertEquals(1, visible.size());
        assertEquals("dg-a", visible.get(0).getMetadata().getId());
        assertEquals(1, orderedSignal.get().size());
        assertEquals(Seq.with("dg-ai", "dg-a"), dg.getDisplayOrder());
    }
}
