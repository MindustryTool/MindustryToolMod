package mindustrytool.features.agentapi.ai;

import arc.graphics.Pixmap;
import arc.graphics.PixmapIO.PngWriter;
import arc.util.Nullable;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import mindustrytool.features.agentapi.server.AgentApiCall;
import mindustrytool.features.agentapi.server.AgentApiException;
import mindustrytool.features.agentapi.server.AgentApiExecution;
import mindustrytool.features.agentapi.server.AgentApiJson;
import mindustrytool.features.agentapi.server.AgentApiParam;
import mindustrytool.features.agentapi.server.AgentApiQuery;
import mindustrytool.features.agentapi.server.AgentApiResult;
import mindustrytool.features.agentapi.server.AgentApiRoute;
import mindustrytool.features.agentapi.server.AgentApiRouter;
import mindustrytool.features.agentapi.server.AgentMainThreadDispatcher;
import mindustrytool.features.agentapi.services.AgentCommandLog;
import mindustrytool.features.agentapi.services.AgentLogEntry;

public final class AgentInProcessClient {

    public static final int MAX_TOOL_OUTPUT_CHARS = 12_000;
    public static final int MAX_IMAGE_DIM = 768;

    public static final class ToolOutcome {
        public final String jsonText;
        public final @Nullable String imageMeta;
        public final @Nullable String imageDataUrl;

        public ToolOutcome(String jsonText, @Nullable String imageMeta, @Nullable String imageDataUrl) {
            this.jsonText = jsonText;
            this.imageMeta = imageMeta;
            this.imageDataUrl = imageDataUrl;
        }
    }

    private final AgentApiRouter router;
    private final AgentMainThreadDispatcher dispatcher;
    private final AgentCommandLog commandLog;

    public AgentInProcessClient(AgentApiRouter router, AgentMainThreadDispatcher dispatcher,
            AgentCommandLog commandLog) {
        this.router = router;
        this.dispatcher = dispatcher;
        this.commandLog = commandLog;
    }

    public static ArrayNode toolSchemas() {
        ArrayNode tools = AgentApiJson.nodes().arrayNode();
        tools.add(functionTool("api_call",
                "Invoke any local Mindustry agent-api route directly in-process.",
                buildApiCallSchema()));
        tools.add(functionTool("list_routes",
                "List available agent-api routes, optionally filtered by substring.",
                buildListRoutesSchema()));
        tools.add(functionTool("get_route_help",
                "Get full parameter schema and return details for a specific route.",
                buildRouteHelpSchema()));
        tools.add(functionTool("ask_question",
                "Ask the user one or more questions with optional multiple-choice options and custom text input.",
                buildAskQuestionSchema()));
        return tools;
    }

    public ToolOutcome executeTool(String name, String argumentsJson) {
        JsonNode args;
        try {
            args = argumentsJson == null || argumentsJson.trim().isEmpty()
                    ? AgentApiJson.nodes().objectNode()
                    : AgentApiJson.mapper().readTree(argumentsJson);
        } catch (Exception e) {
            return new ToolOutcome(errorJson("invalid_args", "Tool arguments are not valid JSON"), null, null);
        }
        if ("list_routes".equals(name)) {
            return handleListRoutes(args);
        }
        if ("get_route_help".equals(name)) {
            return handleRouteHelp(args);
        }
        if ("api_call".equals(name)) {
            return handleApiCall(args);
        }
        if ("ask_question".equals(name)) {
            return new ToolOutcome(
                    errorJson("requires_interactive_runner", "ask_question must be handled by AgentRunner"),
                    null, null);
        }
        return new ToolOutcome(errorJson("unknown_tool", "Unknown tool: " + name), null, null);
    }

    public String compactRouteIndex() {
        StringBuilder sb = new StringBuilder();
        for (AgentApiRoute route : router.routes()) {
            sb.append(route.method()).append(' ').append(route.path()).append('\n');
        }
        return sb.toString();
    }

