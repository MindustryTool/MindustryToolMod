package mindustrytool.features.prettychat;

import arc.Core;
import arc.Input.TextInput;
import arc.func.Cons;
import arc.scene.Group;
import arc.scene.ui.TextField;
import arc.struct.Seq;
import arc.util.Log;
import arc.util.Nullable;
import arc.util.Reflect;
import mindustry.Vars;
import mindustry.gen.Call;
import mindustry.ui.fragments.ChatFragment;
import mindustrytool.features.FeatureManager;
import mindustrytool.features.translation.TranslationFeature;

public class MobileChatFragment extends ChatFragment {

    public static ChatFragment install(ChatFragment existing) {
        if (existing instanceof MobileChatFragment) {
            return existing;
        }
        try {
            MobileChatFragment replacement = new MobileChatFragment();
            copyState(existing, replacement);
            Group parent = existing.parent;
            int zIndex = parent != null ? existing.getZIndex() : -1;
            if (parent != null) {
                existing.remove();
                if (zIndex >= 0 && zIndex <= parent.getChildren().size) {
                    parent.addChildAt(zIndex, replacement);
                } else {
                    parent.addChild(replacement);
                }
            } else if (Core.scene != null) {
                replacement.build(Core.scene.root);
            }
            TextField chatfield = Reflect.get(ChatFragment.class, replacement, "chatfield");
            if (chatfield != null) {
                chatfield.setOnlyFontChars(false);
                chatfield.setMaxLength(Vars.maxTextLength);
            }
            return replacement;
        } catch (Exception e) {
            Log.err("Error installing MobileChatFragment: @", e.getMessage());
            return existing;
        }
    }

    private static void copyState(ChatFragment source, ChatFragment target) {
        Seq<String> sourceMessages = Reflect.get(ChatFragment.class, source, "messages");
        Seq<String> targetMessages = Reflect.get(ChatFragment.class, target, "messages");
        if (sourceMessages != null && targetMessages != null) {
            targetMessages.clear();
            targetMessages.addAll(sourceMessages);
        }
        Seq<String> sourceHistory = Reflect.get(ChatFragment.class, source, "history");
        Seq<String> targetHistory = Reflect.get(ChatFragment.class, target, "history");
        if (sourceHistory != null && targetHistory != null) {
            targetHistory.clear();
            targetHistory.addAll(sourceHistory);
        }
        Object sourceMode = Reflect.get(ChatFragment.class, source, "mode");
        if (sourceMode != null) {
            Reflect.set(ChatFragment.class, target, "mode", sourceMode);
        }
    }

    @Override
    public void toggle() {
        if (shown() || !Vars.mobile || Core.input == null) {
            super.toggle();
            return;
        }
        TextField chatfield = Reflect.get(ChatFragment.class, this, "chatfield");
        if (Core.scene != null && chatfield != null) {
            Core.scene.setKeyboardFocus(chatfield);
        }
        Reflect.set(ChatFragment.class, this, "shown", true);
        TextInput input = new TextInput();
        input.maxLength = Vars.maxTextLength;
        input.accepted = this::handleMobileAccepted;
        input.canceled = this::hide;
        Core.input.getTextInput(input);
    }

    private void handleMobileAccepted(@Nullable String raw) {
        PrettyChatFeature prettyChat = FeatureManager.getFeature(PrettyChatFeature.class);
        TranslationFeature translation = FeatureManager.getFeature(TranslationFeature.class);
        boolean async = routeOutgoingMessage(
                raw,
                prettyChat,
                translation,
                this::sendImmediate,
                msg -> {
                    if (Core.app != null) {
                        Core.app.post(() -> Call.sendChatMessage(msg));
                    }
                });
        if (async) {
            hide();
            if (Core.input != null) {
                Core.input.setOnscreenKeyboardVisible(false);
            }
        }
    }

    private void sendImmediate(String text) {
        TextField chatfield = Reflect.get(ChatFragment.class, this, "chatfield");
        if (chatfield != null) {
            chatfield.setOnlyFontChars(false);
            chatfield.setMaxLength(Vars.maxTextLength);
            chatfield.setText(text);
        }
        Reflect.invoke(ChatFragment.class, this, "sendMessage", null, new Class<?>[0]);
        hide();
        if (Core.input != null) {
            Core.input.setOnscreenKeyboardVisible(false);
        }
    }

    public static boolean routeOutgoingMessage(
            @Nullable String raw,
            @Nullable PrettyChatFeature prettyChat,
            @Nullable TranslationFeature translation,
            Cons<String> onImmediateSend,
            Cons<String> onTranslatedSend) {
        String safeRaw = raw != null ? raw : "";
        String text = safeRaw.trim();
        if (text.isEmpty()) {
            onImmediateSend.get(safeRaw);
            return false;
        }

        boolean prettyEnabled = prettyChat != null && prettyChat.isEnabled();
        if (prettyEnabled && text.startsWith("//")) {
            onImmediateSend.get(text.substring(2));
            return false;
        }

        if (translation != null && translation.isEnabled() && !text.startsWith("//")
                && translation.shouldTranslateOutgoing(text)) {
            translation.handleOutgoingMessage(text, translatedMsg -> {
                String toSend = prettyChat != null && prettyChat.isEnabled()
                        ? prettyChat.transform(translatedMsg)
                        : translatedMsg;
                String clamped = toSend.length() > Vars.maxTextLength
                        ? PrettyChatFeature.clampSafe(toSend, Vars.maxTextLength)
                        : toSend;
                onTranslatedSend.get(clamped);
            });
            return true;
        }

        if (prettyEnabled) {
            String transformed = prettyChat.transform(text);
            String clamped = transformed.length() > Vars.maxTextLength
                    ? PrettyChatFeature.clampSafe(transformed, Vars.maxTextLength)
                    : transformed;
            onImmediateSend.get(clamped);
            return false;
        }

        onImmediateSend.get(safeRaw);
        return false;
    }
}
