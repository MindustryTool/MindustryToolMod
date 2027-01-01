package mindustrytool.features.agentapi.ui;

import static solim.UI.*;

import arc.Core;
import arc.scene.Element;
import arc.util.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import mindustry.gen.Icon;
import mindustry.graphics.Pal;
import mindustrytool.components.FileIcon;
import mindustrytool.components.SettingCard;
import mindustrytool.components.SettingScaffold;
import mindustrytool.components.WebStyles;
import mindustrytool.features.agentapi.AgentApiConfig;
import mindustrytool.features.agentapi.AgentApiFeature;
import mindustrytool.features.agentapi.AgentSession.StatusKind;
import mindustrytool.features.agentapi.ai.AiModelDiscovery;
import mindustrytool.features.agentapi.ai.AiModelDiscovery.ModelInfo;
import mindustrytool.services.auth.MindustryAuthProvider;
import solim.core.Component;
import solim.input.SolimTextField;
import solim.reactive.Effect;
import solim.reactive.Readable;
import solim.reactive.Signal;

public class AgentApiSettingsView extends Component {

    private static final class ProtocolModelState {
        final Signal<List<ModelInfo>> models = Signal.of(new ArrayList<>());
        final Signal<Boolean> loading = Signal.of(false);
        final Signal<String> error = Signal.of("");
        final Signal<Integer> fetchedCount = Signal.of(-1);
        int requestGeneration;
    }

    private final AgentApiFeature feature;
    private final Signal<Boolean> tokenVisible = Signal.of(false);
    private final Signal<Boolean> apiKeyVisible = Signal.of(false);
    private final Signal<Boolean> loggedIn = Signal.of(false);
    private final Signal<String> portInput;
    private final Signal<Boolean> portInvalid = Signal.of(false);
    private final Map<String, ProtocolModelState> modelStates = new HashMap<>();
    private @Nullable AgentModelPickerDialog activePicker;

    public AgentApiSettingsView(AgentApiFeature feature) {
        this.feature = feature;
        Integer storedPort = feature.config.port.get();
        this.portInput = Signal.of(String.valueOf(storedPort != null ? storedPort : AgentApiConfig.DEFAULT_PORT));
        modelStates.put(AgentApiConfig.PROTOCOL_OPENAI, new ProtocolModelState());
        modelStates.put(AgentApiConfig.PROTOCOL_GEMINI, new ProtocolModelState());
        modelStates.put(AgentApiConfig.PROTOCOL_ANTHROPIC, new ProtocolModelState());
        refreshAuth();
    }

    @Override
    protected void onDispose() {
        if (activePicker != null) {
            activePicker.hide();
            activePicker = null;
        }
    }

    private void refreshAuth() {
        loggedIn.set(MindustryAuthProvider.getInstance().isLoggedIn());
    }

    @Override
    protected Element build() {
        Effect.of(portInput, raw -> portInvalid.set(!feature.updatePort(raw)));

        Readable<Boolean> isLocalTab = feature.config.settingsTab.signal()
                .map(AgentApiConfig.TAB_LOCAL::equals);
        Readable<Boolean> isCloudTab = isLocalTab.map(local -> !Boolean.TRUE.equals(local));

        return SettingScaffold.build(() -> {
            headerCard(isCloudTab);
            tabBar(isCloudTab, isLocalTab);

            when(isCloudTab).props(growX()).thenDo(() -> {
                column().props(growX(), gap(unit(3))).children(() -> {
                    cloudProviderCard();
                    cloudActionsCard();
                    scriptCard();
                });
            });

            when(isLocalTab).props(growX()).thenDo(() -> {
                column().props(growX(), gap(unit(3))).children(() -> {
                    statusCard();
                    tokenCard();
                    scriptCard();
                    configCard();
                    localActionsCard();
                });
            });
        });
    }

