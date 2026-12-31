package mindustrytool.features.agentapi.services;

import arc.func.Prov;
import arc.util.Nullable;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import mindustry.core.Version;
import mindustrytool.features.agentapi.server.AgentApiException;
import mindustrytool.services.Request;

public final class SourceRepository {

    private static final Pattern SAFE_VERSION = Pattern.compile("^[A-Za-z0-9._-]{1,64}$");
    private static final int MAX_PREVIEW_CHARS = 240;
    private static final int MAX_LINES_PER_READ = 2000;
    private static final String[] REFLECTION_CLASSES = {
            "mindustry.Vars",
            "mindustry.core.Logic",
            "mindustry.core.World",
            "mindustry.core.GameState",
            "mindustry.core.Control",
            "mindustry.core.ContentLoader",
            "mindustry.game.Rules",
            "mindustry.game.Team",
            "mindustry.gen.Building",
            "mindustry.gen.Unit",
            "mindustry.gen.Player",
            "mindustry.gen.Call",
            "mindustry.world.Block",
            "mindustry.world.Tile",
            "mindustry.world.blocks.logic.LogicBlock",
            "mindustry.world.blocks.power.PowerNode",
            "mindustry.logic.LAssembler",
            "mindustry.logic.LExecutor",
            "mindustry.io.SaveIO",
            "mindustry.mod.Scripts"
    };

    private final File cacheRoot;
    private final Prov<String> versionOverride;
    private final Prov<String> localPathOverride;
    private final Request request;

    public SourceRepository(File cacheRoot, Prov<String> versionOverride, Prov<String> localPathOverride) {
        this.cacheRoot = cacheRoot;
        this.versionOverride = versionOverride;
        this.localPathOverride = localPathOverride;
        this.request = Request.builder()
                .timeout(Duration.ofSeconds(60))
                .noRetry()
                .build();
    }

    public Map<String, Object> search(String query, boolean regex, @Nullable String pathFilter, int limit) {
        if (query == null || query.isEmpty()) {
            throw AgentApiException.badRequest("Query parameter 'q' is required");
        }
        int capped = limit <= 0 ? 50 : Math.min(limit, 200);
        Pattern pattern = compilePattern(query, regex);
        String normalizedFilter = pathFilter != null ? pathFilter.replace('\\', '/').toLowerCase() : "";

        ResolvedRoot resolved = resolveRootOfflineSafe();
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("version", resolved.version);
        if (resolved.root == null) {
            response.put("source", "reflection");
            response.put("matches", searchReflection(pattern, capped));
            return response;
        }
        List<Map<String, Object>> matches = new ArrayList<>();
        try {
            String rootCanonical = resolved.root.getCanonicalPath();
            searchDir(resolved.root, rootCanonical, pattern, normalizedFilter, capped, matches);
            response.put("source", resolved.source);
            response.put("matches", matches);
        } catch (IOException e) {
            response.put("source", "reflection");
            response.put("matches", searchReflection(pattern, capped));
        }
        return response;
    }

