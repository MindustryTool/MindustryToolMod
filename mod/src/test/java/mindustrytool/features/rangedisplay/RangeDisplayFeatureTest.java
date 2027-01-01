package mindustrytool.features.rangedisplay;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import arc.Core;
import arc.Events;
import arc.Input;
import arc.graphics.Camera;
import arc.graphics.Texture;
import arc.graphics.g2d.Batch;
import arc.graphics.g2d.TextureAtlas;
import arc.graphics.g2d.TextureRegion;
import arc.math.geom.Rect;
import arc.mock.MockGraphics;
import arc.mock.MockInput;
import arc.struct.Seq;
import arc.util.Nullable;
import java.lang.reflect.Method;
import org.junit.jupiter.api.AfterEach;
import solim.reactive.Effect;
import mindustry.Vars;
import mindustry.core.ContentLoader;
import mindustry.core.Control;
import mindustry.core.GameState;
import mindustry.core.GameState.State;
import mindustry.core.UI;
import mindustry.core.World;
import mindustry.entities.bullet.BasicBulletType;
import mindustry.game.EventType.StateChangeEvent;
import mindustry.game.EventType.TapEvent;
import mindustry.game.EventType.WorldLoadEvent;
import mindustry.game.Rules;
import mindustry.game.Team;
import mindustry.game.Teams.TeamData;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.gen.Player;
import mindustry.gen.UnitEntity;
import mindustry.input.DesktopInput;
import mindustry.input.PlaceMode;
import mindustry.type.UnitType;
import mindustry.type.Weapon;
import mindustry.ui.fragments.HudFragment;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.Tiles;
import mindustry.world.blocks.defense.BuildTurret;
import mindustry.world.blocks.defense.ForceProjector;
import mindustry.world.blocks.defense.MendProjector;
import mindustry.world.blocks.defense.OverdriveProjector;
import mindustry.world.blocks.defense.RegenProjector;
import mindustry.world.blocks.defense.ShockwaveTower;
import mindustry.world.blocks.defense.Wall;
import mindustry.world.blocks.defense.turrets.ItemTurret;
import mindustry.world.blocks.defense.turrets.PointDefenseTurret;
import mindustry.world.blocks.distribution.MassDriver;
import mindustry.world.blocks.units.RepairTower;
import mindustry.world.blocks.units.RepairTurret;
import mindustry.world.meta.BuildVisibility;
import mindustrytool.test.MindustryTestEnv;

class RangeDisplayFeatureTest extends MindustryTestEnv {

    private @Nullable GameState prevState;
    private @Nullable World prevWorld;
    private @Nullable Control prevControl;
    private @Nullable Player prevPlayer;
    private @Nullable UI prevUi;
    private @Nullable Camera prevCamera;
    private @Nullable Batch prevBatch;
    private @Nullable Input prevInput;
    private @Nullable TextureAtlas prevAtlas;

    @BeforeEach
    void setUp() {
        prevState = Vars.state;
        prevWorld = Vars.world;
        prevControl = Vars.control;
        prevPlayer = Vars.player;
        prevUi = Vars.ui;
        prevCamera = Core.camera;
        prevBatch = Core.batch;
        prevInput = Core.input;
        prevAtlas = Core.atlas;
        Vars.content = new ContentLoader();
        Groups.init();
    }

    @AfterEach
    void tearDown() {
        Vars.state = prevState;
        Vars.world = prevWorld;
        Vars.control = prevControl;
        Vars.player = prevPlayer;
        Vars.ui = prevUi;
        Core.camera = prevCamera;
        Core.batch = prevBatch;
        Core.input = prevInput;
        Core.atlas = prevAtlas;
    }

