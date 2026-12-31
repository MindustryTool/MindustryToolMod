package mindustrytool.features.agentapi.services;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import mindustry.gen.Building;
import mindustry.world.Tile;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.logic.LogicBlock.LogicLink;
import mindustry.world.blocks.logic.LogicDisplay;
import mindustry.world.blocks.logic.LogicDisplay.LogicDisplayBuild;
import mindustry.world.blocks.logic.TileableLogicDisplay;
import mindustry.world.blocks.logic.TileableLogicDisplay.TileableLogicDisplayBuild;
import mindustry.world.modules.ItemModule;

public final class BuildingMapper {

    private BuildingMapper() {
    }

    public static Map<String, Object> summary(Building build) {
        Map<String, Object> result = new LinkedHashMap<>();
        Tile tile = build.tile;
        result.put("x", tile != null ? tile.x : -1);
        result.put("y", tile != null ? tile.y : -1);
        result.put("block", build.block != null ? build.block.name : null);
        result.put("team", build.team != null ? build.team.name : null);
        result.put("id", build.id);
        return result;
    }

    public static Map<String, Object> detailed(Building build) {
        Map<String, Object> result = summary(build);
        result.put("health", build.health);
        result.put("maxHealth", build.maxHealth);
        result.put("enabled", build.enabled);
        result.put("rotation", build.rotation);
        result.put("dead", build.dead);
        Object config = build.block != null
                ? BlockConfigCodec.decode(build.config())
                : null;
        result.put("config", config);
        if (build.items != null && !build.items.empty()) {
            result.put("items", itemsOf(build.items));
        }
        if (build.power != null) {
            Map<String, Object> power = new LinkedHashMap<>();
            power.put("status", build.power.status);
            if (build.power.graph != null) {
                power.put("stored", build.power.graph.getBatteryStored());
                power.put("capacity", build.power.graph.getTotalBatteryCapacity());
                power.put("produced", build.power.graph.getLastPowerProduced());
                power.put("needed", build.power.graph.getLastPowerNeeded());
            }
            result.put("power", power);
        }
        if (build.liquids != null && build.liquids.currentAmount() > 0f) {
            result.put("liquid", build.liquids.current() != null ? build.liquids.current().name : null);
            result.put("liquidAmount", build.liquids.currentAmount());
        }
        if (build instanceof LogicBuild) {
            LogicBuild logic = (LogicBuild) build;
            result.put("links", logicLinks(logic));
            result.put("ipt", logic.ipt);
            result.put("privileged", logic.executor != null && logic.executor.privileged);
        }
        if (build instanceof LogicDisplayBuild) {
            result.put("display", displayInfo((LogicDisplayBuild) build));
        }
        return result;
    }

    public static Map<String, Object> displayInfo(LogicDisplayBuild display) {
        LogicDisplayBuild root = display.rootDisplay != null ? display.rootDisplay : display;
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("rootX", root.tile != null ? root.tile.x : -1);
        info.put("rootY", root.tile != null ? root.tile.y : -1);
        info.put("bufferInitialized", root.buffer != null);
        if (root instanceof TileableLogicDisplayBuild && root.block instanceof TileableLogicDisplay) {
            TileableLogicDisplayBuild tileable = (TileableLogicDisplayBuild) root;
            TileableLogicDisplay block = (TileableLogicDisplay) root.block;
            int pixelWidth = tileable.tilesWidth * 32 - block.frameSize * 2;
            int pixelHeight = tileable.tilesHeight * 32 - block.frameSize * 2;
            info.put("tilesWidth", tileable.tilesWidth);
            info.put("tilesHeight", tileable.tilesHeight);
            info.put("pixelWidth", root.buffer != null ? root.buffer.getWidth() : Math.max(0, pixelWidth));
            info.put("pixelHeight", root.buffer != null ? root.buffer.getHeight() : Math.max(0, pixelHeight));
            info.put("rectangular", tileable.rectangular);
            info.put("tooLarge", tileable.tilesWidth > block.maxDisplayDimensions
                    || tileable.tilesHeight > block.maxDisplayDimensions);
            info.put("maxDisplayDimensions", block.maxDisplayDimensions);
        } else {
            int size = root.block instanceof LogicDisplay ? ((LogicDisplay) root.block).displaySize : 0;
            info.put("pixelWidth", root.buffer != null ? root.buffer.getWidth() : size);
            info.put("pixelHeight", root.buffer != null ? root.buffer.getHeight() : size);
        }
        return info;
    }

    public static List<Map<String, Object>> logicLinks(LogicBuild build) {
        List<Map<String, Object>> links = new ArrayList<>();
        if (build.links == null) {
            return links;
        }
        for (LogicLink link : build.links) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("name", link.name);
            entry.put("x", link.x);
            entry.put("y", link.y);
            entry.put("valid", link.valid);
            links.add(entry);
        }
        return links;
    }

    private static Map<String, Integer> itemsOf(ItemModule items) {
        Map<String, Integer> result = new LinkedHashMap<>();
        items.each((item, amount) -> {
            if (amount > 0) {
                result.put(item.name, amount);
            }
        });
        return result;
    }
}