    public Map<String, Object> readFile(String relativePath, int startLine, int endLine) {
        ResolvedRoot resolved = resolveRootOrThrow();
        File target = resolveSafeFile(resolved.root, relativePath);
        if (!target.exists() || !target.isFile()) {
            throw AgentApiException.notFound("Source file not found: " + relativePath);
        }
        int start = Math.max(1, startLine <= 0 ? 1 : startLine);
        int requestedEnd = endLine <= 0 ? start + 299 : endLine;
        int end = Math.max(start, Math.min(requestedEnd, start + MAX_LINES_PER_READ - 1));

        List<Map<String, Object>> lines = new ArrayList<>();
        int total = 0;
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(target), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                total++;
                if (total >= start && total <= end) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("line", total);
                    row.put("text", line);
                    lines.add(row);
                }
            }
        } catch (IOException e) {
            throw AgentApiException.unavailable("Failed to read source file: " + e.getMessage());
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("version", resolved.version);
        result.put("source", resolved.source);
        result.put("path", normalizeRelative(relativePath));
        result.put("start", start);
        result.put("end", Math.min(end, total));
        result.put("totalLines", total);
        result.put("lines", lines);
        return result;
    }

    public static File resolveSafeFile(File root, String relativePath) {
        if (relativePath == null || relativePath.trim().isEmpty()) {
            throw AgentApiException.badRequest("Query parameter 'path' is required");
        }
        String cleaned = relativePath.replace('\\', '/');
        if (cleaned.startsWith("/") || cleaned.contains(":")) {
            throw AgentApiException.badRequest("Invalid source path");
        }
        try {
            File canonicalRoot = root.getCanonicalFile();
            File candidate = new File(canonicalRoot, cleaned).getCanonicalFile();
            String rootPath = canonicalRoot.getPath();
            String candidatePath = candidate.getPath();
            if (!candidatePath.equals(rootPath) && !candidatePath.startsWith(rootPath + File.separator)) {
                throw AgentApiException.badRequest("Source path escapes repository root");
            }
            return candidate;
        } catch (IOException e) {
            throw AgentApiException.badRequest("Invalid source path");
        }
    }

    public static String resolveVersionTag(@Nullable String override) {
        if (override != null && !override.trim().isEmpty()) {
            String trimmed = override.trim();
            if (SAFE_VERSION.matcher(trimmed).matches()) {
                return trimmed;
            }
        }
        try {
            if (Version.build > 0) {
                String build = Version.buildString();
                if (build != null && !build.trim().isEmpty()) {
                    String candidate = build.trim();
                    if (!candidate.startsWith("v") && Character.isDigit(candidate.charAt(0))) {
                        candidate = "v" + candidate;
                    }
                    if (SAFE_VERSION.matcher(candidate).matches()) {
                        return candidate;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return "master";
    }

    private ResolvedRoot resolveRootOfflineSafe() {
        String version = resolveVersionTag(versionOverride.get());
        File local = localRoot();
        if (local != null) {
            return new ResolvedRoot(local, version, "local");
        }
        File versionDir = new File(cacheRoot, version);
        if (hasFiles(versionDir)) {
            return new ResolvedRoot(unwrapSingleDir(versionDir), version, "cache");
        }
        try {
            downloadAndExtract(version, versionDir);
            if (hasFiles(versionDir)) {
                return new ResolvedRoot(unwrapSingleDir(versionDir), version, "cache");
            }
        } catch (Exception ignored) {
        }
        return new ResolvedRoot(null, version, "reflection");
    }

    private ResolvedRoot resolveRootOrThrow() {
        ResolvedRoot resolved = resolveRootOfflineSafe();
        if (resolved.root == null) {
            throw AgentApiException.unavailable("Source repository is not available offline");
        }
        return resolved;
    }

    private @Nullable File localRoot() {
        String local = localPathOverride.get();
        if (local == null || local.trim().isEmpty()) {
            return null;
        }
        File file = new File(local.trim());
        return file.exists() && file.isDirectory() ? file : null;
    }

    private synchronized void downloadAndExtract(String version, File targetDir) throws Exception {
        if (hasFiles(targetDir)) {
            return;
        }
        String url = "master".equals(version)
                ? "https://github.com/Anuken/Mindustry/archive/refs/heads/master.zip"
                : "https://github.com/Anuken/Mindustry/archive/refs/tags/" + version + ".zip";
        if (!cacheRoot.exists() && !cacheRoot.mkdirs()) {
            throw new IOException("Failed to create source cache root: " + cacheRoot);
        }
        File tempZip = new File(cacheRoot, version + ".zip.tmp");
        File tempDir = new File(cacheRoot, version + ".tmp");
        tempZip.delete();
        deleteRecursively(tempDir);
        try {
            request.get(url)
                    .withoutAuth()
                    .sendAsync(Request.BodyHandlers.ofFile(tempZip))
                    .get();
            if (!tempZip.exists() || tempZip.length() == 0L) {
                throw new IOException("Empty archive downloaded for " + version);
            }
            if (!tempDir.mkdirs()) {
                throw new IOException("Failed to create temp source cache dir: " + tempDir);
            }
            String canonicalRoot = tempDir.getCanonicalPath() + File.separator;
            byte[] buffer = new byte[8192];
            try (ZipInputStream zip = new ZipInputStream(new FileInputStream(tempZip))) {
                ZipEntry entry;
                while ((entry = zip.getNextEntry()) != null) {
                    File out = new File(tempDir, entry.getName());
                    String canonicalOut = out.getCanonicalPath();
                    if (!canonicalOut.startsWith(canonicalRoot)) {
                        throw new IOException("Blocked zip entry outside root: " + entry.getName());
                    }
                    if (entry.isDirectory()) {
                        out.mkdirs();
                    } else if (isSourceEntry(entry.getName())) {
                        File parent = out.getParentFile();
                        if (parent != null && !parent.exists()) {
                            parent.mkdirs();
                        }
                        try (OutputStream stream = new FileOutputStream(out)) {
                            int read;
                            while ((read = zip.read(buffer)) != -1) {
                                stream.write(buffer, 0, read);
                            }
                        }
                    }
                    zip.closeEntry();
                }
            }
            if (!hasFiles(targetDir)) {
                deleteRecursively(targetDir);
                if (!tempDir.renameTo(targetDir)) {
                    throw new IOException("Failed to finalize source cache dir: " + targetDir);
                }
            } else {
                deleteRecursively(tempDir);
            }
        } catch (Exception e) {
            deleteRecursively(tempDir);
            throw e;
        } finally {
            tempZip.delete();
        }
    }

    private static void deleteRecursively(File file) {
        if (!file.exists()) {
            return;
        }
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) {
                deleteRecursively(child);
            }
        }
        file.delete();
    }

    private static final class ResolvedRoot {
        final @Nullable File root;
        final String version;
        final String source;

        ResolvedRoot(@Nullable File root, String version, String source) {
            this.root = root;
            this.version = version;
            this.source = source;
        }
    }

    private void searchDir(File dir, String rootCanonical, Pattern pattern, String pathFilter, int limit,
            List<Map<String, Object>> out) {
        if (out.size() >= limit) {
            return;
        }
        File[] children = dir.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            if (out.size() >= limit) {
                return;
            }
            if (child.isDirectory()) {
                String name = child.getName();
                if (".git".equals(name) || "build".equals(name) || ".gradle".equals(name)) {
                    continue;
                }
                searchDir(child, rootCanonical, pattern, pathFilter, limit, out);
                continue;
            }
            if (!isSourceEntry(child.getName())) {
                continue;
            }
            String relative;
            try {
                relative = child.getCanonicalPath().substring(rootCanonical.length()).replace('\\', '/');
            } catch (IOException e) {
                continue;
            }
            if (relative.startsWith("/")) {
                relative = relative.substring(1);
            }
            if (!pathFilter.isEmpty() && !relative.toLowerCase().contains(pathFilter)) {
                continue;
            }
            scanFile(child, relative, pattern, limit, out);
        }
    }

    private void scanFile(File file, String relative, Pattern pattern, int limit, List<Map<String, Object>> out) {
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            String line;
            int lineNumber = 0;
            while ((line = reader.readLine()) != null) {
                lineNumber++;
                if (pattern.matcher(line).find()) {
                    Map<String, Object> hit = new LinkedHashMap<>();
                    hit.put("path", relative);
                    hit.put("line", lineNumber);
                    String trimmed = line.trim();
                    hit.put("preview", trimmed.length() <= MAX_PREVIEW_CHARS
                            ? trimmed
                            : trimmed.substring(0, MAX_PREVIEW_CHARS));
                    out.add(hit);
                    if (out.size() >= limit) {
                        return;
                    }
                }
            }
        } catch (IOException ignored) {
        }
    }

    private List<Map<String, Object>> searchReflection(Pattern pattern, int limit) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (String className : REFLECTION_CLASSES) {
            if (out.size() >= limit) {
                break;
            }
            try {
                Class<?> type = Class.forName(className);
                for (Field field : type.getDeclaredFields()) {
                    String preview = field.toString();
                    if (pattern.matcher(preview).find()) {
                        out.add(reflectionHit(className, preview));
                        if (out.size() >= limit) {
                            return out;
                        }
                    }
                }
                for (Method method : type.getDeclaredMethods()) {
                    String preview = method.toString();
                    if (pattern.matcher(preview).find()) {
                        out.add(reflectionHit(className, preview));
                        if (out.size() >= limit) {
                            return out;
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        return out;
    }

    private static Map<String, Object> reflectionHit(String className, String preview) {
        Map<String, Object> hit = new LinkedHashMap<>();
        hit.put("source", "reflection");
        hit.put("path", className);
        hit.put("line", 0);
        hit.put("preview", preview.length() <= MAX_PREVIEW_CHARS ? preview : preview.substring(0, MAX_PREVIEW_CHARS));
        return hit;
    }

    private static Pattern compilePattern(String query, boolean regex) {
        try {
            return regex
                    ? Pattern.compile(query, Pattern.CASE_INSENSITIVE)
                    : Pattern.compile(Pattern.quote(query), Pattern.CASE_INSENSITIVE);
        } catch (PatternSyntaxException e) {
            throw AgentApiException.badRequest("Invalid regex: " + e.getMessage());
        }
    }

    private static boolean hasFiles(File dir) {
        if (!dir.exists() || !dir.isDirectory()) {
            return false;
        }
        File[] children = dir.listFiles();
        return children != null && children.length > 0;
    }

    private static File unwrapSingleDir(File dir) {
        File[] children = dir.listFiles();
        if (children != null && children.length == 1 && children[0].isDirectory()) {
            return children[0];
        }
        return dir;
    }

    private static boolean isSourceEntry(String name) {
        String lower = name.toLowerCase();
        return lower.endsWith(".java") || lower.endsWith(".js") || lower.endsWith(".json")
                || lower.endsWith(".properties") || lower.endsWith(".hjson") || lower.endsWith(".md")
                || lower.endsWith(".gradle") || lower.endsWith(".kts");
    }

    private static String normalizeRelative(String path) {
        String cleaned = path.replace('\\', '/');
        return cleaned.startsWith("/") ? cleaned.substring(1) : cleaned;
    }

    public static List<String> reflectionClassNames() {
        return Collections.unmodifiableList(Arrays.asList(REFLECTION_CLASSES));
    }
}