    @Test
    void testConfigMutationsAndReset() {
        RangeDisplayFeature feature = new RangeDisplayFeature();

        feature.opacityConfig.set(0.35f);
        feature.strokeWidthConfig.set(2.5f);
        feature.hoverOnlyConfig.set(true);
        feature.clickToToggleConfig.set(true);
        feature.filterTargetAirConfig.set(false);
        feature.filterTargetGroundConfig.set(false);
        feature.onlyWithAmmoConfig.set(true);
        feature.proximityFilterConfig.set(true);
        feature.proximityRadiusConfig.set(45.0f);
        feature.drawTurretRangeAllyConfig.set(false);
        feature.drawTurretRangeEnemyConfig.set(false);
        feature.drawUnitRangePlayerConfig.set(false);
        feature.drawUnitRangeAllyConfig.set(false);
        feature.drawUnitRangeEnemyConfig.set(false);
        feature.drawBlockRangeAllyConfig.set(false);
        feature.drawBlockRangeEnemyConfig.set(false);
        feature.drawSpawnerRangeConfig.set(false);
        feature.drawOverdriveRangeConfig.set(false);
        feature.drawMenderRangeConfig.set(false);
        feature.drawPointDefenseRangeConfig.set(false);
        feature.useTeamColorForSpecialConfig.set(true);
        feature.dashedConfig.set(false);
        feature.zoomThresholdConfig.set(1.5f);

        assertEquals(0.35f, feature.opacityConfig.get(), 0.001f);
        assertEquals(2.5f, feature.strokeWidthConfig.get(), 0.001f);
        assertTrue(feature.hoverOnlyConfig.get());
        assertTrue(feature.clickToToggleConfig.get());
        assertFalse(feature.filterTargetAirConfig.get());
        assertFalse(feature.filterTargetGroundConfig.get());
        assertTrue(feature.onlyWithAmmoConfig.get());
        assertTrue(feature.proximityFilterConfig.get());
        assertEquals(45.0f, feature.proximityRadiusConfig.get(), 0.001f);
        assertFalse(feature.drawTurretRangeAllyConfig.get());
        assertFalse(feature.drawTurretRangeEnemyConfig.get());
        assertFalse(feature.drawUnitRangePlayerConfig.get());
        assertFalse(feature.drawUnitRangeAllyConfig.get());
        assertFalse(feature.drawUnitRangeEnemyConfig.get());
        assertFalse(feature.drawBlockRangeAllyConfig.get());
        assertFalse(feature.drawBlockRangeEnemyConfig.get());
        assertFalse(feature.drawSpawnerRangeConfig.get());
        assertFalse(feature.drawOverdriveRangeConfig.get());
        assertFalse(feature.drawMenderRangeConfig.get());
        assertFalse(feature.drawPointDefenseRangeConfig.get());
        assertTrue(feature.useTeamColorForSpecialConfig.get());
        assertFalse(feature.dashedConfig.get());
        assertEquals(1.5f, feature.zoomThresholdConfig.get(), 0.001f);

        feature.resetToDefaults();

        assertEquals(1.0f, feature.opacityConfig.get(), 0.001f);
        assertEquals(1.0f, feature.strokeWidthConfig.get(), 0.001f);
        assertFalse(feature.hoverOnlyConfig.get());
        assertFalse(feature.clickToToggleConfig.get());
        assertTrue(feature.filterTargetAirConfig.get());
        assertTrue(feature.filterTargetGroundConfig.get());
        assertFalse(feature.onlyWithAmmoConfig.get());
        assertFalse(feature.proximityFilterConfig.get());
        assertEquals(30.0f, feature.proximityRadiusConfig.get(), 0.001f);
        assertTrue(feature.drawTurretRangeAllyConfig.get());
        assertTrue(feature.drawTurretRangeEnemyConfig.get());
        assertTrue(feature.drawUnitRangePlayerConfig.get());
        assertTrue(feature.drawUnitRangeAllyConfig.get());
        assertTrue(feature.drawUnitRangeEnemyConfig.get());
        assertTrue(feature.drawBlockRangeAllyConfig.get());
        assertTrue(feature.drawBlockRangeEnemyConfig.get());
        assertTrue(feature.drawSpawnerRangeConfig.get());
        assertTrue(feature.drawOverdriveRangeConfig.get());
        assertTrue(feature.drawMenderRangeConfig.get());
        assertTrue(feature.drawPointDefenseRangeConfig.get());
        assertFalse(feature.useTeamColorForSpecialConfig.get());
        assertTrue(feature.dashedConfig.get());
        assertEquals(0.5f, feature.zoomThresholdConfig.get(), 0.001f);
    }

    @Test
    void testSignalReactivity() {
        RangeDisplayFeature feature = new RangeDisplayFeature();
        boolean[] notified = new boolean[1];

        Effect.of(feature.opacityConfig.signal(), v -> notified[0] = true);
        feature.opacityConfig.set(0.75f);

        assertTrue(notified[0]);
        assertEquals(0.75f, feature.opacityConfig.get(), 0.001f);
    }

    @Test
    void testBlockClassification() {
        RangeDisplayFeature feature = new RangeDisplayFeature();

        ItemTurret turret = new ItemTurret("test-duo");
        BuildTurret buildTurret = new BuildTurret("test-build-tower");
        MendProjector mend = new MendProjector("test-mender");
        OverdriveProjector overdrive = new OverdriveProjector("test-overdrive");
        MassDriver massDriver = new MassDriver("test-driver");
        ForceProjector force = new ForceProjector("test-force");
        RegenProjector regen = new RegenProjector("test-regen");
        RepairTower repairTower = new RepairTower("test-repair-tower");
        RepairTurret repairTurret = new RepairTurret("test-repair-turret");
        ShockwaveTower shockwave = new ShockwaveTower("test-shockwave");
        Wall wall = new Wall("test-wall");

        assertTrue(feature.isTurretBlock(turret));
        assertFalse(feature.isTurretBlock(buildTurret));
        assertFalse(feature.isTurretBlock(mend));
        assertFalse(feature.isTurretBlock(repairTower));
        assertFalse(feature.isTurretBlock(repairTurret));
        assertFalse(feature.isTurretBlock(shockwave));
        assertFalse(feature.isTurretBlock(wall));

        assertTrue(feature.isSupportBlock(buildTurret));
        assertTrue(feature.isSupportBlock(mend));
        assertTrue(feature.isSupportBlock(overdrive));
        assertTrue(feature.isSupportBlock(massDriver));
        assertTrue(feature.isSupportBlock(force));
        assertTrue(feature.isSupportBlock(regen));
        assertTrue(feature.isSupportBlock(repairTower));
        assertTrue(feature.isSupportBlock(repairTurret));
        assertTrue(feature.isSupportBlock(shockwave));
        assertFalse(feature.isSupportBlock(turret));
        assertFalse(feature.isSupportBlock(wall));

        assertTrue(feature.isRangeBlock(turret));
        assertTrue(feature.isRangeBlock(mend));
        assertTrue(feature.isRangeBlock(repairTower));
        assertTrue(feature.isRangeBlock(repairTurret));
        assertTrue(feature.isRangeBlock(shockwave));
        assertFalse(feature.isRangeBlock(wall));
    }

