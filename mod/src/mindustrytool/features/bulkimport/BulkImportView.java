package mindustrytool.features.bulkimport;

import static solim.UI.*;

import arc.Core;
import arc.graphics.Color;
import arc.scene.Element;
import arc.struct.Seq;
import arc.util.Nullable;
import mindustry.gen.Icon;
import mindustry.graphics.Pal;
import mindustry.ui.FileChooser;
import mindustrytool.components.SettingCard;
import mindustrytool.components.SettingScaffold;
import mindustrytool.components.WebStyles;
import mindustrytool.features.bulkimport.BulkImporter.ImportHandle;
import mindustrytool.features.bulkimport.BulkImporter.ProgressSnapshot;
import mindustrytool.features.bulkimport.BulkImportResult.ImportFailure;
import solim.core.Component;
import solim.core.Units;
import solim.reactive.Computed;
import solim.reactive.Signal;

public class BulkImportView extends Component {
    private final BulkImportMode mode;
    private final Signal<Boolean> skipDuplicates = Signal.of(true);
    private final Signal<Boolean> folderNamesAsTags = Signal.of(false);
    private final Signal<Boolean> running = Signal.of(false);
    private final Signal<Boolean> scanning = Signal.of(false);
    private final Signal<Integer> processed = Signal.of(0);
    private final Signal<Integer> total = Signal.of(0);
    private final Signal<String> currentPath = Signal.of("");
    private final Signal<BulkImportResult> lastResult = Signal.of((BulkImportResult) null);
    private final Signal<Seq<ImportFailure>> failureItems = Signal.of(new Seq<>());

    private @Nullable ImportHandle activeHandle;

    public BulkImportView(BulkImportMode mode) {
        this.mode = mode;
    }

