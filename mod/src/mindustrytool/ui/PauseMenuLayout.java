package mindustrytool.ui;

import arc.Core;
import arc.Events;
import arc.graphics.Color;
import arc.graphics.g2d.Font;
import arc.graphics.g2d.GlyphLayout;
import arc.scene.Element;
import arc.scene.style.Drawable;
import arc.scene.ui.Label;
import arc.scene.ui.TextButton;
import arc.scene.ui.layout.Cell;
import arc.scene.ui.layout.Scl;
import arc.scene.ui.layout.Table;
import arc.struct.Seq;
import arc.util.Align;
import arc.util.Nullable;
import arc.util.Reflect;
import mindustry.Vars;
import mindustry.game.EventType.ResizeEvent;

public final class PauseMenuLayout {
    public static final float MOBILE_BUTTON_SIZE = 130f;
    public static final float MOBILE_BUTTON_PAD = 5f;
    static final float SLOT_EXTRA = MOBILE_BUTTON_PAD * 2f;
    static final float TITLE_RESERVE = 80f;
    static final float SIDE_RESERVE = 20f;
    static final float MIN_LABEL_SCALE = 0.75f;

    private static final GlyphLayout LAYOUT = new GlyphLayout();
    private static boolean resizeListenerRegistered;
    private static float lastMobileButtonSize = MOBILE_BUTTON_SIZE;

    private PauseMenuLayout() {
    }

    public static void registerResizeListener() {
        if (resizeListenerRegistered) {
            return;
        }
        resizeListenerRegistered = true;
        Events.on(ResizeEvent.class, event -> reflowIfShown());
    }

    public static void reflowIfShown() {
        if (!Vars.mobile || Vars.ui == null || Vars.ui.paused == null
                || !Vars.ui.paused.isShown() || Vars.ui.paused.cont == null) {
            return;
        }
        reflowMobile(Vars.ui.paused.cont, viewportWidth(), viewportHeight());
    }

    public static @Nullable TextButton addButton(
            Table root,
            String name,
            String label,
            Drawable icon,
            Runnable clicked) {
        if (root.find(name) != null) {
            return null;
        }

        // Arc's Table.getCells() is declared as Seq<Cell>, with a raw Cell argument
        // that cannot be recovered from that API.
        @SuppressWarnings("rawtypes")
        Seq<Cell> cells = root.getCells();
        if (cells.isEmpty()) {
            return null;
        }

        Cell<TextButton> addedCell;
        if (Vars.mobile) {
            addedCell = root.buttonRow(label, icon, clicked);
        } else {
            boolean hasColspan2 = cells.size >= 2
                    && Reflect.<Integer>get(cells.get(cells.size - 2), "colspan") == 2;
            float buttonWidth = Math.min(viewportWidth() * 0.9f, 450f);
            root.row();
            addedCell = hasColspan2
                    ? root.button(label, icon, clicked).colspan(2).width(buttonWidth)
                    : root.button(label, icon, clicked);
            root.row();
        }

        TextButton addedButton = addedCell != null ? addedCell.get() : null;
        if (addedButton != null) {
            addedButton.name = name;
        }

        if (cells.size >= 2) {
            cells.swap(cells.size - 1, cells.size - 2);
        }

        if (Vars.mobile) {
            reflowMobile(root, viewportWidth(), viewportHeight());
        }

        return addedButton;
    }

    public static void reflowMobile(Table root, float viewportWidth, float viewportHeight) {
        // Arc's Table.getCells() is declared as Seq<Cell>, with a raw Cell argument
        // that cannot be recovered from that API.
        @SuppressWarnings("rawtypes")
        Seq<Cell> cells = root.getCells();
        if (cells.isEmpty()) {
            return;
        }

        Seq<Element> elements = new Seq<>(cells.size);
        for (int i = 0; i < cells.size; i++) {
            Element element = cells.get(i).get();
            if (element != null) {
                elements.add(element);
            }
        }
        if (elements.isEmpty()) {
            return;
        }

        MobileGrid grid = computeMobileGrid(elements.size, viewportWidth, viewportHeight);
        lastMobileButtonSize = grid.buttonSize;

        root.clearChildren();
        root.defaults().size(grid.buttonSize).pad(MOBILE_BUTTON_PAD);

        for (int i = 0; i < elements.size; i++) {
            Element element = elements.get(i);
            root.add(element);
            if (element instanceof TextButton) {
                fitMobileButtonLabel((TextButton) element, grid.buttonSize);
            }
            if ((i + 1) % grid.cols == 0 && i < elements.size - 1) {
                root.row();
            }
        }

        root.invalidateHierarchy();
    }

