package mindustrytool.features.agentapi;

import arc.util.Nullable;
import java.security.SecureRandom;
import solim.reactive.Signal;

public final class AgentSession {

    public enum StatusKind {
        STOPPED,
        STARTING,
        RUNNING,
        ERROR
    }

    public static final class Status {
        public final StatusKind kind;
        public final @Nullable String messageKey;
        public final @Nullable String arg;

        private Status(StatusKind kind, @Nullable String messageKey, @Nullable String arg) {
            this.kind = kind;
            this.messageKey = messageKey;
            this.arg = arg;
        }

        public static Status stopped() {
            return new Status(StatusKind.STOPPED, "feature.agent-api.status.stopped", null);
        }

        public static Status starting() {
            return new Status(StatusKind.STARTING, "feature.agent-api.status.starting", null);
        }

        public static Status running(String baseUrl) {
            return new Status(StatusKind.RUNNING, "feature.agent-api.status.running", baseUrl);
        }

        public static Status error(String messageKey, @Nullable String arg) {
            return new Status(StatusKind.ERROR, messageKey, arg);
        }

        public boolean isRunning() {
            return kind == StatusKind.RUNNING;
        }
    }

    private static final int TOKEN_BYTES = 32;

    private final Signal<Status> status = Signal.of(Status.stopped());
    private final SecureRandom random = new SecureRandom();
    private volatile String token = "";

    public Signal<Status> statusSignal() {
        return status;
    }

    public Status status() {
        return status.peek();
    }

    public void setStatus(Status next) {
        status.set(next);
    }

    public String token() {
        return token;
    }

    public String baseUrl(int port) {
        return "http://127.0.0.1:" + port;
    }

    public void generateToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        random.nextBytes(bytes);
        StringBuilder builder = new StringBuilder(TOKEN_BYTES * 2);
        for (byte value : bytes) {
            builder.append(Character.forDigit((value >> 4) & 0xF, 16));
            builder.append(Character.forDigit(value & 0xF, 16));
        }
        token = builder.toString();
    }

    public void clearToken() {
        token = "";
    }
}
