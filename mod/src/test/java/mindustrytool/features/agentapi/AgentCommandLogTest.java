package mindustrytool.features.agentapi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import mindustrytool.features.agentapi.services.AgentCommandLog;
import mindustrytool.features.agentapi.services.AgentLogEntry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import solim.test.ArcTestEnv;

class AgentCommandLogTest extends ArcTestEnv {

    @TempDir
    File tempDir;

    @Test
    void capsRingBufferAndTruncatesFields() {
        AgentCommandLog log = new AgentCommandLog(tempDir);
        StringBuilder oversized = new StringBuilder();
        for (int i = 0; i < AgentLogEntry.MAX_TEXT_LENGTH + 500; i++) {
            oversized.append('x');
        }

        for (int i = 0; i < AgentCommandLog.MAX_ENTRIES + 50; i++) {
            log.append(new AgentLogEntry(1000L + i, "GET", "/path/" + i, oversized.toString(), 200, 1L,
                    oversized.toString()));
        }

        assertEquals(AgentCommandLog.MAX_ENTRIES, log.size());
        List<AgentLogEntry> all = log.snapshot(AgentCommandLog.MAX_ENTRIES, 0L);
        assertEquals("/path/50", all.get(0).path());
        assertEquals("/path/" + (AgentCommandLog.MAX_ENTRIES + 49), all.get(all.size() - 1).path());
        assertEquals(AgentLogEntry.MAX_TEXT_LENGTH, all.get(0).argsSummary().length());
        assertEquals(AgentLogEntry.MAX_TEXT_LENGTH, all.get(0).responsePreview().length());
    }

    @Test
    void rotatesFilesAtFiveAndReloadsPersistedEntries() throws Exception {
        AgentCommandLog log = new AgentCommandLog(tempDir);
        log.open();
        StringBuilder chunk = new StringBuilder();
        for (int i = 0; i < AgentLogEntry.MAX_TEXT_LENGTH; i++) {
            chunk.append('a');
        }
        String payload = chunk.toString();
        int writes = 1400;
        for (int i = 0; i < writes; i++) {
            log.append(new AgentLogEntry(i + 1L, "POST", "/op/" + i, payload, 200, 2L, payload));
        }
        log.flush();
        log.close();

        File[] files = tempDir.listFiles((dir, name) -> name.endsWith(".log"));
        assertTrue(files != null && files.length <= AgentCommandLog.MAX_FILES);
        assertTrue(new File(tempDir, "commands.log").exists());
        assertTrue(new File(tempDir, "commands.1.log").exists());

        AgentCommandLog reloaded = new AgentCommandLog(tempDir);
        reloaded.load();
        assertTrue(reloaded.size() > 0 && reloaded.size() <= AgentCommandLog.MAX_ENTRIES);
        assertEquals(AgentCommandLog.MAX_FILES, files.length);
        List<AgentLogEntry> recent = reloaded.snapshot(3, 0L);
        assertEquals(3, recent.size());
        assertEquals("/op/" + (writes - 1), recent.get(2).path());

        List<AgentLogEntry> since = reloaded.snapshot(100, writes - 1L);
        assertEquals(2, since.size());
        assertEquals("/op/" + (writes - 2), since.get(0).path());
        assertEquals("/op/" + (writes - 1), since.get(1).path());
    }

    @Test
    void clearDeletesFilesAndNotifiesListeners() throws Exception {
        AgentCommandLog log = new AgentCommandLog(tempDir);
        AtomicInteger added = new AtomicInteger();
        AtomicInteger cleared = new AtomicInteger();
        AgentCommandLog.Listener listener = new AgentCommandLog.Listener() {
            @Override
            public void onEntry(AgentLogEntry entry) {
                added.incrementAndGet();
            }

            @Override
            public void onCleared() {
                cleared.incrementAndGet();
            }
        };
        log.open();
        log.addListener(listener);
        log.append(new AgentLogEntry(10L, "GET", "/state", "", 200, 3L, "{}"));
        log.flush();
        assertTrue(Files.exists(log.activeFile().toPath()));
        assertEquals(1, added.get());

        log.clear();
        log.flush();
        log.close();

        assertEquals(0, log.size());
        assertEquals(1, cleared.get());
        assertFalse(log.activeFile().exists());
    }
}
