package mindustrytool.features.agentapi.server;

import arc.util.Nullable;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

public final class AgentApiValidation {

    private AgentApiValidation() {
    }

    public static void rejectUnknown(ObjectNode object, Set<String> allowed) {
        Iterator<String> names = object.fieldNames();
        List<String> unknown = new ArrayList<>();
        while (names.hasNext()) {
            String name = names.next();
            if (!allowed.contains(name)) {
                unknown.add(name);
            }
        }
        if (!unknown.isEmpty()) {
            throw AgentApiException.badRequest("unknown_fields", "Unknown fields: " + unknown,
                    Collections.singletonMap("unknown", unknown));
        }
    }

    public static int parseInt(String value, String name) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            throw AgentApiException.badRequest("Field '" + name + "' must be an integer");
        }
    }

    public static long parseLong(String value, String name) {
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw AgentApiException.badRequest("Field '" + name + "' must be an integer");
        }
    }

    public static float parseFloat(String value, String name) {
        try {
            return Float.parseFloat(value);
        } catch (NumberFormatException e) {
            throw AgentApiException.badRequest("Field '" + name + "' must be a number");
        }
    }

    public static boolean parseBool(String value, String name) {
        if ("true".equalsIgnoreCase(value)) {
            return true;
        }
        if ("false".equalsIgnoreCase(value)) {
            return false;
        }
        throw AgentApiException.badRequest("Field '" + name + "' must be true or false");
    }

    public static JsonNode require(ObjectNode object, String name) {
        JsonNode node = object.get(name);
        if (node == null || node.isNull()) {
            throw AgentApiException.badRequest("missing_field", "Missing required field: " + name, null);
        }
        return node;
    }

    public static @Nullable JsonNode optional(ObjectNode object, String name) {
        JsonNode node = object.get(name);
        return node == null || node.isNull() ? null : node;
    }

    public static String string(ObjectNode object, String name) {
        JsonNode node = require(object, name);
        if (!node.isTextual()) {
            throw AgentApiException.badRequest("Field '" + name + "' must be a string");
        }
        return node.asText();
    }

    public static @Nullable String optionalString(ObjectNode object, String name) {
        JsonNode node = optional(object, name);
        if (node == null) {
            return null;
        }
        if (!node.isTextual()) {
            throw AgentApiException.badRequest("Field '" + name + "' must be a string");
        }
        return node.asText();
    }

    public static int integer(ObjectNode object, String name) {
        JsonNode node = require(object, name);
        if (!node.isIntegralNumber()) {
            throw AgentApiException.badRequest("Field '" + name + "' must be an integer");
        }
        return node.asInt();
    }

    public static @Nullable Integer optionalInteger(ObjectNode object, String name) {
        JsonNode node = optional(object, name);
        if (node == null) {
            return null;
        }
        if (!node.isIntegralNumber()) {
            throw AgentApiException.badRequest("Field '" + name + "' must be an integer");
        }
        return node.asInt();
    }

    public static float number(ObjectNode object, String name) {
        JsonNode node = require(object, name);
        if (!node.isNumber()) {
            throw AgentApiException.badRequest("Field '" + name + "' must be a number");
        }
        return node.floatValue();
    }

    public static @Nullable Float optionalNumber(ObjectNode object, String name) {
        JsonNode node = optional(object, name);
        if (node == null) {
            return null;
        }
        if (!node.isNumber()) {
            throw AgentApiException.badRequest("Field '" + name + "' must be a number");
        }
        return node.floatValue();
    }

    public static boolean bool(ObjectNode object, String name) {
        JsonNode node = require(object, name);
        if (!node.isBoolean()) {
            throw AgentApiException.badRequest("Field '" + name + "' must be a boolean");
        }
        return node.asBoolean();
    }

    public static @Nullable Boolean optionalBool(ObjectNode object, String name) {
        JsonNode node = optional(object, name);
        if (node == null) {
            return null;
        }
        if (!node.isBoolean()) {
            throw AgentApiException.badRequest("Field '" + name + "' must be a boolean");
        }
        return node.asBoolean();
    }

    public static ArrayNode array(ObjectNode object, String name) {
        JsonNode node = require(object, name);
        if (!node.isArray()) {
            throw AgentApiException.badRequest("Field '" + name + "' must be an array");
        }
        return (ArrayNode) node;
    }

    public static @Nullable ArrayNode optionalArray(ObjectNode object, String name) {
        JsonNode node = optional(object, name);
        if (node == null) {
            return null;
        }
        if (!node.isArray()) {
            throw AgentApiException.badRequest("Field '" + name + "' must be an array");
        }
        return (ArrayNode) node;
    }

    public static ObjectNode object(JsonNode node, String name) {
        if (node == null || !node.isObject()) {
            throw AgentApiException.badRequest("Field '" + name + "' must be an object");
        }
        return (ObjectNode) node;
    }
}
