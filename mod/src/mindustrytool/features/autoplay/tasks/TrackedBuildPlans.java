package mindustrytool.features.autoplay.tasks;

import arc.struct.Seq;
import arc.util.Nullable;
import mindustry.entities.units.BuildPlan;
import mindustry.gen.Unit;

public final class TrackedBuildPlans {

    private final Seq<BuildPlan> plans = new Seq<>();

    public boolean isEmpty() {
        return plans.isEmpty();
    }

    public int size() {
        return plans.size;
    }

    public BuildPlan get(int index) {
        return plans.get(index);
    }

    public void track(BuildPlan plan) {
        if (!plans.contains(plan, true)) {
            plans.add(plan);
        }
    }

    public void untrack(@Nullable BuildPlan plan) {
        if (plan != null) {
            plans.remove(plan, true);
        }
    }

    public boolean contains(@Nullable BuildPlan plan) {
        return plan != null && plans.contains(plan, true);
    }

    public void cleanStale(@Nullable Unit unit) {
        if (plans.isEmpty()) {
            return;
        }
        if (unit == null || unit.plans == null) {
            plans.clear();
            return;
        }
        for (int i = plans.size - 1; i >= 0; i--) {
            if (!unit.plans.contains(plans.get(i), true)) {
                plans.remove(i);
            }
        }
    }

    public void removeAt(@Nullable Unit unit, int index) {
        BuildPlan plan = plans.remove(index);
        if (unit != null && unit.plans != null) {
            unit.plans.remove(plan, true);
        }
    }

    public void clear(@Nullable Unit unit) {
        if (plans.isEmpty()) {
            return;
        }
        if (unit != null && unit.plans != null) {
            for (int i = plans.size - 1; i >= 0; i--) {
                unit.plans.remove(plans.get(i), true);
            }
        }
        plans.clear();
    }
}