    private Component headerCard(Readable<Boolean> isCloudTab) {
        Readable<String> badge = isCloudTab.map(cloud -> Boolean.TRUE.equals(cloud)
                ? Core.bundle.get("feature.agent-api.badge.cloud-ai")
                : Core.bundle.get("feature.agent-api.badge.local-api"));
        return SettingCard.header(
                feature.getMetadata() != null ? feature.getMetadata().getIcon() : null,
                feature.getName(),
                badge,
                feature.getDescription());
    }

    private Component tabBar(Readable<Boolean> isCloudTab, Readable<Boolean> isLocalTab) {
        return SettingCard.card().children(() -> {
            row().props(growX(), gap(unit(1.5f))).children(() -> {
                button(() -> feature.config.settingsTab.set(AgentApiConfig.TAB_CLOUD))
                        .props(style(WebStyles.tab()), checked(isCloudTab), growX(), height(unit(10)),
                                prefHeight(unit(10)), gap(unit(1.5f)))
                        .children(() -> {
                            icon(Icon.chat).props(size(unit(5)), prefWidth(unit(5)), prefHeight(unit(5)));
                            text(Core.bundle.get("feature.agent-api.tab.cloud"));
                        });

                button(() -> feature.config.settingsTab.set(AgentApiConfig.TAB_LOCAL))
                        .props(style(WebStyles.tab()), checked(isLocalTab), growX(), height(unit(10)),
                                prefHeight(unit(10)), gap(unit(1.5f)))
                        .children(() -> {
                            icon(Icon.terminal).props(size(unit(5)), prefWidth(unit(5)), prefHeight(unit(5)));
                            text(Core.bundle.get("feature.agent-api.tab.local"));
                        });
            });
        });
    }

