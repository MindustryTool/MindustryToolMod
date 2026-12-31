package mindustrytool.features.agentapi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import mindustrytool.features.agentapi.server.AgentApiException;
import mindustrytool.features.agentapi.services.SourceRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import solim.test.ArcTestEnv;

class SourceRepositoryTest extends ArcTestEnv {

    @TempDir
    File tempDir;

    @Test
    void blocksPathTraversalAndAbsolutePaths() {
        assertThrows(AgentApiException.class, () -> SourceRepository.resolveSafeFile(tempDir, "../secret.txt"));
        assertThrows(AgentApiException.class, () -> SourceRepository.resolveSafeFile(tempDir, "a/../../secret.txt"));
        assertThrows(AgentApiException.class, () -> SourceRepository.resolveSafeFile(tempDir, "/etc/passwd"));
        assertThrows(AgentApiException.class, () -> SourceRepository.resolveSafeFile(tempDir, "C:\\Windows\\win.ini"));

        File safe = SourceRepository.resolveSafeFile(tempDir, "core/src/Test.java");
        assertTrue(safe.getPath().endsWith("Test.java"));
    }

    @Test
    void searchesAndReadsNumberedLinesFromLocalSource() throws Exception {
        File srcDir = new File(tempDir, "core/src");
        srcDir.mkdirs();
        File file = new File(srcDir, "Sample.java");
        Files.write(file.toPath(), "alpha\nbeta needle\ngamma\n".getBytes(StandardCharsets.UTF_8));

        SourceRepository repo = new SourceRepository(new File(tempDir, "cache"), () -> "", tempDir::getAbsolutePath);
        List<Map<String, Object>> hits = repo.search("needle", false, "Sample", 10);
        assertEquals(1, hits.size());
        assertEquals("core/src/Sample.java", hits.get(0).get("path"));
        assertEquals(2, hits.get(0).get("line"));

        Map<String, Object> read = repo.readFile("core/src/Sample.java", 2, 3);
        assertEquals(3, read.get("totalLines"));
        List<?> lines = (List<?>) read.get("lines");
        assertEquals(2, lines.size());
    }

    @Test
    void sanitizesVersionOverrideTag() {
        assertEquals("v160.7", SourceRepository.resolveVersionTag("v160.7"));
        assertEquals("master", SourceRepository.resolveVersionTag("../bad/tag"));
    }
}
