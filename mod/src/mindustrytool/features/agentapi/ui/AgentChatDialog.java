package mindustrytool.features.agentapi.ui;

import static solim.UI.*;

import arc.Core;
import arc.util.Nullable;
import mindustry.Vars;
import mindustrytool.features.agentapi.AgentApiFeature;
import mindustrytool.features.agentapi.ai.AgentRunner;
import solim.overlay.SolimDialog;
import solim.reactive.Readable;

public class AgentChatDialog extends SolimDialog {

    public static final float MAX_CHAT_WIDTH = 1080f;

    private @Nullable AgentChatView view;

    public AgentChatDialog(AgentApiFeature feature, AgentRunner runner) {
        super(Core.bundle.get("feature.agent-api.chat.title"));

        Readable<Float> chatWidth = computed(() -> {
            float viewport = dvw(Vars.mobile ? 98f : 92f).get();
            return viewport > 0f ? Math.min(MAX_CHAT_WIDTH, viewport) : MAX_CHAT_WIDTH;
        });

        name("agentApiChatDialog");
        addCloseButton();
        closeOnBack();
        maxWidth(chatWidth);

        children(() -> view = new AgentChatView(feature, runner));
        shown(() -> {
            if (view != null) {
                view.refreshAuth();
            }
        });
    }
}
