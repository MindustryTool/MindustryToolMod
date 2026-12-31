package mindustrytool.features.agentapi.services;

import arc.math.geom.Point2;
import arc.util.Nullable;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import mindustry.Vars;
import mindustry.ctype.Content;
import mindustry.ctype.ContentType;
import mindustry.ctype.MappableContent;
import mindustry.type.Item;
import mindustry.type.Liquid;
import mindustry.type.StatusEffect;
import mindustry.type.UnitType;
import mindustry.world.Block;
import mindustry.world.blocks.environment.Floor;
import mindustrytool.features.agentapi.server.AgentApiException;

public final class BlockConfigCodec {

    private BlockConfigCodec() {
    }

    public static @Nullable Class<?> configClass(Block block) {
        if (block.configurations == null || block.configurations.isEmpty()) {
            return null;
        }
        Class<?> preferred = null;
        for (Class<?> type : block.configurations.keys()) {
            if (preferred == null || Content.class.isAssignableFrom(type)) {
                preferred = type;
            }
        }
        return preferred;
    }

    public static @Nullable Object decode(@Nullable Object config) {
        if (config == null) {
            return null;
        }
        if (config instanceof Point2) {
            Point2 point = (Point2) config;
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("x", point.x);
            result.put("y", point.y);
            return result;
        }
        if (config instanceof Point2[]) {
            List<Map<String, Object>> points = new ArrayList<>();
            for (Point2 point : (Point2[]) config) {
                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("x", point.x);
                entry.put("y", point.y);
                points.add(entry);
            }
            return points;
        }
        if (config instanceof Content) {
            Content content = (Content) config;
            return content.id < 0 ? null : content instanceof MappableContent
                    ? ((MappableContent) content).name
                    : String.valueOf(content);
        }
        if (config instanceof Byte || config instanceof Short || config instanceof Integer || config instanceof Long
                || config instanceof Float || config instanceof Double || config instanceof Boolean
                || config instanceof String) {
            return config;
        }
        if (config instanceof byte[]) {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("type", "bytes");
            result.put("length", ((byte[]) config).length);
            return result;
        }
        if (config instanceof Object[]) {
            List<Object> values = new ArrayList<>();
            for (Object value : (Object[]) config) {
                values.add(decode(value));
            }
            return values;
        }
        return String.valueOf(config);
    }

    public static @Nullable Object encode(Block block, @Nullable JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (block.configurations == null || block.configurations.isEmpty()) {
            throw AgentApiException.badRequest("Block '" + block.name + "' is not configurable");
        }
        Class<?> matched = matchConfigClass(block, node);
        if (matched == null) {
            matched = configClass(block);
        }
        return encodeAs(block.name, matched, node);
    }

    public static @Nullable Object encodeAs(String ownerName, @Nullable Class<?> configClass, @Nullable JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (configClass == null) {
            throw AgentApiException.badRequest("Block '" + ownerName + "' is not configurable");
        }
        if (configClass == Point2[].class) {
            if (!node.isArray()) {
                throw AgentApiException.badRequest("Config for '" + ownerName + "' must be an array of {x,y}");
            }
            Point2[] points = new Point2[node.size()];
            for (int i = 0; i < node.size(); i++) {
                points[i] = parsePoint(ownerName, node.get(i));
            }
            return points;
        }
        if (Content.class.isAssignableFrom(configClass)) {
            if (!node.isTextual()) {
                throw AgentApiException.badRequest("Config for '" + ownerName + "' must be a content name string");
            }
            Content content = Vars.content.getByName(contentTypeOf(configClass), node.asText());
            if (content == null) {
                throw AgentApiException.badRequest(
                        "Unknown content for config of '" + ownerName + "': " + node.asText());
            }
            return content;
        }
        if (configClass == Point2.class) {
            return parsePoint(ownerName, node);
        }
        if (configClass == Boolean.class || configClass == boolean.class) {
            if (!node.isBoolean()) {
                throw AgentApiException.badRequest("Config for '" + ownerName + "' must be a boolean");
            }
            return node.asBoolean();
        }
        if (configClass == String.class) {
            if (!node.isTextual()) {
                throw AgentApiException.badRequest("Config for '" + ownerName + "' must be a string");
            }
            return node.asText();
        }
        if (configClass == Float.class || configClass == float.class || configClass == Double.class
                || configClass == double.class) {
            if (!node.isNumber()) {
                throw AgentApiException.badRequest("Config for '" + ownerName + "' must be a number");
            }
            return node.floatValue();
        }
        if (configClass == Integer.class || configClass == int.class || configClass == Long.class
                || configClass == long.class || configClass == Short.class || configClass == short.class
                || configClass == Byte.class || configClass == byte.class) {
            JsonNode x = node.isObject() ? node.get("x") : null;
            JsonNode y = node.isObject() ? node.get("y") : null;
            if (x != null && y != null && x.isIntegralNumber() && y.isIntegralNumber()) {
                return Point2.pack(x.asInt(), y.asInt());
            }
            if (!node.isIntegralNumber()) {
                throw AgentApiException.badRequest("Config for '" + ownerName
                        + "' must be an integer (or an {x,y} object for position configs)");
            }
            return node.asInt();
        }
        throw AgentApiException.badRequest(
                "Unsupported config type for '" + ownerName + "': " + configClass.getSimpleName());
    }

    private static @Nullable Class<?> matchConfigClass(Block block, JsonNode node) {
        for (Class<?> type : block.configurations.keys()) {
            if (node.isArray() && type == Point2[].class) {
                return type;
            }
            if (node.isObject() && (type == Point2.class || type == Integer.class || type == int.class)) {
                return type;
            }
            if (node.isTextual() && (Content.class.isAssignableFrom(type) || type == String.class)) {
                return type;
            }
            if (node.isBoolean() && (type == Boolean.class || type == boolean.class)) {
                return type;
            }
            if (node.isIntegralNumber() && (type == Integer.class || type == int.class || type == Long.class
                    || type == long.class || type == Short.class || type == short.class
                    || type == Byte.class || type == byte.class)) {
                return type;
            }
            if (node.isFloatingPointNumber() && (type == Float.class || type == float.class
                    || type == Double.class || type == double.class)) {
                return type;
            }
        }
        return null;
    }

    private static Point2 parsePoint(String ownerName, @Nullable JsonNode node) {
        JsonNode x = node != null && node.isObject() ? node.get("x") : null;
        JsonNode y = node != null && node.isObject() ? node.get("y") : null;
        if (x == null || !x.isIntegralNumber() || y == null || !y.isIntegralNumber()) {
            throw AgentApiException.badRequest("Config for '" + ownerName + "' must be an object {x,y}");
        }
        return new Point2(x.asInt(), y.asInt());
    }

    private static ContentType contentTypeOf(Class<?> configClass) {
        if (Floor.class.isAssignableFrom(configClass) || Block.class.isAssignableFrom(configClass)) {
            return ContentType.block;
        }
        if (Item.class.isAssignableFrom(configClass)) {
            return ContentType.item;
        }
        if (Liquid.class.isAssignableFrom(configClass)) {
            return ContentType.liquid;
        }
        if (StatusEffect.class.isAssignableFrom(configClass)) {
            return ContentType.status;
        }
        if (UnitType.class.isAssignableFrom(configClass)) {
            return ContentType.unit;
        }
        return ContentType.block;
    }
}
