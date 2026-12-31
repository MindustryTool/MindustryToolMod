package mindustrytool.features.agentapi.ui;

import static solim.UI.*;

import arc.Core;
import arc.scene.Element;
import arc.scene.ui.ScrollPane;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import mindustry.gen.Icon;
import mindustry.graphics.Pal;
import mindustrytool.components.SettingCard;
import mindustrytool.components.WebStyles;
import mindustrytool.features.agentapi.AgentApiFeature;
import mindustrytool.features.agentapi.services.AgentCommandLog;
import mindustrytool.features.agentapi.services.AgentLogEntry;
import solim.core.Component;
import solim.layout.Scroll;
import solim.reactive.Readable;
import solim.reactive.Signal;

public class AgentLogView extends Component {

    private static final String FILTER_ALL = "all";
    private static final String FILTER_ERRORS = "errors";

    private final AgentApiFeature feature;
    private final Signal<List<AgentLogEntry>> entries = Signal.of(new ArrayList<>());
    private final Signal<String> filter = Signal.of(FILTER_ALL);
    private final Signal<Boolean> pinnedToBottom = Signal.of(true);
    private final AgentCommandLog.Listener listener = new AgentCommandLog.Listener() {
        @Override
        public void onEntry(AgentLogEntry entry) {
            Core.app.post(() -> {
                refreshEntries();
                if (Boolean.TRUE.equals(pinnedToBottom.peek())) {
                    scrollToBottom();
                }
            });
        }

        @Override
        public void onCleared() {
            Core.app.post(() -> entries.set(new ArrayList<>()));
        }
    };

    private Scroll logScroll;
    private boolean attached;

    public AgentLogView(AgentApiFeature feature) {
        this.feature = feature;
    }

    public void attach() {
        if (!attached) {
            feature.commandLog.addListener(listener);
            attached = true;
        }
        refreshEntries();
        if (Boolean.TRUE.equals(pinnedToBottom.peek())) {
            scrollToBottom();
        }
    }

    public void detach() {
        if (attached) {
            feature.commandLog.removeListener(listener);
            attached = false;
        }
    }

    @Override
    protected void onDispose() {
        detach();
    }

    @Override
    protected Element build() {
        Readable<List<AgentLogEntry>> filtered = computed(() -> {
            List<AgentLogEntry> all = entries.get();
            if (!FILTER_ERRORS.equals(filter.get())) {
                return all;
            }
            List<AgentLogEntry> errors = new ArrayList<>();
            for (AgentLogEntry entry : all) {
                if (entry.isError()) {
                    errors.add(entry);
                }
            }
            return errors;
        });

        Readable<String> statusLabel = feature.session.statusSignal().map(feature::statusText);

        return column().props(grow(), maxWidth(900f), top(), center(), gap(unit(2)), padding(unit(2))).children(() -> {
            SettingCard.card().children(() -> {
                row().props(growX(), center(), gap(unit(2))).children(() -> {
                    text(statusLabel).props(color(Pal.accent), growX(), left(), textWrap(true));

                    button(Core.bundle.get("feature.agent-api.button.copy-instruction"), feature::copyInstruction)
                            .props(style(WebStyles.primaryText()), height(unit(10)), prefHeight(unit(10)),
                                    paddingX(unit(2.5f)),
                                    disabled(feature.enabled().map(e -> !Boolean.TRUE.equals(e))));

                    button(Core.bundle.get("feature.agent-api.button.resume-game"), feature::resumeGame)
                            .props(style(WebStyles.secondaryText()), height(unit(10)), prefHeight(unit(10)),
                                    paddingX(unit(2.5f)),
                                    disabled(feature.gamePaused().map(p -> !Boolean.TRUE.equals(p))));

                    button(Core.bundle.get("feature.agent-api.button.clear"), feature.commandLog::clear)
                            .props(style(WebStyles.dangerText()), height(unit(10)), prefHeight(unit(10)),
                                    paddingX(unit(2.5f)));
                });

                row().props(growX(), center(), gap(unit(1.5f))).children(() -> {
                    button(Core.bundle.get("feature.agent-api.log.filter.all"), () -> filter.set(FILTER_ALL))
                            .props(style(WebStyles.filterChipText()),
                                    checked(filter.map(FILTER_ALL::equals)),
                                    height(unit(8)), prefHeight(unit(8)), paddingX(unit(2.5f)));

                    button(Core.bundle.get("feature.agent-api.log.filter.errors"), () -> filter.set(FILTER_ERRORS))
                            .props(style(WebStyles.filterChipText()),
                                    checked(filter.map(FILTER_ERRORS::equals)),
                                    height(unit(8)), prefHeight(unit(8)), paddingX(unit(2.5f)));

                    spacer();

                    when(pinnedToBottom.map(p -> !Boolean.TRUE.equals(p))).thenDo(() -> {
                        button(Core.bundle.get("feature.agent-api.log.jump-latest"), () -> {
                            pinnedToBottom.set(true);
                            scrollToBottom();
                        }).props(style(WebStyles.outlineText()), height(unit(8)), prefHeight(unit(8)),
                                paddingX(unit(2f)));
                    });
                });
            });

            logScroll = scroll()
                    .props(grow(), scrollX(false))
                    .onReachBottom(40f, () -> pinnedToBottom.set(true));

            if (logScroll.pane() != null) {
                logScroll.pane().addListener(event -> {
                    ScrollPane pane = logScroll.pane();
                    if (pane.getMaxY() > 40f && pane.getMaxY() - pane.getScrollY() > 60f) {
                        if (Boolean.TRUE.equals(pinnedToBottom.peek())) {
                            pinnedToBottom.set(false);
                        }
                    }
                    return false;
                });
            }

            logScroll.children(() -> {
                reactiveGrid(filtered)
                        .columns(1)
                        .key(AgentLogEntry::key)
                        .props(growX(), gap(unit(1)))
                        .items(this::logRow);
            });
        }).element();
    }

