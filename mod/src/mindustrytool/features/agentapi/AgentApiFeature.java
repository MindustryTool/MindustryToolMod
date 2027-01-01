package mindustrytool.features.agentapi;

import arc.Core;
import arc.Events;
import arc.func.Cons;
import arc.func.Prov;
import arc.util.Log;
import arc.util.Nullable;
import java.io.File;
import mindustry.Vars;
import mindustry.core.GameState.State;
import mindustry.game.EventType.StateChangeEvent;
import mindustrytool.components.FileIcon;
import mindustrytool.features.Feature;
import mindustrytool.features.FeatureManager;
import mindustrytool.features.FeatureMetadata;
import mindustrytool.features.FeatureStateChanged;
import mindustrytool.features.agentapi.ai.AgentInProcessClient;
import mindustrytool.features.agentapi.ai.AgentRunner;
import mindustrytool.features.agentapi.ai.AiProxyClient;
import mindustrytool.features.agentapi.ai.AiSessionStore;
import mindustrytool.features.agentapi.routes.BatchRoutes;
import mindustrytool.features.agentapi.routes.BuildRoutes;
import mindustrytool.features.agentapi.routes.ChatRoutes;
import mindustrytool.features.agentapi.routes.ContentRoutes;
import mindustrytool.features.agentapi.routes.DiagnosticRoutes;
import mindustrytool.features.agentapi.routes.EditorRoutes;
import mindustrytool.features.agentapi.routes.EntityRoutes;
import mindustrytool.features.agentapi.routes.EventRoutes;
import mindustrytool.features.agentapi.routes.GameRoutes;
import mindustrytool.features.agentapi.routes.LogRoutes;
import mindustrytool.features.agentapi.routes.MetaRoutes;
import mindustrytool.features.agentapi.routes.OverlayRoutes;
import mindustrytool.features.agentapi.routes.SchematicRoutes;
import mindustrytool.features.agentapi.routes.ScreenshotRoutes;
import mindustrytool.features.agentapi.routes.ScriptRoutes;
import mindustrytool.features.agentapi.routes.SourceRoutes;
import mindustrytool.features.agentapi.routes.StateRoutes;
import mindustrytool.features.agentapi.routes.TimeRoutes;
import mindustrytool.features.agentapi.routes.UiRoutes;
import mindustrytool.features.agentapi.routes.WorldRoutes;
import mindustrytool.features.agentapi.server.AgentApiRoute;
import mindustrytool.features.agentapi.server.AgentApiRouter;
import mindustrytool.features.agentapi.server.AgentHttpServer;
import mindustrytool.features.agentapi.server.AgentMainThreadDispatcher;
import mindustrytool.features.agentapi.services.AgentChatLog;
import mindustrytool.features.agentapi.services.AgentCommandLog;
import mindustrytool.features.agentapi.services.AgentEventLog;
import mindustrytool.features.agentapi.services.AgentOverlayRenderer;
import mindustrytool.features.agentapi.services.AgentScriptEngine;
import mindustrytool.features.agentapi.services.DisplayCaptureBridge;
import mindustrytool.features.agentapi.services.GameLifecycleService;
import mindustrytool.features.agentapi.services.InstructionProvider;
import mindustrytool.features.agentapi.services.MapEditorService;
import mindustrytool.features.agentapi.services.PlayerInputOverride;
import mindustrytool.features.agentapi.services.ScreenshotBridge;
import mindustrytool.features.agentapi.services.SourceRepository;
import mindustrytool.features.agentapi.services.TickStepper;
import mindustrytool.features.agentapi.services.UiRefRegistry;
import mindustrytool.features.agentapi.services.VirtualCursorOverlay;
import mindustrytool.features.screenshot.ScreenshotService;
import mindustrytool.features.agentapi.ui.AgentApiSettingsDialog;
import mindustrytool.features.agentapi.ui.AgentChatDialog;
import mindustrytool.features.agentapi.ui.AgentLogDialog;
import solim.overlay.SolimDialog;
import solim.reactive.Readable;
import solim.reactive.Signal;

public class AgentApiFeature extends Feature {

    public final AgentApiConfig config;
    public final AgentSession session;
    public final AgentCommandLog commandLog;

