package mindustrytool.features.agentapi.ui;

import static solim.UI.*;

import arc.Core;
import arc.graphics.Color;
import arc.input.KeyCode;
import arc.scene.Element;
import arc.scene.event.InputEvent;
import arc.scene.event.InputListener;
import arc.scene.ui.ScrollPane;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import mindustry.Vars;
import mindustry.gen.Icon;
import mindustry.graphics.Pal;
import mindustrytool.components.SettingCard;
import mindustrytool.components.WebStyles;
import mindustrytool.features.agentapi.AgentApiConfig;
import mindustrytool.features.agentapi.AgentApiFeature;
import mindustrytool.features.agentapi.ai.AgentRunner;
import mindustrytool.features.agentapi.ai.AiChatMessage;
import mindustrytool.features.agentapi.ai.AiSessionStore;
import mindustrytool.features.agentapi.ai.PendingQuestion;
import mindustrytool.services.auth.MindustryAuthProvider;
import solim.core.Component;
import solim.layout.Scroll;
import solim.reactive.Effect;
import solim.reactive.Readable;
import solim.reactive.Signal;

public class AgentChatView extends Component {

    private static final float NEAR_BOTTOM_THRESHOLD = unit(30f);

    private final AgentApiFeature feature;
    private final AgentRunner runner;
    private final Signal<String> draft = Signal.of("");
    private final Signal<Boolean> loggedIn = Signal.of(false);
    private final Signal<Boolean> summaryExpanded = Signal.of(false);

    private Scroll chatScroll;
    private boolean pinnedToBottom = true;
    private boolean forceScrollNext;
    private boolean pendingInitialScroll = true;
    private int lastMessageCount;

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
        Readable<Boolean> isStopping = runner.stopping();
        Readable<String> statusLabel = computed(() -> formatStatus(runner.status().get(), runner.currentStep().get()));
        Readable<Integer> contextPercent = runner.contextChars().map(chars -> {
            int value = chars != null ? chars : 0;
            return Math.max(0, Math.round(value * 100f / AiSessionStore.SUMMARIZE_THRESHOLD_CHARS));
        });
        Readable<String> contextLabel = contextPercent.map(pct -> Core.bundle.format(
                "feature.agent-api.chat.context-usage", pct != null ? pct : 0));
        Readable<Color> contextColor = contextPercent.map(pct -> {
            int value = pct != null ? pct : 0;
            return value >= 95 ? WebStyles.Colors.DANGER
                    : value >= 75 ? Pal.accent
                            : WebStyles.Colors.GHOST_FG;
        });
        Readable<Boolean> isByok = feature.config.cloudProvider.signal()
                .map(AgentApiConfig.PROVIDER_BYOK::equals);
        Readable<Boolean> hasByokKey = computed(() -> {
            String protocol = AgentApiConfig.normalizeProtocol(feature.config.byokProtocol.signal().get());
            String key = feature.config.apiKeyConfig(protocol).signal().get();
            return key != null && !key.trim().isEmpty();
        });
        Readable<Boolean> hasAuth = computed(() -> Boolean.TRUE.equals(isByok.get())
                ? Boolean.TRUE.equals(hasByokKey.get())
                : Boolean.TRUE.equals(loggedIn.get()));
        Readable<Boolean> canSend = computed(() -> Boolean.TRUE.equals(hasAuth.get())
                && !Boolean.TRUE.equals(isRunning.get())
                && !draft.get().trim().isEmpty());
        Readable<Boolean> hasSummary = runner.summary().map(s -> s != null && !s.isEmpty());
        Readable<Boolean> hasPendingQuestion = runner.pendingQuestion().map(q -> q != null);
        Readable<List<AiChatMessage>> messageList = runner.messages();

        Readable<Float> chatWidth = computed(() -> {
            float viewport = dvw(Vars.mobile ? 98f : 92f).get();
            return viewport > 0f ? Math.min(AgentChatDialog.MAX_CHAT_WIDTH, viewport) : AgentChatDialog.MAX_CHAT_WIDTH;
        });