    private Component cloudProviderCard() {
        Readable<Boolean> isByok = feature.config.cloudProvider.signal()
                .map(AgentApiConfig.PROVIDER_BYOK::equals);
        Readable<Boolean> isProxy = isByok.map(byok -> !Boolean.TRUE.equals(byok));

        return SettingCard.section(Icon.chat, Core.bundle.get("feature.agent-api.cloud.provider"), () -> {
            wrap().props(growX(), gap(unit(1.5f))).children(() -> {
                button(Core.bundle.get("feature.agent-api.cloud.mode.proxy"),
                        () -> feature.config.cloudProvider.set(AgentApiConfig.PROVIDER_PROXY))
                        .props(style(WebStyles.filterChipText()), checked(isProxy),
                                height(unit(10)), prefHeight(unit(10)), paddingX(unit(2.5f)));

                button(Core.bundle.get("feature.agent-api.cloud.mode.byok"),
                        () -> feature.config.cloudProvider.set(AgentApiConfig.PROVIDER_BYOK))
                        .props(style(WebStyles.filterChipText()), checked(isByok),
                                height(unit(10)), prefHeight(unit(10)), paddingX(unit(2.5f)));
            });

            when(isProxy).props(growX()).thenDo(() -> {
                column().props(growX(), gap(unit(2))).children(() -> {
                    text(Core.bundle.get("feature.agent-api.cloud.proxy-desc"))
                            .props(color(WebStyles.Colors.GHOST_FG), fontScale(0.85f), textWrap(true), growX(), left());

                    when(loggedIn.map(ok -> !Boolean.TRUE.equals(ok))).props(growX()).thenDo(() -> {
                        column().props(growX(), gap(unit(1.5f))).children(() -> {
                            text(Core.bundle.get("feature.agent-api.chat.login-required"))
                                    .props(color(WebStyles.Colors.DANGER), fontScale(0.85f), textWrap(true), growX(),
                                            left());
                            button(Core.bundle.get("feature.agent-api.chat.button.login"), () -> {
                                MindustryAuthProvider.getInstance().login().whenComplete((v, err) -> {
                                    if (Core.app != null) {
                                        Core.app.post(this::refreshAuth);
                                    }
                                });
                            }).props(style(WebStyles.primaryText()), height(unit(10)), prefHeight(unit(10)),
                                    paddingX(unit(2.5f)));
                        });
                    });
                });
            });

            when(isByok).props(growX()).thenDo(() -> {
                Readable<String> protocolSignal = feature.config.byokProtocol.signal()
                        .map(AgentApiConfig::normalizeProtocol);
                Readable<Boolean> isOpenAi = protocolSignal.map(AgentApiConfig.PROTOCOL_OPENAI::equals);
                Readable<Boolean> isGemini = protocolSignal.map(AgentApiConfig.PROTOCOL_GEMINI::equals);
                Readable<Boolean> isAnthropic = protocolSignal.map(AgentApiConfig.PROTOCOL_ANTHROPIC::equals);

                column().props(growX(), gap(unit(2))).children(() -> {
                    column().props(growX(), gap(unit(1))).children(() -> {
                        text(Core.bundle.get("feature.agent-api.cloud.protocol"))
                                .props(color(WebStyles.Colors.GHOST_FG), left());
                        wrap().props(growX(), gap(unit(1.5f))).children(() -> {
                            button(Core.bundle.get("feature.agent-api.cloud.protocol.openai"),
                                    () -> feature.config.byokProtocol.set(AgentApiConfig.PROTOCOL_OPENAI))
                                    .props(style(WebStyles.filterChipText()), checked(isOpenAi),
                                            height(unit(9)), prefHeight(unit(9)), paddingX(unit(2f)));

                            button(Core.bundle.get("feature.agent-api.cloud.protocol.gemini"),
                                    () -> feature.config.byokProtocol.set(AgentApiConfig.PROTOCOL_GEMINI))
                                    .props(style(WebStyles.filterChipText()), checked(isGemini),
                                            height(unit(9)), prefHeight(unit(9)), paddingX(unit(2f)));

                            button(Core.bundle.get("feature.agent-api.cloud.protocol.anthropic"),
                                    () -> feature.config.byokProtocol.set(AgentApiConfig.PROTOCOL_ANTHROPIC))
                                    .props(style(WebStyles.filterChipText()), checked(isAnthropic),
                                            height(unit(9)), prefHeight(unit(9)), paddingX(unit(2f)));
                        });
                    });

                    divider().props(color(WebStyles.Colors.SECTION_BORDER));

                    when(isOpenAi).props(growX()).thenDo(() -> protocolFields(AgentApiConfig.PROTOCOL_OPENAI));
                    when(isGemini).props(growX()).thenDo(() -> protocolFields(AgentApiConfig.PROTOCOL_GEMINI));
                    when(isAnthropic).props(growX()).thenDo(() -> protocolFields(AgentApiConfig.PROTOCOL_ANTHROPIC));
                });
            });
        });
    }

