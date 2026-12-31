package mindustrytool.features.agentapi.services;

import arc.graphics.Color;
import arc.struct.Seq;
import arc.util.Nullable;
import arc.util.Strings;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import mindustry.Vars;
import mindustry.ctype.Content;
import mindustry.ctype.ContentType;
import mindustry.ctype.UnlockableContent;
import mindustry.type.Item;
import mindustry.type.ItemStack;
import mindustry.type.Liquid;
import mindustry.type.StatusEffect;
import mindustry.type.UnitType;
import mindustry.world.Block;
import mindustry.world.blocks.logic.LogicBlock;
import mindustry.world.meta.BuildVisibility;
import mindustrytool.features.agentapi.server.AgentApiException;

public final class ContentCatalog {

    private ContentCatalog() {
    }

    public static ContentType typeOf(String name) {
        switch (name) {
            case "block":
                return ContentType.block;
            case "item":
                return ContentType.item;
            case "liquid":
                return ContentType.liquid;
            case "status":
                return ContentType.status;
            case "unit":
                return ContentType.unit;
            default:
                throw AgentApiException.badRequest("Unknown content type: " + name
                        + " (expected block, item, liquid, status or unit)");
        }
    }

    public static Seq<? extends Content> allOf(String typeName) {
        ContentType type = typeOf(typeName);
        switch (type) {
            case block:
                return Vars.content.blocks();
            case item:
                return Vars.content.items();
            case liquid:
                return Vars.content.liquids();
            case status:
                return Vars.content.statusEffects();
            case unit:
                return Vars.content.units();
            default:
                return Vars.content.getBy(type);
        }
    }

    public static @Nullable Content byName(String typeName, String name) {
        return Vars.content.getByName(typeOf(typeName), name);
    }

    public static Content requireByName(String typeName, String name) {
        Content content = byName(typeName, name);
        if (content == null) {
            throw AgentApiException.notFound("Unknown " + typeName + ": " + name);
        }
        return content;
    }

    public static Map<String, Object> index() {
        Map<String, Object> result = new LinkedHashMap<>();
        for (String type : new String[] { "block", "item", "liquid", "status", "unit" }) {
            result.put(type, allOf(type).size);
        }
        return result;
    }

