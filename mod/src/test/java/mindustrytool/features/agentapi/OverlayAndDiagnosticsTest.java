package mindustrytool.features.agentapi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import arc.graphics.Color;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import mindustrytool.features.agentapi.server.AgentApiException;
import mindustrytool.features.agentapi.server.AgentApiJson;
import mindustrytool.features.agentapi.services.AgentOverlayRenderer;
import org.junit.jupiter.api.Test;
import solim.test.ArcTestEnv;

class OverlayAndDiagnosticsTest extends ArcTestEnv {

    @Test
    void overlayBoundsCapacityExpiresTtlAndKeepsPersistent() {
        AgentOverlayRenderer renderer = new AgentOverlayRenderer(() -> true);

        ArrayNode persistentItems = AgentApiJson.nodes().arrayNode();
        ObjectNode box = persistentItems.addObject();
        box.put("type", "box");
        box.put("x", 10);
        box.put("y", 20);
        box.put("w", 30);
        box.put("h", 40);
        box.put("color", "accent");
        renderer.draw("keep", AgentOverlayRenderer.SPACE_WORLD, persistentItems, 0f, false);

        ArrayNode tempItems = AgentApiJson.nodes().arrayNode();
        ObjectNode label = tempItems.addObject();
        label.put("type", "label");
        label.put("x", 50);
        label.put("y", 60);
        label.put("text", "Hello");
        label.put("color", "#ff5500");
        renderer.draw("temp", AgentOverlayRenderer.SPACE_SCREEN, tempItems, 10f, false);

        assertEquals(2, renderer.activeCount());

        renderer.tickForTest(5f);
        assertEquals(2, renderer.activeCount());

        renderer.tickForTest(5.5f);
        assertEquals(1, renderer.activeCount());

        renderer.clear("keep", AgentOverlayRenderer.SPACE_WORLD);
        assertEquals(0, renderer.activeCount());

        ArrayNode overflow = AgentApiJson.nodes().arrayNode();
        for (int i = 0; i < AgentOverlayRenderer.MAX_ANNOTATIONS + 15; i++) {
            ObjectNode circle = overflow.addObject();
            circle.put("type", "circle");
            circle.put("x", i);
            circle.put("y", i);
            circle.put("radius", 4);
        }
        renderer.draw("bulk", AgentOverlayRenderer.SPACE_WORLD, overflow, 0f, false);
        assertEquals(AgentOverlayRenderer.MAX_ANNOTATIONS, renderer.activeCount());

        assertThrows(AgentApiException.class, () -> AgentOverlayRenderer.parseColor("not-a-color-xyz", new Color()));

        renderer.clear();
        ArrayNode badBatch = AgentApiJson.nodes().arrayNode();
        ObjectNode good = badBatch.addObject();
        good.put("type", "circle");
        good.put("x", 1);
        good.put("y", 2);
        good.put("radius", 3);
        ObjectNode bad = badBatch.addObject();
        bad.put("type", "pyramid");
        bad.put("x", 1);
        bad.put("y", 2);
        assertThrows(AgentApiException.class,
                () -> renderer.draw("atomic", AgentOverlayRenderer.SPACE_WORLD, badBatch, 0f, false));
        assertEquals(0, renderer.activeCount());
    }
}
