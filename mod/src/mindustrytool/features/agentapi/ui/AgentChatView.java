package mindustrytool.features.agentapi.ui;

import static solim.UI.*;

import arc.Core;
import arc.scene.Element;
import arc.scene.ui.ScrollPane;
import java.util.List;
import mindustry.gen.Icon;
import mindustry.graphics.Pal;
import mindustrytool.components.SettingCard;
import mindustrytool.components.WebStyles;
import mindustrytool.features.agentapi.AgentApiFeature;
import mindustrytool.features.agentapi.ai.AgentRunner;
import mindustrytool.features.agentapi.ai.AiChatMessage;
import mindustrytool.services.auth.MindustryAuthProvider;
import solim.core.Component;
import solim.layout.Scroll;
import solim.reactive.Readable;
import solim.reactive.Signal;

public class AgentChatView extends Component {

    private final AgentApiFeature feature;
    private final AgentRunner runner;
    private final Signal<String> draft = Signal.of("");
    private final Signal<Boolean> loggedIn = Signal.of(false);
    private final Signal<Boolean> summaryExpanded = Signal.of(false);
    private final Signal<Boolean> pinnedToBottom = Signal.of(true);

    private Scroll chatScroll;

    public AgentChatView(AgentApiFeature feature, AgentRunner runner) {
        this.feature = feature;
        this.runner = runner;
        refreshAuth();
    }

    public void refreshAuth() {
        loggedIn.set(MindustryAuthProvider.getInstance().isLoggedIn());
    }

