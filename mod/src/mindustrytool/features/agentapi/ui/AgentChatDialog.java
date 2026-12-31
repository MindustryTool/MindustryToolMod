package mindustrytool.features.agentapi.ui;

import arc.Core;
import arc.util.Nullable;
import mindustrytool.features.agentapi.AgentApiFeature;
import mindustrytool.features.agentapi.ai.AgentRunner;
import solim.overlay.SolimDialog;

public class AgentChatDialog extends SolimDialog {

    private @Nullable AgentChatView view;

    public AgentChatDialog(AgentApiFeature feature, AgentRunner runner) {
        super(Core.bundle.get("feature.agent-api.chat.title"));

        name("agentApiChatDialog");
        addCloseButton();
        closeOnBack();
        maxWidth(760f);

        children(() -> view = new AgentChatView(feature, runner));
        shown(() -> {
            if (view != null) {
                view.refreshAuth();
            }
        });
    }
}