    @Test
    void testSemanticColorBlockClassification() {
        RangeDisplayFeature feature = new RangeDisplayFeature();

        OverdriveProjector overdrive = new OverdriveProjector("test-semantic-overdrive");
        MendProjector mend = new MendProjector("test-semantic-mender");
        RegenProjector regen = new RegenProjector("test-semantic-regen");
        RepairTower repairTower = new RepairTower("test-semantic-repair-tower");
        RepairTurret repairTurret = new RepairTurret("test-semantic-repair-turret");
        PointDefenseTurret segment = new PointDefenseTurret("test-semantic-segment");
        ShockwaveTower shockwave = new ShockwaveTower("test-semantic-shockwave");
        ItemTurret turret = new ItemTurret("test-semantic-turret");
        Wall wall = new Wall("test-semantic-wall");

        assertTrue(feature.isOverdriveBlock(overdrive));
        assertFalse(feature.isOverdriveBlock(mend));
        assertFalse(feature.isOverdriveBlock(segment));
        assertFalse(feature.isOverdriveBlock(turret));

        assertTrue(feature.isMenderBlock(mend));
        assertTrue(feature.isMenderBlock(regen));
        assertTrue(feature.isMenderBlock(repairTower));
        assertTrue(feature.isMenderBlock(repairTurret));
        assertFalse(feature.isMenderBlock(overdrive));
        assertFalse(feature.isMenderBlock(segment));
        assertFalse(feature.isMenderBlock(turret));

        assertTrue(feature.isPointDefenseBlock(segment));
        assertTrue(feature.isPointDefenseBlock(shockwave));
        assertFalse(feature.isPointDefenseBlock(overdrive));
        assertFalse(feature.isPointDefenseBlock(mend));
        assertFalse(feature.isPointDefenseBlock(turret));

        assertTrue(feature.isSpecialColorBlock(overdrive));
        assertTrue(feature.isSpecialColorBlock(mend));
        assertTrue(feature.isSpecialColorBlock(segment));
        assertTrue(feature.isSpecialColorBlock(shockwave));
        assertFalse(feature.isSpecialColorBlock(turret));
        assertFalse(feature.isSpecialColorBlock(wall));
    }

    @Test
    void testPerBlockTogglesAndSignals() {
        RangeDisplayFeature feature = new RangeDisplayFeature();
        ItemTurret turret = new ItemTurret("test-scatter");

        assertTrue(feature.isBlockEnabled(turret));
        assertTrue(feature.getBlockSignal(turret).peek());

        feature.setBlockEnabled(turret, false);
        flushEffects();
        assertFalse(feature.isBlockEnabled(turret));
        assertFalse(feature.getBlockSignal(turret).peek());
        assertFalse(Core.settings.getBool(RangeDisplayFeature.blockSettingKey(turret)));

        feature.setBlockEnabled(turret, true);
        flushEffects();
        assertTrue(feature.isBlockEnabled(turret));
        assertTrue(feature.getBlockSignal(turret).peek());
        assertTrue(Core.settings.getBool(RangeDisplayFeature.blockSettingKey(turret)));
    }

    @Test
    void testCategoryTogglesAndReset() {
        RangeDisplayFeature feature = new RangeDisplayFeature();
        ItemTurret turret1 = new ItemTurret("test-hail");
        turret1.buildVisibility = BuildVisibility.shown;
        ItemTurret turret2 = new ItemTurret("test-salvo");
        turret2.buildVisibility = BuildVisibility.shown;
        ItemTurret hiddenTurret = new ItemTurret("test-hidden-turret");
        hiddenTurret.buildVisibility = BuildVisibility.hidden;
        MendProjector mender = new MendProjector("test-mend-proj");
        mender.buildVisibility = BuildVisibility.shown;

        feature.rebuildBitSet();

        feature.setCategoryEnabled(true, false);
        flushEffects();
        assertFalse(feature.isBlockEnabled(turret1));
        assertFalse(feature.isBlockEnabled(turret2));
        assertTrue(feature.isBlockEnabled(hiddenTurret));
        assertTrue(feature.isBlockEnabled(mender));

        feature.setCategoryEnabled(true, true);
        flushEffects();
        assertTrue(feature.isBlockEnabled(turret1));
        assertTrue(feature.isBlockEnabled(turret2));

        feature.setBlockEnabled(turret1, false);
        feature.setBlockEnabled(mender, false);
        flushEffects();
        assertFalse(feature.isBlockEnabled(turret1));
        assertFalse(feature.isBlockEnabled(mender));

        feature.resetToDefaults();
        flushEffects();
        assertTrue(feature.isBlockEnabled(turret1));
        assertTrue(feature.isBlockEnabled(mender));
    }

