package mindustrytool.features.agentapi;

import arc.util.Nullable;
import solim.config.ConfigGroup;
import solim.config.ConfigValue;

public final class AgentApiConfig {

    public static final int DEFAULT_PORT = 47800;
    public static final String TAB_CLOUD = "cloud";
    public static final String TAB_LOCAL = "local";
    public static final String PROVIDER_PROXY = "proxy";
    public static final String PROVIDER_BYOK = "byok";
    public static final String PROTOCOL_OPENAI = "openai";
    public static final String PROTOCOL_GEMINI = "gemini";
    public static final String PROTOCOL_ANTHROPIC = "anthropic";
    public static final String DEFAULT_BYOK_BASE_URL = "https://openrouter.ai/api/v1";
    public static final String DEFAULT_MODEL = "nvidia/nemotron-3.5-super-vl:free";
    public static final String DEFAULT_GEMINI_BASE_URL = "https://generativelanguage.googleapis.com/v1beta";
    public static final String DEFAULT_GEMINI_MODEL = "gemini-2.5-flash";
    public static final String DEFAULT_ANTHROPIC_BASE_URL = "https://api.anthropic.com/v1";
    public static final String DEFAULT_ANTHROPIC_MODEL = "claude-sonnet-4-6";

    public final ConfigValue<Integer> port;
    public final ConfigValue<String> sourceVersionOverride;
    public final ConfigValue<String> localSourcePath;
    public final ConfigValue<Boolean> skipAuth;
    public final ConfigValue<Boolean> jsEnabled;
    public final ConfigValue<String> settingsTab;
    public final ConfigValue<String> cloudProvider;
    public final ConfigValue<String> byokProtocol;
    public final ConfigValue<String> byokApiKey;
    public final ConfigValue<String> byokModel;
    public final ConfigValue<String> byokBaseUrl;
    public final ConfigValue<String> geminiApiKey;
    public final ConfigValue<String> geminiModel;
    public final ConfigValue<String> geminiBaseUrl;
    public final ConfigValue<String> anthropicApiKey;
    public final ConfigValue<String> anthropicModel;
    public final ConfigValue<String> anthropicBaseUrl;

    public AgentApiConfig(ConfigGroup group) {
        port = group.intValue("port", DEFAULT_PORT);
        sourceVersionOverride = group.stringValue("source-version-override", "");
        localSourcePath = group.stringValue("local-source-path", "");
        skipAuth = group.boolValue("skip-auth", false);
        jsEnabled = group.boolValue("js-enabled", false);
        settingsTab = group.stringValue("settings-tab", TAB_CLOUD);
        cloudProvider = group.stringValue("cloud-provider", PROVIDER_PROXY);
        byokProtocol = group.stringValue("byok-protocol", PROTOCOL_OPENAI);
        byokApiKey = group.stringValue("byok-api-key", "");
        byokModel = group.stringValue("byok-model", DEFAULT_MODEL);
        byokBaseUrl = group.stringValue("byok-base-url", DEFAULT_BYOK_BASE_URL);
        geminiApiKey = group.stringValue("gemini-api-key", "");
        geminiModel = group.stringValue("gemini-model", DEFAULT_GEMINI_MODEL);
        geminiBaseUrl = group.stringValue("gemini-base-url", DEFAULT_GEMINI_BASE_URL);
        anthropicApiKey = group.stringValue("anthropic-api-key", "");
        anthropicModel = group.stringValue("anthropic-model", DEFAULT_ANTHROPIC_MODEL);
        anthropicBaseUrl = group.stringValue("anthropic-base-url", DEFAULT_ANTHROPIC_BASE_URL);
    }

    public boolean isByok() {
        return PROVIDER_BYOK.equals(cloudProvider.get());
    }

    public String activeProtocol() {
        return isByok() ? normalizeProtocol(byokProtocol.get()) : PROTOCOL_OPENAI;
    }

    public static String normalizeProtocol(@Nullable String raw) {
        if (PROTOCOL_GEMINI.equals(raw)) {
            return PROTOCOL_GEMINI;
        }
        if (PROTOCOL_ANTHROPIC.equals(raw)) {
            return PROTOCOL_ANTHROPIC;
        }
        return PROTOCOL_OPENAI;
    }

    public ConfigValue<String> apiKeyConfig(String protocol) {
        String normalized = normalizeProtocol(protocol);
        return PROTOCOL_GEMINI.equals(normalized) ? geminiApiKey
                : PROTOCOL_ANTHROPIC.equals(normalized) ? anthropicApiKey
                        : byokApiKey;
    }

    public ConfigValue<String> modelConfig(String protocol) {
        String normalized = normalizeProtocol(protocol);
        return PROTOCOL_GEMINI.equals(normalized) ? geminiModel
                : PROTOCOL_ANTHROPIC.equals(normalized) ? anthropicModel
                        : byokModel;
    }

    public ConfigValue<String> baseUrlConfig(String protocol) {
        String normalized = normalizeProtocol(protocol);
        return PROTOCOL_GEMINI.equals(normalized) ? geminiBaseUrl
                : PROTOCOL_ANTHROPIC.equals(normalized) ? anthropicBaseUrl
                        : byokBaseUrl;
    }

    public static String defaultModel(String protocol) {
        String normalized = normalizeProtocol(protocol);
        return PROTOCOL_GEMINI.equals(normalized) ? DEFAULT_GEMINI_MODEL
                : PROTOCOL_ANTHROPIC.equals(normalized) ? DEFAULT_ANTHROPIC_MODEL
                        : DEFAULT_MODEL;
    }

    public static String defaultBaseUrl(String protocol) {
        String normalized = normalizeProtocol(protocol);
        return PROTOCOL_GEMINI.equals(normalized) ? DEFAULT_GEMINI_BASE_URL
                : PROTOCOL_ANTHROPIC.equals(normalized) ? DEFAULT_ANTHROPIC_BASE_URL
                        : DEFAULT_BYOK_BASE_URL;
    }

    public String effectiveModel() {
        return effectiveModel(activeProtocol());
    }

    public String effectiveModel(String protocol) {
        String raw = modelConfig(protocol).get();
        return raw != null && !raw.trim().isEmpty() ? raw.trim() : defaultModel(protocol);
    }

    public String effectiveBaseUrl() {
        return effectiveBaseUrl(activeProtocol());
    }

    public String effectiveBaseUrl(String protocol) {
        String raw = baseUrlConfig(protocol).get();
        String trimmed = raw != null && !raw.trim().isEmpty() ? raw.trim() : defaultBaseUrl(protocol);
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }

    public String effectiveApiKey() {
        return effectiveApiKey(activeProtocol());
    }

    public String effectiveApiKey(String protocol) {
        String raw = apiKeyConfig(protocol).get();
        return raw != null ? raw.trim() : "";
    }
}
