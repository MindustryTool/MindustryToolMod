package mindustrytool.features.autoplay.tasks;

import arc.struct.Seq;
import arc.util.Nullable;
import mindustry.Vars;
import mindustry.entities.units.BuildPlan;
import mindustry.game.Team;
import mindustry.gen.Groups;
import mindustry.gen.Player;
import mindustry.gen.Unit;

public final class TeammateBuildPlans {

    private TeammateBuildPlans() {
    }

    public static boolean isBreaking(@Nullable Team team, BuildPlan plan) {
        return isBreaking(team, plan.x, plan.y);
    }

    public static boolean isBreaking(@Nullable Team team, int x, int y) {
        if (team == null || Groups.player == null) {
            return false;
        }
        Seq<Player> players = Groups.player.rawSeq();
        for (int i = 0; i < players.size; i++) {
            BuildPlan other = activePlan(players.get(i), team);
            if (other != null && other.breaking && other.x == x && other.y == y) {
                return true;
            }
        }
        return false;
    }

    public static boolean isOpposing(@Nullable Team team, BuildPlan plan) {
        if (team == null || Groups.player == null) {
            return false;
        }
        Seq<Player> players = Groups.player.rawSeq();
        for (int i = 0; i < players.size; i++) {
            BuildPlan other = activePlan(players.get(i), team);
            if (other != null && other.samePos(plan) && other.breaking != plan.breaking) {
                return true;
            }
        }
        return false;
    }

    public static boolean isActiveUncontested(@Nullable Team team, BuildPlan plan) {
        if (team == null || Groups.player == null) {
            return false;
        }
        boolean matched = false;
        Seq<Player> players = Groups.player.rawSeq();
        for (int i = 0; i < players.size; i++) {
            BuildPlan other = activePlan(players.get(i), team);
            if (other == null || !other.samePos(plan)) {
                continue;
            }
            if (other.breaking != plan.breaking) {
                return false;
            }
            if (plan.breaking || (other.block == plan.block && other.rotation == plan.rotation)) {
                matched = true;
            }
        }
        return matched;
    }

    private static @Nullable BuildPlan activePlan(@Nullable Player player, @Nullable Team team) {
        if (player == null || team == null || player == Vars.player || player.team() != team || !player.isBuilder()) {
            return null;
        }
        Unit playerUnit = player.unit();
        if (playerUnit == null || playerUnit.dead || !playerUnit.activelyBuilding()) {
            return null;
        }
        return playerUnit.buildPlan();
    }
}