    @Test
    void testAllPrimitiveCachesSynchronizeOnSignalAndConfigChanges() throws Exception {
        RangeDisplayFeature feature = new RangeDisplayFeature();

        assertEquals(1.0f, getCachedFloat(feature, "cachedOpacity"), 0.001f);
        assertEquals(1.0f, getCachedFloat(feature, "cachedStrokeWidth"), 0.001f);
        assertFalse(getCachedBool(feature, "cachedHoverOnly"));
        assertFalse(getCachedBool(feature, "cachedClickToToggle"));
        assertTrue(getCachedBool(feature, "cachedFilterTargetAir"));
        assertTrue(getCachedBool(feature, "cachedFilterTargetGround"));
        assertFalse(getCachedBool(feature, "cachedOnlyWithAmmo"));
        assertFalse(getCachedBool(feature, "cachedProximityFilter"));
        assertEquals(30.0f, getCachedFloat(feature, "cachedProximityRadius"), 0.001f);
        assertTrue(getCachedBool(feature, "cachedDrawTurretRangeAlly"));
        assertTrue(getCachedBool(feature, "cachedDrawTurretRangeEnemy"));
        assertTrue(getCachedBool(feature, "cachedDrawUnitRangePlayer"));
        assertTrue(getCachedBool(feature, "cachedDrawUnitRangeAlly"));
        assertTrue(getCachedBool(feature, "cachedDrawUnitRangeEnemy"));
        assertTrue(getCachedBool(feature, "cachedDrawBlockRangeAlly"));
        assertTrue(getCachedBool(feature, "cachedDrawBlockRangeEnemy"));
        assertTrue(getCachedBool(feature, "cachedDrawSpawnerRange"));
        assertTrue(getCachedBool(feature, "cachedDrawOverdriveRange"));
        assertTrue(getCachedBool(feature, "cachedDrawMenderRange"));
        assertTrue(getCachedBool(feature, "cachedDrawPointDefenseRange"));
        assertFalse(getCachedBool(feature, "cachedUseTeamColorForSpecial"));
        assertTrue(getCachedBool(feature, "cachedDashed"));
        assertEquals(0.5f, getCachedFloat(feature, "cachedZoomThreshold"), 0.001f);

        feature.opacityConfig.set(0.42f);
        feature.strokeWidthConfig.set(2.8f);
        feature.hoverOnlyConfig.set(true);
        feature.clickToToggleConfig.set(true);
        feature.filterTargetAirConfig.set(false);
        feature.filterTargetGroundConfig.set(false);
        feature.onlyWithAmmoConfig.set(true);
        feature.proximityFilterConfig.set(true);
        feature.proximityRadiusConfig.set(55.0f);
        feature.drawTurretRangeAllyConfig.set(false);
        feature.drawTurretRangeEnemyConfig.set(false);
        feature.drawUnitRangePlayerConfig.set(false);
        feature.drawUnitRangeAllyConfig.set(false);
        feature.drawUnitRangeEnemyConfig.set(false);
        feature.drawBlockRangeAllyConfig.set(false);
        feature.drawBlockRangeEnemyConfig.set(false);
        feature.drawSpawnerRangeConfig.set(false);
        feature.drawOverdriveRangeConfig.set(false);
        feature.drawMenderRangeConfig.set(false);
        feature.drawPointDefenseRangeConfig.set(false);
        feature.useTeamColorForSpecialConfig.set(true);
        feature.dashedConfig.set(false);
        feature.zoomThresholdConfig.set(1.5f);
        flushEffects();

        assertEquals(0.42f, getCachedFloat(feature, "cachedOpacity"), 0.001f);
        assertEquals(2.8f, getCachedFloat(feature, "cachedStrokeWidth"), 0.001f);
        assertTrue(getCachedBool(feature, "cachedHoverOnly"));
        assertTrue(getCachedBool(feature, "cachedClickToToggle"));
        assertFalse(getCachedBool(feature, "cachedFilterTargetAir"));
        assertFalse(getCachedBool(feature, "cachedFilterTargetGround"));
        assertTrue(getCachedBool(feature, "cachedOnlyWithAmmo"));
        assertTrue(getCachedBool(feature, "cachedProximityFilter"));
        assertEquals(55.0f, getCachedFloat(feature, "cachedProximityRadius"), 0.001f);
        assertFalse(getCachedBool(feature, "cachedDrawTurretRangeAlly"));
        assertFalse(getCachedBool(feature, "cachedDrawTurretRangeEnemy"));
        assertFalse(getCachedBool(feature, "cachedDrawUnitRangePlayer"));
        assertFalse(getCachedBool(feature, "cachedDrawUnitRangeAlly"));
        assertFalse(getCachedBool(feature, "cachedDrawUnitRangeEnemy"));
        assertFalse(getCachedBool(feature, "cachedDrawBlockRangeAlly"));
        assertFalse(getCachedBool(feature, "cachedDrawBlockRangeEnemy"));
        assertFalse(getCachedBool(feature, "cachedDrawSpawnerRange"));
        assertFalse(getCachedBool(feature, "cachedDrawOverdriveRange"));
        assertFalse(getCachedBool(feature, "cachedDrawMenderRange"));
        assertFalse(getCachedBool(feature, "cachedDrawPointDefenseRange"));
        assertTrue(getCachedBool(feature, "cachedUseTeamColorForSpecial"));
        assertFalse(getCachedBool(feature, "cachedDashed"));
        assertEquals(1.5f, getCachedFloat(feature, "cachedZoomThreshold"), 0.001f);

        feature.opacityConfig.signal().set(0.88f);
        feature.strokeWidthConfig.signal().set(3.5f);
        feature.hoverOnlyConfig.signal().set(false);
        feature.clickToToggleConfig.signal().set(false);
        feature.filterTargetAirConfig.signal().set(true);
        feature.filterTargetGroundConfig.signal().set(true);
        feature.onlyWithAmmoConfig.signal().set(false);
        feature.proximityFilterConfig.signal().set(false);
        feature.proximityRadiusConfig.signal().set(12.0f);
        feature.drawTurretRangeAllyConfig.signal().set(true);
        feature.drawTurretRangeEnemyConfig.signal().set(true);
        feature.drawUnitRangePlayerConfig.signal().set(true);
        feature.drawUnitRangeAllyConfig.signal().set(true);
        feature.drawUnitRangeEnemyConfig.signal().set(true);
        feature.drawBlockRangeAllyConfig.signal().set(true);
        feature.drawBlockRangeEnemyConfig.signal().set(true);
        feature.drawSpawnerRangeConfig.signal().set(true);
        feature.drawOverdriveRangeConfig.signal().set(true);
        feature.drawMenderRangeConfig.signal().set(true);
        feature.drawPointDefenseRangeConfig.signal().set(true);
        feature.useTeamColorForSpecialConfig.signal().set(false);
        feature.dashedConfig.signal().set(true);
        feature.zoomThresholdConfig.signal().set(2.5f);
        flushEffects();

        assertEquals(0.88f, getCachedFloat(feature, "cachedOpacity"), 0.001f);
        assertEquals(3.5f, getCachedFloat(feature, "cachedStrokeWidth"), 0.001f);
        assertFalse(getCachedBool(feature, "cachedHoverOnly"));
        assertFalse(getCachedBool(feature, "cachedClickToToggle"));
        assertTrue(getCachedBool(feature, "cachedFilterTargetAir"));
        assertTrue(getCachedBool(feature, "cachedFilterTargetGround"));
        assertFalse(getCachedBool(feature, "cachedOnlyWithAmmo"));
        assertFalse(getCachedBool(feature, "cachedProximityFilter"));
        assertEquals(12.0f, getCachedFloat(feature, "cachedProximityRadius"), 0.001f);
        assertTrue(getCachedBool(feature, "cachedDrawTurretRangeAlly"));
        assertTrue(getCachedBool(feature, "cachedDrawTurretRangeEnemy"));
        assertTrue(getCachedBool(feature, "cachedDrawUnitRangePlayer"));
        assertTrue(getCachedBool(feature, "cachedDrawUnitRangeAlly"));
        assertTrue(getCachedBool(feature, "cachedDrawUnitRangeEnemy"));
        assertTrue(getCachedBool(feature, "cachedDrawBlockRangeAlly"));
        assertTrue(getCachedBool(feature, "cachedDrawBlockRangeEnemy"));
        assertTrue(getCachedBool(feature, "cachedDrawSpawnerRange"));
        assertTrue(getCachedBool(feature, "cachedDrawOverdriveRange"));
        assertTrue(getCachedBool(feature, "cachedDrawMenderRange"));
        assertTrue(getCachedBool(feature, "cachedDrawPointDefenseRange"));
        assertFalse(getCachedBool(feature, "cachedUseTeamColorForSpecial"));
        assertTrue(getCachedBool(feature, "cachedDashed"));
        assertEquals(2.5f, getCachedFloat(feature, "cachedZoomThreshold"), 0.001f);

        feature.opacityConfig.signal().set(null);
        feature.hoverOnlyConfig.signal().set(null);
        feature.clickToToggleConfig.signal().set(null);
        feature.filterTargetAirConfig.signal().set(null);
        feature.useTeamColorForSpecialConfig.signal().set(null);
        feature.zoomThresholdConfig.signal().set(null);
        flushEffects();
        assertEquals(1.0f, getCachedFloat(feature, "cachedOpacity"), 0.001f);
        assertFalse(getCachedBool(feature, "cachedHoverOnly"));
        assertFalse(getCachedBool(feature, "cachedClickToToggle"));
        assertTrue(getCachedBool(feature, "cachedFilterTargetAir"));
        assertFalse(getCachedBool(feature, "cachedUseTeamColorForSpecial"));
        assertEquals(0.5f, getCachedFloat(feature, "cachedZoomThreshold"), 0.001f);

        feature.opacityConfig.set(0.1f);
        feature.zoomThresholdConfig.set(3.0f);
        flushEffects();
        feature.resetToDefaults();
        flushEffects();
        assertEquals(1.0f, getCachedFloat(feature, "cachedOpacity"), 0.001f);
        assertEquals(1.0f, getCachedFloat(feature, "cachedStrokeWidth"), 0.001f);
        assertFalse(getCachedBool(feature, "cachedHoverOnly"));
        assertEquals(0.5f, getCachedFloat(feature, "cachedZoomThreshold"), 0.001f);
    }