    private Component protocolFields(String protocol) {
        ProtocolModelState state = modelState(protocol);
        Readable<Boolean> hasKey = feature.config.apiKeyConfig(protocol).signal()
                .map(k -> k != null && !k.trim().isEmpty());
        Readable<Boolean> refreshDisabled = computed(() -> !Boolean.TRUE.equals(hasKey.get())
                || Boolean.TRUE.equals(state.loading.get()));
        Readable<String> modelStatus = computed(() -> {
            if (Boolean.TRUE.equals(state.loading.get())) {
                return Core.bundle.get("feature.agent-api.models.loading");
            }
            String err = state.error.get();
            if (err != null && !err.isEmpty()) {
                return err;
            }
            Integer count = state.fetchedCount.get();
            if (count != null && count >= 0) {
                return Core.bundle.format("feature.agent-api.models.count", count);
            }
            return "";
        });
        Readable<Boolean> hasModelStatus = modelStatus.map(s -> s != null && !s.isEmpty());
        Readable<Boolean> hasModelError = state.error.map(e -> e != null && !e.isEmpty());

        return column().props(growX(), gap(unit(2))).children(() -> {
            column().props(growX(), gap(unit(1))).children(() -> {
                text(Core.bundle.get("feature.agent-api.cloud.api-key"))
                        .props(color(WebStyles.Colors.GHOST_FG), left());
                row().props(growX(), gap(unit(1.5f)), center()).children(() -> {
                    SolimTextField keyField = textField(feature.config.apiKeyConfig(protocol).signal())
                            .props(growX(), height(unit(10)), prefHeight(unit(10)));
                    Effect.of(apiKeyVisible, visible -> {
                        if (keyField.field() != null) {
                            keyField.field().setPasswordMode(!Boolean.TRUE.equals(visible));
                            keyField.field().setPasswordCharacter('•');
                        }
                    });
                    button(() -> apiKeyVisible.set(!Boolean.TRUE.equals(apiKeyVisible.peek())))
                            .props(style(WebStyles.ghost()), size(unit(10)), prefWidth(unit(10)),
                                    prefHeight(unit(10)),
                                    tooltip(apiKeyVisible.map(v -> Boolean.TRUE.equals(v)
                                            ? Core.bundle.get("feature.agent-api.button.hide")
                                            : Core.bundle.get("feature.agent-api.button.reveal"))))
                            .children(() -> icon(apiKeyVisible.map(v -> Boolean.TRUE.equals(v)
                                    ? FileIcon.of("eye-off.png", Icon.eye)
                                    : FileIcon.of("eye.png", Icon.eye)))
                                    .props(size(unit(5)), prefWidth(unit(5)), prefHeight(unit(5))));
                });
                text(Core.bundle.get("feature.agent-api.cloud.api-key-note"))
                        .props(color(WebStyles.Colors.GHOST_FG), fontScale(0.85f), textWrap(true), growX(), left());
            });

            divider().props(color(WebStyles.Colors.SECTION_BORDER));

            column().props(growX(), gap(unit(1))).children(() -> {
                text(Core.bundle.get("feature.agent-api.cloud.model"))
                        .props(color(WebStyles.Colors.GHOST_FG), left());
                row().props(growX(), gap(unit(1.5f)), center()).children(() -> {
                    SolimTextField modelField = textField(feature.config.modelConfig(protocol).signal())
                            .props(growX(), height(unit(10)), prefHeight(unit(10)));
                    modelField.setPlaceholder(AgentApiConfig.defaultModel(protocol));

                    button(() -> openModelPicker(protocol))
                            .props(style(WebStyles.outline()), size(unit(10)), prefWidth(unit(10)),
                                    prefHeight(unit(10)),
                                    tooltip(Core.bundle.get("feature.agent-api.models.select-tooltip")))
                            .children(() -> icon(FileIcon.of("chevron-down.png", Icon.downOpen))
                                    .props(size(unit(5)), prefWidth(unit(5)), prefHeight(unit(5))));

                    button(() -> fetchModels(protocol, true))
                            .props(style(WebStyles.outline()), size(unit(10)), prefWidth(unit(10)),
                                    prefHeight(unit(10)),
                                    disabled(refreshDisabled),
                                    tooltip(Core.bundle.get("feature.agent-api.models.refresh")))
                            .children(() -> icon(FileIcon.of("refresh-cw.png", Icon.refresh))
                                    .props(size(unit(5)), prefWidth(unit(5)), prefHeight(unit(5))));
                });
                when(hasModelStatus).props(growX()).thenDo(() -> {
                    text(modelStatus).props(
                            color(hasModelError.map(err -> Boolean.TRUE.equals(err)
                                    ? WebStyles.Colors.DANGER
                                    : WebStyles.Colors.GHOST_FG)),
                            fontScale(0.85f), textWrap(true), growX(), left());
                });
            });

            divider().props(color(WebStyles.Colors.SECTION_BORDER));

            column().props(growX(), gap(unit(1))).children(() -> {
                text(Core.bundle.get("feature.agent-api.cloud.base-url"))
                        .props(color(WebStyles.Colors.GHOST_FG), left());
                SolimTextField baseUrlField = textField(feature.config.baseUrlConfig(protocol).signal())
                        .props(growX(), height(unit(10)), prefHeight(unit(10)));
                baseUrlField.setPlaceholder(AgentApiConfig.defaultBaseUrl(protocol));
            });
        });
    }

