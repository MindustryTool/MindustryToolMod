package mindustrytool.features.agentapi.ai;

import arc.util.Nullable;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.List;
import mindustrytool.features.agentapi.server.AgentApiJson;

public final class AiChatMessage {

    public static final class ToolCall {
        public final String id;
        public final String name;
        public final String argumentsJson;

        public ToolCall(String id, String name, String argumentsJson) {
            this.id = id;
            this.name = name;
            this.argumentsJson = argumentsJson;
        }

        public ObjectNode toJson() {
            ObjectNode node = AgentApiJson.nodes().objectNode();
            node.put("id", id);
            node.put("name", name);
            node.put("argumentsJson", argumentsJson);
            return node;
        }

        public static @Nullable ToolCall fromJson(JsonNode node) {
            if (node == null || !node.isObject()) {
                return null;
            }
            String id = node.path("id").asText("");
            String name = node.path("name").asText("");
            String args = node.path("argumentsJson").asText("{}");
            if (name.isEmpty()) {
                return null;
            }
            return new ToolCall(id, name, args);
        }
    }

    public final String id;
    public final String role;
    public final String content;
    public final long time;
    public final @Nullable String toolCallId;
    public final @Nullable String toolName;
    public final @Nullable String toolArgsJson;
    public final List<ToolCall> toolCalls;
    public final @Nullable String imageMeta;
    public final @Nullable String imageDataUrl;
    public final @Nullable String errorDetails;

    public AiChatMessage(
            String id,
            String role,
            String content,
            long time,
            @Nullable String toolCallId,
            @Nullable String toolName,
            @Nullable String toolArgsJson,
            @Nullable List<ToolCall> toolCalls,
            @Nullable String imageMeta,
            @Nullable String imageDataUrl) {
        this(id, role, content, time, toolCallId, toolName, toolArgsJson, toolCalls, imageMeta, imageDataUrl, null);
    }

    public AiChatMessage(
            String id,
            String role,
            String content,
            long time,
            @Nullable String toolCallId,
            @Nullable String toolName,
            @Nullable String toolArgsJson,
            @Nullable List<ToolCall> toolCalls,
            @Nullable String imageMeta,
            @Nullable String imageDataUrl,
            @Nullable String errorDetails) {
        this.id = id;
        this.role = role;
        this.content = content != null ? content : "";
        this.time = time;
        this.toolCallId = toolCallId;
        this.toolName = toolName;
        this.toolArgsJson = toolArgsJson;
        this.toolCalls = toolCalls != null ? new ArrayList<>(toolCalls) : new ArrayList<>();
        this.imageMeta = imageMeta;
        this.imageDataUrl = imageDataUrl;
        this.errorDetails = errorDetails;
    }

    public static AiChatMessage user(String id, String content) {
        return new AiChatMessage(id, "user", content, System.currentTimeMillis(), null, null, null, null, null, null);
    }

    public static AiChatMessage userImage(String id, String content, String imageMeta, String imageDataUrl) {
        return new AiChatMessage(id, "user", content, System.currentTimeMillis(), null, null, null, null, imageMeta,
                imageDataUrl);
    }

    public static AiChatMessage assistant(String id, String content, @Nullable List<ToolCall> calls) {
        return new AiChatMessage(id, "assistant", content, System.currentTimeMillis(), null, null, null, calls, null,
                null);
    }

    public static AiChatMessage tool(String id, String toolCallId, String toolName, String argsJson, String result,
            @Nullable String imageMeta) {
        return new AiChatMessage(id, "tool", result, System.currentTimeMillis(), toolCallId, toolName, argsJson, null,
                imageMeta, null);
    }

    public static AiChatMessage error(String id, String message) {
        return error(id, message, null);
    }

    public static AiChatMessage error(String id, String message, @Nullable String errorDetails) {
        return new AiChatMessage(id, "error", message, System.currentTimeMillis(), null, null, null, null, null, null,
                errorDetails);
    }

    public ObjectNode toJson(boolean includeImageData) {
        ObjectNode node = AgentApiJson.nodes().objectNode();
        node.put("id", id);
        node.put("role", role);
        node.put("content", content);
        node.put("time", time);
        if (toolCallId != null) {
            node.put("toolCallId", toolCallId);
        }
        if (toolName != null) {
            node.put("toolName", toolName);
        }
        if (toolArgsJson != null) {
            node.put("toolArgsJson", toolArgsJson);
        }
        if (!toolCalls.isEmpty()) {
            ArrayNode arr = node.putArray("toolCalls");
            for (ToolCall call : toolCalls) {
                arr.add(call.toJson());
            }
        }
        if (imageMeta != null) {
            node.put("imageMeta", imageMeta);
        }
        if (includeImageData && imageDataUrl != null) {
            node.put("imageDataUrl", imageDataUrl);
        }
        if (errorDetails != null && !errorDetails.isEmpty()) {
            node.put("errorDetails", errorDetails);
        }
        return node;
    }

    public static @Nullable AiChatMessage fromJson(JsonNode node) {
        if (node == null || !node.isObject()) {
            return null;
        }
        String id = node.path("id").asText("");
        String role = node.path("role").asText("");
        if (id.isEmpty() || role.isEmpty()) {
            return null;
        }
        String content = node.path("content").asText("");
        long time = node.path("time").asLong(0L);
        String toolCallId = node.hasNonNull("toolCallId") ? node.get("toolCallId").asText() : null;
        String toolName = node.hasNonNull("toolName") ? node.get("toolName").asText() : null;
        String toolArgsJson = node.hasNonNull("toolArgsJson") ? node.get("toolArgsJson").asText() : null;
        String imageMeta = node.hasNonNull("imageMeta") ? node.get("imageMeta").asText() : null;
        String errorDetails = node.hasNonNull("errorDetails") ? node.get("errorDetails").asText() : null;
        List<ToolCall> calls = new ArrayList<>();
        JsonNode callsNode = node.get("toolCalls");
        if (callsNode != null && callsNode.isArray()) {
            for (JsonNode c : callsNode) {
                ToolCall parsed = ToolCall.fromJson(c);
                if (parsed != null) {
                    calls.add(parsed);
                }
            }
        }
        return new AiChatMessage(id, role, content, time, toolCallId, toolName, toolArgsJson, calls, imageMeta, null,
                errorDetails);
    }

    public int approxChars() {
        int total = content.length();
        if (toolArgsJson != null) {
            total += toolArgsJson.length();
        }
        for (ToolCall call : toolCalls) {
            total += call.name.length() + call.argumentsJson.length();
        }
        return total;
    }

    public String key() {
        return id;
    }
}
