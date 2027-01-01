package mindustrytool.features.smartupgrade;

import arc.Core;
import arc.Events;
import arc.func.Prov;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Lines;
import arc.input.KeyCode;
import arc.math.Mathf;
import arc.math.geom.Point2;
import arc.math.geom.Vec2;
import arc.scene.Element;
import arc.scene.event.Touchable;
import arc.scene.ui.layout.Table;
import arc.struct.ObjectSet;
import arc.struct.Seq;
import arc.util.Align;
import arc.util.Nullable;
import arc.util.Scaling;
import mindustry.Vars;
import mindustry.core.GameState.State;
import mindustry.entities.units.BuildPlan;
import mindustry.game.EventType.StateChangeEvent;
import mindustry.game.EventType.TapEvent;
import mindustry.game.EventType.Trigger;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Icon;
import mindustry.graphics.Layer;
import mindustry.graphics.Pal;
import mindustry.input.DesktopInput;
import mindustry.input.InputHandler;
import mindustry.input.MobileInput;
import mindustry.input.PlaceMode;
import mindustry.ui.Styles;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.blocks.defense.Wall;
import mindustry.world.blocks.distribution.BufferedItemBridge;
import mindustry.world.blocks.distribution.Conveyor;
import mindustry.world.blocks.distribution.DirectionBridge;
import mindustry.world.blocks.distribution.DirectionBridge.DirectionBridgeBuild;
import mindustry.world.blocks.distribution.DirectionLiquidBridge;
import mindustry.world.blocks.distribution.Duct;
import mindustry.world.blocks.distribution.DuctBridge;
import mindustry.world.blocks.distribution.DuctRouter;
import mindustry.world.blocks.distribution.ItemBridge;
import mindustry.world.blocks.distribution.ItemBridge.ItemBridgeBuild;
import mindustry.world.blocks.distribution.Junction;
import mindustry.world.blocks.distribution.OverflowDuct;
import mindustry.world.blocks.distribution.OverflowGate;
import mindustry.world.blocks.distribution.Router;
import mindustry.world.blocks.distribution.Sorter;
import mindustry.world.blocks.distribution.StackConveyor;
import mindustry.world.blocks.liquid.Conduit;
import mindustry.world.blocks.liquid.LiquidBridge;
import mindustry.world.blocks.liquid.LiquidBridge.LiquidBridgeBuild;
import mindustry.world.blocks.liquid.LiquidJunction;
import mindustry.world.blocks.liquid.LiquidRouter;
import mindustry.world.blocks.production.BeamDrill;
import mindustry.world.blocks.production.Drill;
import mindustrytool.components.FileIcon;
import mindustrytool.features.Feature;
import mindustrytool.features.FeatureMetadata;
import mindustrytool.features.smartupgrade.BridgeUpgradePlanner.BridgeUpgradePlan;
import mindustrytool.features.smartupgrade.BridgeUpgradePlanner.BridgeUpgradeResult;
import solim.config.ConfigGroup;
import solim.config.ConfigValue;
import solim.overlay.SolimDialog;
import solim.reactive.Effect;
import solim.reactive.Readable;
import solim.reactive.Signal;

public class SmartUpgradeFeature extends Feature {

    public enum BlockGroup {
        CONVEYOR, CONDUIT, ITEM_BRIDGE, LIQUID_BRIDGE, WALL, DRILL, NONE
    }

    public static final String MODE_ONE_SHOT = "one-shot";
    public static final String MODE_PERSISTENT = "persistent";

    public final ConfigGroup config;
    public final ConfigValue<Integer> maxUpdatesConfig;
    public final ConfigValue<String> triggerModeConfig;
    public final ConfigValue<Boolean> onlySameTypeConfig;
    public final ConfigValue<Boolean> traverseBridgesConfig;

    private final Signal<Boolean> armed = Signal.of(false);
    private int cachedMaxUpdates = 500;
    private String cachedTriggerMode = MODE_ONE_SHOT;
    private boolean cachedOnlySameType = false;
    private boolean cachedTraverseBridges = true;

    private @Nullable SmartUpgradeSettingsDialog settingsDialog;
    private @Nullable Table currentMenu;
    private @Nullable Tile selectedTile;