        return column().props(grow(), prefWidth(chatWidth), maxWidth(chatWidth), top(), center(),
                gap(unit(2)), padding(Vars.mobile ? unit(1) : unit(2))).children(() -> {
            SettingCard.card().children(() -> {
                row().props(growX(), center(), gap(unit(1.5f))).children(() -> {
                    text(statusLabel).props(color(Pal.accent), growX(), left(), textWrap(true));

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

                text(contextLabel).props(color(contextColor), growX(), left(), textWrap(true));

                when(hasSummary).props(growX()).thenDo(() -> {
                    column().props(growX(), gap(unit(1))).children(() -> {
                        button(summaryExpanded.map(e -> Boolean.TRUE.equals(e)
                                ? Core.bundle.get("feature.agent-api.chat.summary.hide")
                                : Core.bundle.get("feature.agent-api.chat.summary.show")),
                                () -> summaryExpanded.set(!Boolean.TRUE.equals(summaryExpanded.peek())))
                                .props(style(WebStyles.ghost()), left(), height(unit(8)), prefHeight(unit(8)),
                                        paddingX(unit(1.5f)));

                        collapser(summaryExpanded).props(growX()).children(() -> {
                            column().props(growX(), padding(unit(1))).children(() -> {
                                text(runner.summary())
                                        .props(color(WebStyles.Colors.GHOST_FG), textWrap(true), growX(), left());
                            });
                        });
                    });
                });
            });

            when(computed(() -> !Boolean.TRUE.equals(isByok.get()) && !Boolean.TRUE.equals(loggedIn.get())))
                    .props(growX()).thenDo(() -> {
                        SettingCard.card().children(() -> {
                            text(Core.bundle.get("feature.agent-api.chat.login-required"))
                                    .props(color(WebStyles.Colors.DANGER), textWrap(true), growX(), left());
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

            when(computed(() -> Boolean.TRUE.equals(isByok.get()) && !Boolean.TRUE.equals(hasByokKey.get())))
                    .props(growX()).thenDo(() -> {
                        SettingCard.card().children(() -> {
                            text(Core.bundle.get("feature.agent-api.chat.byok-key-required"))
                                    .props(color(WebStyles.Colors.DANGER), textWrap(true), growX(), left());
                            button(Core.bundle.get("feature.agent-api.chat.button.settings"), () -> {
                                feature.config.settingsTab.set(AgentApiConfig.TAB_CLOUD);
                                if (feature.getSettingDialog() != null) {
                                    feature.getSettingDialog().get().show();
                                }
                            }).props(style(WebStyles.primaryText()), height(unit(10)), prefHeight(unit(10)),
                                    paddingX(unit(2.5f)));
                        });
                    });

            chatScroll = scroll()
                    .props(grow(), scrollX(false))
                    .onReachBottom(NEAR_BOTTOM_THRESHOLD, () -> pinnedToBottom = true);

            if (chatScroll.pane() != null) {
                chatScroll.pane().addListener(new InputListener() {
                    @Override
                    public boolean scrolled(InputEvent event, float x, float y, float amountX, float amountY) {
                        schedulePinnedSync();
                        return false;
                    }

                    @Override
                    public void touchDragged(InputEvent event, float x, float y, int pointer) {
                        schedulePinnedSync();
                    }

                    @Override
                    public void touchUp(InputEvent event, float x, float y, int pointer, KeyCode button) {
                        schedulePinnedSync();
                    }
                });
            }

            chatScroll.children(() -> {
                when(messageList.map(List::isEmpty)).props(growX()).thenDo(() -> {
                    column().props(growX(), padding(unit(4))).children(() -> {
                        text(Core.bundle.get("feature.agent-api.chat.empty"))
                                .props(color(WebStyles.Colors.GHOST_FG), textWrap(true), growX(), center());
                    });
                });

                reactiveGrid(messageList)
                        .columns(1)
                        .key(AiChatMessage::key)
                        .props(growX(), gap(unit(1.5f)))
                        .items(this::messageCard);
            });

            Effect.of(() -> {
                List<AiChatMessage> current = messageList.get();
                int count = current != null ? current.size() : 0;
                if (count == 0) {
                    pinnedToBottom = true;
                    forceScrollNext = false;
                    lastMessageCount = 0;
                    return;
                }
                if (pendingInitialScroll) {
                    pendingInitialScroll = false;
                    pinnedToBottom = true;
                    lastMessageCount = count;
                    scrollToBottom();
                    return;
                }
                if (count > lastMessageCount && (forceScrollNext || pinnedToBottom)) {
                    forceScrollNext = false;
                    pinnedToBottom = true;
                    scrollToBottom();
                }
                lastMessageCount = count;
            });

            when(hasPendingQuestion).props(growX()).thenDo(() -> {
                PendingQuestion pending = runner.pendingQuestion().peek();
                if (pending != null) {
                    questionWizardCard(pending);
                }
            });

            Runnable submitDraft = () -> {
                if (!Boolean.TRUE.equals(canSend.peek())) {
                    return;
                }
                String text = draft.peek().trim();
                if (!text.isEmpty()) {
                    draft.set("");
                    pinnedToBottom = true;
                    forceScrollNext = true;
                    runner.send(text);
                    scrollToBottom();
                }
            };

            SettingCard.card().children(() -> {
                row().props(growX(), center(), gap(unit(1.5f))).children(() -> {
                    textField(draft)
                            .onEnter(submitDraft)
                            .props(growX(), height(unit(11)), prefHeight(unit(11)),
                                    disabled(isRunning));

                    when(isRunning).thenDo(() -> {
                        button(isStopping.map(s -> Boolean.TRUE.equals(s)
                                ? Core.bundle.get("feature.agent-api.chat.status.stopping")
                                : Core.bundle.get("feature.agent-api.chat.button.stop")),
                                runner::stop)
                                .props(style(WebStyles.dangerText()), height(unit(11)), prefHeight(unit(11)),
                                        paddingX(unit(2.5f)),
                                        disabled(isStopping));
                    });

                    when(isRunning.map(r -> !Boolean.TRUE.equals(r))).thenDo(() -> {
                        button(Core.bundle.get("feature.agent-api.chat.button.send"), submitDraft)
                                .props(style(WebStyles.primaryText()), height(unit(11)), prefHeight(unit(11)),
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
                            .props(color(isUser ? Pal.accent : Pal.heal), left());
                    if (!msg.content.isEmpty()) {
                        text(msg.content)
                                .props(color(WebStyles.Colors.SECONDARY_FG), textWrap(true), growX(), left());
                    }
                    if (msg.imageMeta != null) {
                        text(Core.bundle.format("feature.agent-api.chat.image-attached", msg.imageMeta))
                                .props(color(WebStyles.Colors.GHOST_FG), textWrap(true), growX(), left());
                    }
                    if (!msg.toolCalls.isEmpty()) {
                        text(Core.bundle.format("feature.agent-api.chat.tool-count", msg.toolCalls.size()))
                                .props(color(WebStyles.Colors.GHOST_FG), left());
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
                                    text(header).props(color(WebStyles.Colors.GHOST_FG), growX(), left(),
                                            textWrap(true));
                                });
                            });

                    if (msg.imageMeta != null) {
                        text(Core.bundle.format("feature.agent-api.chat.image-attached", msg.imageMeta))
                                .props(color(Pal.accent), left());
                    }

                    collapser(expanded).props(growX()).children(() -> {
                        column().props(growX(), gap(unit(1)), padding(unit(1))).children(() -> {
                            text(Core.bundle.get("feature.agent-api.log.request"))
                                    .props(color(Pal.accent), left());
                            text(msg.toolArgsJson != null && !msg.toolArgsJson.isEmpty() ? msg.toolArgsJson : "-")
                                    .props(color(WebStyles.Colors.GHOST_FG), textWrap(true), growX(), left());
                            text(Core.bundle.get("feature.agent-api.log.response"))
                                    .props(color(Pal.accent), left());
                            text(!msg.content.isEmpty() ? msg.content : "-")
                                    .props(color(WebStyles.Colors.GHOST_FG), textWrap(true), growX(), left());
                        });
                    });
                });
    }

    private Component errorCard(AiChatMessage msg) {
        String details = msg.errorDetails != null ? msg.errorDetails : "";
        boolean hasDetails = !details.isEmpty();
        Signal<Boolean> expanded = Signal.of(false);
        String copyPayload = hasDetails ? msg.content + "\n\n" + details : msg.content;

        return card().props(
                growX(),
                padding(unit(2f)),
                rounded(unit(1), WebStyles.Colors.SECTION_BG),
                border(1f, WebStyles.Colors.DANGER),
                gap(unit(1))).children(() -> {
                    text(msg.content)
                            .props(color(WebStyles.Colors.DANGER), textWrap(true), growX(), left());

                    wrap().props(growX(), gap(unit(1.5f))).children(() -> {
                        button(Core.bundle.get("feature.agent-api.chat.button.retry"), runner::retryLast)
                                .props(style(WebStyles.secondaryText()), height(unit(9)), prefHeight(unit(9)),
                                        paddingX(unit(2f)),
                                        disabled(runner.running()));

                        button(Core.bundle.get("button.copy"), () -> {
                            if (Core.app != null) {
                                Core.app.setClipboardText(copyPayload);
                            }
                            if (Vars.ui != null) {
                                Vars.ui.showInfoFade(Core.bundle.get("feature.agent-api.chat.error.copied"));
                            }
                        }).props(style(WebStyles.outlineText()), height(unit(9)), prefHeight(unit(9)),
                                paddingX(unit(2f)));

                        if (hasDetails) {
                            button(expanded.map(e -> Boolean.TRUE.equals(e)
                                    ? Core.bundle.get("feature.agent-api.chat.error.details.hide")
                                    : Core.bundle.get("feature.agent-api.chat.error.details.show")),
                                    () -> expanded.set(!Boolean.TRUE.equals(expanded.peek())))
                                    .props(style(WebStyles.ghost()), height(unit(9)), prefHeight(unit(9)),
                                            paddingX(unit(2f)));
                        }
                    });

                    if (hasDetails) {
                        collapser(expanded).props(growX()).children(() -> {
                            column().props(growX(), padding(unit(1))).children(() -> {
                                text(details)
                                        .props(color(WebStyles.Colors.GHOST_FG), textWrap(true), growX(), left());
                            });
                        });
                    }
                });
    }

    private Component questionWizardCard(PendingQuestion pending) {
        int total = pending.items.size();
        Signal<Integer> stepIndex = Signal.of(0);
        Signal<Float> bodyHeight = Signal.of(unit(35f));
        Readable<Float> safeMaxHeight = dvh(48f).map(h -> Math.max(unit(45f), h != null ? h : unit(70f)));
        Readable<Float> targetScrollHeight = computed(() -> {
            float measured = bodyHeight.get() != null ? bodyHeight.get() : unit(35f);
            float cap = safeMaxHeight.get() != null ? safeMaxHeight.get() : unit(70f);
            return Math.min(Math.max(measured, unit(20f)), cap);
        });
        List<Signal<Set<String>>> selections = new ArrayList<>();
        List<Signal<String>> customInputs = new ArrayList<>();
        for (int i = 0; i < total; i++) {
            selections.add(Signal.of(new LinkedHashSet<>()));
            customInputs.add(Signal.of(""));
        }

        return SettingCard.card().children(() -> {
            row().props(growX(), center(), gap(unit(1.5f))).children(() -> {
                text(stepIndex.map(idx -> Core.bundle.format(
                        "feature.agent-api.chat.question.progress", (idx != null ? idx : 0) + 1, total)))
                        .props(color(Pal.accent), growX(), left());

                button(Core.bundle.get("feature.agent-api.chat.question.skip"), pending::cancel)
                        .props(style(WebStyles.ghost()), height(unit(9)), prefHeight(unit(9)), paddingX(unit(2f)));
            });

            Scroll questionScroll = scroll()
                    .props(
                            growX(),
                            height(targetScrollHeight),
                            prefHeight(targetScrollHeight),
                            maxHeight(safeMaxHeight),
                            scrollX(false));

            questionScroll.children(() -> {
                for (int i = 0; i < total; i++) {
                    final int idx = i;
                    PendingQuestion.Item item = pending.items.get(i);
                    Signal<Set<String>> selected = selections.get(i);
                    Signal<String> custom = customInputs.get(i);

                    when(stepIndex.map(s -> s != null && s == idx)).props(growX()).thenDo(() -> {
                        column().props(growX(), gap(unit(1.5f))).children(() -> {
                            text(item.question)
                                    .props(color(WebStyles.Colors.SECONDARY_FG), textWrap(true), growX(), left());

                            if (item.multiSelect && !item.options.isEmpty()) {
                                text(Core.bundle.get("feature.agent-api.chat.question.multi-hint"))
                                        .props(color(WebStyles.Colors.GHOST_FG), textWrap(true), growX(), left());
                            }

                            for (String option : item.options) {
                                Readable<Boolean> isSelected = selected.map(set -> set != null && set.contains(option));
                                button(() -> {
                                    Set<String> next = new LinkedHashSet<>(selected.peek());
                                    if (item.multiSelect) {
                                        if (!next.remove(option)) {
                                            next.add(option);
                                        }
                                    } else {
                                        boolean already = next.contains(option);
                                        next.clear();
                                        if (!already) {
                                            next.add(option);
                                        }
                                    }
                                    selected.set(next);
                                }).props(
                                        style(WebStyles.filterChip()),
                                        checked(isSelected),
                                        growX(),
                                        padding(unit(1.5f), unit(2.5f), unit(1.5f), unit(2.5f)))
                                        .children(() -> {
                                            text(option).props(
                                                    color(isSelected.map(on -> Boolean.TRUE.equals(on)
                                                            ? WebStyles.Colors.CHIP_CHECKED_FG
                                                            : WebStyles.Colors.SECONDARY_FG)),
                                                    textWrap(true),
                                                    growX(),
                                                    left());
                                        });
                            }

                            column().props(growX(), gap(unit(1))).children(() -> {
                                text(Core.bundle.get("feature.agent-api.chat.question.custom-label"))
                                        .props(color(WebStyles.Colors.GHOST_FG), textWrap(true), growX(), left());
                                textField(custom)
                                        .props(growX(), height(unit(10)), prefHeight(unit(10)));
                            });
                        });
                    });
                }
            });

            Readable<Float> viewportWidth = dvw(100f);
            Effect.of(() -> {
                stepIndex.get();
                viewportWidth.get();
                measureQuestionHeight(questionScroll, bodyHeight, true);
            });

            row().props(growX(), center(), gap(unit(1.5f))).children(() -> {
                button(Core.bundle.get("feature.agent-api.chat.question.back"), () -> {
                    int current = stepIndex.peek() != null ? stepIndex.peek() : 0;
                    if (current > 0) {
                        stepIndex.set(current - 1);
                    }
                }).props(
                        style(WebStyles.outlineText()),
                        height(unit(10)),
                        prefHeight(unit(10)),
                        paddingX(unit(2.5f)),
                        disabled(stepIndex.map(s -> s == null || s <= 0)));

                spacer();

                when(stepIndex.map(s -> s != null && s < total - 1)).thenDo(() -> {
                    button(Core.bundle.get("feature.agent-api.chat.question.next"), () -> {
                        int current = stepIndex.peek() != null ? stepIndex.peek() : 0;
                        if (current < total - 1) {
                            stepIndex.set(current + 1);
                        }
                    }).props(
                            style(WebStyles.primaryText()),
                            height(unit(10)),
                            prefHeight(unit(10)),
                            paddingX(unit(2.5f)));
                });

                when(stepIndex.map(s -> s != null && s >= total - 1)).thenDo(() -> {
                    button(Core.bundle.get("feature.agent-api.chat.question.submit"), () -> {
                        List<PendingQuestion.Answer> answers = new ArrayList<>();
                        for (int i = 0; i < total; i++) {
                            PendingQuestion.Item item = pending.items.get(i);
                            List<String> chosen = new ArrayList<>(selections.get(i).peek());
                            String custom = customInputs.get(i).peek();
                            answers.add(new PendingQuestion.Answer(item.question, chosen, custom));
                        }
                        pending.submit(answers);
                    }).props(
                            style(WebStyles.primaryText()),
                            height(unit(10)),
                            prefHeight(unit(10)),
                            paddingX(unit(2.5f)));
                });
            });
        });
    }

    private String formatStatus(String raw, int step) {
        if ("thinking".equals(raw)) {
            return Core.bundle.format("feature.agent-api.chat.status.thinking", step, AgentRunner.MAX_STEPS);
        }
        if ("waiting-input".equals(raw)) {
            return Core.bundle.get("feature.agent-api.chat.status.waiting-input");
        }
        if (raw != null && raw.startsWith("retrying:")) {
            String[] parts = raw.split(":");
            if (parts.length == 4) {
                return Core.bundle.format("feature.agent-api.chat.status.retrying", parts[1], parts[2], parts[3]);
            }
        }
        if ("summarizing".equals(raw)) {
            return Core.bundle.get("feature.agent-api.chat.status.summarizing");
        }
        if ("stopping".equals(raw)) {
            return Core.bundle.get("feature.agent-api.chat.status.stopping");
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

    private void measureQuestionHeight(Scroll questionScroll, Signal<Float> bodyHeight, boolean allowRetry) {
        if (Core.app == null) {
            return;
        }
        Core.app.post(() -> {
            ScrollPane pane = questionScroll.pane();
            if (pane == null) {
                return;
            }
            float availableWidth = questionScroll.outer().getWidth();
            if (availableWidth <= 1f) {
                if (allowRetry) {
                    measureQuestionHeight(questionScroll, bodyHeight, false);
                }
                return;
            }
            questionScroll.content().setWidth(availableWidth);
            questionScroll.content().invalidateHierarchy();
            pane.layout();
            float measured = questionScroll.content().getPrefHeight() + unit(3f);
            float current = bodyHeight.peek() != null ? bodyHeight.peek() : 0f;
            if (Math.abs(measured - current) > 1f) {
                bodyHeight.set(measured);
            }
            pane.setScrollYForce(0f);
            pane.updateVisualScroll();
        });
    }

    private void schedulePinnedSync() {
        if (Core.app == null) {
            return;
        }
        Core.app.post(() -> {
            if (chatScroll != null && chatScroll.pane() != null) {
                ScrollPane pane = chatScroll.pane();
                pinnedToBottom = pane.getMaxY() <= NEAR_BOTTOM_THRESHOLD
                        || pane.getMaxY() - pane.getScrollY() <= NEAR_BOTTOM_THRESHOLD;
            }
        });
    }

    private void scrollToBottom() {
        if (Core.app == null) {
            return;
        }
        Core.app.post(() -> {
            if (chatScroll != null && chatScroll.pane() != null) {
                ScrollPane pane = chatScroll.pane();
                chatScroll.content().invalidateHierarchy();
                pane.layout();
                pane.setScrollYForce(pane.getMaxY());
                pane.updateVisualScroll();
            }
        });
    }
}
