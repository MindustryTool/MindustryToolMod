package mindustrytool.features.agentapi.ui;

import arc.Core;
import arc.util.Nullable;
import mindustrytool.features.agentapi.AgentApiFeature;
import solim.overlay.SolimDialog;

public class AgentLogDialog extends SolimDialog {

    private @Nullable AgentLogView view;

    public AgentLogDialog(AgentApiFeature feature) {
        super(Core.bundle.get("feature.agent-api.log.title"));

        name("agentApiLogDialog");
        addCloseButton();
        closeOnBack();
        maxWidth(900f);

        children(() -> {
            view = new AgentLogView(feature);
            view.attach();
        });
        shown(() -> {
            feature.syncGamePaused();
            if (view != null) {
                view.attach();
            }
        });
        hidden(() -> {
            if (view != null) {
                view.detach();
            }
        });
    }
}
