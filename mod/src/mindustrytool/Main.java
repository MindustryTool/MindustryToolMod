package mindustrytool;

import arc.Core;
import arc.Events;
import arc.scene.ui.layout.Cell;
import arc.scene.ui.layout.Scl;
import arc.scene.ui.layout.Table;
import arc.struct.Seq;
import arc.util.Reflect;
import mindustry.Vars;
import mindustry.editor.MapResizeDialog;
import mindustry.game.EventType.ClientLoadEvent;
import mindustry.mod.Mod;
import mindustry.mod.Mods.LoadedMod;
import mindustrytool.components.FileIcon;
import mindustrytool.components.RequestVideoLoader;
import mindustrytool.features.FeatureManager;
import mindustrytool.features.armycontrol.ArmyControlFeature;
import mindustrytool.features.autoplay.AutoplayFeature;
import mindustrytool.features.background.BackgroundFeature;
import mindustrytool.features.camerazoom.CameraZoomFeature;
import mindustrytool.features.callout.CalloutFeature;
import mindustrytool.features.chat.ChatFeature;
import mindustrytool.features.displaygroup.DisplayGroupFeature;
import mindustrytool.features.emoji.EmojiFeature;
import mindustrytool.features.freecamera.FreeCameraFeature;
import mindustrytool.features.godmode.GodModeFeature;
import mindustrytool.features.healthbar.HealthBarFeature;
import mindustrytool.features.joystick.JoystickFeature;
import mindustrytool.features.logicvisualizer.LogicVisualizerFeature;
import mindustrytool.features.music.MusicFeature;
import mindustrytool.features.pathfinding.PathfindingFeature;
import mindustrytool.features.playerconnect.PlayerConnectFeature;
import mindustrytool.features.prettychat.PrettyChatFeature;
import mindustrytool.features.blockstats.BlockStatsDisplayFeature;
import mindustrytool.features.quickaccess.QuickAccessFeature;
import mindustrytool.features.rangedisplay.RangeDisplayFeature;
import mindustrytool.features.griefalert.GriefAlertFeature;
import mindustrytool.features.savesync.SaveSyncFeature;
import mindustrytool.features.screenshot.ScreenshotFeature;
import mindustrytool.features.smartdrill.SmartDrillFeature;
import mindustrytool.features.smartupgrade.SmartUpgradeFeature;
import mindustrytool.features.schematicgrid.QuickSchematicGridFeature;
import mindustrytool.features.teamresource.TeamResourceFeature;
import mindustrytool.features.timecontrol.TimeControlFeature;
import mindustrytool.features.togglerendering.ToggleRenderingFeature;
import mindustrytool.features.translation.TranslationFeature;
import mindustrytool.features.wavepreview.WavePreviewFeature;
import mindustrytool.features.browser.schematic.SchematicBrowserFeature;
import mindustrytool.features.browser.map.MapBrowserFeature;
import mindustrytool.features.browser.patch.PatchBrowserFeature;
import mindustrytool.features.maprules.MapRulesFeature;
import mindustrytool.features.quickrotate.QuickRotateFeature;
import mindustrytool.features.visualizer.VisualizerFeature;
import mindustrytool.features.settings.FeatureSettingDialog;
import mindustrytool.input.ModInputManager;
import mindustrytool.services.Github;
import mindustrytool.services.PacketReplacer;
import mindustrytool.services.ServerService;
import mindustrytool.services.auth.AuthOverlay;
import mindustrytool.services.auth.MindustryAuthProvider;
import mindustrytool.services.crash.CrashReportService;
import mindustrytool.services.update.UpdateService;
import solim.display.video.SolimVideo;
import solim.performance.Perf;
import solim.reactive.Signals;

public class Main extends Mod {
    public static LoadedMod self;

    private static final String PAUSE_MENU_BUTTON_NAME = "mindustrytool-pause-button";

    private FeatureSettingDialog featureSettingDialog;

    public Main() {
        Vars.maxSchematicSize = 4000;
        MapResizeDialog.maxSize = 4000;
    }

