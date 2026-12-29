package mindustrytool.features.quickaccess;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import arc.Core;
import arc.scene.style.TextureRegionDrawable;
import arc.struct.Seq;
import mindustry.gen.Icon;
import mindustrytool.features.Feature;
import mindustrytool.features.FeatureManager;
import mindustrytool.features.FeatureMetadata;
import mindustrytool.test.MindustryTestEnv;

class QuickAccessVisibilityTest extends MindustryTestEnv {

    static class TestFeature extends Feature {
        TestFeature(String id, boolean quickAccessByDefault) {
            super(FeatureMetadata.builder()
                    .id(id)
                    .icon(Icon.book)
                    .quickAccessByDefault(quickAccessByDefault)
                    .build());
        }
    }

    @BeforeAll
    static void initCore() {
        Icon.book = new TextureRegionDrawable();
    }

    @Test
    void defaultVisibility_followsMetadata() {
        TestFeature onFeature = new TestFeature("feat-on", true);
        TestFeature offFeature = new TestFeature("feat-off", false);
        FeatureManager.register(onFeature, offFeature);

        QuickAccessFeature qa = new QuickAccessFeature();

        assertTrue(qa.isFeatureVisible("feat-on"));
        assertFalse(qa.isFeatureVisible("feat-off"));
    }

    @Test
    void toggleDefaultOnFeature_updatesHiddenConfig() {
        TestFeature onFeature = new TestFeature("feat-on", true);
        FeatureManager.register(onFeature);

        QuickAccessFeature qa = new QuickAccessFeature();
        assertTrue(qa.isFeatureVisible("feat-on"));

        qa.setFeatureVisible("feat-on", false);
        assertFalse(qa.isFeatureVisible("feat-on"));
        assertTrue(qa.hiddenFeaturesConfig.get().contains("feat-on"));
        assertFalse(qa.shownFeaturesConfig.get().contains("feat-on"));

        qa.setFeatureVisible("feat-on", true);
        assertTrue(qa.isFeatureVisible("feat-on"));
        assertFalse(qa.hiddenFeaturesConfig.get().contains("feat-on"));
    }

    @Test
    void toggleDefaultOffFeature_updatesShownConfig() {
        TestFeature offFeature = new TestFeature("feat-off", false);
        FeatureManager.register(offFeature);

        QuickAccessFeature qa = new QuickAccessFeature();
        assertFalse(qa.isFeatureVisible("feat-off"));

        qa.setFeatureVisible("feat-off", true);
        assertTrue(qa.isFeatureVisible("feat-off"));
        assertTrue(qa.shownFeaturesConfig.get().contains("feat-off"));
        assertFalse(qa.hiddenFeaturesConfig.get().contains("feat-off"));

        qa.setFeatureVisible("feat-off", false);
        assertFalse(qa.isFeatureVisible("feat-off"));
        assertFalse(qa.shownFeaturesConfig.get().contains("feat-off"));
    }

    @Test
    void existingHiddenSetting_overridesDefaultOn() {
        Core.settings.put("mindustrytool.features.quick-access.hidden", "feat-on");

        TestFeature onFeature = new TestFeature("feat-on", true);
        FeatureManager.register(onFeature);

        QuickAccessFeature qa = new QuickAccessFeature();
        assertFalse(qa.isFeatureVisible("feat-on"));
    }

    @Test
    void showAll_makesEveryCandidateVisible() {
        TestFeature onFeature = new TestFeature("feat-on", true);
        TestFeature offFeature = new TestFeature("feat-off", false);
        FeatureManager.register(onFeature, offFeature);

        QuickAccessFeature qa = new QuickAccessFeature();
        assertFalse(qa.isFeatureVisible("feat-off"));

        qa.showAllFeatures();

        assertTrue(qa.isFeatureVisible("feat-on"));
        assertTrue(qa.isFeatureVisible("feat-off"));
        assertTrue(qa.shownFeaturesConfig.get().contains("feat-on"));
        assertTrue(qa.shownFeaturesConfig.get().contains("feat-off"));
        assertTrue(qa.hiddenFeaturesConfig.get().isEmpty());
    }

    @Test
    void hideAll_hidesEverythingVisibleWithSnapshotIds() {
        TestFeature onFeature = new TestFeature("feat-on", true);
        TestFeature offFeature = new TestFeature("feat-off", false);
        FeatureManager.register(onFeature, offFeature);

        QuickAccessFeature qa = new QuickAccessFeature();
        qa.setFeatureVisible("feat-off", true);
        assertTrue(qa.isFeatureVisible("feat-off"));

        qa.hideAllFeatures();

        assertFalse(qa.isFeatureVisible("feat-on"));
        assertFalse(qa.isFeatureVisible("feat-off"));
        assertTrue(qa.hiddenFeaturesConfig.get().contains("feat-on"));
        assertTrue(qa.hiddenFeaturesConfig.get().contains("feat-off"));
        assertTrue(qa.shownFeaturesConfig.get().isEmpty());
    }

    @Test
    void hideAllSnapshot_futureDefaultOnFeatureStillAppears() {
        TestFeature onFeature = new TestFeature("feat-on", true);
        FeatureManager.register(onFeature);

        QuickAccessFeature qa = new QuickAccessFeature();
        qa.hideAllFeatures();
        assertFalse(qa.isFeatureVisible("feat-on"));

        TestFeature newFeature = new TestFeature("feat-new", true);
        FeatureManager.register(newFeature);

        assertTrue(qa.isFeatureVisible("feat-new"));
        assertFalse(qa.hiddenFeaturesConfig.get().contains("feat-new"));
    }

    @Test
    void resetVisibility_restoresMetadataDefaultsWithoutTouchingOrder() {
        TestFeature onFeature = new TestFeature("feat-on", true);
        TestFeature offFeature = new TestFeature("feat-off", false);
        FeatureManager.register(onFeature, offFeature);

        QuickAccessFeature qa = new QuickAccessFeature();
        qa.showAllFeatures();
        assertTrue(qa.isFeatureVisible("feat-off"));

        Seq<String> orderBefore = qa.getDisplayOrder();

        qa.resetVisibility();

        assertTrue(qa.isFeatureVisible("feat-on"));
        assertFalse(qa.isFeatureVisible("feat-off"));
        assertTrue(qa.hiddenFeaturesConfig.get().isEmpty());
        assertTrue(qa.shownFeaturesConfig.get().isEmpty());

        Seq<String> orderAfter = qa.getDisplayOrder();
        assertEquals(orderBefore.size, orderAfter.size);
        for (int i = 0; i < orderBefore.size; i++) {
            assertEquals(orderBefore.get(i), orderAfter.get(i));
        }
    }
}
