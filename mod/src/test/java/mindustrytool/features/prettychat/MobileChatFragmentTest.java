package mindustrytool.features.prettychat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import mindustry.Vars;
import mindustrytool.features.translation.TranslationFeature;
import mindustrytool.features.translation.TranslationProvider;
import mindustrytool.test.MindustryTestEnv;

class MobileChatFragmentTest extends MindustryTestEnv {

    private PrettyChatFeature prettyChat;
    private TranslationFeature translation;

    @BeforeEach
    void setUp() {
        prettyChat = new PrettyChatFeature();
        prettyChat.config().setEnabledIds(Arrays.asList("caps"));

        translation = new TranslationFeature();
        translation.getProviders().add(new FixedTranslationProvider("fixed", "hola"));
        translation.providerConfig.set("fixed");
        translation.outgoingEnabledConfig.set(true);
        translation.outgoingFormatConfig.set("translated_only");
    }

    @Test
    void blankInputPassesThroughImmediately() {
        prettyChat.setEnabled(true);
        translation.setEnabled(true);

        AtomicReference<String> immediate = new AtomicReference<>();
        AtomicReference<String> translated = new AtomicReference<>();

        boolean async = MobileChatFragment.routeOutgoingMessage("   ", prettyChat, translation, immediate::set, translated::set);

        assertFalse(async);
        assertEquals("   ", immediate.get());
        assertNull(translated.get());
    }

    @Test
    void nullInputPassesEmptyStringImmediately() {
        prettyChat.setEnabled(true);

        AtomicReference<String> immediate = new AtomicReference<>();
        AtomicReference<String> translated = new AtomicReference<>();

        boolean async = MobileChatFragment.routeOutgoingMessage(null, prettyChat, translation, immediate::set, translated::set);

        assertFalse(async);
        assertEquals("", immediate.get());
        assertNull(translated.get());
    }

    @Test
    void disabledFeaturesSendRawTextImmediately() {
        prettyChat.setEnabled(false);
        translation.setEnabled(false);

        AtomicReference<String> immediate = new AtomicReference<>();
        AtomicReference<String> translated = new AtomicReference<>();

        boolean async = MobileChatFragment.routeOutgoingMessage("hello world", prettyChat, translation, immediate::set, translated::set);

        assertFalse(async);
        assertEquals("hello world", immediate.get());
        assertNull(translated.get());
    }

    @Test
    void prettyChatOnlyTransformsMessageImmediately() {
        prettyChat.setEnabled(true);
        translation.setEnabled(false);

        AtomicReference<String> immediate = new AtomicReference<>();
        AtomicReference<String> translated = new AtomicReference<>();

        boolean async = MobileChatFragment.routeOutgoingMessage("hello world", prettyChat, translation, immediate::set, translated::set);

        assertFalse(async);
        assertEquals("HELLO WORLD", immediate.get());
        assertNull(translated.get());
    }

    @Test
    void doubleSlashEscapeStripsPrefixAndSkipsBothFeaturesWhenPrettyEnabled() {
        prettyChat.setEnabled(true);
        translation.setEnabled(true);

        AtomicReference<String> immediate = new AtomicReference<>();
        AtomicReference<String> translated = new AtomicReference<>();

        boolean async = MobileChatFragment.routeOutgoingMessage("  //hello world  ", prettyChat, translation, immediate::set, translated::set);

        assertFalse(async);
        assertEquals("hello world", immediate.get());
        assertNull(translated.get());
    }

    @Test
    void doubleSlashSkipsTranslationAndStaysIntactWhenPrettyDisabled() {
        prettyChat.setEnabled(false);
        translation.setEnabled(true);

        AtomicReference<String> immediate = new AtomicReference<>();
        AtomicReference<String> translated = new AtomicReference<>();

        boolean async = MobileChatFragment.routeOutgoingMessage("//hello world", prettyChat, translation, immediate::set, translated::set);

        assertFalse(async);
        assertEquals("//hello world", immediate.get());
        assertNull(translated.get());
    }

    @Test
    void translationOnlyTranslatesWithoutPrettifying() {
        prettyChat.setEnabled(false);
        translation.setEnabled(true);

        AtomicReference<String> immediate = new AtomicReference<>();
        AtomicReference<String> translated = new AtomicReference<>();

        boolean async = MobileChatFragment.routeOutgoingMessage("hello world", prettyChat, translation, immediate::set, translated::set);

        assertTrue(async);
        assertNull(immediate.get());
        assertEquals("hola", translated.get());
    }

    @Test
    void translationAndPrettyChatTranslateFirstThenPrettify() {
        prettyChat.setEnabled(true);
        translation.setEnabled(true);

        AtomicReference<String> immediate = new AtomicReference<>();
        AtomicReference<String> translated = new AtomicReference<>();

        boolean async = MobileChatFragment.routeOutgoingMessage("hello world", prettyChat, translation, immediate::set, translated::set);

        assertTrue(async);
        assertNull(immediate.get());
        assertEquals("HOLA", translated.get());
    }

    @Test
    void prettyOutputIsClampedSafelyToMaxTextLength() {
        String longInput = String.join(" ", Collections.nCopies(40, "word"));
        prettyChat.setEnabled(true);
        prettyChat.config().setEnabledIds(Arrays.asList("rainbow", "caps"));
        translation.setEnabled(false);

        AtomicReference<String> immediate = new AtomicReference<>();
        AtomicReference<String> translated = new AtomicReference<>();

        boolean async = MobileChatFragment.routeOutgoingMessage(longInput, prettyChat, translation, immediate::set, translated::set);

        assertFalse(async);
        assertTrue(immediate.get().length() <= Vars.maxTextLength);
        if (immediate.get().contains("[")) {
            assertTrue(immediate.get().endsWith("[]"));
        }
        assertNull(translated.get());
    }

    @Test
    void translatedAndPrettifiedOutputIsClampedSafelyToMaxTextLength() {
        String longTranslated = String.join(" ", Collections.nCopies(40, "word"));
        TranslationFeature longTranslation = new TranslationFeature();
        longTranslation.getProviders().add(new FixedTranslationProvider("long", longTranslated));
        longTranslation.providerConfig.set("long");
        longTranslation.outgoingEnabledConfig.set(true);
        longTranslation.outgoingFormatConfig.set("translated_only");
        longTranslation.setEnabled(true);

        prettyChat.setEnabled(true);
        prettyChat.config().setEnabledIds(Collections.singletonList("rainbow"));

        AtomicReference<String> immediate = new AtomicReference<>();
        AtomicReference<String> translated = new AtomicReference<>();

        boolean async = MobileChatFragment.routeOutgoingMessage("hello", prettyChat, longTranslation, immediate::set, translated::set);

        assertTrue(async);
        assertNull(immediate.get());
        assertTrue(translated.get().length() <= Vars.maxTextLength);
        if (translated.get().contains("[")) {
            assertTrue(translated.get().endsWith("[]"));
        }
    }

    private static class FixedTranslationProvider implements TranslationProvider {
        private final String id;
        private final String output;

        FixedTranslationProvider(String id, String output) {
            this.id = id;
            this.output = output;
        }

        @Override
        public String getId() {
            return id;
        }

        @Override
        public String getName() {
            return id;
        }

        @Override
        public boolean isConfigured() {
            return true;
        }

        @Override
        public CompletableFuture<String> translate(String text, String targetLanguage) {
            return CompletableFuture.completedFuture(output);
        }
    }
}