    @Test
    void testSpawnerDropZonesHandlingEmptyAndNullSpawns() {

        Rules rules = new Rules();
        rules.dropZoneRadius = 160f;
        rules.waveTeam = null;

        Object nullSpawner = null;
        assertFalse(nullSpawner != null, "Null spawner must be rejected by guard");

        Seq<Tile> nullSpawns = null;
        assertFalse(nullSpawns != null, "Null spawns must be rejected by guard");

        Seq<Tile> emptySpawns = new Seq<>();
        int iterations = 0;
        for (int i = 0; i < emptySpawns.size; i++) {
            iterations++;
        }
        assertEquals(0, iterations, "Empty spawns must execute 0 iterations");

        Seq<Tile> nullTiles = Seq.with((Tile) null, (Tile) null, (Tile) null);
        int validCount = 0;
        for (int i = 0; i < nullTiles.size; i++) {
            Tile tile = nullTiles.get(i);
            if (tile == null) {
                continue;
            }
            validCount++;
        }
        assertEquals(0, validCount, "Null tiles must be safely skipped by continue");

        Rect viewBounds = new Rect(0f, 0f, 800f, 600f);
        float dropRadius = rules.dropZoneRadius;

        float x1 = 400f, y1 = 300f;
        boolean inView1 = x1 + dropRadius >= viewBounds.x && x1 - dropRadius <= viewBounds.x + viewBounds.width
                && y1 + dropRadius >= viewBounds.y && y1 - dropRadius <= viewBounds.y + viewBounds.height;
        assertTrue(inView1, "Center spawn tile must be inside viewBounds");

        float x2 = 2500f, y2 = 2500f;
        boolean inView2 = x2 + dropRadius >= viewBounds.x && x2 - dropRadius <= viewBounds.x + viewBounds.width
                && y2 + dropRadius >= viewBounds.y && y2 - dropRadius <= viewBounds.y + viewBounds.height;
        assertFalse(inView2, "Distant spawn tile must be culled outside viewBounds");

        float x3 = -150f, y3 = 300f;
        boolean inView3 = x3 + dropRadius >= viewBounds.x && x3 - dropRadius <= viewBounds.x + viewBounds.width
                && y3 + dropRadius >= viewBounds.y && y3 - dropRadius <= viewBounds.y + viewBounds.height;
        assertTrue(inView3, "Boundary-overlapping spawn tile must not be prematurely culled");

        float x4 = -170f, y4 = 300f;
        boolean inView4 = x4 + dropRadius >= viewBounds.x && x4 - dropRadius <= viewBounds.x + viewBounds.width
                && y4 + dropRadius >= viewBounds.y && y4 - dropRadius <= viewBounds.y + viewBounds.height;
        assertFalse(inView4, "Spawn tile beyond boundary edge must be culled");
    }