    private ProtocolModelState modelState(String protocol) {
        String normalized = AgentApiConfig.normalizeProtocol(protocol);
        ProtocolModelState state = modelStates.get(normalized);
        if (state == null) {
            state = new ProtocolModelState();
            modelStates.put(normalized, state);
        }
        return state;
    }

    private void openModelPicker(String protocol) {
        ProtocolModelState state = modelState(protocol);
        String apiKey = feature.config.effectiveApiKey(protocol);
        String baseUrl = feature.config.effectiveBaseUrl(protocol);
        List<ModelInfo> cached = !apiKey.isEmpty()
                ? AiModelDiscovery.getCached(protocol, baseUrl, apiKey)
                : null;
        if (cached != null) {
            state.models.set(cached);
            state.error.set("");
            state.fetchedCount.set(cached.size());
        } else if (!apiKey.isEmpty() && !Boolean.TRUE.equals(state.loading.peek())) {
            fetchModels(protocol, false);
        }
        if (activePicker != null) {
            activePicker.hide();
        }
        activePicker = new AgentModelPickerDialog(
                feature.config.modelConfig(protocol),
                state.models,
                state.loading,
                state.error,
                () -> fetchModels(protocol, true));
        activePicker.show();
    }

    private void fetchModels(String protocol, boolean forceRefresh) {
        ProtocolModelState state = modelState(protocol);
        String apiKey = feature.config.effectiveApiKey(protocol);
        String baseUrl = feature.config.effectiveBaseUrl(protocol);
        if (apiKey.isEmpty()) {
            state.error.set(Core.bundle.get("feature.agent-api.chat.byok-key-required"));
            return;
        }
        final int generation = ++state.requestGeneration;
        state.loading.set(true);
        state.error.set("");
        AiModelDiscovery.fetchModels(protocol, baseUrl, apiKey, forceRefresh).whenComplete((list, err) -> {
            Runnable apply = () -> {
                if (state.requestGeneration != generation) {
                    return;
                }
                state.loading.set(false);
                if (err != null) {
                    state.error.set(Core.bundle.format("feature.agent-api.models.error",
                            AiModelDiscovery.describeError(err)));
                    return;
                }
                List<ModelInfo> safeList = list != null ? list : new ArrayList<>();
                state.models.set(safeList);
                state.fetchedCount.set(safeList.size());
                state.error.set("");
            };
            if (Core.app != null) {
                Core.app.post(apply);
            } else {
                apply.run();
            }
        });
    }

    private Component cloudActionsCard() {
        return SettingCard.card().children(() -> {
            button(feature::openChatDialog)
                    .props(style(WebStyles.primary()), growX(), height(unit(11)), prefHeight(unit(11)), gap(unit(2)))
                    .children(() -> {
                        icon(Icon.chat).props(size(unit(6)), prefWidth(unit(6)), prefHeight(unit(6)));
                        text(Core.bundle.get("feature.agent-api.button.open-chat"));
                    });

            button(feature::resumeGame)
                    .props(style(WebStyles.secondary()), growX(), height(unit(11)), prefHeight(unit(11)), gap(unit(2)),
                            disabled(feature.gamePaused().map(paused -> !Boolean.TRUE.equals(paused))))
                    .children(() -> {
                        icon(Icon.play).props(size(unit(6)), prefWidth(unit(6)), prefHeight(unit(6)));
                        text(Core.bundle.get("feature.agent-api.button.resume-game"));
                    });

            button(feature::openLogDialog)
                    .props(style(WebStyles.outline()), growX(), height(unit(11)), prefHeight(unit(11)), gap(unit(2)))
                    .children(() -> {
                        icon(Icon.list).props(size(unit(6)), prefWidth(unit(6)), prefHeight(unit(6)));
                        text(Core.bundle.get("feature.agent-api.button.open-log"));
                    });
        });
    }