    public SmartUpgradeFeature() {
        super(FeatureMetadata.builder()
                .id("smart-upgrade")
                .icon(FileIcon.of("chevrons-up.png"))
                .order(12)
                .enabledByDefault(false)
                .quickAccess(true)
                .build());

        config = configGroup();
        maxUpdatesConfig = config.intValue("max-updates", 500);
        triggerModeConfig = config.stringValue("trigger-mode", MODE_ONE_SHOT);
        onlySameTypeConfig = config.boolValue("only-same-type", false);
        traverseBridgesConfig = config.boolValue("traverse-bridges", true);

        Effect.of(maxUpdatesConfig.signal(), v -> cachedMaxUpdates = v != null ? v : 500);
        Effect.of(triggerModeConfig.signal(), v -> cachedTriggerMode = v != null ? v : MODE_ONE_SHOT);
        Effect.of(onlySameTypeConfig.signal(), v -> cachedOnlySameType = v != null ? v : false);
        Effect.of(traverseBridgesConfig.signal(), v -> cachedTraverseBridges = v != null ? v : true);

        syncConfigCache();

        bindToggle("smartupgradetoggle", KeyCode.unset);
        bindAction("smartupgradetrigger", KeyCode.u, this::triggerHoveredUpgrade);
        bindDialog("smartupgradesettings", KeyCode.unset, getSettingDialog(), false);

        Events.run(Trigger.update, this::update);
        Events.run(Trigger.draw, this::draw);

        Events.on(TapEvent.class, e -> {
            if (!isEnabled() || Vars.state == null || !Vars.state.isGame() || Vars.player == null) {
                return;
            }

            if (currentMenu != null) {
                if (isMenuTouched()) {
                    return;
                }
                closeMenu();
            }

            if (!isArmed()) {
                return;
            }

            if (Core.scene != null && Core.scene.hasMouse()) {
                disarm();
                return;
            }

            if (isPlacingInput()) {
                return;
            }

            if (e == null || e.tile == null || e.tile.build == null
                    || e.tile.team() != Vars.player.team()
                    || getGroup(e.tile.block()) == BlockGroup.NONE) {
                disarm();
                return;
            }

            showMenu(e.tile);
            if (isOneShot()) {
                disarm();
            }
        });

        Events.on(StateChangeEvent.class, e -> {
            if (e.to == State.menu) {
                closeMenu();
                disarm();
            }
        });
    }

    private void syncConfigCache() {
        Integer max = maxUpdatesConfig.get();
        cachedMaxUpdates = max != null ? max : 500;

        String mode = triggerModeConfig.get();
        cachedTriggerMode = mode != null ? mode : MODE_ONE_SHOT;

        Boolean sameType = onlySameTypeConfig.get();
        cachedOnlySameType = sameType != null ? sameType : false;

        Boolean bridges = traverseBridgesConfig.get();
        cachedTraverseBridges = bridges != null ? bridges : true;
    }

    public void resetToDefaults() {
        maxUpdatesConfig.reset();
        triggerModeConfig.reset();
        onlySameTypeConfig.reset();
        traverseBridgesConfig.reset();
        syncConfigCache();
    }

    @Override
    public void onDisable() {
        closeMenu();
        disarm();
    }

    public boolean isArmed() {
        return Boolean.TRUE.equals(armed.peek());
    }

    public void setArmed(boolean value) {
        if (value == isArmed()) {
            return;
        }
        armed.set(value);
        if (value) {
            showArmedToast();
        }
    }

    public void disarm() {
        setArmed(false);
    }

    public boolean isOneShot() {
        return !MODE_PERSISTENT.equals(cachedTriggerMode);
    }

    @Override
    public Readable<Boolean> quickAccessHighlight() {
        return armed;
    }

    private void showArmedToast() {
        if (Vars.ui != null && Vars.ui.hudfrag != null) {
            Vars.ui.hudfrag.showToast(Core.bundle.get("feature.smart-upgrade.armed",
                    "Smart Upgrade armed: tap a block to open the upgrade menu."));
        }
    }

    @Override
    public @Nullable Prov<SolimDialog> getSettingDialog() {
        return () -> {
            if (settingsDialog == null) {
                settingsDialog = new SmartUpgradeSettingsDialog(this);
            }
            return settingsDialog;
        };
    }

    @Override
    public void onQuickAccessClick() {
        if (!isEnabled()) {
            enable();
        }
        setArmed(!isArmed());
    }

    @Override
    public void onQuickAccessLongClick() {
        Prov<SolimDialog> provider = getSettingDialog();
        if (provider != null) {
            SolimDialog dialog = provider.get();
            if (dialog != null) {
                dialog.show();
            }
        }
    }

