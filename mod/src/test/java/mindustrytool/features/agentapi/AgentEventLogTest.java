package mindustrytool.features.agentapi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import arc.Events;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import mindustry.game.EventType.WaveEvent;
import mindustrytool.features.agentapi.services.AgentEventLog;
import org.junit.jupiter.api.Test;
import solim.test.ArcTestEnv;

class AgentEventLogTest extends ArcTestEnv {

    @Test
    @SuppressWarnings("unchecked")
    void ringBufferWrapsSupportsDeltaSinceAndFiltersByType() {
        AtomicBoolean enabled = new AtomicBoolean(true);
        AgentEventLog log = new AgentEventLog(enabled::get);

        for (int i = 0; i < AgentEventLog.CAPACITY + 20; i++) {
            String type = i % 2 == 0 ? "wave_start" : "chat";
            log.record(type, "msg " + i, Collections.singletonMap("i", i));
        }

        Map<String, Object> full = log.query(0L, null, 200);
        long latest = ((Number) full.get("latestSeq")).longValue();
        assertEquals(AgentEventLog.CAPACITY + 20L, latest);

        List<Map<String, Object>> events = (List<Map<String, Object>>) full.get("events");
        assertEquals(200, events.size());
        assertEquals(21L, ((Number) events.get(0).get("seq")).longValue());

        Map<String, Object> delta = log.query(latest - 3L, null, 50);
        List<Map<String, Object>> deltaEvents = (List<Map<String, Object>>) delta.get("events");
        assertEquals(3, deltaEvents.size());

        Map<String, Object> filtered = log.query(latest - 10L, "chat", 50);
        List<Map<String, Object>> chatEvents = (List<Map<String, Object>>) filtered.get("events");
        assertEquals(5, chatEvents.size());
        assertTrue(chatEvents.stream().allMatch(e -> "chat".equals(e.get("type"))));

        log.clear();
        assertEquals(0, ((Number) log.query(0L, null, 50).get("count")).intValue());
    }

    @Test
    void lifecycleGatesWhenDisabledAndUnsubscribesOnStop() {
        AtomicBoolean enabled = new AtomicBoolean(false);
        AgentEventLog log = new AgentEventLog(enabled::get);
        log.start();
        try {
            Events.fire(new WaveEvent());
            assertEquals(0, ((Number) log.query(0L, null, 10).get("count")).intValue());

            enabled.set(true);
            Events.fire(new WaveEvent());
            assertEquals(1, ((Number) log.query(0L, null, 10).get("count")).intValue());
        } finally {
            log.stop();
        }
        Events.fire(new WaveEvent());
        assertEquals(1, ((Number) log.query(0L, null, 10).get("count")).intValue());
    }
}
