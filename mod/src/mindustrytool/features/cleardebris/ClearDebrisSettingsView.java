package mindustrytool.features.cleardebris;

import static solim.UI.*;

import arc.Core;
import arc.scene.Element;
import mindustry.gen.Icon;
import mindustrytool.components.SettingCard;
import mindustrytool.components.SettingKeybindCard;
import mindustrytool.components.SettingScaffold;
import mindustrytool.components.WebStyles;
import solim.core.Component;

public class ClearDebrisSettingsView extends Component {

    private final ClearDebrisFeature feature;

    public ClearDebrisSettingsView(ClearDebrisFeature feature) {
        this.feature = feature;
    }

    @Override
    protected Element build() {
        return SettingScaffold.build(() -> {
            headerCard();
            SettingKeybindCard.forFeature(feature);
            actionsCard();
        });
    }

    private Component headerCard() {
        return SettingCard.header(feature, Core.bundle.get("feature.badge.graphics"));
    }

    private Component actionsCard() {
        return SettingCard.section(Icon.eraser, Core.bundle.get("setting.section.actions"), () -> {
            button(feature::clearDebris)
                    .props(style(WebStyles.primary()), growX(), height(unit(11)), prefHeight(unit(11)), gap(unit(2)),
                            enabled(feature.enabled()))
                    .children(() -> {
                        icon(Icon.eraser).props(size(unit(6)), prefWidth(unit(6)), prefHeight(unit(6)));
                        text(Core.bundle.get("feature.clear-debris.settings.clear"));
                    });
        });
    }
}