    public static BlockGroup getGroup(@Nullable Block block) {
        if (block == null) {
            return BlockGroup.NONE;
        }
        if (block instanceof LiquidBridge || block instanceof DirectionLiquidBridge) {
            return BlockGroup.LIQUID_BRIDGE;
        }
        if (block instanceof ItemBridge || block instanceof DuctBridge) {
            return BlockGroup.ITEM_BRIDGE;
        }
        if (block instanceof DirectionBridge) {
            return block.hasLiquids && !block.hasItems
                    ? BlockGroup.LIQUID_BRIDGE
                    : BlockGroup.ITEM_BRIDGE;
        }
        if (block instanceof Conveyor || block instanceof StackConveyor || block instanceof Duct) {
            return BlockGroup.CONVEYOR;
        }
        if (block instanceof Conduit) {
            return BlockGroup.CONDUIT;
        }
        if (block instanceof Wall) {
            return BlockGroup.WALL;
        }
        if (block instanceof Drill || block instanceof BeamDrill) {
            return BlockGroup.DRILL;
        }
        return BlockGroup.NONE;
    }

    public static boolean isUnlocked(@Nullable Block block) {
        if (block == null || !block.canBeBuilt()) {
            return false;
        }
        if (Vars.state == null || Vars.state.rules == null) {
            return true;
        }
        return block.unlockedNowHost()
                && block.placeablePlayer
                && block.environmentBuildable()
                && block.supportsEnv(Vars.state.rules.env);
    }

    public Seq<Block> getUpgradeCandidates(@Nullable Block currentBlock) {
        Seq<Block> candidates = new Seq<>();
        if (currentBlock == null) {
            return candidates;
        }
        BlockGroup group = getGroup(currentBlock);
        if (group == BlockGroup.NONE) {
            return candidates;
        }

        if (Vars.content == null || Vars.content.blocks() == null) {
            return candidates;
        }

        for (Block block : Vars.content.blocks()) {
            if (block != null
                    && getGroup(block) == group
                    && block != currentBlock
                    && block.size == currentBlock.size
                    && isUnlocked(block)) {
                candidates.add(block);
            }
        }
        return candidates;
    }

    public void triggerHoveredUpgrade() {
        if (!isEnabled() || Vars.state == null || !Vars.state.isGame()
                || Vars.world == null || Vars.player == null) {
            return;
        }

        Tile tile = Vars.world.tileWorld(Core.input.mouseWorldX(), Core.input.mouseWorldY());
        if (tile == null || tile.build == null || tile.team() != Vars.player.team()) {
            return;
        }

        if (getGroup(tile.block()) == BlockGroup.NONE) {
            return;
        }

        showMenu(tile);
    }

    public void showMenu(Tile tile) {
        if (tile == null || tile.build == null) {
            return;
        }
        if (getGroup(tile.block()) == BlockGroup.NONE) {
            return;
        }
        closeMenu();

        Seq<Block> candidates = getUpgradeCandidates(tile.block());

        selectedTile = tile;
        currentMenu = new Table(Styles.black8);
        currentMenu.visible(() -> Vars.ui != null && Vars.ui.hudfrag != null
                && Vars.ui.hudfrag.shown && Vars.state != null && Vars.state.isGame());
        currentMenu.touchable = Touchable.enabled;
        currentMenu.margin(4f);

        int col = 0;
        for (Block targetBlock : candidates) {
            currentMenu.button(b -> {
                if (targetBlock.uiIcon != null) {
                    b.image(targetBlock.uiIcon).scaling(Scaling.fit).size(32f);
                } else if (targetBlock.fullIcon != null) {
                    b.image(targetBlock.fullIcon).scaling(Scaling.fit).size(32f);
                }
            }, Styles.clearNonei, () -> {
                if (Vars.control != null && Vars.control.input != null) {
                    Vars.control.input.isBuilding = false;
                }
                Core.app.post(() -> {
                    BridgeUpgradeResult result = upgradeWithResult(tile, targetBlock);
                    showUpgradeToast(result, targetBlock);
                });
                closeMenu();
            }).size(44f).pad(2).tooltip(targetBlock.localizedName);

            col++;
            if (col % 5 == 0 && col < candidates.size) {
                currentMenu.row();
            }
        }

        if (col > 0 && col % 5 == 0) {
            currentMenu.row();
        }

        String deleteTooltip = Core.bundle.get("feature.smart-upgrade.delete", "Delete");
        currentMenu.button(b -> {
            if (Icon.trash != null) {
                b.image(Icon.trash).size(32f).color(Pal.remove);
            }
        }, Styles.clearNonei, () -> {
            if (Vars.control != null && Vars.control.input != null) {
                Vars.control.input.isBuilding = false;
            }
            Core.app.post(() -> {
                int count = deleteChain(tile);
                if (count > 0 && Vars.ui != null && Vars.ui.hudfrag != null) {
                    Vars.ui.hudfrag.showToast(Icon.trash, Core.bundle.format("feature.smart-upgrade.deleted",
                            count));
                }
            });
            closeMenu();
        }).size(44f).pad(2).tooltip(deleteTooltip);

        currentMenu.update(() -> {
            if (selectedTile == null || selectedTile.build == null
                    || Vars.player == null || selectedTile.team() != Vars.player.team()
                    || getGroup(selectedTile.block()) == BlockGroup.NONE
                    || Core.camera == null) {
                closeMenu();
                return;
            }

            Vec2 pos = Core.camera.project(selectedTile.worldx(), selectedTile.worldy());
            float offset = selectedTile.block().size * Vars.tilesize * 1.5f;
            float x = pos.x;
            float y = pos.y + offset;

            if (Core.graphics != null && currentMenu != null) {
                float w = currentMenu.getWidth();
                float h = currentMenu.getHeight();
                x = Mathf.clamp(x, w / 2f + 8f, Core.graphics.getWidth() - w / 2f - 8f);
                y = Mathf.clamp(y, 8f, Core.graphics.getHeight() - h - 8f);
            }
            currentMenu.setPosition(x, y, Align.bottom | Align.center);
        });

        if (Vars.ui != null && Vars.ui.hudGroup != null) {
            Vars.ui.hudGroup.addChild(currentMenu);
            currentMenu.pack();
        }
    }

