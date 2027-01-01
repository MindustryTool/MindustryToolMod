package mindustrytool.features.smartupgrade;

import arc.func.Boolf;
import arc.struct.ObjectSet;
import arc.struct.Seq;
import arc.util.Nullable;
import mindustry.Vars;
import mindustry.entities.units.BuildPlan;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.blocks.defense.Wall;
import mindustry.world.blocks.distribution.Conveyor;
import mindustry.world.blocks.distribution.DirectionBridge;
import mindustry.world.blocks.distribution.DirectionBridge.DirectionBridgeBuild;
import mindustry.world.blocks.distribution.DirectionLiquidBridge;
import mindustry.world.blocks.distribution.Duct;
import mindustry.world.blocks.distribution.DuctBridge;
import mindustry.world.blocks.distribution.DuctRouter;
import mindustry.world.blocks.distribution.ItemBridge;
import mindustry.world.blocks.distribution.ItemBridge.ItemBridgeBuild;
import mindustry.world.blocks.distribution.Junction;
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

final class UpgradeTopology {

    enum BlockGroup {
        CONVEYOR, CONDUIT, ITEM_BRIDGE, LIQUID_BRIDGE, WALL, DRILL, NONE
    }

    private UpgradeTopology() {
    }

    static BlockGroup getGroup(@Nullable Block block) {
        if (block == null) {
            return BlockGroup.NONE;
        }
        if (block instanceof LiquidBridge || block instanceof DirectionLiquidBridge) {
            return BlockGroup.LIQUID_BRIDGE;
        }
        if (block instanceof ItemBridge || block instanceof DuctBridge) {
            return BlockGroup.ITEM_BRIDGE;
        }
        if (block instanceof DirectionBridge) {
            return block.hasLiquids && !block.hasItems
                    ? BlockGroup.LIQUID_BRIDGE
                    : BlockGroup.ITEM_BRIDGE;
        }
        if (block instanceof Conveyor || block instanceof StackConveyor || block instanceof Duct) {
            return BlockGroup.CONVEYOR;
        }
        if (block instanceof Conduit) {
            return BlockGroup.CONDUIT;
        }
        if (block instanceof Wall) {
            return BlockGroup.WALL;
        }
        if (block instanceof Drill || block instanceof BeamDrill) {
            return BlockGroup.DRILL;
        }
        return BlockGroup.NONE;
    }

    static boolean isUnlocked(@Nullable Block block) {
        if (block == null || !block.canBeBuilt()) {
            return false;
        }
        if (Vars.state == null || Vars.state.rules == null) {
            return true;
        }
        return block.unlockedNowHost()
                && block.placeablePlayer
                && block.environmentBuildable()
                && block.supportsEnv(Vars.state.rules.env);
    }

    static Seq<Block> getUpgradeCandidates(@Nullable Block currentBlock) {
        Seq<Block> candidates = new Seq<>();
        if (currentBlock == null) {
            return candidates;
        }
        BlockGroup group = getGroup(currentBlock);
        if (group == BlockGroup.NONE || Vars.content == null || Vars.content.blocks() == null) {
            return candidates;
        }
        for (Block block : Vars.content.blocks()) {
            if (block != null
                    && getGroup(block) == group
                    && block != currentBlock
                    && block.size == currentBlock.size
                    && isUnlocked(block)) {
                candidates.add(block);
            }
        }
        return candidates;
    }

    static boolean shouldDeleteBlock(
            @Nullable Block startBlock,
            @Nullable BlockGroup group,
            @Nullable Block currentBlock,
            boolean onlySameType,
            boolean traverseBridges) {
        if (startBlock == null || group == null || group == BlockGroup.NONE || currentBlock == null) {
            return false;
        }
        if (onlySameType) {
            return currentBlock == startBlock;
        }
        if (getGroup(currentBlock) == group) {
            return true;
        }
        return traverseBridges
                && ((group == BlockGroup.CONVEYOR && isConveyorTraversable(currentBlock))
                        || (group == BlockGroup.CONDUIT && isConduitTraversable(currentBlock)));
    }

    static Seq<Building> collectConnectedBridges(
            Tile startTile,
            BlockGroup group,
            Team team,
            boolean traverseBridges) {
        Seq<Building> bridges = new Seq<>();
        ObjectSet<Building> seenBridges = new ObjectSet<>();
        traverse(startTile, group, team, traverseBridges, build -> {
            if (getGroup(build.block) == group && seenBridges.add(build)) {
                bridges.add(build);
            }
            return true;
        });
        return bridges;
    }

