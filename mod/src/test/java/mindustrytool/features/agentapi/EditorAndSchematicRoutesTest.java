package mindustrytool.features.agentapi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import arc.math.geom.Point2;
import java.util.List;
import mindustrytool.features.agentapi.routes.DiagnosticRoutes;
import mindustrytool.features.agentapi.routes.EditorRoutes;
import mindustrytool.features.agentapi.routes.EventRoutes;
import mindustrytool.features.agentapi.routes.OverlayRoutes;
import mindustrytool.features.agentapi.routes.SchematicRoutes;
import mindustrytool.features.agentapi.routes.UiRoutes;
import mindustrytool.features.agentapi.server.AgentApiException;
import mindustrytool.features.agentapi.server.AgentApiRouter;
import mindustrytool.features.agentapi.services.AgentEventLog;
import mindustrytool.features.agentapi.services.AgentOverlayRenderer;
import mindustrytool.features.agentapi.services.MapEditorService;
import mindustrytool.features.agentapi.services.UiRefRegistry;
import mindustrytool.features.agentapi.services.VirtualCursorOverlay;
import org.junit.jupiter.api.Test;
import solim.test.ArcTestEnv;

class EditorAndSchematicRoutesTest extends ArcTestEnv {

    @Test
    void allNewRoutesRegisterWithoutDuplicatesAndExposeExpectedPaths() {
        AgentApiRouter router = new AgentApiRouter();
        VirtualCursorOverlay cursor = new VirtualCursorOverlay(() -> false);
        UiRefRegistry registry = new UiRefRegistry();
        MapEditorService editor = new MapEditorService(cursor);
        AgentOverlayRenderer overlay = new AgentOverlayRenderer(() -> false);
        AgentEventLog eventLog = new AgentEventLog(() -> false);

        new UiRoutes(registry, cursor).register(router);
        new EditorRoutes(editor).register(router);
        new SchematicRoutes().register(router);
        new OverlayRoutes(overlay).register(router);
        new DiagnosticRoutes().register(router);
        new EventRoutes(eventLog).register(router);

        assertNotNull(router.resolve("GET", "/ui/screen"));
        assertNotNull(router.resolve("POST", "/ui/click"));
        assertNotNull(router.resolve("POST", "/ui/move"));
        assertNotNull(router.resolve("POST", "/ui/drag"));
        assertNotNull(router.resolve("POST", "/ui/scroll"));
        assertNotNull(router.resolve("POST", "/ui/type"));
        assertNotNull(router.resolve("POST", "/ui/key"));
        assertNotNull(router.resolve("POST", "/ui/back"));

        assertNotNull(router.resolve("POST", "/editor/open"));
        assertNotNull(router.resolve("GET", "/editor/state"));
        assertNotNull(router.resolve("GET", "/editor/maps"));
        assertNotNull(router.resolve("POST", "/editor/save"));
        assertNotNull(router.resolve("POST", "/editor/resize"));
        assertNotNull(router.resolve("POST", "/editor/playtest"));
        assertNotNull(router.resolve("POST", "/editor/close"));
        assertNotNull(router.resolve("GET", "/editor/tiles"));
        assertNotNull(router.resolve("POST", "/editor/paint"));
        assertNotNull(router.resolve("POST", "/editor/erase"));
        assertNotNull(router.resolve("POST", "/editor/undo"));
        assertNotNull(router.resolve("POST", "/editor/redo"));
        assertNotNull(router.resolve("GET", "/editor/filters"));
        assertNotNull(router.resolve("POST", "/editor/filter"));
        assertNotNull(router.resolve("POST", "/editor/mirror"));
        assertNotNull(router.resolve("POST", "/editor/shift"));
        assertNotNull(router.resolve("GET", "/editor/meta"));
        assertNotNull(router.resolve("POST", "/editor/meta"));
        assertNotNull(router.resolve("GET", "/editor/rules"));
        assertNotNull(router.resolve("POST", "/editor/rules"));
        assertNotNull(router.resolve("GET", "/editor/waves"));
        assertNotNull(router.resolve("POST", "/editor/waves"));
        assertNotNull(router.resolve("POST", "/editor/camera"));
        assertNotNull(router.resolve("POST", "/editor/stamp"));
        assertNotNull(router.resolve("GET", "/editor/preview"));

        assertNotNull(router.resolve("GET", "/schematics"));
        assertNotNull(router.resolve("GET", "/schematics/read"));
        assertNotNull(router.resolve("POST", "/schematics/save"));
        assertNotNull(router.resolve("POST", "/schematics/place"));
        assertNotNull(router.resolve("POST", "/schematics/import"));
        assertNotNull(router.resolve("POST", "/schematics/export"));

        assertNotNull(router.resolve("POST", "/overlay/draw"));
        assertNotNull(router.resolve("POST", "/overlay/clear"));

        assertNotNull(router.resolve("GET", "/networks/power"));
        assertNotNull(router.resolve("GET", "/blocks/status"));

        assertNotNull(router.resolve("GET", "/events/recent"));
    }

    @Test
    void editorShapeGeometryComputesExpectedTilesAndEnforcesBounds() {
        List<Point2> line = MapEditorService.bresenhamLine(0, 0, 4, 0);
        assertEquals(5, line.size());
        assertEquals(0, line.get(0).x);
        assertEquals(4, line.get(4).x);

        List<Point2> filledRect = MapEditorService.rectTiles(2, 3, 4, 3, true);
        assertEquals(12, filledRect.size());

        List<Point2> outlineRect = MapEditorService.rectTiles(2, 3, 4, 3, false);
        assertEquals(10, outlineRect.size());

        List<Point2> circle = MapEditorService.circleTiles(10, 10, 2, true);
        assertEquals(13, circle.size());

        assertThrows(AgentApiException.class, () -> MapEditorService.rectTiles(0, 0, 200, 200, true));
        assertThrows(AgentApiException.class, () -> MapEditorService.circleTiles(0, 0, 200, true));
        assertTrue(MapEditorService.circleTiles(0, 0, 0, true).size() == 1);
    }
}
