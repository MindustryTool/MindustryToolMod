package mindustrytool.features.bulkimport;

public final class BulkImportOptions {
    public final boolean skipDuplicates;
    public final boolean folderNamesAsTags;

    public BulkImportOptions(boolean skipDuplicates, boolean folderNamesAsTags) {
        this.skipDuplicates = skipDuplicates;
        this.folderNamesAsTags = folderNamesAsTags;
    }
}
