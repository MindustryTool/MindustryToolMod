package mindustrytool.features.bulkimport;

import arc.util.Nullable;
import solim.overlay.SolimDialog;

public class BulkImportDialog extends SolimDialog {
    private static @Nullable BulkImportDialog schematicsDialog;
    private static @Nullable BulkImportDialog mapsDialog;

    private @Nullable BulkImportView view;

    public BulkImportDialog(BulkImportMode mode) {
        super(mode.title());

        name(mode == BulkImportMode.SCHEMATICS ? "bulkImportSchematicsDialog" : "bulkImportMapsDialog");
        addCloseButton();
        closeOnBack();
        maxWidth(500f);

        children(() -> {
            view = new BulkImportView(mode);
        });
    }

    public static void showSchematics() {
        if (schematicsDialog == null) {
            schematicsDialog = new BulkImportDialog(BulkImportMode.SCHEMATICS);
        }
        schematicsDialog.show();
    }

    public static void showMaps() {
        if (mapsDialog == null) {
            mapsDialog = new BulkImportDialog(BulkImportMode.MAPS);
        }
        mapsDialog.show();
    }

    @Override
    protected void onDispose() {
        if (view != null) {
            view.cancelImport();
        }
    }
}