    public void closeMenu() {
        if (currentMenu != null) {
            currentMenu.remove();
            currentMenu = null;
            selectedTile = null;
        }
    }

    private boolean isMenuTouched() {
        if (currentMenu == null || Core.scene == null || Core.input == null) {
            return false;
        }
        float mx = Core.input.mouseX();
        float my = Core.input.mouseY();
        Element hit = Core.scene.hit(mx, my, true);
        return hit != null && (hit == currentMenu || hit.isDescendantOf(currentMenu));
    }

    private boolean isPlacingInput() {
        if (Vars.control == null || Vars.control.input == null) {
            return false;
        }
        InputHandler input = Vars.control.input;
        if (input.isPlacing() || input.isUsingSchematic()) {
            return true;
        }
        if (input instanceof MobileInput) {
            MobileInput mobile = (MobileInput) input;
            return mobile.lineMode || mobile.selecting || mobile.schematicMode || mobile.mode != PlaceMode.none;
        }
        if (input instanceof DesktopInput) {
            DesktopInput desktop = (DesktopInput) input;
            return desktop.mode != PlaceMode.none;
        }
        return false;
    }

    private void update() {
        if (!isEnabled() || Vars.state == null || !Vars.state.isGame() || Vars.player == null) {
            closeMenu();
            disarm();
            return;
        }

        if (currentMenu != null && Core.input != null) {
            if (Core.input.keyTap(KeyCode.escape) || Core.input.keyTap(KeyCode.back)) {
                closeMenu();
                disarm();
                return;
            }
            if (Core.input.isTouched() && Core.input.justTouched() && !isMenuTouched()) {
                closeMenu();
            }
        }
    }

    private void draw() {
        if (!isEnabled() || currentMenu == null || selectedTile == null
                || selectedTile.build == null || Core.camera == null) {
            return;
        }

        float z = Draw.z();
        Draw.z(Layer.overlayUI);
        Lines.stroke(2f, Pal.accent);
        float size = selectedTile.block().size * Vars.tilesize;
        Lines.rect(selectedTile.build.x - size / 2f, selectedTile.build.y - size / 2f, size, size);
        Draw.reset();
        Draw.z(z);
    }

    private void showUpgradeToast(BridgeUpgradeResult result, Block targetBlock) {
        if (Vars.ui == null || Vars.ui.hudfrag == null) {
            return;
        }
        if (result.updatedCount > 0 && result.skippedSegments > 0) {
            Vars.ui.hudfrag.showToast(Icon.warning, Core.bundle.format(
                    "feature.smart-upgrade.upgraded-skipped",
                    result.updatedCount,
                    targetBlock.localizedName,
                    result.skippedSegments));
        } else if (result.updatedCount > 0) {
            Vars.ui.hudfrag.showToast(Icon.up, Core.bundle.format(
                    "feature.smart-upgrade.upgraded",
                    result.updatedCount,
                    targetBlock.localizedName));
        } else if (result.skippedSegments > 0) {
            Vars.ui.hudfrag.showToast(Icon.warning, Core.bundle.format(
                    "feature.smart-upgrade.bridge-skipped",
                    result.skippedSegments));
        }
    }

    public int upgradeChain(Tile startTile, Block targetBlock) {
        return upgradeWithResult(startTile, targetBlock).updatedCount;
    }