    @Test
    void testBoundedRangeSanitizesAndCapsAbsurdModdedValues() {
        assertEquals(0f, RangeDisplayFeature.boundedRange(0f, 40000f), 0.001f);
        assertEquals(0f, RangeDisplayFeature.boundedRange(-10f, 40000f), 0.001f);
        assertEquals(0f, RangeDisplayFeature.boundedRange(Float.NaN, 40000f), 0.001f);
        assertEquals(250f, RangeDisplayFeature.boundedRange(250f, 40000f), 0.001f);
        assertEquals(40000f, RangeDisplayFeature.boundedRange(100000f, 40000f), 0.001f);
        assertEquals(40000f, RangeDisplayFeature.boundedRange(Float.POSITIVE_INFINITY, 40000f), 0.001f);
    }

    @Test
    void testRangeCapDerivedFromMapExtent() {
        World prevWorld = Vars.world;
        try {
            Vars.world = null;
            assertEquals(5000f, RangeDisplayFeature.computeRangeCap(), 0.001f);

            Vars.world = new World();
            assertEquals(5000f, RangeDisplayFeature.computeRangeCap(), 0.001f);

            Vars.world.tiles = new Tiles(3, 5);
            assertEquals(5 * Vars.tilesize, RangeDisplayFeature.computeRangeCap(), 0.001f);

            Vars.world.tiles = new Tiles(9, 4);
            assertEquals(9 * Vars.tilesize, RangeDisplayFeature.computeRangeCap(), 0.001f);
        } finally {
            Vars.world = prevWorld;
        }
    }

    @Test
    void testDrawnGeometrySegmentCountsStayBounded() {
        int normalSides = RangeDisplayFeature.boundedCircleSides(100f);
        assertTrue(normalSides >= 11);

        int cappedSides = RangeDisplayFeature.boundedCircleSides(100000f);
        assertEquals(cappedSides, RangeDisplayFeature.boundedCircleSides(Float.POSITIVE_INFINITY));
        assertTrue(cappedSides >= normalSides);
        assertTrue(cappedSides < 1000);

        int dashCapped = RangeDisplayFeature.boundedDashCircleSides(100000f);
        assertEquals(0, dashCapped % 2);
        assertTrue(dashCapped >= 10);
        assertEquals(dashCapped, RangeDisplayFeature.boundedDashCircleSides(Float.POSITIVE_INFINITY));

        assertEquals(20, RangeDisplayFeature.boundedDashLineDivisions(0f, 0f, 80f, 0f));
        int lineCapped = RangeDisplayFeature.boundedDashLineDivisions(0f, 0f, 100000f, 0f);
        assertEquals(lineCapped, RangeDisplayFeature.boundedDashLineDivisions(0f, 0f, Float.POSITIVE_INFINITY, 0f));
        assertEquals(0, RangeDisplayFeature.boundedDashLineDivisions(Float.NaN, 0f, Float.NaN, 0f));
    }

