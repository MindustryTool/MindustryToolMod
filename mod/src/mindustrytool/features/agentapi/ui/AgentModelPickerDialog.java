package mindustrytool.features.agentapi.ui;

import static solim.UI.*;

import arc.Core;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import mindustry.Vars;
import mindustry.gen.Icon;
import mindustry.graphics.Pal;
import mindustrytool.components.FileIcon;
import mindustrytool.components.SettingCard;
import mindustrytool.components.WebStyles;
import mindustrytool.features.agentapi.ai.AiModelDiscovery.ModelInfo;
import solim.UI;
import solim.config.ConfigValue;
import solim.core.Component;
import solim.input.SolimTextField;
import solim.overlay.SolimDialog;
import solim.reactive.Readable;
import solim.reactive.Signal;

public class AgentModelPickerDialog extends SolimDialog {

    private static final float MAX_DIALOG_WIDTH = 500f;

    private final ConfigValue<String> modelConfig;
    private final Readable<List<ModelInfo>> models;
    private final Readable<Boolean> loading;
    private final Readable<String> error;
    private final Runnable onRefresh;
    private final Signal<String> query = Signal.of("");

    public AgentModelPickerDialog(
            ConfigValue<String> modelConfig,
            Readable<List<ModelInfo>> models,
            Readable<Boolean> loading,
            Readable<String> error,
            Runnable onRefresh) {
        super(Core.bundle.get("feature.agent-api.models.title"));
        this.modelConfig = modelConfig;
        this.models = models;
        this.loading = loading;
        this.error = error;
        this.onRefresh = onRefresh;

        Readable<Float> dialogWidth = computed(() -> {
            float viewport = dvw(Vars.mobile ? 96f : 90f).get();
            return viewport > 0f ? Math.min(MAX_DIALOG_WIDTH, viewport) : MAX_DIALOG_WIDTH;
        });

        name("agentApiModelPickerDialog");
        addCloseButton();
        closeOnBack();
        maxWidth(dialogWidth);

        children(() -> buildContent(dialogWidth));
        shown(() -> query.set(""));
    }

    private void buildContent(Readable<Float> dialogWidth) {
        Readable<List<ModelInfo>> filteredModels = computed(() -> {
            List<ModelInfo> all = models.get();
            String filter = query.get() != null ? query.get().trim().toLowerCase(Locale.ROOT) : "";
            if (all == null || all.isEmpty()) {
                return new ArrayList<>();
            }
            if (filter.isEmpty()) {
                return all;
            }
            List<ModelInfo> matches = new ArrayList<>();
            for (ModelInfo info : all) {
                if (info.id.toLowerCase(Locale.ROOT).contains(filter)
                        || info.displayName.toLowerCase(Locale.ROOT).contains(filter)) {
                    matches.add(info);
                }
            }
            return matches;
        });
        Readable<Boolean> hasError = error.map(e -> e != null && !e.isEmpty());
        Readable<Boolean> showEmpty = computed(() -> !Boolean.TRUE.equals(loading.get())
                && !Boolean.TRUE.equals(hasError.get())
                && filteredModels.get().isEmpty());
        Readable<String> emptyMessage = query.map(q -> q != null && !q.trim().isEmpty()
                ? Core.bundle.get("feature.agent-api.models.no-results")
                : Core.bundle.get("feature.agent-api.models.empty"));

        column().props(grow(), prefWidth(dialogWidth), UI.maxWidth(dialogWidth), top(), center(),
                gap(unit(2)), padding(Vars.mobile ? unit(1) : unit(2))).children(() -> {
                    SettingCard.card().children(() -> {
                        row().props(growX(), gap(unit(1.5f)), center()).children(() -> {
                            SolimTextField searchField = textField(query)
                                    .props(growX(), height(unit(10)), prefHeight(unit(10)));
                            searchField.setPlaceholder(Core.bundle.get("feature.agent-api.models.search"));

                            button(onRefresh)
                                    .props(style(WebStyles.outline()), size(unit(10)), prefWidth(unit(10)),
                                            prefHeight(unit(10)),
                                            disabled(loading),
                                            tooltip(Core.bundle.get("feature.agent-api.models.refresh")))
                                    .children(() -> icon(FileIcon.of("refresh-cw.png", Icon.refresh))
                                            .props(size(unit(5)), prefWidth(unit(5)), prefHeight(unit(5))));
                        });
                    });

                    when(loading).props(growX()).thenDo(() -> {
                        SettingCard.card().children(() -> {
                            text(Core.bundle.get("feature.agent-api.models.loading"))
                                    .props(color(WebStyles.Colors.GHOST_FG), growX(), center());
                        });
                    });

                    when(hasError).props(growX()).thenDo(() -> {
                        SettingCard.card().children(() -> {
                            text(error).props(color(WebStyles.Colors.DANGER), fontScale(0.85f),
                                    textWrap(true), growX(), left());
                            button(Core.bundle.get("feature.agent-api.models.retry"), onRefresh)
                                    .props(style(WebStyles.outlineText()), height(unit(9)), prefHeight(unit(9)),
                                            paddingX(unit(2f)));
                        });
                    });

                    when(showEmpty).props(growX()).thenDo(() -> {
                        SettingCard.card().children(() -> {
                            text(emptyMessage)
                                    .props(color(WebStyles.Colors.GHOST_FG), textWrap(true), growX(), center());
                        });
                    });

                    scroll().props(grow(), scrollX(false)).children(() -> {
                        reactiveGrid(filteredModels)
                                .columns(1)
                                .key(ModelInfo::key)
                                .props(growX(), gap(unit(1)))
                                .items(this::modelRow);
                    });
                });
    }

    private Component modelRow(ModelInfo info) {
        Readable<Boolean> isSelected = modelConfig.signal()
                .map(current -> info.id.equals(current != null ? current.trim() : ""));
        return button(() -> {
            modelConfig.set(info.id);
            hide();
        }).props(style(WebStyles.ghost()), checked(isSelected), growX(),
                padding(unit(1.5f), unit(2f), unit(1.5f), unit(2f)), left()).children(() -> {
                    row().props(growX(), gap(unit(1.5f)), center()).children(() -> {
                        column().props(growX(), gap(unit(0.5f)), left()).children(() -> {
                            text(info.id).props(
                                    color(isSelected.map(sel -> Boolean.TRUE.equals(sel)
                                            ? Pal.accent
                                            : WebStyles.Colors.PRIMARY_FG)),
                                    textWrap(true), growX(), left());
                            if (!info.displayName.equals(info.id)) {
                                text(info.displayName).props(
                                        color(WebStyles.Colors.GHOST_FG),
                                        fontScale(0.82f), textWrap(true), growX(), left());
                            }
                        });
                        when(isSelected).thenDo(() -> {
                            icon(Icon.ok).props(size(unit(4.5f)), prefWidth(unit(4.5f)), prefHeight(unit(4.5f)),
                                    color(Pal.accent));
                        });
                    });
                });
    }
}
