package mindustrytool.features.smartupgrade;

import static org.junit.jupiter.api.Assertions.*;

import arc.Core;
import arc.graphics.g2d.TextureRegion;
import arc.mock.MockApplication;
import arc.mock.MockGraphics;
import arc.mock.MockSettings;
import arc.scene.style.TextureRegionDrawable;
import arc.struct.Seq;
import arc.util.I18NBundle;
import mindustry.Vars;
import mindustry.core.ContentLoader;
import mindustry.gen.Icon;
import mindustry.world.Block;
import mindustry.world.blocks.defense.Wall;
import mindustry.world.blocks.distribution.BufferedItemBridge;
import mindustry.world.blocks.distribution.Conveyor;
import mindustry.world.blocks.distribution.DirectionBridge;
import mindustry.world.blocks.distribution.DirectionLiquidBridge;
import mindustry.world.blocks.distribution.Duct;
import mindustry.world.blocks.distribution.DuctBridge;
import mindustry.world.blocks.distribution.DuctRouter;
import mindustry.world.blocks.distribution.ItemBridge;
import mindustry.world.blocks.distribution.Junction;
import mindustry.world.blocks.distribution.MassDriver;
import mindustry.world.blocks.distribution.OverflowDuct;
import mindustry.world.blocks.distribution.OverflowGate;
import mindustry.world.blocks.distribution.Router;
import mindustry.world.blocks.distribution.Sorter;
import mindustry.world.blocks.distribution.StackConveyor;
import mindustry.world.blocks.liquid.Conduit;
import mindustry.world.blocks.liquid.LiquidBridge;
import mindustry.world.blocks.liquid.LiquidJunction;
import mindustry.world.blocks.liquid.LiquidRouter;
import mindustry.world.blocks.production.BeamDrill;
import mindustry.world.blocks.production.Drill;
import mindustry.world.meta.BuildVisibility;
import mindustrytool.features.smartupgrade.UpgradeTopology.BlockGroup;
import mindustrytool.test.MindustryTestEnv;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class SmartUpgradeFeatureTest extends MindustryTestEnv {

    @BeforeEach
    void setUp() {
        super.setUpMindustryTestEnv();
        Core.app = new MockApplication();
        Core.graphics = new MockGraphics();
        Core.settings = new MockSettings();
        if (Core.bundle == null) {
            Core.bundle = I18NBundle.createEmptyBundle();
        }
        if (Icon.up == null) {
            Icon.up = new TextureRegionDrawable(new TextureRegion());
        }
        if (Icon.warning == null) {
            Icon.warning = new TextureRegionDrawable(new TextureRegion());
        }
        if (Icon.refresh == null) {
            Icon.refresh = new TextureRegionDrawable(new TextureRegion());
        }
        if (Icon.left == null) {
            Icon.left = new TextureRegionDrawable(new TextureRegion());
        }
        Vars.content = new ContentLoader();
    }

    @Test
    void testConfigMutationsAndReset() {
        SmartUpgradeFeature feature = new SmartUpgradeFeature();

        feature.maxUpdatesConfig.set(1000);
        feature.triggerModeConfig.set(SmartUpgradeFeature.MODE_PERSISTENT);
        feature.onlySameTypeConfig.set(true);
        feature.traverseBridgesConfig.set(false);
        flushEffects();

        assertEquals(1000, feature.maxUpdatesConfig.get());
        assertEquals(SmartUpgradeFeature.MODE_PERSISTENT, feature.triggerModeConfig.get());
        assertFalse(feature.isOneShot());
        assertTrue(feature.onlySameTypeConfig.get());
        assertFalse(feature.traverseBridgesConfig.get());

        feature.resetToDefaults();

        assertEquals(500, feature.maxUpdatesConfig.get());
        assertEquals(SmartUpgradeFeature.MODE_ONE_SHOT, feature.triggerModeConfig.get());
        assertTrue(feature.isOneShot());
        assertFalse(feature.onlySameTypeConfig.get());
        assertTrue(feature.traverseBridgesConfig.get());
    }

    @Test
    void testQuickAccessArmsAndAutoEnables() {
        SmartUpgradeFeature feature = new SmartUpgradeFeature();

        assertFalse(feature.isEnabled());
        assertFalse(feature.isArmed());

        feature.onQuickAccessClick();

        assertTrue(feature.isEnabled());
        assertTrue(feature.isArmed());
        assertEquals(Boolean.TRUE, feature.quickAccessHighlight().peek());

        feature.onQuickAccessClick();

        assertTrue(feature.isEnabled());
        assertFalse(feature.isArmed());
        assertEquals(Boolean.FALSE, feature.quickAccessHighlight().peek());

        feature.disarm();
        assertFalse(feature.isArmed());
    }

    @Test
    void testBlockGroupClassification() {
        assertEquals(BlockGroup.CONVEYOR, UpgradeTopology.getGroup(new Conveyor("test-bg-conveyor")));
        assertEquals(BlockGroup.CONVEYOR, UpgradeTopology.getGroup(new StackConveyor("test-bg-stack-conveyor")));
        assertEquals(BlockGroup.CONVEYOR, UpgradeTopology.getGroup(new Duct("test-bg-duct")));

        assertEquals(BlockGroup.CONDUIT, UpgradeTopology.getGroup(new Conduit("test-bg-conduit")));

        assertEquals(BlockGroup.ITEM_BRIDGE, UpgradeTopology.getGroup(new ItemBridge("test-bg-item-bridge")));
        assertEquals(BlockGroup.ITEM_BRIDGE,
                UpgradeTopology.getGroup(new BufferedItemBridge("test-bg-buffered-bridge")));
        assertEquals(BlockGroup.ITEM_BRIDGE, UpgradeTopology.getGroup(new DuctBridge("test-bg-duct-bridge")));

        assertEquals(BlockGroup.LIQUID_BRIDGE, UpgradeTopology.getGroup(new LiquidBridge("test-bg-liquid-bridge")));
        assertEquals(BlockGroup.LIQUID_BRIDGE,
                UpgradeTopology.getGroup(new DirectionLiquidBridge("test-bg-dir-liquid-bridge")));

        DirectionBridge moddedItemBridge = new DirectionBridge("test-bg-mod-item-dir-bridge");
        moddedItemBridge.hasItems = true;
        moddedItemBridge.hasLiquids = false;
        assertEquals(BlockGroup.ITEM_BRIDGE, UpgradeTopology.getGroup(moddedItemBridge));

        DirectionBridge moddedLiquidBridge = new DirectionBridge("test-bg-mod-liquid-dir-bridge");
        moddedLiquidBridge.hasItems = false;
        moddedLiquidBridge.hasLiquids = true;
        assertEquals(BlockGroup.LIQUID_BRIDGE, UpgradeTopology.getGroup(moddedLiquidBridge));

        DirectionBridge moddedDefaultBridge = new DirectionBridge("test-bg-mod-default-dir-bridge");
        moddedDefaultBridge.hasItems = false;
        moddedDefaultBridge.hasLiquids = false;
        assertEquals(BlockGroup.ITEM_BRIDGE, UpgradeTopology.getGroup(moddedDefaultBridge));

        assertEquals(BlockGroup.NONE, UpgradeTopology.getGroup(new MassDriver("test-bg-mass-driver")));
        assertEquals(BlockGroup.WALL, UpgradeTopology.getGroup(new Wall("test-bg-wall")));
        assertEquals(BlockGroup.DRILL, UpgradeTopology.getGroup(new Drill("test-bg-drill")));
        assertEquals(BlockGroup.DRILL, UpgradeTopology.getGroup(new BeamDrill("test-bg-beam-drill")));
        assertEquals(BlockGroup.NONE, UpgradeTopology.getGroup(new Router("test-bg-router")));
        assertEquals(BlockGroup.NONE, UpgradeTopology.getGroup(null));
    }

    @Test
    void testUpgradeCandidates() {
        Conveyor conv1 = new Conveyor("cand-conv-1");
        conv1.size = 1;
        conv1.buildVisibility = BuildVisibility.shown;
        Conveyor conv2 = new Conveyor("cand-conv-2");
        conv2.size = 1;
        conv2.buildVisibility = BuildVisibility.shown;
        Conveyor hiddenConv = new Conveyor("cand-conv-hidden");
        hiddenConv.size = 1;
        hiddenConv.buildVisibility = BuildVisibility.hidden;
        Conveyor convLarge = new Conveyor("cand-conv-large");
        convLarge.size = 2;
        convLarge.buildVisibility = BuildVisibility.shown;
        Wall wall = new Wall("cand-wall-1");
        wall.size = 1;
        wall.buildVisibility = BuildVisibility.shown;

        Seq<Block> candidates = UpgradeTopology.getUpgradeCandidates(conv1);
        assertEquals(1, candidates.size);
        assertEquals(conv2, candidates.first());
        assertFalse(candidates.contains(hiddenConv));

        assertTrue(UpgradeTopology.getUpgradeCandidates(wall).isEmpty());
        assertTrue(UpgradeTopology.getUpgradeCandidates(null).isEmpty());
    }

    @Test
    void testBridgeUpgradeCandidates() {
        ItemBridge bridge1 = new ItemBridge("cand-item-bridge-1");
        bridge1.size = 1;
        bridge1.buildVisibility = BuildVisibility.shown;
        BufferedItemBridge bridge2 = new BufferedItemBridge("cand-item-bridge-2");
        bridge2.size = 1;
        bridge2.buildVisibility = BuildVisibility.shown;

        Seq<Block> bridgeCandidates = UpgradeTopology.getUpgradeCandidates(bridge1);
        assertEquals(1, bridgeCandidates.size);
        assertEquals(bridge2, bridgeCandidates.first());
    }

    @Test
    void testShouldDeleteOnlySameTypeEnabled() {
        Conveyor start = new Conveyor("del-same-start");
        BlockGroup group = UpgradeTopology.getGroup(start);

        assertTrue(UpgradeTopology.shouldDeleteBlock(start, group, start, true, true));
        assertFalse(UpgradeTopology.shouldDeleteBlock(start, group, new Conveyor("del-same-other"), true, true));
        assertFalse(UpgradeTopology.shouldDeleteBlock(start, group, new Duct("del-same-duct"), true, true));
        assertFalse(UpgradeTopology.shouldDeleteBlock(start, group, new Router("del-same-router"), true, true));
        assertFalse(UpgradeTopology.shouldDeleteBlock(start, group, new Junction("del-same-junction"), true, true));
        assertFalse(UpgradeTopology.shouldDeleteBlock(start, group, new Wall("del-same-wall"), true, true));
        assertFalse(UpgradeTopology.shouldDeleteBlock(start, group, null, true, true));
    }

    @Test
    void testShouldDeleteSameGroupAnySize() {
        Wall smallWall = new Wall("del-size-small");
        smallWall.size = 1;
        Wall largeWall = new Wall("del-size-large");
        largeWall.size = 2;
        Drill smallDrill = new Drill("del-size-drill-small");
        smallDrill.size = 1;
        Drill largeDrill = new Drill("del-size-drill-large");
        largeDrill.size = 2;

        assertTrue(UpgradeTopology.shouldDeleteBlock(smallWall, BlockGroup.WALL, largeWall, false, false));
        assertTrue(UpgradeTopology.shouldDeleteBlock(largeWall, BlockGroup.WALL, smallWall, false, false));
        assertTrue(UpgradeTopology.shouldDeleteBlock(smallDrill, BlockGroup.DRILL, largeDrill, false, false));

        Conveyor start = new Conveyor("del-size-start");
        BlockGroup conveyorGroup = UpgradeTopology.getGroup(start);
        assertTrue(UpgradeTopology.shouldDeleteBlock(start, conveyorGroup, new StackConveyor("del-size-stack"), false, false));
        assertTrue(UpgradeTopology.shouldDeleteBlock(start, conveyorGroup, new Duct("del-size-duct"), false, false));
        assertFalse(UpgradeTopology.shouldDeleteBlock(start, conveyorGroup, smallWall, false, false));
    }

    @Test
    void testShouldDeleteTraverseBridgesOffExcludesConnectors() {
        Conveyor start = new Conveyor("del-off-start");
        BlockGroup conveyorGroup = UpgradeTopology.getGroup(start);

        assertFalse(UpgradeTopology.shouldDeleteBlock(start, conveyorGroup, new Router("del-off-router"), false, false));
        assertFalse(UpgradeTopology.shouldDeleteBlock(start, conveyorGroup, new Junction("del-off-junction"), false, false));
        assertFalse(UpgradeTopology.shouldDeleteBlock(start, conveyorGroup, new ItemBridge("del-off-bridge"), false, false));
        assertFalse(UpgradeTopology.shouldDeleteBlock(start, conveyorGroup, new Sorter("del-off-sorter"), false, false));
        assertFalse(UpgradeTopology.shouldDeleteBlock(start, conveyorGroup, new OverflowGate("del-off-overflow"), false, false));
        assertFalse(UpgradeTopology.shouldDeleteBlock(start, conveyorGroup, new DuctRouter("del-off-duct-router"), false, false));
        assertFalse(UpgradeTopology.shouldDeleteBlock(start, conveyorGroup, new OverflowDuct("del-off-duct-overflow"), false, false));

        Conduit conduitStart = new Conduit("del-off-conduit-start");
        BlockGroup conduitGroup = UpgradeTopology.getGroup(conduitStart);
        assertFalse(UpgradeTopology.shouldDeleteBlock(conduitStart, conduitGroup, new LiquidRouter("del-off-liq-router"), false, false));
        assertFalse(UpgradeTopology.shouldDeleteBlock(conduitStart, conduitGroup, new LiquidJunction("del-off-liq-junction"), false, false));
        assertFalse(UpgradeTopology.shouldDeleteBlock(conduitStart, conduitGroup, new LiquidBridge("del-off-liq-bridge"), false, false));
    }

    @Test
    void testShouldDeleteTraverseBridgesOnIncludesConnectors() {
        Conveyor start = new Conveyor("del-on-start");
        BlockGroup conveyorGroup = UpgradeTopology.getGroup(start);

        assertTrue(UpgradeTopology.shouldDeleteBlock(start, conveyorGroup, new Router("del-on-router"), false, true));
        assertTrue(UpgradeTopology.shouldDeleteBlock(start, conveyorGroup, new Junction("del-on-junction"), false, true));
        assertTrue(UpgradeTopology.shouldDeleteBlock(start, conveyorGroup, new ItemBridge("del-on-bridge"), false, true));
        assertTrue(UpgradeTopology.shouldDeleteBlock(start, conveyorGroup, new Sorter("del-on-sorter"), false, true));
        assertTrue(UpgradeTopology.shouldDeleteBlock(start, conveyorGroup, new OverflowGate("del-on-overflow"), false, true));
        assertTrue(UpgradeTopology.shouldDeleteBlock(start, conveyorGroup, new DuctRouter("del-on-duct-router"), false, true));
        assertTrue(UpgradeTopology.shouldDeleteBlock(start, conveyorGroup, new OverflowDuct("del-on-duct-overflow"), false, true));

        Conduit conduitStart = new Conduit("del-on-conduit-start");
        BlockGroup conduitGroup = UpgradeTopology.getGroup(conduitStart);

        assertTrue(UpgradeTopology.shouldDeleteBlock(conduitStart, conduitGroup, new LiquidRouter("del-on-liq-router"), false, true));
        assertTrue(UpgradeTopology.shouldDeleteBlock(conduitStart, conduitGroup, new LiquidJunction("del-on-liq-junction"), false, true));
        assertTrue(UpgradeTopology.shouldDeleteBlock(conduitStart, conduitGroup, new LiquidBridge("del-on-liq-bridge"), false, true));
        assertTrue(UpgradeTopology.shouldDeleteBlock(conduitStart, conduitGroup,
                new DirectionLiquidBridge("del-on-dir-liq-bridge"), false, true));

        assertFalse(UpgradeTopology.shouldDeleteBlock(start, conveyorGroup, new Wall("del-on-wall"), false, true));
        assertFalse(UpgradeTopology.shouldDeleteBlock(start, conveyorGroup, new Conduit("del-on-conduit"), false, true));
        assertFalse(UpgradeTopology.shouldDeleteBlock(conduitStart, conduitGroup, new Conveyor("del-on-conveyor"), false, true));
        assertFalse(UpgradeTopology.shouldDeleteBlock(conduitStart, conduitGroup, new Router("del-on-conduit-router"), false, true));

        DirectionBridge moddedItemBridge = new DirectionBridge("del-on-mod-item-dir-bridge");
        moddedItemBridge.hasItems = true;
        moddedItemBridge.hasLiquids = false;
        assertTrue(UpgradeTopology.shouldDeleteBlock(start, conveyorGroup, moddedItemBridge, false, true));
        assertTrue(UpgradeTopology.isConveyorTraversable(moddedItemBridge));

        DirectionBridge moddedLiquidBridge = new DirectionBridge("del-on-mod-liquid-dir-bridge");
        moddedLiquidBridge.hasItems = false;
        moddedLiquidBridge.hasLiquids = true;
        assertTrue(UpgradeTopology.shouldDeleteBlock(conduitStart, conduitGroup, moddedLiquidBridge, false, true));
        assertTrue(UpgradeTopology.isConduitTraversable(moddedLiquidBridge));

        assertTrue(UpgradeTopology.shouldDeleteBlock(moddedItemBridge, BlockGroup.ITEM_BRIDGE,
                new ItemBridge("del-on-item-bridge-target"), false, true));
        assertFalse(UpgradeTopology.shouldDeleteBlock(moddedItemBridge, BlockGroup.ITEM_BRIDGE,
                new Conveyor("del-on-item-bridge-conveyor"), false, true));
        assertFalse(UpgradeTopology.shouldDeleteBlock(moddedItemBridge, BlockGroup.ITEM_BRIDGE,
                new Router("del-on-item-bridge-router"), false, true));
        assertFalse(UpgradeTopology.shouldDeleteBlock(moddedLiquidBridge, BlockGroup.LIQUID_BRIDGE,
                new Conduit("del-on-liq-bridge-conduit"), false, true));
    }

    @Test
    void testShouldDeleteNullSafety() {
        Conveyor start = new Conveyor("del-null-start");
        assertFalse(UpgradeTopology.shouldDeleteBlock(null, BlockGroup.CONVEYOR, start, false, true));
        assertFalse(UpgradeTopology.shouldDeleteBlock(start, BlockGroup.NONE, start, false, true));
        assertFalse(UpgradeTopology.shouldDeleteBlock(start, null, start, false, true));
    }
}