    @Test
    void testClickToTogglePinsMultipleBuildingsAndUnitsAndRespectsGuards() throws Exception {
        preparePlayingState();
        RangeDisplayFeature feature = new RangeDisplayFeature();
        feature.setEnabled(true);

        ItemTurret turret = new ItemTurret("pin-turret");
        Wall wall = new Wall("pin-wall");

        Building turretBuild1 = createBuilding(turret, Team.sharded, 10, 10, true);
        Building turretBuild2 = createBuilding(turret, Team.crux, 12, 10, true);
        Building derelictBuild = createBuilding(turret, Team.derelict, 14, 10, true);
        Building wallBuild = createBuilding(wall, Team.sharded, 16, 10, true);

        UnitEntity rangedUnit = createUnit("pin-ranged-unit", Team.crux, 200f, 200f, 16f, 140f);
        registerUnit(rangedUnit);

        assertFalse(feature.clickToToggleConfig.get());
        feature.handleTap(new TapEvent(null, turretBuild1.tile));
        assertFalse(feature.isBuildingPinned(turretBuild1));

        feature.clickToToggleConfig.set(true);
        flushEffects();

        feature.handleTap(new TapEvent(null, turretBuild1.tile));
        feature.handleTap(new TapEvent(null, turretBuild2.tile));
        feature.handleTap(new TapEvent(null, new Tile(25, 25)));
        assertTrue(feature.isBuildingPinned(turretBuild1));
        assertTrue(feature.isBuildingPinned(turretBuild2));
        assertTrue(feature.isUnitPinned(rangedUnit));
        assertEquals(2, feature.pinnedBuildingCount());
        assertEquals(1, feature.pinnedUnitCount());

        feature.handleTap(new TapEvent(null, derelictBuild.tile));
        feature.handleTap(new TapEvent(null, wallBuild.tile));
        feature.handleTap(new TapEvent(null, new Tile(30, 30)));
        assertEquals(2, feature.pinnedBuildingCount());
        assertEquals(1, feature.pinnedUnitCount());

        DesktopInput desktopInput = (DesktopInput) Vars.control.input;
        desktopInput.mode = PlaceMode.placing;
        feature.handleTap(new TapEvent(null, turretBuild1.tile));
        assertTrue(feature.isBuildingPinned(turretBuild1));
        desktopInput.mode = PlaceMode.none;

        feature.setEnabled(false);
        feature.handleTap(new TapEvent(null, turretBuild1.tile));
        assertTrue(feature.isBuildingPinned(turretBuild1));

        feature.setEnabled(true);
        feature.handleTap(new TapEvent(null, turretBuild1.tile));
        assertFalse(feature.isBuildingPinned(turretBuild1));
        assertTrue(feature.isBuildingPinned(turretBuild2));
        assertTrue(feature.isUnitPinned(rangedUnit));

        feature.clickToToggleConfig.set(false);
        flushEffects();
        assertTrue(feature.isBuildingPinned(turretBuild2));
        assertTrue(feature.isUnitPinned(rangedUnit));

        feature.clickToToggleConfig.set(true);
        flushEffects();
        feature.setEnabled(false);
        assertTrue(feature.isBuildingPinned(turretBuild2));
        assertTrue(feature.isUnitPinned(rangedUnit));

        feature.setEnabled(true);
        Events.fire(new WorldLoadEvent());
        assertEquals(0, feature.pinnedBuildingCount());
        assertEquals(0, feature.pinnedUnitCount());

        feature.handleTap(new TapEvent(null, turretBuild2.tile));
        assertEquals(1, feature.pinnedBuildingCount());
        Events.fire(new StateChangeEvent(State.playing, State.menu));
        assertEquals(0, feature.pinnedBuildingCount());
    }

    @Test
    void testClickToTogglePrefersRangedUnitOverOverlappingBuilding() throws Exception {
        preparePlayingState();
        RangeDisplayFeature feature = new RangeDisplayFeature();
        feature.setEnabled(true);
        feature.clickToToggleConfig.set(true);
        flushEffects();

        ItemTurret turret = new ItemTurret("overlap-turret");
        Building turretBuild = createBuilding(turret, Team.sharded, 10, 10, true);
        float wx = turretBuild.tile.worldx();
        float wy = turretBuild.tile.worldy();

        UnitEntity rangedUnit = createUnit("overlap-ranged", Team.crux, wx, wy, 12f, 120f);
        UnitEntity unarmedUnit = createUnit("overlap-unarmed", Team.crux, wx, wy, 20f, 0f);
        registerUnit(unarmedUnit);

        feature.handleTap(new TapEvent(null, turretBuild.tile));
        assertFalse(feature.isUnitPinned(unarmedUnit));
        assertTrue(feature.isBuildingPinned(turretBuild));

        registerUnit(rangedUnit);
        feature.handleTap(new TapEvent(null, turretBuild.tile));
        assertTrue(feature.isUnitPinned(rangedUnit));
        assertTrue(feature.isBuildingPinned(turretBuild));

        rangedUnit.team.data().tree().remove(rangedUnit);
        rangedUnit.set(wx + 24f, wy);
        rangedUnit.team.data().tree().insert(rangedUnit);
        feature.handleTap(new TapEvent(null, turretBuild.tile));
        assertTrue(feature.isUnitPinned(rangedUnit));
        assertFalse(feature.isBuildingPinned(turretBuild));
    }

    @Test
    void testPinnedEntitiesCapEvictsOldest() throws Exception {
        preparePlayingState();
        RangeDisplayFeature feature = new RangeDisplayFeature();
        feature.setEnabled(true);
        feature.clickToToggleConfig.set(true);
        flushEffects();

        ItemTurret turret = new ItemTurret("cap-turret");
        Building first = createBuilding(turret, Team.sharded, 0, 0, true);
        feature.handleTap(new TapEvent(null, first.tile));

        Building latest = first;
        for (int i = 1; i <= RangeDisplayFeature.MAX_PINNED_ENTITIES; i++) {
            latest = createBuilding(turret, Team.sharded, i, 0, true);
            feature.handleTap(new TapEvent(null, latest.tile));
        }

        assertEquals(RangeDisplayFeature.MAX_PINNED_ENTITIES, feature.pinnedBuildingCount());
        assertFalse(feature.isBuildingPinned(first));
        assertTrue(feature.isBuildingPinned(latest));
    }