    private final AgentApiRouter router = new AgentApiRouter();
    private final Signal<Boolean> gamePaused = Signal.of(false);
    private final Cons<StateChangeEvent> stateListener = event -> syncGamePaused();
    private final PlayerInputOverride playerInputOverride = new PlayerInputOverride(this::isEnabled);
    private final DisplayCaptureBridge displayCaptureBridge = new DisplayCaptureBridge(this::isEnabled);
    private final VirtualCursorOverlay virtualCursor = new VirtualCursorOverlay(this::isEnabled);
    private final AgentOverlayRenderer overlayRenderer = new AgentOverlayRenderer(this::isEnabled);
    private final UiRefRegistry uiRefRegistry = new UiRefRegistry();
    private final MapEditorService mapEditorService = new MapEditorService(virtualCursor);

    private @Nullable AgentHttpServer server;
    private @Nullable AgentChatLog chatLog;
    private @Nullable AgentEventLog eventLog;
    private @Nullable AgentScriptEngine scriptEngine;
    private @Nullable TickStepper tickStepper;
    private @Nullable AgentApiSettingsDialog settingsDialog;
    private @Nullable AgentLogDialog logDialog;
    private @Nullable AgentChatDialog chatDialog;
    private @Nullable AgentRunner agentRunner;
    private int activePort = AgentApiConfig.DEFAULT_PORT;
    private boolean stateListenerRegistered;
    private boolean routerBuilt;

    public AgentApiFeature() {
        super(FeatureMetadata.builder()
                .id("agent-api")
                .icon(FileIcon.of("network.png"))
                .order(50)
                .enabledByDefault(false)
                .quickAccess(true)
                .ai(true)
                .build());

        this.config = new AgentApiConfig(configGroup());
        this.session = new AgentSession();
        this.commandLog = new AgentCommandLog(new File(agentDataDir(), ""));
    }

    @Override
    public void enable() {
        if (FeatureManager.isHidden(this) || (getMetadata() != null && getMetadata().isDevelopment())) {
            return;
        }

        if (isEnabled()) {
            return;
        }
        
        if (!startServer()) {
            return;
        }
        
        Core.settings.put(getSettingKey(), true);
        enabled().set(true);
        Events.fire(new FeatureStateChanged(this, true));
    }

    @Override
    public void onEnable() {
        if (FeatureManager.isHidden(this) || server != null) {
            return;
        }
        if (!startServer()) {
            Core.settings.put(getSettingKey(), false);
            enabled().set(false);
        }
    }

    @Override
    public void onDisable() {
        stopServer(true);
    }

    @Override
    public @Nullable Prov<SolimDialog> getSettingDialog() {
        return () -> {
            syncGamePaused();
            if (settingsDialog == null) {
                settingsDialog = new AgentApiSettingsDialog(this);
            }
            return settingsDialog;
        };
    }

    @Override
    public @Nullable Prov<SolimDialog> getMainDialog() {
        return () -> {
            ensureAgentRunner();
            if (chatDialog == null && agentRunner != null) {
                chatDialog = new AgentChatDialog(this, agentRunner);
            }
            return chatDialog;
        };
    }

    @Override
    public void onQuickAccessClick() {
        openChatDialog();
    }

    @Override
    public void onQuickAccessLongClick() {
        Prov<SolimDialog> dlg = getSettingDialog();
        if (dlg != null) {
            dlg.get().show();
        }
    }

    public void openChatDialog() {
        if (FeatureManager.isHidden(this)) {
            return;
        }
        syncGamePaused();
        Prov<SolimDialog> dlg = getMainDialog();
        if (dlg != null) {
            SolimDialog dialog = dlg.get();
            if (dialog != null) {
                dialog.show();
            }
        }
    }

    public void openLogDialog() {
        syncGamePaused();
        if (logDialog == null) {
            logDialog = new AgentLogDialog(this);
        }
        logDialog.show();
    }

    public Readable<Boolean> gamePaused() {
        return gamePaused;
    }

    public void syncGamePaused() {
        boolean paused = Vars.state != null && Vars.state.isGame() && Vars.state.isPaused();
        if (!Boolean.valueOf(paused).equals(gamePaused.peek())) {
            gamePaused.set(paused);
        }
    }