    public static MobileGrid computeMobileGrid(int count, float viewportWidth, float viewportHeight) {
        if (count <= 0) {
            return new MobileGrid(1, MOBILE_BUTTON_SIZE);
        }

        float availW = Math.max(1f, viewportWidth - SIDE_RESERVE);
        float availH = Math.max(1f, viewportHeight - TITLE_RESERVE);
        if (count == 1) {
            float size = Math.min(MOBILE_BUTTON_SIZE, Math.max(1f, Math.min(availW, availH) - SLOT_EXTRA));
            return new MobileGrid(1, size);
        }

        boolean landscape = viewportWidth >= viewportHeight;
        int maxCols = Math.min(count, landscape ? Math.max(2, (count + 1) / 2) : 3);
        int bestCols = Math.min(2, maxCols);
        int bestEmpty = Integer.MAX_VALUE;
        float bestSize = -1f;

        for (int cols = 2; cols <= maxCols; cols++) {
            int rows = (count + cols - 1) / cols;
            float fitW = availW / cols - SLOT_EXTRA;
            float fitH = availH / rows - SLOT_EXTRA;
            float size = Math.min(MOBILE_BUTTON_SIZE, Math.max(1f, Math.min(fitW, fitH)));
            int empty = rows * cols - count;
            boolean betterSize = size > bestSize + 0.01f;
            boolean sameSize = Math.abs(size - bestSize) <= 0.01f;
            boolean betterEmpty = empty < bestEmpty;
            boolean sameEmpty = empty == bestEmpty;
            boolean betterOrientation = landscape ? cols > bestCols : cols < bestCols;

            if (betterSize || (sameSize && (betterEmpty || (sameEmpty && betterOrientation)))) {
                bestCols = cols;
                bestSize = size;
                bestEmpty = empty;
            }
        }

        return new MobileGrid(bestCols, bestSize);
    }

    public static void fitMobileButtonLabel(TextButton button) {
        fitMobileButtonLabel(button, lastMobileButtonSize);
    }

    static void fitMobileButtonLabel(TextButton button, float buttonSize) {
        Label label = button.getLabel();
        Cell<Label> labelCell = button.getLabelCell();
        if (label == null || labelCell == null || label.getStyle() == null || label.getStyle().font == null) {
            return;
        }

        Font font = label.getStyle().font;
        float padLeft = Reflect.<Float>get(labelCell, "padLeft");
        float padRight = Reflect.<Float>get(labelCell, "padRight");
        float innerWidth = Scl.scl(buttonSize) - button.getMarginLeft() - button.getMarginRight() - padLeft - padRight;
        float factor = computeLabelScale(font, label.getText(), innerWidth);
        label.setFontScale(font.getScaleX() * factor, font.getScaleY() * factor);
    }

    static float computeLabelScale(Font font, CharSequence text, float innerWidth) {
        if (innerWidth <= 0f || text == null || text.length() == 0) {
            return 1f;
        }

        float maxWordWidth = 0f;
        int start = -1;
        for (int i = 0; i <= text.length(); i++) {
            boolean end = i == text.length() || Character.isWhitespace(text.charAt(i));
            if (!end && start < 0) {
                start = i;
            } else if (end && start >= 0) {
                LAYOUT.setText(font, text, start, i, Color.white, 0f, Align.left, false, null);
                if (LAYOUT.width > maxWordWidth) {
                    maxWordWidth = LAYOUT.width;
                }
                start = -1;
            }
        }

        return maxWordWidth > innerWidth
                ? Math.max(MIN_LABEL_SCALE, (innerWidth * 0.96f) / maxWordWidth)
                : 1f;
    }

    private static float viewportWidth() {
        float scl = Scl.scl();
        return scl > 0f && Core.graphics != null ? Core.graphics.getWidth() / scl : MOBILE_BUTTON_SIZE * 4f;
    }

    private static float viewportHeight() {
        float scl = Scl.scl();
        return scl > 0f && Core.graphics != null ? Core.graphics.getHeight() / scl : MOBILE_BUTTON_SIZE * 4f;
    }

    public static final class MobileGrid {
        public final int cols;
        public final float buttonSize;

        public MobileGrid(int cols, float buttonSize) {
            this.cols = cols;
            this.buttonSize = buttonSize;
        }
    }
}
