package mindustrytool.features.agentapi.services;

import arc.Core;
import arc.util.Nullable;
import java.util.LinkedHashMap;
import java.util.Map;
import mindustrytool.features.agentapi.server.AgentApiException;
import rhino.BaseFunction;
import rhino.Context;
import rhino.ContextFactory;
import rhino.ImporterTopLevel;
import rhino.Scriptable;
import rhino.ScriptableObject;
import rhino.Undefined;

public final class AgentScriptEngine {

    public static final int MAX_CODE_CHARS = 256 * 1024;
    public static final int MAX_OUTPUT_CHARS = 256 * 1024;
    public static final long TIMEOUT_MS = 5_000L;
    private static final int INSTRUCTION_THRESHOLD = 10_000;

    private @Nullable TimeoutContextFactory factory;
    private @Nullable Scriptable scope;
    private volatile long deadlineMs;
    private final StringBuilder stdout = new StringBuilder();

    public synchronized Map<String, Object> execute(String code) {
        if (code.length() > MAX_CODE_CHARS) {
            throw AgentApiException.tooLarge("Script exceeds 256 KB limit");
        }
        ensureInitialized();
        stdout.setLength(0);
        deadlineMs = System.currentTimeMillis() + TIMEOUT_MS;

        TimeoutContextFactory activeFactory = factory;
        Scriptable activeScope = scope;
        if (activeFactory == null || activeScope == null) {
            throw AgentApiException.unavailable("Script engine failed to initialize");
        }

        Context context = activeFactory.enterContext();
        try {
            context.setOptimizationLevel(-1);
            context.setInstructionObserverThreshold(INSTRUCTION_THRESHOLD);
            Object evaluated = context.evaluateString(activeScope, code, "agent-api.js", 1);
            String result = formatResult(evaluated);
            Map<String, Object> response = new LinkedHashMap<>();
            response.put("result", result);
            response.put("stdout", stdout.toString());
            return response;
        } catch (ScriptTimeoutError e) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("stdout", stdout.toString());
            throw AgentApiException.scriptTimeout("Script exceeded " + TIMEOUT_MS + "ms execution limit", details);
        } catch (Throwable t) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("stdout", stdout.toString());
            details.put("exception", t.getClass().getSimpleName());
            throw AgentApiException.scriptError(t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName(),
                    details);
        } finally {
            deadlineMs = 0L;
            Context.exit();
        }
    }

    public synchronized void dispose() {
        factory = null;
        scope = null;
        stdout.setLength(0);
        deadlineMs = 0L;
    }

    private void ensureInitialized() {
        if (factory != null && scope != null) {
            return;
        }
        TimeoutContextFactory nextFactory = new TimeoutContextFactory(this);
        Context context = nextFactory.enterContext();
        try {
            context.setOptimizationLevel(-1);
            ImporterTopLevel nextScope = new ImporterTopLevel(context);
            try {
                String globalScript = Core.files.internal("scripts/global.js").readString();
                context.evaluateString(nextScope, globalScript, "scripts/global.js", 1);
            } catch (Exception ignored) {
            }
            installOutputFunctions(nextScope);
            this.factory = nextFactory;
            this.scope = nextScope;
        } finally {
            Context.exit();
        }
    }

    private void installOutputFunctions(Scriptable targetScope) {
        BaseFunction printFn = new BaseFunction() {
            @Override
            public Object call(Context cx, Scriptable scope, Scriptable thisObj, Object[] args) {
                for (int i = 0; i < args.length; i++) {
                    if (i > 0) {
                        appendOutput(" ");
                    }
                    appendOutput(formatResult(args[i]));
                }
                appendOutput("\n");
                return Undefined.instance;
            }
        };
        BaseFunction logFn = new BaseFunction() {
            @Override
            public Object call(Context cx, Scriptable scope, Scriptable thisObj, Object[] args) {
                if (args.length >= 2) {
                    appendOutput(formatResult(args[0]) + ": " + formatResult(args[1]) + "\n");
                } else if (args.length == 1) {
                    appendOutput(formatResult(args[0]) + "\n");
                }
                return Undefined.instance;
            }
        };
        ScriptableObject.putProperty(targetScope, "print", printFn);
        ScriptableObject.putProperty(targetScope, "log", logFn);
    }

    private void appendOutput(String text) {
        int remaining = MAX_OUTPUT_CHARS - stdout.length();
        if (remaining <= 0) {
            return;
        }
        stdout.append(text.length() <= remaining ? text : text.substring(0, remaining));
    }

    private static String formatResult(@Nullable Object value) {
        if (value == null) {
            return "null";
        }
        if (value == Undefined.instance) {
            return "undefined";
        }
        String text = Context.toString(value);
        return text.length() <= MAX_OUTPUT_CHARS ? text : text.substring(0, MAX_OUTPUT_CHARS);
    }

    private void checkTimeout() {
        long limit = deadlineMs;
        if (limit > 0L && System.currentTimeMillis() > limit) {
            throw new ScriptTimeoutError();
        }
    }

    private static final class TimeoutContextFactory extends ContextFactory {
        private final AgentScriptEngine owner;

        TimeoutContextFactory(AgentScriptEngine owner) {
            this.owner = owner;
        }

        @Override
        protected void observeInstructionCount(Context cx, int instructionCount) {
            owner.checkTimeout();
        }
    }

    private static final class ScriptTimeoutError extends Error {
        ScriptTimeoutError() {
            super("script_timeout");
        }
    }
}