    public void resumeGame() {
        if (Vars.state != null && Vars.state.isGame() && Vars.state.isPaused()) {
            Vars.state.set(State.playing);
            syncGamePaused();
        }
    }

    public String statusText(AgentSession.Status status) {
        if (status.messageKey == null) {
            return "";
        }
        return status.arg != null
                ? Core.bundle.format(status.messageKey, status.arg)
                : Core.bundle.get(status.messageKey);
    }

    public int activePort() {
        return activePort;
    }

    public String activeBaseUrl() {
        return session.baseUrl(activePort);
    }

    public boolean isSkipAuth() {
        return Boolean.TRUE.equals(config.skipAuth.get());
    }

    public void toggleSkipAuth() {
        config.skipAuth.set(!isSkipAuth());
    }

    public boolean isJsEnabled() {
        return Boolean.TRUE.equals(config.jsEnabled.get());
    }

    public void toggleJsEnabled() {
        config.jsEnabled.set(!isJsEnabled());
    }

    public String renderInstruction() {
        ensureRoutesRegistered();
        return InstructionProvider.render(activeBaseUrl(), session.token(), isSkipAuth(), isJsEnabled(), router);
    }

    public void copyInstruction() {
        if (Core.app == null) {
            return;
        }
        Core.app.setClipboardText(renderInstruction());
        if (Vars.ui != null) {
            Vars.ui.showInfoFade(Core.bundle.get("feature.agent-api.toast.copied-instruction"));
        }
    }

    public void copyToken() {
        if (Core.app == null || session.token().isEmpty()) {
            return;
        }
        Core.app.setClipboardText(session.token());
        if (Vars.ui != null) {
            Vars.ui.showInfoFade(Core.bundle.get("feature.agent-api.toast.copied-token"));
        }
    }

    public void regenerateToken() {
        if (!isEnabled()) {
            return;
        }
        session.generateToken();
        if (Vars.ui != null) {
            Vars.ui.showInfoFade(Core.bundle.get("feature.agent-api.toast.token-regenerated"));
        }
    }

