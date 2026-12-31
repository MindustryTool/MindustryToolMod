package mindustrytool.features.agentapi.server;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class AgentApiResponses {

    private AgentApiResponses() {
    }

    public static AgentApiResult ok() {
        return AgentApiResult.ok(null);
    }

    public static AgentApiResult object() {
        return AgentApiResult.ok(new LinkedHashMap<String, Object>());
    }

    public static List<Map<String, Object>> list() {
        return new ArrayList<>();
    }

    public static Map<String, Object> map() {
        return new LinkedHashMap<>();
    }
}
