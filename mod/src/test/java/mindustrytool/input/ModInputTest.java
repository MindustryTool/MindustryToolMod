package mindustrytool.input;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import arc.Core;
import arc.assets.AssetManager;
import arc.graphics.Camera;
import arc.input.GestureDetector;
import arc.input.GestureDetector.GestureListener;
import arc.input.InputProcessor;
import arc.math.geom.Vec2;
import arc.mock.MockFiles;
import arc.mock.MockInput;
import arc.struct.Queue;
import arc.struct.Seq;
import arc.util.Nullable;
import arc.util.Time;
import mindustry.Vars;
import mindustry.core.ContentLoader;
import mindustry.core.Control;
import mindustry.core.GameState;
import mindustry.core.World;
import mindustry.entities.units.WeaponMount;
import mindustry.game.Rules;
import mindustry.gen.Player;
import mindustry.gen.Unit;
import mindustry.gen.UnitEntity;
import mindustry.input.DesktopInput;
import mindustry.input.MobileInput;
import mindustry.input.PlaceMode;
import mindustry.type.UnitType;
import mindustry.type.Weapon;
import mindustrytool.features.FeatureManager;
import mindustrytool.features.autoplay.AutoplayFeature;
import mindustrytool.features.freecamera.FreeCameraFeature;
import mindustrytool.features.joystick.JoystickFeature;
import mindustrytool.test.MindustryTestEnv;

class ModInputTest extends MindustryTestEnv {

    private static class ForeignDesktopInput extends DesktopInput {
    }

    private static class ForeignMobileInput extends MobileInput {
        boolean panCalled;
        float lastPanDx;
        float lastPanDy;

        @Override
        public boolean pan(float x, float y, float deltaX, float deltaY) {
            panCalled = true;
            lastPanDx = deltaX;
            lastPanDy = deltaY;
            return true;
        }
    }

