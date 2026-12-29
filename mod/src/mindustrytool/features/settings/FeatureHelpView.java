package mindustrytool.features.settings;

import static solim.UI.*;

import arc.Core;
import arc.graphics.Color;
import arc.scene.Element;
import arc.util.Log;
import arc.util.Nullable;
import arc.util.Scaling;
import java.util.List;
import mindustry.Vars;
import mindustry.graphics.Pal;
import mindustry.ui.Styles;
import mindustrytool.components.FileIcon;
import mindustrytool.components.WebStyles;
import mindustrytool.features.Feature;
import mindustrytool.features.FeatureCredit;
import mindustrytool.services.PreviewVideos;
import solim.core.Component;
import solim.core.Units;
import solim.reactive.Computed;
import solim.reactive.Readable;
import solim.reactive.Signal;

public class FeatureHelpView extends Component {

    private static final float PADDING = 16f;
    private static final float VIDEO_ASPECT = 9f / 16f;

    private final Feature feature;
    private final Signal<Boolean> videoAvailable = Signal.of(false);
    private final @Nullable String videoUrl;

    public FeatureHelpView(Feature feature) {
        this.feature = feature;
        this.videoUrl = feature.getPreviewVideoUrl();
        if (videoUrl != null) {
            PreviewVideos.exists(videoUrl)
                    .thenAccept(exists -> Core.app.post(() -> videoAvailable.set(Boolean.TRUE.equals(exists))));
        }
    }

    @Override
    protected Element build() {
        String help = feature.getHelp();
        boolean hasHelp = help != null && !help.trim().isEmpty();
        String text = hasHelp ? help : Core.bundle.get("feature.help.no-description");

        String description = feature.getDescription();
        boolean hasDescription = description != null && !description.trim().isEmpty();

        Readable<Float> viewWidth = new Computed<>(() -> Math.min(
                (Vars.mobile ? 0.8f : 0.6f) * Units.dvh.get(),
                0.9f * Units.dvw.get()));
        Readable<Float> videoWidth = viewWidth.map(w -> w - PADDING * 2f);
        Readable<Float> videoHeight = videoWidth.map(w -> w * VIDEO_ASPECT);

        return scroll()
                .props(grow(), center())
                .children(() -> {
                    column()
                            .props(growX(), center(), maxWidth(viewWidth), padding(PADDING), gap(12f))
                            .children(() -> {
                                row()
                                        .props(gap(10f))
                                        .children(() -> {
                                            image(feature.getMetadata().getIcon())
                                                    .props(scaling(Scaling.fit), size(32f), prefWidth(32f),
                                                            prefHeight(32f));

                                            text(feature.getName())
                                                    .props(style(Styles.defaultLabel), color(Color.white), left());
                                        });

                                if (hasDescription) {
                                    text(description)
                                            .props(color(Color.lightGray), fontScale(0.95f), textWrap(true), left());
                                    divider();
                                }

                                text(text)
                                        .props(color(hasHelp ? Color.white : Color.lightGray), textWrap(true), left());

                                if (videoUrl != null) {
                                    when(videoAvailable).thenDo(() -> videoPreview(videoWidth, videoHeight));
                                }

                                List<FeatureCredit> credits = feature.getMetadata().getCredits();
                                if (!credits.isEmpty()) {
                                    divider();

                                    text(Core.bundle.get("feature.help.credits"))
                                            .props(style(Styles.defaultLabel), color(Pal.accent), left());

                                    for (FeatureCredit credit : credits) {
                                        column()
                                                .props(growX(), gap(2f), left())
                                                .children(() -> {
                                                    row()
                                                            .props(growX(), gap(8f), left())
                                                            .children(() -> {
                                                                text(credit.getProject())
                                                                        .props(style(Styles.defaultLabel),
                                                                                color(Color.white), left());
                                                                text(credit.getAuthor())
                                                                        .props(color(Color.lightGray), fontScale(0.9f),
                                                                                left());
                                                                spacer();
                                                                button(() -> openCreditUrl(credit.getUrl()))
                                                                        .props(style(WebStyles.ghost()), size(32f),
                                                                                prefWidth(32f), prefHeight(32f),
                                                                                tooltip(Core.bundle.get(
                                                                                        "web-feature.button.open")))
                                                                        .children(() -> icon(FileIcon.of(
                                                                                "external-link.png"))
                                                                                .props(size(18f), prefWidth(18f),
                                                                                        prefHeight(18f),
                                                                                        color(Pal.accent)));
                                                            });

                                                    text(Core.bundle.format(credit.getDescriptionKey(),
                                                            credit.getProject(), credit.getAuthor()))
                                                            .props(color(Color.lightGray), textWrap(true), left());

                                                    text(credit.getUrl())
                                                            .props(color(Color.gray), fontScale(0.8f),
                                                                    textWrap(true), left(),
                                                                    onClick(() -> openCreditUrl(credit.getUrl())));
                                                });
                                    }
                                }
                            });
                })
                .element();
    }

    private void openCreditUrl(String url) {
        try {
            if (!Core.app.openURI(url)) {
                copyCreditUrlToClipboard(url);
            }
        } catch (Exception e) {
            Log.err("Failed to open credit URL: " + url, e);
            copyCreditUrlToClipboard(url);
        }
    }

    private void copyCreditUrlToClipboard(String url) {
        Core.app.setClipboardText(url);
        Vars.ui.showInfoFade(Core.bundle.get("feature.toast.copied"));
    }

    private void videoPreview(Readable<Float> width, Readable<Float> height) {
        divider();

        video(videoUrl)
                .props(
                        growX(),
                        maxWidth(width),
                        prefHeight(height),
                        imageRounded(unit(4)),
                        controls(true),
                        autoplay(true),
                        loop(false));
    }
}
