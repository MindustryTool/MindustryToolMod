package mindustrytool.features.agentapi.routes;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import mindustrytool.features.agentapi.server.AgentApiParam;
import mindustrytool.features.agentapi.server.AgentApiResult;
import mindustrytool.features.agentapi.server.AgentApiRoute;
import mindustrytool.features.agentapi.server.AgentApiRouter;
import mindustrytool.features.agentapi.server.AgentApiValidation;
import mindustrytool.features.agentapi.services.AgentOverlayRenderer;

public final class OverlayRoutes implements AgentRouteModule {

    private static final Set<String> DRAW_FIELDS = new HashSet<>(Arrays.asList(
            "id", "space", "items", "ttlSeconds", "replace"));
    private static final Set<String> CLEAR_FIELDS = new HashSet<>(Arrays.asList("id", "space"));

    private final AgentOverlayRenderer renderer;

    public OverlayRoutes(AgentOverlayRenderer renderer) {
        this.renderer = renderer;
    }

    @Override
    public void register(AgentApiRouter router) {
        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/overlay/draw")
                .summary("Draw temporary world-space or screen-space boxes, circles, lines, arrows, paths, or labels")
                .params(
                        AgentApiParam.body("id", "string", false, "default", "Annotation group id"),
                        AgentApiParam.body("space", "string", false, "world", "world or screen"),
                        AgentApiParam.body("items", "array", true, null,
                                "Array of {type, x, y, w?/h?/radius?/x2?/y2?/points?/text?, color?, stroke?, filled?}"),
                        AgentApiParam.body("ttlSeconds", "number", false, "10", "Fade duration (0 = persistent)"),
                        AgentApiParam.body("replace", "boolean", false, "false", "Clear matching group id first"))
                .returns("{id, space, added, active, ttlSeconds}")
                .handler(call -> {
                    ObjectNode body = call.bodyObject(DRAW_FIELDS);
                    String idRaw = AgentApiValidation.optionalString(body, "id");
                    String id = idRaw != null && !idRaw.trim().isEmpty() ? idRaw.trim() : "default";
                    String spaceRaw = AgentApiValidation.optionalString(body, "space");
                    String space = spaceRaw != null && !spaceRaw.trim().isEmpty()
                            ? spaceRaw.trim()
                            : AgentOverlayRenderer.SPACE_WORLD;
                    ArrayNode items = AgentApiValidation.array(body, "items");
                    Float ttlRaw = AgentApiValidation.optionalNumber(body, "ttlSeconds");
                    float ttl = ttlRaw != null ? ttlRaw : AgentOverlayRenderer.DEFAULT_TTL_SEC;
                    boolean replace = Boolean.TRUE.equals(AgentApiValidation.optionalBool(body, "replace"));
                    return AgentApiResult.ok(renderer.draw(id, space, items, ttl, replace));
                })
                .build());

        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/overlay/clear")
                .summary("Clear active agent overlay annotations by optional id and/or space")
                .params(
                        AgentApiParam.body("id", "string", false, null, "Optional group id to clear"),
                        AgentApiParam.body("space", "string", false, null, "Optional space (world or screen)"))
                .returns("{removed, active}")
                .handler(call -> {
                    ObjectNode body = call.body() != null && !call.body().isNull()
                            ? call.bodyObject(CLEAR_FIELDS)
                            : null;
                    String id = body != null ? AgentApiValidation.optionalString(body, "id") : null;
                    String space = body != null ? AgentApiValidation.optionalString(body, "space") : null;
                    return AgentApiResult.ok(renderer.clear(id, space));
                })
                .build());
    }
}