    private Component statusCard() {
        Readable<String> statusLabel = feature.session.statusSignal().map(feature::statusText);
        Readable<Boolean> isRunning = feature.session.statusSignal().map(s -> s != null && s.kind == StatusKind.RUNNING);

        return SettingCard.section(Icon.info, Core.bundle.get("feature.agent-api.settings.status"), () -> {
            row().props(growX(), center(), gap(unit(2))).children(() -> {
                text(Core.bundle.get("feature.agent-api.settings.server"))
                        .props(color(WebStyles.Colors.GHOST_FG), left());
                spacer();
                text(statusLabel).props(
                        color(feature.session.statusSignal().map(s -> s != null && s.kind == StatusKind.ERROR
                                ? WebStyles.Colors.DANGER
                                : s != null && s.kind == StatusKind.RUNNING
                                        ? Pal.heal
                                        : WebStyles.Colors.GHOST_FG)),
                        right(),
                        textWrap(true));
            });

            when(isRunning).props(growX()).thenDo(() -> {
                text(Core.bundle.get("feature.agent-api.settings.restart-hint"))
                        .props(color(WebStyles.Colors.GHOST_FG), fontScale(0.85f), textWrap(true), growX(), left());
            });
        });
    }

    private Component tokenCard() {
        Readable<Boolean> skipAuth = feature.config.skipAuth.signal().map(Boolean.TRUE::equals);
        Readable<Boolean> requireAuth = skipAuth.map(v -> !Boolean.TRUE.equals(v));
        Readable<Boolean> tokenActionsDisabled = computed(() -> !Boolean.TRUE.equals(feature.enabled().get())
                || Boolean.TRUE.equals(skipAuth.get()));
        Readable<String> displayedToken = computed(() -> {
            if (Boolean.TRUE.equals(skipAuth.get())) {
                return Core.bundle.get("feature.agent-api.token.auth-disabled");
            }
            String value = feature.session.token();
            if (value == null || value.isEmpty()) {
                return Core.bundle.get("feature.agent-api.token.empty");
            }
            if (Boolean.TRUE.equals(tokenVisible.get())) {
                return value;
            }
            return "••••••••••••" + (value.length() > 6 ? value.substring(value.length() - 6) : "");
        });

        return SettingCard.section(Icon.lock, Core.bundle.get("feature.agent-api.settings.token"), () -> {
            switchToggle(
                    Core.bundle.get("feature.agent-api.button.require-auth"),
                    requireAuth,
                    feature::toggleSkipAuth).props(growX());

            text(displayedToken)
                    .props(color(WebStyles.Colors.SECONDARY_FG), fontScale(0.85f), textWrap(true), growX(), left());

            when(skipAuth).props(growX()).thenDo(() -> {
                text(Core.bundle.get("feature.agent-api.warning.skip-auth"))
                        .props(color(WebStyles.Colors.DANGER), fontScale(0.85f), textWrap(true), growX(), left());
            });

            wrap().props(growX(), gap(unit(1.5f))).children(() -> {
                button(tokenVisible.map(v -> Boolean.TRUE.equals(v)
                        ? Core.bundle.get("feature.agent-api.button.hide")
                        : Core.bundle.get("feature.agent-api.button.reveal")),
                        () -> tokenVisible.set(!Boolean.TRUE.equals(tokenVisible.peek())))
                        .props(style(WebStyles.outlineText()), height(unit(11)), prefHeight(unit(11)),
                                paddingX(unit(2.5f)),
                                disabled(skipAuth));

                button(Core.bundle.get("feature.agent-api.button.copy-token"), feature::copyToken)
                        .props(style(WebStyles.secondaryText()), height(unit(11)), prefHeight(unit(11)),
                                paddingX(unit(2.5f)),
                                disabled(tokenActionsDisabled));

                button(Core.bundle.get("feature.agent-api.button.regenerate"), feature::regenerateToken)
                        .props(style(WebStyles.dangerText()), height(unit(11)), prefHeight(unit(11)),
                                paddingX(unit(2.5f)),
                                disabled(tokenActionsDisabled));
            });
        });
    }

