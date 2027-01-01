package mindustrytool.features.quickaccess;

import static solim.UI.*;

import arc.Core;
import arc.scene.Element;
import arc.util.Nullable;
import java.util.List;
import mindustry.gen.Icon;
import mindustrytool.components.FileIcon;
import mindustrytool.components.SettingCard;
import mindustrytool.components.SettingSlider;
import mindustrytool.components.WebStyles;
import mindustrytool.features.Feature;
import mindustrytool.features.settings.FeatureSettingDialog;
import solim.core.Component;
import solim.reactive.Readable;

public class QuickAccessSettingsView extends Component {

    private final QuickAccessFeature feature;
    private @Nullable FeatureSettingDialog fullSettingsDialog;

    public QuickAccessSettingsView(QuickAccessFeature feature) {
        this.feature = feature;
    }

    @Override
    protected Element build() {

        return column().props(grow(), maxWidth(750f), top(), center()).children(() -> {
            scroll().props(grow(), scrollX(false)).children(() -> {
                column().props(growX(), padding(unit(2)), top(), center(), gap(unit(3))).children(() -> {
                    headerCard();
                    appearanceCard();
                    featuresCard();
                    actionsCard();
                });
            });
        }).element();
    }

    private Component headerCard() {
        return SettingCard.header(feature, "HUD OVERLAY");
    }

    private Component appearanceCard() {
        return SettingCard.section(Icon.settings,
                Core.bundle.get("team-resources.settings.section.appearance", "Appearance & Behavior"), () -> {
                    SettingSlider.of(
                            Core.bundle.get("feature.quick-access.settings.opacity"),
                            feature.opacityConfig.signal(),
                            0.5f, 1.0f, 0.05f,
                            feature.opacityConfig.signal().map(v -> Math.round((v != null ? v : 1f) * 100) + "%"));

                    SettingSlider.of(
                            Core.bundle.get("feature.quick-access.settings.scale"),
                            feature.scaleConfig.signal(),
                            0.5f, 1.5f, 0.1f,
                            feature.scaleConfig.signal().map(v -> Math.round((v != null ? v : 1f) * 100) + "%"));

                    SettingSlider.of(
                            Core.bundle.get("feature.quick-access.settings.columns"),
                            feature.colsConfig.signal(),
                            1, 9, 1,
                            feature.colsConfig.signal().map(v -> String.valueOf(v)));

                    switchToggle(Core.bundle.get("feature.common.settings.hide-drag-handle"),
                            feature.hideDragHandleConfig.signal()).props(growX());

                    switchToggle(Core.bundle.get("feature.quick-access.settings.collapsible"),
                            feature.collapsibleConfig.signal()).props(growX());
                });
    }

    private Component featuresCard() {
        return SettingCard.section(Icon.list,
                Core.bundle.get("feature.quick-access.settings.visible-features"), () -> {
                    wrap().props(growX(), left(), gap(unit(1))).children(() -> {
                        button(Core.bundle.get("feature.quick-access.settings.show-all"), feature::showAllFeatures)
                                .props(style(WebStyles.outlineText()), height(unit(11)), prefHeight(unit(11)));
                        button(Core.bundle.get("feature.quick-access.settings.hide-all"), feature::hideAllFeatures)
                                .props(style(WebStyles.outlineText()), height(unit(11)), prefHeight(unit(11)));
                        button(Core.bundle.get("feature.quick-access.settings.reset-defaults"), feature::resetVisibility)
                                .props(style(WebStyles.outlineText()), height(unit(11)), prefHeight(unit(11)));
                    });

                    Readable<List<Feature>> orderedRows = feature.orderedFeaturesSignal();

                    reactiveGrid(orderedRows)
                            .key(f -> f.getMetadata().getId())
                            .props(growX(), gap(unit(2)))
                            .items(f -> new FeatureOrderRow(feature, f));
                });
    }

    private Component actionsCard() {
        return SettingCard.card().children(() -> {
            button(Core.bundle.get("feature.quick-access.settings.open-full-settings"), this::showFullSettings)
                    .props(style(WebStyles.outlineText()), height(unit(11)), prefHeight(unit(11)), growX());

            button(Core.bundle.get("feature.quick-access.settings.reset-position"),
                    feature::resetPosition)
                    .props(style(WebStyles.outlineText()), height(unit(11)), prefHeight(unit(11)), growX());
        });
    }

    private void showFullSettings() {
        if (fullSettingsDialog == null) {
            fullSettingsDialog = new FeatureSettingDialog();
        }
        fullSettingsDialog.show();
    }

    @Override
    protected void onDispose() {
        fullSettingsDialog = null;
    }

    private static final class FeatureOrderRow extends Component {
        private final QuickAccessFeature feature;
        private final Feature f;

        FeatureOrderRow(QuickAccessFeature feature, Feature f) {
            this.feature = feature;
            this.f = f;
        }

        @Override
        protected Element build() {
            String id = f.getMetadata().getId();
            Readable<Boolean> canMoveUp = feature.canMoveUpSignal(id);
            Readable<Boolean> canMoveDown = feature.canMoveDownSignal(id);

            return row().props(growX(), gap(unit(2))).children(() -> {
                switchToggle(f.getName(), feature.isFeatureVisible(id),
                        visible -> feature.setFeatureVisible(id, visible))
                        .props(growX());

                button(() -> feature.moveUp(id))
                        .props(
                                style(WebStyles.ghost()),
                                size(unit(11)),
                                prefWidth(unit(11)),
                                prefHeight(unit(11)),
                                tooltip(Core.bundle.get("feature.quick-access.settings.move-up")),
                                disabled(canMoveUp.map(can -> !can))
                        )
                        .children(() -> icon(FileIcon.of("chevron-up.png")).props(size(unit(6)), prefWidth(unit(6)), prefHeight(unit(6))));

                button(() -> feature.moveDown(id))
                        .props(
                                style(WebStyles.ghost()),
                                size(unit(11)),
                                prefWidth(unit(11)),
                                prefHeight(unit(11)),
                                tooltip(Core.bundle.get("feature.quick-access.settings.move-down")),
                                disabled(canMoveDown.map(can -> !can))
                        )
                        .children(() -> icon(FileIcon.of("chevron-down.png")).props(size(unit(6)), prefWidth(unit(6)), prefHeight(unit(6))));
            }).element();
        }
    }
}