package mindustrytool.features.agentapi.services;

import arc.Events;
import arc.func.Cons;
import arc.util.Strings;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import mindustry.game.EventType.ClientChatEvent;
import mindustry.game.EventType.PlayerChatEvent;

public final class AgentChatLog {

    public static final int MAX_ENTRIES = 500;

    private final ArrayDeque<Map<String, Object>> entries = new ArrayDeque<>();
    private final Cons<PlayerChatEvent> playerChatListener = this::onPlayerChat;
    private final Cons<ClientChatEvent> clientChatListener = this::onClientChat;
    private boolean registered;

    public synchronized void start() {
        if (registered) {
            return;
        }
        Events.on(PlayerChatEvent.class, playerChatListener);
        Events.on(ClientChatEvent.class, clientChatListener);
        registered = true;
    }

    public synchronized void stop() {
        if (!registered) {
            return;
        }
        Events.remove(PlayerChatEvent.class, playerChatListener);
        Events.remove(ClientChatEvent.class, clientChatListener);
        registered = false;
    }

    public synchronized List<Map<String, Object>> snapshot(int limit) {
        List<Map<String, Object>> list = new ArrayList<>(entries);
        int capped = limit <= 0 ? 100 : Math.min(limit, MAX_ENTRIES);
        if (list.size() > capped) {
            return new ArrayList<>(list.subList(list.size() - capped, list.size()));
        }
        return list;
    }

    public synchronized void clear() {
        entries.clear();
    }

    private void onPlayerChat(PlayerChatEvent event) {
        String author = event.player != null && event.player.name != null
                ? Strings.stripColors(event.player.name)
                : "";
        append("player", author, event.message != null ? event.message : "");
    }

    private void onClientChat(ClientChatEvent event) {
        append("client", "", event.message != null ? event.message : "");
    }

    private synchronized void append(String source, String author, String message) {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("time", System.currentTimeMillis());
        entry.put("source", source);
        entry.put("author", author);
        entry.put("message", message);
        entries.addLast(entry);
        while (entries.size() > MAX_ENTRIES) {
            entries.removeFirst();
        }
    }
}
