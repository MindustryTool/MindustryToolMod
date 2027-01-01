package mindustrytool.features.bulkimport;

import arc.Core;
import arc.files.Fi;
import arc.func.Boolp;
import arc.func.Cons;
import arc.math.geom.Point2;
import arc.struct.ObjectSet;
import arc.struct.Seq;
import arc.util.Nullable;
import arc.util.Threads;
import java.io.ByteArrayInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import mindustry.Vars;
import mindustry.ctype.MappableContent;
import mindustry.game.Schematic;
import mindustry.game.Schematic.Stile;
import mindustry.game.Schematics;
import mindustry.io.MapIO;
import mindustry.maps.Map;
import mindustrytool.features.bulkimport.BulkImportResult.ImportFailure;
import mindustrytool.features.bulkimport.BulkImportSource.ImportEntry;

public final class BulkImporter {
    private static final int SCHEMATIC_BATCH_SIZE = 20;
    private static final long PROGRESS_THROTTLE_MS = 50L;
    private static final Comparator<Stile> TILE_ORDER = (a, b) -> {
        int cy = Integer.compare(a.y, b.y);
        if (cy != 0) {
            return cy;
        }
        int cx = Integer.compare(a.x, b.x);
        if (cx != 0) {
            return cx;
        }
        String na = a.block != null ? a.block.name : "";
        String nb = b.block != null ? b.block.name : "";
        int cn = na.compareTo(nb);
        if (cn != 0) {
            return cn;
        }
        return Integer.compare(a.rotation, b.rotation);
    };

    private BulkImporter() {
    }

    public static ImportHandle startFolderImport(
            BulkImportMode mode,
            Fi folder,
            BulkImportOptions options,
            Cons<ProgressSnapshot> onProgress,
            Cons<BulkImportResult> onComplete) {
        return start(mode, folder, null, options, onProgress, onComplete);
    }

    public static ImportHandle startFilesImport(
            BulkImportMode mode,
            Fi[] files,
            BulkImportOptions options,
            Cons<ProgressSnapshot> onProgress,
            Cons<BulkImportResult> onComplete) {
        return start(mode, null, files, options, onProgress, onComplete);
    }

    private static ImportHandle start(
            BulkImportMode mode,
            @Nullable Fi folder,
            @Nullable Fi[] files,
            BulkImportOptions options,
            Cons<ProgressSnapshot> onProgress,
            Cons<BulkImportResult> onComplete) {
        AtomicBoolean cancelled = new AtomicBoolean(false);
        Set<String> seenFingerprints = options.skipDuplicates ? snapshotExistingFingerprints(mode) : new HashSet<>();
        ImportHandle handle = new ImportHandle(cancelled);

        Threads.daemon("bulk-import", () -> {
            RunState state = new RunState(mode, options, seenFingerprints, cancelled, onProgress);
            try {
                if (folder != null) {
                    runFolder(folder, state);
                } else if (files != null && files.length > 0) {
                    runFiles(files, state);
                }
                state.flushSchematics();
            } catch (Exception e) {
                state.recordFailure(folder != null ? folder.name() : mode.title(), BulkImportSource.messageOf(e));
            }
            BulkImportResult result = state.toResult();
            Core.app.post(() -> onComplete.get(result));
        });

        return handle;
    }

    private static Set<String> snapshotExistingFingerprints(BulkImportMode mode) {
        Set<String> fingerprints = new HashSet<>();
        if (mode == BulkImportMode.SCHEMATICS && Vars.schematics != null) {
            Seq<Schematic> existing = Vars.schematics.all();
            if (existing != null) {
                for (Schematic schematic : existing) {
                    if (schematic != null) {
                        fingerprints.add(schematicFingerprint(schematic));
                    }
                }
            }
        } else if (mode == BulkImportMode.MAPS && Vars.maps != null) {
            Seq<Map> existing = Vars.maps.customMaps();
            if (existing != null) {
                for (Map map : existing) {
                    if (map != null) {
                        long size = map.file != null ? map.file.length() : -1L;
                        fingerprints.add(mapFingerprint(map, size));
                    }
                }
            }
        }
        return fingerprints;
    }

    private static void runFolder(Fi folder, RunState state) {
        state.reportScanning();
        Seq<ImportEntry> entries = BulkImportSource.collectFromFolder(folder, state.mode.extension(), state.isCancelled);
        state.total = entries.size;
        state.reportProgress(true, "");
        for (ImportEntry entry : entries) {
            if (state.isCancelled.get()) {
                break;
            }
            state.processFile(entry.relativePath, entry.file);
        }
    }

