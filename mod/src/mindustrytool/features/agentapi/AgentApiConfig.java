package mindustrytool.features.agentapi;

import solim.config.ConfigGroup;
import solim.config.ConfigValue;

public final class AgentApiConfig {

    public static final int DEFAULT_PORT = 47800;
    public static final String TAB_CLOUD = "cloud";
    public static final String TAB_LOCAL = "local";
    public static final String PROVIDER_PROXY = "proxy";
    public static final String PROVIDER_BYOK = "byok";
    public static final String DEFAULT_BYOK_BASE_URL = "https://openrouter.ai/api/v1";
    public static final String DEFAULT_MODEL = "nvidia/nemotron-3.5-super-vl:free";

    public final ConfigValue<Integer> port;
    public final ConfigValue<String> sourceVersionOverride;
    public final ConfigValue<String> localSourcePath;
    public final ConfigValue<Boolean> skipAuth;
    public final ConfigValue<Boolean> jsEnabled;
    public final ConfigValue<String> settingsTab;
    public final ConfigValue<String> cloudProvider;
    public final ConfigValue<String> byokApiKey;
    public final ConfigValue<String> byokModel;
    public final ConfigValue<String> byokBaseUrl;

    public AgentApiConfig(ConfigGroup group) {
        port = group.intValue("port", DEFAULT_PORT);
        sourceVersionOverride = group.stringValue("source-version-override", "");
        localSourcePath = group.stringValue("local-source-path", "");
        skipAuth = group.boolValue("skip-auth", false);
        jsEnabled = group.boolValue("js-enabled", false);
        settingsTab = group.stringValue("settings-tab", TAB_CLOUD);
        cloudProvider = group.stringValue("cloud-provider", PROVIDER_PROXY);
        byokApiKey = group.stringValue("byok-api-key", "");
        byokModel = group.stringValue("byok-model", DEFAULT_MODEL);
        byokBaseUrl = group.stringValue("byok-base-url", DEFAULT_BYOK_BASE_URL);
    }

    public boolean isByok() {
        return PROVIDER_BYOK.equals(cloudProvider.get());
    }

    public String effectiveModel() {
        String raw = byokModel.get();
        return raw != null && !raw.trim().isEmpty() ? raw.trim() : DEFAULT_MODEL;
    }

    public String effectiveBaseUrl() {
        String raw = byokBaseUrl.get();
        String trimmed = raw != null && !raw.trim().isEmpty() ? raw.trim() : DEFAULT_BYOK_BASE_URL;
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }

    public String effectiveApiKey() {
        String raw = byokApiKey.get();
        return raw != null ? raw.trim() : "";
    }
}
