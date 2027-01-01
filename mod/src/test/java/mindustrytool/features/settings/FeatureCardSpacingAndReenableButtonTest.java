package mindustrytool.features.settings;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static solim.UI.unit;

import arc.Core;
import arc.func.Prov;
import arc.graphics.Color;
import arc.graphics.g2d.Font;
import arc.graphics.g2d.TextureRegion;
import arc.mock.MockAudio;
import arc.mock.MockGraphics;
import arc.scene.Element;
import arc.scene.Group;
import arc.scene.Scene;
import arc.scene.style.Drawable;
import arc.scene.style.TextureRegionDrawable;
import arc.scene.ui.Button;
import arc.scene.ui.Button.ButtonStyle;
import arc.scene.ui.CheckBox.CheckBoxStyle;
import arc.scene.ui.Dialog.DialogStyle;
import arc.scene.ui.ImageButton.ImageButtonStyle;
import arc.scene.ui.Label;
import arc.scene.ui.Label.LabelStyle;
import arc.scene.ui.ScrollPane.ScrollPaneStyle;
import arc.scene.ui.TextButton.TextButtonStyle;
import arc.scene.ui.TextField.TextFieldStyle;
import arc.scene.ui.layout.Cell;
import arc.scene.ui.layout.Table;
import arc.struct.Seq;
import arc.util.I18NBundle;
import arc.util.Nullable;
import java.lang.reflect.Field;
import java.util.Collections;
import mindustry.Vars;
import mindustry.gen.Icon;
import mindustry.gen.Tex;
import mindustry.ui.Fonts;
import mindustry.ui.Styles;
import mindustrytool.features.Feature;
import mindustrytool.features.FeatureManager;
import mindustrytool.features.FeatureMetadata;
import mindustrytool.test.MindustryTestEnv;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import solim.core.Units;
import solim.overlay.SolimDialog;
import solim.reactive.Signal;

class FeatureCardSpacingAndReenableButtonTest extends MindustryTestEnv {

    private static final String ENABLED_FEATURES_KEY = "mindustrytool.enabled-features";
    private static Font testFont;
    private boolean prevMobile;

    static class CardTestFeature extends Feature {
        CardTestFeature(String id, int order) {
            this(id, order, false);
        }

        CardTestFeature(String id, int order, boolean ai) {
            super(FeatureMetadata.builder()
                    .id(id)
                    .icon(Icon.book)
                    .order(order)
                    .ai(ai)
                    .build());
        }

        @Override
        public @Nullable Prov<SolimDialog> getMainDialog() {
            return () -> null;
        }

        @Override
        public @Nullable Prov<SolimDialog> getSettingDialog() {
            return () -> null;
        }
    }

    private static TextureRegionDrawable dummyDrawable() {
        return new TextureRegionDrawable(new TextureRegion());
    }

    @BeforeAll
    static void initStatics() {
        if (Core.scene == null) {
            Core.scene = new Scene();
        }
        if (Core.bundle == null) {
            Core.bundle = I18NBundle.createEmptyBundle();
        }

        Icon.book = dummyDrawable();
        Icon.zoom = dummyDrawable();
        Icon.refresh = dummyDrawable();
        Icon.link = dummyDrawable();
        Icon.settings = dummyDrawable();
        Icon.star = dummyDrawable();
        Icon.left = dummyDrawable();
        Icon.right = dummyDrawable();
        Icon.info = dummyDrawable();
        Icon.none = dummyDrawable();
        Icon.exit = dummyDrawable();
        Icon.add = dummyDrawable();
        Icon.move = dummyDrawable();
        Icon.play = dummyDrawable();

        if (testFont == null) {
            Font.FontData fontData = new Font.FontData() {
                @Override
                public boolean hasGlyph(char ch) {
                    return true;
                }

                @Override
                public Font.Glyph getGlyph(char ch) {
                    Font.Glyph g = super.getGlyph(ch);
                    if (g == null) {
                        g = new Font.Glyph();
                        g.id = ch;
                        g.width = 8;
                        g.height = 12;
                        g.xadvance = 8;
                        setGlyph(ch, g);
                    }
                    return g;
                }
            };
            fontData.lineHeight = 18f;
            fontData.capHeight = 14f;
            fontData.ascent = 14f;
            fontData.descent = -4f;
            fontData.down = -18f;
            testFont = new Font(fontData, new TextureRegion(), false);
        }
        Fonts.def = testFont;
    }

