package mindustrytool.features.agentapi.ui;

import static solim.UI.*;

import arc.Core;
import arc.scene.Element;
import mindustry.gen.Icon;
import mindustry.graphics.Pal;
import mindustrytool.components.SettingCard;
import mindustrytool.components.SettingScaffold;
import mindustrytool.components.SettingSwitch;
import mindustrytool.components.WebStyles;
import mindustrytool.features.agentapi.AgentApiConfig;
import mindustrytool.features.agentapi.AgentApiFeature;
import mindustrytool.features.agentapi.AgentSession.StatusKind;
import mindustrytool.services.auth.MindustryAuthProvider;
import solim.core.Component;
import solim.input.SolimTextField;
import solim.reactive.Effect;
import solim.reactive.Readable;
import solim.reactive.Signal;

public class AgentApiSettingsView extends Component {

    private final AgentApiFeature feature;
    private final Signal<Boolean> tokenVisible = Signal.of(false);
    private final Signal<Boolean> apiKeyVisible = Signal.of(false);
    private final Signal<Boolean> loggedIn = Signal.of(false);
    private final Signal<String> portInput;
    private final Signal<Boolean> portInvalid = Signal.of(false);

    public AgentApiSettingsView(AgentApiFeature feature) {
        this.feature = feature;
        Integer storedPort = feature.config.port.get();
        this.portInput = Signal.of(String.valueOf(storedPort != null ? storedPort : AgentApiConfig.DEFAULT_PORT));
        refreshAuth();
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
                column().props(growX(), gap(unit(2))).children(() -> {
                    column().props(growX(), gap(unit(1))).children(() -> {
                        text(Core.bundle.get("feature.agent-api.cloud.api-key"))
                                .props(color(WebStyles.Colors.GHOST_FG), left());
                        SolimTextField keyField = textField(feature.config.byokApiKey.signal())
                                .props(growX(), height(unit(10)), prefHeight(unit(10)));
                        Effect.of(apiKeyVisible, visible -> {
                            if (keyField.field() != null) {
                                keyField.field().setPasswordMode(!Boolean.TRUE.equals(visible));
                                keyField.field().setPasswordCharacter('•');
                            }
                        });
                        wrap().props(growX(), gap(unit(1.5f))).children(() -> {
                            button(apiKeyVisible.map(v -> Boolean.TRUE.equals(v)
                                    ? Core.bundle.get("feature.agent-api.button.hide")
                                    : Core.bundle.get("feature.agent-api.button.reveal")),
                                    () -> apiKeyVisible.set(!Boolean.TRUE.equals(apiKeyVisible.peek())))
                                    .props(style(WebStyles.outlineText()), height(unit(9)), prefHeight(unit(9)),
                                            paddingX(unit(2f)));

                            button(Core.bundle.get("feature.agent-api.chat.button.clear"),
                                    () -> feature.config.byokApiKey.set(""))
                                    .props(style(WebStyles.dangerText()), height(unit(9)), prefHeight(unit(9)),
                                            paddingX(unit(2f)));
                        });
                        text(Core.bundle.get("feature.agent-api.cloud.api-key-note"))
                                .props(color(WebStyles.Colors.GHOST_FG), fontScale(0.85f), textWrap(true), growX(),
                                        left());
                    });

                    divider().props(color(WebStyles.Colors.SECTION_BORDER));

                    column().props(growX(), gap(unit(1))).children(() -> {
                        text(Core.bundle.get("feature.agent-api.cloud.model"))
                                .props(color(WebStyles.Colors.GHOST_FG), left());
                        SolimTextField modelField = textField(feature.config.byokModel.signal())
                                .props(growX(), height(unit(10)), prefHeight(unit(10)));
                        modelField.setPlaceholder(AgentApiConfig.DEFAULT_MODEL);
                    });

                    divider().props(color(WebStyles.Colors.SECTION_BORDER));

                    column().props(growX(), gap(unit(1))).children(() -> {
                        text(Core.bundle.get("feature.agent-api.cloud.base-url"))
                                .props(color(WebStyles.Colors.GHOST_FG), left());
                        SolimTextField baseUrlField = textField(feature.config.byokBaseUrl.signal())
                                .props(growX(), height(unit(10)), prefHeight(unit(10)));
                        baseUrlField.setPlaceholder(AgentApiConfig.DEFAULT_BYOK_BASE_URL);
                    });
                });
            });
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
            SettingSwitch.of(
                    Core.bundle.get("feature.agent-api.button.require-auth"),
                    requireAuth,
                    feature::toggleSkipAuth);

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
            SettingSwitch.of(
                    Core.bundle.get("feature.agent-api.settings.js-route"),
                    jsEnabled,
                    feature::toggleJsEnabled);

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
