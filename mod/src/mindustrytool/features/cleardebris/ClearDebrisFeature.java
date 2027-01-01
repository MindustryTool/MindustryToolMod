package mindustrytool.features.cleardebris;

import arc.func.Prov;
import arc.input.KeyCode;
import arc.util.Nullable;
import mindustry.Vars;
import mindustry.gen.Decal;
import mindustry.gen.Drawc;
import mindustry.gen.Groups;
import mindustry.gen.Icon;
import mindustrytool.features.Feature;
import mindustrytool.features.FeatureMetadata;
import solim.overlay.SolimDialog;

public class ClearDebrisFeature extends Feature {

    private @Nullable ClearDebrisSettingsDialog settingsDialog;

    public ClearDebrisFeature() {
        super(FeatureMetadata.builder()
                .id("clear-debris")
                .icon(Icon.eraser)
                .order(14)
                .enabledByDefault(true)
                .quickAccess(true)
                .build());

        bindAction("cleardebris", KeyCode.k, this::clearDebris);
    }

    public void clearDebris() {
        if (Vars.headless) {
            return;
        }
        for (int i = Groups.draw.size() - 1; i >= 0; i--) {
            Drawc drawable = Groups.draw.index(i);
            if (drawable instanceof Decal) {
                drawable.remove();
            }
        }
    }

    @Override
    public void onQuickAccessClick() {
        if (isEnabled()) {
            clearDebris();
        }
    }

    @Override
    public @Nullable Prov<SolimDialog> getSettingDialog() {
        return () -> {
            if (settingsDialog == null) {
                settingsDialog = new ClearDebrisSettingsDialog(this);
            }
            return settingsDialog;
        };
    }
}
