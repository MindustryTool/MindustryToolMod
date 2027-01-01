package mindustrytool.features.autoplay.tasks;

import static solim.UI.*;

import arc.Core;
import arc.graphics.Color;
import arc.math.geom.Position;
import arc.math.geom.Vec2;
import arc.scene.style.TextureRegionDrawable;
import arc.struct.Queue;
import arc.util.Nullable;
import mindustry.Vars;
import mindustry.entities.units.BuildPlan;
import mindustry.game.Team;
import mindustry.entities.units.WeaponMount;
import mindustry.gen.Groups;
import mindustry.gen.Icon;
import mindustry.gen.Player;
import mindustry.gen.Unit;
import mindustrytool.components.FileIcon;
import mindustrytool.components.WebStyles;
import mindustrytool.features.autoplay.AutoplayFeature;
import solim.config.ConfigValue;
import solim.reactive.Readable;
import solim.reactive.Signal;

public class FollowAssistTask implements AutoplayTask {

    public static final String ID = "follow-assist";

    private static final TrackedBuildPlans assistedPlans = new TrackedBuildPlans();

    private final ConfigValue<String> targetPlayerName;
    private final Signal<String> status = Signal.of(Core.bundle.get("feature.autoplay.status.idle"));
    private final FollowAI ai = new FollowAI();

    public static boolean isAssistedPlan(@Nullable BuildPlan plan) {
        return assistedPlans.contains(plan);
    }

    public static void untrackAssistedPlan(@Nullable BuildPlan plan) {
        assistedPlans.untrack(plan);
    }

    public static void clearAssistedPlans(@Nullable Unit unit) {
        assistedPlans.clear(unit);
    }

    public static void pruneAssistedPlans(@Nullable Unit unit) {
        if (assistedPlans.isEmpty()) {
            return;
        }
        assistedPlans.cleanStale(unit);
        if (unit == null) {
            return;
        }
        for (int i = assistedPlans.size() - 1; i >= 0; i--) {
            if (!TeammateBuildPlans.isActiveUncontested(unit.team, assistedPlans.get(i))) {
                assistedPlans.removeAt(unit, i);
            }
        }
    }

    private static BuildPlan clonePlan(BuildPlan source) {
        BuildPlan copy = source.breaking
                ? new BuildPlan(source.x, source.y)
                : new BuildPlan(source.x, source.y, source.rotation, source.block, source.config);
        copy.breaking = source.breaking;
        return copy;
    }

    private static @Nullable BuildPlan findPlanAt(Queue<BuildPlan> plans, BuildPlan target) {
        for (int i = 0; i < plans.size; i++) {
            BuildPlan plan = plans.get(i);
            if (plan != null && plan.samePos(target)) {
                return plan;
            }
        }
        return null;
    }

    public FollowAssistTask(AutoplayFeature feature) {
        this.targetPlayerName = feature.configGroup().stringValue("follow-assist.target-player", "");
    }

    @Override
    public String getId() {
        return ID;
    }

    @Override
    public String getName() {
        return Core.bundle.get("feature.autoplay.task.follow-assist");
    }

    @Override
    public TextureRegionDrawable getIcon() {
        return FileIcon.of("users.png", Icon.players);
    }

    @Override
    public Readable<String> status() {
        return status;
    }

    private boolean isActiveBuilder(Player p, Team team) {
        return p != Vars.player && p.team() == team && p.unit() != null && !p.unit().dead
                && (p.unit().activelyBuilding() || !p.unit().plans.isEmpty());
    }

    @Override
    public void onStop(@Nullable Unit unit) {
        clearAssistedPlans(unit);
        ai.following = null;
    }

    @Override
    public boolean update(Unit unit) {
        if (!Vars.net.active() || Groups.player.size() <= 1) {
            onStop(unit);
            status.set(Core.bundle.get("feature.autoplay.status.singleplayer"));
            return false;
        }

        String preferredName = targetPlayerName.get();
        Player target = preferredName != null && !preferredName.trim().isEmpty()
                ? Groups.player.find(p -> p != Vars.player && p.team() == unit.team && preferredName.equals(p.name)
                        && p.unit() != null && !p.unit().dead)
                : null;

        if (target == null) {
            target = Groups.player.find(p -> isActiveBuilder(p, unit.team));
        }

        if (target == null) {
            onStop(unit);
            status.set(Core.bundle.get("feature.autoplay.status.no-active-builders"));
            return false;
        }

        ai.following = target.unit();
        status.set(Core.bundle.format("feature.autoplay.status.following", target.name));
        return true;
    }

