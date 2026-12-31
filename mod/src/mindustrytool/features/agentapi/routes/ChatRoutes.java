package mindustrytool.features.agentapi.routes;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import mindustry.gen.Call;
import mindustrytool.features.agentapi.server.AgentApiException;
import mindustrytool.features.agentapi.server.AgentApiExecution;
import mindustrytool.features.agentapi.server.AgentApiParam;
import mindustrytool.features.agentapi.server.AgentApiResult;
import mindustrytool.features.agentapi.server.AgentApiRoute;
import mindustrytool.features.agentapi.server.AgentApiRouter;
import mindustrytool.features.agentapi.server.AgentApiValidation;
import mindustrytool.features.agentapi.services.AgentChatLog;

public final class ChatRoutes implements AgentRouteModule {

    private static final Set<String> TEXT_FIELDS = new HashSet<>(Arrays.asList("text"));
    private static final Set<String> COMMAND_FIELDS = new HashSet<>(Arrays.asList("command"));

    private final AgentChatLog chatLog;

    public ChatRoutes(AgentChatLog chatLog) {
        this.chatLog = chatLog;
    }

    @Override
    public void register(AgentApiRouter router) {
        router.register(AgentApiRoute.builder()
                .method("GET")
                .path("/chat")
                .summary("Read recent chat messages captured while enabled")
                .param(AgentApiParam.query("limit", "int", "100", "Maximum messages (max 500)"))
                .returns("array of {time, source, author, message}")
                .execution(AgentApiExecution.WORKER)
                .batchable(false)
                .handler(call -> AgentApiResult.ok(chatLog.snapshot(call.queryInt("limit", 100))))
                .build());

        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/chat/send")
                .summary("Send a chat message")
                .param(AgentApiParam.body("text", "string", true, null, "Message text"))
                .returns("{sent}")
                .handler(call -> {
                    ObjectNode body = call.bodyObject(TEXT_FIELDS);
                    String text = AgentApiValidation.string(body, "text");
                    if (text.trim().isEmpty()) {
                        throw AgentApiException.badRequest("Chat text must not be empty");
                    }
                    Call.sendChatMessage(text);
                    return AgentApiResult.ok(Collections.singletonMap("sent", true));
                })
                .build());

        router.register(AgentApiRoute.builder()
                .method("POST")
                .path("/command")
                .summary("Send a slash command through chat")
                .param(AgentApiParam.body("command", "string", true, null, "Command string with or without leading /"))
                .returns("{sent}")
                .handler(call -> {
                    ObjectNode body = call.bodyObject(COMMAND_FIELDS);
                    String command = AgentApiValidation.string(body, "command").trim();
                    if (command.isEmpty()) {
                        throw AgentApiException.badRequest("Command must not be empty");
                    }
                    String formatted = command.startsWith("/") ? command : "/" + command;
                    Call.sendChatMessage(formatted);
                    return AgentApiResult.ok(Collections.singletonMap("sent", true));
                })
                .build());
    }
}