    private static Control createMockControl() {
        try {
            Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
            Field f = unsafeClass.getDeclaredField("theUnsafe");
            f.setAccessible(true);
            Object unsafe = f.get(null);
            Method allocate = unsafeClass.getMethod("allocateInstance", Class.class);
            return (Control) allocate.invoke(unsafe, Control.class);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static GameState activeGameState() {
        return new GameState() {
            @Override
            public boolean isGame() {
                return true;
            }
        };
    }

    private static UnitEntity createUnit(String name) {
        UnitType type = new UnitType(name);
        type.omniMovement = true;
        type.accel = 0.5f;
        type.hitSize = 8f;
        UnitEntity unit = new UnitEntity() {
            @Override
            public float speed() {
                return 2f;
            }
        };
        unit.type = type;
        unit.plans = new Queue<>();
        return unit;
    }

    private static Player createPlayer(@Nullable Unit controlledUnit, float x, float y) {
        Player player = new Player() {
            @Override
            public boolean dead() {
                return false;
            }

            @Override
            public Unit unit() {
                return controlledUnit;
            }
        };
        player.x = x;
        player.y = y;
        return player;
    }

    private static GestureListener extractListener(GestureDetector detector) {
        try {
            Field f = GestureDetector.class.getDeclaredField("listener");
            f.setAccessible(true);
            return (GestureListener) f.get(detector);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @BeforeAll
    static void initCore() {
        Core.files = new MockFiles();
        Core.assets = new AssetManager();
        Core.camera = new Camera();
        Core.input = new MockInput();
        if (Vars.content == null) {
            Vars.content = new ContentLoader();
        }
    }

    @BeforeEach
    void setUp() {
        Vars.control = createMockControl();
        Vars.mobile = false;
        Vars.world = new World();
        Vars.state = activeGameState();
        Vars.state.rules = new Rules();
        Core.scene = null;
        Core.input.getInputProcessors().clear();
        Core.settings.put("detach-camera", false);
        Time.delta = 1f;
        ModInputManager.resetState();
    }

    @AfterEach
    void tearDown() {
        ModInputManager.resetState();
        ModInputManager.removeGestureDetector();
        Core.settings.put("detach-camera", false);
        Vars.control = null;
        Vars.player = null;
        Vars.world = null;
        Vars.state = null;
        Time.delta = 1f;
        flushEffects();
    }

    @Test
    void foreignDesktopAndMobileInputsAreNeverReplaced() {
        ForeignDesktopInput desktop = new ForeignDesktopInput();
        Vars.control.input = desktop;

        ModInputManager.onUpdate();
        ModInputManager.onAfterGameUpdate();
        ModInputManager.onPreDraw();
        ModInputManager.ensureGestureDetector();

        assertSame(desktop, Vars.control.input);

        ForeignMobileInput mobile = new ForeignMobileInput();
        Vars.control.input = mobile;

        ModInputManager.onUpdate();
        ModInputManager.onAfterGameUpdate();
        ModInputManager.onPreDraw();
        ModInputManager.ensureGestureDetector();

        assertSame(mobile, Vars.control.input);
    }

    @Test
    void desktopFreeCamTemporarilySetsAndRestoresDetachCameraSetting() {
        FreeCameraFeature freeCam = new FreeCameraFeature();
        FeatureManager.register(freeCam);
        freeCam.setEnabled(true);
        Vars.control.input = new ForeignDesktopInput();
        Core.settings.put("detach-camera", false);

        ModInputManager.onUpdate();
        assertTrue(Core.settings.getBool("detach-camera", false));

        ModInputManager.onPreDraw();
        assertFalse(Core.settings.getBool("detach-camera", false));
    }

    @Test
    void desktopFreeCamPreservesUserDetachCameraSetting() {
        FreeCameraFeature freeCam = new FreeCameraFeature();
        FeatureManager.register(freeCam);
        freeCam.setEnabled(true);
        Vars.control.input = new ForeignDesktopInput();
        Core.settings.put("detach-camera", true);

        ModInputManager.onUpdate();
        assertTrue(Core.settings.getBool("detach-camera", false));

        ModInputManager.onPreDraw();
        assertTrue(Core.settings.getBool("detach-camera", false));
    }

    @Test
    void desktopFreeCamUndoesForeignInputMovementTowardCamera() {
        FreeCameraFeature freeCam = new FreeCameraFeature();
        FeatureManager.register(freeCam);
        freeCam.setEnabled(true);
        Vars.control.input = new ForeignDesktopInput();

        final Vec2 capturedMovePref = new Vec2(99f, 99f);
        UnitEntity unit = new UnitEntity() {
            @Override
            public float speed() {
                return 2f;
            }

            @Override
            public void movePref(Vec2 vec) {
                capturedMovePref.set(vec);
            }
        };
        UnitType type = new UnitType("test-desktop-freecam-undo");
        type.omniMovement = true;
        type.accel = 0.5f;
        unit.type = type;
        unit.plans = new Queue<>();
        unit.vel.set(0.25f, -0.5f);
        unit.rotation = 42f;
        Vars.player = createPlayer(unit, 100f, 100f);

        ModInputManager.onAfterGameUpdate();

        unit.vel.set(5f, 5f);
        unit.rotation = 180f;

        ModInputManager.onPreDraw();

        assertEquals(0f, capturedMovePref.x, 0.001f);
        assertEquals(0f, capturedMovePref.y, 0.001f);
        assertEquals(0.25f, unit.vel.x, 0.001f);
        assertEquals(-0.5f, unit.vel.y, 0.001f);
        assertEquals(42f, unit.rotation, 0.001f);
    }

    @Test
    void desktopJoystickBlendsWithZeroForeignVelocity() {
        JoystickFeature joystick = new JoystickFeature();
        FeatureManager.register(joystick);
        joystick.setEnabled(true);
        joystick.moveVector.set(1f, 0f);
        Vars.control.input = new ForeignDesktopInput();

        final Vec2 capturedMovePref = new Vec2();
        UnitEntity unit = new UnitEntity() {
            @Override
            public float speed() {
                return 2f;
            }

            @Override
            public void movePref(Vec2 vec) {
                capturedMovePref.set(vec);
            }
        };
        UnitType type = new UnitType("test-desktop-joystick");
        type.omniMovement = true;
        unit.type = type;
        unit.plans = new Queue<>();
        Vars.player = createPlayer(unit, 100f, 100f);

        ModInputManager.onAfterGameUpdate();
        unit.vel.set(-3f, 4f);
        ModInputManager.onPreDraw();

        assertEquals(0f, unit.vel.x, 0.001f);
        assertEquals(0f, unit.vel.y, 0.001f);
        assertEquals(2f, capturedMovePref.x, 0.001f);
        assertEquals(0f, capturedMovePref.y, 0.001f);
    }

    @Test
    void desktopAutoplayRestoresStateAndSkipsMovePrefWhenFreeCamActive() {
        AutoplayFeature autoplay = new AutoplayFeature();
        FeatureManager.register(autoplay);
        autoplay.setEnabled(true);

        FreeCameraFeature freeCam = new FreeCameraFeature();
        FeatureManager.register(freeCam);
        freeCam.setEnabled(true);

        Vars.control.input = new ForeignDesktopInput();

        final boolean[] movePrefCalled = new boolean[1];
        UnitEntity unit = new UnitEntity() {
            @Override
            public float speed() {
                return 2f;
            }

            @Override
            public void movePref(Vec2 vec) {
                movePrefCalled[0] = true;
            }
        };
        UnitType type = new UnitType("test-desktop-autoplay-restore");
        type.omniMovement = true;
        unit.type = type;
        unit.plans = new Queue<>();
        WeaponMount mount = new WeaponMount(new Weapon("test-weapon"));
        mount.aimX = 12f;
        mount.aimY = 34f;
        mount.shoot = true;
        mount.rotate = true;
        unit.mounts = new WeaponMount[] { mount };
        unit.vel.set(1f, 2f);
        unit.rotation = 90f;
        unit.aimX = 12f;
        unit.aimY = 34f;
        unit.isShooting = true;

        Player player = createPlayer(unit, 100f, 100f);
        player.boosting = true;
        player.mouseX = 12f;
        player.mouseY = 34f;
        player.shooting = true;
        Vars.player = player;

        ModInputManager.onAfterGameUpdate();

        unit.vel.set(9f, 9f);
        unit.rotation = 0f;
        unit.aimX = 999f;
        unit.aimY = 999f;
        unit.isShooting = false;
        mount.aimX = 999f;
        mount.aimY = 999f;
        mount.shoot = false;
        mount.rotate = false;
        player.boosting = false;
        player.mouseX = 999f;
        player.mouseY = 999f;
        player.shooting = false;

        ModInputManager.onPreDraw();

        assertFalse(movePrefCalled[0]);
        assertEquals(1f, unit.vel.x, 0.001f);
        assertEquals(2f, unit.vel.y, 0.001f);
        assertEquals(90f, unit.rotation, 0.001f);
        assertEquals(12f, unit.aimX, 0.001f);
        assertEquals(34f, unit.aimY, 0.001f);
        assertTrue(unit.isShooting);
        assertEquals(12f, mount.aimX, 0.001f);
        assertEquals(34f, mount.aimY, 0.001f);
        assertTrue(mount.shoot);
        assertTrue(mount.rotate);
        assertTrue(player.boosting);
        assertEquals(12f, player.mouseX, 0.001f);
        assertEquals(34f, player.mouseY, 0.001f);
        assertTrue(player.shooting);
    }

    @Test
    void desktopDoesNothingWhenAllFeaturesDisabledAndVanillaDetachOn() {
        FreeCameraFeature freeCam = new FreeCameraFeature();
        FeatureManager.register(freeCam);
        freeCam.setEnabled(false);
        Core.settings.put("detach-camera", true);
        Vars.control.input = new ForeignDesktopInput();

        UnitEntity unit = createUnit("test-vanilla-detach-untouched");
        unit.vel.set(3f, 4f);
        Vars.player = createPlayer(unit, 100f, 100f);

        ModInputManager.onUpdate();
        ModInputManager.onAfterGameUpdate();
        unit.vel.set(5f, 6f);
        ModInputManager.onPreDraw();

        assertTrue(Core.settings.getBool("detach-camera", false));
        assertEquals(5f, unit.vel.x, 0.001f);
        assertEquals(6f, unit.vel.y, 0.001f);
    }

    @Test
    void mobileFreeCamBrakesUnitAndClearsCameraDistanceBoost() {
        FreeCameraFeature freeCam = new FreeCameraFeature();
        FeatureManager.register(freeCam);
        freeCam.setEnabled(true);
        Vars.control.input = new ForeignMobileInput();
        Core.camera.position.set(500f, 500f);

        UnitEntity unit = createUnit("test-mobile-freecam");
        unit.vel.set(0f, 0f);
        Player player = createPlayer(unit, 100f, 100f);
        Vars.player = player;

        ModInputManager.onAfterGameUpdate();
        unit.vel.set(2f, 2f);
        player.boosting = true;
        ModInputManager.onPreDraw();

        assertEquals(0f, unit.vel.x, 0.001f);
        assertEquals(0f, unit.vel.y, 0.001f);
        assertFalse(player.boosting);
    }

    @Test
    void mobileJoystickOverridesForeignInputMovement() {
        JoystickFeature joystick = new JoystickFeature();
        FeatureManager.register(joystick);
        joystick.setEnabled(true);
        joystick.activePointer = 0;
        joystick.moveVector.set(1f, 0f);

        ForeignMobileInput mobile = new ForeignMobileInput();
        Vars.control.input = mobile;
        Core.camera.position.set(100f, 500f);

        final Vec2 capturedMovePref = new Vec2();
        UnitEntity unit = new UnitEntity() {
            @Override
            public float speed() {
                return 2f;
            }

            @Override
            public void movePref(Vec2 vec) {
                capturedMovePref.set(vec);
            }
        };
        UnitType type = new UnitType("test-mobile-joystick-override");
        type.omniMovement = true;
        type.accel = 0.5f;
        type.hitSize = 8f;
        unit.type = type;
        unit.plans = new Queue<>();
        Vars.player = createPlayer(unit, 100f, 100f);

        ModInputManager.onAfterGameUpdate();
        ModInputManager.onPreDraw();

        assertTrue(capturedMovePref.x > 0f);
        assertSame(mobile, Vars.control.input);
    }

    @Test
    void mobileAutoplayYieldsWithoutKnobAndAllowsManualJoystickWithKnob() {
        AutoplayFeature autoplay = new AutoplayFeature();
        FeatureManager.register(autoplay);
        autoplay.setEnabled(true);

        JoystickFeature joystick = new JoystickFeature();
        FeatureManager.register(joystick);
        joystick.setEnabled(true);
        joystick.moveVector.set(1f, 0f);
        joystick.activePointer = -1;

        Vars.control.input = new ForeignMobileInput();

        final Vec2 capturedMovePref = new Vec2();
        final boolean[] movePrefCalled = new boolean[1];
        UnitEntity unit = new UnitEntity() {
            @Override
            public float speed() {
                return 2f;
            }

            @Override
            public void movePref(Vec2 vec) {
                movePrefCalled[0] = true;
                capturedMovePref.set(vec);
            }
        };
        UnitType type = new UnitType("test-mobile-autoplay-joystick");
        type.omniMovement = true;
        type.accel = 0.5f;
        type.hitSize = 8f;
        unit.type = type;
        unit.plans = new Queue<>();
        Vars.player = createPlayer(unit, 100f, 100f);

        ModInputManager.onAfterGameUpdate();
        ModInputManager.onPreDraw();
        assertFalse(movePrefCalled[0]);

        joystick.activePointer = 0;
        ModInputManager.onAfterGameUpdate();
        ModInputManager.onPreDraw();
        assertTrue(movePrefCalled[0]);
        assertTrue(capturedMovePref.x > 0f);
    }

    @Test
    void ensureGestureDetectorInsertsBeforeForeignDetectorAndIsIdempotent() {
        ForeignMobileInput mobile = new ForeignMobileInput();
        GestureDetector foreignDetector = new GestureDetector(20f, 0.5f, 0.3f, 0.15f, mobile);
        mobile.detector = foreignDetector;
        Vars.control.input = mobile;
        Core.input.addProcessor(foreignDetector);
        Core.input.addProcessor(mobile);

        ModInputManager.ensureGestureDetector();
        ModInputManager.ensureGestureDetector();

        Seq<InputProcessor> processors = Core.input.getInputProcessors();
        int modIndex = processors.indexOf(ModInputManager.getGestureDetector(), true);
        int foreignIndex = processors.indexOf(foreignDetector, true);
        assertTrue(modIndex >= 0);
        assertEquals(foreignIndex - 1, modIndex);
        assertEquals(3, processors.size);
    }

    @Test
    void gesturePinchForwardsToForeignMobilePanWhenKnobHeld() {
        JoystickFeature joystick = new JoystickFeature();
        FeatureManager.register(joystick);
        joystick.setEnabled(true);
        joystick.activePointer = 0;

        ForeignMobileInput mobile = new ForeignMobileInput();
        Vars.control.input = mobile;

        GestureListener listener = extractListener(ModInputManager.getGestureDetector());
        Vec2 p1 = new Vec2(10f, 10f);
        Vec2 p2Start = new Vec2(100f, 100f);
        Vec2 p2Move = new Vec2(115f, 125f);

        assertTrue(listener.pinch(p1, p2Start, p1, p2Start));
        assertFalse(mobile.panCalled);

        assertTrue(listener.pinch(p1, p2Start, p1, p2Move));
        assertTrue(mobile.panCalled);
        assertEquals(15f, mobile.lastPanDx, 0.001f);
        assertEquals(25f, mobile.lastPanDy, 0.001f);

        listener.pinchStop();
        assertFalse(ModInputManager.pinchPanning);
        assertFalse(ModInputManager.isPanning);

        joystick.activePointer = -1;
        assertFalse(listener.pinch(p1, p2Start, p1, p2Move));
    }

    @Test
    void updateMobileCameraRespectsJoystickFreeCamAndForeignMobileState() {
        ForeignMobileInput mobile = new ForeignMobileInput();
        Vars.control.input = mobile;
        UnitEntity unit = createUnit("test-mobile-cam");
        unit.x = 100f;
        unit.y = 100f;
        Vars.player = createPlayer(unit, 100f, 100f);
        Core.camera.position.set(500f, 500f);

        JoystickFeature joystick = new JoystickFeature();
        FeatureManager.register(joystick);
        joystick.setEnabled(false);

        FreeCameraFeature freeCam = new FreeCameraFeature();
        FeatureManager.register(freeCam);
        freeCam.setEnabled(false);

        ModInputManager.onPreDraw();
        assertEquals(500f, Core.camera.position.x, 0.001f);

        joystick.setEnabled(true);
        mobile.lineMode = true;
        ModInputManager.onPreDraw();
        assertEquals(500f, Core.camera.position.x, 0.001f);

        mobile.lineMode = false;
        mobile.selecting = true;
        ModInputManager.onPreDraw();
        assertEquals(500f, Core.camera.position.x, 0.001f);

        mobile.selecting = false;
        mobile.mode = PlaceMode.placing;
        ModInputManager.onPreDraw();
        assertEquals(500f, Core.camera.position.x, 0.001f);

        mobile.mode = PlaceMode.none;
        freeCam.setEnabled(true);
        ModInputManager.onPreDraw();
        assertEquals(500f, Core.camera.position.x, 0.001f);

        freeCam.setEnabled(false);
        ModInputManager.cancelPanDelay();
        ModInputManager.onPreDraw();
        assertTrue(Core.camera.position.x < 500f);
        assertTrue(Core.camera.position.y < 500f);
    }

    @Test
    void snapToPlayerResetsForeignDesktopAndMobilePanState() {
        FreeCameraFeature feature = new FreeCameraFeature();
        Player player = createPlayer(null, 240f, 360f);
        Vars.player = player;

        ForeignDesktopInput desktop = new ForeignDesktopInput();
        desktop.panning = true;
        UnitEntity spectated = UnitEntity.create();
        desktop.spectating = spectated;
        Vars.control.input = desktop;

        feature.snapToPlayer();
        assertFalse(desktop.panning);
        assertNull(desktop.spectating);
        assertEquals(240f, Core.camera.position.x, 0.001f);
        assertEquals(360f, Core.camera.position.y, 0.001f);

        ForeignMobileInput mobile = new ForeignMobileInput();
        mobile.spectating = spectated;
        Vars.control.input = mobile;
        ModInputManager.isPanning = true;
        ModInputManager.pinchPanning = true;
        ModInputManager.lastPanTime = Time.millis();

        feature.snapToPlayer();
        assertNull(mobile.spectating);
        assertFalse(ModInputManager.isPanning);
        assertFalse(ModInputManager.pinchPanning);
        assertEquals(0L, ModInputManager.lastPanTime);
    }

    @Test
    void cancelPanDelayAndResetStateAreSafeWhenControlNull() {
        Vars.control = null;
        assertDoesNotThrow(ModInputManager::cancelPanDelay);
        assertDoesNotThrow(ModInputManager::resetState);
        assertDoesNotThrow(ModInputManager::ensureGestureDetector);
    }
}
