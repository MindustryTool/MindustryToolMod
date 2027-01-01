package mindustrytool.features.smartupgrade;

import arc.math.geom.Point2;
import arc.struct.IntSet;
import arc.struct.ObjectMap;
import arc.struct.ObjectSet;
import arc.struct.Seq;
import arc.util.Nullable;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.entities.units.BuildPlan;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.world.Build;
import mindustry.world.Tile;
import mindustry.world.blocks.distribution.DirectionBridge;
import mindustry.world.blocks.distribution.ItemBridge;
import mindustry.world.Block;
import mindustrytool.features.smartupgrade.SmartUpgradeFeature.BlockGroup;

final class BridgeUpgradePlanner {

    static final class BridgeUpgradeResult {
        final int updatedCount;
        final int removedCount;
        final int skippedSegments;

        BridgeUpgradeResult(int updatedCount, int removedCount, int skippedSegments) {
            this.updatedCount = updatedCount;
            this.removedCount = removedCount;
            this.skippedSegments = skippedSegments;
        }
    }

    static final class BridgeUpgradePlan {
        final Seq<BuildPlan> plans;
        final int updatedCount;
        final int removedCount;
        final int skippedSegments;

        BridgeUpgradePlan(Seq<BuildPlan> plans, int updatedCount, int removedCount, int skippedSegments) {
            this.plans = plans;
            this.updatedCount = updatedCount;
            this.removedCount = removedCount;
            this.skippedSegments = skippedSegments;
        }
    }

    private static final class PlannedSegment {
        final Building start;
        final Building end;
        final Seq<Building> chain;
        final Seq<Point2> anchors;
        final int dir;
        final Seq<BuildPlan> breakPlans;
        final Seq<BuildPlan> placePlans;
        final IntSet newTileCoords;

        PlannedSegment(
                Building start,
                Building end,
                Seq<Building> chain,
                Seq<Point2> anchors,
                int dir,
                Seq<BuildPlan> breakPlans,
                Seq<BuildPlan> placePlans,
                IntSet newTileCoords) {
            this.start = start;
            this.end = end;
            this.chain = chain;
            this.anchors = anchors;
            this.dir = dir;
            this.breakPlans = breakPlans;
            this.placePlans = placePlans;
            this.newTileCoords = newTileCoords;
        }

        int totalPlans() {
            return breakPlans.size + placePlans.size;
        }
    }

    private BridgeUpgradePlanner() {
    }

