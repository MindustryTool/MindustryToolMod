package mindustrytool.features.agentapi.routes;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import mindustrytool.features.agentapi.server.AgentApiException;
import mindustrytool.features.agentapi.server.AgentApiParam;
import mindustrytool.features.agentapi.server.AgentApiResult;
import mindustrytool.features.agentapi.server.AgentApiRoute;
import mindustrytool.features.agentapi.server.AgentApiRouter;
import mindustrytool.features.agentapi.server.AgentApiValidation;
import mindustrytool.features.agentapi.services.LogicGuideService;
import mindustrytool.features.agentapi.services.WorldMutationService;

public final class BuildRoutes implements AgentRouteModule {

    private static final Set<String> BLOCKS_FIELDS = new HashSet<>(Arrays.asList("blocks"));
    private static final Set<String> CONFIGURE_FIELDS = new HashSet<>(
            Arrays.asList("x", "y", "config", "enabled", "rotation"));
    private static final Set<String> LINK_FIELDS = new HashSet<>(Arrays.asList("from", "to"));
    private static final Set<String> CREATE_LINK_FIELDS = new HashSet<>(Arrays.asList("from", "to", "name"));
    private static final Set<String> LOGIC_WRITE_FIELDS = new HashSet<>(Arrays.asList("x", "y", "code", "strict"));
    private static final Set<String> FILL_FIELDS = new HashSet<>(
            Arrays.asList("x", "y", "width", "height", "block", "rotation", "team", "replace"));
    private static final Set<String> MEMORY_WRITE_FIELDS = new HashSet<>(Arrays.asList("x", "y", "values"));

