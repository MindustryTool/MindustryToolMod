package mindustrytool.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import arc.Core;
import arc.Graphics;
import arc.graphics.Color;
import arc.graphics.g2d.Font;
import arc.graphics.g2d.TextureRegion;
import arc.mock.MockGraphics;
import arc.scene.Scene;
import arc.scene.style.BaseDrawable;
import arc.scene.style.Drawable;
import arc.scene.ui.Button.ButtonStyle;
import arc.scene.ui.Label.LabelStyle;
import arc.scene.ui.TextButton;
import arc.scene.ui.TextButton.TextButtonStyle;
import arc.scene.ui.layout.Cell;
import arc.scene.ui.layout.Scl;
import arc.scene.ui.layout.Table;
import arc.struct.Seq;
import arc.util.Reflect;
import mindustry.Vars;
import mindustrytool.test.MindustryTestEnv;
import mindustrytool.ui.PauseMenuLayout.MobileGrid;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class PauseMenuLayoutTest extends MindustryTestEnv {

    private boolean originalMobile;
    private Graphics originalGraphics;
    private Scene originalScene;
    private float originalScl;
    private Font testFont;

    @BeforeEach
    void captureEnv() {
        originalMobile = Vars.mobile;
        originalGraphics = Core.graphics;
        originalScene = Core.scene;
        originalScl = Scl.scl();
        Scl.setProduct(1f);
        testFont = createTestFont(14);
        Scene scene = new Scene();
        TextButtonStyle style = new TextButtonStyle();
        style.font = testFont;
        style.fontColor = Color.white;
        scene.addStyle(ButtonStyle.class, new ButtonStyle());
        scene.addStyle(LabelStyle.class, new LabelStyle(testFont, Color.white));
        scene.addStyle(TextButtonStyle.class, style);
        Core.scene = scene;
    }

    @AfterEach
    void restoreEnv() {
        Vars.mobile = originalMobile;
        Core.graphics = originalGraphics;
        Core.scene = originalScene;
        Scl.setProduct(originalScl);
    }

    @Test
    void mobileLandscapeGridFitsViewportWithoutOrphanRows() {
        MobileGrid eightOnWide = PauseMenuLayout.computeMobileGrid(8, 800f, 400f);
        assertEquals(4, eightOnWide.cols);
        assertEquals(PauseMenuLayout.MOBILE_BUTTON_SIZE, eightOnWide.buttonSize, 0.01f);

        MobileGrid eightOnCompact = PauseMenuLayout.computeMobileGrid(8, 640f, 360f);
        assertEquals(4, eightOnCompact.cols);
        assertEquals(PauseMenuLayout.MOBILE_BUTTON_SIZE, eightOnCompact.buttonSize, 0.01f);

        MobileGrid eightOnSmall = PauseMenuLayout.computeMobileGrid(8, 520f, 340f);
        assertEquals(4, eightOnSmall.cols);
        assertTrue(eightOnSmall.buttonSize < PauseMenuLayout.MOBILE_BUTTON_SIZE);
        assertTrue(4 * (eightOnSmall.buttonSize + PauseMenuLayout.SLOT_EXTRA) <= 520f);
        assertTrue(2 * (eightOnSmall.buttonSize + PauseMenuLayout.SLOT_EXTRA) <= 340f);

        MobileGrid seven = PauseMenuLayout.computeMobileGrid(7, 800f, 400f);
        assertEquals(4, seven.cols);
        assertEquals(PauseMenuLayout.MOBILE_BUTTON_SIZE, seven.buttonSize, 0.01f);

        MobileGrid six = PauseMenuLayout.computeMobileGrid(6, 800f, 400f);
        assertEquals(3, six.cols);
        assertEquals(PauseMenuLayout.MOBILE_BUTTON_SIZE, six.buttonSize, 0.01f);

        MobileGrid sixOnTablet = PauseMenuLayout.computeMobileGrid(6, 1024f, 768f);
        assertEquals(3, sixOnTablet.cols);
        assertEquals(PauseMenuLayout.MOBILE_BUTTON_SIZE, sixOnTablet.buttonSize, 0.01f);

        MobileGrid editorVanilla = PauseMenuLayout.computeMobileGrid(4, 800f, 400f);
        assertEquals(2, editorVanilla.cols);
        assertEquals(PauseMenuLayout.MOBILE_BUTTON_SIZE, editorVanilla.buttonSize, 0.01f);
    }

    @Test
    void mobilePortraitGridAvoidsOverflowAndBalancesRows() {
        MobileGrid eightStandard = PauseMenuLayout.computeMobileGrid(8, 380f, 780f);
        assertEquals(2, eightStandard.cols);
        assertEquals(PauseMenuLayout.MOBILE_BUTTON_SIZE, eightStandard.buttonSize, 0.01f);

        MobileGrid eightWide = PauseMenuLayout.computeMobileGrid(8, 440f, 880f);
        assertEquals(2, eightWide.cols);
        assertEquals(PauseMenuLayout.MOBILE_BUTTON_SIZE, eightWide.buttonSize, 0.01f);

        MobileGrid eightShort = PauseMenuLayout.computeMobileGrid(8, 440f, 600f);
        assertEquals(3, eightShort.cols);
        assertEquals(PauseMenuLayout.MOBILE_BUTTON_SIZE, eightShort.buttonSize, 0.01f);

        MobileGrid eightNarrow = PauseMenuLayout.computeMobileGrid(8, 320f, 640f);
        assertEquals(2, eightNarrow.cols);
        assertEquals(PauseMenuLayout.MOBILE_BUTTON_SIZE, eightNarrow.buttonSize, 0.01f);

        MobileGrid sixOnTablet = PauseMenuLayout.computeMobileGrid(6, 768f, 1024f);
        assertEquals(2, sixOnTablet.cols);
        assertEquals(PauseMenuLayout.MOBILE_BUTTON_SIZE, sixOnTablet.buttonSize, 0.01f);
    }

    @Test
    void mobileAddBothButtonsReflowsAcrossRotationsAndStaysIdempotent() {
        Vars.mobile = true;
        setViewport(800, 400);
        Table root = buildVanillaMobilePauseTable();

        assertNotNull(PauseMenuLayout.addButton(root, "mindustrytool-pause-button", "Mindustry Tool", testIcon(), () -> {
        }));
        assertNotNull(PauseMenuLayout.addButton(root, "pc-pause-button", "Host Room", testIcon(), () -> {
        }));
        assertNull(PauseMenuLayout.addButton(root, "mindustrytool-pause-button", "Mindustry Tool", testIcon(), () -> {
        }));
        assertNull(PauseMenuLayout.addButton(root, "pc-pause-button", "Host Room", testIcon(), () -> {
        }));

        // Arc's Table.getCells() is declared as Seq<Cell>, with a raw Cell argument
        // that cannot be recovered from that API.
        @SuppressWarnings("rawtypes")
        Seq<Cell> cells = root.getCells();
        assertEquals(8, cells.size);
        assertEquals("back", cells.get(0).get().name);
        assertEquals("mindustrytool-pause-button", cells.get(5).get().name);
        assertEquals("pc-pause-button", cells.get(6).get().name);
        assertEquals("quit", cells.get(7).get().name);

        root.pack();
        assertEquals(4 * (PauseMenuLayout.MOBILE_BUTTON_SIZE + PauseMenuLayout.SLOT_EXTRA), root.getPrefWidth(), 0.01f);
        assertEquals(2 * (PauseMenuLayout.MOBILE_BUTTON_SIZE + PauseMenuLayout.SLOT_EXTRA), root.getPrefHeight(), 0.01f);
        assertEndRows(cells, false, false, false, true, false, false, false, true);
        assertAllColspan(cells, 1);

        PauseMenuLayout.reflowMobile(root, 380f, 780f);
        root.pack();
        assertEquals(2 * (PauseMenuLayout.MOBILE_BUTTON_SIZE + PauseMenuLayout.SLOT_EXTRA), root.getPrefWidth(), 0.01f);
        assertEquals(4 * (PauseMenuLayout.MOBILE_BUTTON_SIZE + PauseMenuLayout.SLOT_EXTRA), root.getPrefHeight(), 0.01f);
        assertEndRows(cells, false, true, false, true, false, true, false, true);
        assertAllColspan(cells, 1);

        PauseMenuLayout.reflowMobile(root, 800f, 400f);
        root.pack();
        assertEquals(4 * (PauseMenuLayout.MOBILE_BUTTON_SIZE + PauseMenuLayout.SLOT_EXTRA), root.getPrefWidth(), 0.01f);
        assertEquals(2 * (PauseMenuLayout.MOBILE_BUTTON_SIZE + PauseMenuLayout.SLOT_EXTRA), root.getPrefHeight(), 0.01f);
        assertEndRows(cells, false, false, false, true, false, false, false, true);
        assertAllColspan(cells, 1);
    }

    @Test
    void mobileAddButtonsInReverseOrderStillProducesBalancedGridWithQuitLast() {
        Vars.mobile = true;
        setViewport(380, 780);
        Table root = buildVanillaMobilePauseTable();

        assertNotNull(PauseMenuLayout.addButton(root, "pc-pause-button", "Host Room", testIcon(), () -> {
        }));
        assertNotNull(PauseMenuLayout.addButton(root, "mindustrytool-pause-button", "Mindustry Tool", testIcon(), () -> {
        }));

        // Arc's Table.getCells() is declared as Seq<Cell>, with a raw Cell argument
        // that cannot be recovered from that API.
        @SuppressWarnings("rawtypes")
        Seq<Cell> cells = root.getCells();
        root.pack();
        assertEquals(2 * (PauseMenuLayout.MOBILE_BUTTON_SIZE + PauseMenuLayout.SLOT_EXTRA), root.getPrefWidth(), 0.01f);
        assertEquals(4 * (PauseMenuLayout.MOBILE_BUTTON_SIZE + PauseMenuLayout.SLOT_EXTRA), root.getPrefHeight(), 0.01f);
        assertEquals(8, cells.size);
        assertEquals("pc-pause-button", cells.get(5).get().name);
        assertEquals("mindustrytool-pause-button", cells.get(6).get().name);
        assertEquals("quit", cells.get(7).get().name);
        assertEndRows(cells, false, true, false, true, false, true, false, true);
    }

    @Test
    void desktopAddButtonsPreservesColspanAndKeepsQuitLast() {
        Vars.mobile = false;
        setViewport(1280, 720);
        Table root = new Table();
        root.defaults().width(220f).height(55f).pad(5f);
        root.button("Back", testIcon(), () -> {
        }).name("back");
        root.button("Settings", testIcon(), () -> {
        }).name("settings");
        root.row();
        root.button("Host", testIcon(), () -> {
        }).colspan(2).width(450f).name("host");
        root.row();
        root.button("Quit", testIcon(), () -> {
        }).colspan(2).width(230f).name("quit");

        assertNotNull(PauseMenuLayout.addButton(root, "mindustrytool-pause-button", "Mindustry Tool", testIcon(), () -> {
        }));
        assertNotNull(PauseMenuLayout.addButton(root, "pc-pause-button", "Host Room", testIcon(), () -> {
        }));

        // Arc's Table.getCells() is declared as Seq<Cell>, with a raw Cell argument
        // that cannot be recovered from that API.
        @SuppressWarnings("rawtypes")
        Seq<Cell> cells = root.getCells();
        root.pack();
        assertEquals(6, cells.size);
        assertEquals("mindustrytool-pause-button", cells.get(3).get().name);
        assertEquals("pc-pause-button", cells.get(4).get().name);
        assertEquals("quit", cells.get(5).get().name);
        assertEquals(2, Reflect.<Integer>get(cells.get(3), "colspan").intValue());
        assertEquals(2, Reflect.<Integer>get(cells.get(4), "colspan").intValue());
        assertTrue(cells.get(3).isEndRow());
        assertTrue(cells.get(4).isEndRow());
    }

    @Test
    void mobileReflowPreservesButtonUpdateAndDisabledBehavior() {
        Vars.mobile = true;
        setViewport(800, 400);
        Table root = buildVanillaMobilePauseTable();
        boolean[] updated = {false};

        TextButton added = PauseMenuLayout.addButton(root, "pc-pause-button", "Host Room", testIcon(), () -> {
        });
        assertNotNull(added);
        added.update(() -> updated[0] = true);
        added.setDisabled(() -> true);

        PauseMenuLayout.reflowMobile(root, 380f, 780f);
        root.pack();
        root.act(0f);

        assertTrue(updated[0]);
        assertTrue(added.isDisabled());
    }

    @Test
    void mobilePackAndLayoutSucceedAcrossButtonCountsAndIntermediatePack() {
        Vars.mobile = true;
        int[][] viewports = {
                {800, 400},
                {640, 360},
                {380, 780},
                {320, 640}
        };

        for (int[] vp : viewports) {
            setViewport(vp[0], vp[1]);
            Table editor = new Table();
            editor.defaults().size(130f).pad(5f);
            addMobileButton(editor, "back", "Back");
            addMobileButton(editor, "settings", "Settings");
            editor.row();
            addMobileButton(editor, "host", "Host Game");
            addMobileButton(editor, "quit", "Quit");

            PauseMenuLayout.addButton(editor, "mindustrytool-pause-button", "Mindustry Tool", testIcon(), () -> {
            });
            editor.pack();
            PauseMenuLayout.addButton(editor, "pc-pause-button", "Host Room", testIcon(), () -> {
            });
            editor.pack();

            Table campaign = buildVanillaMobilePauseTable();
            PauseMenuLayout.addButton(campaign, "mindustrytool-pause-button", "Mindustry Tool", testIcon(), () -> {
            });
            campaign.pack();
            PauseMenuLayout.addButton(campaign, "pc-pause-button", "Host Room", testIcon(), () -> {
            });
            campaign.pack();

            assertTrue(editor.getPrefWidth() <= vp[0]);
            assertTrue(editor.getPrefHeight() <= vp[1]);
            assertTrue(campaign.getPrefWidth() <= vp[0]);
            assertTrue(campaign.getPrefHeight() <= vp[1]);
        }
    }

    @Test
    void mobileLabelScaleShrinksLongSingleWordAndKeepsShortWordsFullSize() {
        float shortScale = PauseMenuLayout.computeLabelScale(testFont, "Host Room", 110f);
        assertEquals(1f, shortScale, 0.001f);

        float longScale = PauseMenuLayout.computeLabelScale(testFont, "Mindustry Tool", 110f);
        assertTrue(longScale < 1f);
        assertTrue(longScale >= PauseMenuLayout.MIN_LABEL_SCALE);
        assertTrue(9 * 14f * longScale <= 110f);

        float clampedScale = PauseMenuLayout.computeLabelScale(testFont, "Supercalifragilistic", 80f);
        assertEquals(PauseMenuLayout.MIN_LABEL_SCALE, clampedScale, 0.001f);
    }

    private Table buildVanillaMobilePauseTable() {
        Table root = new Table();
        root.defaults().size(130f).pad(5f);
        addMobileButton(root, "back", "Back");
        addMobileButton(root, "settings", "Settings");
        addMobileButton(root, "research", "Research");
        root.row();
        addMobileButton(root, "planetmap", "Planet Map");
        addMobileButton(root, "host", "Host Game");
        addMobileButton(root, "quit", "Quit");
        return root;
    }

    private void addMobileButton(Table root, String name, String label) {
        Cell<TextButton> cell = root.buttonRow(label, testIcon(), () -> {
        });
        cell.get().name = name;
    }

    private static Drawable testIcon() {
        return new BaseDrawable();
    }

    private static Font createTestFont(int glyphAdvance) {
        Font.FontData fontData = new Font.FontData() {
            @Override
            public boolean hasGlyph(char ch) {
                return true;
            }

            @Override
            public Font.Glyph getGlyph(char ch) {
                Font.Glyph glyph = super.getGlyph(ch);
                if (glyph == null) {
                    glyph = new Font.Glyph();
                    glyph.id = ch;
                    glyph.width = glyphAdvance;
                    glyph.height = 12;
                    glyph.xadvance = glyphAdvance;
                    setGlyph(ch, glyph);
                }
                return glyph;
            }
        };
        fontData.lineHeight = 16f;
        fontData.spaceXadvance = glyphAdvance;
        return new Font(fontData, new TextureRegion(), true);
    }

    // Arc's Table.getCells() is declared as Seq<Cell>, with a raw Cell argument
    // that cannot be recovered from that API.
    @SuppressWarnings("rawtypes")
    private static void assertEndRows(Seq<Cell> cells, boolean... expected) {
        assertEquals(expected.length, cells.size);
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i], cells.get(i).isEndRow(), "endRow mismatch at index " + i);
        }
    }

    // Arc's Table.getCells() is declared as Seq<Cell>, with a raw Cell argument
    // that cannot be recovered from that API.
    @SuppressWarnings("rawtypes")
    private static void assertAllColspan(Seq<Cell> cells, int expected) {
        for (int i = 0; i < cells.size; i++) {
            assertEquals(expected, Reflect.<Integer>get(cells.get(i), "colspan").intValue(),
                    "colspan mismatch at index " + i);
        }
    }

    private static void setViewport(int width, int height) {
        Core.graphics = new MockGraphics() {
            @Override
            public int getWidth() {
                return width;
            }

            @Override
            public int getHeight() {
                return height;
            }
        };
    }
}
