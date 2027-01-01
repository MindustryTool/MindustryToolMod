package mindustrytool.features.agentapi.services;

import arc.Core;
import arc.Events;
import arc.func.Boolp;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Fill;
import arc.graphics.g2d.GlyphLayout;
import arc.graphics.g2d.Lines;
import arc.math.Mat;
import arc.math.Mathf;
import arc.scene.ui.layout.Scl;
import arc.util.Nullable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import mindustry.game.EventType.Trigger;
import mindustry.graphics.Pal;
import mindustry.ui.Fonts;
import mindustrytool.features.agentapi.server.AgentApiException;

public final class VirtualCursorOverlay {

    public static final float IDLE_FADE_DELAY_SEC = 10f;
    public static final float FADE_IN_SEC = 0.12f;
    public static final float FADE_OUT_SEC = 0.6f;
    public static final long DEFAULT_GLIDE_MS = 300L;
    public static final float RIPPLE_DURATION_SEC = 0.35f;
    private static final int MAX_LABEL_CHARS = 28;
    private static final float CURSOR_SIZE = 18f;

    private final Boolp enabled;
    private final Mat previousProj = new Mat();
    private final Color workColor = new Color();
    private final Color outlineColor = new Color(0.08f, 0.08f, 0.11f, 1f);
    private final Color bgColor = new Color(0.08f, 0.1f, 0.14f, 0.88f);
    private final Color textColor = new Color(1f, 1f, 1f, 1f);
    private final GlyphLayout layout = new GlyphLayout();
    private final AtomicInteger generation = new AtomicInteger();

    private boolean registered;
    private boolean initialized;
    private float currentX;
    private float currentY;
    private float startX;
    private float startY;
    private float targetX;
    private float targetY;
    private float glideElapsed;
    private float glideDuration;
    private boolean gliding;
    private float alpha;
    private float idleSeconds;
    private float rippleElapsed = RIPPLE_DURATION_SEC;
    private float rippleX;
    private float rippleY;
    private @Nullable String label;
    private float labelWidth;
    private float labelHeight;
    private boolean labelMeasured;
    private long lastNanoTime;
    private long lastRenderedFrame = -1L;
    private @Nullable PendingArrival pendingArrival;

    public VirtualCursorOverlay(Boolp enabled) {
        this.enabled = enabled;
    }

    public void register() {
        if (registered) {
            return;
        }
        registered = true;
        Events.run(Trigger.uiDrawEnd, this::onUiDrawEnd);
    }

    public void clear() {
        generation.incrementAndGet();
        PendingArrival pending = pendingArrival;
        pendingArrival = null;
        if (pending != null) {
            pending.cancel(AgentApiException.unavailable("Agent API disabled"));
        }
        gliding = false;
        alpha = 0f;
        idleSeconds = IDLE_FADE_DELAY_SEC + FADE_OUT_SEC;
        rippleElapsed = RIPPLE_DURATION_SEC;
        label = null;
        labelMeasured = false;
    }

    public void moveAndWait(float stageX, float stageY, long durationMs, @Nullable String nextLabel,
            boolean animate, long timeoutMs) throws Exception {
        if (!enabled.get()) {
            throw AgentApiException.unavailable("Agent API disabled");
        }
        int token = generation.incrementAndGet();
        PendingArrival arrival = new PendingArrival(token);
        if (Core.app != null) {
            Core.app.post(() -> beginMove(stageX, stageY, durationMs, nextLabel, animate, arrival));
        } else {
            beginMove(stageX, stageY, durationMs, nextLabel, animate, arrival);
        }
        arrival.await(timeoutMs);
    }

    public void pulseClick(float stageX, float stageY) {
        rippleX = stageX;
        rippleY = stageY;
        rippleElapsed = 0f;
        idleSeconds = 0f;
    }

    public void showAtImmediate(float stageX, float stageY, @Nullable String nextLabel) {
        initialized = true;
        currentX = stageX;
        currentY = stageY;
        startX = stageX;
        startY = stageY;
        targetX = stageX;
        targetY = stageY;
        gliding = false;
        alpha = 1f;
        idleSeconds = 0f;
        updateLabel(nextLabel);
    }