    private ToolOutcome handleListRoutes(JsonNode args) {
        String filter = args.path("filter").asText("").trim().toLowerCase(Locale.ROOT);
        List<Map<String, Object>> matches = new ArrayList<>();
        for (AgentApiRoute route : router.routes()) {
            String key = (route.method() + " " + route.path() + " " + route.summary()).toLowerCase(Locale.ROOT);
            if (!filter.isEmpty() && !key.contains(filter)) {
                continue;
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("method", route.method());
            item.put("path", route.path());
            item.put("summary", route.summary());
            matches.add(item);
        }
        return new ToolOutcome(toJson(matches), null, null);
    }

    private ToolOutcome handleRouteHelp(JsonNode args) {
        String method = args.path("method").asText("GET").trim().toUpperCase(Locale.ROOT);
        String path = normalizePath(args.path("path").asText(""));
        AgentApiRouter.Match match = router.resolve(method, path);
        if (match == null) {
            return new ToolOutcome(errorJson("not_found", "Unknown route: " + method + " " + path), null, null);
        }
        AgentApiRoute route = match.route();
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("method", route.method());
        info.put("path", route.path());
        info.put("summary", route.summary());
        info.put("returns", route.returns());
        info.put("batchable", route.batchable());
        List<Map<String, Object>> params = new ArrayList<>();
        for (AgentApiParam param : route.params()) {
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("name", param.name());
            p.put("type", param.type());
            p.put("required", param.required());
            if (param.defaultValue() != null) {
                p.put("default", param.defaultValue());
            }
            p.put("description", param.description());
            params.add(p);
        }
        info.put("params", params);
        return new ToolOutcome(toJson(info), null, null);
    }

    private ToolOutcome handleApiCall(JsonNode args) {
        long start = System.currentTimeMillis();
        String method = args.path("method").asText("GET").trim().toUpperCase(Locale.ROOT);
        String rawPath = normalizePath(args.path("path").asText(""));
        String path = rawPath;
        String rawQuery = "";
        int qIndex = rawPath.indexOf('?');
        if (qIndex >= 0) {
            path = rawPath.substring(0, qIndex);
            rawQuery = rawPath.substring(qIndex + 1);
        }
        Map<String, String> queryParams = new LinkedHashMap<>(AgentApiQuery.parse(rawQuery));
        JsonNode queryNode = args.get("query");
        if (queryNode != null && queryNode.isObject()) {
            Iterator<Map.Entry<String, JsonNode>> fields = queryNode.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> entry = fields.next();
                JsonNode val = entry.getValue();
                if (val != null && !val.isNull()) {
                    queryParams.put(entry.getKey(), val.isTextual() ? val.asText() : val.toString());
                }
            }
        }
        JsonNode bodyNode = args.get("body");
        if (bodyNode != null && bodyNode.isNull()) {
            bodyNode = null;
        }
        String argsSummary = bodyNode != null ? bodyNode.toString() : rawQuery;
        String logPath = queryParams.isEmpty() ? path : path + "?" + buildQueryPreview(queryParams);
        int status = 500;
        String responsePreview = "";
        try {
            AgentApiRouter.Match match = router.resolve(method, path);
            if (match == null) {
                throw AgentApiException.notFound("Unknown route: " + method + " " + path);
            }
            AgentApiCall call = new AgentApiCall(method, path, match.pathParams(), queryParams, bodyNode);
            AgentApiRoute route = match.route();
            AgentApiResult result = route.execution() == AgentApiExecution.WORKER
                    ? route.handler().handle(call)
                    : dispatcher.dispatch(route.handler(), call, route.timeoutMs());
            status = 200;
            if (result.isBinary()) {
                byte[] bytes = result.binary() != null ? result.binary() : new byte[0];
                String contentType = result.contentType() != null ? result.contentType() : "application/octet-stream";
                responsePreview = "[" + contentType + " " + bytes.length + " bytes]";
                return handleBinaryResult(contentType, bytes);
            }
            Map<String, Object> envelope = new LinkedHashMap<>();
            envelope.put("ok", true);
            envelope.put("data", result.data());
            String json = truncate(toJson(envelope));
            responsePreview = json;
            return new ToolOutcome(json, null, null);
        } catch (AgentApiException e) {
            status = e.status();
            String json = errorJson(e.code(), e.getMessage(), e.details());
            responsePreview = json;
            return new ToolOutcome(json, null, null);
        } catch (Throwable t) {
            status = 500;
            String message = t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
            String json = errorJson("internal_error", message);
            responsePreview = json;
            return new ToolOutcome(json, null, null);
        } finally {
            long duration = System.currentTimeMillis() - start;
            commandLog.append(new AgentLogEntry(start, method, logPath, truncate(argsSummary), status, duration,
                    truncate(responsePreview)));
        }
    }