    static BridgeUpgradePlan plan(
            Seq<Building> bridges,
            Block startBlock,
            Block targetBlock,
            BlockGroup group,
            Team team,
            boolean onlySameType,
            int maxUpdates) {
        if (bridges.isEmpty() || targetBlock == null || maxUpdates <= 0) {
            return new BridgeUpgradePlan(new Seq<>(), 0, 0, 0);
        }

        int targetRange = getBridgeRange(targetBlock);
        int targetSize = targetBlock.size;
        boolean targetIsDirectional = targetBlock instanceof DirectionBridge;

        ObjectSet<Building> eligibleSet = new ObjectSet<>();
        for (Building bridge : bridges) {
            if (bridge != null && bridge.tile != null && bridge.team == team
                    && bridge.block.size == targetSize
                    && (!onlySameType || bridge.block == startBlock)) {
                eligibleSet.add(bridge);
            }
        }

        if (eligibleSet.isEmpty()) {
            return new BridgeUpgradePlan(new Seq<>(), 0, 0, 0);
        }

        ObjectMap<Building, Building> outgoing = new ObjectMap<>();
        ObjectMap<Building, Seq<Building>> incoming = new ObjectMap<>();

        for (Building bridge : bridges) {
            if (bridge == null || bridge.tile == null || bridge.team != team) {
                continue;
            }
            Building out = SmartUpgradeFeature.getOutgoingBridge(bridge, group, team);
            if (out != null && out != bridge) {
                outgoing.put(bridge, out);
                Seq<Building> list = incoming.get(out);
                if (list == null) {
                    list = new Seq<>();
                    incoming.put(out, list);
                }
                if (!list.contains(bridge, true)) {
                    list.add(bridge);
                }
            }
        }

        ObjectSet<Building> pinned = new ObjectSet<>();
        for (Building bridge : eligibleSet) {
            if (!isPassThrough(bridge, group, eligibleSet, outgoing, incoming)) {
                pinned.add(bridge);
            }
        }

        ensureCyclesPinned(eligibleSet, outgoing, pinned);

        Seq<PlannedSegment> plannedSegments = new Seq<>();
        Seq<Building[]> skippedPairs = new Seq<>();
        ObjectSet<Building> skippedNodes = new ObjectSet<>();
        IntSet reservedTiles = new IntSet();
        IntSet plannedAnchorCoords = new IntSet();

        for (Building start : pinned) {
            Building firstOut = outgoing.get(start);
            if (firstOut == null || !eligibleSet.contains(firstOut)) {
                continue;
            }

            Seq<Building> chain = extractChain(start, firstOut, outgoing, eligibleSet, pinned);
            if (chain.size < 2) {
                continue;
            }

            if (allMatchBlock(chain, targetBlock)) {
                continue;
            }

            Building end = chain.peek();
            PlannedSegment segment = planSegment(
                    chain,
                    targetBlock,
                    targetRange,
                    targetIsDirectional,
                    team,
                    reservedTiles,
                    plannedAnchorCoords);
            if (segment == null) {
                skippedPairs.add(new Building[]{start, end});
                for (Building node : chain) {
                    skippedNodes.add(node);
                }
            } else {
                plannedSegments.add(segment);
                reservedTiles.addAll(segment.newTileCoords);
                for (Point2 anchor : segment.anchors) {
                    plannedAnchorCoords.add(Point2.pack(anchor.x, anchor.y));
                }
            }
        }

        boolean changed = true;
        while (changed) {
            changed = false;
            for (int i = plannedSegments.size - 1; i >= 0; i--) {
                PlannedSegment seg = plannedSegments.get(i);
                if (skippedNodes.contains(seg.start) || skippedNodes.contains(seg.end)) {
                    plannedSegments.remove(i);
                    skippedPairs.add(new Building[]{seg.start, seg.end});
                    for (Building node : seg.chain) {
                        if (skippedNodes.add(node)) {
                            changed = true;
                        }
                    }
                }
            }
        }

        int skippedSegments = skippedPairs.size;

        ObjectMap<Building, Integer> incomingDirByEnd = new ObjectMap<>();
        ObjectSet<Building> hasPlannedOutgoing = new ObjectSet<>();
        ObjectSet<Building> hasAnyPlannedIncoming = new ObjectSet<>();
        for (PlannedSegment seg : plannedSegments) {
            hasPlannedOutgoing.add(seg.start);
            hasAnyPlannedIncoming.add(seg.end);
            if (!incomingDirByEnd.containsKey(seg.end)) {
                incomingDirByEnd.put(seg.end, seg.dir);
            }
        }

        Seq<BuildPlan> breakPlans = new Seq<>();
        Seq<BuildPlan> placePlans = new Seq<>();
        IntSet emittedBreakCoords = new IntSet();
        IntSet emittedPlaceCoords = new IntSet();

        int totalEmitted = 0;
        int updatedCount = 0;
        int removedCount = 0;

        for (PlannedSegment seg : plannedSegments) {
            boolean needsTerminal = !hasPlannedOutgoing.contains(seg.end) && seg.end.block != targetBlock;
            int terminalRotation = resolveTerminalRotation(
                    seg.end, targetIsDirectional, incomingDirByEnd.get(seg.end));
            BuildPlan terminalPlan = needsTerminal
                    ? new BuildPlan(seg.end.tileX(), seg.end.tileY(), terminalRotation, targetBlock, null)
                    : null;
            int extraCost = needsTerminal && !emittedPlaceCoords.contains(Point2.pack(seg.end.tileX(), seg.end.tileY()))
                    ? 1
                    : 0;
            if (totalEmitted + seg.totalPlans() + extraCost > maxUpdates) {
                continue;
            }
            for (BuildPlan bp : seg.breakPlans) {
                int packed = Point2.pack(bp.x, bp.y);
                if (emittedBreakCoords.add(packed)) {
                    breakPlans.add(bp);
                    totalEmitted++;
                    removedCount++;
                }
            }
            for (BuildPlan pp : seg.placePlans) {
                int packed = Point2.pack(pp.x, pp.y);
                if (emittedPlaceCoords.add(packed)) {
                    placePlans.add(pp);
                    totalEmitted++;
                    updatedCount++;
                }
            }
            if (terminalPlan != null) {
                int packed = Point2.pack(terminalPlan.x, terminalPlan.y);
                if (emittedPlaceCoords.add(packed)) {
                    placePlans.add(terminalPlan);
                    totalEmitted++;
                    updatedCount++;
                }
            }
        }

        for (Building bridge : pinned) {
            if (skippedNodes.contains(bridge)
                    || hasPlannedOutgoing.contains(bridge)
                    || hasAnyPlannedIncoming.contains(bridge)
                    || bridge.block == targetBlock) {
                continue;
            }
            if (totalEmitted + 1 > maxUpdates) {
                break;
            }
            int bx = bridge.tileX();
            int by = bridge.tileY();
            int packed = Point2.pack(bx, by);
            if (emittedPlaceCoords.contains(packed)) {
                continue;
            }
            int rotation = resolveTerminalRotation(bridge, targetIsDirectional, incomingDirByEnd.get(bridge));
            BuildPlan terminalPlan = new BuildPlan(bx, by, rotation, targetBlock, null);
            if (canReplaceAt(bx, by, rotation, targetBlock, null, team)) {
                emittedPlaceCoords.add(packed);
                placePlans.add(terminalPlan);
                totalEmitted++;
                updatedCount++;
            }
        }

        Seq<BuildPlan> allPlans = new Seq<>(breakPlans.size + placePlans.size);
        allPlans.addAll(breakPlans);
        allPlans.addAll(placePlans);
        return new BridgeUpgradePlan(allPlans, updatedCount, removedCount, skippedSegments);
    }