    private Component logRow(AgentLogEntry entry) {
        Signal<Boolean> expanded = Signal.of(false);
        String line = formatTime(entry.time()) + " " + entry.method() + " " + entry.path() + " "
                + entry.status() + " " + entry.durationMs() + "ms";

        return card().props(
                growX(),
                padding(unit(1.5f)),
                rounded(unit(1), WebStyles.Colors.SECTION_BG),
                border(1f, entry.isError() ? WebStyles.Colors.DANGER : WebStyles.Colors.SECTION_BORDER),
                gap(unit(1))).children(() -> {
                    button(() -> expanded.set(!Boolean.TRUE.equals(expanded.peek())))
                            .props(style(WebStyles.ghost()), growX(), left())
                            .children(() -> {
                                row().props(growX(), center(), gap(unit(1.5f))).children(() -> {
                                    icon(entry.isError() ? Icon.warning : Icon.rightOpen)
                                            .props(size(unit(4)), prefWidth(unit(4)), prefHeight(unit(4)),
                                                    color(entry.isError() ? WebStyles.Colors.DANGER : Pal.accent));
                                    text(line).props(
                                            color(entry.isError()
                                                    ? WebStyles.Colors.DANGER
                                                    : WebStyles.Colors.SECONDARY_FG),
                                            fontScale(0.85f),
                                            growX(),
                                            left(),
                                            textWrap(true));
                                });
                            });

                    collapser(expanded).props(growX()).children(() -> {
                        column().props(growX(), gap(unit(1)), padding(unit(1))).children(() -> {
                            text(Core.bundle.get("feature.agent-api.log.request"))
                                    .props(color(Pal.accent), fontScale(0.8f), left());
                            text(entry.argsSummary().isEmpty() ? "-" : entry.argsSummary())
                                    .props(color(WebStyles.Colors.GHOST_FG), fontScale(0.8f), textWrap(true), growX(),
                                            left());
                            text(Core.bundle.get("feature.agent-api.log.response"))
                                    .props(color(Pal.accent), fontScale(0.8f), left());
                            text(entry.responsePreview().isEmpty() ? "-" : entry.responsePreview())
                                    .props(color(WebStyles.Colors.GHOST_FG), fontScale(0.8f), textWrap(true), growX(),
                                            left());
                        });
                    });
                });
    }

    private void refreshEntries() {
        entries.set(feature.commandLog.snapshot(AgentCommandLog.MAX_ENTRIES, 0L));
    }

    private void scrollToBottom() {
        Core.app.post(() -> {
            if (logScroll != null && logScroll.pane() != null) {
                ScrollPane pane = logScroll.pane();
                pane.layout();
                pane.setScrollYForce(pane.getMaxY());
                pane.updateVisualScroll();
            }
        });
    }

    private static String formatTime(long epochMillis) {
        return new SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(new Date(epochMillis));
    }
}