    public static Map<String, Object> summary(Content content) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", content.id);
        if (content instanceof UnlockableContent) {
            UnlockableContent unlockable = (UnlockableContent) content;
            result.put("name", unlockable.name);
            result.put("localizedName", unlockable.localizedName);
            result.put("description", plain(unlockable.description));
            result.put("hidden", unlockable.isHidden());
            fillTypeFields(content, result);
        } else {
            result.put("name", String.valueOf(content));
        }
        return result;
    }

    public static Map<String, Object> detail(Content content) {
        Map<String, Object> result = summary(content);
        fillDetailFields(content, result);
        return result;
    }

    public static List<Map<String, Object>> list(String typeName, @Nullable String category,
            @Nullable Boolean hasLogic, @Nullable String query, int limit) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (Content content : allOf(typeName)) {
            if (matches(content, category, hasLogic, query)) {
                if (limit > 0 && result.size() >= limit) {
                    break;
                }
                result.add(summary(content));
            }
        }
        return result;
    }

    public static List<Map<String, Object>> search(@Nullable String typeName, String query, int limit) {
        if (typeName != null && !typeName.isEmpty()) {
            return list(typeName, null, null, query, limit);
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (String type : new String[] { "block", "item", "liquid", "status", "unit" }) {
            for (Content content : allOf(type)) {
                if (matches(content, null, null, query)) {
                    Map<String, Object> entry = summary(content);
                    entry.put("contentType", type);
                    result.add(entry);
                    if (limit > 0 && result.size() >= limit) {
                        return result;
                    }
                }
            }
        }
        return result;
    }

    private static boolean matches(Content content, @Nullable String category, @Nullable Boolean hasLogic,
            @Nullable String query) {
        if (!(content instanceof UnlockableContent)) {
            return false;
        }
        UnlockableContent unlockable = (UnlockableContent) content;
        if (category != null && !category.isEmpty()) {
            if (!(content instanceof Block) || !((Block) content).category.name().equalsIgnoreCase(category)) {
                return false;
            }
        }
        if (hasLogic != null) {
            boolean isLogic = content instanceof Block && isLogicBlock((Block) content);
            if (hasLogic.booleanValue() != isLogic) {
                return false;
            }
        }
        if (query == null || query.isEmpty()) {
            return true;
        }
        String lower = query.toLowerCase();
        return (unlockable.name != null && unlockable.name.toLowerCase().contains(lower))
                || (unlockable.localizedName != null && unlockable.localizedName.toLowerCase().contains(lower))
                || (unlockable.description != null && plain(unlockable.description).toLowerCase().contains(lower));
    }

    private static boolean isLogicBlock(Block block) {
        return block instanceof LogicBlock || block.logicConfigurable;
    }

    private static void fillTypeFields(Content content, Map<String, Object> result) {
        if (content instanceof Block) {
            Block block = (Block) content;
            result.put("size", block.size);
            result.put("category", block.category.name());
            result.put("health", block.health);
            result.put("rotate", block.rotate);
            result.put("configurable", block.configurable);
            result.put("hasLogic", isLogicBlock(block));
            result.put("requirements", requirementsOf(block));
            result.put("placeable", block.isPlaceable());
        } else if (content instanceof Item) {
            Item item = (Item) content;
            result.put("color", colorOf(item.color));
            result.put("hardness", item.hardness);
            result.put("cost", item.cost);
        } else if (content instanceof Liquid) {
            Liquid liquid = (Liquid) content;
            result.put("color", colorOf(liquid.color));
            result.put("gas", liquid.gas);
            result.put("temperature", liquid.temperature);
        } else if (content instanceof StatusEffect) {
            StatusEffect effect = (StatusEffect) content;
            result.put("color", colorOf(effect.color));
            result.put("damage", effect.damage);
            result.put("permanent", effect.permanent);
        } else if (content instanceof UnitType) {
            UnitType unit = (UnitType) content;
            result.put("health", unit.health);
            result.put("armor", unit.armor);
            result.put("speed", unit.speed);
            result.put("flying", unit.flying);
            result.put("hitSize", unit.hitSize);
        }
    }

    private static void fillDetailFields(Content content, Map<String, Object> result) {
        if (content instanceof Block) {
            Block block = (Block) content;
            result.put("buildVisibility", visibilityName(block.buildVisibility));
            result.put("hasItems", block.hasItems);
            result.put("hasLiquids", block.hasLiquids);
            result.put("hasPower", block.hasPower);
            result.put("consumesPower", block.consumesPower);
            result.put("outputsPower", block.outputsPower);
            result.put("itemCapacity", block.itemCapacity);
            result.put("liquidCapacity", block.liquidCapacity);
            result.put("multiblock", block.isMultiblock());
            result.put("banned", block.isBanned());
        } else if (content instanceof Item) {
            Item item = (Item) content;
            result.put("explosiveness", item.explosiveness);
            result.put("flammability", item.flammability);
            result.put("radioactivity", item.radioactivity);
            result.put("charge", item.charge);
        } else if (content instanceof Liquid) {
            Liquid liquid = (Liquid) content;
            result.put("flammability", liquid.flammability);
            result.put("heatCapacity", liquid.heatCapacity);
            result.put("viscosity", liquid.viscosity);
            result.put("explosiveness", liquid.explosiveness);
            result.put("effect", liquid.effect != null ? liquid.effect.name : null);
        } else if (content instanceof StatusEffect) {
            StatusEffect effect = (StatusEffect) content;
            result.put("speedMultiplier", effect.speedMultiplier);
            result.put("healthMultiplier", effect.healthMultiplier);
            result.put("reloadMultiplier", effect.reloadMultiplier);
            result.put("buildSpeedMultiplier", effect.buildSpeedMultiplier);
        } else if (content instanceof UnitType) {
            UnitType unit = (UnitType) content;
            result.put("range", unit.range);
            result.put("maxRange", unit.maxRange);
            result.put("buildSpeed", unit.buildSpeed);
            result.put("mineRange", unit.mineRange);
            result.put("playerControllable", unit.playerControllable);
            result.put("logicControllable", unit.logicControllable);
        }
    }

    private static String visibilityName(@Nullable BuildVisibility visibility) {
        if (visibility == null) {
            return "unknown";
        }
        if (visibility == BuildVisibility.shown) {
            return "shown";
        }
        if (visibility == BuildVisibility.hidden) {
            return "hidden";
        }
        if (visibility == BuildVisibility.sandboxOnly) {
            return "sandboxOnly";
        }
        if (visibility == BuildVisibility.editorOnly) {
            return "editorOnly";
        }
        if (visibility == BuildVisibility.campaignOnly) {
            return "campaignOnly";
        }
        if (visibility == BuildVisibility.worldProcessorOnly) {
            return "worldProcessorOnly";
        }
        if (visibility == BuildVisibility.debugOnly) {
            return "debugOnly";
        }
        if (visibility == BuildVisibility.coreZoneOnly) {
            return "coreZoneOnly";
        }
        if (visibility == BuildVisibility.lightingOnly) {
            return "lightingOnly";
        }
        if (visibility == BuildVisibility.fogOnly) {
            return "fogOnly";
        }
        return visibility.visible() ? "visible" : "hidden";
    }

    private static Map<String, Integer> requirementsOf(Block block) {
        Map<String, Integer> result = new LinkedHashMap<>();
        if (block.requirements != null) {
            for (ItemStack stack : block.requirements) {
                result.put(stack.item.name, stack.amount);
            }
        }
        return result;
    }

    private static String colorOf(Color color) {
        return color != null ? "#" + Integer.toHexString(color.rgba8888()) : null;
    }

    private static @Nullable String plain(@Nullable String text) {
        return text == null ? "" : Strings.stripColors(text).replace("\n", " ").trim();
    }
}
