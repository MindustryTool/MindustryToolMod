package mindustrytool.features.agentapi.server;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;

public final class AgentApiJson {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private AgentApiJson() {
    }

    public static ObjectMapper mapper() {
        return MAPPER;
    }

    public static JsonNodeFactory nodes() {
        return MAPPER.getNodeFactory();
    }
}