    @BeforeEach
    void setUp() {
        prevMobile = Vars.mobile;
        Vars.mobile = false;

        if (Core.audio == null) {
            Core.audio = new MockAudio();
        }
        Core.graphics = new MockGraphics() {
            @Override
            public int getWidth() {
                return 1280;
            }

            @Override
            public int getHeight() {
                return 720;
            }
        };
        Units.update();

        Core.scene = new Scene();
        Core.scene.resize(1280, 720);

        Drawable empty = dummyDrawable();
        LabelStyle labelStyle = new LabelStyle(testFont, Color.white);
        Core.scene.addStyle(LabelStyle.class, labelStyle);

        TextFieldStyle textStyle = new TextFieldStyle();
        textStyle.font = testFont;
        textStyle.fontColor = Color.white;
        Core.scene.addStyle(TextFieldStyle.class, textStyle);

        ButtonStyle buttonStyle = new ButtonStyle();
        Core.scene.addStyle(ButtonStyle.class, buttonStyle);

        ImageButtonStyle imageButtonStyle = new ImageButtonStyle();
        Core.scene.addStyle(ImageButtonStyle.class, imageButtonStyle);

        TextButtonStyle textButtonStyle = new TextButtonStyle();
        textButtonStyle.font = testFont;
        Core.scene.addStyle(TextButtonStyle.class, textButtonStyle);

        ScrollPaneStyle scrollStyle = new ScrollPaneStyle();
        Core.scene.addStyle(ScrollPaneStyle.class, scrollStyle);

        CheckBoxStyle checkStyle = new CheckBoxStyle();
        checkStyle.font = testFont;
        checkStyle.fontColor = Color.white;
        checkStyle.checkboxOn = empty;
        checkStyle.checkboxOff = empty;
        Core.scene.addStyle(CheckBoxStyle.class, checkStyle);
        Styles.defaultCheck = checkStyle;

        DialogStyle dialogStyle = new DialogStyle();
        dialogStyle.stageBackground = empty;
        dialogStyle.titleFont = testFont;
        Core.scene.addStyle(DialogStyle.class, dialogStyle);

        Styles.defaultDialog = dialogStyle;
        Styles.defaultLabel = labelStyle;
        Styles.defaultb = buttonStyle;
        Styles.defaultt = textButtonStyle;
        Styles.defaulti = imageButtonStyle;
        Styles.cleart = textButtonStyle;
        Styles.clearNonei = imageButtonStyle;
        Styles.clearTogglei = imageButtonStyle;

        Tex.button = empty;
        Tex.clear = empty;
        Tex.whiteui = empty;

        Core.settings.remove(ENABLED_FEATURES_KEY);
        FeatureManager.init();
    }

    @AfterEach
    void tearDown() {
        Vars.mobile = prevMobile;
        Core.settings.remove(ENABLED_FEATURES_KEY);
        FeatureManager.init();
    }

    @Test
    void featureCardUsesUnit1GapBetweenButtonsAndUnit2OnOuterRows() {
        Feature feature = new CardTestFeature("spacing-feat", 1);
        FeatureManager.register(feature);
        FeatureCard card = new FeatureCard(feature, Signal.of(true));

        Element root = card.element();
        Seq<Table> rows = new Seq<>();
        collectByName(root, "solim-row-table", rows);

        Table topOuter = null;
        Table topButtons = null;
        Table bottomOuter = null;
        Table bottomButtons = null;

        for (Table table : rows) {
            int buttonCount = countDirectButtons(table);
            if (buttonCount == 4) {
                topButtons = table;
                topOuter = table.parent instanceof Table ? (Table) table.parent : null;
            } else if (buttonCount == 2) {
                bottomButtons = table;
                bottomOuter = table.parent instanceof Table ? (Table) table.parent : null;
            }
        }

        assertNotNull(topButtons);
        assertNotNull(topOuter);
        assertNotNull(bottomButtons);
        assertNotNull(bottomOuter);

        assertEquals(0f, readPad(topButtons.getCells().get(0), "padLeft"), 0.01f);
        for (int i = 1; i < 4; i++) {
            assertEquals(unit(1), readPad(topButtons.getCells().get(i), "padLeft"), 0.01f);
        }
        assertEquals(unit(2), readPad(topOuter.getCells().get(1), "padLeft"), 0.01f);

        assertEquals(0f, readPad(bottomButtons.getCells().get(0), "padLeft"), 0.01f);
        assertEquals(unit(1), readPad(bottomButtons.getCells().get(1), "padLeft"), 0.01f);
        assertEquals(unit(2), readPad(bottomOuter.getCells().get(1), "padLeft"), 0.01f);

        card.dispose();
    }

