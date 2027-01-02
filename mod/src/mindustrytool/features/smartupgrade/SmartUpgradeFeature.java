package mindustrytool.features.smartupgrade;

import arc.Core;
import arc.Events;
import arc.func.Prov;
import arc.input.KeyCode;
import arc.struct.Seq;
import arc.util.Nullable;
import mindustry.Vars;
import mindustry.core.GameState.State;
import mindustry.entities.units.BuildPlan;
import mindustry.game.EventType.StateChangeEvent;
import mindustry.game.EventType.TapEvent;
import mindustry.game.EventType.Trigger;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Icon;
import mindustry.gen.Unit;
import mindustry.input.DesktopInput;
import mindustry.input.InputHandler;
import mindustry.input.MobileInput;
import mindustry.input.PlaceMode;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustrytool.components.FileIcon;
import mindustrytool.features.Feature;
import mindustrytool.features.FeatureMetadata;
import mindustrytool.features.smartupgrade.BridgeUpgradePlanner.BridgeUpgradePlan;
import mindustrytool.features.smartupgrade.BridgeUpgradePlanner.BridgeUpgradeResult;
import mindustrytool.features.smartupgrade.UpgradeTopology.BlockGroup;
import solim.config.ConfigGroup;
import solim.config.ConfigValue;
import solim.overlay.SolimDialog;
import solim.reactive.Effect;
import solim.reactive.Readable;
import solim.reactive.Signal;

public class SmartUpgradeFeature extends Feature {

    public static final String MODE_ONE_SHOT = "one-shot";
    public static final String MODE_PERSISTENT = "persistent";

    private static final int DEFAULT_MAX_UPDATES = 500;
    private static final String DEFAULT_TRIGGER_MODE = MODE_ONE_SHOT;
    private static final boolean DEFAULT_ONLY_SAME_TYPE = false;
    private static final boolean DEFAULT_TRAVERSE_BRIDGES = true;

    public final ConfigGroup config;
    public final ConfigValue<Integer> maxUpdatesConfig;
    public final ConfigValue<String> triggerModeConfig;
    public final ConfigValue<Boolean> onlySameTypeConfig;
    public final ConfigValue<Boolean> traverseBridgesConfig;

    private final Signal<Boolean> armed = Signal.of(false);
    private final SmartUpgradeMenu menu = new SmartUpgradeMenu();

    private int cachedMaxUpdates = DEFAULT_MAX_UPDATES;
    private String cachedTriggerMode = DEFAULT_TRIGGER_MODE;
    private boolean cachedOnlySameType = DEFAULT_ONLY_SAME_TYPE;
    private boolean cachedTraverseBridges = DEFAULT_TRAVERSE_BRIDGES;

    private @Nullable SmartUpgradeSettingsDialog settingsDialog;

    public SmartUpgradeFeature() {
        super(FeatureMetadata.builder()
                .id("smart-upgrade")
                .icon(FileIcon.of("chevrons-up.png"))
                .order(12)
                .enabledByDefault(false)
                .quickAccess(true)
                .build());

        config = configGroup();
        maxUpdatesConfig = config.intValue("max-updates", DEFAULT_MAX_UPDATES);
        triggerModeConfig = config.stringValue("trigger-mode", DEFAULT_TRIGGER_MODE);
        onlySameTypeConfig = config.boolValue("only-same-type", DEFAULT_ONLY_SAME_TYPE);
        traverseBridgesConfig = config.boolValue("traverse-bridges", DEFAULT_TRAVERSE_BRIDGES);

        Effect.of(maxUpdatesConfig.signal(), v -> cachedMaxUpdates = v != null ? v : DEFAULT_MAX_UPDATES);
        Effect.of(triggerModeConfig.signal(), v -> cachedTriggerMode = v != null ? v : DEFAULT_TRIGGER_MODE);
        Effect.of(onlySameTypeConfig.signal(), v -> cachedOnlySameType = v != null ? v : DEFAULT_ONLY_SAME_TYPE);
        Effect.of(traverseBridgesConfig.signal(), v -> cachedTraverseBridges = v != null ? v : DEFAULT_TRAVERSE_BRIDGES);

        syncConfigCache();

        bindToggle("smartupgradetoggle", KeyCode.unset);
        bindAction("smartupgradetrigger", KeyCode.u, this::triggerHoveredUpgrade);
        bindDialog("smartupgradesettings", KeyCode.unset, getSettingDialog(), false);

        Events.run(Trigger.update, this::update);
        Events.run(Trigger.draw, this::draw);
        Events.on(TapEvent.class, this::onTap);
        Events.on(StateChangeEvent.class, e -> {
            if (e.to == State.menu) {
                menu.close();
                disarm();
            }
        });
    }