    public boolean updatePort(String raw) {
        if (raw == null) {
            return false;
        }
        try {
            int parsed = Integer.parseInt(raw.trim());
            if (parsed < 1 || parsed > 65535) {
                return false;
            }
            config.port.set(parsed);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private boolean startServer() {
        if (Vars.headless) {
            failStart("feature.agent-api.error.headless-unsupported", null);
            return false;
        }

        Integer configured = config.port.get();
        int port = configured != null ? configured : AgentApiConfig.DEFAULT_PORT;
        if (port < 1 || port > 65535) {
            failStart("feature.agent-api.error.invalid-port", String.valueOf(port));
            return false;
        }

        session.setStatus(AgentSession.Status.starting());
        session.generateToken();
        commandLog.open();

        AgentChatLog nextChatLog = new AgentChatLog();
        AgentEventLog nextEventLog = new AgentEventLog(this::isEnabled);
        AgentScriptEngine nextScriptEngine = new AgentScriptEngine();
        TickStepper nextTickStepper = new TickStepper();
        SourceRepository nextSourceRepo = new SourceRepository(
                new File(agentDataDir(), "source"),
                () -> {
                    String value = config.sourceVersionOverride.get();
                    return value != null ? value : "";
                },
                () -> {
                    String value = config.localSourcePath.get();
                    return value != null ? value : "";
                });
        GameLifecycleService nextLifecycle = new GameLifecycleService(new File(agentDataDir(), "saves"));
        ScreenshotBridge nextScreenshot = new ScreenshotBridge();
        AgentMainThreadDispatcher dispatcher = new AgentMainThreadDispatcher();

        AgentApiRouter activeRouter = buildRouter(
                nextChatLog, nextEventLog, nextScriptEngine, nextTickStepper, nextSourceRepo, nextLifecycle,
                nextScreenshot, dispatcher, port);

        this.chatLog = nextChatLog;
        this.eventLog = nextEventLog;
        this.scriptEngine = nextScriptEngine;
        this.tickStepper = nextTickStepper;
        this.activePort = port;
        this.routerBuilt = true;

        if (this.eventLog != null) {
            this.eventLog.stop();
        }
        nextChatLog.start();
        nextEventLog.start();
        playerInputOverride.register();
        displayCaptureBridge.register();
        virtualCursor.register();
        overlayRenderer.register();
        ScreenshotService screenshotService = ScreenshotService.getInstance();
        screenshotService.addBeforeUiCapture(overlayRenderer::renderScreenNow);
        screenshotService.addBeforeUiCapture(virtualCursor::renderNow);
        attachAgentRunner(activeRouter, dispatcher);
        if (!stateListenerRegistered) {
            Events.on(StateChangeEvent.class, stateListener);
            stateListenerRegistered = true;
        }
        syncGamePaused();

        AgentHttpServer httpServer = new AgentHttpServer(
                activeRouter,
                dispatcher,
                commandLog,
                session::token,
                this::isSkipAuth,
                port);
        try {
            httpServer.start();
            this.server = httpServer;
            session.setStatus(AgentSession.Status.running(session.baseUrl(port)));
            Log.info("AI Agent API listening on @", session.baseUrl(port));
            return true;
        } catch (Throwable t) {
            Log.err("Failed to start AI Agent API on port @", port, t);
            stopServer(false);
            failStart("feature.agent-api.error.port-in-use", String.valueOf(port));
            return false;
        }
    }

    private void stopServer(boolean markStopped) {
        if (agentRunner != null) {
            agentRunner.stop();
        }
        playerInputOverride.clear();
        displayCaptureBridge.clearPending();
        virtualCursor.clear();
        overlayRenderer.clear();
        uiRefRegistry.clear();
        if (stateListenerRegistered) {
            Events.remove(StateChangeEvent.class, stateListener);
            stateListenerRegistered = false;
        }
        AgentHttpServer currentServer = server;
        server = null;
        if (currentServer != null) {
            currentServer.stop();
        }
        AgentChatLog currentChat = chatLog;
        chatLog = null;
        if (currentChat != null) {
            currentChat.stop();
        }
        AgentEventLog currentEventLog = eventLog;
        eventLog = null;
        if (currentEventLog != null) {
            currentEventLog.stop();
        }
        TickStepper currentStepper = tickStepper;
        tickStepper = null;
        if (currentStepper != null) {
            currentStepper.resetProvider();
        }
        AgentScriptEngine currentScript = scriptEngine;
        scriptEngine = null;
        if (currentScript != null) {
            currentScript.dispose();
        }
        commandLog.close();
        session.clearToken();
        if (markStopped) {
            session.setStatus(AgentSession.Status.stopped());
        }
    }

    private void failStart(String messageKey, @Nullable String arg) {
        session.clearToken();
        session.setStatus(AgentSession.Status.error(messageKey, arg));
        String message = arg != null ? Core.bundle.format(messageKey, arg) : Core.bundle.get(messageKey);
        Log.err("AI Agent API failed to enable: @", message);
        if (Vars.ui != null) {
            Vars.ui.showErrorMessage(message);
        }
    }

    private void ensureAgentRunner() {
        if (agentRunner != null) {
            return;
        }
        AgentChatLog nextChatLog = chatLog != null ? chatLog : new AgentChatLog();
        AgentEventLog nextEventLog = eventLog != null ? eventLog : new AgentEventLog(this::isEnabled);
        AgentScriptEngine nextScriptEngine = scriptEngine != null ? scriptEngine : new AgentScriptEngine();
        TickStepper nextTickStepper = tickStepper != null ? tickStepper : new TickStepper();
        SourceRepository nextSourceRepo = new SourceRepository(
                new File(agentDataDir(), "source"),
                () -> {
                    String value = config.sourceVersionOverride.get();
                    return value != null ? value : "";
                },
                () -> {
                    String value = config.localSourcePath.get();
                    return value != null ? value : "";
                });
        GameLifecycleService nextLifecycle = new GameLifecycleService(new File(agentDataDir(), "saves"));
        ScreenshotBridge nextScreenshot = new ScreenshotBridge();
        AgentMainThreadDispatcher dispatcher = new AgentMainThreadDispatcher();
        this.chatLog = nextChatLog;
        this.eventLog = nextEventLog;
        this.scriptEngine = nextScriptEngine;
        this.tickStepper = nextTickStepper;
        playerInputOverride.register();
        displayCaptureBridge.register();
        virtualCursor.register();
        overlayRenderer.register();
        ScreenshotService screenshotService = ScreenshotService.getInstance();
        screenshotService.addBeforeUiCapture(overlayRenderer::renderScreenNow);
        screenshotService.addBeforeUiCapture(virtualCursor::renderNow);
        nextEventLog.start();
        commandLog.open();
        AgentApiRouter activeRouter = buildRouter(
                nextChatLog, nextEventLog, nextScriptEngine, nextTickStepper, nextSourceRepo, nextLifecycle,
                nextScreenshot, dispatcher, activePort);
        this.routerBuilt = true;
        attachAgentRunner(activeRouter, dispatcher);
    }

    private void attachAgentRunner(AgentApiRouter activeRouter, AgentMainThreadDispatcher dispatcher) {
        AiSessionStore store = new AiSessionStore(agentDataDir());
        AgentInProcessClient client = new AgentInProcessClient(activeRouter, dispatcher, commandLog);
        agentRunner = new AgentRunner(store, client, new AiProxyClient(config));
        chatDialog = null;
    }

    private void ensureRoutesRegistered() {
        if (routerBuilt) {
            return;
        }
        AgentChatLog tempChat = new AgentChatLog();
        AgentEventLog tempEventLog = new AgentEventLog(() -> false);
        AgentScriptEngine tempScript = new AgentScriptEngine();
        TickStepper tempStepper = new TickStepper();
        SourceRepository tempSource = new SourceRepository(new File(agentDataDir(), "source"), () -> "", () -> "");
        GameLifecycleService tempLifecycle = new GameLifecycleService(new File(agentDataDir(), "saves"));
        ScreenshotBridge tempScreenshot = new ScreenshotBridge();
        AgentMainThreadDispatcher dispatcher = new AgentMainThreadDispatcher();
        buildRouter(tempChat, tempEventLog, tempScript, tempStepper, tempSource, tempLifecycle, tempScreenshot,
                dispatcher, activePort);
        routerBuilt = true;
    }

    private AgentApiRouter buildRouter(AgentChatLog activeChatLog, AgentEventLog activeEventLog,
            AgentScriptEngine activeScriptEngine, TickStepper activeTickStepper, SourceRepository activeSourceRepo,
            GameLifecycleService activeLifecycle, ScreenshotBridge activeScreenshot,
            AgentMainThreadDispatcher dispatcher, int port) {
        AgentApiRouter target = new AgentApiRouter();
        Prov<String> baseUrl = () -> session.baseUrl(port);
        new MetaRoutes(baseUrl, session::token, this::isSkipAuth, this::isJsEnabled, target).register(target);
        new StateRoutes(activeTickStepper).register(target);
        new ContentRoutes().register(target);
        new WorldRoutes().register(target);
        new BuildRoutes().register(target);
        new EntityRoutes(playerInputOverride).register(target);
        new TimeRoutes(activeTickStepper, dispatcher).register(target);
        new GameRoutes(activeLifecycle).register(target);
        new ChatRoutes(activeChatLog).register(target);
        new ScriptRoutes(activeScriptEngine, this::isJsEnabled).register(target);
        new ScreenshotRoutes(activeScreenshot, displayCaptureBridge).register(target);
        new SourceRoutes(activeSourceRepo).register(target);
        new LogRoutes(commandLog).register(target);
        new UiRoutes(uiRefRegistry, virtualCursor).register(target);
        new EditorRoutes(mapEditorService).register(target);
        new SchematicRoutes().register(target);
        new OverlayRoutes(overlayRenderer).register(target);
        new DiagnosticRoutes().register(target);
        new EventRoutes(activeEventLog).register(target);
        new BatchRoutes(target).register(target);
        if (!routerBuilt) {
            for (AgentApiRoute route : target.routes()) {
                router.register(route);
            }
        }
        return target;
    }

    private static File agentDataDir() {
        File root = Vars.dataDirectory != null ? Vars.dataDirectory.file() : new File(".");
        return new File(root, "mindustrytool/agent");
    }
}