    @Override
    public void init() {

        Perf.init();
        Signals.init();

        self = Vars.mods.getMod(Main.class);

        if (self == null) {
            Vars.ui.showErrorMessage(Core.bundle.get("error.mod-not-found",
                    "Mod cannot find itself, please contact admin on Discord to fix the problem."));
            return;
        }

        ModInputManager.init();

        SolimVideo.setVideoLoader(new RequestVideoLoader());
        SolimVideo.setDefaultIcons(
                FileIcon.of("play.png"),
                FileIcon.of("pause.png"),
                FileIcon.of("rotate-ccw.png"),
                FileIcon.of("volume-2.png"),
                FileIcon.of("volume-x.png"));

        FeatureManager.register(
                new BackgroundFeature(),
                new QuickAccessFeature(),
                new ChatFeature(),
                new CalloutFeature(),
                new TeamResourceFeature(),
                new TranslationFeature(),
                new SchematicBrowserFeature(),
                new MapBrowserFeature(),
                new PatchBrowserFeature(),
                new VisualizerFeature(),
                new LogicVisualizerFeature(),
                new PlayerConnectFeature(),
                new HealthBarFeature(),
                new DisplayGroupFeature(),
                new CameraZoomFeature(),
                new FreeCameraFeature(),
                new PathfindingFeature(),
                new RangeDisplayFeature(),
                new PrettyChatFeature(),
                new AutoplayFeature(),
                new WavePreviewFeature(),
                new SaveSyncFeature(),
                new GodModeFeature(),
                new SmartDrillFeature(),
                new SmartUpgradeFeature(),
                new MusicFeature(),
                new BlockStatsDisplayFeature(),
                new ToggleRenderingFeature(),
                new TimeControlFeature(),
                new JoystickFeature(),
                new QuickSchematicGridFeature(),
                new ScreenshotFeature(),
                new EmojiFeature(),
                new GriefAlertFeature(),
                new QuickRotateFeature(),
                new MapRulesFeature(),
                new ArmyControlFeature());

        Events.on(ClientLoadEvent.class, event -> {
            registerMindustryToolButton();
            registerPauseMenuButton();

            Github.prefetchAll();
            UpdateService.getInstance().checkForUpdate(() -> {
                Core.app.post(() -> {
                    boolean hasCrashed = new CrashReportService().checkForCrashes();
                    if (hasCrashed) {
                        FeatureManager.disableAll();
                    }
                    FileIcon.load();
                    FeatureManager.init();
                    AuthOverlay.getInstance().init();
                    MindustryAuthProvider.getInstance().init();
                    ServerService.getInstance().init();
                    PacketReplacer.replace();
                });
            });
        });
    }

    private void registerMindustryToolButton() {
        Core.app.post(() -> {
            try {
                Vars.ui.menufrag.addButton(Core.bundle.get("menu.mindustry-tool"), FileIcon.of("mindustrytool.png"),
                        this::showFeatureSettings);
            } catch (Exception err) {
                Vars.ui.showException(err);
            }
        });
    }

    private void registerPauseMenuButton() {
        if (Vars.ui.paused == null) {
            return;
        }

        Vars.ui.paused.shown(this::ensurePauseMenuButton);
    }

    private void ensurePauseMenuButton() {
        if (Vars.ui.paused == null || Vars.ui.paused.cont == null) {
            return;
        }

        Table root = Vars.ui.paused.cont;
        if (root.find(PAUSE_MENU_BUTTON_NAME) != null) {
            return;
        }

        // Arc's Table.getCells() is declared as Seq<Cell>, with a raw Cell argument
        // that cannot be recovered from that API.
        @SuppressWarnings("rawtypes")
        Seq<Cell> cells = root.getCells();
        if (cells.isEmpty()) {
            return;
        }

        boolean hasColspan2 = cells.size >= 2
                && Reflect.<Integer>get(cells.get(cells.size - 2), "colspan") == 2;
        float buttonWidth = Math.min(Core.graphics.getWidth() / Scl.scl() * 0.9f, 450f);
        String label = Core.bundle.get("menu.mindustry-tool");

        Cell<?> addedCell;
        root.row();
        if (Vars.mobile) {
            addedCell = root.buttonRow(label, FileIcon.of("mindustrytool.png"), this::showFeatureSettings);
        } else if (hasColspan2) {
            addedCell = root.button(label, FileIcon.of("mindustrytool.png"), this::showFeatureSettings)
                    .colspan(2)
                    .width(buttonWidth);
        } else {
            addedCell = root.button(label, FileIcon.of("mindustrytool.png"), this::showFeatureSettings);
        }
        root.row();

        if (addedCell != null && addedCell.get() != null) {
            addedCell.get().name = PAUSE_MENU_BUTTON_NAME;
        }

        if (cells.size >= 2) {
            cells.swap(cells.size - 1, cells.size - 2);
        }
    }

    private void showFeatureSettings() {
        if (featureSettingDialog == null) {
            featureSettingDialog = new FeatureSettingDialog();
        }
        featureSettingDialog.show();
    }
}
