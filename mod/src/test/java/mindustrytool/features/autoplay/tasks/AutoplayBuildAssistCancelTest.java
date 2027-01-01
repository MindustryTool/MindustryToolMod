package mindustrytool.features.autoplay.tasks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import arc.Core;
import arc.struct.Queue;
import arc.util.I18NBundle;
import arc.util.Nullable;
import mindustry.Vars;
import mindustry.core.ContentLoader;
import mindustry.core.GameState;
import mindustry.core.World;
import mindustry.entities.units.BuildPlan;
import mindustry.game.Rules;
import mindustry.game.Team;
import mindustry.game.Teams.BlockPlan;
import mindustry.gen.Groups;
import mindustry.gen.Player;
import mindustry.gen.UnitEntity;
import mindustry.net.Net;
import mindustry.type.UnitType;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.Tiles;
import mindustry.world.blocks.environment.Floor;
import mindustry.world.blocks.storage.CoreBlock;
import mindustrytool.test.MindustryTestEnv;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AutoplayBuildAssistCancelTest extends MindustryTestEnv {

    private static Block wallBlock;
    private static Block otherBlock;
    private static Block airBlock;
    private static Floor airFloor;
    private static UnitType builderType;

    private TestUnit localUnit;
    private Player localPlayer;
    private @Nullable I18NBundle previousBundle;
    private @Nullable Net previousNet;
    private boolean previousHeadless;

    @BeforeAll
    static void initContent() {
        if (Vars.content == null) {
            Vars.content = new ContentLoader();
        }
        builderType = new UnitType("test-builder");
        builderType.buildSpeed = 1f;
        builderType.buildRange = 200f;
        builderType.speed = 1f;
        builderType.hitSize = 8f;
        builderType.flying = true;

        wallBlock = new Block("test-wall");
        wallBlock.rotate = true;
        wallBlock.id = (short) Vars.content.blocks().size;
        Vars.content.handleContent(wallBlock);

        otherBlock = new Block("test-other");
        otherBlock.rotate = false;
        otherBlock.id = (short) Vars.content.blocks().size;
        Vars.content.handleContent(otherBlock);

        airBlock = new Block("test-air");
        airBlock.id = (short) Vars.content.blocks().size;
        Vars.content.handleContent(airBlock);

        airFloor = new Floor("test-floor");
        airFloor.id = (short) Vars.content.blocks().size;
        Vars.content.handleContent(airFloor);
    }

    @BeforeEach
    void setUp() {
        previousBundle = Core.bundle;
        previousNet = Vars.net;
        previousHeadless = Vars.headless;
        if (Core.bundle == null) {
            Core.bundle = I18NBundle.createEmptyBundle();
        }
        Vars.headless = true;
        Vars.net = new Net(null);
        Groups.init();
        Vars.state = new GameState();
        Vars.state.rules = new Rules();
        Vars.world = new World();
        Vars.world.tiles = new Tiles(20, 20);
        for (int x = 0; x < 20; x++) {
            for (int y = 0; y < 20; y++) {
                Vars.world.tiles.set(x, y, new Tile(x, y, airFloor, airFloor, airBlock));
            }
        }

        localUnit = createUnit(Team.sharded);
        localPlayer = createPlayer(Team.sharded, localUnit);
        Vars.player = localPlayer;
        Groups.player.add(localPlayer);
        Team.sharded.data().plans.clear();
    }

    @AfterEach
    void tearDown() {
        FollowAssistTask.clearAssistedPlans(localUnit);
        localUnit.plans.clear();
        RebuildTask.cleanStalePlans(localUnit);
        Team.sharded.data().plans.clear();
        Groups.player.clear();
        Vars.player = null;
        Vars.net = previousNet;
        Vars.headless = previousHeadless;
        Core.bundle = previousBundle;
    }

    @Test
    void followAssistClonesPlanAndDropsWhenFollowedCancels() {
        TestUnit allyUnit = createUnit(Team.sharded);
        Player ally = createPlayer(Team.sharded, allyUnit);
        Groups.player.add(ally);

        BuildPlan allyPlan = new BuildPlan(5, 5, 1, wallBlock, null);
        allyUnit.plans.addFirst(allyPlan);
        allyUnit.building = true;

        FollowAssistTask.FollowAI ai = new FollowAssistTask.FollowAI();
        ai.unit(localUnit);
        ai.following = allyUnit;
        ai.updateMovement();

        assertEquals(1, localUnit.plans.size);
        BuildPlan copied = localUnit.plans.first();
        assertNotSame(allyPlan, copied);
        assertTrue(FollowAssistTask.isAssistedPlan(copied));
        assertFalse(copied.breaking);
        assertEquals(5, copied.x);
        assertEquals(5, copied.y);
        assertEquals(1, copied.rotation);
        assertSame(wallBlock, copied.block);

        allyUnit.plans.clear();
        allyUnit.building = false;
        ai.updateMovement();

        assertEquals(0, localUnit.plans.size);
        assertFalse(FollowAssistTask.isAssistedPlan(copied));
    }

    @Test
    void followAssistKeepsPlanWhileAnotherAlliedPlayerBuildsIt() {
        TestUnit allyAUnit = createUnit(Team.sharded);
        Player allyA = createPlayer(Team.sharded, allyAUnit);
        TestUnit allyBUnit = createUnit(Team.sharded);
        Player allyB = createPlayer(Team.sharded, allyBUnit);
        Groups.player.add(allyA);
        Groups.player.add(allyB);

        BuildPlan planA = new BuildPlan(4, 6, 0, wallBlock, null);
        BuildPlan planB = new BuildPlan(4, 6, 0, wallBlock, null);
        allyAUnit.plans.addFirst(planA);
        allyAUnit.building = true;
        allyBUnit.plans.addFirst(planB);
        allyBUnit.building = true;

        FollowAssistTask.FollowAI ai = new FollowAssistTask.FollowAI();
        ai.unit(localUnit);
        ai.following = allyAUnit;
        ai.updateMovement();

        assertEquals(1, localUnit.plans.size);
        BuildPlan assisted = localUnit.plans.first();

        allyAUnit.plans.clear();
        allyAUnit.building = false;
        ai.updateMovement();

        assertEquals(1, localUnit.plans.size);
        assertSame(assisted, localUnit.plans.first());

        allyBUnit.plans.clear();
        allyBUnit.building = false;
        ai.updateMovement();

        assertEquals(0, localUnit.plans.size);
    }

    @Test
    void followAssistIgnoresEnemyPlayersAndDropsOnTeammateBreakOrChange() {
        TestUnit allyUnit = createUnit(Team.sharded);
        Player ally = createPlayer(Team.sharded, allyUnit);
        TestUnit enemyUnit = createUnit(Team.crux);
        Player enemy = createPlayer(Team.crux, enemyUnit);
        TestUnit breakerUnit = createUnit(Team.sharded);
        Player breaker = createPlayer(Team.sharded, breakerUnit);
        Groups.player.add(ally);
        Groups.player.add(enemy);
        Groups.player.add(breaker);

        allyUnit.plans.addFirst(new BuildPlan(7, 7, 0, wallBlock, null));
        allyUnit.building = true;

        FollowAssistTask.FollowAI ai = new FollowAssistTask.FollowAI();
        ai.unit(localUnit);
        ai.following = allyUnit;
        ai.updateMovement();
        assertEquals(1, localUnit.plans.size);

        BuildPlan enemyBreak = new BuildPlan(7, 7);
        enemyBreak.breaking = true;
        enemyUnit.plans.addFirst(enemyBreak);
        enemyUnit.building = true;
        ai.updateMovement();
        assertEquals(1, localUnit.plans.size);

        enemyUnit.plans.clear();
        enemyUnit.building = false;
        BuildPlan teammateBreak = new BuildPlan(7, 7);
        teammateBreak.breaking = true;
        breakerUnit.plans.addFirst(teammateBreak);
        breakerUnit.building = true;
        ai.updateMovement();
        assertEquals(0, localUnit.plans.size);

        ai.updateMovement();
        assertEquals(0, localUnit.plans.size);

        breakerUnit.plans.clear();
        breakerUnit.building = false;
        ai.updateMovement();
        assertEquals(1, localUnit.plans.size);

        allyUnit.plans.clear();
        allyUnit.plans.addFirst(new BuildPlan(7, 7, 2, wallBlock, null));
        ai.updateMovement();
        assertEquals(1, localUnit.plans.size);
        assertEquals(2, localUnit.plans.first().rotation);

        allyUnit.plans.clear();
        allyUnit.plans.addFirst(new BuildPlan(7, 7, 0, otherBlock, null));
        ai.updateMovement();
        assertEquals(1, localUnit.plans.size);
        assertSame(otherBlock, localUnit.plans.first().block);
    }

    @Test
    void followAssistHandlesBreakingPlansSymmetrically() {
        TestUnit allyUnit = createUnit(Team.sharded);
        Player ally = createPlayer(Team.sharded, allyUnit);
        TestUnit builderUnit = createUnit(Team.sharded);
        Player builder = createPlayer(Team.sharded, builderUnit);
        Groups.player.add(ally);
        Groups.player.add(builder);

        BuildPlan allyBreak = new BuildPlan(3, 4);
        allyBreak.breaking = true;
        allyUnit.plans.addFirst(allyBreak);
        allyUnit.building = true;

        FollowAssistTask.FollowAI ai = new FollowAssistTask.FollowAI();
        ai.unit(localUnit);
        ai.following = allyUnit;
        ai.updateMovement();

        assertEquals(1, localUnit.plans.size);
        assertTrue(localUnit.plans.first().breaking);

        builderUnit.plans.addFirst(new BuildPlan(3, 4, 0, wallBlock, null));
        builderUnit.building = true;
        ai.updateMovement();
        assertEquals(0, localUnit.plans.size);

        builderUnit.plans.clear();
        builderUnit.building = false;
        ai.updateMovement();
        assertEquals(1, localUnit.plans.size);

        allyUnit.plans.clear();
        allyUnit.building = false;
        ai.updateMovement();
        assertEquals(0, localUnit.plans.size);
    }

    @Test
    void personalPlansAreNeverClaimedOrClearedAndSelfBuildIgnoresAssistedPlans() {
        BuildPlan personalPlan = new BuildPlan(8, 8, 0, wallBlock, null);
        localUnit.plans.addFirst(personalPlan);

        TestUnit allyUnit = createUnit(Team.sharded);
        Player ally = createPlayer(Team.sharded, allyUnit);
        Groups.player.add(ally);
        allyUnit.plans.addFirst(new BuildPlan(8, 8, 0, wallBlock, null));
        allyUnit.building = true;

        FollowAssistTask.FollowAI ai = new FollowAssistTask.FollowAI();
        ai.unit(localUnit);
        ai.following = allyUnit;
        ai.updateMovement();

        assertEquals(1, localUnit.plans.size);
        assertSame(personalPlan, localUnit.plans.first());
        assertFalse(FollowAssistTask.isAssistedPlan(personalPlan));

        allyUnit.plans.clear();
        allyUnit.building = false;
        ai.updateMovement();

        assertEquals(1, localUnit.plans.size);
        assertSame(personalPlan, localUnit.plans.first());

        localUnit.plans.clear();
        allyUnit.plans.addFirst(new BuildPlan(9, 9, 0, wallBlock, null));
        allyUnit.building = true;
        ai.updateMovement();
        assertEquals(1, localUnit.plans.size);
        assertTrue(FollowAssistTask.isAssistedPlan(localUnit.plans.first()));

        SelfBuildTask selfBuildTask = new SelfBuildTask();
        assertFalse(selfBuildTask.update(localUnit));

        localUnit.plans.addLast(personalPlan);
        FollowAssistTask.clearAssistedPlans(localUnit);
        assertEquals(1, localUnit.plans.size);
        assertSame(personalPlan, localUnit.plans.first());
    }

    @Test
    void rebuildTaskCancelsImmediatelyOnTeammateBreakAndDuringFollowAssistPreemption() {
        Queue<BlockPlan> teamPlans = Team.sharded.data().plans;
        teamPlans.add(new BlockPlan(10, 10, (short) 0, wallBlock, null));
        BuildPlan rebuildPlan = new BuildPlan(10, 10, 0, wallBlock, null);
        RebuildTask.registerRebuildPlan(rebuildPlan);
        localUnit.plans.addFirst(rebuildPlan);

        TestUnit enemyUnit = createUnit(Team.crux);
        Player enemy = createPlayer(Team.crux, enemyUnit);
        BuildPlan enemyBreak = new BuildPlan(10, 10);
        enemyBreak.breaking = true;
        enemyUnit.plans.addFirst(enemyBreak);
        enemyUnit.building = true;
        Groups.player.add(enemy);

        RebuildTask.cancelBrokenRebuildPlans(localUnit);
        assertEquals(1, localUnit.plans.size);
        assertEquals(1, teamPlans.size);

        TestUnit allyUnit = createUnit(Team.sharded);
        Player ally = createPlayer(Team.sharded, allyUnit);
        BuildPlan allyBreak = new BuildPlan(10, 10);
        allyBreak.breaking = true;
        allyUnit.plans.addFirst(allyBreak);
        allyUnit.building = true;
        Groups.player.add(ally);

        RebuildTask rebuildTask = new RebuildTask();
        rebuildTask.maintainPlans(localUnit);
        FollowAssistTask.FollowAI followAi = new FollowAssistTask.FollowAI();
        followAi.unit(localUnit);
        followAi.following = allyUnit;
        followAi.updateMovement();

        assertEquals(0, teamPlans.size);
        assertFalse(RebuildTask.isRebuildPlan(rebuildPlan));
        assertEquals(1, localUnit.plans.size);
        assertTrue(localUnit.plans.first().breaking);
        assertTrue(FollowAssistTask.isAssistedPlan(localUnit.plans.first()));

        FollowAssistTask.clearAssistedPlans(localUnit);
        teamPlans.add(new BlockPlan(12, 12, (short) 0, wallBlock, null));
        BuildPlan secondBreak = new BuildPlan(12, 12);
        secondBreak.breaking = true;
        allyUnit.plans.clear();
        allyUnit.plans.addFirst(secondBreak);

        RebuildTask.RebuildAI rebuildAi = new RebuildTask.RebuildAI();
        rebuildAi.unit(localUnit);
        rebuildAi.updateMovement();

        assertEquals(0, teamPlans.size);
        assertEquals(0, localUnit.plans.size);
    }

    @Test
    void rebuildTaskAutonomousUpdateIgnoresTileWhenNoPlayerTouchesIt() {
        CoreBlock coreBlock = new CoreBlock("test-core");
        coreBlock.id = (short) Vars.content.blocks().size;
        Vars.content.handleContent(coreBlock);
        Queue<BlockPlan> teamPlans = Team.sharded.data().plans;
        teamPlans.add(new BlockPlan(11, 11, (short) 0, wallBlock, null));
        BuildPlan rebuildPlan = new BuildPlan(11, 11, 0, wallBlock, null);
        RebuildTask.registerRebuildPlan(rebuildPlan);
        localUnit.plans.addFirst(rebuildPlan);

        RebuildTask rebuildTask = new RebuildTask();
        assertTrue(rebuildTask.update(localUnit));
        assertEquals(1, localUnit.plans.size);
        assertEquals(1, teamPlans.size);
    }

    private static TestUnit createUnit(Team team) {
        TestUnit unit = new TestUnit();
        unit.type = builderType;
        unit.team = team;
        unit.dead = false;
        unit.elevation = 1f;
        unit.plans = new Queue<>();
        return unit;
    }

    private static Player createPlayer(Team team, TestUnit unit) {
        Player player = Player.create();
        player.team(team);
        player.unit(unit);
        return player;
    }

    private static class TestUnit extends UnitEntity {
        boolean building;

        @Override
        public float speed() {
            return type.speed;
        }

        @Override
        public boolean canBuild() {
            return true;
        }

        @Override
        public boolean activelyBuilding() {
            return building && buildPlan() != null;
        }

        @Override
        public boolean isAdded() {
            return true;
        }

        @Override
        public boolean dead() {
            return dead;
        }
    }
}