    private Component scriptCard() {
        Readable<Boolean> jsEnabled = feature.config.jsEnabled.signal().map(Boolean.TRUE::equals);

        return SettingCard.section(Icon.terminal, Core.bundle.get("feature.agent-api.settings.script"), () -> {
            switchToggle(
                    Core.bundle.get("feature.agent-api.settings.js-route"),
                    jsEnabled,
                    feature::toggleJsEnabled).props(growX());

            text(Core.bundle.get("feature.agent-api.warning.js-enabled"))
                    .props(color(jsEnabled.map(v -> Boolean.TRUE.equals(v)
                            ? WebStyles.Colors.DANGER
                            : WebStyles.Colors.GHOST_FG)),
                            fontScale(0.85f), textWrap(true), growX(), left());
        });
    }

    private Component configCard() {
        return SettingCard.section(Icon.wrench, Core.bundle.get("feature.agent-api.settings.config"), () -> {
            column().props(growX(), gap(unit(1))).children(() -> {
                text(Core.bundle.get("feature.agent-api.settings.port"))
                        .props(color(WebStyles.Colors.GHOST_FG), left());
                textField(portInput).props(growX(), height(unit(10)), prefHeight(unit(10)));
                when(portInvalid).props(growX()).thenDo(() -> {
                    text(Core.bundle.format("feature.agent-api.error.invalid-port", portInput.peek()))
                            .props(color(WebStyles.Colors.DANGER), fontScale(0.85f), textWrap(true), growX(), left());
                });
            });

            divider().props(color(WebStyles.Colors.SECTION_BORDER));

            column().props(growX(), gap(unit(1))).children(() -> {
                text(Core.bundle.get("feature.agent-api.settings.source-version"))
                        .props(color(WebStyles.Colors.GHOST_FG), left());
                textField(feature.config.sourceVersionOverride.signal())
                        .props(growX(), height(unit(10)), prefHeight(unit(10)));
            });

            divider().props(color(WebStyles.Colors.SECTION_BORDER));

            column().props(growX(), gap(unit(1))).children(() -> {
                text(Core.bundle.get("feature.agent-api.settings.local-source"))
                        .props(color(WebStyles.Colors.GHOST_FG), left());
                textField(feature.config.localSourcePath.signal())
                        .props(growX(), height(unit(10)), prefHeight(unit(10)));
            });
        });
    }

    private Component localActionsCard() {
        return SettingCard.card().children(() -> {
            button(feature::copyInstruction)
                    .props(style(WebStyles.primary()), growX(), height(unit(11)), prefHeight(unit(11)), gap(unit(2)),
                            disabled(feature.enabled().map(e -> !Boolean.TRUE.equals(e))))
                    .children(() -> {
                        icon(Icon.copy).props(size(unit(6)), prefWidth(unit(6)), prefHeight(unit(6)));
                        text(Core.bundle.get("feature.agent-api.button.copy-instruction"));
                    });

            button(feature::resumeGame)
                    .props(style(WebStyles.secondary()), growX(), height(unit(11)), prefHeight(unit(11)), gap(unit(2)),
                            disabled(feature.gamePaused().map(paused -> !Boolean.TRUE.equals(paused))))
                    .children(() -> {
                        icon(Icon.play).props(size(unit(6)), prefWidth(unit(6)), prefHeight(unit(6)));
                        text(Core.bundle.get("feature.agent-api.button.resume-game"));
                    });

            button(feature::openLogDialog)
                    .props(style(WebStyles.outline()), growX(), height(unit(11)), prefHeight(unit(11)), gap(unit(2)))
                    .children(() -> {
                        icon(Icon.list).props(size(unit(6)), prefWidth(unit(6)), prefHeight(unit(6)));
                        text(Core.bundle.get("feature.agent-api.button.open-log"));
                    });
        });
    }
}
