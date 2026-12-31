package mindustrytool.features.agentapi.server;

import arc.util.Nullable;

public final class AgentApiParam {

    private final String name;
    private final String type;
    private final boolean required;
    private final @Nullable String defaultValue;
    private final String description;

    private AgentApiParam(String name, String type, boolean required, @Nullable String defaultValue, String description) {
        this.name = name;
        this.type = type;
        this.required = required;
        this.defaultValue = defaultValue;
        this.description = description;
    }

    public static AgentApiParam query(String name, String type, String description) {
        return new AgentApiParam(name, type, false, null, description);
    }

    public static AgentApiParam query(String name, String type, String defaultValue, String description) {
        return new AgentApiParam(name, type, false, defaultValue, description);
    }

    public static AgentApiParam path(String name, String type, String description) {
        return new AgentApiParam(name, type, true, null, description);
    }

    public static AgentApiParam body(String name, String type, boolean required, @Nullable String defaultValue,
            String description) {
        return new AgentApiParam(name, type, required, defaultValue, description);
    }

    public String name() {
        return name;
    }

    public String type() {
        return type;
    }

    public boolean required() {
        return required;
    }

    public @Nullable String defaultValue() {
        return defaultValue;
    }

    public String description() {
        return description;
    }
}