    public BridgeUpgradeResult upgradeWithResult(Tile startTile, Block targetBlock) {
        if (startTile == null || startTile.build == null || targetBlock == null) {
            return new BridgeUpgradeResult(0, 0, 0);
        }
        if (Vars.player == null || Vars.player.unit() == null) {
            if (Vars.ui != null && Vars.ui.hudfrag != null) {
                Vars.ui.hudfrag.showToast(Icon.warning, Core.bundle.get("feature.smart-upgrade.no-builder",
                        "No builder unit available."));
            }
            return new BridgeUpgradeResult(0, 0, 0);
        }

        Team team = Vars.player.team();
        BlockGroup group = getGroup(startTile.block());
        if (group == BlockGroup.NONE) {
            return new BridgeUpgradeResult(0, 0, 0);
        }

        Block startBlock = startTile.block();
        if (group == BlockGroup.ITEM_BRIDGE || group == BlockGroup.LIQUID_BRIDGE) {
            Seq<Building> bridges = collectConnectedBridges(startTile, group, team);
            BridgeUpgradePlan plan = BridgeUpgradePlanner.plan(
                    bridges,
                    startBlock,
                    targetBlock,
                    group,
                    team,
                    cachedOnlySameType,
                    cachedMaxUpdates);
            for (BuildPlan bp : plan.plans) {
                if (Vars.player.unit().plans != null) {
                    Vars.player.unit().plans.remove(p -> p != null && p.x == bp.x && p.y == bp.y);
                }
                Vars.player.unit().addBuild(bp);
            }
            return new BridgeUpgradeResult(plan.updatedCount, plan.removedCount, plan.skippedSegments);
        }

        int targetSize = targetBlock.size;

        ObjectSet<Tile> visited = new ObjectSet<>();
        Seq<Tile> queue = new Seq<>();

        queue.add(startTile);
        visited.add(startTile);

        int maxUpdates = cachedMaxUpdates;
        int updates = 0;

        while (!queue.isEmpty() && updates < maxUpdates) {
            Tile current = queue.pop();
            if (current == null || current.build == null || current.team() != team) {
                continue;
            }

            Block currentBlock = current.block();
            boolean shouldUpgrade = (cachedOnlySameType ? currentBlock == startBlock : getGroup(currentBlock) == group)
                    && currentBlock.size == targetSize
                    && currentBlock != targetBlock;

            if (shouldUpgrade) {
                BuildPlan plan = new BuildPlan(current.x, current.y, current.build.rotation,
                        targetBlock, current.build.config());
                if (plan.placeable(team)) {
                    if (Vars.player.unit().plans != null) {
                        Vars.player.unit().plans.remove(p -> p != null && p.x == plan.x && p.y == plan.y);
                    }
                    Vars.player.unit().addBuild(plan);
                    updates++;
                }
            }

            expandNeighbors(queue, visited, current.build, group, team);
        }

        return new BridgeUpgradeResult(updates, 0, 0);
    }

    Seq<Building> collectConnectedBridges(Tile startTile, BlockGroup group, Team team) {
        ObjectSet<Tile> visited = new ObjectSet<>();
        Seq<Tile> queue = new Seq<>();
        Seq<Building> bridges = new Seq<>();
        ObjectSet<Building> seenBridges = new ObjectSet<>();

        queue.add(startTile);
        visited.add(startTile);

        while (!queue.isEmpty()) {
            Tile current = queue.pop();
            if (current == null || current.build == null || current.team() != team) {
                continue;
            }
            Building build = current.build;
            if (getGroup(current.block()) == group && seenBridges.add(build)) {
                bridges.add(build);
            }
            expandNeighbors(queue, visited, build, group, team);
        }

        return bridges;
    }

    public boolean shouldDeleteBlock(Block startBlock, BlockGroup group, @Nullable Block currentBlock) {
        if (startBlock == null || group == null || group == BlockGroup.NONE || currentBlock == null) {
            return false;
        }
        if (cachedOnlySameType) {
            return currentBlock == startBlock;
        }
        if (getGroup(currentBlock) == group) {
            return true;
        }
        return cachedTraverseBridges
                && ((group == BlockGroup.CONVEYOR && isConveyorTraversable(currentBlock))
                        || (group == BlockGroup.CONDUIT && isConduitTraversable(currentBlock)));
    }

