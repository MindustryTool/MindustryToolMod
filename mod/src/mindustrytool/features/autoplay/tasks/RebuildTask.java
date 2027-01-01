package mindustrytool.features.autoplay.tasks;

import arc.Core;
import arc.math.geom.Position;
import arc.math.geom.Vec2;
import arc.scene.style.TextureRegionDrawable;
import arc.struct.Queue;
import arc.util.Nullable;
import mindustry.Vars;
import mindustry.entities.units.BuildPlan;
import mindustry.game.Teams.BlockPlan;
import mindustry.game.Teams.TeamData;
import mindustry.gen.Building;
import mindustry.gen.Icon;
import mindustry.gen.Unit;
import mindustry.type.ItemStack;
import mindustry.world.Build;
import mindustrytool.components.FileIcon;
import solim.reactive.Readable;
import solim.reactive.Signal;

public class RebuildTask implements AutoplayTask {

    public static final String ID = "rebuild";

    private static final TrackedBuildPlans rebuildPlans = new TrackedBuildPlans();

    public static void registerRebuildPlan(BuildPlan plan) {
        rebuildPlans.track(plan);
    }

    public static boolean isRebuildPlan(@Nullable BuildPlan plan) {
        return rebuildPlans.contains(plan);
    }

    public static void cleanStalePlans(@Nullable Unit unit) {
        rebuildPlans.cleanStale(unit);
    }

    public static void cancelBrokenRebuildPlans(@Nullable Unit unit) {
        if (rebuildPlans.isEmpty() || unit == null || unit.team == null) {
            return;
        }
        rebuildPlans.cleanStale(unit);
        TeamData data = unit.team.data();
        Queue<BlockPlan> teamPlans = data != null ? data.plans : null;
        for (int i = rebuildPlans.size() - 1; i >= 0; i--) {
            BuildPlan plan = rebuildPlans.get(i);
            if (!plan.breaking && TeammateBuildPlans.isBreaking(unit.team, plan)) {
                rebuildPlans.removeAt(unit, i);
                removeTeamPlanAt(teamPlans, plan.x, plan.y);
            }
        }
    }

    private static void removeTeamPlanAt(@Nullable Queue<BlockPlan> teamPlans, int x, int y) {
        if (teamPlans == null) {
            return;
        }
        for (int i = teamPlans.size - 1; i >= 0; i--) {
            BlockPlan existing = teamPlans.get(i);
            if (existing != null && existing.x == x && existing.y == y) {
                teamPlans.removeIndex(i);
            }
        }
    }

    private final Signal<String> status = Signal.of(Core.bundle.get("feature.autoplay.status.idle"));
    private final RebuildAI ai = new RebuildAI();

    @Override
    public String getId() {
        return ID;
    }

    @Override
    public String getName() {
        return Core.bundle.get("feature.autoplay.task.rebuild");
    }

    @Override
    public TextureRegionDrawable getIcon() {
        return FileIcon.of("refresh-cw.png", Icon.hammer);
    }

    @Override
    public Readable<String> status() {
        return status;
    }

    @Override
    public void maintainPlans(Unit unit) {
        cancelBrokenRebuildPlans(unit);
    }

    @Override
    public boolean update(Unit unit) {
        if (!unit.canBuild()) {
            status.set(Core.bundle.get("feature.autoplay.status.cannot-build"));
            return false;
        }

        cancelBrokenRebuildPlans(unit);

        BuildPlan current = unit.buildPlan();
        if (current != null && isRebuildPlan(current)) {
            status.set(Core.bundle.get("feature.autoplay.status.rebuilding"));
            return true;
        }

        if (unit.team.data() == null) {
            status.set(Core.bundle.get("feature.autoplay.status.no-build-plans"));
            return false;
        }

        Queue<BlockPlan> plans = unit.team.data().plans;
        if (plans == null || plans.isEmpty()) {
            status.set(Core.bundle.get("feature.autoplay.status.no-build-plans"));
            return false;
        }

        Building core = unit.closestCore();

        BlockPlan bestPlan = null;
        int bestIndex = -1;
        float minDst = Float.MAX_VALUE;
        int affordable = 0;

        for (int i = 0; i < plans.size; i++) {
            BlockPlan plan = plans.get(i);
            if (plan == null) {
                continue;
            }

            if (canAffordPlan(core, plan)) {
                affordable++;
                if (!Build.validPlace(plan.block, unit.team, plan.x, plan.y, plan.rotation)) {
                    continue;
                }
                float dst = unit.dst2(plan.x * Vars.tilesize, plan.y * Vars.tilesize);
                if (dst < minDst) {
                    minDst = dst;
                    bestPlan = plan;
                    bestIndex = i;
                }
            }
        }

        if (bestPlan == null) {
            boolean blocked = affordable > 0;
            status.set(Core.bundle.get(blocked ? "feature.autoplay.status.cannot-place"
                    : "feature.autoplay.status.lacking-materials"));
            return false;
        }

        if (bestIndex > 0) {
            plans.removeIndex(bestIndex);
            plans.addFirst(bestPlan);
        }

        status.set(Core.bundle.get("feature.autoplay.status.rebuilding"));
        return true;
    }

    private static boolean canAffordPlan(@Nullable Building core, @Nullable BlockPlan plan) {
        if (plan == null || core == null || plan.block == null) {
            return false;
        }
        if (plan.block.requirements == null) {
            return true;
        }
        for (ItemStack stack : plan.block.requirements) {
            if (core.items.get(stack.item) < Math.min(stack.amount, 50)) {
                return false;
            }
        }
        return true;
    }

    @Override
    public BaseAutoplayAI getAI() {
        return ai;
    }

    public static class RebuildAI extends BaseAutoplayAI {
        private final Vec2 tempTarget = new Vec2();

        @Override
        public void updateMovement() {
            if (unit == null || unit.team.data() == null) {
                return;
            }
            cancelBrokenRebuildPlans(unit);
            Queue<BlockPlan> plans = unit.team.data().plans;
            if (plans == null) {
                return;
            }
            if (unit.buildPlan() == null && !plans.isEmpty()) {
                BlockPlan block = plans.first();

                if (Vars.world.tile(block.x, block.y) != null && Vars.world.tile(block.x, block.y).block() == block.block) {
                    plans.removeFirst();
                } else if (TeammateBuildPlans.isBreaking(unit.team, block.x, block.y)) {
                    plans.removeFirst();
                } else if (Build.validPlace(block.block, unit.team(), block.x, block.y, block.rotation)) {
                    BuildPlan bp = new BuildPlan(block.x, block.y, block.rotation, block.block, block.config);
                    registerRebuildPlan(bp);
                    unit.addBuild(bp);
                    plans.addLast(plans.removeFirst());
                } else {
                    plans.addLast(plans.removeFirst());
                }
            }

            BuildPlan req = unit.buildPlan();
            if (req != null) {
                Position target = req.tile() != null ? req.tile() : tempTarget.set(req.x * Vars.tilesize, req.y * Vars.tilesize);
                float range = Math.min(unit.type.buildRange - 20f, 100f);
                moveTo(target, Math.max(range - 10f, 20f), 20f);
            }
        }
    }
}