    private void syncConfigCache() {
        Integer max = maxUpdatesConfig.get();
        cachedMaxUpdates = max != null ? max : DEFAULT_MAX_UPDATES;

        String mode = triggerModeConfig.get();
        cachedTriggerMode = mode != null ? mode : DEFAULT_TRIGGER_MODE;

        Boolean sameType = onlySameTypeConfig.get();
        cachedOnlySameType = sameType != null ? sameType : DEFAULT_ONLY_SAME_TYPE;

        Boolean bridges = traverseBridgesConfig.get();
        cachedTraverseBridges = bridges != null ? bridges : DEFAULT_TRAVERSE_BRIDGES;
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
        menu.close();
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
        if (value && Vars.ui != null && Vars.ui.hudfrag != null) {
            Vars.ui.hudfrag.showToast(Core.bundle.get("feature.smart-upgrade.armed",
                    "Smart Upgrade armed: tap a block to open the upgrade menu."));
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

    private void onTap(@Nullable TapEvent event) {
        if (!isEnabled() || Vars.state == null || !Vars.state.isGame() || Vars.player == null) {
            return;
        }
        if (menu.isOpen()) {
            if (menu.isTouched()) {
                return;
            }
            menu.close();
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
        if (event == null || !isTargetableTile(event.tile)) {
            disarm();
            return;
        }
        showMenu(event.tile);
        if (isOneShot()) {
            disarm();
        }
    }

    private void update() {
        if (!isEnabled() || Vars.state == null || !Vars.state.isGame() || Vars.player == null) {
            menu.close();
            disarm();
            return;
        }
        if (!menu.isOpen() || Core.input == null) {
            return;
        }
        if (Core.input.keyTap(KeyCode.escape) || Core.input.keyTap(KeyCode.back)) {
            menu.close();
            disarm();
            return;
        }
        if (Core.input.isTouched() && Core.input.justTouched() && !menu.isTouched()) {
            menu.close();
        }
    }

    private void draw() {
        if (!isEnabled()) {
            return;
        }
        menu.drawHighlight();
    }

    private void triggerHoveredUpgrade() {
        if (!isEnabled() || Vars.state == null || !Vars.state.isGame()
                || Vars.world == null || Vars.player == null) {
            return;
        }
        Tile tile = Vars.world.tileWorld(Core.input.mouseWorldX(), Core.input.mouseWorldY());
        if (isTargetableTile(tile)) {
            showMenu(tile);
        }
    }

    private boolean isTargetableTile(@Nullable Tile tile) {
        return tile != null
                && tile.build != null
                && Vars.player != null
                && tile.team() == Vars.player.team()
                && UpgradeTopology.getGroup(tile.block()) != BlockGroup.NONE;
    }

    private void showMenu(Tile tile) {
        menu.show(
                tile,
                UpgradeTopology.getUpgradeCandidates(tile.block()),
                targetBlock -> executeUpgrade(tile, targetBlock),
                () -> executeDelete(tile));
    }

    private void executeUpgrade(Tile startTile, Block targetBlock) {
        Unit builder = requireBuilderUnit();
        if (builder == null || startTile == null || startTile.build == null || targetBlock == null) {
            return;
        }
        BlockGroup group = UpgradeTopology.getGroup(startTile.block());
        if (group == BlockGroup.NONE) {
            return;
        }
        Team team = Vars.player.team();
        BridgeUpgradeResult result;
        if (group == BlockGroup.ITEM_BRIDGE || group == BlockGroup.LIQUID_BRIDGE) {
            Seq<Building> bridges = UpgradeTopology.collectConnectedBridges(
                    startTile, group, team, cachedTraverseBridges);
            BridgeUpgradePlan plan = BridgeUpgradePlanner.plan(
                    bridges, startTile.block(), targetBlock, group, team,
                    cachedOnlySameType, cachedMaxUpdates);
            applyPlans(builder, plan.plans);
            result = new BridgeUpgradeResult(plan.updatedCount, plan.removedCount, plan.skippedSegments);
        } else {
            Seq<BuildPlan> plans = UpgradeTopology.collectUpgradePlans(
                    startTile, targetBlock, group, team,
                    cachedOnlySameType, cachedTraverseBridges, cachedMaxUpdates);
            applyPlans(builder, plans);
            result = new BridgeUpgradeResult(plans.size, 0, 0);
        }
        showUpgradeToast(result, targetBlock);
    }

    private void executeDelete(Tile startTile) {
        Unit builder = requireBuilderUnit();
        if (builder == null || startTile == null || startTile.build == null) {
            return;
        }
        BlockGroup group = UpgradeTopology.getGroup(startTile.block());
        if (group == BlockGroup.NONE) {
            return;
        }
        Seq<BuildPlan> plans = UpgradeTopology.collectDeletePlans(
                startTile, group, Vars.player.team(),
                cachedOnlySameType, cachedTraverseBridges, cachedMaxUpdates);
        applyPlans(builder, plans);
        if (plans.size > 0 && Vars.ui != null && Vars.ui.hudfrag != null) {
            Vars.ui.hudfrag.showToast(Icon.trash, Core.bundle.format("feature.smart-upgrade.deleted", plans.size));
        }
    }

    private @Nullable Unit requireBuilderUnit() {
        if (Vars.player == null || Vars.player.unit() == null) {
            if (Vars.ui != null && Vars.ui.hudfrag != null) {
                Vars.ui.hudfrag.showToast(Icon.warning, Core.bundle.get("feature.smart-upgrade.no-builder",
                        "No builder unit available."));
            }
            return null;
        }
        return Vars.player.unit();
    }

    private void applyPlans(Unit builder, Seq<BuildPlan> plans) {
        for (BuildPlan plan : plans) {
            if (builder.plans != null) {
                builder.plans.remove(existing -> existing != null && existing.x == plan.x && existing.y == plan.y);
            }
            builder.addBuild(plan);
        }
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
}