    public int deleteChain(Tile startTile) {
        if (startTile == null || startTile.build == null) {
            return 0;
        }
        if (Vars.player == null || Vars.player.unit() == null) {
            if (Vars.ui != null && Vars.ui.hudfrag != null) {
                Vars.ui.hudfrag.showToast(Icon.warning, Core.bundle.get("feature.smart-upgrade.no-builder",
                        "No builder unit available."));
            }
            return 0;
        }

        Team team = Vars.player.team();
        Block startBlock = startTile.block();
        BlockGroup group = getGroup(startBlock);
        if (group == BlockGroup.NONE) {
            return 0;
        }

        ObjectSet<Tile> visited = new ObjectSet<>();
        Seq<Tile> queue = new Seq<>();
        ObjectSet<Building> deleted = new ObjectSet<>();

        queue.add(startTile);
        visited.add(startTile);

        int maxUpdates = cachedMaxUpdates;
        int updates = 0;

        while (!queue.isEmpty() && updates < maxUpdates) {
            Tile current = queue.pop();
            if (current == null || current.build == null || current.team() != team) {
                continue;
            }

            Building build = current.build;
            if (shouldDeleteBlock(startBlock, group, current.block()) && !deleted.contains(build)) {
                deleted.add(build);
                int bx = build.tileX();
                int by = build.tileY();
                if (Vars.player.unit().plans != null) {
                    Vars.player.unit().plans.remove(p -> p != null && p.x == bx && p.y == by);
                }
                Vars.player.unit().addBuild(new BuildPlan(bx, by));
                updates++;
            }

            expandNeighbors(queue, visited, build, group, team);
        }

        return updates;
    }

    private void expandNeighbors(Seq<Tile> queue, ObjectSet<Tile> visited, Building build, BlockGroup group,
            Team team) {
        if (build == null) {
            return;
        }
        Block block = build.block;

        if (group == BlockGroup.CONVEYOR) {
            if (isDirectionalConveyor(block)) {
                expandDirectionalBelt(queue, visited, build, group, team);
            } else if (cachedTraverseBridges && build instanceof ItemBridgeBuild) {
                expandItemBridgeLinks(queue, visited, (ItemBridgeBuild) build, group, team, true);
            } else if (cachedTraverseBridges && (block instanceof ItemBridge || block instanceof BufferedItemBridge)) {
                expandConfiguredBridgeFallback(queue, visited, build, group, team);
            } else if (cachedTraverseBridges && build instanceof DirectionBridgeBuild) {
                expandDirectionBridgeLinks(queue, visited, (DirectionBridgeBuild) build, group, team, true);
            } else if (cachedTraverseBridges && isConveyorTraversable(block)) {
                expandAllAdjacent(queue, visited, build, group, team);
            }
        } else if (group == BlockGroup.CONDUIT) {
            if (block instanceof Conduit) {
                expandDirectionalBelt(queue, visited, build, group, team);
            } else if (cachedTraverseBridges && build instanceof LiquidBridgeBuild) {
                expandItemBridgeLinks(queue, visited, (LiquidBridgeBuild) build, group, team, true);
            } else if (cachedTraverseBridges && block instanceof LiquidBridge) {
                expandConfiguredBridgeFallback(queue, visited, build, group, team);
            } else if (cachedTraverseBridges && build instanceof DirectionBridgeBuild) {
                expandDirectionBridgeLinks(queue, visited, (DirectionBridgeBuild) build, group, team, true);
            } else if (cachedTraverseBridges && isConduitTraversable(block)) {
                expandAllAdjacent(queue, visited, build, group, team);
            }
        } else if (group == BlockGroup.ITEM_BRIDGE || group == BlockGroup.LIQUID_BRIDGE) {
            if (getGroup(block) == group) {
                if (build instanceof ItemBridgeBuild) {
                    expandItemBridgeLinks(queue, visited, (ItemBridgeBuild) build, group, team, false);
                } else if (build instanceof DirectionBridgeBuild) {
                    expandDirectionBridgeLinks(queue, visited, (DirectionBridgeBuild) build, group, team, false);
                } else if (block instanceof ItemBridge) {
                    expandConfiguredBridgeFallback(queue, visited, build, group, team);
                }
                expandBridgeAdjacent(queue, visited, build, group, team);
            } else if (cachedTraverseBridges && isDirectionalBelt(block)) {
                expandDirectionalBelt(queue, visited, build, group, team);
            } else if (cachedTraverseBridges && isLineConnector(block, group)) {
                expandAllAdjacent(queue, visited, build, group, team);
            }
        } else if (group == BlockGroup.WALL || group == BlockGroup.DRILL) {
            if (build.proximity != null) {
                for (Building next : build.proximity) {
                    checkAndAdd(queue, visited, next, group, team);
                }
            }
        }
    }