    @Override
    public BaseAutoplayAI getAI() {
        return ai;
    }

    @Override
    public boolean hasSettings() {
        return true;
    }

    @Override
    public void buildSettings(AutoplayFeature feature) {
        column().props(growX(), gap(unit(1))).children(() -> {
            text(Core.bundle.get("feature.autoplay.settings.follow-assist.select-player"))
                    .props(color(WebStyles.Colors.GHOST_FG), growX(), left());

            wrap().props(gap(unit(1)), left()).children(() -> {
                Readable<Boolean> anyChecked = targetPlayerName.signal()
                        .map(name -> name == null || name.trim().isEmpty());
                button(() -> targetPlayerName.set(""))
                        .props(checked(anyChecked), style(WebStyles.filterChipText()), paddingX(unit(2)),
                                height(unit(8)), prefHeight(unit(8)))
                        .children(() -> text(Core.bundle.get("feature.autoplay.settings.follow-assist.any-builder"))
                                .props(color(anyChecked.map(c -> c ? Color.white : Color.gray))));

                for (Player p : Groups.player) {
                    if (p == Vars.player || p.team() != Vars.player.team()) {
                        continue;
                    }
                    String pName = p.name;
                    Readable<Boolean> playerChecked = targetPlayerName.signal().map(name -> pName.equals(name));
                    button(() -> targetPlayerName.set(pName))
                            .props(checked(playerChecked), style(WebStyles.filterChipText()), paddingX(unit(2)),
                                    height(unit(8)), prefHeight(unit(8)))
                            .children(() -> text(pName)
                                    .props(color(playerChecked.map(c -> c ? Color.white : Color.gray))));
                }
            });
        });
    }

    public static class FollowAI extends BaseAutoplayAI {
        public @Nullable Unit following;
        private final Vec2 tempTarget = new Vec2();

        @Override
        public void updateMovement() {
            if (unit == null) {
                return;
            }
            if (following == null || !following.isAdded() || following.dead()) {
                clearAssistedPlans(unit);
                following = null;
                return;
            }
            pruneAssistedPlans(unit);

            if (assistBuilding()) {
                return;
            }

            if (following.isShooting && following.mounts.length > 0) {
                for (WeaponMount mount : following.mounts) {
                    if (mount.target != null) {
                        target = mount.target;
                        float range = unit.type.range * 0.8f;
                        moveTo(target, Math.max(range, 20f));
                        unit.lookAt(target);
                        unit.aim(target);
                        unit.controlWeapons(unit.within(target, unit.type.range));
                        return;
                    }
                }
            }

            if (following.mineTile != null && following.mineTile.drop() != null
                    && unit.canMine(following.mineTile.drop())) {
                moveTo(following.mineTile, unit.type.mineRange / 2f, 20f);
                if (unit.within(following.mineTile, unit.type.mineRange) && unit.validMine(following.mineTile)) {
                    unit.mineTile = following.mineTile;
                    return;
                }
            }

            moveTo(following, following.type.hitSize + unit.type.hitSize / 2f + 40f);
        }

        private boolean assistBuilding() {
            if (following == null || !following.activelyBuilding() || !unit.canBuild()) {
                return false;
            }
            BuildPlan plan = following.buildPlan();
            if (plan == null || TeammateBuildPlans.isOpposing(unit.team, plan)) {
                return false;
            }
            BuildPlan existing = findPlanAt(unit.plans, plan);
            if (existing == null) {
                BuildPlan copy = clonePlan(plan);
                assistedPlans.track(copy);
                unit.plans.addFirst(copy);
            } else if (isAssistedPlan(existing) && unit.plans.first() != existing) {
                unit.plans.remove(existing, true);
                unit.plans.addFirst(existing);
            }
            Position target = plan.tile() != null ? plan.tile()
                    : tempTarget.set(plan.x * Vars.tilesize, plan.y * Vars.tilesize);
            float range = Math.min(unit.type.buildRange - 20f, 100f);
            moveTo(target, Math.max(range - 10f, 20f), 20f);
            return true;
        }
    }
}
