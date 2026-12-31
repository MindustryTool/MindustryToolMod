package mindustrytool.features.agentapi.services;

import arc.Events;
import arc.func.Boolp;
import arc.util.Nullable;
import java.util.LinkedHashMap;
import java.util.Map;
import mindustry.Vars;
import mindustry.game.EventType.ResetEvent;
import mindustry.game.EventType.Trigger;
import mindustry.gen.Player;
import mindustry.gen.Unit;
import mindustrytool.features.agentapi.server.AgentApiException;

public final class PlayerInputOverride {

    public static final int DEFAULT_TICKS = 3;
    public static final int MAX_TICKS = 600;

    private final Boolp enabled;
    private boolean registered;
    private int remainingTicks;
    private boolean hasAim;
    private float aimX;
    private float aimY;
    private boolean hasShooting;
    private boolean shooting;

    public PlayerInputOverride(Boolp enabled) {
        this.enabled = enabled;
    }

    public void register() {
        if (registered) {
            return;
        }
        registered = true;
        Events.run(Trigger.beforeGameUpdate, this::onBeforeGameUpdate);
        Events.on(ResetEvent.class, event -> clear());
    }

    public boolean isActive() {
        return remainingTicks > 0;
    }

    public void clear() {
        remainingTicks = 0;
        hasAim = false;
        hasShooting = false;
        shooting = false;
    }

    public Map<String, Object> apply(@Nullable Float x, @Nullable Float y, @Nullable Integer tileX,
            @Nullable Integer tileY, @Nullable Boolean shootingValue, @Nullable Integer ticks,
            boolean clearRequested) {
        TileMapper.requireGame();
        if (Vars.player == null) {
            throw AgentApiException.unavailable("No local player available");
        }
        if (clearRequested) {
            clear();
            return snapshot();
        }
        if ((x != null) != (y != null)) {
            throw AgentApiException.badRequest("Provide both 'x' and 'y'");
        }
        if ((tileX != null) != (tileY != null)) {
            throw AgentApiException.badRequest("Provide both 'tileX' and 'tileY'");
        }
        if (x != null && tileX != null) {
            throw AgentApiException.badRequest("Provide either {x,y} or {tileX,tileY}, not both");
        }

        boolean hadState = remainingTicks > 0;
        if (x != null && y != null) {
            hasAim = true;
            aimX = x;
            aimY = y;
        } else if (tileX != null && tileY != null) {
            hasAim = true;
            aimX = tileX * Vars.tilesize;
            aimY = tileY * Vars.tilesize;
        } else if (!hadState) {
            hasAim = false;
        }

        if (shootingValue != null) {
            hasShooting = true;
            shooting = shootingValue;
        } else if (!hadState) {
            hasShooting = false;
        }

        if (!hasAim && !hasShooting) {
            throw AgentApiException.badRequest("Provide aim coordinates, shooting, or clear=true");
        }

        int resolvedTicks = ticks != null ? ticks : DEFAULT_TICKS;
        if (resolvedTicks < 1 || resolvedTicks > MAX_TICKS) {
            throw AgentApiException.badRequest("Field 'ticks' must be between 1 and " + MAX_TICKS);
        }
        remainingTicks = resolvedTicks;
        applyToPlayer();
        return snapshot();
    }

    public Map<String, Object> snapshot() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("active", remainingTicks > 0);
        result.put("remainingTicks", remainingTicks);
        result.put("hasAim", hasAim);
        result.put("x", hasAim ? aimX : null);
        result.put("y", hasAim ? aimY : null);
        result.put("hasShooting", hasShooting);
        result.put("shooting", hasShooting ? shooting : null);
        result.put("player", WorldMutationService.playerState());
        return result;
    }

    void tickForTest() {
        onBeforeGameUpdate();
    }

    private void onBeforeGameUpdate() {
        if (!enabled.get()) {
            return;
        }
        if (remainingTicks <= 0) {
            return;
        }
        if (Vars.state == null || !Vars.state.isGame() || Vars.state.isPaused()) {
            return;
        }
        applyToPlayer();
        remainingTicks--;
        if (remainingTicks <= 0) {
            clear();
        }
    }

    private void applyToPlayer() {
        Player player = Vars.player;
        if (player == null) {
            return;
        }
        Unit unit = player.unit();
        if (hasAim) {
            player.mouseX = aimX;
            player.mouseY = aimY;
            if (unit != null && !unit.dead()) {
                unit.aim(aimX, aimY, true);
            }
        }
        if (hasShooting) {
            player.shooting = shooting;
            if (unit != null && !unit.dead()) {
                unit.controlWeapons(true, shooting);
            }
        }
    }
}
