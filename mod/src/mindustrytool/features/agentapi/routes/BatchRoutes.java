package mindustrytool.features.agentapi.routes;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import mindustrytool.features.agentapi.server.AgentApiCall;
import mindustrytool.features.agentapi.server.AgentApiException;
import mindustrytool.features.agentapi.server.AgentApiExecution;
import mindustrytool.features.agentapi.server.AgentApiParam;
import mindustrytool.features.agentapi.server.AgentApiQuery;
import mindustrytool.features.agentapi.server.AgentApiResult;
import mindustrytool.features.agentapi.server.AgentApiRoute;
import mindustrytool.features.agentapi.server.AgentApiRouter;
import mindustrytool.features.agentapi.server.AgentApiValidation;

public final class BatchRoutes implements AgentRouteModule {

    public static final int MAX_OPS = 100;
    private static final Set<String> BATCH_FIELDS = new HashSet<>(Arrays.asList("ops", "continueOnError"));
    private static final Set<String> OP_FIELDS = new HashSet<>(Arrays.asList("method", "path", "body"));

    private final AgentApiRouter router;

    public BatchRoutes(AgentApiRouter router) {
        this.router = router;
    }

    @Override
    public void register(AgentApiRouter target) {
        target.register(AgentApiRoute.builder()
                .method("POST")
                .path("/batch")
                .summary("Execute up to 100 batchable main-thread operations sequentially in one turn")
                .params(
                        AgentApiParam.body("ops", "array", true, null, "Array of {method, path, body?}"),
                        AgentApiParam.body("continueOnError", "boolean", false, "false",
                                "Continue executing remaining ops after an error"))
                .returns("{succeeded, failed, results}")
                .timeout(30_000L)
                .batchable(false)
                .handler(this::handleBatch)
                .build());
    }

    private AgentApiResult handleBatch(AgentApiCall call) {
        ObjectNode body = call.bodyObject(BATCH_FIELDS);
        ArrayNode ops = AgentApiValidation.array(body, "ops");
        if (ops.size() > MAX_OPS) {
            throw AgentApiException.badRequest("Batch exceeds maximum of " + MAX_OPS + " operations");
        }
        Boolean continueOpt = AgentApiValidation.optionalBool(body, "continueOnError");
        boolean continueOnError = Boolean.TRUE.equals(continueOpt);

        List<Map<String, Object>> results = new ArrayList<>();
        int succeeded = 0;
        int failed = 0;

        for (int i = 0; i < ops.size(); i++) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("index", i);
            try {
                ObjectNode op = AgentApiValidation.object(ops.get(i), "ops[" + i + "]");
                AgentApiValidation.rejectUnknown(op, OP_FIELDS);
                String method = AgentApiValidation.string(op, "method").toUpperCase();
                String rawPath = AgentApiValidation.string(op, "path");
                JsonNode opBody = AgentApiValidation.optional(op, "body");
                String path = AgentApiQuery.pathOnly(rawPath);
                Map<String, String> query = AgentApiQuery.parse(AgentApiQuery.rawQueryOf(rawPath));

                row.put("method", method);
                row.put("path", rawPath);

                if ("/batch".equals(path)) {
                    throw AgentApiException.badRequest("Nested batch operations are not allowed");
                }
                AgentApiRouter.Match match = router.resolve(method, path);
                if (match == null) {
                    throw AgentApiException.notFound("Unknown route: " + method + " " + path);
                }
                AgentApiRoute route = match.route();
                if (!route.batchable() || route.execution() != AgentApiExecution.MAIN) {
                    throw AgentApiException.badRequest("Route is not batchable: " + method + " " + path);
                }
                AgentApiCall subCall = new AgentApiCall(method, path, match.pathParams(), query, opBody);
                AgentApiResult subResult = route.handler().handle(subCall);
                row.put("ok", true);
                row.put("data", subResult.data());
                succeeded++;
            } catch (AgentApiException e) {
                row.put("ok", false);
                Map<String, Object> err = new LinkedHashMap<>();
                err.put("code", e.code());
                err.put("message", e.getMessage());
                if (e.details() != null) {
                    err.put("details", e.details());
                }
                row.put("error", err);
                failed++;
                results.add(row);
                if (!continueOnError) {
                    break;
                }
                continue;
            } catch (Exception e) {
                row.put("ok", false);
                Map<String, Object> err = new LinkedHashMap<>();
                err.put("code", "internal_error");
                err.put("message", e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
                row.put("error", err);
                failed++;
                results.add(row);
                if (!continueOnError) {
                    break;
                }
                continue;
            }
            results.add(row);
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("succeeded", succeeded);
        summary.put("failed", failed);
        summary.put("results", results);
        return AgentApiResult.ok(summary);
    }
}
