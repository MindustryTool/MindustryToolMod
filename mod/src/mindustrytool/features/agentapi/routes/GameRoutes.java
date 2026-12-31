package mindustrytool.features.agentapi.routes;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import mindustrytool.features.agentapi.server.AgentApiExecution;
import mindustrytool.features.agentapi.server.AgentApiParam;
import mindustrytool.features.agentapi.server.AgentApiResult;
import mindustrytool.features.agentapi.server.AgentApiRoute;
import mindustrytool.features.agentapi.server.AgentApiRouter;
import mindustrytool.features.agentapi.server.AgentApiValidation;
import mindustrytool.features.agentapi.services.GameLifecycleService;

public final class GameRoutes implements AgentRouteModule {

    private static final Set<String> NEW_FIELDS = new HashSet<>(Arrays.asList("width", "height", "floor", "name",
            "core", "coreX", "coreY"));
    private static final Set<String> NAME_FIELDS = new HashSet<>(Arrays.asList("name"));

    private final GameLifecycleService lifecycle;

    public GameRoutes(GameLifecycleService lifecycle) {
        this.lifecycle = lifecycle;
    }

    @Override
    public void register(AgentApiRouter router) {
        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/game/new")
                .summary("Create a blank map (16-500) and start playing immediately")
                .params(
                        AgentApiParam.body("width", "int", true, null, "Map width (16-500)"),
                        AgentApiParam.body("height", "int", true, null, "Map height (16-500)"),
                        AgentApiParam.body("floor", "string", false, "stone", "Floor block name"),
                        AgentApiParam.body("name", "string", false, "agent-map", "Map name"),
                        AgentApiParam.body("core", "string", false, null, "Optional core block name to place"),
                        AgentApiParam.body("coreX", "int", false, null, "Optional core tile X (defaults to width/2)"),
                        AgentApiParam.body("coreY", "int", false, null, "Optional core tile Y (defaults to height/2)"))
                .returns("{name, width, height, floor, core?, coreX?, coreY?}")
                .timeout(30_000L)
                .batchable(false)
                .handler(call -> {
                    ObjectNode body = call.bodyObject(NEW_FIELDS);
                    int width = AgentApiValidation.integer(body, "width");
                    int height = AgentApiValidation.integer(body, "height");
                    String floor = AgentApiValidation.optionalString(body, "floor");
                    String name = AgentApiValidation.optionalString(body, "name");
                    String core = AgentApiValidation.optionalString(body, "core");
                    Integer coreX = AgentApiValidation.optionalInteger(body, "coreX");
                    Integer coreY = AgentApiValidation.optionalInteger(body, "coreY");
                    return AgentApiResult.ok(lifecycle.newGame(width, height, floor, name, core, coreX, coreY));
                })
                .build());

        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/game/save")
                .summary("Save current world to agent saves directory")
                .param(AgentApiParam.body("name", "string", true, null, "Save name [A-Za-z0-9_-]{1,64}"))
                .returns("{name, bytes}")
                .timeout(30_000L)
                .batchable(false)
                .handler(call -> {
                    ObjectNode body = call.bodyObject(NAME_FIELDS);
                    return AgentApiResult.ok(lifecycle.save(AgentApiValidation.string(body, "name")));
                })
                .build());

        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/game/load")
                .summary("Load a saved world from agent saves directory")
                .param(AgentApiParam.body("name", "string", true, null, "Save name [A-Za-z0-9_-]{1,64}"))
                .returns("{name, loaded}")
                .timeout(30_000L)
                .batchable(false)
                .handler(call -> {
                    ObjectNode body = call.bodyObject(NAME_FIELDS);
                    return AgentApiResult.ok(lifecycle.load(AgentApiValidation.string(body, "name")));
                })
                .build());

        router.register(AgentApiRoute.builder()
                .method("GET")
                .path("/game/saves")
                .summary("List saves in agent saves directory")
                .returns("array of {name, bytes, modified}")
                .execution(AgentApiExecution.WORKER)
                .batchable(false)
                .handler(call -> AgentApiResult.ok(lifecycle.listSaves()))
                .build());

        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/game/quit")
                .summary("Quit current game and return to menu state")
                .returns("{gameLoaded}")
                .batchable(false)
                .handler(call -> AgentApiResult.ok(lifecycle.quit()))
                .build());
    }
}
