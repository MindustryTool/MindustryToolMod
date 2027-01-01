package mindustrytool.features.griefalert;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import arc.Core;
import arc.Events;
import arc.graphics.Camera;
import arc.scene.Element;
import arc.scene.Group;
import arc.scene.ui.Label;
import arc.scene.ui.layout.Table;
import arc.struct.ObjectMap;
import arc.util.I18NBundle;
import arc.util.Nullable;
import java.util.Locale;
import mindustry.Vars;
import mindustry.core.ContentLoader;
import mindustry.core.Control;
import mindustry.core.GameState;
import mindustry.core.World;
import mindustry.game.EventType.BlockBuildBeginEvent;
import mindustry.game.EventType.BlockBuildEndEvent;
import mindustry.game.EventType.ConfigEvent;
import mindustry.game.Team;
import mindustry.gen.Player;
import mindustry.gen.UnitEntity;
import mindustry.input.DesktopInput;
import mindustry.world.Tile;
import mindustry.world.blocks.ConstructBlock;
import mindustry.world.blocks.logic.LogicBlock;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.power.PowerGenerator;
import mindustry.world.blocks.storage.CoreBlock;
import mindustrytool.features.griefalert.GriefAlertInfo.Kind;
import mindustrytool.test.MindustryTestEnv;
import solim.reactive.Effect;
import solim.reactive.Readable;

class GriefAlertFeatureTest extends MindustryTestEnv {

    private static final int CORE_TILE_X = 20;
    private static final int CORE_TILE_Y = 30;
    private static final int REACTOR_TILE_X = 23;
    private static final int REACTOR_TILE_Y = 33;