    private static void runFiles(Fi[] files, RunState state) {
        state.reportScanning();
        Seq<Fi> zips = new Seq<>();
        Seq<Fi> directFiles = new Seq<>();
        String ext = state.mode.extension();
        int total = 0;

        for (Fi file : files) {
            if (state.isCancelled.get()) {
                break;
            }
            if (file == null) {
                continue;
            }
            if (BulkImportSource.isZipFile(file)) {
                zips.add(file);
                try {
                    total += BulkImportSource.countZipEntries(file, ext, state.isCancelled);
                } catch (Exception e) {
                    state.recordFailure(file.name(), BulkImportSource.messageOf(e));
                }
            } else if (BulkImportSource.matchesExtension(file.name(), ext)) {
                directFiles.add(file);
                total++;
            }
        }

        state.total = total;
        state.reportProgress(true, "");

        for (Fi file : directFiles) {
            if (state.isCancelled.get()) {
                break;
            }
            state.processFile(file.name(), file);
        }

        for (Fi zip : zips) {
            if (state.isCancelled.get()) {
                break;
            }
            try {
                BulkImportSource.forEachZipEntry(
                        zip,
                        ext,
                        state.isCancelled,
                        (entryPath, bytes) -> state.processBytes(entryPath, bytes),
                        (entryPath, reason) -> {
                            state.processed++;
                            state.recordFailure(entryPath, reason);
                            state.reportProgress(false, entryPath);
                        });
            } catch (Exception e) {
                state.recordFailure(zip.name(), BulkImportSource.messageOf(e));
            }
        }
    }

    public static void appendTags(Schematic schematic, Seq<String> tags) {
        if (tags == null || tags.isEmpty()) {
            return;
        }
        if (schematic.labels == null) {
            schematic.labels = new Seq<>();
        }
        ObjectSet<String> existing = new ObjectSet<>();
        for (String label : schematic.labels) {
            if (label != null) {
                existing.add(label.trim().toLowerCase(Locale.ROOT));
            }
        }
        for (String tag : tags) {
            if (tag == null) {
                continue;
            }
            String clean = tag.trim();
            if (clean.isEmpty()) {
                continue;
            }
            if (existing.add(clean.toLowerCase(Locale.ROOT))) {
                schematic.labels.add(clean);
            }
        }
    }

