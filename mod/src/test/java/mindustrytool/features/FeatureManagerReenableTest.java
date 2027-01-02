package mindustrytool.features;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import arc.Core;
import arc.scene.style.TextureRegionDrawable;
import arc.struct.Seq;
import mindustry.gen.Icon;
import mindustrytool.test.MindustryTestEnv;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class FeatureManagerReenableTest extends MindustryTestEnv {

    private static final String ENABLED_FEATURES_KEY = "mindustrytool.enabled-features";

    static class ToggleFeature extends Feature {
        ToggleFeature(String id, int order) {
            super(FeatureMetadata.builder()
                    .id(id)
                    .icon(Icon.book)
                    .order(order)
                    .build());
        }
    }

    @BeforeAll
    static void initCore() {
        Icon.book = new TextureRegionDrawable();
    }

    @BeforeEach
    void setUp() {
        Core.settings.remove(ENABLED_FEATURES_KEY);
        FeatureManager.init();
    }

    @AfterEach
    void tearDown() {
        Core.settings.remove(ENABLED_FEATURES_KEY);
        FeatureManager.init();
    }

    @Test
    void backupSignalStartsFalseWhenNoSavedFeatures() {
        assertFalse(FeatureManager.hasDisabledFeaturesBackup().get());
    }

    @Test
    void disableAllSavesEnabledFeaturesAndSetsBackupTrue() {
        Feature first = new ToggleFeature("reenable-a", 1);
        Feature second = new ToggleFeature("reenable-b", 2);
        FeatureManager.register(first, second);
        first.enable();
        second.disable();

        FeatureManager.disableAll();

        assertFalse(first.isEnabled());
        assertFalse(second.isEnabled());
        assertTrue(Core.settings.has(ENABLED_FEATURES_KEY));
        assertTrue(FeatureManager.hasDisabledFeaturesBackup().get());
    }

    @Test
    void disableAllWithNoEnabledFeaturesKeepsExistingBackup() {
        Feature first = new ToggleFeature("reenable-a", 1);
        FeatureManager.register(first);
        first.enable();

        FeatureManager.disableAll();
        FeatureManager.disableAll();

        assertTrue(FeatureManager.hasDisabledFeaturesBackup().get());
        FeatureManager.reenable();
        assertTrue(first.isEnabled());
    }

    @Test
    void reenableRestoresSavedFeaturesAndClearsBackup() {
        Feature first = new ToggleFeature("reenable-a", 1);
        Feature second = new ToggleFeature("reenable-b", 2);
        FeatureManager.register(first, second);
        first.enable();
        second.disable();

        FeatureManager.disableAll();
        assertTrue(FeatureManager.hasDisabledFeaturesBackup().get());

        FeatureManager.reenable();

        assertTrue(first.isEnabled());
        assertFalse(second.isEnabled());
        assertFalse(Core.settings.has(ENABLED_FEATURES_KEY));
        assertFalse(FeatureManager.hasDisabledFeaturesBackup().get());
    }

    @Test
    void initRestoresBackupSignalFromSettingsAndHandlesCorruptJson() {
        Core.settings.putJson(ENABLED_FEATURES_KEY, String.class, Seq.with("reenable-a"));
        FeatureManager.init();
        assertTrue(FeatureManager.hasDisabledFeaturesBackup().get());

        Core.settings.put(ENABLED_FEATURES_KEY, "{broken json");
        FeatureManager.init();
        assertFalse(FeatureManager.hasDisabledFeaturesBackup().get());

        Core.settings.remove(ENABLED_FEATURES_KEY);
        FeatureManager.init();
        assertFalse(FeatureManager.hasDisabledFeaturesBackup().get());
    }

    @Test
    void reenableClearsMissingFeatureIdsSoButtonDoesNotStick() {
        Core.settings.putJson(ENABLED_FEATURES_KEY, String.class, Seq.with("removed-feature"));
        FeatureManager.init();
        assertTrue(FeatureManager.hasDisabledFeaturesBackup().get());

        FeatureManager.reenable();

        assertFalse(Core.settings.has(ENABLED_FEATURES_KEY));
        assertFalse(FeatureManager.hasDisabledFeaturesBackup().get());
        assertEquals(0, FeatureManager.getEnableds().size);
    }
}