    @Override
    protected Element build() {
        Readable<Boolean> isRunning = runner.running();
        Readable<String> statusLabel = computed(() -> formatStatus(runner.status().get(), runner.currentStep().get()));
        Readable<Boolean> canSend = computed(() -> Boolean.TRUE.equals(loggedIn.get())
                && !Boolean.TRUE.equals(isRunning.get())
                && !draft.get().trim().isEmpty());
        Readable<Boolean> hasSummary = runner.summary().map(s -> s != null && !s.isEmpty());
        Readable<List<AiChatMessage>> messageList = runner.messages();

        return column().props(grow(), maxWidth(760f), top(), center(), gap(unit(2)), padding(unit(2))).children(() -> {
            SettingCard.card().children(() -> {
                row().props(growX(), center(), gap(unit(1.5f))).children(() -> {
                    text(statusLabel).props(color(Pal.accent), growX(), left(), textWrap(true), fontScale(0.9f));

                    button(Core.bundle.get("feature.agent-api.chat.button.settings"), () -> {
                        if (feature.getSettingDialog() != null) {
                            feature.getSettingDialog().get().show();
                        }
                    }).props(style(WebStyles.outlineText()), height(unit(10)), prefHeight(unit(10)),
                            paddingX(unit(2f)));

                    button(Core.bundle.get("feature.agent-api.chat.button.clear"), runner::clearSession)
                            .props(style(WebStyles.dangerText()), height(unit(10)), prefHeight(unit(10)),
                                    paddingX(unit(2f)));
                });

                when(hasSummary).thenDo(() -> {
                    button(summaryExpanded.map(e -> Boolean.TRUE.equals(e)
                            ? Core.bundle.get("feature.agent-api.chat.summary.hide")
                            : Core.bundle.get("feature.agent-api.chat.summary.show")),
                            () -> summaryExpanded.set(!Boolean.TRUE.equals(summaryExpanded.peek())))
                            .props(style(WebStyles.ghost()), left(), height(unit(8)), prefHeight(unit(8)),
                                    paddingX(unit(1.5f)));

                    collapser(summaryExpanded).props(growX()).children(() -> {
                        column().props(growX(), padding(unit(1))).children(() -> {
                            text(runner.summary())
                                    .props(color(WebStyles.Colors.GHOST_FG), fontScale(0.8f), textWrap(true), growX(),
                                            left());
                        });
                    });
                });
            });

            when(loggedIn.map(ok -> !Boolean.TRUE.equals(ok))).thenDo(() -> {
                SettingCard.card().children(() -> {
                    text(Core.bundle.get("feature.agent-api.chat.login-required"))
                            .props(color(WebStyles.Colors.DANGER), fontScale(0.85f), textWrap(true), growX(), left());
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

            chatScroll = scroll()
                    .props(grow(), scrollX(false))
                    .onReachBottom(40f, () -> pinnedToBottom.set(true));

            if (chatScroll.pane() != null) {
                chatScroll.pane().addListener(event -> {
                    ScrollPane pane = chatScroll.pane();
                    if (pane.getMaxY() > 40f && pane.getMaxY() - pane.getScrollY() > 60f) {
                        if (Boolean.TRUE.equals(pinnedToBottom.peek())) {
                            pinnedToBottom.set(false);
                        }
                    }
                    return false;
                });
            }

            chatScroll.children(() -> {
                when(messageList.map(List::isEmpty)).thenDo(() -> {
                    column().props(growX(), padding(unit(4))).children(() -> {
                        text(Core.bundle.get("feature.agent-api.chat.empty"))
                                .props(color(WebStyles.Colors.GHOST_FG), fontScale(0.85f), textWrap(true), growX(),
                                        center());
                    });
                });

                reactiveGrid(messageList)
                        .columns(1)
                        .key(AiChatMessage::key)
                        .props(growX(), gap(unit(1.5f)))
                        .items(this::messageCard);
            });

            SettingCard.card().children(() -> {
                row().props(growX(), center(), gap(unit(1.5f))).children(() -> {
                    textField(draft)
                            .props(growX(), height(unit(11)), prefHeight(unit(11)),
                                    disabled(isRunning));

                    when(isRunning).thenDo(() -> {
                        button(Core.bundle.get("feature.agent-api.chat.button.stop"), runner::stop)
                                .props(style(WebStyles.dangerText()), height(unit(11)), prefHeight(unit(11)),
                                        paddingX(unit(2.5f)));
                    });

                    when(isRunning.map(r -> !Boolean.TRUE.equals(r))).thenDo(() -> {
                        button(Core.bundle.get("feature.agent-api.chat.button.send"), () -> {
                            String text = draft.peek().trim();
                            if (!text.isEmpty()) {
                                draft.set("");
                                pinnedToBottom.set(true);
                                runner.send(text);
                                scrollToBottom();
                            }
                        }).props(style(WebStyles.primaryText()), height(unit(11)), prefHeight(unit(11)),
                                paddingX(unit(2.5f)),
                                disabled(canSend.map(ok -> !Boolean.TRUE.equals(ok))));
                    });
                });
            });
        }).element();
    }

    private Component messageCard(AiChatMessage msg) {
        if ("tool".equals(msg.role)) {
            return toolCard(msg);
        }
        if ("error".equals(msg.role)) {
            return errorCard(msg);
        }
        boolean isUser = "user".equals(msg.role);
        return card().props(
                growX(),
                padding(unit(2f)),
                rounded(unit(1), isUser ? WebStyles.Colors.CHIP_BG : WebStyles.Colors.SECTION_BG),
                border(1f, isUser ? Pal.accent : WebStyles.Colors.SECTION_BORDER),
                gap(unit(1))).children(() -> {
                    text(isUser
                            ? Core.bundle.get("feature.agent-api.chat.role.user")
                            : Core.bundle.get("feature.agent-api.chat.role.assistant"))
                            .props(color(isUser ? Pal.accent : Pal.heal), fontScale(0.75f), left());
                    if (!msg.content.isEmpty()) {
                        text(msg.content)
                                .props(color(WebStyles.Colors.SECONDARY_FG), fontScale(0.85f), textWrap(true), growX(),
                                        left());
                    }
                    if (msg.imageMeta != null) {
                        text(Core.bundle.format("feature.agent-api.chat.image-attached", msg.imageMeta))
                                .props(color(WebStyles.Colors.GHOST_FG), fontScale(0.75f), textWrap(true), growX(),
                                        left());
                    }
                    if (!msg.toolCalls.isEmpty()) {
                        text(Core.bundle.format("feature.agent-api.chat.tool-count", msg.toolCalls.size()))
                                .props(color(WebStyles.Colors.GHOST_FG), fontScale(0.75f), left());
                    }
                });
    }

    private Component toolCard(AiChatMessage msg) {
        Signal<Boolean> expanded = Signal.of(false);
        String header = Core.bundle.format("feature.agent-api.chat.tool-header",
                msg.toolName != null ? msg.toolName : "tool");

        return card().props(
                growX(),
                padding(unit(1.5f)),
                rounded(unit(1), WebStyles.Colors.SECTION_BG),
                border(1f, WebStyles.Colors.SECTION_BORDER),
                gap(unit(1))).children(() -> {
                    button(() -> expanded.set(!Boolean.TRUE.equals(expanded.peek())))
                            .props(style(WebStyles.ghost()), growX(), left())
                            .children(() -> {
                                row().props(growX(), center(), gap(unit(1.5f))).children(() -> {
                                    icon(Icon.terminal)
                                            .props(size(unit(4)), prefWidth(unit(4)), prefHeight(unit(4)),
                                                    color(Pal.accent));
                                    text(header).props(color(WebStyles.Colors.GHOST_FG), fontScale(0.8f), growX(),
                                            left(), textWrap(true));
                                });
                            });

                    if (msg.imageMeta != null) {
                        text(Core.bundle.format("feature.agent-api.chat.image-attached", msg.imageMeta))
                                .props(color(Pal.accent), fontScale(0.75f), left());
                    }

                    collapser(expanded).props(growX()).children(() -> {
                        column().props(growX(), gap(unit(1)), padding(unit(1))).children(() -> {
                            text(Core.bundle.get("feature.agent-api.log.request"))
                                    .props(color(Pal.accent), fontScale(0.75f), left());
                            text(msg.toolArgsJson != null && !msg.toolArgsJson.isEmpty() ? msg.toolArgsJson : "-")
                                    .props(color(WebStyles.Colors.GHOST_FG), fontScale(0.75f), textWrap(true), growX(),
                                            left());
                            text(Core.bundle.get("feature.agent-api.log.response"))
                                    .props(color(Pal.accent), fontScale(0.75f), left());
                            text(!msg.content.isEmpty() ? msg.content : "-")
                                    .props(color(WebStyles.Colors.GHOST_FG), fontScale(0.75f), textWrap(true), growX(),
                                            left());
                        });
                    });
                });
    }

    private Component errorCard(AiChatMessage msg) {
        return card().props(
                growX(),
                padding(unit(2f)),
                rounded(unit(1), WebStyles.Colors.SECTION_BG),
                border(1f, WebStyles.Colors.DANGER),
                gap(unit(1))).children(() -> {
                    text(msg.content)
                            .props(color(WebStyles.Colors.DANGER), fontScale(0.85f), textWrap(true), growX(), left());
                    button(Core.bundle.get("feature.agent-api.chat.button.retry"), runner::retryLast)
                            .props(style(WebStyles.secondaryText()), height(unit(9)), prefHeight(unit(9)),
                                    paddingX(unit(2f)),
                                    disabled(runner.running()));
                });
    }

    private String formatStatus(String raw, int step) {
        if ("thinking".equals(raw)) {
            return Core.bundle.format("feature.agent-api.chat.status.thinking", step, AgentRunner.MAX_STEPS);
        }
        if ("summarizing".equals(raw)) {
            return Core.bundle.get("feature.agent-api.chat.status.summarizing");
        }
        if ("stopped".equals(raw)) {
            return Core.bundle.get("feature.agent-api.chat.status.stopped");
        }
        if ("error".equals(raw)) {
            return Core.bundle.get("feature.agent-api.chat.status.error");
        }
        if (raw != null && raw.startsWith("tool:")) {
            return Core.bundle.format("feature.agent-api.chat.status.tool", raw.substring(5));
        }
        return Core.bundle.get("feature.agent-api.chat.status.idle");
    }

    private void scrollToBottom() {
        Core.app.post(() -> {
            if (chatScroll != null && chatScroll.pane() != null) {
                ScrollPane pane = chatScroll.pane();
                pane.layout();
                pane.setScrollYForce(pane.getMaxY());
                pane.updateVisualScroll();
            }
        });
    }
}