    public static String schematicFingerprint(Schematic schematic) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (DataOutputStream out = new DataOutputStream(new DigestOutputStream(NullOutputStream.INSTANCE, digest))) {
                String name = schematic.name();
                out.writeUTF(name != null ? name : "");
                out.writeInt(schematic.width);
                out.writeInt(schematic.height);
                Seq<Stile> tiles = schematic.tiles != null ? new Seq<>(schematic.tiles) : new Seq<>();
                tiles.sort(TILE_ORDER);
                out.writeInt(tiles.size);
                for (Stile tile : tiles) {
                    out.writeUTF(tile.block != null ? tile.block.name : "");
                    out.writeShort(tile.x);
                    out.writeShort(tile.y);
                    out.writeByte(tile.rotation);
                    writeConfig(out, tile.config);
                }
            }
            return toHex(digest.digest());
        } catch (IOException | NoSuchAlgorithmException e) {
            String name = schematic.name();
            int size = schematic.tiles != null ? schematic.tiles.size : 0;
            return (name != null ? name : "") + "|" + schematic.width + "x" + schematic.height + "|" + size;
        }
    }

    private static void writeConfig(DataOutputStream out, @Nullable Object config) throws IOException {
        if (config == null) {
            out.writeByte(0);
        } else if (config instanceof byte[]) {
            byte[] bytes = (byte[]) config;
            out.writeByte(1);
            out.writeInt(bytes.length);
            out.write(bytes);
        } else if (config instanceof int[]) {
            int[] values = (int[]) config;
            out.writeByte(2);
            out.writeInt(values.length);
            for (int value : values) {
                out.writeInt(value);
            }
        } else if (config instanceof Point2) {
            Point2 point = (Point2) config;
            out.writeByte(3);
            out.writeInt(point.x);
            out.writeInt(point.y);
        } else if (config instanceof Point2[]) {
            Point2[] points = (Point2[]) config;
            out.writeByte(4);
            out.writeInt(points.length);
            for (Point2 point : points) {
                if (point == null) {
                    out.writeBoolean(false);
                } else {
                    out.writeBoolean(true);
                    out.writeInt(point.x);
                    out.writeInt(point.y);
                }
            }
        } else if (config instanceof Object[]) {
            Object[] items = (Object[]) config;
            out.writeByte(5);
            out.writeInt(items.length);
            for (Object item : items) {
                writeConfig(out, item);
            }
        } else if (config instanceof MappableContent) {
            MappableContent content = (MappableContent) config;
            out.writeByte(6);
            out.writeUTF(content.getClass().getName());
            out.writeUTF(content.name != null ? content.name : "");
        } else {
            out.writeByte(7);
            out.writeUTF(config.getClass().getName());
            out.writeUTF(String.valueOf(config));
        }
    }

    public static String mapFingerprint(Map map, long fileSize) {
        String name = map.name();
        return (name != null ? name : "") + "\0" + map.width + "x" + map.height + "\0" + fileSize;
    }

    private static String toHex(byte[] bytes) {
        char[] hex = new char[bytes.length * 2];
        char[] digits = "0123456789abcdef".toCharArray();
        for (int i = 0; i < bytes.length; i++) {
            int value = bytes[i] & 0xFF;
            hex[i * 2] = digits[value >>> 4];
            hex[i * 2 + 1] = digits[value & 0x0F];
        }
        return new String(hex);
    }

    private static final class NullOutputStream extends OutputStream {
        static final NullOutputStream INSTANCE = new NullOutputStream();

        @Override
        public void write(int b) {
        }

        @Override
        public void write(byte[] b, int off, int len) {
        }
    }

    private static final class PendingSchematic {
        final String path;
        final Schematic schematic;

        PendingSchematic(String path, Schematic schematic) {
            this.path = path;
            this.schematic = schematic;
        }
    }

    private static final class RunState {
        final BulkImportMode mode;
        final BulkImportOptions options;
        final Set<String> seenFingerprints;
        final AtomicBoolean cancelled;
        final Boolp isCancelled;
        final Cons<ProgressSnapshot> onProgress;
        final Seq<ImportFailure> failures = new Seq<>();
        final Seq<PendingSchematic> schematicBatch = new Seq<>();

        int imported = 0;
        int skippedDuplicates = 0;
        int failedCount = 0;
        int processed = 0;
        int total = 0;
        long lastReportMs = 0L;

        RunState(
                BulkImportMode mode,
                BulkImportOptions options,
                Set<String> seenFingerprints,
                AtomicBoolean cancelled,
                Cons<ProgressSnapshot> onProgress) {
            this.mode = mode;
            this.options = options;
            this.seenFingerprints = seenFingerprints;
            this.cancelled = cancelled;
            this.isCancelled = cancelled::get;
            this.onProgress = onProgress;
        }

        void processFile(String relativePath, Fi file) {
            try {
                byte[] bytes = BulkImportSource.readFileBytes(file);
                processBytes(relativePath, bytes);
            } catch (Exception e) {
                processed++;
                recordFailure(relativePath, BulkImportSource.messageOf(e));
                reportProgress(false, relativePath);
            }
        }

        void processBytes(String relativePath, byte[] bytes) {
            processed++;
            if (mode == BulkImportMode.SCHEMATICS) {
                processSchematic(relativePath, bytes);
            } else {
                processMap(relativePath, bytes);
            }
            reportProgress(false, relativePath);
        }

        private void processSchematic(String relativePath, byte[] bytes) {
            try {
                Schematic schematic = Schematics.read(new ByteArrayInputStream(bytes));
                if (options.skipDuplicates) {
                    String fp = schematicFingerprint(schematic);
                    if (!seenFingerprints.add(fp)) {
                        skippedDuplicates++;
                        return;
                    }
                }
                schematic.removeSteamID();
                if (options.folderNamesAsTags) {
                    appendTags(schematic, BulkImportSource.extractSubfolderTags(relativePath));
                }
                schematicBatch.add(new PendingSchematic(relativePath, schematic));
                if (schematicBatch.size >= SCHEMATIC_BATCH_SIZE) {
                    flushSchematics();
                }
            } catch (Exception e) {
                recordFailure(relativePath, BulkImportSource.messageOf(e));
            }
        }

        void flushSchematics() {
            if (schematicBatch.isEmpty()) {
                return;
            }
            Seq<PendingSchematic> batch = new Seq<>(schematicBatch);
            schematicBatch.clear();
            runOnMainThread(() -> {
                for (PendingSchematic pending : batch) {
                    if (cancelled.get()) {
                        return;
                    }
                    try {
                        Vars.schematics.add(pending.schematic);
                        imported++;
                    } catch (Exception e) {
                        recordFailure(pending.path, BulkImportSource.messageOf(e));
                    }
                }
            });
        }

        private void processMap(String relativePath, byte[] bytes) {
            Fi tempDir = null;
            Fi tempFi = null;
            try {
                tempDir = createTempDirectory();
                String safeName = sanitizeTempFileName(BulkImportSource.fileNameOf(relativePath));
                tempFi = tempDir.child(safeName);
                tempFi.writeBytes(bytes);

                Map preview = MapIO.createMap(tempFi, true);
                if (options.skipDuplicates) {
                    String fp = mapFingerprint(preview, bytes.length);
                    if (!seenFingerprints.add(fp)) {
                        skippedDuplicates++;
                        return;
                    }
                }

                Fi finalTempFi = tempFi;
                runOnMainThread(() -> {
                    if (cancelled.get()) {
                        return;
                    }
                    Set<String> existingNames = snapshotCustomMapNames();
                    try {
                        Vars.maps.importMap(finalTempFi);
                        imported++;
                    } catch (Exception e) {
                        cleanupNewCustomMapFiles(existingNames);
                        recordFailure(relativePath, BulkImportSource.messageOf(e));
                    }
                });
            } catch (Exception e) {
                recordFailure(relativePath, BulkImportSource.messageOf(e));
            } finally {
                deleteTemp(tempFi, tempDir);
            }
        }

        private static Fi createTempDirectory() throws IOException {
            String dirName = "mt-map-import-" + UUID.randomUUID().toString();
            Fi base = Vars.tmpDirectory != null
                    ? Vars.tmpDirectory
                    : new Fi(new File(System.getProperty("java.io.tmpdir", ".")));
            Fi dir = base.child(dirName);
            dir.mkdirs();
            if (!dir.exists() || !dir.isDirectory()) {
                throw new IOException("Could not create temporary directory");
            }
            return dir;
        }

        private static String sanitizeTempFileName(String name) {
            String cleaned = name.replaceAll("[\\\\/:*?\"<>|]+", "_").trim();
            return cleaned.isEmpty() ? "map.msav" : cleaned;
        }

        private static Set<String> snapshotCustomMapNames() {
            Set<String> names = new HashSet<>();
            if (Vars.customMapDirectory == null || !Vars.customMapDirectory.exists()) {
                return names;
            }
            Fi[] list = Vars.customMapDirectory.list();
            if (list == null) {
                return names;
            }
            for (Fi fi : list) {
                if (fi != null) {
                    names.add(fi.name());
                }
            }
            return names;
        }

        private static void cleanupNewCustomMapFiles(Set<String> existingNames) {
            if (Vars.customMapDirectory == null || !Vars.customMapDirectory.exists()) {
                return;
            }
            Fi[] list = Vars.customMapDirectory.list();
            if (list == null) {
                return;
            }
            for (Fi fi : list) {
                if (fi != null && !existingNames.contains(fi.name())) {
                    try {
                        fi.delete();
                    } catch (Exception ignored) {
                    }
                }
            }
        }

        private static void deleteTemp(@Nullable Fi tempFi, @Nullable Fi tempDir) {
            if (tempFi != null) {
                try {
                    tempFi.delete();
                } catch (Exception ignored) {
                }
            }
            if (tempDir != null) {
                try {
                    tempDir.deleteDirectory();
                } catch (Exception ignored) {
                }
            }
        }

        private static void runOnMainThread(Runnable action) {
            CountDownLatch latch = new CountDownLatch(1);
            Core.app.post(() -> {
                try {
                    action.run();
                } finally {
                    latch.countDown();
                }
            });
            try {
                latch.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        void recordFailure(String path, String reason) {
            failedCount++;
            if (failures.size < BulkImportResult.MAX_RECORDED_FAILURES) {
                failures.add(new ImportFailure(path, reason));
            }
        }

        void reportScanning() {
            ProgressSnapshot snapshot = new ProgressSnapshot(true, 0, 0, "");
            Core.app.post(() -> onProgress.get(snapshot));
        }

        void reportProgress(boolean force, String currentPath) {
            long now = System.currentTimeMillis();
            if (!force && now - lastReportMs < PROGRESS_THROTTLE_MS && processed < total) {
                return;
            }
            lastReportMs = now;
            ProgressSnapshot snapshot = new ProgressSnapshot(false, processed, total, currentPath);
            Core.app.post(() -> onProgress.get(snapshot));
        }

        BulkImportResult toResult() {
            return new BulkImportResult(
                    imported,
                    skippedDuplicates,
                    failedCount,
                    total,
                    cancelled.get(),
                    failures);
        }
    }

    public static final class ProgressSnapshot {
        public final boolean scanning;
        public final int processed;
        public final int total;
        public final String currentPath;

        public ProgressSnapshot(boolean scanning, int processed, int total, String currentPath) {
            this.scanning = scanning;
            this.processed = processed;
            this.total = total;
            this.currentPath = currentPath;
        }

        public float fraction() {
            return total > 0 ? Math.max(0f, Math.min(1f, (float) processed / total)) : 0f;
        }
    }

    public static final class ImportHandle {
        private final AtomicBoolean cancelled;

        ImportHandle(AtomicBoolean cancelled) {
            this.cancelled = cancelled;
        }

        public void cancel() {
            cancelled.set(true);
        }
    }
}