    static Seq<BuildPlan> collectUpgradePlans(
            Tile startTile,
            Block targetBlock,
            BlockGroup group,
            Team team,
            boolean onlySameType,
            boolean traverseBridges,
            int maxUpdates) {
        Seq<BuildPlan> plans = new Seq<>();
        if (maxUpdates <= 0) {
            return plans;
        }
        Block startBlock = startTile.block();
        int targetSize = targetBlock.size;
        traverse(startTile, group, team, traverseBridges, build -> {
            Block currentBlock = build.block;
            boolean shouldUpgrade = (onlySameType ? currentBlock == startBlock : getGroup(currentBlock) == group)
                    && currentBlock.size == targetSize
                    && currentBlock != targetBlock;
            if (shouldUpgrade) {
                BuildPlan plan = new BuildPlan(build.tile.x, build.tile.y, build.rotation,
                        targetBlock, build.config());
                if (plan.placeable(team)) {
                    plans.add(plan);
                }
            }
            return plans.size < maxUpdates;
        });
        return plans;
    }

    static Seq<BuildPlan> collectDeletePlans(
            Tile startTile,
            BlockGroup group,
            Team team,
            boolean onlySameType,
            boolean traverseBridges,
            int maxUpdates) {
        Seq<BuildPlan> plans = new Seq<>();
        if (maxUpdates <= 0) {
            return plans;
        }
        Block startBlock = startTile.block();
        ObjectSet<Building> deleted = new ObjectSet<>();
        traverse(startTile, group, team, traverseBridges, build -> {
            if (shouldDeleteBlock(startBlock, group, build.block, onlySameType, traverseBridges)
                    && deleted.add(build)) {
                plans.add(new BuildPlan(build.tileX(), build.tileY()));
            }
            return plans.size < maxUpdates;
        });
        return plans;
    }

    static @Nullable Building getOutgoingBridge(Building build, BlockGroup group, Team team) {
        if (build instanceof ItemBridgeBuild) {
            ItemBridgeBuild bridgeBuild = (ItemBridgeBuild) build;
            if (bridgeBuild.link == -1 || Vars.world == null) {
                return null;
            }
            Building linked = Vars.world.build(bridgeBuild.link);
            return linked != null && linked.team == team && getGroup(linked.block) == group ? linked : null;
        }
        if (build instanceof DirectionBridgeBuild) {
            Building linked = ((DirectionBridgeBuild) build).findLink();
            return linked != null && linked.team == team && getGroup(linked.block) == group ? linked : null;
        }
        return null;
    }

    static boolean hasSideConnection(Building build, BlockGroup group) {
        if (build.proximity != null && !build.proximity.isEmpty()) {
            for (Building near : build.proximity) {
                if (isSideConnection(build, near, group)) {
                    return true;
                }
            }
            return false;
        }
        for (int i = 0; i < 4; i++) {
            if (isSideConnection(build, build.nearby(i), group)) {
                return true;
            }
        }
        return false;
    }

    static boolean isConveyorTraversable(Block block) {
        return block instanceof Junction
                || getGroup(block) == BlockGroup.ITEM_BRIDGE
                || block instanceof Router
                || block instanceof Sorter
                || block instanceof OverflowGate
                || block instanceof DuctRouter
                || block instanceof OverflowDuct;
    }

    static boolean isConduitTraversable(Block block) {
        return block instanceof LiquidJunction
                || block instanceof LiquidRouter
                || getGroup(block) == BlockGroup.LIQUID_BRIDGE;
    }

    private static void traverse(
            Tile startTile,
            BlockGroup group,
            Team team,
            boolean traverseBridges,
            Boolf<Building> visitor) {
        ObjectSet<Tile> visited = new ObjectSet<>();
        Seq<Tile> queue = new Seq<>();
        queue.add(startTile);
        visited.add(startTile);

        while (!queue.isEmpty()) {
            Tile current = queue.pop();
            if (current == null || current.build == null || current.team() != team) {
                continue;
            }
            Building build = current.build;
            if (!visitor.get(build)) {
                return;
            }
            expandNeighbors(queue, visited, build, group, team, traverseBridges);
        }
    }

