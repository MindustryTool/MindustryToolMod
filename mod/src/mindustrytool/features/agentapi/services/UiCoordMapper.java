package mindustrytool.features.agentapi.services;

import arc.Core;
import arc.math.geom.Vec2;

public final class UiCoordMapper {

    public static final String MODE_SCREEN = "screen";
    public static final String MODE_SCENE = "scene";

    private UiCoordMapper() {
    }

    public static String normalizeMode(String raw) {
        return MODE_SCENE.equalsIgnoreCase(raw) ? MODE_SCENE : MODE_SCREEN;
    }

    public static float screenWidth() {
        if (Core.graphics != null && Core.graphics.getBackBufferWidth() > 0) {
            return Core.graphics.getBackBufferWidth();
        }
        return Core.scene != null ? Core.scene.getWidth() : 0f;
    }

    public static float screenHeight() {
        if (Core.graphics != null && Core.graphics.getBackBufferHeight() > 0) {
            return Core.graphics.getBackBufferHeight();
        }
        return Core.scene != null ? Core.scene.getHeight() : 0f;
    }

    public static float stageWidth() {
        return Core.scene != null ? Core.scene.getWidth() : screenWidth();
    }

    public static float stageHeight() {
        return Core.scene != null ? Core.scene.getHeight() : screenHeight();
    }

    public static Vec2 toStage(float x, float y, String coordMode, Vec2 out) {
        out.set(x, y);
        if (MODE_SCENE.equalsIgnoreCase(coordMode) || Core.scene == null) {
            return out;
        }
        if (Core.scene.getViewport() != null) {
            float viewportHeight = Core.scene.getViewport().getScreenHeight();
            out.set(x, viewportHeight - y);
            return Core.scene.screenToStageCoordinates(out);
        }
        return out.set(x, stageHeight() - y);
    }

    public static Vec2 toOutput(float stageX, float stageY, String coordMode, Vec2 out) {
        out.set(stageX, stageY);
        if (MODE_SCENE.equalsIgnoreCase(coordMode) || Core.scene == null) {
            return out;
        }
        if (Core.scene.getViewport() != null) {
            return Core.scene.stageToScreenCoordinates(out);
        }
        return out.set(stageX, stageHeight() - stageY);
    }

    public static Vec2 worldToOutput(float worldX, float worldY, String coordMode, Vec2 out) {
        if (Core.camera == null) {
            return out.set(worldX, worldY);
        }
        out.set(worldX, worldY);
        Core.camera.project(out);
        if (MODE_SCENE.equalsIgnoreCase(coordMode)) {
            float scaleX = screenWidth() > 0f ? stageWidth() / screenWidth() : 1f;
            float scaleY = screenHeight() > 0f ? stageHeight() / screenHeight() : 1f;
            return out.set(out.x * scaleX, out.y * scaleY);
        }
        return out.set(out.x, screenHeight() - out.y);
    }
}
