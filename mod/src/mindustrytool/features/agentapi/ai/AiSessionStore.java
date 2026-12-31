package mindustrytool.features.agentapi.ai;

import arc.util.Log;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import mindustrytool.features.agentapi.server.AgentApiJson;

public final class AiSessionStore {

    public static final int MAX_STORED_MESSAGES = 200;
    public static final int SUMMARIZE_THRESHOLD_CHARS = 200_000;
    public static final int KEEP_RECENT_MESSAGES = 200;

    private final File sessionFile;
    private final List<AiChatMessage> messages = new ArrayList<>();
    private String summary = "";
    private long sequence = 1L;

    public AiSessionStore(File agentDir) {
        this.sessionFile = new File(agentDir, "session.json");
    }

    public synchronized String nextId() {
        return "m" + System.currentTimeMillis() + "_" + (sequence++);
    }

    public synchronized void load() {
        messages.clear();
        summary = "";
        if (!sessionFile.exists() || !sessionFile.isFile()) {
            return;
        }
        try (InputStreamReader reader = new InputStreamReader(new FileInputStream(sessionFile),
                StandardCharsets.UTF_8)) {
            JsonNode root = AgentApiJson.mapper().readTree(reader);
            if (root == null || !root.isObject()) {
                return;
            }
            summary = root.path("summary").asText("");
            JsonNode arr = root.get("messages");
            if (arr != null && arr.isArray()) {
                for (JsonNode item : arr) {
                    AiChatMessage msg = AiChatMessage.fromJson(item);
                    if (msg != null) {
                        messages.add(msg);
                    }
                }
            }
            trimToMaxStored();
        } catch (Exception e) {
            Log.warn("Failed to load AI agent session: @", e.getMessage());
        }
    }

    public synchronized void save() {
        trimToMaxStored();
        File parent = sessionFile.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            return;
        }
        ObjectNode root = AgentApiJson.nodes().objectNode();
        root.put("version", 1);
        root.put("summary", summary);
        root.put("updatedAt", System.currentTimeMillis());
        ArrayNode arr = root.putArray("messages");
        for (AiChatMessage msg : messages) {
            arr.add(msg.toJson(false));
        }
        File temp = new File(sessionFile.getParentFile(), "session.json.tmp");
        try (OutputStreamWriter writer = new OutputStreamWriter(new FileOutputStream(temp), StandardCharsets.UTF_8)) {
            AgentApiJson.mapper().writeValue(writer, root);
        } catch (Exception e) {
            temp.delete();
            Log.warn("Failed to write AI agent session: @", e.getMessage());
            return;
        }
        if (sessionFile.exists() && !sessionFile.delete()) {
            Log.warn("Failed to replace old AI agent session file");
        }
        if (!temp.renameTo(sessionFile)) {
            Log.warn("Failed to finalize AI agent session file");
            temp.delete();
        }
    }

    public synchronized void addMessage(AiChatMessage message) {
        messages.add(message);
        trimToMaxStored();
    }

    public synchronized void removeTrailingErrors() {
        while (!messages.isEmpty() && "error".equals(messages.get(messages.size() - 1).role)) {
            messages.remove(messages.size() - 1);
        }
    }

    public synchronized void applySummary(String nextSummary, int pruneCount) {
        summary = nextSummary != null ? nextSummary.trim() : "";
        int safeCount = Math.max(0, Math.min(pruneCount, messages.size()));
        if (safeCount > 0) {
            messages.subList(0, safeCount).clear();
        }
        save();
    }

    public synchronized void clear() {
        messages.clear();
        summary = "";
        if (sessionFile.exists()) {
            sessionFile.delete();
        }
    }

    public synchronized List<AiChatMessage> snapshot() {
        return Collections.unmodifiableList(new ArrayList<>(messages));
    }

    public synchronized String summary() {
        return summary;
    }

    public synchronized int estimatedContextChars() {
        int total = summary.length();
        for (AiChatMessage msg : messages) {
            if (!"error".equals(msg.role)) {
                total += msg.approxChars();
            }
        }
        return total;
    }

    public synchronized boolean needsSummarization() {
        return messages.size() > KEEP_RECENT_MESSAGES + 2
                && estimatedContextChars() > SUMMARIZE_THRESHOLD_CHARS;
    }

    public synchronized int summarizeCutIndex() {
        int target = messages.size() - KEEP_RECENT_MESSAGES;
        if (target <= 0) {
            return 0;
        }
        while (target > 0 && "tool".equals(messages.get(target).role)) {
            target--;
        }
        return target;
    }

    public File file() {
        return sessionFile;
    }

    private void trimToMaxStored() {
        while (messages.size() > MAX_STORED_MESSAGES) {
            messages.remove(0);
        }
    }
}