    private static void expandNeighbors(
            Seq<Tile> queue,
            ObjectSet<Tile> visited,
            Building build,
            BlockGroup group,
            Team team,
            boolean traverseBridges) {
        Block block = build.block;
        if (group == BlockGroup.CONVEYOR) {
            if (isDirectionalConveyor(block)) {
                expandDirectionalBelt(queue, visited, build, group, team, traverseBridges);
            } else if (traverseBridges && (build instanceof ItemBridgeBuild || build instanceof DirectionBridgeBuild)) {
                expandBridgeLinks(queue, visited, build, group, team, traverseBridges, true);
            } else if (traverseBridges && isConveyorTraversable(block)) {
                expandAllAdjacent(queue, visited, build, group, team, traverseBridges);
            }
        } else if (group == BlockGroup.CONDUIT) {
            if (block instanceof Conduit) {
                expandDirectionalBelt(queue, visited, build, group, team, traverseBridges);
            } else if (traverseBridges && (build instanceof ItemBridgeBuild || build instanceof DirectionBridgeBuild)) {
                expandBridgeLinks(queue, visited, build, group, team, traverseBridges, true);
            } else if (traverseBridges && isConduitTraversable(block)) {
                expandAllAdjacent(queue, visited, build, group, team, traverseBridges);
            }
        } else if (group == BlockGroup.ITEM_BRIDGE || group == BlockGroup.LIQUID_BRIDGE) {
            if (getGroup(block) == group) {
                expandBridgeLinks(queue, visited, build, group, team, traverseBridges, false);
                expandBridgeAdjacent(queue, visited, build, group, team, traverseBridges);
            } else if (traverseBridges && isDirectionalBelt(block)) {
                expandDirectionalBelt(queue, visited, build, group, team, traverseBridges);
            } else if (traverseBridges && isLineConnector(block, group)) {
                expandAllAdjacent(queue, visited, build, group, team, traverseBridges);
            }
        } else if ((group == BlockGroup.WALL || group == BlockGroup.DRILL) && build.proximity != null) {
            for (Building next : build.proximity) {
                enqueueIfEligible(queue, visited, next, group, team, traverseBridges);
            }
        }
    }

    private static void expandDirectionalBelt(
            Seq<Tile> queue,
            ObjectSet<Tile> visited,
            Building build,
            BlockGroup group,
            Team team,
            boolean traverseBridges) {
        enqueueIfEligible(queue, visited, build.front(), group, team, traverseBridges);
        enqueueIfEligible(queue, visited, build.back(), group, team, traverseBridges);
        for (int i = 0; i < 4; i++) {
            Building near = build.nearby(i);
            if (near != null && near.front() == build) {
                enqueueIfEligible(queue, visited, near, group, team, traverseBridges);
            }
        }
    }

    private static void expandAllAdjacent(
            Seq<Tile> queue,
            ObjectSet<Tile> visited,
            Building build,
            BlockGroup group,
            Team team,
            boolean traverseBridges) {
        for (int i = 0; i < 4; i++) {
            enqueueIfEligible(queue, visited, build.nearby(i), group, team, traverseBridges);
        }
    }

    private static void expandBridgeAdjacent(
            Seq<Tile> queue,
            ObjectSet<Tile> visited,
            Building bridge,
            BlockGroup group,
            Team team,
            boolean traverseBridges) {
        boolean hasOutgoing = getOutgoingBridge(bridge, group, team) != null;
        if (bridge.proximity != null && !bridge.proximity.isEmpty()) {
            for (Building near : bridge.proximity) {
                enqueueBridgeAdjacent(queue, visited, bridge, near, group, team, traverseBridges, hasOutgoing);
            }
            return;
        }
        for (int i = 0; i < 4; i++) {
            enqueueBridgeAdjacent(queue, visited, bridge, bridge.nearby(i), group, team, traverseBridges, hasOutgoing);
        }
    }

    private static void enqueueBridgeAdjacent(
            Seq<Tile> queue,
            ObjectSet<Tile> visited,
            Building bridge,
            @Nullable Building near,
            BlockGroup group,
            Team team,
            boolean traverseBridges,
            boolean hasOutgoing) {
        if (near == null) {
            return;
        }
        if (getGroup(near.block) == group) {
            enqueueIfEligible(queue, visited, near, group, team, traverseBridges);
            return;
        }
        if (!traverseBridges) {
            return;
        }
        if (hasOutgoing && isDirectionalBelt(near.block) && near.front() != bridge) {
            return;
        }
        enqueueIfEligible(queue, visited, near, group, team, traverseBridges);
    }

