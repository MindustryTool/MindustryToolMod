package mindustrytool.features.agentapi.ui;

import arc.Core;
import mindustrytool.features.agentapi.AgentApiFeature;
import solim.overlay.SolimDialog;

public class AgentApiSettingsDialog extends SolimDialog {

    public AgentApiSettingsDialog(AgentApiFeature feature) {
        super(Core.bundle.get("feature.agent-api.settings.title"));

        name("agentApiSettingDialog");
        addCloseButton();
        closeOnBack();
        maxWidth(500f);

        children(() -> new AgentApiSettingsView(feature));
        shown(feature::syncGamePaused);
    }
}