    private void expandDirectionalBelt(
            Seq<Tile> queue,
            ObjectSet<Tile> visited,
            Building build,
            BlockGroup group,
            Team team) {
        checkAndAdd(queue, visited, build.front(), group, team);
        checkAndAdd(queue, visited, build.back(), group, team);
        for (int i = 0; i < 4; i++) {
            Building near = build.nearby(i);
            if (near != null && near.front() == build) {
                checkAndAdd(queue, visited, near, group, team);
            }
        }
    }

    private void expandAllAdjacent(
            Seq<Tile> queue,
            ObjectSet<Tile> visited,
            Building build,
            BlockGroup group,
            Team team) {
        for (int i = 0; i < 4; i++) {
            checkAndAdd(queue, visited, build.nearby(i), group, team);
        }
    }

    private void expandBridgeAdjacent(
            Seq<Tile> queue,
            ObjectSet<Tile> visited,
            Building build,
            BlockGroup group,
            Team team) {
        boolean hasOutgoing = getOutgoingBridge(build, group, team) != null;
        if (build.proximity != null && !build.proximity.isEmpty()) {
            for (Building near : build.proximity) {
                checkAndAddBridgeAdjacent(queue, visited, build, near, group, team, hasOutgoing);
            }
            return;
        }
        for (int i = 0; i < 4; i++) {
            checkAndAddBridgeAdjacent(queue, visited, build, build.nearby(i), group, team, hasOutgoing);
        }
    }

    private void checkAndAddBridgeAdjacent(
            Seq<Tile> queue,
            ObjectSet<Tile> visited,
            Building bridge,
            @Nullable Building near,
            BlockGroup group,
            Team team,
            boolean hasOutgoing) {
        if (near == null) {
            return;
        }
        if (getGroup(near.block) == group) {
            checkAndAdd(queue, visited, near, group, team);
            return;
        }
        if (!cachedTraverseBridges) {
            return;
        }
        if (hasOutgoing && isDirectionalBelt(near.block) && near.front() != bridge) {
            return;
        }
        checkAndAdd(queue, visited, near, group, team);
    }

    private void expandItemBridgeLinks(
            Seq<Tile> queue,
            ObjectSet<Tile> visited,
            ItemBridgeBuild bridgeBuild,
            BlockGroup group,
            Team team,
            boolean includeLinkedAdjacent) {
        if (bridgeBuild.link != -1 && Vars.world != null) {
            Building linked = Vars.world.build(bridgeBuild.link);
            if (linked != null) {
                checkAndAdd(queue, visited, linked, group, team);
                if (includeLinkedAdjacent) {
                    expandAllAdjacent(queue, visited, linked, group, team);
                }
            }
        }
        if (bridgeBuild.incoming != null && Vars.world != null) {
            for (int i = 0; i < bridgeBuild.incoming.size; i++) {
                Building src = Vars.world.build(bridgeBuild.incoming.get(i));
                if (src != null) {
                    checkAndAdd(queue, visited, src, group, team);
                    if (includeLinkedAdjacent) {
                        expandAllAdjacent(queue, visited, src, group, team);
                    }
                }
            }
        }
        if (includeLinkedAdjacent) {
            expandAllAdjacent(queue, visited, bridgeBuild, group, team);
        }
    }

    private void expandDirectionBridgeLinks(
            Seq<Tile> queue,
            ObjectSet<Tile> visited,
            DirectionBridgeBuild bridgeBuild,
            BlockGroup group,
            Team team,
            boolean includeLinkedAdjacent) {
        Building linked = bridgeBuild.findLink();
        if (linked != null) {
            checkAndAdd(queue, visited, linked, group, team);
            if (includeLinkedAdjacent) {
                expandAllAdjacent(queue, visited, linked, group, team);
            }
        }
        if (bridgeBuild.occupied != null) {
            for (DirectionBridgeBuild src : bridgeBuild.occupied) {
                if (src != null) {
                    checkAndAdd(queue, visited, src, group, team);
                    if (includeLinkedAdjacent) {
                        expandAllAdjacent(queue, visited, src, group, team);
                    }
                }
            }
        }
        if (includeLinkedAdjacent) {
            expandAllAdjacent(queue, visited, bridgeBuild, group, team);
        }
    }

    private void expandConfiguredBridgeFallback(
            Seq<Tile> queue,
            ObjectSet<Tile> visited,
            Building build,
            BlockGroup group,
            Team team) {
        Object conf = build.config();
        if (conf instanceof Point2 && Vars.world != null) {
            Point2 p = (Point2) conf;
            Tile link = Vars.world.tile(build.tileX() + p.x, build.tileY() + p.y);
            if (link != null && link.build != null) {
                checkAndAdd(queue, visited, link.build, group, team);
                expandAllAdjacent(queue, visited, link.build, group, team);
            }
        }
    }

