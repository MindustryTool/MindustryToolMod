package mindustrytool.features.cleardebris;

import arc.Core;
import solim.overlay.SolimDialog;

public class ClearDebrisSettingsDialog extends SolimDialog {

    public ClearDebrisSettingsDialog(ClearDebrisFeature feature) {
        super(Core.bundle.get("feature.clear-debris.settings.title"));

        name("clearDebrisSettingDialog");
        addCloseButton();
        closeOnBack();
        maxWidth(500f);

        children(() -> new ClearDebrisSettingsView(feature));
    }
}
