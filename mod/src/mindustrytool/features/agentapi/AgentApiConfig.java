package mindustrytool.features.agentapi;

import solim.config.ConfigGroup;
import solim.config.ConfigValue;

public final class AgentApiConfig {

    public static final int DEFAULT_PORT = 47800;

    public final ConfigValue<Integer> port;
    public final ConfigValue<String> sourceVersionOverride;
    public final ConfigValue<String> localSourcePath;
    public final ConfigValue<Boolean> skipAuth;
    public final ConfigValue<Boolean> jsEnabled;

    public AgentApiConfig(ConfigGroup group) {
        port = group.intValue("port", DEFAULT_PORT);
        sourceVersionOverride = group.stringValue("source-version-override", "");
        localSourcePath = group.stringValue("local-source-path", "");
        skipAuth = group.boolValue("skip-auth", false);
        jsEnabled = group.boolValue("js-enabled", false);
    }
}
