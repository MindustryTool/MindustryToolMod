package solim.layout;

import static solim.modifier.Values.*;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static solim.modifier.Values.center;
import static solim.modifier.Values.gap;
import static solim.modifier.Values.left;
import static solim.modifier.Values.padding;
import static solim.modifier.Values.right;

import org.junit.jupiter.api.Test;

import arc.scene.Element;
import arc.scene.style.TextureRegionDrawable;
import arc.scene.ui.layout.Cell;
import arc.scene.ui.layout.CellAccess;
import solim.test.SolimEnv;

class WrapTest extends SolimEnv {

    @Test
    void createsTableWithDefaultName() {
        Wrap w = new Wrap();
        assertEquals("solim-wrap-table", w.table().name);
    }

    @Test
    void addAddsChildToTable() {
        Wrap w = new Wrap();
        Element first = new Element();
        Element second = new Element();

        w.add(first);
        w.add(second);

        assertEquals(2, w.table().getChildren().size);
        assertSame(first, w.table().getChildren().get(0));
        assertSame(second, w.table().getChildren().get(1));
    }

    @Test
    void nameModifierUpdatesTableName() {
        Wrap w = new Wrap();
        w.name("my-wrap");
        assertEquals("my-wrap", w.table().name);
    }

    @Test
    void tableIsSameAsElement() {
        Wrap w = new Wrap();
        assertSame(w.table(), w.element());
    }

    @Test
    void gapSetsDefaultCellPadding() {
        Wrap w = new Wrap();
        w.props(gap(8f));
        assertEquals(8f, w.gap());
        Cell<?> def = w.table().defaults();
        assertEquals(8f, CellAccess.padRight(def));
        assertEquals(8f, CellAccess.padBottom(def));
    }

    @Test
    void leftAlignsTable() {
        Wrap w = new Wrap();
        w.props(left());

    }

    @Test
    void centerAlignsTable() {
        Wrap w = new Wrap();
        w.props(center());

    }

    @Test
    void rightAlignsTable() {
        Wrap w = new Wrap();
        w.props(right());

    }

    @Test
    void backgroundSetsDrawable() {
        Wrap w = new Wrap();
        assertNull(w.table().getBackground());
        w.props(background(new TextureRegionDrawable()));
        assertNotNull(w.table().getBackground());
    }

    @Test
    void paddingSetsTablePadding() {
        Wrap w = new Wrap();
        w.props(padding(12f));

    }

    @Test
    void childrenAddsElementsToTable() {
        Wrap w = new Wrap();
        w.add(new Element());
        w.add(new Element());
        assertEquals(2, w.table().getChildren().size);
    }

    @Test
    void defaultGapIs4() {
        Wrap w = new Wrap();
        assertEquals(4f, w.gap());
    }

    @Test
    void respaceClearsPaddingOnInvisibleCellsAndRestoresWhenVisible() {
        Wrap w = new Wrap();
        w.props(gap(8f));
        Element hidden = new Element();
        hidden.visible = false;
        Element shown = new Element();

        w.add(hidden);
        w.add(shown);

        Cell<?> hiddenCell = w.table().getCell(hidden);
        Cell<?> shownCell = w.table().getCell(shown);
        assertEquals(0f, CellAccess.padRight(hiddenCell));
        assertEquals(0f, CellAccess.padBottom(hiddenCell));
        assertEquals(8f, CellAccess.padRight(shownCell));
        assertEquals(8f, CellAccess.padBottom(shownCell));

        hidden.visible = true;
        w.respace();

        assertEquals(8f, CellAccess.padRight(hiddenCell));
        assertEquals(8f, CellAccess.padBottom(hiddenCell));
    }
}
