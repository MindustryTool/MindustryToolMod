package mindustrytool.features.agentapi.services;

import java.util.Collections;
import java.util.concurrent.atomic.AtomicReference;
import mindustrytool.features.agentapi.server.AgentApiException;
import mindustrytool.features.screenshot.ScreenshotService;

public final class ScreenshotBridge {

    public static final long TIMEOUT_MS = 10_000L;
    private static final long RETRY_SLEEP_MS = 50L;

    private final ScreenshotService service;

    public ScreenshotBridge() {
        this(ScreenshotService.getInstance());
    }

    public ScreenshotBridge(ScreenshotService service) {
        this.service = service;
    }

    public byte[] capturePng(boolean includeUi) throws Exception {
        long deadline = System.currentTimeMillis() + TIMEOUT_MS;
        Object monitor = new Object();
        AtomicReference<byte[]> bytesRef = new AtomicReference<>();
        AtomicReference<Exception> errorRef = new AtomicReference<>();

        while (true) {
            long remaining = deadline - System.currentTimeMillis();
            if (remaining <= 0L) {
                throw AgentApiException.timeout("Timed out waiting for rendered screenshot frame",
                        Collections.singletonMap("timeoutMs", TIMEOUT_MS));
            }
            boolean queued = service.captureBytes(includeUi, bytes -> {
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
            if (queued) {
                break;
            }
            try {
                Thread.sleep(Math.min(RETRY_SLEEP_MS, remaining));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw e;
            }
        }

        synchronized (monitor) {
            while (bytesRef.get() == null && errorRef.get() == null) {
                long remaining = deadline - System.currentTimeMillis();
                if (remaining <= 0L) {
                    throw AgentApiException.timeout("Timed out waiting for rendered screenshot frame",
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
}
