package mindustrytool.features.smartupgrade;

import static org.junit.jupiter.api.Assertions.*;

import arc.Core;
import arc.math.geom.Point2;
import arc.mock.MockApplication;
import arc.mock.MockGraphics;
import arc.mock.MockSettings;
import arc.struct.Seq;
import arc.util.I18NBundle;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.core.ContentLoader;
import mindustry.core.GameState;
import mindustry.core.World;
import mindustry.entities.units.BuildPlan;
import mindustry.game.Rules;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.Tiles;
import mindustry.world.blocks.defense.Wall;
import mindustry.world.blocks.distribution.Conveyor;
import mindustry.world.blocks.distribution.DirectionBridge.DirectionBridgeBuild;
import mindustry.world.blocks.distribution.DuctBridge;
import mindustry.world.blocks.distribution.ItemBridge;
import mindustry.world.blocks.distribution.ItemBridge.ItemBridgeBuild;
import mindustry.world.blocks.environment.AirBlock;
import mindustry.world.blocks.environment.Floor;
import mindustry.world.meta.BuildVisibility;
import mindustry.world.meta.Env;
import mindustrytool.features.smartupgrade.BridgeUpgradePlanner.BridgeUpgradePlan;
import mindustrytool.features.smartupgrade.SmartUpgradeFeature.BlockGroup;
import mindustrytool.test.MindustryTestEnv;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class BridgeUpgradePlannerTest extends MindustryTestEnv {

    private ItemBridge shortItemBridge;
    private ItemBridge longItemBridge;
    private DuctBridge shortDuctBridge;
    private DuctBridge longDuctBridge;
    private Conveyor conveyor;
    private Wall wall;
    private Block air;
    private Floor floor;

    private boolean prevHeadless;

    @BeforeEach
    void setUp() {
        super.setUpMindustryTestEnv();
        prevHeadless = Vars.headless;
        Core.app = new MockApplication();
        Core.graphics = new MockGraphics();
        Core.settings = new MockSettings();
        Core.bundle = I18NBundle.createEmptyBundle();
        Vars.content = new ContentLoader();
        Vars.state = new GameState();
        Vars.state.rules = new Rules();
        Vars.state.rules.infiniteResources = true;
        Vars.state.rules.env = Env.terrestrial;
        Vars.state.rules.borderDarkness = false;
        Vars.headless = true;
        Groups.init();

        air = new AirBlock("test-air");
        air.alwaysReplace = true;
        Blocks.air = air;
        floor = new Floor("test-floor");

        shortItemBridge = createItemBridge("test-short-item-bridge", 4);
        longItemBridge = createItemBridge("test-long-item-bridge", 12);
        shortDuctBridge = createDuctBridge("test-short-duct-bridge", 4);
        longDuctBridge = createDuctBridge("test-long-duct-bridge", 12);
        conveyor = new Conveyor("test-conveyor");
        conveyor.size = 1;
        conveyor.buildType = () -> conveyor.new ConveyorBuild();
        wall = new Wall("test-wall");
        wall.size = 1;
        wall.solid = true;
        wall.buildType = () -> wall.new WallBuild();

        initWorld(24, 16);
    }

    private ItemBridge createItemBridge(String name, int range) {
        ItemBridge bridge = new ItemBridge(name);
        bridge.size = 1;
        bridge.range = range;
        bridge.hasItems = true;
        bridge.hasLiquids = false;
        bridge.buildVisibility = BuildVisibility.shown;
        bridge.placeablePlayer = true;
        bridge.alwaysUnlocked = true;
        bridge.envEnabled = Env.any;
        bridge.update = true;
        bridge.buildType = () -> bridge.new ItemBridgeBuild();
        return bridge;
    }

    private DuctBridge createDuctBridge(String name, int range) {
        DuctBridge bridge = new DuctBridge(name);
        bridge.size = 1;
        bridge.range = range;
        bridge.hasItems = true;
        bridge.hasLiquids = false;
        bridge.buildVisibility = BuildVisibility.shown;
        bridge.placeablePlayer = true;
        bridge.alwaysUnlocked = true;
        bridge.envEnabled = Env.any;
        bridge.update = true;
        bridge.buildType = () -> bridge.new DuctBridgeBuild();
        return bridge;
    }

    @AfterEach
    void tearDown() {
        Groups.clear();
        Vars.headless = prevHeadless;
        Vars.world = null;
        Vars.state = null;
        Vars.content = null;
    }

    private void initWorld(int width, int height) {
        World world = new World();
        Vars.world = world;
        world.tiles = new Tiles(width, height);
        for (int x = 0; x < width; x++) {
            for (int y = 0; y < height; y++) {
                world.tiles.set(x, y, new Tile(x, y, floor, air, air));
            }
        }
    }

    private Building place(int x, int y, Block block, int rotation) {
        Tile tile = Vars.world.tile(x, y);
        tile.setBlock(block, Team.sharded, rotation);
        return tile.build;
    }

    private void linkItemBridge(Building from, Building to) {
        ItemBridgeBuild fromBuild = (ItemBridgeBuild) from;
        ItemBridgeBuild toBuild = (ItemBridgeBuild) to;
        fromBuild.link = toBuild.pos();
        toBuild.incoming.add(fromBuild.pos());
    }

    private void markOccupied(Building from, Building to, int dirFromStartToEnd) {
        DirectionBridgeBuild fromBuild = (DirectionBridgeBuild) from;
        DirectionBridgeBuild toBuild = (DirectionBridgeBuild) to;
        toBuild.occupied[(dirFromStartToEnd + 2) % 4] = fromBuild;
    }

    private BuildPlan findPlan(Seq<BuildPlan> plans, int x, int y) {
        for (BuildPlan plan : plans) {
            if (plan.x == x && plan.y == y) {
                return plan;
            }
        }
        return null;
    }

    @Test
    void collapsesShortItemBridgeChainIntoLongItemBridgeSpan() {
        Building a = place(0, 0, shortItemBridge, 0);
        Building b = place(4, 0, shortItemBridge, 0);
        Building c = place(8, 0, shortItemBridge, 0);
        linkItemBridge(a, b);
        linkItemBridge(b, c);

        BridgeUpgradePlan plan = BridgeUpgradePlanner.plan(
                Seq.with(a, b, c), shortItemBridge, longItemBridge,
                BlockGroup.ITEM_BRIDGE, Team.sharded, false, 500);

        assertEquals(2, plan.updatedCount);
        assertEquals(1, plan.removedCount);
        assertEquals(0, plan.skippedSegments);

        BuildPlan breakMid = findPlan(plan.plans, 4, 0);
        assertNotNull(breakMid);
        assertTrue(breakMid.breaking);

        BuildPlan startPlan = findPlan(plan.plans, 0, 0);
        assertNotNull(startPlan);
        assertFalse(startPlan.breaking);
        assertEquals(longItemBridge, startPlan.block);
        assertEquals(new Point2(8, 0), startPlan.config);

        BuildPlan endPlan = findPlan(plan.plans, 8, 0);
        assertNotNull(endPlan);
        assertFalse(endPlan.breaking);
        assertEquals(longItemBridge, endPlan.block);
        assertNull(endPlan.config);
    }

    @Test
    void splitsLongItemBridgeIntoShortItemBridgesWithObstacleStepBack() {
        Building a = place(0, 0, longItemBridge, 0);
        Building b = place(10, 0, longItemBridge, 0);
        linkItemBridge(a, b);
        place(4, 0, wall, 0);

        BridgeUpgradePlan plan = BridgeUpgradePlanner.plan(
                Seq.with(a, b), longItemBridge, shortItemBridge,
                BlockGroup.ITEM_BRIDGE, Team.sharded, false, 500);

        assertEquals(4, plan.updatedCount);
        assertEquals(0, plan.removedCount);
        assertEquals(0, plan.skippedSegments);

        assertEquals(new Point2(3, 0), findPlan(plan.plans, 0, 0).config);
        assertEquals(new Point2(4, 0), findPlan(plan.plans, 3, 0).config);
        assertEquals(new Point2(3, 0), findPlan(plan.plans, 7, 0).config);
        assertNull(findPlan(plan.plans, 10, 0).config);
    }

    @Test
    void skipsSegmentWhenGapHasNoValidPlacementWithinRange() {
        Building a = place(0, 0, longItemBridge, 0);
        Building b = place(10, 0, longItemBridge, 0);
        linkItemBridge(a, b);
        for (int x = 1; x <= 4; x++) {
            place(x, 0, wall, 0);
        }

        BridgeUpgradePlan plan = BridgeUpgradePlanner.plan(
                Seq.with(a, b), longItemBridge, shortItemBridge,
                BlockGroup.ITEM_BRIDGE, Team.sharded, false, 500);

        assertEquals(0, plan.updatedCount);
        assertEquals(1, plan.skippedSegments);
        assertTrue(plan.plans.isEmpty());
    }

    @Test
    void doesNotOverwriteConveyorWhenInsertingIntermediateBridge() {
        Building a = place(0, 0, longItemBridge, 0);
        Building b = place(10, 0, longItemBridge, 0);
        linkItemBridge(a, b);
        place(4, 0, conveyor, 1);

        BridgeUpgradePlan plan = BridgeUpgradePlanner.plan(
                Seq.with(a, b), longItemBridge, shortItemBridge,
                BlockGroup.ITEM_BRIDGE, Team.sharded, false, 500);

        assertEquals(0, plan.skippedSegments);
        assertNull(findPlan(plan.plans, 4, 0));
        assertNotNull(findPlan(plan.plans, 3, 0));
        assertEquals(new Point2(3, 0), findPlan(plan.plans, 0, 0).config);
    }

    @Test
    void convertsItemBridgeToDirectionBridgePreservingPathAndTerminalRotation() {
        Building a = place(8, 2, shortItemBridge, 0);
        Building b = place(4, 2, shortItemBridge, 0);
        Building c = place(0, 2, shortItemBridge, 0);
        linkItemBridge(a, b);
        linkItemBridge(b, c);

        BridgeUpgradePlan plan = BridgeUpgradePlanner.plan(
                Seq.with(a, b, c), shortItemBridge, longDuctBridge,
                BlockGroup.ITEM_BRIDGE, Team.sharded, false, 500);

        assertEquals(2, plan.updatedCount);
        assertEquals(1, plan.removedCount);
        assertEquals(0, plan.skippedSegments);
        assertTrue(findPlan(plan.plans, 4, 2).breaking);

        BuildPlan startPlan = findPlan(plan.plans, 8, 2);
        assertEquals(2, startPlan.rotation);
        assertNull(startPlan.config);

        BuildPlan endPlan = findPlan(plan.plans, 0, 2);
        assertEquals(2, endPlan.rotation);
        assertNull(endPlan.config);
    }

    @Test
    void convertsDirectionBridgeToItemBridgeAndCollapsesPassThrough() {
        Building a = place(0, 0, shortDuctBridge, 0);
        Building b = place(4, 0, shortDuctBridge, 0);
        Building c = place(8, 0, shortDuctBridge, 0);
        markOccupied(a, b, 0);
        markOccupied(b, c, 0);

        BridgeUpgradePlan plan = BridgeUpgradePlanner.plan(
                Seq.with(a, b, c), shortDuctBridge, longItemBridge,
                BlockGroup.ITEM_BRIDGE, Team.sharded, false, 500);

        assertEquals(2, plan.updatedCount);
        assertEquals(1, plan.removedCount);
        assertEquals(0, plan.skippedSegments);
        assertTrue(findPlan(plan.plans, 4, 0).breaking);
        assertEquals(new Point2(8, 0), findPlan(plan.plans, 0, 0).config);
        assertNull(findPlan(plan.plans, 8, 0).config);
    }

    @Test
    void pinsCornerAndEmitsCornerAnchorOnce() {
        Building a = place(0, 0, shortItemBridge, 0);
        Building b = place(4, 0, shortItemBridge, 0);
        Building c = place(4, 4, shortItemBridge, 0);
        linkItemBridge(a, b);
        linkItemBridge(b, c);

        BridgeUpgradePlan plan = BridgeUpgradePlanner.plan(
                Seq.with(a, b, c), shortItemBridge, longItemBridge,
                BlockGroup.ITEM_BRIDGE, Team.sharded, false, 500);

        assertEquals(3, plan.updatedCount);
        assertEquals(0, plan.removedCount);
        assertEquals(0, plan.skippedSegments);
        assertEquals(3, plan.plans.size);
        assertEquals(new Point2(4, 0), findPlan(plan.plans, 0, 0).config);
        assertEquals(new Point2(0, 4), findPlan(plan.plans, 4, 0).config);
        assertNull(findPlan(plan.plans, 4, 4).config);
    }

    @Test
    void pinsIntermediateBridgeWithFeedingConveyorButCollapsesPastParallelConveyor() {
        Building a = place(0, 0, shortItemBridge, 0);
        Building b = place(4, 0, shortItemBridge, 0);
        Building c = place(8, 0, shortItemBridge, 0);
        linkItemBridge(a, b);
        linkItemBridge(b, c);

        place(4, 1, conveyor, 3);
        BridgeUpgradePlan pinnedPlan = BridgeUpgradePlanner.plan(
                Seq.with(a, b, c), shortItemBridge, longItemBridge,
                BlockGroup.ITEM_BRIDGE, Team.sharded, false, 500);
        assertEquals(0, pinnedPlan.removedCount);
        assertEquals(3, pinnedPlan.updatedCount);

        place(4, 1, conveyor, 0);
        BridgeUpgradePlan collapsedPlan = BridgeUpgradePlanner.plan(
                Seq.with(a, b, c), shortItemBridge, longItemBridge,
                BlockGroup.ITEM_BRIDGE, Team.sharded, false, 500);
        assertEquals(1, collapsedPlan.removedCount);
        assertEquals(2, collapsedPlan.updatedCount);
        assertTrue(findPlan(collapsedPlan.plans, 4, 0).breaking);
    }

    @Test
    void pinsMergeBridge() {
        Building a1 = place(0, 4, shortItemBridge, 0);
        Building a2 = place(4, 0, shortItemBridge, 0);
        Building merge = place(4, 4, shortItemBridge, 0);
        Building end = place(8, 4, shortItemBridge, 0);
        linkItemBridge(a1, merge);
        linkItemBridge(a2, merge);
        linkItemBridge(merge, end);

        BridgeUpgradePlan plan = BridgeUpgradePlanner.plan(
                Seq.with(a1, a2, merge, end), shortItemBridge, longItemBridge,
                BlockGroup.ITEM_BRIDGE, Team.sharded, false, 500);

        assertEquals(4, plan.updatedCount);
        assertEquals(0, plan.removedCount);
        assertEquals(new Point2(4, 0), findPlan(plan.plans, 4, 4).config);
    }

    @Test
    void skipsDirectionBridgeJumpOverUnrelatedCrossingSameBlock() {
        Building a = place(0, 0, shortItemBridge, 0);
        Building b = place(6, 0, shortItemBridge, 0);
        linkItemBridge(a, b);
        place(3, 0, longDuctBridge, 1);

        BridgeUpgradePlan plan = BridgeUpgradePlanner.plan(
                Seq.with(a, b), shortItemBridge, longDuctBridge,
                BlockGroup.ITEM_BRIDGE, Team.sharded, false, 500);

        assertEquals(0, plan.updatedCount);
        assertEquals(1, plan.skippedSegments);
        assertTrue(plan.plans.isEmpty());
    }

    @Test
    void propagatesSkippedSegmentAcrossCornerWithoutTouchingSeparateSegment() {
        Building a = place(0, 0, longItemBridge, 0);
        Building corner = place(4, 0, longItemBridge, 0);
        Building blockedEnd = place(4, 10, longItemBridge, 0);
        linkItemBridge(a, corner);
        linkItemBridge(corner, blockedEnd);
        for (int y = 1; y <= 4; y++) {
            place(4, y, wall, 0);
        }

        Building otherStart = place(12, 0, longItemBridge, 0);
        Building otherEnd = place(16, 0, longItemBridge, 0);
        linkItemBridge(otherStart, otherEnd);

        BridgeUpgradePlan plan = BridgeUpgradePlanner.plan(
                Seq.with(a, corner, blockedEnd, otherStart, otherEnd),
                longItemBridge, shortItemBridge,
                BlockGroup.ITEM_BRIDGE, Team.sharded, false, 500);

        assertEquals(2, plan.updatedCount);
        assertEquals(2, plan.skippedSegments);
        assertNull(findPlan(plan.plans, 0, 0));
        assertNull(findPlan(plan.plans, 4, 0));
        assertNotNull(findPlan(plan.plans, 12, 0));
        assertNotNull(findPlan(plan.plans, 16, 0));
    }

    @Test
    void respectsOnlySameTypeBoundary() {
        Building a = place(0, 0, shortItemBridge, 0);
        Building b = place(4, 0, shortItemBridge, 0);
        Building c = place(8, 0, shortDuctBridge, 0);
        linkItemBridge(a, b);
        ((ItemBridgeBuild) b).link = c.pos();

        BridgeUpgradePlan plan = BridgeUpgradePlanner.plan(
                Seq.with(a, b, c), shortItemBridge, longItemBridge,
                BlockGroup.ITEM_BRIDGE, Team.sharded, true, 500);

        assertEquals(2, plan.updatedCount);
        assertEquals(0, plan.removedCount);
        assertNotNull(findPlan(plan.plans, 0, 0));
        assertNotNull(findPlan(plan.plans, 4, 0));
        assertNull(findPlan(plan.plans, 8, 0));
    }

    @Test
    void respectsMaxUpdatesAtomicallyPerSegment() {
        Building a = place(0, 0, shortItemBridge, 0);
        Building b = place(4, 0, shortItemBridge, 0);
        Building c = place(8, 0, shortItemBridge, 0);
        linkItemBridge(a, b);
        linkItemBridge(b, c);

        BridgeUpgradePlan capped = BridgeUpgradePlanner.plan(
                Seq.with(a, b, c), shortItemBridge, longItemBridge,
                BlockGroup.ITEM_BRIDGE, Team.sharded, false, 2);

        assertEquals(0, capped.updatedCount);
        assertEquals(0, capped.removedCount);
        assertTrue(capped.plans.isEmpty());
    }

    @Test
    void traversesAcrossConveyorsAndOccupiedIncomingLinksWhenTraverseBridgesEnabled() {
        SmartUpgradeFeature feature = new SmartUpgradeFeature();
        feature.traverseBridgesConfig.set(true);
        flushEffects();

        Building a = place(0, 0, shortDuctBridge, 0);
        Building b = place(3, 0, shortDuctBridge, 0);
        markOccupied(a, b, 0);
        place(4, 0, conveyor, 0);
        Building c = place(5, 0, shortDuctBridge, 0);
        Building d = place(8, 0, shortDuctBridge, 0);
        markOccupied(c, d, 0);

        Seq<Building> fromReceiving = feature.collectConnectedBridges(
                d.tile, BlockGroup.ITEM_BRIDGE, Team.sharded);
        assertEquals(4, fromReceiving.size);
        assertTrue(fromReceiving.contains(a, true));
        assertTrue(fromReceiving.contains(b, true));
        assertTrue(fromReceiving.contains(c, true));
        assertTrue(fromReceiving.contains(d, true));

        feature.traverseBridgesConfig.set(false);
        flushEffects();

        Seq<Building> withoutConveyorTraversal = feature.collectConnectedBridges(
                d.tile, BlockGroup.ITEM_BRIDGE, Team.sharded);
        assertEquals(2, withoutConveyorTraversal.size);
        assertTrue(withoutConveyorTraversal.contains(c, true));
        assertTrue(withoutConveyorTraversal.contains(d, true));
        assertFalse(withoutConveyorTraversal.contains(a, true));
    }
}
