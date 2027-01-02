package mindustrytool.features.web;

import static org.junit.jupiter.api.Assertions.*;

import arc.scene.style.TextureRegionDrawable;
import mindustry.gen.Icon;
import mindustrytool.features.settings.FeatureSettingsView;
import mindustrytool.test.MindustryTestEnv;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class WebFeatureLocalToolTest extends MindustryTestEnv {

    @BeforeAll
    static void initIcons() {
        if (Icon.paste == null) {
            Icon.paste = new TextureRegionDrawable();
        }
        if (Icon.map == null) {
            Icon.map = new TextureRegionDrawable();
        }
    }

    @Test
    void defaultsIncludeLocalBulkImportCards() {
        WebFeature schematics = WebFeature.defaults.find(w -> "bulk-import-schematics".equals(w.getId()));
        WebFeature maps = WebFeature.defaults.find(w -> "bulk-import-maps".equals(w.getId()));

        assertNotNull(schematics);
        assertNotNull(maps);
        assertTrue(schematics.isLocalTool());
        assertTrue(maps.isLocalTool());
        assertNotNull(schematics.getAction());
        assertNotNull(maps.getAction());
    }

    @Test
    void standardWebFeaturesAreNotLocalTools() {
        WebFeature wiki = WebFeature.defaults.find(w -> "wiki".equals(w.getId()));

        assertNotNull(wiki);
        assertFalse(wiki.isLocalTool());
        assertNull(wiki.getAction());
    }

    @Test
    void matchesWebFilterFindsLocalTools() {
        WebFeature tool = new WebFeature(
                "bulk-import-test",
                "bulk-import.schematics.title",
                "bulk-import.schematics.description",
                "",
                Icon.paste,
                () -> {
                });

        assertTrue(FeatureSettingsView.matchesWebFilter(tool, ""));
        assertTrue(FeatureSettingsView.matchesWebFilter(tool, tool.getName().toLowerCase()));
        assertFalse(FeatureSettingsView.matchesWebFilter(tool, "nonexistent-xyz"));
    }
}