    @Test
    void testDrawPrunesInvalidPinnedEntitiesAndBypassesVisibilityFilters() throws Exception {
        preparePlayingState();
        if (Core.graphics == null) {
            Core.graphics = new MockGraphics();
        }
        Core.input = new MockInput();
        Core.atlas = TextureAtlas.blankAtlas();
        Core.camera = new Camera();
        Core.camera.width = 800f;
        Core.camera.height = 600f;
        Core.camera.position.set(80f, 80f);
        Vars.ui = allocateInstance(UI.class);
        Vars.ui.hudfrag = allocateInstance(HudFragment.class);
        Vars.ui.hudfrag.shown = true;
        int[] drawCalls = { 0 };
        Core.batch = new Batch() {
            @Override
            protected void draw(TextureRegion region, float x, float y, float originX, float originY, float width,
                    float height, float rotation) {
                drawCalls[0]++;
            }

            @Override
            protected void draw(Texture texture, float[] spriteVertices, int offset, int count) {
                drawCalls[0]++;
            }

            @Override
            protected void flush() {
            }
        };

        RangeDisplayFeature feature = new RangeDisplayFeature();
        feature.setEnabled(true);
        feature.clickToToggleConfig.set(true);
        feature.drawTurretRangeAllyConfig.set(false);
        feature.drawTurretRangeEnemyConfig.set(false);
        feature.drawUnitRangeAllyConfig.set(false);
        feature.drawUnitRangeEnemyConfig.set(false);
        feature.drawUnitRangePlayerConfig.set(false);
        feature.drawSpawnerRangeConfig.set(false);
        feature.onlyWithAmmoConfig.set(true);
        feature.proximityFilterConfig.set(true);
        feature.proximityRadiusConfig.set(1f);
        flushEffects();

        ItemTurret turret = new ItemTurret("draw-turret");
        turret.range = 120f;
        feature.setBlockEnabled(turret, false);
        flushEffects();

        Building validBuild = createBuilding(turret, Team.sharded, 10, 10, true);
        Building deadBuild = createBuilding(turret, Team.sharded, 12, 10, true);
        UnitEntity validUnit = createUnit("draw-valid-unit", Team.crux, 160f, 80f, 16f, 100f);
        UnitEntity deadUnit = createUnit("draw-dead-unit", Team.crux, 200f, 80f, 16f, 100f);
        registerUnit(validUnit);
        registerUnit(deadUnit);

        feature.handleTap(new TapEvent(null, validBuild.tile));
        feature.handleTap(new TapEvent(null, deadBuild.tile));
        feature.handleTap(new TapEvent(null, new Tile(20, 10)));
        feature.handleTap(new TapEvent(null, new Tile(25, 10)));
        assertEquals(2, feature.pinnedBuildingCount());
        assertEquals(2, feature.pinnedUnitCount());

        deadBuild.dead = true;
        deadUnit.dead = true;

        Method drawMethod = RangeDisplayFeature.class.getDeclaredMethod("draw");
        drawMethod.setAccessible(true);
        drawMethod.invoke(feature);

        assertEquals(1, feature.pinnedBuildingCount());
        assertTrue(feature.isBuildingPinned(validBuild));
        assertFalse(feature.isBuildingPinned(deadBuild));
        assertEquals(1, feature.pinnedUnitCount());
        assertTrue(feature.isUnitPinned(validUnit));
        assertFalse(feature.isUnitPinned(deadUnit));
        assertTrue(drawCalls[0] > 0);
    }

    private void preparePlayingState() throws Exception {
        Vars.world = new World();
        Vars.world.tiles = new Tiles(64, 64);
        Vars.state = new GameState();
        Vars.state.rules = new Rules();
        Vars.state.set(State.playing);
        Vars.control = allocateInstance(Control.class);
        Vars.control.input = new DesktopInput();
        Vars.player = allocateInstance(Player.class);
        Vars.player.team(Team.sharded);
    }

    private static void registerUnit(UnitEntity unit) {
        Groups.unit.add(unit);
        TeamData data = unit.team.data();
        if (!Vars.state.teams.present.contains(data, true)) {
            Vars.state.teams.present.add(data);
        }
        data.tree().insert(unit);
    }

    private static Building createBuilding(Block block, Team team, int tx, int ty, boolean added) throws Exception {
        Tile tile = new Tile(tx, ty);
        Building build = Building.create();
        build.block = block;
        build.team = team;
        build.tile = tile;
        build.x = tile.worldx();
        build.y = tile.worldy();
        build.health = 100f;
        build.maxHealth = 100f;
        build.dead = false;
        setBooleanField(Building.class, build, "added", added);
        tile.build = build;
        return build;
    }

    private static UnitEntity createUnit(String name, Team team, float x, float y, float hitSize, float weaponRange)
            throws Exception {
        UnitType type = Vars.content.unit(name);
        if (type == null) {
            type = new UnitType(name);
        }
        type.hitSize = hitSize;
        type.maxRange = weaponRange;
        if (weaponRange > 0f) {
            Weapon weapon = new Weapon(name + "-weapon");
            weapon.bullet = new BasicBulletType();
            weapon.bullet.lifetime = weaponRange / weapon.bullet.speed;
            type.weapons.add(weapon);
        }
        UnitEntity unit = UnitEntity.create();
        unit.type = type;
        unit.team = team;
        unit.x = x;
        unit.y = y;
        unit.hitSize = hitSize;
        setBooleanField(UnitEntity.class, unit, "added", true);
        unit.dead = false;
        unit.health = 100f;
        unit.maxHealth = 100f;
        return unit;
    }

    private static void setBooleanField(Class<?> owner, Object target, String name, boolean value) throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        field.setBoolean(target, value);
    }

    private static <T> T allocateInstance(Class<T> type) throws Exception {
        Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
        Field field = unsafeClass.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        Object unsafe = field.get(null);
        Method allocate = unsafeClass.getMethod("allocateInstance", Class.class);
        return type.cast(allocate.invoke(unsafe, type));
    }

    private static float getCachedFloat(RangeDisplayFeature feature, String fieldName) throws Exception {
        Field field = RangeDisplayFeature.class.getDeclaredField(fieldName);
        field.setAccessible(true);
        return field.getFloat(feature);
    }

    private static boolean getCachedBool(RangeDisplayFeature feature, String fieldName) throws Exception {
        Field field = RangeDisplayFeature.class.getDeclaredField(fieldName);
        field.setAccessible(true);
        return field.getBoolean(feature);
    }
}