    private static Control createMockControl() {
        try {
            Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
            Field field = unsafeClass.getDeclaredField("theUnsafe");
            field.setAccessible(true);
            Object unsafe = field.get(null);
            Method allocate = unsafeClass.getMethod("allocateInstance", Class.class);
            return (Control) allocate.invoke(unsafe, Control.class);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static @Nullable CoreBlock coreBlock;
    private static @Nullable PowerGenerator reactorBlock;
    private static @Nullable ConstructBlock constructBlock;
    private static @Nullable LogicBlock logicBlock;
    private static @Nullable LogicBlock worldLogicBlock;

    @BeforeAll
    static void initCore() {
        Core.camera = new Camera();
        if (Core.bundle == null) {
            Core.bundle = I18NBundle.createEmptyBundle();
        }
        if (Vars.content == null) {
            Vars.content = new ContentLoader();
        }

        coreBlock = new CoreBlock("grief-alert-test-core");
        reactorBlock = new PowerGenerator("grief-alert-test-reactor");
        reactorBlock.explosionRadius = 20;
        constructBlock = new ConstructBlock(1);
        logicBlock = new LogicBlock("grief-alert-test-logic");
        logicBlock.localizedName = "Micro Processor";
        worldLogicBlock = new LogicBlock("grief-alert-test-world-logic");
        worldLogicBlock.privileged = true;
        worldLogicBlock.localizedName = "World Processor";
    }

    @BeforeEach
    void setUp() {
        Vars.world = new World();
        Vars.state = new GameState();
        Vars.player = null;
        Vars.ui = null;
    }

    @AfterEach
    void tearDown() {
        Vars.control = null;
        Vars.player = null;
        Vars.world = null;
        Vars.state = null;
        Vars.ui = null;
    }

    private GriefAlertFeature enabledFeature() {
        GriefAlertFeature feature = new GriefAlertFeature();
        feature.enabled().set(true);
        return feature;
    }

    private static GriefAlertInfo alertAt(float worldX, float worldY) {
        return new GriefAlertInfo("griefer", "Reactor", 5, 6, worldX, worldY, CORE_TILE_X, CORE_TILE_Y);
    }

    @Test
    void raiseAlert_publishesAlertToReactiveSignal() {
        GriefAlertFeature feature = enabledFeature();
        List<GriefAlertInfo> observed = new ArrayList<>();
        Effect.of(feature.activeAlertSignal(), alert -> {
            if (alert != null) {
                observed.add(alert);
            }
        });

        GriefAlertInfo alert = alertAt(120f, 240f);
        feature.raiseAlert(alert);
        flushEffects();

        assertTrue(feature.hasActiveAlert());
        assertSame(alert, feature.activeAlert());
        assertEquals(1, observed.size(), "Raising an alert must notify the banner binding");
        assertSame(alert, observed.get(0));
    }

    @Test
    void raiseAlert_newerAlertReplacesTheShowingBanner() {
        GriefAlertFeature feature = enabledFeature();

        GriefAlertInfo first = alertAt(10f, 20f);
        GriefAlertInfo second = alertAt(30f, 40f);
        feature.raiseAlert(first);
        feature.raiseAlert(second);

        assertSame(second, feature.activeAlert());
    }

    @Test
    void dismissAlert_clearsBannerWithoutMovingCamera() {
        GriefAlertFeature feature = enabledFeature();
        Core.camera.position.set(500f, 600f);
        feature.raiseAlert(alertAt(120f, 240f));

        feature.dismissAlert();

        assertFalse(feature.hasActiveAlert());
        assertNull(feature.activeAlert());
        assertEquals(500f, Core.camera.position.x, 0.001f, "Manual dismissal must not move the camera");
        assertEquals(600f, Core.camera.position.y, 0.001f, "Manual dismissal must not move the camera");
    }

    @Test
    void tick_keepsAlertWithinWindowThenAutoDismisses() {
        GriefAlertFeature feature = enabledFeature();
        feature.raiseAlert(alertAt(120f, 240f));

        feature.tick(0L);
        assertTrue(feature.hasActiveAlert(), "Alert must survive inside its display window");

        feature.tick(Long.MAX_VALUE);
        assertFalse(feature.hasActiveAlert(), "Alert must auto-close once its window elapsed");
    }

    @Test
    void raiseAlert_honorsCustomDurationConfig() {
        GriefAlertFeature feature = enabledFeature();
        feature.durationConfig.set(25f);
        feature.raiseAlert(alertAt(120f, 240f));

        feature.tick(0L);
        assertTrue(feature.hasActiveAlert(), "Alert must survive within custom duration");

        feature.tick(Long.MAX_VALUE);
        assertFalse(feature.hasActiveAlert(), "Alert must dismiss after custom duration");
    }

    @Test
    void tick_leavesNothingToDismissWhenNoAlertIsShowing() {
        GriefAlertFeature feature = enabledFeature();

        feature.tick(Long.MAX_VALUE);

        assertFalse(feature.hasActiveAlert());
    }

    @Test
    void jumpToAlert_centersCameraStartsHighlightAndDismissesBanner() {
        Vars.control = createMockControl();
        DesktopInput input = new DesktopInput();
        Vars.control.input = input;

        GriefAlertFeature feature = enabledFeature();
        Core.camera.position.set(500f, 600f);
        GriefAlertInfo alert = alertAt(120f, 240f);
        feature.raiseAlert(alert);

        feature.jumpToAlert(alert);

        assertEquals(120f, Core.camera.position.x, 0.001f);
        assertEquals(240f, Core.camera.position.y, 0.001f);
        assertTrue(input.panning, "Camera must stay panning so it does not snap back to the player");
        assertTrue(feature.hasActiveHighlight(), "Camera jump must start the world highlight marker");
        assertFalse(feature.hasActiveAlert(), "Camera jump must dismiss the banner");
    }

    @Test
    void jumpToAlert_clearsSpectatedUnitSoCameraStaysOnTarget() {
        Vars.control = createMockControl();
        DesktopInput input = new DesktopInput();
        Vars.control.input = input;
        input.spectating = new UnitEntity() {
        };

        GriefAlertFeature feature = enabledFeature();
        GriefAlertInfo alert = alertAt(120f, 240f);
        feature.raiseAlert(alert);

        feature.jumpToAlert(alert);

        assertNull(input.spectating, "Spectating must be cleared so the camera follows the jump");
    }

    @Test
    void jumpToAlert_withoutAlertLeavesCameraAndBannerUntouched() {
        Vars.control = createMockControl();
        Vars.control.input = new DesktopInput();

        GriefAlertFeature feature = enabledFeature();
        Core.camera.position.set(500f, 600f);

        feature.jumpToAlert(null);

        assertEquals(500f, Core.camera.position.x, 0.001f);
        assertEquals(600f, Core.camera.position.y, 0.001f);
        assertFalse(feature.hasActiveHighlight());
        assertFalse(feature.hasActiveAlert());
    }

    @Test
    void jumpToAlert_afterDismissalCannotStartTheHighlight() {
        Vars.control = createMockControl();
        Vars.control.input = new DesktopInput();

        GriefAlertFeature feature = enabledFeature();
        GriefAlertInfo alert = alertAt(120f, 240f);

        feature.raiseAlert(alert);
        feature.dismissAlert();
        feature.jumpToAlert(feature.activeAlert());

        assertFalse(feature.hasActiveHighlight(), "A dismissed banner can no longer be acted upon");
    }

    @Test
    void detection_raisesAlertInsteadOfPostingToChatOrToast() {
        GriefAlertFeature feature = enabledFeature();
        placeCore(CORE_TILE_X, CORE_TILE_Y);

        assertNull(Vars.ui);

        fireReactorBuild(REACTOR_TILE_X, REACTOR_TILE_Y);

        GriefAlertInfo alert = feature.activeAlert();
        assertNotNull(alert, "An explosive reactor next to a core must raise an alert");
        assertEquals(Team.sharded.coloredName(), alert.builderName);
        assertEquals(REACTOR_TILE_X, alert.tileX);
        assertEquals(REACTOR_TILE_Y, alert.tileY);
        assertEquals(CORE_TILE_X, alert.coreTileX);
        assertEquals(CORE_TILE_Y, alert.coreTileY);
        assertNull(Vars.ui, "Detection must not reach for chat fragments or HUD toasts");
    }

    @Test
    void detection_alertSignalDrivesBannerContentAndClearsOnDismiss() {
        GriefAlertFeature feature = enabledFeature();
        placeCore(CORE_TILE_X, CORE_TILE_Y);

        Readable<String> bannerContent = feature.activeAlertSignal()
                .map(alert -> alert == null ? "" : alert.builderName + " " + alert.tileX + "," + alert.tileY);

        assertEquals("", bannerContent.get(), "Banner content must start empty");

        fireReactorBuild(REACTOR_TILE_X, REACTOR_TILE_Y);

        assertTrue(bannerContent.get().contains(Team.sharded.coloredName()),
                "Detection must flow straight into the banner content");
        assertTrue(bannerContent.get().contains(String.valueOf(REACTOR_TILE_X)), "Banner must show the tile X");
        assertTrue(bannerContent.get().contains(String.valueOf(REACTOR_TILE_Y)), "Banner must show the tile Y");

        feature.dismissAlert();
        assertEquals("", bannerContent.get(), "Banner content must clear when the alert is dismissed");
    }

    @Test
    void detection_beyondAlertRadiusDoesNotRaiseAnAlert() {
        GriefAlertFeature feature = enabledFeature();
        placeCore(CORE_TILE_X, CORE_TILE_Y);

        fireReactorBuild(CORE_TILE_X + 25, CORE_TILE_Y + 25);

        assertFalse(feature.hasActiveAlert(), "Placements outside the configured radius must stay silent");
    }

    @Test
    void hudView_buildsTableWithChildrenOnlyAndSingleCell() {
        GriefAlertFeature feature = enabledFeature();
        GriefAlertHudView view = new GriefAlertHudView(feature);
        Element element = view.element();
        assertTrue(element instanceof Table, "HUD root must be a Table");
        Table root = (Table) element;
        assertTrue(root.fillParent, "Root table must fill parent");
        assertEquals(1, root.getCells().size, "Root table must hold exactly 1 banner cell");
        view.dispose();
    }

    @Test
    void unitBuild_configEventByTeammateRaisesAlertWithoutRadiusLimit() {
        Vars.player = createPlayer("me", Team.sharded);
        Player teammate = createPlayer("griefer", Team.sharded);
        GriefAlertFeature feature = enabledFeature();
        LogicBuild logic = createLogicBuild(logicBlock, 120, 140, Team.sharded, "ucontrol build 1 2 @thorium-reactor 0 0");

        Events.fire(new ConfigEvent(logic, teammate, new byte[0]));

        GriefAlertInfo alert = feature.activeAlert();
        assertNotNull(alert);
        assertEquals(Kind.UNIT_BUILD, alert.kind);
        assertEquals("griefer", alert.builderName);
        assertEquals("Micro Processor", alert.blockName);
        assertEquals(120, alert.tileX);
        assertEquals(140, alert.tileY);
    }

    @Test
    void unitBuild_buildEndEventByTeammateRaisesAlert() {
        Vars.player = createPlayer("me", Team.sharded);
        Player teammate = createPlayer("builder", Team.sharded);
        GriefAlertFeature feature = enabledFeature();
        LogicBuild logic = createLogicBuild(logicBlock, 40, 50, Team.sharded, "ucontrol build 1 2 @copper-wall 0 0");
        UnitEntity unit = unitFor(teammate);

        Events.fire(new BlockBuildEndEvent(logic.tile, unit, Team.sharded, false, new byte[0]));

        GriefAlertInfo alert = feature.activeAlert();
        assertNotNull(alert);
        assertEquals(Kind.UNIT_BUILD, alert.kind);
        assertEquals("builder", alert.builderName);
        assertEquals(40, alert.tileX);
        assertEquals(50, alert.tileY);
    }

    @Test
    void unitBuild_ignoresBreakingBuildEndEvent() {
        Vars.player = createPlayer("me", Team.sharded);
        Player teammate = createPlayer("builder", Team.sharded);
        GriefAlertFeature feature = enabledFeature();
        LogicBuild logic = createLogicBuild(logicBlock, 40, 50, Team.sharded, "ucontrol build 1 2 @copper-wall 0 0");
        UnitEntity unit = unitFor(teammate);

        Events.fire(new BlockBuildEndEvent(logic.tile, unit, Team.sharded, true, new byte[0]));

        assertFalse(feature.hasActiveAlert());
    }

    @Test
    void unitBuild_ignoresSelfEnemyAndNullPlayer() {
        Player local = createPlayer("me", Team.sharded);
        Player enemy = createPlayer("enemy", Team.crux);
        Vars.player = local;
        GriefAlertFeature feature = enabledFeature();
        LogicBuild shardedLogic = createLogicBuild(logicBlock, 10, 10, Team.sharded,
                "ucontrol build 1 2 @copper-wall 0 0");
        LogicBuild cruxLogic = createLogicBuild(logicBlock, 20, 20, Team.crux, "ucontrol build 1 2 @copper-wall 0 0");

        Events.fire(new ConfigEvent(shardedLogic, local, new byte[0]));
        assertFalse(feature.hasActiveAlert(), "Local player's own edit must be ignored");

        Events.fire(new ConfigEvent(cruxLogic, enemy, new byte[0]));
        assertFalse(feature.hasActiveAlert(), "Enemy team edit must be ignored");

        Events.fire(new ConfigEvent(shardedLogic, null, new byte[0]));
        assertFalse(feature.hasActiveAlert(), "ConfigEvent without a human player must be ignored");

        Events.fire(new BlockBuildEndEvent(shardedLogic.tile, null, Team.sharded, false, new byte[0]));
        assertFalse(feature.hasActiveAlert(), "Autonomous unit placement without a player must be ignored");
    }

    @Test
    void unitBuild_ignoresNonCodeConfigEvents() {
        Vars.player = createPlayer("me", Team.sharded);
        Player teammate = createPlayer("teammate", Team.sharded);
        GriefAlertFeature feature = enabledFeature();
        LogicBuild logic = createLogicBuild(logicBlock, 10, 10, Team.sharded, "ucontrol build 1 2 @copper-wall 0 0");

        Events.fire(new ConfigEvent(logic, teammate, 42));
        Events.fire(new ConfigEvent(logic, teammate, "tag"));
        Events.fire(new ConfigEvent(logic, teammate, 'A'));

        assertFalse(feature.hasActiveAlert(), "Link, tag, and icon config events must not re-alert");
    }

    @Test
    void unitBuild_ignoresPrivilegedWorldProcessor() {
        Vars.player = createPlayer("me", Team.sharded);
        Player teammate = createPlayer("teammate", Team.sharded);
        GriefAlertFeature feature = enabledFeature();
        LogicBuild worldLogic = createLogicBuild(worldLogicBlock, 10, 10, Team.sharded,
                "ucontrol build 1 2 @copper-wall 0 0");

        Events.fire(new ConfigEvent(worldLogic, teammate, new byte[0]));

        assertFalse(feature.hasActiveAlert(), "Privileged world-processors must be skipped");
    }

    @Test
    void unitBuild_ignoresCommentsStringsAndOtherUnitControlCommands() {
        assertFalse(GriefAlertFeature.containsUnitBuild("# ucontrol build 1 2 @copper-wall 0 0"));
        assertFalse(GriefAlertFeature.containsUnitBuild("print \"ucontrol build 1 2 @copper-wall 0 0\""));
        assertFalse(GriefAlertFeature.containsUnitBuild("ucontrol move 10 20 0 0 0"));
        assertFalse(GriefAlertFeature.containsUnitBuild("ucontrol mine 10 20 0 0 0"));
        assertFalse(GriefAlertFeature.containsUnitBuild(""));
        assertFalse(GriefAlertFeature.containsUnitBuild(null));
        assertTrue(GriefAlertFeature.containsUnitBuild("not_a_real_op foo\nucontrol build 1 2 @copper-wall 0 0"));
    }

    @Test
    void unitBuild_respectsToggleAndDisabledFeature() {
        Vars.player = createPlayer("me", Team.sharded);
        Player teammate = createPlayer("teammate", Team.sharded);
        GriefAlertFeature feature = enabledFeature();
        LogicBuild logic = createLogicBuild(logicBlock, 10, 10, Team.sharded, "ucontrol build 1 2 @copper-wall 0 0");

        feature.unitBuildAlertConfig.set(false);
        Events.fire(new ConfigEvent(logic, teammate, new byte[0]));
        assertFalse(feature.hasActiveAlert(), "Disabled unit build toggle must stay silent");

        feature.unitBuildAlertConfig.set(true);
        feature.enabled().set(false);
        Events.fire(new ConfigEvent(logic, teammate, new byte[0]));
        assertFalse(feature.hasActiveAlert(), "Disabled feature must stay silent");
    }

    @Test
    void unitBuild_hasNoCooldownAndReplacesActiveAlertImmediately() {
        Vars.player = createPlayer("me", Team.sharded);
        Player teammate = createPlayer("teammate", Team.sharded);
        GriefAlertFeature feature = enabledFeature();
        placeCore(CORE_TILE_X, CORE_TILE_Y);
        fireReactorBuild(REACTOR_TILE_X, REACTOR_TILE_Y);
        assertEquals(Kind.REACTOR, feature.activeAlert().kind);

        LogicBuild first = createLogicBuild(logicBlock, 15, 25, Team.sharded, "ucontrol build 1 2 @copper-wall 0 0");
        LogicBuild second = createLogicBuild(logicBlock, 35, 45, Team.sharded, "ucontrol build 3 4 @copper-wall 0 0");
        Events.fire(new ConfigEvent(first, teammate, new byte[0]));
        assertEquals(15, feature.activeAlert().tileX);

        Events.fire(new ConfigEvent(second, teammate, new byte[0]));
        assertEquals(35, feature.activeAlert().tileX);
        assertEquals(Kind.UNIT_BUILD, feature.activeAlert().kind);
    }

    @Test
    void hudView_formatsUnitBuildAlertWithDedicatedBundleKey() {
        I18NBundle previousBundle = Core.bundle;
        try {
            I18NBundle bundle = I18NBundle.createEmptyBundle();
            ObjectMap<String, String> properties = new ObjectMap<>();
            properties.put("feature.grief-alert.alert.unit-build", "UNIT_BUILD {0} {1} ({2},{3})");
            Field propField = I18NBundle.class.getDeclaredField("properties");
            propField.setAccessible(true);
            propField.set(bundle, properties);
            Field localeField = I18NBundle.class.getDeclaredField("locale");
            localeField.setAccessible(true);
            localeField.set(bundle, Locale.ROOT);
            Core.bundle = bundle;

            GriefAlertFeature feature = enabledFeature();
            GriefAlertHudView view = new GriefAlertHudView(feature);
            feature.raiseAlert(GriefAlertInfo.unitBuild("griefer", "Micro Processor", 12, 34, 96f, 272f));
            flushEffects();

            Label label = findFirstLabel(view.element());
            assertNotNull(label);
            assertEquals("UNIT_BUILD griefer Micro Processor (12,34)", label.getText().toString());
            view.dispose();
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        } finally {
            Core.bundle = previousBundle;
        }
    }

    private @Nullable Label findFirstLabel(Element element) {
        if (element instanceof Label) {
            return (Label) element;
        }
        if (element instanceof Group) {
            Group group = (Group) element;
            for (int i = 0; i < group.getChildren().size; i++) {
                Label found = findFirstLabel(group.getChildren().get(i));
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private Player createPlayer(String name, Team team) {
        Player player = Player.create();
        player.name = name;
        player.team(team);
        return player;
    }

    private UnitEntity unitFor(Player player) {
        UnitEntity unit = new UnitEntity() {
            @Override
            public Player getPlayer() {
                return player;
            }
        };
        return unit;
    }

    private LogicBuild createLogicBuild(LogicBlock block, int x, int y, Team team, String code) {
        Tile tile = new Tile(x, y);
        LogicBuild build = block.new LogicBuild();
        build.block = block;
        build.tile = tile;
        build.team = team;
        build.code = code;
        tile.build = build;
        return build;
    }

    private void placeCore(int x, int y) {
        Tile tile = new Tile(x, y);
        CoreBlock.CoreBuild core = coreBlock.new CoreBuild();
        core.tile = tile;
        tile.build = core;
        core.x = tile.worldx();
        core.y = tile.worldy();
        Vars.state.teams.get(Team.sharded).cores.add(core);
    }

    private void fireReactorBuild(int x, int y) {
        Tile tile = new Tile(x, y);
        ConstructBlock.ConstructBuild build = constructBlock.new ConstructBuild();
        build.tile = tile;
        tile.build = build;
        build.current = reactorBlock;

        Events.fire(new BlockBuildBeginEvent(tile, Team.sharded, null, false));
    }
}
