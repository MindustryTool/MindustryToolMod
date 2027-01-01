package mindustrytool.features.bulkimport;

import static solim.UI.*;

import arc.Core;
import arc.files.Fi;
import arc.func.Cons;
import arc.graphics.Color;
import arc.scene.Element;
import arc.struct.Seq;
import java.util.Arrays;
import java.util.Comparator;
import mindustry.Vars;
import mindustry.gen.Icon;
import mindustry.graphics.Pal;
import mindustry.ui.dialogs.FileChooserDialog;
import mindustrytool.components.FileIcon;
import mindustrytool.components.WebStyles;
import solim.core.Component;
import solim.overlay.SolimDialog;
import solim.reactive.Computed;
import solim.reactive.Signal;

public class FolderChooserDialog extends SolimDialog {
    private static final Comparator<Fi> DIR_ORDER = (a, b) -> String.CASE_INSENSITIVE_ORDER.compare(a.name(), b.name());

    private final Signal<Fi> currentDir;
    private final Signal<String> pathText;
    private final Signal<Seq<Fi>> subdirectories = Signal.of(new Seq<>());
    private final Signal<Boolean> unreadable = Signal.of(false);
    private final Cons<Fi> onSelected;

    public FolderChooserDialog(String title, Cons<Fi> onSelected) {
        super(title);
        this.onSelected = onSelected;

        Fi initial = resolveInitialDirectory();
        this.currentDir = Signal.of(initial);
        this.pathText = Signal.of(displayPath(initial));

        name("folderChooserDialog");
        addCloseButton();
        closeOnBack();
        maxWidth(500f);

        refreshDirectory(initial);

        children(() -> new FolderChooserView(this));
    }

    private static Fi resolveInitialDirectory() {
        try {
            Fi last = FileChooserDialog.getLastDirectory();
            if (last != null && last.exists() && last.isDirectory()) {
                return last;
            }
        } catch (Exception ignored) {
        }
        try {
            if (Core.files != null) {
                Fi home = Core.files.absolute(Core.files.getExternalStoragePath());
                if (home.exists() && home.isDirectory()) {
                    return home;
                }
            }
        } catch (Exception ignored) {
        }
        return Vars.dataDirectory;
    }

    private void refreshDirectory(Fi dir) {
        currentDir.set(dir);
        pathText.set(displayPath(dir));
        Seq<Fi> folders = new Seq<>();
        boolean readError = false;
        try {
            Fi[] list = dir.list();
            if (list == null) {
                readError = true;
            } else {
                Arrays.sort(list, DIR_ORDER);
                for (Fi entry : list) {
                    if (entry != null && entry.isDirectory()) {
                        folders.add(entry);
                    }
                }
            }
        } catch (Exception e) {
            readError = true;
        }
        unreadable.set(readError);
        subdirectories.set(folders);
    }

    private static String displayPath(Fi dir) {
        try {
            return dir.absolutePath();
        } catch (Exception e) {
            return dir.path();
        }
    }

    private void navigateUp() {
        Fi dir = currentDir.peek();
        if (dir == null) {
            return;
        }
        Fi parent = dir.parent();
        if (parent != null && parent.exists() && parent.isDirectory()) {
            refreshDirectory(parent);
        }
    }

    private void navigateHome() {
        refreshDirectory(resolveInitialDirectory());
    }

    private void navigateToTypedPath() {
        String typed = pathText.peek();
        if (typed == null || typed.trim().isEmpty() || Core.files == null) {
            return;
        }
        Fi target = Core.files.absolute(typed.trim());
        if (target.exists() && target.isDirectory()) {
            refreshDirectory(target);
        } else {
            Vars.ui.showInfoFade(Core.bundle.get("bulk-import.folder.invalid-path"));
        }
    }

    private void selectCurrent() {
        Fi dir = currentDir.peek();
        if (dir == null || !dir.exists() || !dir.isDirectory()) {
            return;
        }
        try {
            FileChooserDialog.setLastDirectory(dir);
        } catch (Exception ignored) {
        }
        hide();
        onSelected.get(dir);
    }

    private static final class FolderChooserView extends Component {
        private final FolderChooserDialog dialog;

        FolderChooserView(FolderChooserDialog dialog) {
            this.dialog = dialog;
        }

