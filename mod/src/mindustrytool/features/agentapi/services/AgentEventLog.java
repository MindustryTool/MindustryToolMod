package mindustrytool.features.agentapi.services;

import arc.Events;
import arc.func.Boolp;
import arc.func.Cons;
import arc.util.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import mindustry.Vars;
import mindustry.game.EventType.BlockBuildEndEvent;
import mindustry.game.EventType.BlockDestroyEvent;
import mindustry.game.EventType.BuildDamageEvent;
import mindustry.game.EventType.ClientChatEvent;
import mindustry.game.EventType.CoreChangeEvent;
import mindustry.game.EventType.GameOverEvent;
import mindustry.game.EventType.PlayerChatEvent;
import mindustry.game.EventType.StateChangeEvent;
import mindustry.game.EventType.UnitDestroyEvent;
import mindustry.game.EventType.WaveEvent;
import mindustry.game.EventType.WorldLoadEndEvent;
import mindustry.world.blocks.storage.CoreBlock;

public final class AgentEventLog {

    public static final int CAPACITY = 512;
    private static final long CORE_DAMAGE_COOLDOWN_MS = 2000L;

    private final Boolp enabled;
    private final EventRecord[] buffer = new EventRecord[CAPACITY];
    private final Cons<WaveEvent> waveListener = this::onWave;
    private final Cons<BlockDestroyEvent> blockDestroyListener = this::onBlockDestroy;
    private final Cons<BlockBuildEndEvent> blockBuildEndListener = this::onBlockBuildEnd;
    private final Cons<BuildDamageEvent> buildDamageListener = this::onBuildDamage;
    private final Cons<UnitDestroyEvent> unitDestroyListener = this::onUnitDestroy;
    private final Cons<StateChangeEvent> stateChangeListener = this::onStateChange;
    private final Cons<GameOverEvent> gameOverListener = this::onGameOver;
    private final Cons<CoreChangeEvent> coreChangeListener = this::onCoreChange;
    private final Cons<WorldLoadEndEvent> worldLoadListener = this::onWorldLoad;
    private final Cons<PlayerChatEvent> chatListener = this::onChat;
    private final Cons<ClientChatEvent> clientChatListener = this::onClientChat;

    private boolean started;
    private int writeIndex;
    private int size;
    private long nextSeq = 1L;
    private long lastCoreDamageMs;
    private long lastChatMs;
    private @Nullable String lastChatMessage;

    public AgentEventLog(Boolp enabled) {
        this.enabled = enabled;
    }

    public void start() {
        if (started) {
            return;
        }
        started = true;
        Events.on(WaveEvent.class, waveListener);
        Events.on(BlockDestroyEvent.class, blockDestroyListener);
        Events.on(BlockBuildEndEvent.class, blockBuildEndListener);
        Events.on(BuildDamageEvent.class, buildDamageListener);
        Events.on(UnitDestroyEvent.class, unitDestroyListener);
        Events.on(StateChangeEvent.class, stateChangeListener);
        Events.on(GameOverEvent.class, gameOverListener);
        Events.on(CoreChangeEvent.class, coreChangeListener);
        Events.on(WorldLoadEndEvent.class, worldLoadListener);
        Events.on(PlayerChatEvent.class, chatListener);
        Events.on(ClientChatEvent.class, clientChatListener);
    }

    public void stop() {
        if (!started) {
            return;
        }
        started = false;
        Events.remove(WaveEvent.class, waveListener);
        Events.remove(BlockDestroyEvent.class, blockDestroyListener);
        Events.remove(BlockBuildEndEvent.class, blockBuildEndListener);
        Events.remove(BuildDamageEvent.class, buildDamageListener);
        Events.remove(UnitDestroyEvent.class, unitDestroyListener);
        Events.remove(StateChangeEvent.class, stateChangeListener);
        Events.remove(GameOverEvent.class, gameOverListener);
        Events.remove(CoreChangeEvent.class, coreChangeListener);
        Events.remove(WorldLoadEndEvent.class, worldLoadListener);
        Events.remove(PlayerChatEvent.class, chatListener);
        Events.remove(ClientChatEvent.class, clientChatListener);
    }

    public synchronized void clear() {
        for (int i = 0; i < CAPACITY; i++) {
            buffer[i] = null;
        }
        writeIndex = 0;
        size = 0;
    }

    public synchronized void record(String type, String summary, Map<String, Object> data) {
        long seq = nextSeq++;
        buffer[writeIndex] = new EventRecord(seq, System.currentTimeMillis(), type, summary, data);
        writeIndex = (writeIndex + 1) % CAPACITY;
        if (size < CAPACITY) {
            size++;
        }
    }

