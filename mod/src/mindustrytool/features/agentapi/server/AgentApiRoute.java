package mindustrytool.features.agentapi.server;

import arc.util.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class AgentApiRoute {

    public interface Handler {
        AgentApiResult handle(AgentApiCall call) throws Exception;
    }

    private final String method;
    private final String path;
    private final String summary;
    private final List<AgentApiParam> params;
    private final String returns;
    private final AgentApiExecution execution;
    private final long timeoutMs;
    private final boolean batchable;
    private final Handler handler;

    private AgentApiRoute(Builder builder) {
        this.method = builder.method;
        this.path = builder.path;
        this.summary = builder.summary;
        this.params = Collections.unmodifiableList(new ArrayList<>(builder.params));
        this.returns = builder.returns;
        this.execution = builder.execution;
        this.timeoutMs = builder.timeoutMs;
        this.batchable = builder.batchable;
        this.handler = builder.handler;
    }

    public static Builder builder() {
        return new Builder();
    }

    public String method() {
        return method;
    }

    public String path() {
        return path;
    }

    public String summary() {
        return summary;
    }

    public List<AgentApiParam> params() {
        return params;
    }

    public String returns() {
        return returns;
    }

    public AgentApiExecution execution() {
        return execution;
    }

    public long timeoutMs() {
        return timeoutMs;
    }

    public boolean batchable() {
        return batchable;
    }

    public Handler handler() {
        return handler;
    }

    public static final class Builder {
        private String method;
        private String path;
        private String summary;
        private final List<AgentApiParam> params = new ArrayList<>();
        private String returns = "";
        private AgentApiExecution execution = AgentApiExecution.MAIN;
        private long timeoutMs = 10_000L;
        private boolean batchable = true;
        private Handler handler;

        public Builder method(String method) {
            this.method = method;
            return this;
        }

        public Builder path(String path) {
            this.path = path;
            return this;
        }

        public Builder summary(String summary) {
            this.summary = summary;
            return this;
        }

        public Builder params(AgentApiParam... params) {
            Collections.addAll(this.params, params);
            return this;
        }

        public Builder param(AgentApiParam param) {
            this.params.add(param);
            return this;
        }

        public Builder returns(String returns) {
            this.returns = returns;
            return this;
        }

        public Builder execution(AgentApiExecution execution) {
            this.execution = execution;
            return this;
        }

        public Builder timeout(long timeoutMs) {
            this.timeoutMs = timeoutMs;
            return this;
        }

        public Builder batchable(boolean batchable) {
            this.batchable = batchable;
            return this;
        }

        public Builder handler(Handler handler) {
            this.handler = handler;
            return this;
        }

        public AgentApiRoute build() {
            if (method == null || path == null || summary == null || handler == null) {
                throw new IllegalStateException("method, path, summary and handler are required");
            }
            if (!path.startsWith("/")) {
                throw new IllegalStateException("path must start with /");
            }
            return new AgentApiRoute(this);
        }
    }
}
