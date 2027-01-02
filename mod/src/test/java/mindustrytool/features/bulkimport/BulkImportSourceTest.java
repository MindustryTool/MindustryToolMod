package mindustrytool.features.bulkimport;

import static org.junit.jupiter.api.Assertions.*;

import arc.files.Fi;
import arc.struct.Seq;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import mindustrytool.features.bulkimport.BulkImportSource.ImportEntry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import solim.test.ArcTestEnv;

class BulkImportSourceTest extends ArcTestEnv {

    @Test
    void isSafeRelativePathRejectsTraversalAndAbsolutePaths() {
        assertTrue(BulkImportSource.isSafeRelativePath("a/b/test.msch"));
        assertTrue(BulkImportSource.isSafeRelativePath("test.msch"));
        assertTrue(BulkImportSource.isSafeRelativePath("folder/file..name.msch"));

        assertFalse(BulkImportSource.isSafeRelativePath(null));
        assertFalse(BulkImportSource.isSafeRelativePath(""));
        assertFalse(BulkImportSource.isSafeRelativePath("/etc/passwd.msch"));
        assertFalse(BulkImportSource.isSafeRelativePath("\\windows\\test.msch"));
        assertFalse(BulkImportSource.isSafeRelativePath("C:\\maps\\test.msav"));
        assertFalse(BulkImportSource.isSafeRelativePath("../secret.msch"));
        assertFalse(BulkImportSource.isSafeRelativePath("a/../../secret.msch"));
    }

    @Test
    void shouldIgnorePathFiltersMacOsAndDotfiles() {
        assertTrue(BulkImportSource.shouldIgnorePath("__MACOSX/pack/._test.msch"));
        assertTrue(BulkImportSource.shouldIgnorePath("pack/__MACOSX/test.msch"));
        assertTrue(BulkImportSource.shouldIgnorePath("pack/._foo.msch"));
        assertTrue(BulkImportSource.shouldIgnorePath(".hidden.msch"));
        assertTrue(BulkImportSource.shouldIgnorePath("sub/.DS_Store"));
        assertTrue(BulkImportSource.shouldIgnorePath("../escape.msch"));

        assertFalse(BulkImportSource.shouldIgnorePath("defense/turrets/duo.msch"));
        assertFalse(BulkImportSource.shouldIgnorePath("map.msav"));
    }

    @Test
    void extractSubfolderTagsReturnsEveryNestedFolderExcludingRootAndFile() {
        assertEquals(
                Arrays.asList("defense", "turrets"),
                toList(BulkImportSource.extractSubfolderTags("defense/turrets/foo.msch")));
        assertEquals(
                Arrays.asList("defense", "Turrets"),
                toList(BulkImportSource.extractSubfolderTags("defense\\Turrets\\defense\\foo.msch")));
        assertTrue(BulkImportSource.extractSubfolderTags("root-file.msch").isEmpty());
        assertTrue(BulkImportSource.extractSubfolderTags("__MACOSX/foo.msch").isEmpty());
    }

    @Test
    void collectFromFolderRecursesAndIgnoresNonMatchingAndNestedZips(@TempDir File tempDir) throws IOException {
        File nested = new File(tempDir, "defense/turrets");
        assertTrue(nested.mkdirs());
        File macosx = new File(tempDir, "__MACOSX");
        assertTrue(macosx.mkdirs());

        writeBytes(new File(tempDir, "top.msch"), "top");
        writeBytes(new File(tempDir, "readme.txt"), "skip");
        writeBytes(new File(tempDir, "preview.png"), "skip");
        writeBytes(new File(tempDir, "nested.zip"), "skip");
        writeBytes(new File(tempDir, ".hidden.msch"), "skip");
        writeBytes(new File(nested, "duo.MSCH"), "duo");
        writeBytes(new File(macosx, "junk.msch"), "skip");

        Seq<ImportEntry> entries = BulkImportSource.collectFromFolder(new Fi(tempDir), "msch", () -> false);

        List<String> paths = new ArrayList<>();
        for (ImportEntry entry : entries) {
            paths.add(entry.relativePath);
        }
        assertEquals(Arrays.asList("defense/turrets/duo.MSCH", "top.msch"), paths);
    }

    @Test
    void zipScanningAndStreamingRespectFiltersAndIgnoreNestedZips(@TempDir File tempDir) throws IOException {
        File zipFile = new File(tempDir, "pack.zip");
        try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(zipFile))) {
            addZipEntry(out, "defense/turrets/duo.msch", "duo-bytes");
            addZipEntry(out, "top.msch", "top-bytes");
            addZipEntry(out, "readme.txt", "ignored");
            addZipEntry(out, "nested.zip", "ignored");
            addZipEntry(out, "__MACOSX/._duo.msch", "ignored");
            addZipEntry(out, "../evil.msch", "ignored");
        }

        Fi fi = new Fi(zipFile);
        assertTrue(BulkImportSource.isZipFile(fi));
        assertEquals(2, BulkImportSource.countZipEntries(fi, "msch", () -> false));

        List<String> seen = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        BulkImportSource.forEachZipEntry(
                fi,
                "msch",
                () -> false,
                (path, bytes) -> seen.add(path + "=" + new String(bytes, StandardCharsets.UTF_8)),
                (path, reason) -> errors.add(path + ":" + reason));

        assertTrue(errors.isEmpty());
        assertEquals(
                Arrays.asList("defense/turrets/duo.msch=duo-bytes", "top.msch=top-bytes"),
                seen);
    }

    @Test
    void readBoundedThrowsWhenStreamExceedsLimit() {
        byte[] data = new byte[1024];
        assertThrows(IOException.class,
                () -> BulkImportSource.readBounded(new ByteArrayInputStream(data), 512));
    }

    private static List<String> toList(Seq<String> seq) {
        List<String> list = new ArrayList<>();
        for (String item : seq) {
            list.add(item);
        }
        return list;
    }

    private static void writeBytes(File file, String content) throws IOException {
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(content.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static void addZipEntry(ZipOutputStream out, String name, String content) throws IOException {
        out.putNextEntry(new ZipEntry(name));
        out.write(content.getBytes(StandardCharsets.UTF_8));
        out.closeEntry();
    }
}