    @Override
    protected Element build() {
        Computed<Boolean> hasResult = lastResult.map(r -> r != null);
        Computed<Boolean> hasFailures = lastResult.map(r -> r != null && r.hasFailures());
        Computed<Boolean> hasTruncatedFailures = lastResult.map(r -> r != null && r.hasTruncatedFailures());
        Computed<Boolean> foundNothing = lastResult.map(r -> r != null && r.totalFound == 0 && !r.hasFailures());
        Computed<Float> progressFraction = Signal.computed(() -> {
            int t = total.get();
            int p = processed.get();
            return t > 0 ? Math.max(0f, Math.min(1f, (float) p / t)) : 0f;
        });
        Computed<Float> trackWidth = Units.dvw.map(w -> Math.max(120f, Math.min(500f, w) - unit(14)));
        Computed<Float> fillWidth = Signal.computed(() -> trackWidth.get() * progressFraction.get());

        Computed<String> progressText = Signal.computed(() -> {
            if (Boolean.TRUE.equals(scanning.get())) {
                return Core.bundle.get("bulk-import.status.scanning");
            }
            return Core.bundle.format("bulk-import.status.progress", processed.get(), total.get());
        });

        Computed<String> summaryTitle = lastResult.map(r -> r != null && r.cancelled
                ? Core.bundle.get("bulk-import.summary.cancelled")
                : Core.bundle.get("bulk-import.summary.completed"));
        Computed<String> importedText = lastResult.map(r -> Core.bundle.format(
                "bulk-import.summary.imported", r != null ? r.imported : 0));
        Computed<String> skippedText = lastResult.map(r -> Core.bundle.format(
                "bulk-import.summary.skipped", r != null ? r.skippedDuplicates : 0));
        Computed<String> failedText = lastResult.map(r -> Core.bundle.format(
                "bulk-import.summary.failed", r != null ? r.failedCount : 0));
        Computed<String> truncatedText = lastResult.map(r -> r != null
                ? Core.bundle.format("bulk-import.summary.truncated", r.failures.size, r.failedCount)
                : "");

        return SettingScaffold.build(() -> {
            SettingCard.header(mode.icon(), mode.title(), mode.badge(), mode.description());

            when(running).props(growX()).thenDo(() -> {
                SettingCard.section(Icon.refresh, Core.bundle.get("bulk-import.section.progress"), () -> {
                    text(progressText).props(color(Color.white), growX(), left());

                    text(currentPath)
                            .props(color(WebStyles.Colors.GHOST_FG), growX(), left(), ellipsis(true));

                    row().props(width(trackWidth), prefWidth(trackWidth), height(unit(2.5f)), prefHeight(unit(2.5f)), left(), rounded(unit(1), WebStyles.Colors.SECONDARY)).children(() -> {
                        row().props(width(fillWidth), prefWidth(fillWidth), height(unit(2.5f)), prefHeight(unit(2.5f)), rounded(unit(1), WebStyles.Colors.PRIMARY));
                    });

                    button(this::cancelImport)
                            .props(style(WebStyles.danger()), growX(), height(unit(11)), prefHeight(unit(11)), gap(unit(2)))
                            .children(() -> {
                                icon(Icon.cancel).props(size(unit(6)), prefWidth(unit(6)), prefHeight(unit(6)));
                                text(Core.bundle.get("bulk-import.button.cancel"));
                            });
                });
            }).elseDo(() -> {
                column().props(growX(), gap(unit(3))).children(() -> {
                    optionsCard();
                    sourcesCard();
                });
            });

            when(hasResult).props(growX()).thenDo(() -> {
                SettingCard.card().children(() -> {
                    row().props(growX(), gap(unit(2)), center()).children(() -> {
                        icon(Icon.infoCircle).props(size(unit(5)), prefWidth(unit(5)), prefHeight(unit(5)), color(Pal.accent));
                        text(summaryTitle).props(color(Pal.accent), growX(), left());
                    });

                    when(foundNothing).props(growX()).thenDo(() -> {
                        text(mode.emptyMessage())
                                .props(color(WebStyles.Colors.GHOST_FG), growX(), left(), textWrap(true));
                    });

                    column().props(growX(), gap(unit(1)), left()).children(() -> {
                        text(importedText).props(color(Pal.heal), growX(), left());
                        text(skippedText).props(color(WebStyles.Colors.GHOST_FG), growX(), left());
                        text(failedText).props(color(Pal.remove), growX(), left());
                    });

                    when(hasFailures).props(growX()).thenDo(() -> {
                        column().props(growX(), gap(unit(1.5f))).children(() -> {
                            divider().props(color(WebStyles.Colors.SECTION_BORDER));
                            text(Core.bundle.get("bulk-import.summary.errors-title"))
                                    .props(color(Pal.remove), growX(), left());

                            card().props(growX(), maxHeight(unit(60)), padding(unit(1.5f)), rounded(unit(2), WebStyles.Colors.SECONDARY_BG), border(1f, WebStyles.Colors.SECTION_BORDER)).children(() -> {
                                scroll().props(growX(), maxHeight(unit(56)), scrollX(false)).children(() -> {
                                    reactiveGrid(failureItems)
                                            .columns(1)
                                            .key(f -> f.path + "|" + f.reason + "|" + System.identityHashCode(f))
                                            .props(growX(), paddingRight(unit(2)), gap(unit(1.5f)))
                                            .items(failure -> column().props(growX(), gap(unit(0.5f)), left()).children(() -> {
                                                text(failure.path)
                                                        .props(color(Color.white), growX(), left(), textWrap(true));
                                                text(failure.reason)
                                                        .props(color(WebStyles.Colors.GHOST_FG), fontScale(0.9f), growX(), left(), textWrap(true));
                                            }));
                                });
                            });

                            when(hasTruncatedFailures).props(growX()).thenDo(() -> {
                                text(truncatedText)
                                        .props(color(WebStyles.Colors.GHOST_FG), fontScale(0.9f), growX(), left(), textWrap(true));
                            });
                        });
                    });
                });
            });
        });
    }

