package mindustrytool.features.agentapi.server;

import arc.util.Nullable;

public final class AgentApiResult {

    private final @Nullable Object data;
    private final @Nullable byte[] binary;
    private final @Nullable String contentType;

    private AgentApiResult(@Nullable Object data, @Nullable byte[] binary, @Nullable String contentType) {
        this.data = data;
        this.binary = binary;
        this.contentType = contentType;
    }

    public static AgentApiResult ok(@Nullable Object data) {
        return new AgentApiResult(data, null, null);
    }

    public static AgentApiResult binary(byte[] bytes, String contentType) {
        return new AgentApiResult(null, bytes, contentType);
    }

    public boolean isBinary() {
        return binary != null;
    }

    public @Nullable Object data() {
        return data;
    }

    public @Nullable byte[] binary() {
        return binary;
    }

    public @Nullable String contentType() {
        return contentType;
    }
}
