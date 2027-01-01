package mindustrytool.features.agentapi.services;

import arc.util.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.world.Block;
import mindustry.world.blocks.power.PowerGraph;
import mindustry.world.meta.BlockStatus;

public final class NetworkDiagnosticService {

    private NetworkDiagnosticService() {
    }

    public static List<Map<String, Object>> powerNetworks(@Nullable String teamName) {
        TileMapper.requireGame();
        Team team = teamName != null && !teamName.trim().isEmpty()
                ? WorldMutationService.parseTeam(teamName, WorldMutationService.defaultTeam())
                : null;
        Set<Integer> seen = new HashSet<>();
        List<Map<String, Object>> networks = new ArrayList<>();
        for (Building build : Groups.build) {
            if (build.power == null || build.power.graph == null) {
                continue;
            }
            if (team != null && build.team != team) {
                continue;
            }
            PowerGraph graph = build.power.graph;
            if (!seen.add(graph.getID())) {
                continue;
            }
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("graphId", graph.getID());
            entry.put("team", build.team.name);
            entry.put("satisfaction", round3(graph.getSatisfaction()));
            entry.put("powerProduced", round2(graph.getLastPowerProduced() * 60f));
            entry.put("powerNeeded", round2(graph.getLastPowerNeeded() * 60f));
            entry.put("powerBalance", round2(graph.getPowerBalance() * 60f));
            entry.put("batteryStored", round2(graph.getLastPowerStored()));
            entry.put("batteryCapacity", round2(graph.getLastCapacity()));
            entry.put("producerCount", graph.producers.size);
            entry.put("consumerCount", graph.consumers.size);
            entry.put("batteryCount", graph.batteries.size);
            Map<String, Integer> sample = new LinkedHashMap<>();
            sample.put("x", build.tileX());
            sample.put("y", build.tileY());
            entry.put("sampleTile", sample);
            networks.add(entry);
        }
        Collections.sort(networks, (a, b) -> Float.compare(
                ((Number) a.get("satisfaction")).floatValue(),
                ((Number) b.get("satisfaction")).floatValue()));
        return networks;
    }

    public static Map<String, Object> blockStatus(@Nullable String teamName, @Nullable String statusFilter,
            @Nullable String typeName, float x, float y, float radius, boolean onlyProblems, int maxItems) {
        TileMapper.requireGame();
        Team team = teamName != null && !teamName.trim().isEmpty()
                ? WorldMutationService.parseTeam(teamName, WorldMutationService.defaultTeam())
                : null;
        Block blockFilter = typeName != null && !typeName.trim().isEmpty()
                ? WorldMutationService.requireBlock(typeName.trim())
                : null;
        String lowerStatus = statusFilter != null ? statusFilter.trim().toLowerCase(Locale.ROOT) : "";
        int cap = Math.max(1, Math.min(500, maxItems));

        Map<String, Integer> counts = new LinkedHashMap<>();
        List<Map<String, Object>> items = new ArrayList<>();
        int scanned = 0;

        for (Building build : Groups.build) {
            if (team != null && build.team != team) {
                continue;
            }
            if (blockFilter != null && build.block != blockFilter) {
                continue;
            }
            if (radius > 0f && build.dst(x, y) > radius) {
                continue;
            }
            scanned++;
            BlockStatus status = build.status();
            String statusName = status != null ? status.name() : "unknown";
            Integer existing = counts.get(statusName);
            counts.put(statusName, existing != null ? existing + 1 : 1);

            if (!lowerStatus.isEmpty() && !statusName.toLowerCase(Locale.ROOT).equals(lowerStatus)) {
                continue;
            }
            boolean healthy = status == BlockStatus.active && build.efficiency >= 0.99f && build.enabled;
            if (onlyProblems && healthy) {
                continue;
            }
            if (items.size() >= cap) {
                continue;
            }
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("x", build.tileX());
            entry.put("y", build.tileY());
            entry.put("block", build.block.name);
            entry.put("team", build.team.name);
            entry.put("status", statusName);
            entry.put("enabled", build.enabled);
            entry.put("efficiency", round3(build.efficiency));
            entry.put("potentialEfficiency", round3(build.potentialEfficiency));
            if (build.power != null) {
                entry.put("powerStatus", round3(build.power.status));
            }
            if (build.items != null) {
                entry.put("itemsTotal", build.items.total());
            }
            if (build.liquids != null) {
                entry.put("liquidTotal", round2(build.liquids.currentAmount()));
            }
            items.add(entry);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("scanned", scanned);
        result.put("countsByStatus", counts);
        result.put("returned", items.size());
        result.put("blocks", items);
        return result;
    }

    private static float round2(float v) {
        return Math.round(v * 100f) * 0.01f;
    }

    private static float round3(float v) {
        return Math.round(v * 1000f) * 0.001f;
    }
}
