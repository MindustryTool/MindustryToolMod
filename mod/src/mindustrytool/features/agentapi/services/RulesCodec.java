package mindustrytool.features.agentapi.services;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import mindustry.Vars;
import mindustry.game.Rules;
import mindustry.gen.Call;
import mindustry.type.UnitType;
import mindustry.world.Block;
import mindustrytool.features.agentapi.server.AgentApiException;
import mindustrytool.features.maprules.RuleDescriptor;
import mindustrytool.features.maprules.RuleDescriptors;

public final class RulesCodec {

    private RulesCodec() {
    }

    public static Map<String, Object> read(Rules rules) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (RuleDescriptor descriptor : RuleDescriptors.ALL) {
            switch (descriptor.kind) {
                case FLOAT:
                    if (descriptor.floatGetter != null) {
                        result.put(descriptor.fieldName, descriptor.floatGetter.get(rules));
                    }
                    break;
                case INT:
                    if (descriptor.intGetter != null) {
                        result.put(descriptor.fieldName, descriptor.intGetter.get(rules));
                    }
                    break;
                case BOOL:
                    if (descriptor.boolGetter != null) {
                        result.put(descriptor.fieldName, descriptor.boolGetter.get(rules));
                    }
                    break;
                case BAN_BLOCKS:
                    List<String> blocks = new ArrayList<>();
                    for (Block block : rules.bannedBlocks) {
                        blocks.add(block.name);
                    }
                    result.put(descriptor.fieldName, blocks);
                    break;
                case BAN_UNITS:
                    List<String> units = new ArrayList<>();
                    for (UnitType unit : rules.bannedUnits) {
                        units.add(unit.name);
                    }
                    result.put(descriptor.fieldName, units);
                    break;
                default:
                    break;
            }
        }
        return result;
    }

    public static Map<String, Object> apply(Rules rules, ObjectNode changes) {
        Iterator<Map.Entry<String, JsonNode>> iterator = changes.fields();
        while (iterator.hasNext()) {
            Map.Entry<String, JsonNode> entry = iterator.next();
            String key = entry.getKey();
            JsonNode value = entry.getValue();
            RuleDescriptor descriptor = RuleDescriptors.byField(key);
            if (descriptor == null) {
                descriptor = RuleDescriptors.byId(key);
            }
            if (descriptor == null) {
                throw AgentApiException.badRequest("Unknown rule: " + key);
            }
            applyOne(rules, descriptor, value);
        }
        if (Vars.net != null && Vars.net.server()) {
            Call.setRules(rules);
        }
        return read(rules);
    }

    private static void applyOne(Rules rules, RuleDescriptor descriptor, JsonNode value) {
        switch (descriptor.kind) {
            case FLOAT:
                if (!value.isNumber()) {
                    throw AgentApiException.badRequest("Rule '" + descriptor.fieldName + "' must be a number");
                }
                if (descriptor.floatSetter != null) {
                    descriptor.floatSetter.get(rules, value.floatValue());
                }
                break;
            case INT:
                if (!value.isIntegralNumber()) {
                    throw AgentApiException.badRequest("Rule '" + descriptor.fieldName + "' must be an integer");
                }
                if (descriptor.intSetter != null) {
                    descriptor.intSetter.get(rules, value.asInt());
                }
                break;
            case BOOL:
                if (!value.isBoolean()) {
                    throw AgentApiException.badRequest("Rule '" + descriptor.fieldName + "' must be a boolean");
                }
                if (descriptor.boolSetter != null) {
                    descriptor.boolSetter.get(rules, value.asBoolean());
                }
                break;
            case BAN_BLOCKS:
                if (!value.isArray()) {
                    throw AgentApiException.badRequest("Rule 'bannedBlocks' must be an array of block names");
                }
                rules.bannedBlocks.clear();
                for (int i = 0; i < value.size(); i++) {
                    JsonNode item = value.get(i);
                    if (!item.isTextual()) {
                        throw AgentApiException.badRequest("bannedBlocks[" + i + "] must be a string");
                    }
                    rules.bannedBlocks.add((Block) ContentCatalog.requireByName("block", item.asText()));
                }
                break;
            case BAN_UNITS:
                if (!value.isArray()) {
                    throw AgentApiException.badRequest("Rule 'bannedUnits' must be an array of unit names");
                }
                rules.bannedUnits.clear();
                for (int i = 0; i < value.size(); i++) {
                    JsonNode item = value.get(i);
                    if (!item.isTextual()) {
                        throw AgentApiException.badRequest("bannedUnits[" + i + "] must be a string");
                    }
                    rules.bannedUnits.add((UnitType) ContentCatalog.requireByName("unit", item.asText()));
                }
                break;
            default:
                break;
        }
    }
}