    private static void expandBridgeLinks(
            Seq<Tile> queue,
            ObjectSet<Tile> visited,
            Building build,
            BlockGroup group,
            Team team,
            boolean traverseBridges,
            boolean includeLinkedAdjacent) {
        if (build instanceof ItemBridgeBuild) {
            ItemBridgeBuild bridgeBuild = (ItemBridgeBuild) build;
            if (Vars.world != null) {
                if (bridgeBuild.link != -1) {
                    visitBridgeEndpoint(queue, visited, Vars.world.build(bridgeBuild.link),
                            group, team, traverseBridges, includeLinkedAdjacent);
                }
                if (bridgeBuild.incoming != null) {
                    for (int i = 0; i < bridgeBuild.incoming.size; i++) {
                        visitBridgeEndpoint(queue, visited, Vars.world.build(bridgeBuild.incoming.get(i)),
                                group, team, traverseBridges, includeLinkedAdjacent);
                    }
                }
            }
        } else if (build instanceof DirectionBridgeBuild) {
            DirectionBridgeBuild bridgeBuild = (DirectionBridgeBuild) build;
            visitBridgeEndpoint(queue, visited, bridgeBuild.findLink(),
                    group, team, traverseBridges, includeLinkedAdjacent);
            if (bridgeBuild.occupied != null) {
                for (DirectionBridgeBuild src : bridgeBuild.occupied) {
                    visitBridgeEndpoint(queue, visited, src,
                            group, team, traverseBridges, includeLinkedAdjacent);
                }
            }
        }
        if (includeLinkedAdjacent) {
            expandAllAdjacent(queue, visited, build, group, team, traverseBridges);
        }
    }

    private static void visitBridgeEndpoint(
            Seq<Tile> queue,
            ObjectSet<Tile> visited,
            @Nullable Building endpoint,
            BlockGroup group,
            Team team,
            boolean traverseBridges,
            boolean includeLinkedAdjacent) {
        if (endpoint == null) {
            return;
        }
        enqueueIfEligible(queue, visited, endpoint, group, team, traverseBridges);
        if (includeLinkedAdjacent) {
            expandAllAdjacent(queue, visited, endpoint, group, team, traverseBridges);
        }
    }

    private static void enqueueIfEligible(
            Seq<Tile> queue,
            ObjectSet<Tile> visited,
            @Nullable Building target,
            BlockGroup group,
            Team team,
            boolean traverseBridges) {
        if (target == null || target.tile == null || target.team != team || target.block == null) {
            return;
        }
        Tile tile = target.tile;
        if (visited.contains(tile) || !isTraversableForGroup(target.block, group, traverseBridges)) {
            return;
        }
        visited.add(tile);
        queue.add(tile);
    }

    private static boolean isTraversableForGroup(Block block, BlockGroup group, boolean traverseBridges) {
        if (getGroup(block) == group) {
            return true;
        }
        if (!traverseBridges) {
            return false;
        }
        if (group == BlockGroup.CONVEYOR) {
            return isConveyorTraversable(block);
        }
        if (group == BlockGroup.CONDUIT) {
            return isConduitTraversable(block);
        }
        if (group == BlockGroup.ITEM_BRIDGE) {
            return isDirectionalConveyor(block) || isConveyorTraversable(block);
        }
        if (group == BlockGroup.LIQUID_BRIDGE) {
            return block instanceof Conduit || isConduitTraversable(block);
        }
        return false;
    }

    private static boolean isSideConnection(Building build, @Nullable Building near, BlockGroup group) {
        if (near == null || near.tile == null || near.block == null || getGroup(near.block) == group) {
            return false;
        }
        if (isDirectionalBelt(near.block)) {
            return near.front() == build;
        }
        if (group == BlockGroup.ITEM_BRIDGE) {
            return near.block.hasItems;
        }
        if (group == BlockGroup.LIQUID_BRIDGE) {
            return near.block.hasLiquids;
        }
        return false;
    }

    private static boolean isDirectionalConveyor(Block block) {
        return block instanceof Conveyor || block instanceof StackConveyor || block instanceof Duct;
    }

    private static boolean isDirectionalBelt(Block block) {
        return isDirectionalConveyor(block) || block instanceof Conduit;
    }

    private static boolean isLineConnector(Block block, BlockGroup group) {
        return group == BlockGroup.ITEM_BRIDGE
                ? isConveyorTraversable(block)
                : isConduitTraversable(block);
    }
}
