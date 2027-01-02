package mindustrytool.features.bulkimport;

import arc.struct.Seq;

public final class BulkImportResult {
    public static final int MAX_RECORDED_FAILURES = 500;

    public final int imported;
    public final int skippedDuplicates;
    public final int failedCount;
    public final int totalFound;
    public final boolean cancelled;
    public final Seq<ImportFailure> failures;

    public BulkImportResult(
            int imported,
            int skippedDuplicates,
            int failedCount,
            int totalFound,
            boolean cancelled,
            Seq<ImportFailure> failures) {
        this.imported = imported;
        this.skippedDuplicates = skippedDuplicates;
        this.failedCount = failedCount;
        this.totalFound = totalFound;
        this.cancelled = cancelled;
        this.failures = failures;
    }

    public boolean hasFailures() {
        return failedCount > 0;
    }

    public boolean hasTruncatedFailures() {
        return failedCount > failures.size;
    }

    public static final class ImportFailure {
        public final String path;
        public final String reason;

        public ImportFailure(String path, String reason) {
            this.path = path;
            this.reason = reason;
        }
    }
}
