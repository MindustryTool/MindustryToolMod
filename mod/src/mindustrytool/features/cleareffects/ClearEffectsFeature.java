package mindustrytool.features.cleareffects;

import arc.func.Prov;
import arc.input.KeyCode;
import arc.util.Nullable;
import mindustry.Vars;
import mindustry.gen.Groups;
import mindustry.gen.Icon;
import mindustrytool.features.Feature;
import mindustrytool.features.FeatureMetadata;
import solim.overlay.SolimDialog;

public class ClearEffectsFeature extends Feature {

    private @Nullable ClearEffectsSettingsDialog settingsDialog;

    public ClearEffectsFeature() {
        super(FeatureMetadata.builder()
                .id("clear-effects")
                .icon(Icon.effect)
                .order(15)
                .enabledByDefault(true)
                .quickAccess(true)
                .build());

        bindAction("cleareffects", KeyCode.l, this::clearEffects);
    }

    public void clearEffects() {
        if (Vars.headless) {
            return;
        }
        for (int i = Groups.effect.size() - 1; i >= 0; i--) {
            Groups.effect.index(i).remove();
        }
    }

    @Override
    public void onQuickAccessClick() {
        if (isEnabled()) {
            clearEffects();
        }
    }

    @Override
    public @Nullable Prov<SolimDialog> getSettingDialog() {
        return () -> {
            if (settingsDialog == null) {
                settingsDialog = new ClearEffectsSettingsDialog(this);
            }
            return settingsDialog;
        };
    }
}
