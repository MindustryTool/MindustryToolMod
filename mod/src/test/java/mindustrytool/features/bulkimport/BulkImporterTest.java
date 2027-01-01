package mindustrytool.features.bulkimport;

import static org.junit.jupiter.api.Assertions.*;

import arc.Core;
import arc.files.Fi;
import arc.struct.Seq;
import arc.struct.StringMap;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.game.Schematic;
import mindustry.game.Schematic.Stile;
import mindustry.game.Schematics;
import mindustry.maps.Map;
import mindustrytool.test.MindustryTestEnv;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BulkImporterTest extends MindustryTestEnv {

    @Test
    void schematicFingerprintMatchesRegardlessOfTileOrderAndDiffersOnConfigBytes() {
        StringMap tagsA = StringMap.of("name", "Logic");
        Seq<Stile> tilesA = Seq.with(
                new Stile(Blocks.microProcessor, 0, 0, new byte[] { 1, 2, 3 }, (byte) 0),
                new Stile(Blocks.copperWall, 1, 0, null, (byte) 0));

        StringMap tagsB = StringMap.of("name", "Logic");
        Seq<Stile> tilesB = Seq.with(
                new Stile(Blocks.copperWall, 1, 0, null, (byte) 0),
                new Stile(Blocks.microProcessor, 0, 0, new byte[] { 1, 2, 3 }, (byte) 0));

        StringMap tagsC = StringMap.of("name", "Logic");
        Seq<Stile> tilesC = Seq.with(
                new Stile(Blocks.microProcessor, 0, 0, new byte[] { 1, 2, 4 }, (byte) 0),
                new Stile(Blocks.copperWall, 1, 0, null, (byte) 0));

        String fpA = BulkImporter.schematicFingerprint(new Schematic(tilesA, tagsA, 2, 1));
        String fpB = BulkImporter.schematicFingerprint(new Schematic(tilesB, tagsB, 2, 1));
        String fpC = BulkImporter.schematicFingerprint(new Schematic(tilesC, tagsC, 2, 1));

        assertEquals(fpA, fpB);
        assertNotEquals(fpA, fpC);
    }

    @Test
    void mapFingerprintIncludesNameDimensionsAndFileSize() {
        Map mapA = new Map(null, 100, 120, StringMap.of("name", "Arena"), true);
        Map mapB = new Map(null, 100, 120, StringMap.of("name", "Arena"), true);
        Map mapOtherSize = new Map(null, 100, 121, StringMap.of("name", "Arena"), true);
        Map mapOtherName = new Map(null, 100, 120, StringMap.of("name", "Arena 2"), true);

        assertEquals(BulkImporter.mapFingerprint(mapA, 4096L), BulkImporter.mapFingerprint(mapB, 4096L));
        assertNotEquals(BulkImporter.mapFingerprint(mapA, 4096L), BulkImporter.mapFingerprint(mapB, 4097L));
        assertNotEquals(BulkImporter.mapFingerprint(mapA, 4096L), BulkImporter.mapFingerprint(mapOtherSize, 4096L));
        assertNotEquals(BulkImporter.mapFingerprint(mapA, 4096L), BulkImporter.mapFingerprint(mapOtherName, 4096L));
    }

    @Test
    void appendTagsPreservesExistingLabelsAndDeduplicatesCaseInsensitively() {
        Schematic schematic = new Schematic(new Seq<>(), StringMap.of("name", "Turret"), 1, 1);
        schematic.labels.add("Defense");
        schematic.labels.add("Early");

        BulkImporter.appendTags(schematic, Seq.with("defense", "Turrets", "turrets", " ", "PvP"));

        assertEquals(Seq.with("Defense", "Early", "Turrets", "PvP"), schematic.labels);
    }

    @Test
    void startFilesImportHandlesZipSchematicsSkipsDuplicatesAndErrorsAndAddsTags(@TempDir File tempDir)
            throws IOException, InterruptedException {
        Schematics originalSchematics = Vars.schematics;
        Fi originalDir = Vars.schematicDirectory;
        Vars.schematicDirectory = new Fi(new File(tempDir, "schematics"));
        Vars.schematicDirectory.mkdirs();
        Vars.schematics = new Schematics();

        try {
            File zipFile = new File(tempDir, "pack.zip");
            Schematic wall = new Schematic(
                    Seq.with(new Stile(Blocks.copperWall, 0, 0, null, (byte) 0)),
                    StringMap.of("name", "Wall"),
                    1,
                    1);
            Schematic duplicateWall = new Schematic(
                    Seq.with(new Stile(Blocks.copperWall, 0, 0, null, (byte) 0)),
                    StringMap.of("name", "Wall"),
                    1,
                    1);
            Schematic router = new Schematic(
                    Seq.with(new Stile(Blocks.router, 0, 0, null, (byte) 0)),
                    StringMap.of("name", "Router"),
                    1,
                    1);

            try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(zipFile))) {
                addSchematicEntry(out, "defense/walls/wall.msch", wall);
                addSchematicEntry(out, "other/wall-copy.msch", duplicateWall);
                addSchematicEntry(out, "corrupt/bad.msch", new byte[] { 1, 2, 3, 4, 5 });
                addSchematicEntry(out, "transport/router.msch", router);
            }

            CountDownLatch done = new CountDownLatch(1);
            AtomicReference<BulkImportResult> resultRef = new AtomicReference<>();

            BulkImporter.startFilesImport(
                    BulkImportMode.SCHEMATICS,
                    new Fi[] { new Fi(zipFile) },
                    new BulkImportOptions(true, true),
                    snapshot -> {
                    },
                    result -> {
                        resultRef.set(result);
                        done.countDown();
                    });

            long deadline = System.currentTimeMillis() + 5000L;
            while (done.getCount() > 0 && System.currentTimeMillis() < deadline) {
                drainPostedTasks();
                Thread.sleep(10L);
            }
            assertTrue(done.await(1, TimeUnit.SECONDS));

            BulkImportResult result = resultRef.get();
            assertNotNull(result);
            assertFalse(result.cancelled);
            assertEquals(4, result.totalFound);
            assertEquals(2, result.imported);
            assertEquals(1, result.skippedDuplicates);
            assertEquals(1, result.failedCount);
            assertEquals("corrupt/bad.msch", result.failures.first().path);

            Schematic importedWall = Vars.schematics.all().find(s -> "Wall".equals(s.name()));
            Schematic importedRouter = Vars.schematics.all().find(s -> "Router".equals(s.name()));
            assertNotNull(importedWall);
            assertNotNull(importedRouter);
            assertEquals(Seq.with("defense", "walls"), importedWall.labels);
            assertEquals(Seq.with("transport"), importedRouter.labels);
        } finally {
            Vars.schematics = originalSchematics;
            Vars.schematicDirectory = originalDir;
        }
    }

    private static void addSchematicEntry(ZipOutputStream out, String path, Schematic schematic) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        Schematics.write(schematic, buffer);
        out.putNextEntry(new ZipEntry(path));
        out.write(buffer.toByteArray());
        out.closeEntry();
    }

    private static void addSchematicEntry(ZipOutputStream out, String path, byte[] raw) throws IOException {
        out.putNextEntry(new ZipEntry(path));
        out.write(raw);
        out.closeEntry();
    }

    private static void drainPostedTasks() {
        Core.app.post(() -> {
        });
    }
}
