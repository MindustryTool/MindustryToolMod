package mindustrytool.features.agentapi.routes;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import mindustrytool.features.agentapi.server.AgentApiException;
import mindustrytool.features.agentapi.server.AgentApiParam;
import mindustrytool.features.agentapi.server.AgentApiResult;
import mindustrytool.features.agentapi.server.AgentApiRoute;
import mindustrytool.features.agentapi.server.AgentApiRouter;
import mindustrytool.features.agentapi.server.AgentApiValidation;
import mindustrytool.features.agentapi.services.SchematicService;

public final class SchematicRoutes implements AgentRouteModule {

    private static final Set<String> SAVE_FIELDS = new HashSet<>(Arrays.asList(
            "x", "y", "width", "height", "name", "description", "labels"));
    private static final Set<String> PLACE_FIELDS = new HashSet<>(Arrays.asList(
            "name", "data", "x", "y", "team", "rotation", "force"));
    private static final Set<String> IMPORT_FIELDS = new HashSet<>(Arrays.asList("data", "save", "name"));
    private static final Set<String> EXPORT_FIELDS = new HashSet<>(Arrays.asList("name"));

    @Override
    public void register(AgentApiRouter router) {
        router.register(AgentApiRoute.builder()
                .method("GET")
                .path("/schematics")
                .summary("List saved schematics in Mindustry's schematic library")
                .param(AgentApiParam.query("query", "string", "Optional name substring filter"))
                .returns("array of schematic summaries")
                .handler(call -> AgentApiResult.ok(SchematicService.list(call.queryParam("query"))))
                .build());

        router.register(AgentApiRoute.builder()
                .method("GET")
                .path("/schematics/read")
                .summary("Read full tile list and metadata of a saved schematic")
                .param(AgentApiParam.query("name", "string", "Schematic name"))
                .returns("{name, description, width, height, tiles, labels, tags}")
                .handler(call -> {
                    String name = call.queryParam("name");
                    if (name == null || name.trim().isEmpty()) {
                        throw AgentApiException.badRequest("Query parameter 'name' is required");
                    }
                    return AgentApiResult.ok(SchematicService.read(name.trim()));
                })
                .build());

        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/schematics/save")
                .summary("Capture a world tile region and save it as a schematic")
                .params(
                        AgentApiParam.body("x", "int", true, null, "Start tile X"),
                        AgentApiParam.body("y", "int", true, null, "Start tile Y"),
                        AgentApiParam.body("width", "int", true, null, "Region width"),
                        AgentApiParam.body("height", "int", true, null, "Region height"),
                        AgentApiParam.body("name", "string", true, null, "Schematic name"),
                        AgentApiParam.body("description", "string", false, null, "Schematic description"),
                        AgentApiParam.body("labels", "array", false, null, "Optional string labels"))
                .returns("schematic summary")
                .handler(call -> {
                    ObjectNode body = call.bodyObject(SAVE_FIELDS);
                    List<String> labels = new ArrayList<>();
                    ArrayNode arr = AgentApiValidation.optionalArray(body, "labels");
                    if (arr != null) {
                        for (int i = 0; i < arr.size(); i++) {
                            labels.add(arr.get(i).asText());
                        }
                    }
                    return AgentApiResult.ok(SchematicService.save(
                            AgentApiValidation.integer(body, "x"),
                            AgentApiValidation.integer(body, "y"),
                            AgentApiValidation.integer(body, "width"),
                            AgentApiValidation.integer(body, "height"),
                            AgentApiValidation.string(body, "name"),
                            AgentApiValidation.optionalString(body, "description"),
                            labels));
                })
                .build());

        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/schematics/place")
                .summary("Place a saved schematic or base64 schematic string into the current world")
                .params(
                        AgentApiParam.body("name", "string", false, null, "Saved schematic name"),
                        AgentApiParam.body("data", "string", false, null, "Base64 schematic string"),
                        AgentApiParam.body("x", "int", true, null, "Origin tile X"),
                        AgentApiParam.body("y", "int", true, null, "Origin tile Y"),
                        AgentApiParam.body("team", "string", false, "player team", "Team name or id"),
                        AgentApiParam.body("rotation", "int", false, "0", "Quarter-turn rotation (0-3)"),
                        AgentApiParam.body("force", "boolean", false, "false", "Overwrite existing tiles"))
                .returns("{placed, x, y, width, height, team}")
                .handler(call -> {
                    ObjectNode body = call.bodyObject(PLACE_FIELDS);
                    Integer rotation = AgentApiValidation.optionalInteger(body, "rotation");
                    return AgentApiResult.ok(SchematicService.place(
                            AgentApiValidation.optionalString(body, "name"),
                            AgentApiValidation.optionalString(body, "data"),
                            AgentApiValidation.integer(body, "x"),
                            AgentApiValidation.integer(body, "y"),
                            AgentApiValidation.optionalString(body, "team"),
                            rotation != null ? rotation : 0,
                            Boolean.TRUE.equals(AgentApiValidation.optionalBool(body, "force"))));
                })
                .build());

        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/schematics/import")
                .summary("Decode a base64 schematic string and optionally add it to the library")
                .params(
                        AgentApiParam.body("data", "string", true, null, "Base64 schematic string"),
                        AgentApiParam.body("save", "boolean", false, "true", "Save into Vars.schematics"),
                        AgentApiParam.body("name", "string", false, null, "Optional name override"))
                .returns("schematic summary")
                .handler(call -> {
                    ObjectNode body = call.bodyObject(IMPORT_FIELDS);
                    boolean save = !Boolean.FALSE.equals(AgentApiValidation.optionalBool(body, "save"));
                    return AgentApiResult.ok(SchematicService.importBase64(
                            AgentApiValidation.string(body, "data"),
                            save,
                            AgentApiValidation.optionalString(body, "name")));
                })
                .build());

        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/schematics/export")
                .summary("Export a saved schematic as a base64 string")
                .param(AgentApiParam.body("name", "string", true, null, "Saved schematic name"))
                .returns("{name, data}")
                .handler(call -> {
                    ObjectNode body = call.bodyObject(EXPORT_FIELDS);
                    return AgentApiResult.ok(SchematicService.exportBase64(AgentApiValidation.string(body, "name")));
                })
                .build());
    }
}