    @Override
    public void register(AgentApiRouter router) {
        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/blocks/place")
                .summary("Place one or more blocks with direct host authority")
                .param(AgentApiParam.body("blocks", "array", true, null,
                        "Array of {x, y, block, rotation?, team?, replace?, config?}"))
                .returns("{placed, failed, results}")
                .handler(call -> {
                    ObjectNode body = call.bodyObject(BLOCKS_FIELDS);
                    ArrayNode blocks = AgentApiValidation.array(body, "blocks");
                    return AgentApiResult.ok(WorldMutationService.placeBlocks(blocks));
                })
                .build());

        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/blocks/destroy")
                .summary("Destroy one or more blocks idempotently")
                .param(AgentApiParam.body("blocks", "array", true, null, "Array of {x, y}"))
                .returns("{removed, results}")
                .handler(call -> {
                    ObjectNode body = call.bodyObject(BLOCKS_FIELDS);
                    ArrayNode blocks = AgentApiValidation.array(body, "blocks");
                    return AgentApiResult.ok(WorldMutationService.destroyBlocks(blocks));
                })
                .build());

        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/blocks/configure")
                .summary("Configure a building's config value, enabled flag, or rotation")
                .params(
                        AgentApiParam.body("x", "int", true, null, "Tile X"),
                        AgentApiParam.body("y", "int", true, null, "Tile Y"),
                        AgentApiParam.body("config", "any", false, null, "Encoded block config"),
                        AgentApiParam.body("enabled", "boolean", false, null, "Enable/disable building"),
                        AgentApiParam.body("rotation", "int", false, null, "Rotation 0-3"))
                .returns("updated building details")
                .handler(call -> AgentApiResult.ok(
                        WorldMutationService.configureBuilding(call.bodyObject(CONFIGURE_FIELDS))))
                .build());

        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/links/create")
                .summary("Link a logic processor or power node to another building")
                .params(
                        AgentApiParam.body("from", "object", true, null, "Source tile {x, y}"),
                        AgentApiParam.body("to", "object", true, null, "Target tile {x, y}"),
                        AgentApiParam.body("name", "string", false, null, "Optional explicit logic link name"))
                .returns("link update result")
                .handler(call -> {
                    ObjectNode body = call.bodyObject(CREATE_LINK_FIELDS);
                    ObjectNode from = AgentApiValidation.object(AgentApiValidation.require(body, "from"), "from");
                    ObjectNode to = AgentApiValidation.object(AgentApiValidation.require(body, "to"), "to");
                    String name = AgentApiValidation.optionalString(body, "name");
                    return AgentApiResult.ok(WorldMutationService.createLink(from, to, name));
                })
                .build());

        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/links/remove")
                .summary("Remove a link from a logic processor or power node")
                .params(
                        AgentApiParam.body("from", "object", true, null, "Source tile {x, y}"),
                        AgentApiParam.body("to", "object", true, null, "Target tile {x, y}"))
                .returns("link removal result")
                .handler(call -> {
                    ObjectNode body = call.bodyObject(LINK_FIELDS);
                    ObjectNode from = AgentApiValidation.object(AgentApiValidation.require(body, "from"), "from");
                    ObjectNode to = AgentApiValidation.object(AgentApiValidation.require(body, "to"), "to");
                    return AgentApiResult.ok(WorldMutationService.removeLink(from, to));
                })
                .build());

        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/blocks/fill")
                .summary("Fill a rectangular region of blocks in one call (max 4096 tiles)")
                .params(
                        AgentApiParam.body("x", "int", true, null, "Start tile X"),
                        AgentApiParam.body("y", "int", true, null, "Start tile Y"),
                        AgentApiParam.body("width", "int", true, null, "Rectangle width in tiles"),
                        AgentApiParam.body("height", "int", true, null, "Rectangle height in tiles"),
                        AgentApiParam.body("block", "string", true, null, "Block name"),
                        AgentApiParam.body("rotation", "int", false, "0", "Rotation 0-3"),
                        AgentApiParam.body("team", "string", false, "player team", "Team name or id"),
                        AgentApiParam.body("replace", "boolean", false, "false", "Replace occupied tiles"))
                .returns("{x, y, width, height, block, team, placed, skipped}")
                .handler(call -> {
                    ObjectNode body = call.bodyObject(FILL_FIELDS);
                    int x = AgentApiValidation.integer(body, "x");
                    int y = AgentApiValidation.integer(body, "y");
                    int width = AgentApiValidation.integer(body, "width");
                    int height = AgentApiValidation.integer(body, "height");
                    String block = AgentApiValidation.string(body, "block");
                    Integer rotation = AgentApiValidation.optionalInteger(body, "rotation");
                    String team = AgentApiValidation.optionalString(body, "team");
                    Boolean replace = AgentApiValidation.optionalBool(body, "replace");
                    return AgentApiResult.ok(WorldMutationService.fillBlocks(
                            x, y, width, height, block, rotation, team, Boolean.TRUE.equals(replace)));
                })
                .build());

        router.register(AgentApiRoute.builder()
                .method("GET")
                .path("/logic/guide")
                .summary("Read compact mlog guide: syntax, live limits, instructions, constraints, and debug steps")
                .params(
                        AgentApiParam.query("section", "string", "overview",
                                "overview, basics, blocks, instructions, world, constraints, debug, or all"),
                        AgentApiParam.query("instruction", "string",
                                "Specific opcode name for notes, live enums, and example"),
                        AgentApiParam.query("privileged", "boolean", "false",
                                "Include world-processor-only instructions"))
                .returns("compact mlog guide JSON")
                .handler(call -> AgentApiResult.ok(LogicGuideService.query(
                        call.queryParam("section"),
                        call.queryParam("instruction"),
                        call.queryBool("privileged", false))))
                .build());

        router.register(AgentApiRoute.builder()
                .method("GET")
                .path("/logic/read")
                .summary("Read decoded mlog code, links, ipt, counter, textBuffer, and vars from a processor")
                .params(
                        AgentApiParam.query("x", "int", "Processor tile X"),
                        AgentApiParam.query("y", "int", "Processor tile Y"),
                        AgentApiParam.query("includeBuiltins", "boolean", "false",
                                "Include built-in @ constants and variables"))
                .returns("{x, y, block, team, code, links, ipt, privileged, counter, textBuffer, vars}")
                .handler(call -> {
                    if (call.queryParam("x") == null || call.queryParam("y") == null) {
                        throw AgentApiException.badRequest("Query parameters 'x' and 'y' are required");
                    }
                    int x = call.queryInt("x", 0);
                    int y = call.queryInt("y", 0);
                    boolean includeBuiltins = call.queryBool("includeBuiltins", false);
                    return AgentApiResult.ok(WorldMutationService.readLogicDetail(x, y, includeBuiltins));
                })
                .build());

        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/logic/write")
                .summary("Replace the mlog instructions of a logic processor and report invalid lines")
                .params(
                        AgentApiParam.body("x", "int", true, null, "Processor tile X"),
                        AgentApiParam.body("y", "int", true, null, "Processor tile Y"),
                        AgentApiParam.body("code", "array", true, null, "Array of mlog instruction lines"),
                        AgentApiParam.body("strict", "boolean", false, "false",
                                "Reject with 400 without overwriting if invalid lines exist"))
                .returns("updated logic processor with instructionCount and invalidLines")
                .handler(call -> {
                    ObjectNode body = call.bodyObject(LOGIC_WRITE_FIELDS);
                    int x = AgentApiValidation.integer(body, "x");
                    int y = AgentApiValidation.integer(body, "y");
                    ArrayNode code = AgentApiValidation.array(body, "code");
                    Boolean strict = AgentApiValidation.optionalBool(body, "strict");
                    return AgentApiResult.ok(WorldMutationService.writeLogic(x, y, code, Boolean.TRUE.equals(strict)));
                })
                .build());

        router.register(AgentApiRoute.builder()
                .method("GET")
                .path("/memory")
                .summary("Read values from a memory-cell, memory-bank, or world-cell")
                .params(
                        AgentApiParam.query("x", "int", "Memory tile X"),
                        AgentApiParam.query("y", "int", "Memory tile Y"),
                        AgentApiParam.query("start", "int", "0", "First slot index"),
                        AgentApiParam.query("count", "int", "64", "Number of slots to read"))
                .returns("{x, y, block, capacity, start, count, values}")
                .handler(call -> {
                    if (call.queryParam("x") == null || call.queryParam("y") == null) {
                        throw AgentApiException.badRequest("Query parameters 'x' and 'y' are required");
                    }
                    int x = call.queryInt("x", 0);
                    int y = call.queryInt("y", 0);
                    int start = call.queryInt("start", 0);
                    int count = call.queryInt("count", 64);
                    return AgentApiResult.ok(WorldMutationService.readMemory(x, y, start, count));
                })
                .build());

        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/memory/write")
                .summary("Write values to slots of a memory-cell, memory-bank, or world-cell")
                .params(
                        AgentApiParam.body("x", "int", true, null, "Memory tile X"),
                        AgentApiParam.body("y", "int", true, null, "Memory tile Y"),
                        AgentApiParam.body("values", "object", true, null, "Map of slot index string to value"))
                .returns("{x, y, capacity, written}")
                .handler(call -> {
                    ObjectNode body = call.bodyObject(MEMORY_WRITE_FIELDS);
                    int x = AgentApiValidation.integer(body, "x");
                    int y = AgentApiValidation.integer(body, "y");
                    ObjectNode values = AgentApiValidation.object(AgentApiValidation.require(body, "values"), "values");
                    return AgentApiResult.ok(WorldMutationService.writeMemory(x, y, values));
                })
                .build());
    }
}