    static int getBridgeRange(@Nullable Block block) {
        if (block instanceof ItemBridge) {
            return ((ItemBridge) block).range;
        }
        if (block instanceof DirectionBridge) {
            return ((DirectionBridge) block).range;
        }
        return 0;
    }

    private static boolean isPassThrough(
            Building bridge,
            BlockGroup group,
            ObjectSet<Building> eligibleSet,
            ObjectMap<Building, Building> outgoing,
            ObjectMap<Building, Seq<Building>> incoming) {
        Seq<Building> inList = incoming.get(bridge);
        if (inList == null || inList.size != 1) {
            return false;
        }
        Building prev = inList.first();
        Building next = outgoing.get(bridge);
        if (prev == null || next == null) {
            return false;
        }
        if (!eligibleSet.contains(prev) || !eligibleSet.contains(next)) {
            return false;
        }
        int dirIn = cardinalDir(bridge.tileX() - prev.tileX(), bridge.tileY() - prev.tileY());
        int dirOut = cardinalDir(next.tileX() - bridge.tileX(), next.tileY() - bridge.tileY());
        if (dirIn == -1 || dirIn != dirOut) {
            return false;
        }
        return !SmartUpgradeFeature.hasSideConnection(bridge, group);
    }

    private static void ensureCyclesPinned(
            ObjectSet<Building> eligibleSet,
            ObjectMap<Building, Building> outgoing,
            ObjectSet<Building> pinned) {
        ObjectSet<Building> visited = new ObjectSet<>();
        for (Building start : eligibleSet) {
            if (pinned.contains(start) || visited.contains(start)) {
                continue;
            }
            ObjectSet<Building> trail = new ObjectSet<>();
            Building cur = start;
            while (cur != null && eligibleSet.contains(cur) && !pinned.contains(cur) && !visited.contains(cur)) {
                if (!trail.add(cur)) {
                    pinned.add(cur);
                    break;
                }
                cur = outgoing.get(cur);
            }
            for (Building node : trail) {
                visited.add(node);
            }
        }
    }