    private Component optionsCard() {
        return SettingCard.section(Icon.settings, Core.bundle.get("bulk-import.section.options"), () -> {
            row().props(growX(), gap(unit(2)), center()).children(() -> {
                column().props(growX(), gap(unit(1)), left()).children(() -> {
                    text(Core.bundle.get("bulk-import.option.skip-duplicates"))
                            .props(color(Color.white), left());
                    text(Core.bundle.get("bulk-import.option.skip-duplicates.description"))
                            .props(color(WebStyles.Colors.GHOST_FG), left(), textWrap(true), growX());
                });
                spacer();
                switchToggle(skipDuplicates);
            });

            if (mode == BulkImportMode.SCHEMATICS) {
                divider().props(color(WebStyles.Colors.SECTION_BORDER));

                row().props(growX(), gap(unit(2)), center()).children(() -> {
                    column().props(growX(), gap(unit(1)), left()).children(() -> {
                        text(Core.bundle.get("bulk-import.option.folder-tags"))
                                .props(color(Color.white), left());
                        text(Core.bundle.get("bulk-import.option.folder-tags.description"))
                                .props(color(WebStyles.Colors.GHOST_FG), left(), textWrap(true), growX());
                    });
                    spacer();
                    switchToggle(folderNamesAsTags);
                });
            }
        });
    }

    private Component sourcesCard() {
        return SettingCard.section(Icon.upload, Core.bundle.get("bulk-import.section.source"), () -> {
            button(this::pickFolder)
                    .props(style(WebStyles.primary()), growX(), height(unit(11)), prefHeight(unit(11)), gap(unit(2)))
                    .children(() -> {
                        icon(Icon.folderOpen).props(size(unit(6)), prefWidth(unit(6)), prefHeight(unit(6)));
                        text(Core.bundle.get("bulk-import.button.folder"));
                    });

            button(this::pickZipOrFiles)
                    .props(style(WebStyles.secondary()), growX(), height(unit(11)), prefHeight(unit(11)), gap(unit(2)))
                    .children(() -> {
                        icon(Icon.fileArchive).props(size(unit(6)), prefWidth(unit(6)), prefHeight(unit(6)));
                        text(Core.bundle.get("bulk-import.button.zip-or-files"));
                    });
        });
    }

    private void pickFolder() {
        new FolderChooserDialog(
                Core.bundle.get("bulk-import.folder.title"),
                folder -> {
                    if (folder != null) {
                        beginImport(BulkImporter.startFolderImport(
                                mode,
                                folder,
                                currentOptions(),
                                this::onProgress,
                                this::onComplete));
                    }
                }).show();
    }

    private void pickZipOrFiles() {
        FileChooser.open("zip", mode.extension())
                .title(mode.pickerTitle())
                .submitMulti(files -> {
                    if (files != null && files.length > 0) {
                        beginImport(BulkImporter.startFilesImport(
                                mode,
                                files,
                                currentOptions(),
                                this::onProgress,
                                this::onComplete));
                    }
                });
    }

    private BulkImportOptions currentOptions() {
        boolean skip = Boolean.TRUE.equals(skipDuplicates.peek());
        boolean tags = mode == BulkImportMode.SCHEMATICS && Boolean.TRUE.equals(folderNamesAsTags.peek());
        return new BulkImportOptions(skip, tags);
    }

    private void beginImport(ImportHandle handle) {
        activeHandle = handle;
        lastResult.set(null);
        failureItems.set(new Seq<>());
        scanning.set(true);
        processed.set(0);
        total.set(0);
        currentPath.set("");
        running.set(true);
    }

    private void onProgress(ProgressSnapshot snapshot) {
        if (isDisposed()) {
            return;
        }
        scanning.set(snapshot.scanning);
        processed.set(snapshot.processed);
        total.set(snapshot.total);
        currentPath.set(snapshot.currentPath);
    }

    private void onComplete(BulkImportResult result) {
        activeHandle = null;
        if (isDisposed()) {
            return;
        }
        running.set(false);
        scanning.set(false);
        lastResult.set(result);
        failureItems.set(result.failures);
    }

    public void cancelImport() {
        ImportHandle handle = activeHandle;
        if (handle != null) {
            handle.cancel();
        }
    }

    @Override
    protected void onDispose() {
        cancelImport();
    }
}