    @Test
    void reenableButtonHiddenUntilCrashBackupAndStopsUpdatingAfterDispose() {
        Feature feature = new CardTestFeature("crash-feat", 1);
        FeatureManager.register(feature);
        feature.enable();
        FeatureManager.init();

        FeatureSettingsView view = new FeatureSettingsView();
        Element root = view.element();
        flushEffects();

        String reenableLabel = Core.bundle.get("feature.button.re-enable");
        assertNull(findButtonWithText(root, reenableLabel));

        Table wrapTable = findFirstByName(root, "solim-wrap-table");
        assertNotNull(wrapTable);
        Cell<?> whenCell = wrapTable.getCells().get(0);
        assertEquals(0f, readPad(whenCell, "padRight"), 0.01f);
        assertEquals(0f, readPad(whenCell, "padBottom"), 0.01f);

        FeatureManager.disableAll();
        flushEffects();

        Button reenableButton = findButtonWithText(root, reenableLabel);
        assertNotNull(reenableButton);
        assertEquals(unit(2), readPad(whenCell, "padRight"), 0.01f);

        FeatureManager.reenable();
        flushEffects();

        assertTrue(feature.isEnabled());
        assertNull(findButtonWithText(root, reenableLabel));
        assertEquals(0f, readPad(whenCell, "padRight"), 0.01f);

        view.dispose();
        FeatureManager.disableAll();
        flushEffects();

        assertFalse(feature.isEnabled());
        assertNull(findButtonWithText(root, reenableLabel));
    }

    @Test
    void noAiHidesAiCardsInFavoritesAndStandardAndStopsUpdatingAfterDispose() {
        ModSettings.noAi.set(false);
        ModSettings.favoriteFeatures.set(Collections.singleton("ai-fav"));
        Feature aiFav = new CardTestFeature("ai-fav", 1, true);
        Feature normal = new CardTestFeature("normal-feat", 2, false);
        Feature aiStd = new CardTestFeature("ai-std", 3, true);
        FeatureManager.register(aiFav, normal, aiStd);
        FeatureManager.init();

        int baselineObservers = ModSettings.noAi.signal().observerCount();
        FeatureSettingsView view = new FeatureSettingsView();
        try {
            Element root = view.element();
            flushEffects();

            assertTrue(ModSettings.noAi.signal().observerCount() > baselineObservers);
            assertNotNull(findFirstByName(root, "FeatureCard-ai-fav"));
            assertNotNull(findFirstByName(root, "FeatureCard-normal-feat"));
            assertNotNull(findFirstByName(root, "FeatureCard-ai-std"));

            ModSettings.noAi.set(true);
            flushEffects();

            assertNull(findFirstByName(root, "FeatureCard-ai-fav"));
            assertNotNull(findFirstByName(root, "FeatureCard-normal-feat"));
            assertNull(findFirstByName(root, "FeatureCard-ai-std"));
            assertTrue(ModSettings.favoriteFeatures.get().contains("ai-fav"));

            ModSettings.noAi.set(false);
            flushEffects();

            assertNotNull(findFirstByName(root, "FeatureCard-ai-fav"));
            assertNotNull(findFirstByName(root, "FeatureCard-ai-std"));

            view.dispose();
            assertEquals(baselineObservers, ModSettings.noAi.signal().observerCount());
            ModSettings.noAi.set(true);
            flushEffects();
            ModSettings.noAi.set(false);
            flushEffects();

            assertNull(findFirstByName(root, "FeatureCard-ai-fav"));
            assertNull(findFirstByName(root, "FeatureCard-normal-feat"));
            assertNull(findFirstByName(root, "FeatureCard-ai-std"));
        } finally {
            ModSettings.noAi.set(false);
            ModSettings.favoriteFeatures.set(Collections.emptySet());
        }
    }

    private float readPad(Cell<?> cell, String fieldName) {
        try {
            Field field = Cell.class.getDeclaredField(fieldName);
            field.setAccessible(true);
            return field.getFloat(cell);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Unable to read Cell." + fieldName, e);
        }
    }

    private void collectByName(Element element, String targetName, Seq<Table> out) {
        if (element == null) {
            return;
        }
        if (targetName.equals(element.name) && element instanceof Table) {
            out.add((Table) element);
        }
        if (element instanceof Group) {
            for (Element child : ((Group) element).getChildren()) {
                collectByName(child, targetName, out);
            }
        }
    }

    private @Nullable Table findFirstByName(Element element, String targetName) {
        if (element == null) {
            return null;
        }
        if (targetName.equals(element.name) && element instanceof Table) {
            return (Table) element;
        }
        if (element instanceof Group) {
            for (Element child : ((Group) element).getChildren()) {
                Table found = findFirstByName(child, targetName);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private int countDirectButtons(Table table) {
        int count = 0;
        for (Element child : table.getChildren()) {
            if (child instanceof Button) {
                count++;
            }
        }
        return count;
    }

    private @Nullable Button findButtonWithText(Element element, String expectedText) {
        if (element == null) {
            return null;
        }
        if (element instanceof Button && containsLabelText(element, expectedText)) {
            return (Button) element;
        }
        if (element instanceof Group) {
            for (Element child : ((Group) element).getChildren()) {
                Button found = findButtonWithText(child, expectedText);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private boolean containsLabelText(Element element, String expectedText) {
        if (element instanceof Label) {
            return expectedText.equals(((Label) element).getText().toString());
        }
        if (element instanceof Group) {
            for (Element child : ((Group) element).getChildren()) {
                if (containsLabelText(child, expectedText)) {
                    return true;
                }
            }
        }
        return false;
    }
}
