package mindustrytool.features.agentapi.ui;

import static solim.UI.*;

import arc.Core;
import arc.scene.Element;
import mindustry.gen.Icon;
import mindustry.graphics.Pal;
import mindustrytool.components.SettingCard;
import mindustrytool.components.SettingScaffold;
import mindustrytool.components.WebStyles;
import mindustrytool.features.agentapi.AgentApiFeature;
import mindustrytool.features.agentapi.AgentSession.StatusKind;
import solim.core.Component;
import solim.reactive.Effect;
import solim.reactive.Readable;
import solim.reactive.Signal;

public class AgentApiSettingsView extends Component {

    private final AgentApiFeature feature;
    private final Signal<Boolean> tokenVisible = Signal.of(false);
    private final Signal<String> portInput;
    private final Signal<Boolean> portInvalid = Signal.of(false);

    public AgentApiSettingsView(AgentApiFeature feature) {
        this.feature = feature;
        Integer storedPort = feature.config.port.get();
        this.portInput = Signal.of(String.valueOf(storedPort != null ? storedPort : 47800));
    }

    @Override
    protected Element build() {
        Effect.of(portInput, raw -> portInvalid.set(!feature.updatePort(raw)));

        return SettingScaffold.build(() -> {
            headerCard();
            statusCard();
            tokenCard();
            scriptCard();
            configCard();
            actionsCard();
        });
    }

    private Component headerCard() {
        return SettingCard.header(feature, Core.bundle.get("feature.agent-api.badge.local-api"));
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

            when(isRunning).thenDo(() -> {
                text(Core.bundle.get("feature.agent-api.settings.restart-hint"))
                        .props(color(WebStyles.Colors.GHOST_FG), fontScale(0.85f), textWrap(true), growX(), left());
            });
        });
    }

    private Component tokenCard() {
        Readable<Boolean> skipAuth = feature.config.skipAuth.signal().map(Boolean.TRUE::equals);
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
            text(displayedToken)
                    .props(color(WebStyles.Colors.SECONDARY_FG), fontScale(0.85f), textWrap(true), growX(), left());

            when(skipAuth).thenDo(() -> {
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

                button(skipAuth.map(v -> Boolean.TRUE.equals(v)
                        ? Core.bundle.get("feature.agent-api.button.require-auth")
                        : Core.bundle.get("feature.agent-api.button.skip-auth")),
                        feature::toggleSkipAuth)
                        .props(style(WebStyles.filterChipText()),
                                checked(skipAuth),
                                height(unit(11)), prefHeight(unit(11)),
                                paddingX(unit(2.5f)));
            });
        });
    }

    private Component scriptCard() {
        Readable<Boolean> jsEnabled = feature.config.jsEnabled.signal().map(Boolean.TRUE::equals);

        return SettingCard.section(Icon.terminal, Core.bundle.get("feature.agent-api.settings.script"), () -> {
            row().props(growX(), center(), gap(unit(2))).children(() -> {
                text(Core.bundle.get("feature.agent-api.settings.js-route"))
                        .props(color(WebStyles.Colors.GHOST_FG), left());
                spacer();
                button(jsEnabled.map(v -> Boolean.TRUE.equals(v)
                        ? Core.bundle.get("feature.agent-api.button.disable-js")
                        : Core.bundle.get("feature.agent-api.button.enable-js")),
                        feature::toggleJsEnabled)
                        .props(style(WebStyles.filterChipText()),
                                checked(jsEnabled),
                                height(unit(11)), prefHeight(unit(11)),
                                paddingX(unit(2.5f)));
            });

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
                when(portInvalid).thenDo(() -> {
                    text(Core.bundle.format("feature.agent-api.error.invalid-port", portInput.peek()))
                            .props(color(WebStyles.Colors.DANGER), fontScale(0.85f), left());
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

    private Component actionsCard() {
        return SettingCard.card().children(() -> {
            button(feature::openChatDialog)
                    .props(style(WebStyles.primary()), growX(), height(unit(11)), prefHeight(unit(11)), gap(unit(2)))
                    .children(() -> {
                        icon(Icon.chat).props(size(unit(6)), prefWidth(unit(6)), prefHeight(unit(6)));
                        text(Core.bundle.get("feature.agent-api.button.open-chat"));
                    });

            button(feature::copyInstruction)
                    .props(style(WebStyles.secondary()), growX(), height(unit(11)), prefHeight(unit(11)), gap(unit(2)),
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