    public float currentX() {
        return currentX;
    }

    public float currentY() {
        return currentY;
    }

    public float alpha() {
        return alpha;
    }

    public boolean isGliding() {
        return gliding;
    }

    public float rippleElapsed() {
        return rippleElapsed;
    }

    public void tickForTest(float dtSeconds) {
        advance(dtSeconds);
    }

    private void beginMove(float stageX, float stageY, long durationMs, @Nullable String nextLabel,
            boolean animate, PendingArrival arrival) {
        if (!enabled.get()) {
            arrival.cancel(AgentApiException.unavailable("Agent API disabled"));
            return;
        }
        if (arrival.token != generation.get()) {
            arrival.complete();
            return;
        }
        PendingArrival previous = pendingArrival;
        pendingArrival = null;
        if (previous != null) {
            previous.complete();
        }
        if (!initialized) {
            initialized = true;
            currentX = Core.scene != null ? Core.scene.getWidth() * 0.5f : stageX;
            currentY = Core.scene != null ? Core.scene.getHeight() * 0.5f : stageY;
        }
        updateLabel(nextLabel);
        idleSeconds = 0f;
        startX = currentX;
        startY = currentY;
        targetX = stageX;
        targetY = stageY;
        float distance = Mathf.dst(startX, startY, targetX, targetY);
        if (!animate || durationMs <= 0L || distance < 1f) {
            currentX = targetX;
            currentY = targetY;
            gliding = false;
            alpha = 1f;
            arrival.complete();
            return;
        }
        glideElapsed = 0f;
        glideDuration = Math.max(0.05f, durationMs * 0.001f);
        gliding = true;
        pendingArrival = arrival;
    }

    private void updateLabel(@Nullable String nextLabel) {
        if (nextLabel == null) {
            label = null;
            labelMeasured = false;
            return;
        }
        String trimmed = nextLabel.trim();
        if (trimmed.isEmpty()) {
            label = null;
            labelMeasured = false;
            return;
        }
        label = trimmed.length() <= MAX_LABEL_CHARS ? trimmed : trimmed.substring(0, MAX_LABEL_CHARS - 3) + "...";
        labelMeasured = false;
    }

    private void onUiDrawEnd() {
        renderNow();
    }

    public void renderNow() {
        if (!enabled.get()) {
            return;
        }
        long frameId = Core.graphics != null ? Core.graphics.getFrameId() : -1L;
        if (frameId >= 0L && frameId == lastRenderedFrame) {
            return;
        }
        lastRenderedFrame = frameId;
        float dt = computeDelta();
        advance(dt);
        if (alpha <= 0.005f || Core.scene == null) {
            return;
        }
        render();
    }

    private float computeDelta() {
        long now = System.nanoTime();
        float dt;
        if (lastNanoTime == 0L) {
            dt = Core.graphics != null ? Core.graphics.getDeltaTime() : 1f / 60f;
        } else {
            dt = (now - lastNanoTime) * 1.0e-9f;
        }
        lastNanoTime = now;
        return Mathf.clamp(dt, 0f, 0.1f);
    }

    private void advance(float dt) {
        if (gliding) {
            idleSeconds = 0f;
            alpha = Math.min(1f, alpha + dt / FADE_IN_SEC);
            glideElapsed += dt;
            float progress = Math.min(1f, glideElapsed / glideDuration);
            float inv = 1f - progress;
            float eased = 1f - inv * inv * inv;
            currentX = startX + (targetX - startX) * eased;
            currentY = startY + (targetY - startY) * eased;
            if (progress >= 1f) {
                currentX = targetX;
                currentY = targetY;
                gliding = false;
                PendingArrival arrival = pendingArrival;
                pendingArrival = null;
                if (arrival != null) {
                    arrival.complete();
                }
            }
        } else if (alpha > 0f) {
            idleSeconds += dt;
            if (idleSeconds <= IDLE_FADE_DELAY_SEC) {
                alpha = Math.min(1f, alpha + dt / FADE_IN_SEC);
            } else {
                float fadeProgress = (idleSeconds - IDLE_FADE_DELAY_SEC) / FADE_OUT_SEC;
                alpha = Math.max(0f, 1f - fadeProgress);
            }
        }
        if (rippleElapsed < RIPPLE_DURATION_SEC) {
            rippleElapsed = Math.min(RIPPLE_DURATION_SEC, rippleElapsed + dt);
        }
    }

