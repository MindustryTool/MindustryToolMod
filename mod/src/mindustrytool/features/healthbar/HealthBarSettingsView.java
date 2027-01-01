package mindustrytool.features.healthbar;

import static solim.UI.*;

import arc.Core;
import arc.graphics.Color;
import arc.graphics.g2d.TextureRegion;
import arc.scene.Element;
import arc.scene.style.Drawable;
import arc.scene.style.TextureRegionDrawable;
import java.util.Locale;
import mindustry.Vars;
import mindustry.gen.Icon;
import mindustry.gen.Tex;
import mindustry.graphics.Pal;
import mindustry.type.UnitType;
import mindustrytool.components.SettingCard;
import mindustrytool.components.SettingKeybindCard;
import mindustrytool.components.SettingScaffold;
import mindustrytool.components.SettingSlider;
import mindustrytool.components.WebStyles;
import solim.core.Component;
import solim.reactive.Signal;

public class HealthBarSettingsView extends Component {

    private final HealthBarFeature feature;

    public HealthBarSettingsView(HealthBarFeature feature) {
        this.feature = feature;
    }

    @Override
    protected Element build() {
        return SettingScaffold.build(() -> {
            headerCard();
            unitTypesCard();
            targetLayersCard();
            visualStylingCard();
            keybindsCard();
            actionsCard();
        });
    }

    private Component headerCard() {
        return SettingCard.header(feature, "TACTICAL");
    }

    private void keybindsCard() {
        SettingKeybindCard.forFeature(feature);
    }

    private Component unitTypesCard() {
        return SettingCard.card().children(() -> {
            row().props(growX(), gap(unit(2)), center()).children(() -> {
                icon(Icon.units).props(size(unit(5)), prefWidth(unit(5)), prefHeight(unit(5)), color(Pal.accent));
                text(Core.bundle.get("feature.health-bar.settings.section.units"))
                        .props(color(Pal.accent), growX(), left());

                row().props(gap(unit(1))).children(() -> {
                    button(Core.bundle.get("feature.health-bar.settings.all"), () -> feature.setAllUnitTypesVisible(true))
                            .props(style(WebStyles.outlineText()), height(unit(8)), prefHeight(unit(8)), padding(unit(1), unit(2.5f), unit(1), unit(2.5f)));

                    button(Core.bundle.get("feature.health-bar.settings.none"), () -> feature.setAllUnitTypesVisible(false))
                            .props(style(WebStyles.ghostText()), height(unit(8)), prefHeight(unit(8)), padding(unit(1), unit(2.5f), unit(1), unit(2.5f)));
                });
            });

            wrap().props(growX(), left(), gap(unit(1.5f))).children(() -> {
                for (UnitType type : Vars.content.units()) {
                    if (!type.isHidden()) {
                        unitChip(type);
                    }
                }
            });
        });
    }

    private void unitChip(UnitType type) {
        Signal<Boolean> signal = feature.getUnitTypeSignal(type);
        TextureRegion region = type.uiIcon != null ? type.uiIcon : type.fullIcon;
        Drawable drawable = region != null ? new TextureRegionDrawable(region) : Tex.clear;

        button()
                .props(style(WebStyles.filterChip()), size(unit(11)), prefWidth(unit(11)), prefHeight(unit(11)), padding(unit(1)), tooltip(type.localizedName), checked(signal))
                .onClick(() -> feature.setUnitTypeVisible(type, !feature.isUnitTypeVisible(type)))
                .children(() -> {
                    icon(drawable)
                            .props(size(unit(6)), prefWidth(unit(6)), prefHeight(unit(6)), color(signal.map(visible -> Boolean.TRUE.equals(visible) ? Color.white : new Color(1f, 1f, 1f, 0.35f))));
                });
    }

    private Component targetLayersCard() {
        return SettingCard.section(Icon.units, Core.bundle.get("feature.health-bar.settings.section.targets"), () -> {
            checkboxRow(Core.bundle.get("feature.health-bar.settings.show-friendly-units"),
                    feature.showFriendlyUnitsConfig.signal());

            divider().props(color(WebStyles.Colors.SECTION_BORDER));

            checkboxRow(Core.bundle.get("feature.health-bar.settings.show-enemy-units"),
                    feature.showEnemyUnitsConfig.signal());

            divider().props(color(WebStyles.Colors.SECTION_BORDER));

            checkboxRow(Core.bundle.get("feature.health-bar.settings.show-friendly-blocks"),
                    feature.showFriendlyBlocksConfig.signal());

            divider().props(color(WebStyles.Colors.SECTION_BORDER));

            checkboxRow(Core.bundle.get("feature.health-bar.settings.show-enemy-blocks"),
                    feature.showEnemyBlocksConfig.signal());
        });
    }

    private Component checkboxRow(String label, Signal<Boolean> signal) {
        return row().props(growX(), gap(unit(2)), center()).children(() -> {
            text(label).props(color(Color.white), growX(), left());
            spacer();
            switchToggle(signal);
        });
    }

    private Component visualStylingCard() {
        return SettingCard.section(Icon.image, Core.bundle.get("feature.health-bar.settings.section.visual"), () -> {

            SettingSlider.of(
                    Core.bundle.get("feature.health-bar.settings.min-zoom"),
                    feature.zoomThresholdConfig.signal(),
                    0f,
                    2f,
                    0.1f,
                    feature.zoomThresholdConfig.signal().map(v -> {
                        float val = v != null ? v : 0.5f;
                        return val <= 0.01f
                                ? Core.bundle.get("feature.health-bar.settings.off")
                                : String.format(Locale.US, "%.1fx", val);
                    }));

            SettingSlider.of(
                    Core.bundle.get("feature.health-bar.settings.opacity"),
                    feature.opacityConfig.signal(),
                    0f,
                    1f,
                    0.05f,
                    feature.opacityConfig.signal()
                            .map(v -> String.format(Locale.US, "%.0f%%", (v != null ? v : 1f) * 100)));

            SettingSlider.of(
                    Core.bundle.get("feature.health-bar.settings.scale"),
                    feature.scaleConfig.signal(),
                    0.5f,
                    1.5f,
                    0.1f,
                    feature.scaleConfig.signal()
                            .map(v -> String.format(Locale.US, "%.0f%%", (v != null ? v : 1f) * 100)));

            SettingSlider.of(
                    Core.bundle.get("feature.health-bar.settings.width"),
                    feature.widthConfig.signal(),
                    0.5f,
                    2f,
                    0.1f,
                    feature.widthConfig.signal()
                            .map(v -> String.format(Locale.US, "%.0f%%", (v != null ? v : 1f) * 100)));
        });
    }

    private Component actionsCard() {
        return SettingCard.card().children(() -> {
            button(feature::resetToDefaults)
                    .props(style(WebStyles.outline()), growX(), height(unit(11)), prefHeight(unit(11)), gap(unit(2)))
                    .children(() -> {
                        icon(Icon.refresh).props(size(unit(6)), prefWidth(unit(6)), prefHeight(unit(6)));
                        text(Core.bundle.get("feature.health-bar.settings.reset"));
                    });
        });
    }
}