    private static Seq<Building> extractChain(
            Building start,
            Building firstOut,
            ObjectMap<Building, Building> outgoing,
            ObjectSet<Building> eligibleSet,
            ObjectSet<Building> pinned) {
        Seq<Building> chain = new Seq<>();
        ObjectSet<Building> seen = new ObjectSet<>();
        chain.add(start);
        seen.add(start);

        Building cur = firstOut;
        while (cur != null && eligibleSet.contains(cur) && seen.add(cur)) {
            chain.add(cur);
            if (pinned.contains(cur)) {
                break;
            }
            cur = outgoing.get(cur);
        }
        return chain;
    }

    private static boolean allMatchBlock(Seq<Building> chain, Block targetBlock) {
        for (Building node : chain) {
            if (node.block != targetBlock) {
                return false;
            }
        }
        return true;
    }

    private static @Nullable PlannedSegment planSegment(
            Seq<Building> chain,
            Block targetBlock,
            int targetRange,
            boolean targetIsDirectional,
            Team team,
            IntSet reservedTiles,
            IntSet plannedAnchorCoords) {
        if (targetRange < 1 || Vars.world == null) {
            return null;
        }

        Building start = chain.first();
        Building end = chain.peek();
        int sx = start.tileX();
        int sy = start.tileY();
        int ex = end.tileX();
        int ey = end.tileY();

        int dx = Integer.compare(ex, sx);
        int dy = Integer.compare(ey, sy);
        int dir = cardinalDir(dx, dy);
        if (dir == -1) {
            return null;
        }

        int totalDist = Math.abs(ex - sx) + Math.abs(ey - sy);
        if (totalDist <= 0) {
            return null;
        }

        IntSet chainCoords = new IntSet();
        ObjectSet<Building> chainBuildings = new ObjectSet<>();
        for (Building node : chain) {
            chainCoords.add(Point2.pack(node.tileX(), node.tileY()));
            chainBuildings.add(node);
        }

        if (!canReplaceAt(sx, sy, targetIsDirectional ? dir : 0, targetBlock, null, team)
                || !canReplaceAt(ex, ey, targetIsDirectional ? dir : 0, targetBlock, null, team)) {
            return null;
        }

        Seq<Point2> anchors = new Seq<>();
        IntSet newTileCoords = new IntSet();
        anchors.add(new Point2(sx, sy));

        int curDist = 0;
        while (curDist < totalDist) {
            int px = sx + dx * curDist;
            int py = sy + dy * curDist;
            int maxStep = Math.min(targetRange, totalDist - curDist);
            int chosenDist = -1;

            for (int step = maxStep; step >= 1; step--) {
                int candDist = curDist + step;
                int cx = sx + dx * candDist;
                int cy = sy + dy * candDist;
                if (targetIsDirectional && hasBlockingDirectionBridge(
                        px, py, cx, cy, dx, dy, targetBlock, team, chainBuildings, reservedTiles, plannedAnchorCoords)) {
                    continue;
                }
                if (candDist == totalDist || canStepOnto(cx, cy, dir, targetBlock, team, chainCoords, reservedTiles)) {
                    chosenDist = candDist;
                    break;
                }
            }

            if (chosenDist == -1) {
                return null;
            }

            int nx = sx + dx * chosenDist;
            int ny = sy + dy * chosenDist;
            anchors.add(new Point2(nx, ny));
            if (!chainCoords.contains(Point2.pack(nx, ny))) {
                newTileCoords.add(Point2.pack(nx, ny));
            }
            curDist = chosenDist;
        }

        IntSet keptCoords = new IntSet();
        for (Point2 anchor : anchors) {
            keptCoords.add(Point2.pack(anchor.x, anchor.y));
        }

        Seq<BuildPlan> breakPlans = new Seq<>();
        for (int i = 1; i < chain.size - 1; i++) {
            Building mid = chain.get(i);
            int mx = mid.tileX();
            int my = mid.tileY();
            if (!keptCoords.contains(Point2.pack(mx, my))) {
                breakPlans.add(new BuildPlan(mx, my));
            }
        }

        Seq<BuildPlan> placePlans = new Seq<>();
        for (int i = 0; i < anchors.size - 1; i++) {
            Point2 from = anchors.get(i);
            Point2 to = anchors.get(i + 1);
            int rotation = targetIsDirectional ? dir : 0;
            Object config = targetIsDirectional ? null : new Point2(to.x - from.x, to.y - from.y);
            placePlans.add(new BuildPlan(from.x, from.y, rotation, targetBlock, config));
        }

        return new PlannedSegment(start, end, chain, anchors, dir, breakPlans, placePlans, newTileCoords);
    }

