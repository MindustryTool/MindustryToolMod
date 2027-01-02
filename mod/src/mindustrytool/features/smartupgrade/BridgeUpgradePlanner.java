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
import mindustry.world.Block;
import mindustry.world.Build;
import mindustry.world.Tile;
import mindustry.world.blocks.distribution.DirectionBridge;
import mindustry.world.blocks.distribution.ItemBridge;
import mindustrytool.features.smartupgrade.UpgradeTopology.BlockGroup;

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

    private static final class BridgeGraph {
        final ObjectMap<Building, Building> outgoing = new ObjectMap<>();
        final ObjectMap<Building, Seq<Building>> incoming = new ObjectMap<>();

        void addEdge(Building from, Building to) {
            outgoing.put(from, to);
            Seq<Building> sources = incoming.get(to);
            if (sources == null) {
                sources = new Seq<>();
                incoming.put(to, sources);
            }
            if (!sources.contains(from, true)) {
                sources.add(from);
            }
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

    private static final class SegmentPlanBatch {
        final Seq<PlannedSegment> segments = new Seq<>();
        final ObjectSet<Building> skippedNodes = new ObjectSet<>();
        int skippedCount;
    }

    private static final class PlanEmitter {
        final Seq<BuildPlan> breakPlans = new Seq<>();
        final Seq<BuildPlan> placePlans = new Seq<>();
        final IntSet emittedBreaks = new IntSet();
        final IntSet emittedPlaces = new IntSet();
        final int maxUpdates;
        int totalEmitted;
        int updatedCount;
        int removedCount;

        PlanEmitter(int maxUpdates) {
            this.maxUpdates = maxUpdates;
        }

        boolean canFit(int cost) {
            return totalEmitted + cost <= maxUpdates;
        }

        void emitBreak(BuildPlan plan) {
            if (emittedBreaks.add(Point2.pack(plan.x, plan.y))) {
                breakPlans.add(plan);
                totalEmitted++;
                removedCount++;
            }
        }

        void emitPlace(BuildPlan plan) {
            if (emittedPlaces.add(Point2.pack(plan.x, plan.y))) {
                placePlans.add(plan);
                totalEmitted++;
                updatedCount++;
            }
        }

        boolean hasPlace(int x, int y) {
            return emittedPlaces.contains(Point2.pack(x, y));
        }

        BridgeUpgradePlan build(int skippedSegments) {
            Seq<BuildPlan> allPlans = new Seq<>(breakPlans.size + placePlans.size);
            allPlans.addAll(breakPlans);
            allPlans.addAll(placePlans);
            return new BridgeUpgradePlan(allPlans, updatedCount, removedCount, skippedSegments);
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

        ObjectSet<Building> eligible = collectEligible(bridges, startBlock, targetBlock.size, team, onlySameType);
        if (eligible.isEmpty()) {
            return new BridgeUpgradePlan(new Seq<>(), 0, 0, 0);
        }

        BridgeGraph graph = buildBridgeGraph(bridges, group, team);
        ObjectSet<Building> pinned = classifyPinnedNodes(eligible, graph, group);
        SegmentPlanBatch batch = planSegments(pinned, eligible, graph, targetBlock, team);
        propagateSkippedSegments(batch);

        return emitPlans(pinned, batch, targetBlock, team, maxUpdates);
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

    private static ObjectSet<Building> collectEligible(
            Seq<Building> bridges,
            Block startBlock,
            int targetSize,
            Team team,
            boolean onlySameType) {
        ObjectSet<Building> eligible = new ObjectSet<>();
        for (Building bridge : bridges) {
            if (bridge != null && bridge.tile != null && bridge.team == team
                    && bridge.block.size == targetSize
                    && (!onlySameType || bridge.block == startBlock)) {
                eligible.add(bridge);
            }
        }
        return eligible;
    }

    private static BridgeGraph buildBridgeGraph(Seq<Building> bridges, BlockGroup group, Team team) {
        BridgeGraph graph = new BridgeGraph();
        for (Building bridge : bridges) {
            if (bridge == null || bridge.tile == null || bridge.team != team) {
                continue;
            }
            Building out = UpgradeTopology.getOutgoingBridge(bridge, group, team);
            if (out != null && out != bridge) {
                graph.addEdge(bridge, out);
            }
        }
        return graph;
    }

    private static ObjectSet<Building> classifyPinnedNodes(
            ObjectSet<Building> eligible,
            BridgeGraph graph,
            BlockGroup group) {
        ObjectSet<Building> pinned = new ObjectSet<>();
        for (Building bridge : eligible) {
            if (!isPassThrough(bridge, group, eligible, graph)) {
                pinned.add(bridge);
            }
        }
        ensureCyclesPinned(eligible, graph.outgoing, pinned);
        return pinned;
    }

    private static boolean isPassThrough(
            Building bridge,
            BlockGroup group,
            ObjectSet<Building> eligible,
            BridgeGraph graph) {
        Seq<Building> inList = graph.incoming.get(bridge);
        if (inList == null || inList.size != 1) {
            return false;
        }
        Building prev = inList.first();
        Building next = graph.outgoing.get(bridge);
        if (prev == null || next == null || !eligible.contains(prev) || !eligible.contains(next)) {
            return false;
        }
        int dirIn = cardinalDir(bridge.tileX() - prev.tileX(), bridge.tileY() - prev.tileY());
        int dirOut = cardinalDir(next.tileX() - bridge.tileX(), next.tileY() - bridge.tileY());
        return dirIn != -1 && dirIn == dirOut && !UpgradeTopology.hasSideConnection(bridge, group);
    }

    private static void ensureCyclesPinned(
            ObjectSet<Building> eligible,
            ObjectMap<Building, Building> outgoing,
            ObjectSet<Building> pinned) {
        ObjectSet<Building> visited = new ObjectSet<>();
        for (Building start : eligible) {
            if (pinned.contains(start) || visited.contains(start)) {
                continue;
            }
            ObjectSet<Building> trail = new ObjectSet<>();
            Building cur = start;
            while (cur != null && eligible.contains(cur) && !pinned.contains(cur) && !visited.contains(cur)) {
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

    private static SegmentPlanBatch planSegments(
            ObjectSet<Building> pinned,
            ObjectSet<Building> eligible,
            BridgeGraph graph,
            Block targetBlock,
            Team team) {
        SegmentPlanBatch batch = new SegmentPlanBatch();
        IntSet reservedTiles = new IntSet();
        IntSet plannedAnchorCoords = new IntSet();
        int targetRange = getBridgeRange(targetBlock);
        boolean targetIsDirectional = targetBlock instanceof DirectionBridge;

        for (Building start : pinned) {
            Building firstOut = graph.outgoing.get(start);
            if (firstOut == null || !eligible.contains(firstOut)) {
                continue;
            }

            Seq<Building> chain = extractChain(start, firstOut, graph.outgoing, eligible, pinned);
            if (chain.size < 2 || allMatchBlock(chain, targetBlock)) {
                continue;
            }

            PlannedSegment segment = planSegment(
                    chain,
                    targetBlock,
                    targetRange,
                    targetIsDirectional,
                    team,
                    reservedTiles,
                    plannedAnchorCoords);
            if (segment == null) {
                batch.skippedCount++;
                for (Building node : chain) {
                    batch.skippedNodes.add(node);
                }
                continue;
            }

            batch.segments.add(segment);
            reservedTiles.addAll(segment.newTileCoords);
            for (Point2 anchor : segment.anchors) {
                plannedAnchorCoords.add(Point2.pack(anchor.x, anchor.y));
            }
        }
        return batch;
    }

    private static void propagateSkippedSegments(SegmentPlanBatch batch) {
        boolean changed = true;
        while (changed) {
            changed = false;
            for (int i = batch.segments.size - 1; i >= 0; i--) {
                PlannedSegment seg = batch.segments.get(i);
                if (!batch.skippedNodes.contains(seg.start) && !batch.skippedNodes.contains(seg.end)) {
                    continue;
                }
                batch.segments.remove(i);
                batch.skippedCount++;
                for (Building node : seg.chain) {
                    if (batch.skippedNodes.add(node)) {
                        changed = true;
                    }
                }
            }
        }
    }

    private static BridgeUpgradePlan emitPlans(
            ObjectSet<Building> pinned,
            SegmentPlanBatch batch,
            Block targetBlock,
            Team team,
            int maxUpdates) {
        boolean targetIsDirectional = targetBlock instanceof DirectionBridge;
        ObjectMap<Building, Integer> incomingDirByEnd = new ObjectMap<>();
        ObjectSet<Building> hasPlannedOutgoing = new ObjectSet<>();
        ObjectSet<Building> hasPlannedIncoming = new ObjectSet<>();

        for (PlannedSegment seg : batch.segments) {
            hasPlannedOutgoing.add(seg.start);
            hasPlannedIncoming.add(seg.end);
            if (!incomingDirByEnd.containsKey(seg.end)) {
                incomingDirByEnd.put(seg.end, seg.dir);
            }
        }

        PlanEmitter emitter = new PlanEmitter(maxUpdates);

        for (PlannedSegment seg : batch.segments) {
            boolean needsTerminal = !hasPlannedOutgoing.contains(seg.end) && seg.end.block != targetBlock;
            int terminalRotation = resolveTerminalRotation(
                    seg.end, targetIsDirectional, incomingDirByEnd.get(seg.end));
            BuildPlan terminalPlan = needsTerminal
                    ? new BuildPlan(seg.end.tileX(), seg.end.tileY(), terminalRotation, targetBlock, null)
                    : null;
            int extraCost = needsTerminal && !emitter.hasPlace(seg.end.tileX(), seg.end.tileY()) ? 1 : 0;
            if (!emitter.canFit(seg.totalPlans() + extraCost)) {
                continue;
            }
            for (BuildPlan bp : seg.breakPlans) {
                emitter.emitBreak(bp);
            }
            for (BuildPlan pp : seg.placePlans) {
                emitter.emitPlace(pp);
            }
            if (terminalPlan != null) {
                emitter.emitPlace(terminalPlan);
            }
        }

        emitStandaloneTerminals(
                pinned, batch.skippedNodes, hasPlannedOutgoing, hasPlannedIncoming,
                incomingDirByEnd, targetBlock, targetIsDirectional, team, emitter);

        return emitter.build(batch.skippedCount);
    }

    private static void emitStandaloneTerminals(
            ObjectSet<Building> pinned,
            ObjectSet<Building> skippedNodes,
            ObjectSet<Building> hasPlannedOutgoing,
            ObjectSet<Building> hasPlannedIncoming,
            ObjectMap<Building, Integer> incomingDirByEnd,
            Block targetBlock,
            boolean targetIsDirectional,
            Team team,
            PlanEmitter emitter) {
        for (Building bridge : pinned) {
            if (skippedNodes.contains(bridge)
                    || hasPlannedOutgoing.contains(bridge)
                    || hasPlannedIncoming.contains(bridge)
                    || bridge.block == targetBlock) {
                continue;
            }
            if (!emitter.canFit(1)) {
                break;
            }
            int bx = bridge.tileX();
            int by = bridge.tileY();
            if (emitter.hasPlace(bx, by)) {
                continue;
            }
            int rotation = resolveTerminalRotation(bridge, targetIsDirectional, incomingDirByEnd.get(bridge));
            if (canReplaceAt(bx, by, rotation, targetBlock, null, team)) {
                emitter.emitPlace(new BuildPlan(bx, by, rotation, targetBlock, null));
            }
        }
    }

    private static Seq<Building> extractChain(
            Building start,
            Building firstOut,
            ObjectMap<Building, Building> outgoing,
            ObjectSet<Building> eligible,
            ObjectSet<Building> pinned) {
        Seq<Building> chain = new Seq<>();
        ObjectSet<Building> seen = new ObjectSet<>();
        chain.add(start);
        seen.add(start);

        Building cur = firstOut;
        while (cur != null && eligible.contains(cur) && seen.add(cur)) {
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
        int totalDist = Math.abs(ex - sx) + Math.abs(ey - sy);
        if (dir == -1 || totalDist <= 0) {
            return null;
        }

        int checkRotation = targetIsDirectional ? dir : 0;
        if (!canReplaceAt(sx, sy, checkRotation, targetBlock, null, team)
                || !canReplaceAt(ex, ey, checkRotation, targetBlock, null, team)) {
            return null;
        }

        IntSet chainCoords = new IntSet();
        ObjectSet<Building> chainBuildings = new ObjectSet<>();
        for (Building node : chain) {
            chainCoords.add(Point2.pack(node.tileX(), node.tileY()));
            chainBuildings.add(node);
        }

        Seq<Point2> anchors = new Seq<>();
        IntSet newTileCoords = new IntSet();
        anchors.add(new Point2(sx, sy));

        int curDist = 0;
        while (curDist < totalDist) {
            int chosenDist = chooseNextAnchorDist(
                    sx, sy, dx, dy, dir, curDist, totalDist, targetBlock, targetRange,
                    targetIsDirectional, team, chainCoords, chainBuildings, reservedTiles, plannedAnchorCoords);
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

        return buildPlannedSegment(start, end, chain, anchors, dir, targetBlock, targetIsDirectional, newTileCoords);
    }

    private static int chooseNextAnchorDist(
            int sx,
            int sy,
            int dx,
            int dy,
            int dir,
            int curDist,
            int totalDist,
            Block targetBlock,
            int targetRange,
            boolean targetIsDirectional,
            Team team,
            IntSet chainCoords,
            ObjectSet<Building> chainBuildings,
            IntSet reservedTiles,
            IntSet plannedAnchorCoords) {
        int px = sx + dx * curDist;
        int py = sy + dy * curDist;
        int maxStep = Math.min(targetRange, totalDist - curDist);

        for (int step = maxStep; step >= 1; step--) {
            int candDist = curDist + step;
            int cx = sx + dx * candDist;
            int cy = sy + dy * candDist;
            if (targetIsDirectional && hasBlockingDirectionBridge(
                    px, py, cx, cy, dx, dy, targetBlock, team, chainBuildings, reservedTiles, plannedAnchorCoords)) {
                continue;
            }
            if (candDist == totalDist || canStepOnto(cx, cy, dir, targetBlock, team, chainCoords, reservedTiles)) {
                return candDist;
            }
        }
        return -1;
    }

    private static PlannedSegment buildPlannedSegment(
            Building start,
            Building end,
            Seq<Building> chain,
            Seq<Point2> anchors,
            int dir,
            Block targetBlock,
            boolean targetIsDirectional,
            IntSet newTileCoords) {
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
        if (reservedTiles.contains(packed) || Vars.world == null || !isFootprintEmpty(x, y, targetBlock.size)) {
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
        return new BuildPlan(x, y, rotation, targetBlock, config).placeable(team);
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
