package mindustrytool.features.agentapi.services;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.LinkedHashMap;
import java.util.Map;
import mindustrytool.features.agentapi.server.AgentApiJson;

public final class AgentLogEntry {

    public static final int MAX_TEXT_LENGTH = 4096;

    private final long time;
    private final String method;
    private final String path;
    private final String argsSummary;
    private final int status;
    private final long durationMs;
    private final String responsePreview;

    public AgentLogEntry(long time, String method, String path, String argsSummary, int status, long durationMs,
            String responsePreview) {
        this.time = time;
        this.method = method != null ? method : "";
        this.path = path != null ? path : "";
        this.argsSummary = truncate(argsSummary);
        this.status = status;
        this.durationMs = durationMs;
        this.responsePreview = truncate(responsePreview);
    }

    public long time() {
        return time;
    }

    public String method() {
        return method;
    }

    public String path() {
        return path;
    }

    public String argsSummary() {
        return argsSummary;
    }

    public int status() {
        return status;
    }

    public long durationMs() {
        return durationMs;
    }

    public String responsePreview() {
        return responsePreview;
    }

    public boolean isError() {
        return status >= 400;
    }

    public String key() {
        return time + "-" + method + "-" + path + "-" + Integer.toHexString(System.identityHashCode(this));
    }

    public ObjectNode toJson() {
        ObjectNode node = AgentApiJson.nodes().objectNode();
        node.put("time", time);
        node.put("method", method);
        node.put("path", path);
        node.put("argsSummary", argsSummary);
        node.put("status", status);
        node.put("durationMs", durationMs);
        node.put("responsePreview", responsePreview);
        return node;
    }

    public Map<String, Object> toMap() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("time", time);
        map.put("method", method);
        map.put("path", path);
        map.put("argsSummary", argsSummary);
        map.put("status", status);
        map.put("durationMs", durationMs);
        map.put("responsePreview", responsePreview);
        return map;
    }

    public static AgentLogEntry fromJson(JsonNode node) {
        if (node == null || !node.isObject()) {
            return null;
        }
        long time = node.path("time").asLong(0L);
        String method = node.path("method").asText("");
        String path = node.path("path").asText("");
        String args = node.path("argsSummary").asText("");
        int status = node.path("status").asInt(0);
        long duration = node.path("durationMs").asLong(0L);
        String response = node.path("responsePreview").asText("");
        return new AgentLogEntry(time, method, path, args, status, duration, response);
    }

    private static String truncate(String value) {
        if (value == null) {
            return "";
        }
        if (value.length() <= MAX_TEXT_LENGTH) {
            return value;
        }
        return value.substring(0, MAX_TEXT_LENGTH);
    }
}
