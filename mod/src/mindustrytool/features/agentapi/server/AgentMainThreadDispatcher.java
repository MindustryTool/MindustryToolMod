package mindustrytool.features.agentapi.server;

import arc.Core;
import arc.util.Log;
import arc.util.Nullable;
import java.util.Collections;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public final class AgentMainThreadDispatcher {

    private static final int MAX_PENDING = 32;

    private final AtomicInteger pending = new AtomicInteger();

    public AgentApiResult dispatch(AgentApiRoute.Handler handler, AgentApiCall call, long timeoutMs) throws Exception {
        if (pending.incrementAndGet() > MAX_PENDING) {
            pending.decrementAndGet();
            throw new AgentApiException(429, "queue_full", "Too many pending requests");
        }

        MainTask task = new MainTask(handler, call);
        try {
            Core.app.post(() -> {
                try {
                    if (task.cancelled.get()) {
                        task.complete(null, null);
                        return;
                    }
                    AgentApiResult result = handler.handle(call);
                    task.complete(result, null);
                } catch (Throwable t) {
                    task.complete(null, t);
                } finally {
                    pending.decrementAndGet();
                }
            });
        } catch (Throwable t) {
            pending.decrementAndGet();
            throw new AgentApiException(503, "main_thread_unavailable", "Main thread is not accepting work");
        }

        try {
            return task.await(timeoutMs, call);
        } catch (TimeoutException e) {
            task.cancelled.set(true);
            throw new AgentApiException(504, "timeout", "Main thread request timed out",
                    Collections.singletonMap("timeoutMs", timeoutMs));
        }
    }

    private static final class MainTask {
        final AgentApiRoute.Handler handler;
        final AgentApiCall call;
        final AtomicBoolean cancelled = new AtomicBoolean();
        private boolean done;
        private @Nullable AgentApiResult result;
        private @Nullable Throwable error;

        MainTask(AgentApiRoute.Handler handler, AgentApiCall call) {
            this.handler = handler;
            this.call = call;
        }

        synchronized void complete(@Nullable AgentApiResult result, @Nullable Throwable error) {
            this.result = result;
            this.error = error;
            this.done = true;
            notifyAll();
        }

        AgentApiResult await(long timeoutMs, AgentApiCall call) throws Exception {
            long deadline = System.currentTimeMillis() + timeoutMs;
            synchronized (this) {
                while (!done) {
                    long remaining = deadline - System.currentTimeMillis();
                    if (remaining <= 0) {
                        throw new TimeoutException();
                    }
                    try {
                        wait(remaining);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw e;
                    }
                }
            }
            if (error != null) {
                if (error instanceof AgentApiException) {
                    throw (AgentApiException) error;
                }
                if (error instanceof Exception) {
                    throw (Exception) error;
                }
                if (error instanceof Error) {
                    throw (Error) error;
                }
                throw new RuntimeException(error);
            }
            if (result == null) {
                throw new AgentApiException(503, "cancelled", "Request was cancelled");
            }
            return result;
        }
    }
}
