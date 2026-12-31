package mindustrytool.features.agentapi.ai;

import arc.util.Nullable;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import mindustrytool.features.agentapi.server.AgentApiJson;

public final class PendingQuestion {

    public static final int MAX_QUESTIONS = 8;
    public static final int MAX_OPTIONS = 12;

    public static final class Item {
        public final String question;
        public final List<String> options;
        public final boolean multiSelect;

        public Item(String question, List<String> options, boolean multiSelect) {
            this.question = question;
            this.options = Collections.unmodifiableList(new ArrayList<>(options));
            this.multiSelect = multiSelect;
        }
    }

    public static final class Answer {
        public final String question;
        public final List<String> selected;
        public final String custom;

        public Answer(String question, List<String> selected, @Nullable String custom) {
            this.question = question;
            this.selected = Collections.unmodifiableList(new ArrayList<>(selected));
            this.custom = custom != null ? custom.trim() : "";
        }
    }

    public final List<Item> items;
    private final CompletableFuture<String> future = new CompletableFuture<>();

    public PendingQuestion(List<Item> items) {
        this.items = Collections.unmodifiableList(new ArrayList<>(items));
    }

    public static @Nullable PendingQuestion parse(@Nullable JsonNode args) {
        if (args == null || !args.isObject()) {
            return null;
        }
        JsonNode arr = args.get("questions");
        if (arr == null || !arr.isArray() || arr.size() == 0) {
            return null;
        }
        List<Item> parsed = new ArrayList<>();
        int count = Math.min(arr.size(), MAX_QUESTIONS);
        for (int i = 0; i < count; i++) {
            JsonNode q = arr.get(i);
            if (q == null || !q.isObject()) {
                continue;
            }
            String text = q.path("question").asText("").trim();
            if (text.isEmpty()) {
                continue;
            }
            boolean multi = q.path("is_multi_select").asBoolean(false);
            List<String> options = new ArrayList<>();
            JsonNode opts = q.get("options");
            if (opts != null && opts.isArray()) {
                int optCount = Math.min(opts.size(), MAX_OPTIONS);
                for (int j = 0; j < optCount; j++) {
                    String opt = opts.get(j).asText("").trim();
                    if (!opt.isEmpty()) {
                        options.add(opt);
                    }
                }
            }
            parsed.add(new Item(text, options, multi));
        }
        return parsed.isEmpty() ? null : new PendingQuestion(parsed);
    }

    public void submit(List<Answer> answers) {
        if (future.isDone()) {
            return;
        }
        ObjectNode root = AgentApiJson.nodes().objectNode();
        root.put("cancelled", false);
        ArrayNode arr = root.putArray("answers");
        for (Answer answer : answers) {
            ObjectNode entry = arr.addObject();
            entry.put("question", answer.question);
            ArrayNode selectedArr = entry.putArray("selected");
            for (String choice : answer.selected) {
                selectedArr.add(choice);
            }
            if (!answer.custom.isEmpty()) {
                entry.put("custom", answer.custom);
            }
        }
        try {
            future.complete(AgentApiJson.mapper().writeValueAsString(root));
        } catch (Exception e) {
            future.complete("{\"cancelled\":false,\"answers\":[]}");
        }
    }

    public void cancel() {
        future.complete("{\"cancelled\":true}");
    }

    public boolean isDone() {
        return future.isDone();
    }

    public String awaitResult() {
        try {
            return future.get();
        } catch (Exception e) {
            cancel();
            return "{\"cancelled\":true}";
        }
    }
}