    private ToolOutcome handleBinaryResult(String contentType, byte[] bytes) {
        int width = 0;
        int height = 0;
        String dataUrl = null;
        if ("image/png".equalsIgnoreCase(contentType)) {
            int[] dims = readPngSize(bytes);
            width = dims[0];
            height = dims[1];
            dataUrl = encodeDownscaledPngDataUrl(bytes, width, height);
        }
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("contentType", contentType);
        meta.put("bytes", bytes.length);
        if (width > 0 && height > 0) {
            meta.put("width", width);
            meta.put("height", height);
        }
        meta.put("attached", dataUrl != null);
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("ok", true);
        envelope.put("data", meta);
        String label = width > 0 && height > 0
                ? width + "x" + height + " PNG (" + bytes.length + " bytes)"
                : contentType + " (" + bytes.length + " bytes)";
        return new ToolOutcome(toJson(envelope), label, dataUrl);
    }

    public static int[] readPngSize(byte[] bytes) {
        if (bytes.length >= 24 && (bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G') {
            int width = ((bytes[16] & 0xFF) << 24) | ((bytes[17] & 0xFF) << 16) | ((bytes[18] & 0xFF) << 8)
                    | (bytes[19] & 0xFF);
            int height = ((bytes[20] & 0xFF) << 24) | ((bytes[21] & 0xFF) << 16) | ((bytes[22] & 0xFF) << 8)
                    | (bytes[23] & 0xFF);
            return new int[] { width, height };
        }
        return new int[] { 0, 0 };
    }

    private static @Nullable String encodeDownscaledPngDataUrl(byte[] pngBytes, int width, int height) {
        try {
            byte[] finalBytes = pngBytes;
            if (width > MAX_IMAGE_DIM || height > MAX_IMAGE_DIM) {
                Pixmap source = new Pixmap(pngBytes);
                try {
                    float scale = Math.min((float) MAX_IMAGE_DIM / source.width, (float) MAX_IMAGE_DIM / source.height);
                    int nextW = Math.max(1, Math.round(source.width * scale));
                    int nextH = Math.max(1, Math.round(source.height * scale));
                    Pixmap resized = new Pixmap(nextW, nextH);
                    PngWriter writer = new PngWriter();
                    try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                        resized.draw(source, 0, 0, source.width, source.height, 0, 0, nextW, nextH, false, true);
                        writer.setFlipY(false);
                        writer.write(out, resized);
                        finalBytes = out.toByteArray();
                    } finally {
                        writer.dispose();
                        resized.dispose();
                    }
                } finally {
                    source.dispose();
                }
            }
            if (finalBytes.length > 2 * 1024 * 1024) {
                return null;
            }
            return "data:image/png;base64," + Base64.getEncoder().encodeToString(finalBytes);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String normalizePath(String raw) {
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return "/";
        }
        return trimmed.startsWith("/") ? trimmed : "/" + trimmed;
    }

    private static String buildQueryPreview(Map<String, String> params) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> entry : params.entrySet()) {
            if (sb.length() > 0) {
                sb.append('&');
            }
            sb.append(entry.getKey()).append('=').append(entry.getValue());
        }
        return sb.toString();
    }

    private static String toJson(Object value) {
        try {
            return AgentApiJson.mapper().writeValueAsString(value);
        } catch (Exception e) {
            return errorJson("serialization_error", e.getMessage());
        }
    }

    private static String errorJson(String code, @Nullable String message) {
        return errorJson(code, message, null);
    }

    private static String errorJson(String code, @Nullable String message, @Nullable Object details) {
        Map<String, Object> error = new LinkedHashMap<>();
        error.put("code", code);
        error.put("message", message != null ? message : code);
        if (details != null) {
            error.put("details", details);
        }
        return toJson(Collections.singletonMap("error", error));
    }

    private static String truncate(String text) {
        if (text.length() <= MAX_TOOL_OUTPUT_CHARS) {
            return text;
        }
        return text.substring(0, MAX_TOOL_OUTPUT_CHARS) + "...[truncated]";
    }

    private static ObjectNode functionTool(String name, String description, ObjectNode parameters) {
        ObjectNode tool = AgentApiJson.nodes().objectNode();
        tool.put("type", "function");
        ObjectNode fn = tool.putObject("function");
        fn.put("name", name);
        fn.put("description", description);
        fn.set("parameters", parameters);
        return tool;
    }

    private static ObjectNode buildApiCallSchema() {
        ObjectNode schema = AgentApiJson.nodes().objectNode();
        schema.put("type", "object");
        ObjectNode props = schema.putObject("properties");
        ObjectNode method = props.putObject("method");
        method.put("type", "string");
        ArrayNode enumArr = method.putArray("enum");
        enumArr.add("GET");
        enumArr.add("POST");
        props.putObject("path").put("type", "string").put("description", "Route path, e.g. /state or /blocks/place");
        props.putObject("query").put("type", "object").put("description", "Optional query parameters");
        props.putObject("body").put("type", "object").put("description", "Optional JSON request body");
        ArrayNode req = schema.putArray("required");
        req.add("method");
        req.add("path");
        return schema;
    }

    private static ObjectNode buildListRoutesSchema() {
        ObjectNode schema = AgentApiJson.nodes().objectNode();
        schema.put("type", "object");
        ObjectNode props = schema.putObject("properties");
        props.putObject("filter").put("type", "string").put("description", "Optional case-insensitive filter");
        return schema;
    }

    private static ObjectNode buildRouteHelpSchema() {
        ObjectNode schema = AgentApiJson.nodes().objectNode();
        schema.put("type", "object");
        ObjectNode props = schema.putObject("properties");
        props.putObject("method").put("type", "string");
        props.putObject("path").put("type", "string");
        ArrayNode req = schema.putArray("required");
        req.add("method");
        req.add("path");
        return schema;
    }

    private static ObjectNode buildAskQuestionSchema() {
        ObjectNode schema = AgentApiJson.nodes().objectNode();
        schema.put("type", "object");
        ObjectNode props = schema.putObject("properties");
        ObjectNode questions = props.putObject("questions");
        questions.put("type", "array");
        questions.put("description", "Up to 8 questions to ask the user in a step-by-step prompt.");
        ObjectNode item = questions.putObject("items");
        item.put("type", "object");
        ObjectNode itemProps = item.putObject("properties");
        itemProps.putObject("question").put("type", "string")
                .put("description", "Question text shown to the user.");
        ObjectNode options = itemProps.putObject("options");
        options.put("type", "array");
        options.put("description", "Optional list of preset choice labels. Leave empty for free-text only.");
        options.putObject("items").put("type", "string");
        itemProps.putObject("is_multi_select").put("type", "boolean")
                .put("description", "Whether the user may select multiple options.");
        ArrayNode itemReq = item.putArray("required");
        itemReq.add("question");
        ArrayNode req = schema.putArray("required");
        req.add("questions");
        return schema;
    }
}
