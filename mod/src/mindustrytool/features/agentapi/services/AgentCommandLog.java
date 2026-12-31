package mindustrytool.features.agentapi.services;

import arc.util.Log;
import arc.util.Nullable;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import mindustrytool.features.agentapi.server.AgentApiJson;

public final class AgentCommandLog {

    public static final int MAX_ENTRIES = 2000;
    public static final long MAX_FILE_BYTES = 2L * 1024L * 1024L;
    public static final int MAX_FILES = 5;

    public interface Listener {
        void onEntry(AgentLogEntry entry);

        void onCleared();
    }

    private final File directory;
    private final File activeFile;
    private final ArrayDeque<AgentLogEntry> entries = new ArrayDeque<>();
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private @Nullable ExecutorService writer;

    public AgentCommandLog(File directory) {
        this.directory = directory;
        this.activeFile = new File(directory, "commands.log");
    }

    public synchronized void open() {
        if (writer == null || writer.isShutdown()) {
            writer = Executors.newSingleThreadExecutor(runnable -> {
                Thread thread = new Thread(runnable, "AgentApiCommandLog");
                thread.setDaemon(true);
                return thread;
            });
        }
        load();
    }

    public synchronized void load() {
        entries.clear();
        if (!directory.exists()) {
            return;
        }
        List<File> files = orderedFiles();
        for (File file : files) {
            if (!file.exists()) {
                continue;
            }
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.trim().isEmpty()) {
                        continue;
                    }
                    try {
                        JsonNode node = AgentApiJson.mapper().readTree(line);
                        AgentLogEntry entry = AgentLogEntry.fromJson(node);
                        if (entry != null) {
                            appendInMemory(entry);
                        }
                    } catch (Exception ignored) {
                    }
                }
            } catch (Exception e) {
                Log.warn("Failed to read command log file @: @", file, e.getMessage());
            }
        }
    }

    public void append(AgentLogEntry entry) {
        ExecutorService activeWriter;
        synchronized (this) {
            appendInMemory(entry);
            activeWriter = writer;
        }
        if (activeWriter != null && !activeWriter.isShutdown()) {
            activeWriter.execute(() -> writeToDisk(entry));
        } else {
            writeToDisk(entry);
        }
        for (Listener listener : listeners) {
            listener.onEntry(entry);
        }
    }

    public void clear() {
        ExecutorService activeWriter;
        synchronized (this) {
            entries.clear();
            activeWriter = writer;
        }
        if (activeWriter != null && !activeWriter.isShutdown()) {
            activeWriter.execute(this::deleteFiles);
        } else {
            deleteFiles();
        }
        for (Listener listener : listeners) {
            listener.onCleared();
        }
    }

    public void flush() {
        ExecutorService activeWriter;
        synchronized (this) {
            activeWriter = writer;
        }
        if (activeWriter == null || activeWriter.isShutdown()) {
            return;
        }
        try {
            Future<?> future = activeWriter.submit(() -> {
            });
            future.get(5, TimeUnit.SECONDS);
        } catch (Exception ignored) {
        }
    }

    public void close() {
        ExecutorService activeWriter;
        synchronized (this) {
            activeWriter = writer;
            writer = null;
        }
        if (activeWriter == null) {
            return;
        }
        activeWriter.shutdown();
        try {
            if (!activeWriter.awaitTermination(5, TimeUnit.SECONDS)) {
                activeWriter.shutdownNow();
            }
        } catch (InterruptedException e) {
            activeWriter.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    public synchronized List<AgentLogEntry> snapshot(int limit, long since) {
        List<AgentLogEntry> all = new ArrayList<>(entries);
        List<AgentLogEntry> filtered = new ArrayList<>();
        for (AgentLogEntry entry : all) {
            if (since <= 0 || entry.time() >= since) {
                filtered.add(entry);
            }
        }
        if (limit > 0 && filtered.size() > limit) {
            return new ArrayList<>(filtered.subList(filtered.size() - limit, filtered.size()));
        }
        return filtered;
    }

    public synchronized int size() {
        return entries.size();
    }

    public void addListener(Listener listener) {
        listeners.add(listener);
    }

    public void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    public File directory() {
        return directory;
    }

    public File activeFile() {
        return activeFile;
    }

    private void appendInMemory(AgentLogEntry entry) {
        entries.addLast(entry);
        while (entries.size() > MAX_ENTRIES) {
            entries.removeFirst();
        }
    }

    private synchronized void deleteFiles() {
        if (!directory.exists()) {
            return;
        }
        File[] files = directory.listFiles();
        if (files != null) {
            for (File file : files) {
                if (isLogFile(file)) {
                    file.delete();
                }
            }
        }
    }

    private synchronized void writeToDisk(AgentLogEntry entry) {
        try {
            if (!directory.exists()) {
                directory.mkdirs();
            }
            rotateIfNeeded();
            ObjectNode node = entry.toJson();
            String line = AgentApiJson.mapper().writeValueAsString(node) + "\n";
            try (Writer out = new OutputStreamWriter(new FileOutputStream(activeFile, true),
                    StandardCharsets.UTF_8)) {
                out.write(line);
            }
        } catch (Exception e) {
            Log.warn("Failed to append command log: @", e.getMessage());
        }
    }

    private void rotateIfNeeded() {
        if (!activeFile.exists() || activeFile.length() < MAX_FILE_BYTES) {
            return;
        }
        int lastRotated = MAX_FILES - 1;
        File oldest = rotatedFile(lastRotated);
        if (oldest.exists()) {
            oldest.delete();
        }
        for (int i = lastRotated - 1; i >= 1; i--) {
            File source = rotatedFile(i);
            if (source.exists()) {
                source.renameTo(rotatedFile(i + 1));
            }
        }
        activeFile.renameTo(rotatedFile(1));
    }

    private File rotatedFile(int index) {
        return new File(directory, "commands." + index + ".log");
    }

    private List<File> orderedFiles() {
        List<File> files = new ArrayList<>();
        for (int i = MAX_FILES - 1; i >= 1; i--) {
            files.add(rotatedFile(i));
        }
        files.add(activeFile);
        return files;
    }

    private boolean isLogFile(File file) {
        String name = file.getName();
        if ("commands.log".equals(name)) {
            return true;
        }
        return name.startsWith("commands.") && name.endsWith(".log");
    }
}