    private static boolean hasBlockingDirectionBridge(
            int x1,
            int y1,
            int x2,
            int y2,
            int dx,
            int dy,
            Block targetBlock,
            Team team,
            ObjectSet<Building> chainBuildings,
            IntSet reservedTiles,
            IntSet plannedAnchorCoords) {
        if (Vars.world == null) {
            return false;
        }
        int dist = Math.abs(x2 - x1) + Math.abs(y2 - y1);
        for (int step = 1; step < dist; step++) {
            int tx = x1 + dx * step;
            int ty = y1 + dy * step;
            int packed = Point2.pack(tx, ty);
            if (reservedTiles.contains(packed) || plannedAnchorCoords.contains(packed)) {
                return true;
            }
            Tile tile = Vars.world.tile(tx, ty);
            if (tile != null && tile.build != null
                    && tile.build.block == targetBlock
                    && tile.build.team == team
                    && !chainBuildings.contains(tile.build)) {
                return true;
            }
        }
        return false;
    }

    private static boolean canStepOnto(
            int x,
            int y,
            int dir,
            Block targetBlock,
            Team team,
            IntSet chainCoords,
            IntSet reservedTiles) {
        int packed = Point2.pack(x, y);
        if (chainCoords.contains(packed)) {
            return canReplaceAt(x, y, targetBlock instanceof DirectionBridge ? dir : 0, targetBlock, null, team);
        }
        if (reservedTiles.contains(packed) || Vars.world == null) {
            return false;
        }
        if (!isFootprintEmpty(x, y, targetBlock.size)) {
            return false;
        }
        if (Vars.state == null || Vars.state.rules == null) {
            Tile tile = Vars.world.tile(x, y);
            return tile != null && !tile.solid();
        }
        return Build.validPlace(targetBlock, team, x, y, targetBlock instanceof DirectionBridge ? dir : 0);
    }

    private static boolean canReplaceAt(
            int x,
            int y,
            int rotation,
            Block targetBlock,
            @Nullable Object config,
            Team team) {
        if (Vars.world == null) {
            return false;
        }
        Tile tile = Vars.world.tile(x, y);
        if (tile == null) {
            return false;
        }
        if (tile.block() == targetBlock) {
            return true;
        }
        if (Vars.state == null || Vars.state.rules == null) {
            return tile.build != null && tile.block().size == targetBlock.size;
        }
        BuildPlan plan = new BuildPlan(x, y, rotation, targetBlock, config);
        return plan.placeable(team);
    }

    private static boolean isFootprintEmpty(int centerX, int centerY, int size) {
        if (Vars.world == null) {
            return false;
        }
        int offset = -(size - 1) / 2;
        for (int tx = 0; tx < size; tx++) {
            for (int ty = 0; ty < size; ty++) {
                Tile tile = Vars.world.tile(centerX + offset + tx, centerY + offset + ty);
                if (tile == null || tile.build != null || tile.solid()
                        || (tile.block() != null && tile.block() != Blocks.air)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static int resolveTerminalRotation(
            Building bridge,
            boolean targetIsDirectional,
            @Nullable Integer incomingDir) {
        if (!targetIsDirectional) {
            return 0;
        }
        if (bridge.block instanceof DirectionBridge) {
            return bridge.rotation;
        }
        return incomingDir != null ? incomingDir : bridge.rotation;
    }

    private static int cardinalDir(int dx, int dy) {
        if (dx > 0 && dy == 0) {
            return 0;
        }
        if (dx == 0 && dy > 0) {
            return 1;
        }
        if (dx < 0 && dy == 0) {
            return 2;
        }
        if (dx == 0 && dy < 0) {
            return 3;
        }
        return -1;
    }
}
