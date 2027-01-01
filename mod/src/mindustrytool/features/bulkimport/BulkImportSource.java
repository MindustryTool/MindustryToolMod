package mindustrytool.features.bulkimport;

import arc.files.Fi;
import arc.func.Boolp;
import arc.func.Cons2;
import arc.struct.ObjectSet;
import arc.struct.Seq;
import arc.util.Nullable;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public final class BulkImportSource {
    public static final int MAX_ENTRY_BYTES = 64 * 1024 * 1024;
    private static final int READ_BUFFER_SIZE = 8192;
    private static final Comparator<Fi> FILE_ORDER = (a, b) -> String.CASE_INSENSITIVE_ORDER.compare(a.name(), b.name());

    private BulkImportSource() {
    }

    public static String normalizePath(String rawPath) {
        String normalized = rawPath.replace('\\', '/');
        while (normalized.startsWith("/")) {
            normalized = normalized.substring(1);
        }
        return normalized;
    }

    public static boolean isSafeRelativePath(@Nullable String rawPath) {
        if (rawPath == null || rawPath.isEmpty()) {
            return false;
        }
        if (rawPath.startsWith("/") || rawPath.startsWith("\\")) {
            return false;
        }
        if (rawPath.length() >= 2 && rawPath.charAt(1) == ':') {
            return false;
        }
        String normalized = rawPath.replace('\\', '/');
        String[] segments = normalized.split("/");
        for (String segment : segments) {
            if ("..".equals(segment)) {
                return false;
            }
        }
        return true;
    }

    public static boolean shouldIgnorePath(String relativePath) {
        if (!isSafeRelativePath(relativePath)) {
            return true;
        }
        String normalized = normalizePath(relativePath);
        String[] segments = normalized.split("/");
        if (segments.length == 0) {
            return true;
        }
        for (int i = 0; i < segments.length; i++) {
            String segment = segments[i];
            if (segment.isEmpty()) {
                continue;
            }
            if ("__MACOSX".equalsIgnoreCase(segment)) {
                return true;
            }
            if (i == segments.length - 1 && (segment.startsWith(".") || segment.startsWith("._"))) {
                return true;
            }
        }
        return false;
    }

    public static boolean matchesExtension(String path, String extension) {
        String fileName = fileNameOf(path);
        int dot = fileName.lastIndexOf('.');
        if (dot < 0 || dot + 1 >= fileName.length()) {
            return false;
        }
        return fileName.substring(dot + 1).equalsIgnoreCase(extension);
    }

    public static String fileNameOf(String relativePath) {
        String normalized = normalizePath(relativePath);
        int slash = normalized.lastIndexOf('/');
        return slash >= 0 ? normalized.substring(slash + 1) : normalized;
    }

    public static Seq<String> extractSubfolderTags(String relativePath) {
        Seq<String> tags = new Seq<>();
        if (relativePath == null || relativePath.isEmpty()) {
            return tags;
        }
        String normalized = normalizePath(relativePath);
        String[] segments = normalized.split("/");
        if (segments.length <= 1) {
            return tags;
        }
        ObjectSet<String> seen = new ObjectSet<>();
        for (int i = 0; i < segments.length - 1; i++) {
            String segment = segments[i].trim();
            if (segment.isEmpty() || ".".equals(segment) || "__MACOSX".equalsIgnoreCase(segment)) {
                continue;
            }
            String key = segment.toLowerCase(Locale.ROOT);
            if (seen.add(key)) {
                tags.add(segment);
            }
        }
        return tags;
    }

    public static Seq<ImportEntry> collectFromFolder(Fi rootDir, String extension, Boolp cancelled) {
        Seq<ImportEntry> result = new Seq<>();
        if (!rootDir.exists() || !rootDir.isDirectory()) {
            return result;
        }
        Set<String> visitedDirs = new HashSet<>();
        walkDirectory(rootDir, "", extension, visitedDirs, result, cancelled);
        return result;
    }

    private static void walkDirectory(
            Fi dir,
            String prefix,
            String extension,
            Set<String> visitedDirs,
            Seq<ImportEntry> result,
            Boolp cancelled) {
        if (cancelled.get()) {
            return;
        }
        String canonical = canonicalPathOf(dir);
        if (canonical != null && !visitedDirs.add(canonical)) {
            return;
        }
        Fi[] children;
        try {
            children = dir.list();
        } catch (Exception e) {
            return;
        }
        if (children == null || children.length == 0) {
            return;
        }
        Arrays.sort(children, FILE_ORDER);
        for (Fi child : children) {
            if (cancelled.get()) {
                return;
            }
            if (child == null) {
                continue;
            }
            String name = child.name();
            if (name == null || name.isEmpty()) {
                continue;
            }
            String relativePath = prefix.isEmpty() ? name : prefix + "/" + name;
            if (child.isDirectory()) {
                if ("__MACOSX".equalsIgnoreCase(name)) {
                    continue;
                }
                walkDirectory(child, relativePath, extension, visitedDirs, result, cancelled);
            } else if (!shouldIgnorePath(relativePath) && matchesExtension(relativePath, extension)) {
                result.add(new ImportEntry(relativePath, child));
            }
        }
    }

    public static int countZipEntries(Fi zipFile, String extension, Boolp cancelled) throws IOException {
        try {
            return countZipEntriesWithCharset(zipFile, extension, StandardCharsets.UTF_8, cancelled);
        } catch (IllegalArgumentException e) {
            return countZipEntriesWithCharset(zipFile, extension, StandardCharsets.ISO_8859_1, cancelled);
        }
    }

    private static int countZipEntriesWithCharset(
            Fi zipFile, String extension, Charset charset, Boolp cancelled) throws IOException {
        int count = 0;
        try (InputStream raw = zipFile.read();
                ZipInputStream zip = new ZipInputStream(raw, charset)) {
            ZipEntry entry;
            while (!cancelled.get() && (entry = zip.getNextEntry()) != null) {
                if (!entry.isDirectory()) {
                    String entryPath = entry.getName();
                    if (!shouldIgnorePath(entryPath) && matchesExtension(entryPath, extension)) {
                        count++;
                    }
                }
                zip.closeEntry();
            }
        }
        return count;
    }

    public static void forEachZipEntry(
            Fi zipFile,
            String extension,
            Boolp cancelled,
            Cons2<String, byte[]> onEntry,
            Cons2<String, String> onError) throws IOException {
        try {
            forEachZipEntryWithCharset(zipFile, extension, StandardCharsets.UTF_8, cancelled, onEntry, onError);
        } catch (IllegalArgumentException e) {
            forEachZipEntryWithCharset(zipFile, extension, StandardCharsets.ISO_8859_1, cancelled, onEntry, onError);
        }
    }

    private static void forEachZipEntryWithCharset(
            Fi zipFile,
            String extension,
            Charset charset,
            Boolp cancelled,
            Cons2<String, byte[]> onEntry,
            Cons2<String, String> onError) throws IOException {
        try (InputStream raw = zipFile.read();
                ZipInputStream zip = new ZipInputStream(raw, charset)) {
            ZipEntry entry;
            while (!cancelled.get() && (entry = zip.getNextEntry()) != null) {
                if (!entry.isDirectory()) {
                    String rawName = entry.getName();
                    if (!shouldIgnorePath(rawName) && matchesExtension(rawName, extension)) {
                        String normalized = normalizePath(rawName);
                        try {
                            byte[] bytes = readBounded(zip, MAX_ENTRY_BYTES);
                            onEntry.get(normalized, bytes);
                        } catch (Exception e) {
                            onError.get(normalized, messageOf(e));
                        }
                    }
                }
                zip.closeEntry();
            }
        }
    }

    public static boolean isZipFile(Fi file) {
        if (matchesExtension(file.name(), "zip")) {
            return true;
        }
        try (InputStream in = file.read()) {
            byte[] header = new byte[4];
            int read = in.read(header);
            return read == 4
                    && header[0] == 0x50
                    && header[1] == 0x4B
                    && ((header[2] == 0x03 && header[3] == 0x04)
                            || (header[2] == 0x05 && header[3] == 0x06));
        } catch (Exception e) {
            return false;
        }
    }

    public static byte[] readFileBytes(Fi file) throws IOException {
        try (InputStream in = file.read()) {
            return readBounded(in, MAX_ENTRY_BYTES);
        }
    }

    public static byte[] readBounded(InputStream in, int maxBytes) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[READ_BUFFER_SIZE];
        int total = 0;
        int read;
        while ((read = in.read(buffer)) != -1) {
            total += read;
            if (total > maxBytes) {
                throw new IOException("File exceeds maximum supported size (" + (maxBytes / (1024 * 1024)) + " MB)");
            }
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }

    public static String messageOf(Throwable error) {
        Throwable cause = error.getCause() != null ? error.getCause() : error;
        String message = cause.getMessage();
        return message != null && !message.trim().isEmpty() ? message : cause.getClass().getSimpleName();
    }

    private static @Nullable String canonicalPathOf(Fi dir) {
        try {
            File file = dir.file();
            return file != null ? file.getCanonicalPath() : null;
        } catch (Exception e) {
            return null;
        }
    }

    public static final class ImportEntry {
        public final String relativePath;
        public final Fi file;

        public ImportEntry(String relativePath, Fi file) {
            this.relativePath = normalizePath(relativePath);
            this.file = file;
        }
    }
}
