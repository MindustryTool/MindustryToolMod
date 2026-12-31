package mindustrytool.features.agentapi.server;

import arc.util.Nullable;

public class AgentApiException extends RuntimeException {

    private final int status;
    private final String code;
    private final @Nullable Object details;

    public AgentApiException(int status, String code, String message, @Nullable Object details) {
        super(message);
        this.status = status;
        this.code = code;
        this.details = details;
    }

    public AgentApiException(int status, String code, String message) {
        this(status, code, message, null);
    }

    public int status() {
        return status;
    }

    public String code() {
        return code;
    }

    public @Nullable Object details() {
        return details;
    }

    public static AgentApiException badRequest(String message) {
        return new AgentApiException(400, "bad_request", message);
    }

    public static AgentApiException badRequest(String code, String message, @Nullable Object details) {
        return new AgentApiException(400, code, message, details);
    }

    public static AgentApiException notFound(String message) {
        return new AgentApiException(404, "not_found", message);
    }

    public static AgentApiException conflict(String code, String message, @Nullable Object details) {
        return new AgentApiException(409, code, message, details);
    }

    public static AgentApiException forbidden(String message) {
        return new AgentApiException(401, "unauthorized", message);
    }

    public static AgentApiException routeDisabled(String code, String message) {
        return new AgentApiException(403, code, message);
    }

    public static AgentApiException noGame() {
        return new AgentApiException(503, "no_game", "No game is loaded");
    }

    public static AgentApiException timeout(String message, @Nullable Object details) {
        return new AgentApiException(504, "timeout", message, details);
    }

    public static AgentApiException scriptError(String message, @Nullable Object details) {
        return new AgentApiException(400, "script_error", message, details);
    }

    public static AgentApiException scriptTimeout(String message, @Nullable Object details) {
        return new AgentApiException(504, "script_timeout", message, details);
    }

    public static AgentApiException tooLarge(String message) {
        return new AgentApiException(413, "body_too_large", message);
    }

    public static AgentApiException unavailable(String message) {
        return new AgentApiException(503, "unavailable", message);
    }
}
