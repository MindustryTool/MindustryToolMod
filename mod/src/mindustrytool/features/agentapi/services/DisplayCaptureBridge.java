package mindustrytool.features.agentapi.services;

import arc.Core;
import arc.Events;
import arc.func.Boolp;
import arc.graphics.Pixmap;
import arc.graphics.PixmapIO.PngWriter;
import arc.graphics.gl.FrameBuffer;
import arc.util.Nullable;
import arc.util.ScreenUtils;
import arc.util.Threads;
import java.io.ByteArrayOutputStream;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicReference;
import mindustry.game.EventType.Trigger;
import mindustry.gen.Building;
import mindustry.world.blocks.logic.LogicDisplay.LogicDisplayBuild;
import mindustry.world.blocks.logic.TileableLogicDisplay;
import mindustry.world.blocks.logic.TileableLogicDisplay.TileableLogicDisplayBuild;
import mindustrytool.features.agentapi.server.AgentApiException;

public final class DisplayCaptureBridge {

    public static final long TIMEOUT_MS = 10_000L;

    private final Boolp enabled;
    private volatile boolean registered;
    private volatile @Nullable CaptureRequest pending;

    public DisplayCaptureBridge(Boolp enabled) {
        this.enabled = enabled;
    }

    public void register() {
        if (registered) {
            return;
        }
        registered = true;
        Events.run(Trigger.postDraw, this::onPostDraw);
    }

    public void clearPending() {
        CaptureRequest current = pending;
        pending = null;
        if (current != null) {
            current.onError.accept(AgentApiException.unavailable("Agent API disabled"));
        }
    }

    public byte[] capturePng(int x, int y, boolean ensureBuffer) throws Exception {
        long deadline = System.currentTimeMillis() + TIMEOUT_MS;
        Object monitor = new Object();
        AtomicReference<byte[]> bytesRef = new AtomicReference<>();
        AtomicReference<Exception> errorRef = new AtomicReference<>();

        CaptureRequest request = new CaptureRequest(x, y, ensureBuffer, bytes -> {
            synchronized (monitor) {
                bytesRef.set(bytes);
                monitor.notifyAll();
            }
        }, error -> {
            synchronized (monitor) {
                errorRef.set(error);
                monitor.notifyAll();
            }
        });

        Core.app.post(() -> prepareAndQueue(request));

        synchronized (monitor) {
            while (bytesRef.get() == null && errorRef.get() == null) {
                long remaining = deadline - System.currentTimeMillis();
                if (remaining <= 0L) {
                    if (pending == request) {
                        pending = null;
                    }
                    throw AgentApiException.timeout("Timed out waiting for display framebuffer capture",
                            Collections.singletonMap("timeoutMs", TIMEOUT_MS));
                }
                monitor.wait(remaining);
            }
        }

        Exception error = errorRef.get();
        if (error != null) {
            throw error;
        }
        return bytesRef.get();
    }

    private void prepareAndQueue(CaptureRequest request) {
        try {
            if (pending != null) {
                request.onError.accept(AgentApiException.conflict("capture_busy",
                        "Another display capture is already in progress", null));
                return;
            }
            Building build = TileMapper.requireBuilding(request.x, request.y);
            if (!(build instanceof LogicDisplayBuild)) {
                request.onError.accept(AgentApiException.badRequest(
                        "Building at " + request.x + "," + request.y + " is not a logic display"));
                return;
            }
            LogicDisplayBuild display = (LogicDisplayBuild) build;
            LogicDisplayBuild root = display.rootDisplay != null ? display.rootDisplay : display;
            if (root instanceof TileableLogicDisplayBuild && root.block instanceof TileableLogicDisplay) {
                TileableLogicDisplayBuild tileable = (TileableLogicDisplayBuild) root;
                int maxDim = ((TileableLogicDisplay) root.block).maxDisplayDimensions;
                if (tileable.tilesWidth > maxDim || tileable.tilesHeight > maxDim) {
                    request.onError.accept(AgentApiException.conflict("display_too_large",
                            "Connected display exceeds max dimensions " + maxDim + "x" + maxDim, null));
                    return;
                }
                if (!tileable.rectangular) {
                    request.onError.accept(AgentApiException.conflict("display_not_rectangular",
                            "Connected display must form a rectangle", null));
                    return;
                }
            }
            if (root.buffer == null) {
                if (!request.ensureBuffer) {
                    request.onError.accept(AgentApiException.conflict("buffer_not_initialized",
                            "Display framebuffer is not initialized yet; pass ensureBuffer=true or pan it on screen",
                            null));
                    return;
                }
                root.ensureBuffer();
            }
            request.root = root;
            if (root.commands != null && !root.commands.isEmpty()) {
                root.processCommands();
                pending = request;
            } else {
                readAndEncode(request);
            }
        } catch (Exception e) {
            request.onError.accept(e);
        }
    }

    private void onPostDraw() {
        if (!enabled.get()) {
            return;
        }
        CaptureRequest request = pending;
        if (request == null) {
            return;
        }
        pending = null;
        readAndEncode(request);
    }

    private void readAndEncode(CaptureRequest request) {
        try {
            LogicDisplayBuild root = request.root;
            if (root == null || root.buffer == null) {
                request.onError.accept(AgentApiException.conflict("buffer_not_initialized",
                        "Display framebuffer is no longer available", null));
                return;
            }
            FrameBuffer buffer = root.buffer;
            int width = buffer.getWidth();
            int height = buffer.getHeight();
            buffer.begin();
            Pixmap pixmap;
            try {
                pixmap = ScreenUtils.getFrameBufferPixmap(0, 0, width, height, true);
            } finally {
                buffer.end();
            }
            encodeAsync(pixmap, request);
        } catch (Exception e) {
            request.onError.accept(e);
        }
    }

    private static void encodeAsync(Pixmap pixmap, CaptureRequest request) {
        Threads.daemon(() -> {
            PngWriter writer = new PngWriter();
            try (ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                writer.setFlipY(false);
                writer.write(output, pixmap);
                request.onSuccess.accept(output.toByteArray());
            } catch (Exception e) {
                request.onError.accept(e);
            } finally {
                writer.dispose();
                pixmap.dispose();
            }
        });
    }

    private interface BytesCallback {
        void accept(byte[] bytes);
    }

    private interface ErrorCallback {
        void accept(Exception error);
    }

    private static final class CaptureRequest {
        final int x;
        final int y;
        final boolean ensureBuffer;
        final BytesCallback onSuccess;
        final ErrorCallback onError;
        @Nullable LogicDisplayBuild root;

        CaptureRequest(int x, int y, boolean ensureBuffer, BytesCallback onSuccess, ErrorCallback onError) {
            this.x = x;
            this.y = y;
            this.ensureBuffer = ensureBuffer;
            this.onSuccess = onSuccess;
            this.onError = onError;
        }
    }
}
