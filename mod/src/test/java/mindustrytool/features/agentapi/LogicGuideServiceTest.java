package mindustrytool.features.agentapi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import mindustrytool.features.agentapi.server.AgentApiException;
import mindustrytool.features.agentapi.server.AgentApiJson;
import mindustrytool.features.agentapi.services.LogicGuideService;
import org.junit.jupiter.api.Test;
import solim.test.ArcTestEnv;

class LogicGuideServiceTest extends ArcTestEnv {

    @Test
    void overviewIsCompactIncludesLiveLimitsAndOmitsFullWorldDetailsByDefault() throws Exception {
        Map<String, Object> overview = LogicGuideService.query(null, null, false);
        String json = AgentApiJson.mapper().writeValueAsString(overview);
        assertTrue(json.length() < 6500, "Overview should stay compact: " + json.length());
        assertTrue(overview.containsKey("limits"));
        assertTrue(overview.containsKey("basics"));
        assertTrue(overview.containsKey("constraints"));
        assertTrue(overview.containsKey("debug"));
        assertTrue(overview.containsKey("instructions"));
        assertTrue(overview.containsKey("worldOps"));
        assertFalse(overview.containsKey("worldInstructions"));

        Map<String, Object> withWorld = LogicGuideService.query("overview", null, true);
        assertTrue(withWorld.containsKey("worldInstructions"));
    }

    @Test
    void singleInstructionReturnsLiveEnumsAndRejectsUnknownNames() {
        Map<String, Object> draw = LogicGuideService.query(null, "draw", false);
        assertEquals("draw", draw.get("name"));
        assertTrue(draw.containsKey("example"));
        assertTrue(draw.containsKey("enums"));

        JsonNode opNode = AgentApiJson.mapper().valueToTree(LogicGuideService.query(null, "op", false));
        String opsJson = opNode.path("enums").path("ops").toString();
        assertTrue(opsJson.contains("\"add\""));
        assertTrue(opsJson.contains("\"sin\""));

        assertThrows(AgentApiException.class, () -> LogicGuideService.query(null, "doesnotexist", false));
        assertThrows(AgentApiException.class, () -> LogicGuideService.query("badsection", null, false));
        assertTrue(LogicGuideService.query("blocks", null, false).containsKey("blocks"));
    }
}
