package mindustrytool.features.agentapi.services;

import arc.Core;
import arc.math.Mathf;
import arc.util.Time;
import java.util.LinkedHashMap;
import java.util.Map;
import mindustry.Vars;
import mindustry.core.GameState.State;
import mindustrytool.features.agentapi.server.AgentApiException;

public final class TickStepper {

    public static final int MAX_STEP_TICKS = 3600;
    public static final long MAX_WAIT_MS = 60_000L;
    public static final float MIN_SPEED = 0.0625f;
    public static final float MAX_SPEED = 16f;

    private float speedMultiplier = 1f;
    private boolean customSpeedActive;

    public float speed() {
        return speedMultiplier;
    }

    public Map<String, Object> setPaused(boolean paused) {
        TileMapper.requireGame();
        Vars.state.set(paused ? State.paused : State.playing);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("paused", Vars.state.isPaused());
        result.put("tick", Vars.state.tick);
        return result;
    }

    public Map<String, Object> setSpeed(float multiplier) {
        if (Float.isNaN(multiplier) || Float.isInfinite(multiplier) || multiplier <= 0f) {
            throw AgentApiException.badRequest("Field 'multiplier' must be a positive number");
        }
        float clamped = Mathf.clamp(multiplier, MIN_SPEED, MAX_SPEED);
        speedMultiplier = clamped;
        customSpeedActive = Math.abs(clamped - 1f) > 0.0001f;
        applySpeedProvider();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("speed", speedMultiplier);
        return result;
    }

    public Map<String, Object> step(int ticks) {
        TileMapper.requireGame();
        if (ticks < 1 || ticks > MAX_STEP_TICKS) {
            throw AgentApiException.badRequest("Field 'ticks' must be between 1 and " + MAX_STEP_TICKS);
        }
        if (!Vars.state.isPaused()) {
            Vars.state.set(State.paused);
        }
        double startTick = Vars.state.tick;
        Time.setDeltaProvider(() -> 1f);
        try {
            Vars.state.set(State.playing);
            for (int i = 0; i < ticks; i++) {
                Vars.logic.update();
            }
        } finally {
            Vars.state.set(State.paused);
            restoreProvider();
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("stepped", ticks);
        result.put("startTick", startTick);
        result.put("tick", Vars.state.tick);
        result.put("paused", Vars.state.isPaused());
        return result;
    }

    public void resetProvider() {
        speedMultiplier = 1f;
        if (customSpeedActive) {
            customSpeedActive = false;
            restoreDefaultProvider();
        }
    }

    private void applySpeedProvider() {
        if (!customSpeedActive) {
            restoreDefaultProvider();
            return;
        }
        float factor = speedMultiplier;
        Time.setDeltaProvider(() -> {
            float result = Core.graphics.getDeltaTime() * 60f * factor;
            return (Float.isNaN(result) || Float.isInfinite(result)) ? 1f : Mathf.clamp(result, 0.0001f, 8f);
        });
    }

    private void restoreProvider() {
        if (customSpeedActive) {
            applySpeedProvider();
        } else {
            restoreDefaultProvider();
        }
    }

    private void restoreDefaultProvider() {
        Time.setDeltaProvider(() -> {
            float result = Core.graphics.getDeltaTime() * 60f;
            return (Float.isNaN(result) || Float.isInfinite(result))
                    ? 1f
                    : Mathf.clamp(result, 0.0001f, Vars.maxDeltaClient);
        });
    }
}