    private void render() {
        Draw.flush();
        previousProj.set(Draw.proj());
        Draw.proj(Core.scene.getCamera());

        float scale = Scl.scl(1f);
        float size = CURSOR_SIZE * scale;

        if (rippleElapsed < RIPPLE_DURATION_SEC) {
            float rp = rippleElapsed / RIPPLE_DURATION_SEC;
            float inv = 1f - rp;
            float radius = (6f + 22f * (1f - inv * inv)) * scale;
            workColor.set(Pal.accent).a(inv * alpha * 0.9f);
            Draw.color(workColor);
            Lines.stroke(2.2f * scale);
            Lines.circle(rippleX, rippleY, radius);
        }

        float tipX = currentX;
        float tipY = currentY;
        float x1 = tipX + size * 0.85f;
        float y1 = tipY - size * 0.55f;
        float x2 = tipX + size * 0.34f;
        float y2 = tipY - size * 0.62f;
        float x3 = tipX + size * 0.14f;
        float y3 = tipY - size;

        workColor.set(outlineColor).a(alpha);
        Draw.color(workColor);
        Fill.tri(tipX - scale, tipY + scale, x1 + scale * 1.4f, y1 - scale * 0.5f, x2, y2 - scale);
        Fill.tri(tipX - scale, tipY + scale, x2, y2 - scale, x3 - scale * 0.6f, y3 - scale * 1.4f);

        workColor.set(Pal.accent).a(alpha);
        Draw.color(workColor);
        Fill.tri(tipX, tipY, x1, y1, x2, y2);
        Fill.tri(tipX, tipY, x2, y2, x3, y3);

        if (label != null && Fonts.def != null) {
            if (!labelMeasured) {
                layout.setText(Fonts.def, label);
                labelWidth = layout.width;
                labelHeight = layout.height;
                labelMeasured = true;
            }
            float padX = 6f * scale;
            float padY = 4f * scale;
            float boxW = labelWidth + padX * 2f;
            float boxH = labelHeight + padY * 2f;
            float boxX = tipX + size * 0.7f;
            float boxY = tipY - size - boxH * 0.6f;

            workColor.set(bgColor).a(bgColor.a * alpha);
            Draw.color(workColor);
            Fill.rect(boxX + boxW * 0.5f, boxY + boxH * 0.5f, boxW, boxH);

            workColor.set(Pal.accent).a(alpha * 0.85f);
            Draw.color(workColor);
            Lines.stroke(1.2f * scale);
            Lines.rect(boxX, boxY, boxW, boxH);

            textColor.set(1f, 1f, 1f, alpha);
            Fonts.def.setColor(textColor);
            Fonts.def.draw(label, boxX + padX, boxY + (boxH + labelHeight) * 0.5f);
            Fonts.def.setColor(Color.white);
        }

        Draw.reset();
        Draw.flush();
        Draw.proj(previousProj);
    }

    private static final class PendingArrival {
        final int token;
        private final CountDownLatch latch = new CountDownLatch(1);
        private final AtomicReference<Exception> error = new AtomicReference<>();

        PendingArrival(int token) {
            this.token = token;
        }

        void complete() {
            latch.countDown();
        }

        void cancel(Exception cause) {
            error.compareAndSet(null, cause);
            latch.countDown();
        }

        void await(long timeoutMs) throws Exception {
            if (!latch.await(timeoutMs, TimeUnit.MILLISECONDS)) {
                throw AgentApiException.timeout("Timed out waiting for virtual cursor animation", null);
            }
            Exception failure = error.get();
            if (failure != null) {
                throw failure;
            }
        }
    }
}
