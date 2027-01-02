package mindustrytool.features.prettychat;

import arc.Core;
import arc.Events;
import arc.func.Prov;
import arc.input.KeyCode;
import arc.scene.event.InputEvent;
import arc.scene.event.InputListener;
import arc.scene.ui.TextField;
import arc.struct.Seq;
import arc.util.Log;
import arc.util.Nullable;
import arc.util.Reflect;
import mindustry.Vars;
import mindustry.game.EventType.ClientChatEvent;
import mindustry.game.EventType.ClientLoadEvent;
import mindustry.game.EventType.Trigger;
import mindustry.input.Binding;
import mindustry.ui.fragments.ChatFragment;
import mindustrytool.components.FileIcon;
import mindustrytool.features.Feature;
import mindustrytool.features.FeatureManager;
import mindustrytool.features.FeatureMetadata;
import mindustrytool.features.prettychat.ui.PrettyChatSettingsDialog;
import mindustrytool.features.translation.TranslationFeature;
import solim.overlay.SolimDialog;

import java.util.List;

public class PrettyChatFeature extends Feature {

    private final PrettyChatConfig config;
    private final Seq<Prettier> prettiers;
    private @Nullable PrettyChatSettingsDialog settingsDialog;
    private @Nullable String lastTransformed;
    private boolean chatHookAttached;

    public PrettyChatFeature() {
        super(FeatureMetadata.builder()
                .id("pretty-chat")
                .icon(FileIcon.of("sparkles.png"))
                .quickAccess(false)
                .development(false)
                .enabledByDefault(false)
                .build());

        this.config = new PrettyChatConfig(configGroup());
        this.prettiers = BuiltinPrettiers.createDefaultPrettiers();

        Events.on(ClientLoadEvent.class, e -> attachChatHook());
        Events.on(ClientChatEvent.class, e -> lastTransformed = null);
        Events.run(Trigger.update, this::updateChatHook);
        attachChatHook();
    }

    public PrettyChatConfig config() {
        return config;
    }

    public Seq<Prettier> prettiers() {
        return prettiers;
    }

    public @Nullable Prettier getPrettier(String id) {
        return prettiers.find(p -> p.id().equals(id));
    }

    @Override
    public @Nullable Prov<SolimDialog> getSettingDialog() {
        return () -> {
            if (settingsDialog == null) {
                settingsDialog = new PrettyChatSettingsDialog(this);
            }
            return settingsDialog;
        };
    }

    private void attachChatHook() {
        if (Vars.ui == null || Vars.ui.chatfrag == null) {
            return;
        }

        if (Vars.mobile && Core.scene != null && Vars.ui.chatfrag.parent != null
                && !(Vars.ui.chatfrag instanceof MobileChatFragment)) {
            ChatFragment replaced = MobileChatFragment.install(Vars.ui.chatfrag);
            if (replaced != Vars.ui.chatfrag) {
                Vars.ui.chatfrag = replaced;
                chatHookAttached = false;
            }
        }

        if (chatHookAttached) {
            return;
        }
        
        try {
            TextField chatfield = Reflect.get(Vars.ui.chatfrag, "chatfield");
            if (chatfield != null) {
                chatfield.setOnlyFontChars(false);
                chatfield.setMaxLength(Vars.maxTextLength);
                chatfield.addListener(new InputListener() {
                    @Override
                    public boolean keyDown(InputEvent event, KeyCode keycode) {
                        if (keycode == KeyCode.enter) {
                            handleChatSend();
                        }
                        return false;
                    }
                });
                chatHookAttached = true;
            }
        } catch (Exception e) {
            Log.err("Error attaching PrettyChat field hook: @", e.getMessage());
        }
    }

    private void updateChatHook() {
        if (!chatHookAttached) {
            attachChatHook();
        }
        if (!isEnabled() || Vars.ui == null || Vars.ui.chatfrag == null) {
            return;
        }
        if (!Vars.ui.chatfrag.shown()) {
            lastTransformed = null;
            return;
        }
        if (Core.input != null && Core.input.keyTap(Binding.chat)) {
            handleChatSend();
        }
    }

    private void handleChatSend() {
        if (!isEnabled() || Vars.ui == null || Vars.ui.chatfrag == null) {
            return;
        }
        try {
            TextField chatfield = Reflect.get(Vars.ui.chatfrag, "chatfield");
            if (chatfield == null) {
                return;
            }
            String raw = chatfield.getText();
            if (raw == null || raw.trim().isEmpty()) {
                return;
            }
            String text = raw.trim();
            if (text.equals(lastTransformed)) {
                return;
            }

            if (text.startsWith("//")) {
                String unescaped = text.substring(2);
                lastTransformed = unescaped;
                chatfield.setOnlyFontChars(false);
                chatfield.setMaxLength(Vars.maxTextLength);
                chatfield.setText(unescaped);
                return;
            }

            TranslationFeature translation = FeatureManager.getFeature(TranslationFeature.class);
            if (translation != null && translation.isEnabled() && translation.shouldTranslateOutgoing(text)) {
                return;
            }

            String transformed = transform(text);
            if (transformed.length() > Vars.maxTextLength) {
                transformed = clampSafe(transformed, Vars.maxTextLength);
            }
            lastTransformed = transformed;
            chatfield.setOnlyFontChars(false);
            chatfield.setMaxLength(Vars.maxTextLength);
            chatfield.setText(transformed);
        } catch (Exception e) {
            Log.err("Error in PrettyChat hook: @", e.getMessage());
        }
    }

    public String transform(String message) {
        if (message == null || message.isEmpty()) {
            return "";
        }

        String cmd = "";
        String toTransform = message;

        if (message.startsWith("/")) {
            int spaceIndex = message.indexOf(' ');
            int subIndex = spaceIndex == -1 ? message.length() : spaceIndex;
            cmd = message.substring(0, subIndex);

            if (!cmd.equals("/t") && !cmd.equals("/a")) {
                return message;
            }
            toTransform = spaceIndex != -1 ? message.substring(spaceIndex).trim() : "";
            cmd = cmd + " ";
        }

        List<String> enabledIds = config.getEnabledIds();
        if (enabledIds.isEmpty()) {
            return message;
        }

        int targetMax = Math.max(0, Vars.maxTextLength - cmd.length());
        String result = toTransform;
        for (String id : enabledIds) {
            Prettier p = getPrettier(id);
            if (p != null) {
                result = p.transform(result, targetMax);
            }
        }
        if (result.length() > targetMax) {
            result = clampSafe(result, targetMax);
        }

        return cmd + result;
    }

    public static String clampSafe(String text, int maxLength) {
        if (text == null || text.length() <= maxLength) {
            return text != null ? text : "";
        }
        if (maxLength <= 0) {
            return "";
        }
        String cut = text.substring(0, maxLength);
        int lastOpenBracket = cut.lastIndexOf('[');
        int lastCloseBracket = cut.lastIndexOf(']');

        if (lastOpenBracket > lastCloseBracket) {
            cut = cut.substring(0, lastOpenBracket);
        }

        if (cut.contains("[") && !cut.endsWith("[]")) {
            if (cut.length() + 2 > maxLength && maxLength >= 2) {
                cut = cut.substring(0, maxLength - 2);
                int open = cut.lastIndexOf('[');
                int close = cut.lastIndexOf(']');
                if (open > close) {
                    cut = cut.substring(0, open);
                }
            }
            if (cut.length() + 2 <= maxLength) {
                cut = cut + "[]";
            }
        }
        return cut;
    }
}