        @Override
        protected Element build() {
            Computed<Boolean> isEmpty = dialog.subdirectories.map(seq -> seq == null || seq.isEmpty());
            Computed<Boolean> showEmpty = Signal.computed(
                    () -> !Boolean.TRUE.equals(dialog.unreadable.get()) && Boolean.TRUE.equals(isEmpty.get()));

            return column().props(grow(), top(), center(), padding(unit(2)), gap(unit(2))).children(() -> {
                row().props(growX(), gap(unit(1.5f)), center()).children(() -> {
                    button(dialog::navigateUp)
                            .props(style(WebStyles.secondary()), size(unit(11)), prefWidth(unit(11)), prefHeight(unit(11)), tooltip(Core.bundle.get("bulk-import.folder.up")))
                            .children(() -> icon(Icon.upOpen).props(size(unit(6)), prefWidth(unit(6)), prefHeight(unit(6))));

                    button(dialog::navigateHome)
                            .props(style(WebStyles.secondary()), size(unit(11)), prefWidth(unit(11)), prefHeight(unit(11)), tooltip(Core.bundle.get("bulk-import.folder.home")))
                            .children(() -> icon(Icon.home).props(size(unit(6)), prefWidth(unit(6)), prefHeight(unit(6))));

                    row().props(growX(), height(unit(11)), prefHeight(unit(11)), rounded(unit(2)), paddingLeft(unit(2)), paddingRight(unit(2)), border(1f, WebStyles.Colors.BORDER_INPUT), center()).children(() -> {
                        textField(dialog.pathText)
                                .props(growX(), style(WebStyles.clearInput()));
                    });

                    button(dialog::navigateToTypedPath)
                            .props(style(WebStyles.secondary()), size(unit(11)), prefWidth(unit(11)), prefHeight(unit(11)), tooltip(Core.bundle.get("bulk-import.folder.go")))
                            .children(() -> icon(FileIcon.of("chevron-right.png", Icon.right)).props(size(unit(6)), prefWidth(unit(6)), prefHeight(unit(6))));
                });

                card().props(growX(), height(unit(75)), prefHeight(unit(75)), padding(unit(2)), rounded(unit(2), WebStyles.Colors.SECTION_BG), border(1f, WebStyles.Colors.SECTION_BORDER)).children(() -> {
                    scroll().props(grow(), scrollX(false)).children(() -> {
                        column().props(growX(), top(), left(), gap(unit(1.5f))).children(() -> {
                            text(Core.bundle.get("bulk-import.folder.unreadable"))
                                    .props(visible(dialog.unreadable), color(Pal.remove), textWrap(true), growX(), left());

                            text(Core.bundle.get("bulk-import.folder.empty"))
                                    .props(visible(showEmpty), color(WebStyles.Colors.GHOST_FG), textWrap(true), growX(), left());

                            reactiveGrid(dialog.subdirectories)
                                    .columns(1)
                                    .key(Fi::path)
                                    .props(growX(), gap(unit(1)))
                                    .items(dir -> button(() -> dialog.refreshDirectory(dir))
                                            .props(style(WebStyles.ghost()), growX(), height(unit(10)), prefHeight(unit(10)), left(), paddingLeft(unit(2)), paddingRight(unit(2)), gap(unit(2)))
                                            .children(() -> {
                                                icon(Icon.folder).props(size(unit(5)), prefWidth(unit(5)), prefHeight(unit(5)), color(Pal.accent));
                                                text(dir.name()).props(color(Color.white), growX(), left(), ellipsis(true));
                                            }));
                        });
                    });
                });

                row().props(growX(), gap(unit(2))).children(() -> {
                    button(dialog::hide)
                            .props(style(WebStyles.outline()), growX(), height(unit(11)), prefHeight(unit(11)))
                            .children(() -> text(Core.bundle.get("bulk-import.folder.cancel")));

                    button(dialog::selectCurrent)
                            .props(style(WebStyles.primary()), growX(), height(unit(11)), prefHeight(unit(11)), gap(unit(2)))
                            .children(() -> {
                                icon(Icon.folderOpen).props(size(unit(5)), prefWidth(unit(5)), prefHeight(unit(5)));
                                text(Core.bundle.get("bulk-import.folder.select"));
                            });
                });
            }).element();
        }
    }
}