    public synchronized Map<String, Object> query(long sinceSeq, @Nullable String typeFilter, int limit) {
        int cap = Math.max(1, Math.min(200, limit));
        String lowerType = typeFilter != null ? typeFilter.trim().toLowerCase(Locale.ROOT) : "";
        List<Map<String, Object>> events = new ArrayList<>();
        int start = size < CAPACITY ? 0 : writeIndex;
        for (int i = 0; i < size; i++) {
            EventRecord rec = buffer[(start + i) % CAPACITY];
            if (rec == null || rec.seq <= sinceSeq) {
                continue;
            }
            if (!lowerType.isEmpty() && !rec.type.toLowerCase(Locale.ROOT).equals(lowerType)) {
                continue;
            }
            if (events.size() >= cap) {
                break;
            }
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("seq", rec.seq);
            entry.put("timestamp", rec.timestamp);
            entry.put("type", rec.type);
            entry.put("summary", rec.summary);
            entry.put("data", rec.data);
            events.add(entry);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("latestSeq", nextSeq - 1L);
        result.put("count", events.size());
        result.put("events", events);
        return result;
    }

    private void onWave(WaveEvent event) {
        if (!enabled.get()) {
            return;
        }
        int wave = Vars.state != null ? Vars.state.wave : 0;
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("wave", wave);
        record("wave_start", "Wave " + wave + " started", data);
    }

    private void onBlockDestroy(BlockDestroyEvent event) {
        if (!enabled.get() || event.tile == null) {
            return;
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("x", event.tile.x);
        data.put("y", event.tile.y);
        data.put("block", event.tile.block() != null ? event.tile.block().name : "");
        data.put("team", event.tile.team() != null ? event.tile.team().name : "");
        record("block_destroy", "Block destroyed at " + event.tile.x + "," + event.tile.y, data);
    }

    private void onBuildDamage(BuildDamageEvent event) {
        if (!enabled.get() || event.build == null || !(event.build.block instanceof CoreBlock)) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastCoreDamageMs < CORE_DAMAGE_COOLDOWN_MS) {
            return;
        }
        lastCoreDamageMs = now;
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("x", event.build.tileX());
        data.put("y", event.build.tileY());
        data.put("team", event.build.team.name);
        data.put("health", event.build.health);
        data.put("maxHealth", event.build.maxHealth);
        record("core_damage", "Core damaged (" + event.build.team.name + ")", data);
    }

    private void onUnitDestroy(UnitDestroyEvent event) {
        if (!enabled.get() || event.unit == null) {
            return;
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("type", event.unit.type != null ? event.unit.type.name : "");
        data.put("team", event.unit.team != null ? event.unit.team.name : "");
        data.put("x", Math.round(event.unit.x));
        data.put("y", Math.round(event.unit.y));
        record("unit_destroy", "Unit destroyed: " + data.get("type"), data);
    }

    private void onStateChange(StateChangeEvent event) {
        if (!enabled.get()) {
            return;
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("from", event.from != null ? event.from.name() : "");
        data.put("to", event.to != null ? event.to.name() : "");
        record("state_change", data.get("from") + " -> " + data.get("to"), data);
    }

    private void onGameOver(GameOverEvent event) {
        if (!enabled.get()) {
            return;
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("winner", event.winner != null ? event.winner.name : "");
        record("game_over", "Game over; winner: " + data.get("winner"), data);
    }

    private void onCoreChange(CoreChangeEvent event) {
        if (!enabled.get() || event.core == null) {
            return;
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("x", event.core.tileX());
        data.put("y", event.core.tileY());
        data.put("team", event.core.team.name);
        record("core_change", "Core changed (" + event.core.team.name + ")", data);
    }

    private void onWorldLoad(WorldLoadEndEvent event) {
        if (!enabled.get()) {
            return;
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("map", Vars.state != null && Vars.state.map != null ? Vars.state.map.name() : "");
        data.put("width", Vars.world != null ? Vars.world.width() : 0);
        data.put("height", Vars.world != null ? Vars.world.height() : 0);
        record("world_load", "World loaded: " + data.get("map"), data);
    }

    private void onChat(PlayerChatEvent event) {
        if (!enabled.get()) {
            return;
        }
        String message = event.message != null ? event.message : "";
        if (isDuplicateChat(message)) {
            return;
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("sender", event.player != null ? event.player.name : "");
        data.put("message", message);
        record("chat", data.get("sender") + ": " + message, data);
    }

    private void onClientChat(ClientChatEvent event) {
        if (!enabled.get() || event.message == null || event.message.isEmpty()) {
            return;
        }
        if (isDuplicateChat(event.message)) {
            return;
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("sender", "local");
        data.put("message", event.message);
        record("chat", "local: " + event.message, data);
    }

    private boolean isDuplicateChat(String message) {
        long now = System.currentTimeMillis();
        boolean duplicate = message.equals(lastChatMessage) && now - lastChatMs < 200L;
        lastChatMessage = message;
        lastChatMs = now;
        return duplicate;
    }

    private void onBlockBuildEnd(BlockBuildEndEvent event) {
        if (!enabled.get() || event.tile == null) {
            return;
        }
        if (!event.breaking) {
            return;
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("x", event.tile.x);
        data.put("y", event.tile.y);
        data.put("team", event.team != null ? event.team.name : "");
        record("block_remove", "Block removed at " + event.tile.x + "," + event.tile.y, data);
    }

    private static final class EventRecord {
        final long seq;
        final long timestamp;
        final String type;
        final String summary;
        final Map<String, Object> data;

        EventRecord(long seq, long timestamp, String type, String summary, Map<String, Object> data) {
            this.seq = seq;
            this.timestamp = timestamp;
            this.type = type;
            this.summary = summary;
            this.data = data;
        }
    }
}
