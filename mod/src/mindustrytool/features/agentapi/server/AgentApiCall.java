package mindustrytool.features.agentapi.server;

import arc.util.Nullable;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Collections;
import java.util.Map;
import java.util.Set;

public final class AgentApiCall {

    private final String method;
    private final String path;
    private final Map<String, String> pathParams;
    private final Map<String, String> query;
    private final @Nullable JsonNode body;

    public AgentApiCall(String method, String path, Map<String, String> pathParams, Map<String, String> query,
            @Nullable JsonNode body) {
        this.method = method;
        this.path = path;
        this.pathParams = Collections.unmodifiableMap(pathParams);
        this.query = Collections.unmodifiableMap(query);
        this.body = body;
    }

    public String method() {
        return method;
    }

    public String path() {
        return path;
    }

    public Map<String, String> pathParams() {
        return pathParams;
    }

    public String pathParam(String name) {
        String value = pathParams.get(name);
        if (value == null) {
            throw AgentApiException.badRequest("Missing path parameter: " + name);
        }
        return value;
    }

    public int pathInt(String name) {
        return AgentApiValidation.parseInt(pathParam(name), name);
    }

    public Map<String, String> query() {
        return query;
    }

    public @Nullable String queryParam(String name) {
        return query.get(name);
    }

    public String queryString(String name, String defaultValue) {
        String value = query.get(name);
        return value == null || value.isEmpty() ? defaultValue : value;
    }

    public int queryInt(String name, int defaultValue) {
        String value = query.get(name);
        return value == null || value.isEmpty() ? defaultValue : AgentApiValidation.parseInt(value, name);
    }

    public long queryLong(String name, long defaultValue) {
        String value = query.get(name);
        return value == null || value.isEmpty() ? defaultValue : AgentApiValidation.parseLong(value, name);
    }

    public boolean queryBool(String name, boolean defaultValue) {
        String value = query.get(name);
        return value == null || value.isEmpty() ? defaultValue : AgentApiValidation.parseBool(value, name);
    }

    public @Nullable JsonNode body() {
        return body;
    }

    public ObjectNode bodyObject() {
        if (body == null || !body.isObject()) {
            throw AgentApiException.badRequest("Request body must be a JSON object");
        }
        return (ObjectNode) body;
    }

    public ObjectNode bodyObject(Set<String> allowedFields) {
        ObjectNode object = bodyObject();
        AgentApiValidation.rejectUnknown(object, allowedFields);
        return object;
    }
}
