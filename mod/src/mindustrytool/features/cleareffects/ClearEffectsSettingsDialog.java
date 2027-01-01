package mindustrytool.features.cleareffects;

import arc.Core;
import solim.overlay.SolimDialog;

public class ClearEffectsSettingsDialog extends SolimDialog {

    public ClearEffectsSettingsDialog(ClearEffectsFeature feature) {
        super(Core.bundle.get("feature.clear-effects.settings.title"));

        name("clearEffectsSettingDialog");
        addCloseButton();
        closeOnBack();
        maxWidth(500f);

        children(() -> new ClearEffectsSettingsView(feature));
    }
}