    static @Nullable Building getOutgoingBridge(Building build, BlockGroup group, Team team) {
        if (build instanceof ItemBridgeBuild) {
            ItemBridgeBuild bridgeBuild = (ItemBridgeBuild) build;
            if (bridgeBuild.link == -1 || Vars.world == null) {
                return null;
            }
            Building linked = Vars.world.build(bridgeBuild.link);
            return linked != null && linked.team == team && getGroup(linked.block) == group ? linked : null;
        }
        if (build instanceof DirectionBridgeBuild) {
            Building linked = ((DirectionBridgeBuild) build).findLink();
            return linked != null && linked.team == team && getGroup(linked.block) == group ? linked : null;
        }
        return null;
    }

    static boolean hasSideConnection(Building build, BlockGroup group) {
        if (build.proximity != null && !build.proximity.isEmpty()) {
            for (Building near : build.proximity) {
                if (isSideConnection(build, near, group)) {
                    return true;
                }
            }
            return false;
        }
        for (int i = 0; i < 4; i++) {
            if (isSideConnection(build, build.nearby(i), group)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isSideConnection(Building build, @Nullable Building near, BlockGroup group) {
        if (near == null || near.tile == null || near.block == null) {
            return false;
        }
        if (getGroup(near.block) == group) {
            return false;
        }
        if (isDirectionalBelt(near.block)) {
            return near.front() == build;
        }
        if (group == BlockGroup.ITEM_BRIDGE) {
            return near.block.hasItems;
        }
        if (group == BlockGroup.LIQUID_BRIDGE) {
            return near.block.hasLiquids;
        }
        return false;
    }

    private void checkAndAdd(Seq<Tile> queue, ObjectSet<Tile> visited,
            @Nullable Building target, BlockGroup group, Team team) {
        if (target == null || target.tile == null) {
            return;
        }
        if (target.team != team) {
            return;
        }
        Tile tile = target.tile;
        if (visited.contains(tile)) {
            return;
        }

        Block block = target.block;
        if (block == null) {
            return;
        }

        if (group == BlockGroup.CONVEYOR) {
            if (getGroup(block) == BlockGroup.CONVEYOR || (cachedTraverseBridges && isConveyorTraversable(block))) {
                visited.add(tile);
                queue.add(tile);
            }
        } else if (group == BlockGroup.CONDUIT) {
            if (getGroup(block) == BlockGroup.CONDUIT || (cachedTraverseBridges && isConduitTraversable(block))) {
                visited.add(tile);
                queue.add(tile);
            }
        } else if (group == BlockGroup.ITEM_BRIDGE) {
            if (getGroup(block) == BlockGroup.ITEM_BRIDGE
                    || (cachedTraverseBridges && isConveyorLineBlock(block))) {
                visited.add(tile);
                queue.add(tile);
            }
        } else if (group == BlockGroup.LIQUID_BRIDGE) {
            if (getGroup(block) == BlockGroup.LIQUID_BRIDGE
                    || (cachedTraverseBridges && isConduitLineBlock(block))) {
                visited.add(tile);
                queue.add(tile);
            }
        } else if (group == BlockGroup.WALL || group == BlockGroup.DRILL) {
            if (getGroup(block) == group) {
                visited.add(tile);
                queue.add(tile);
            }
        }
    }

    private static boolean isDirectionalConveyor(Block block) {
        return block instanceof Conveyor || block instanceof StackConveyor || block instanceof Duct;
    }

    private static boolean isDirectionalBelt(Block block) {
        return isDirectionalConveyor(block) || block instanceof Conduit;
    }

    private static boolean isLineConnector(Block block, BlockGroup group) {
        return group == BlockGroup.ITEM_BRIDGE
                ? isConveyorTraversable(block)
                : isConduitTraversable(block);
    }

    private static boolean isConveyorLineBlock(Block block) {
        return isDirectionalConveyor(block) || isConveyorTraversable(block);
    }

    private static boolean isConduitLineBlock(Block block) {
        return block instanceof Conduit || isConduitTraversable(block);
    }

    static boolean isConveyorTraversable(Block block) {
        return block instanceof Junction
                || getGroup(block) == BlockGroup.ITEM_BRIDGE
                || block instanceof Router
                || block instanceof Sorter
                || block instanceof OverflowGate
                || block instanceof DuctRouter
                || block instanceof OverflowDuct;
    }

    static boolean isConduitTraversable(Block block) {
        return block instanceof LiquidJunction
                || block instanceof LiquidRouter
                || getGroup(block) == BlockGroup.LIQUID_BRIDGE;
    }
}
