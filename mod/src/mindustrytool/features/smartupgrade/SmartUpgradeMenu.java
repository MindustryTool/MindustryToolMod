package mindustrytool.features.smartupgrade;

import arc.Core;
import arc.func.Cons;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Lines;
import arc.math.Mathf;
import arc.math.geom.Vec2;
import arc.scene.Element;
import arc.scene.event.Touchable;
import arc.scene.ui.layout.Table;
import arc.struct.Seq;
import arc.util.Align;
import arc.util.Nullable;
import arc.util.Scaling;
import mindustry.Vars;
import mindustry.gen.Icon;
import mindustry.graphics.Layer;
import mindustry.graphics.Pal;
import mindustry.ui.Styles;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustrytool.features.smartupgrade.UpgradeTopology.BlockGroup;

final class SmartUpgradeMenu {

    private static final int COLUMNS = 5;
    private static final float BUTTON_SIZE = 44f;
    private static final float ICON_SIZE = 32f;
    private static final float SCREEN_MARGIN = 8f;

    private @Nullable Table currentMenu;
    private @Nullable Tile selectedTile;

    boolean isOpen() {
        return currentMenu != null;
    }

    boolean isTouched() {
        if (currentMenu == null || Core.scene == null || Core.input == null) {
            return false;
        }
        Element hit = Core.scene.hit(Core.input.mouseX(), Core.input.mouseY(), true);
        return hit != null && (hit == currentMenu || hit.isDescendantOf(currentMenu));
    }

    void show(Tile tile, Seq<Block> candidates, Cons<Block> onSelect, Runnable onDelete) {
        if (tile == null || tile.build == null || UpgradeTopology.getGroup(tile.block()) == BlockGroup.NONE) {
            return;
        }
        close();

        selectedTile = tile;
        Table menu = new Table(Styles.black8);
        menu.visible(() -> Vars.ui != null && Vars.ui.hudfrag != null
                && Vars.ui.hudfrag.shown && Vars.state != null && Vars.state.isGame());
        menu.touchable = Touchable.enabled;
        menu.margin(4f);
        currentMenu = menu;

        int col = 0;
        for (Block targetBlock : candidates) {
            addCandidateButton(menu, targetBlock, () -> triggerAction(() -> onSelect.get(targetBlock)));
            col++;
            if (col % COLUMNS == 0 && col < candidates.size) {
                menu.row();
            }
        }

        if (col > 0 && col % COLUMNS == 0) {
            menu.row();
        }

        addDeleteButton(menu, () -> triggerAction(onDelete));
        menu.update(this::updatePosition);

        if (Vars.ui != null && Vars.ui.hudGroup != null) {
            Vars.ui.hudGroup.addChild(menu);
            menu.pack();
        }
    }

    void close() {
        if (currentMenu != null) {
            currentMenu.remove();
            currentMenu = null;
            selectedTile = null;
        }
    }

    void drawHighlight() {
        if (currentMenu == null || selectedTile == null || selectedTile.build == null || Core.camera == null) {
            return;
        }
        float previousZ = Draw.z();
        Draw.z(Layer.overlayUI);
        Lines.stroke(2f, Pal.accent);
        float size = selectedTile.block().size * Vars.tilesize;
        Lines.rect(selectedTile.build.x - size / 2f, selectedTile.build.y - size / 2f, size, size);
        Draw.reset();
        Draw.z(previousZ);
    }

    private void addCandidateButton(Table menu, Block targetBlock, Runnable action) {
        menu.button(button -> {
            if (targetBlock.uiIcon != null) {
                button.image(targetBlock.uiIcon).scaling(Scaling.fit).size(ICON_SIZE);
            } else if (targetBlock.fullIcon != null) {
                button.image(targetBlock.fullIcon).scaling(Scaling.fit).size(ICON_SIZE);
            }
        }, Styles.clearNonei, action).size(BUTTON_SIZE).pad(2f).tooltip(targetBlock.localizedName);
    }

    private void addDeleteButton(Table menu, Runnable action) {
        String deleteTooltip = Core.bundle.get("feature.smart-upgrade.delete", "Delete");
        menu.button(button -> {
            if (Icon.trash != null) {
                button.image(Icon.trash).size(ICON_SIZE).color(Pal.remove);
            }
        }, Styles.clearNonei, action).size(BUTTON_SIZE).pad(2f).tooltip(deleteTooltip);
    }

    private void triggerAction(Runnable action) {
        if (Vars.control != null && Vars.control.input != null) {
            Vars.control.input.isBuilding = false;
        }
        Core.app.post(action);
        close();
    }

    private void updatePosition() {
        if (selectedTile == null || selectedTile.build == null
                || Vars.player == null || selectedTile.team() != Vars.player.team()
                || UpgradeTopology.getGroup(selectedTile.block()) == BlockGroup.NONE
                || Core.camera == null || currentMenu == null) {
            close();
            return;
        }

        Vec2 pos = Core.camera.project(selectedTile.worldx(), selectedTile.worldy());
        float offset = selectedTile.block().size * Vars.tilesize * 1.5f;
        float x = pos.x;
        float y = pos.y + offset;

        if (Core.graphics != null) {
            float width = currentMenu.getWidth();
            float height = currentMenu.getHeight();
            x = Mathf.clamp(x, width / 2f + SCREEN_MARGIN, Core.graphics.getWidth() - width / 2f - SCREEN_MARGIN);
            y = Mathf.clamp(y, SCREEN_MARGIN, Core.graphics.getHeight() - height - SCREEN_MARGIN);
        }
        currentMenu.setPosition(x, y, Align.bottom | Align.center);
    }
}
