package mindustrytool.input;

import arc.Core;
import arc.Events;
import arc.input.GestureDetector;
import arc.input.GestureDetector.GestureListener;
import arc.input.InputProcessor;
import arc.input.KeyCode;
import arc.math.Mathf;
import arc.math.geom.Rect;
import arc.math.geom.Vec2;
import arc.struct.Seq;
import arc.util.Nullable;
import arc.util.Time;
import mindustry.Vars;
import mindustry.entities.EntityCollisions;
import mindustry.entities.EntityCollisions.SolidPred;
import mindustry.entities.units.WeaponMount;
import mindustry.game.EventType.ClientLoadEvent;
import mindustry.game.EventType.ResetEvent;
import mindustry.game.EventType.Trigger;
import mindustry.game.EventType.WorldLoadEvent;
import mindustry.gen.Mechc;
import mindustry.gen.Unit;
import mindustry.input.Binding;
import mindustry.input.DesktopInput;
import mindustry.input.InputHandler;
import mindustry.input.MobileInput;
import mindustry.input.PlaceMode;
import mindustrytool.features.FeatureManager;
import mindustrytool.features.autoplay.AutoplayFeature;
import mindustrytool.features.freecamera.FreeCameraFeature;
import mindustrytool.features.joystick.JoystickFeature;

public final class ModInputManager {

    private static final String DETACH_CAMERA_KEY = "detach-camera";
    private static final float JOYSTICK_OFFSET = 80f;
    private static final float ATTRACT_DISTANCE = 15f;
    private static final float BOOST_DISTANCE = 85f;
    private static final long PAN_FOLLOW_DELAY_MILLIS = 500L;
    private static final SolidPred SOLID_PRED = EntityCollisions::solid;

    private static final Vec2 movement = new Vec2();
    private static final Vec2 targetPos = new Vec2();
    private static final Vec2 tmpVec = new Vec2();
    private static final Vec2 lastPinchPan = new Vec2();
    private static final Rect hitboxRect = new Rect();
    private static final GestureDetector gestureDetector = new GestureDetector(
            20f, 0.5f, 0.3f, 0.15f, new ModGestureListener());

    private static boolean initialized;
    private static boolean detachOverrideActive;
    private static boolean snapshotValid;
    private static @Nullable Unit snapshotUnit;
    private static float savedVelX;
    private static float savedVelY;
    private static float savedRotation;
    private static float savedAimX;
    private static float savedAimY;
    private static boolean savedIsShooting;
    private static boolean savedBoosting;
    private static float savedPlayerMouseX;
    private static float savedPlayerMouseY;
    private static boolean savedPlayerShooting;
    private static int savedMountCount;
    private static float[] savedMountAimX = new float[0];
    private static float[] savedMountAimY = new float[0];
    private static boolean[] savedMountShoot = new boolean[0];
    private static boolean[] savedMountRotate = new boolean[0];

    static boolean pinchPanning;
    static boolean isPanning;
    static long lastPanTime;

    private ModInputManager() {
    }

    public static void init() {
        if (initialized) {
            return;
        }
        initialized = true;
        Events.on(ClientLoadEvent.class, e -> Core.app.post(ModInputManager::ensureGestureDetector));
        Events.on(WorldLoadEvent.class, e -> Core.app.post(ModInputManager::ensureGestureDetector));
        Events.on(ResetEvent.class, e -> resetState());
        Events.run(Trigger.update, ModInputManager::onUpdate);
        Events.run(Trigger.afterGameUpdate, ModInputManager::onAfterGameUpdate);
        Events.run(Trigger.preDraw, ModInputManager::onPreDraw);
    }

    public static void cancelPanDelay() {
        isPanning = false;
        pinchPanning = false;
        lastPanTime = 0L;
    }

    public static void restoreDetachCamera() {
        if (!detachOverrideActive) {
            return;
        }
        detachOverrideActive = false;
        if (Core.settings != null) {
            Core.settings.put(DETACH_CAMERA_KEY, false);
        }
    }

    static void ensureGestureDetector() {
        if (Core.input == null) {
            return;
        }
        if (!isMobileInput()) {
            removeGestureDetector();
            return;
        }
        
        Seq<InputProcessor> processors = Core.input.getInputProcessors();
        InputHandler input = Vars.control != null ? Vars.control.input : null;
        GestureDetector targetDetector = input != null ? input.detector : null;
        int targetIndex = targetDetector != null ? processors.indexOf(targetDetector, true) : -1;
        int currentIndex = processors.indexOf(gestureDetector, true);

        if (targetIndex >= 0) {
            if (currentIndex >= 0 && currentIndex == targetIndex - 1) {
                return;
            }
            if (currentIndex >= 0) {
                processors.remove(currentIndex);
                if (currentIndex < targetIndex) {
                    targetIndex--;
                }
            }
            processors.insert(targetIndex, gestureDetector);
            return;
        }

        int sceneIndex = Core.scene != null ? processors.indexOf(Core.scene, true) : -1;
        int desiredIndex = sceneIndex >= 0 ? sceneIndex + 1 : 0;
        if (currentIndex == desiredIndex) {
            return;
        }
        if (currentIndex >= 0) {
            processors.remove(currentIndex);
            if (currentIndex < desiredIndex) {
                desiredIndex--;
            }
        }
        processors.insert(desiredIndex, gestureDetector);
    }

    static void removeGestureDetector() {
        if (Core.input != null) {
            Core.input.removeProcessor(gestureDetector);
        }
    }

    static GestureDetector getGestureDetector() {
        return gestureDetector;
    }

    static void resetState() {
        restoreDetachCamera();
        snapshotValid = false;
        snapshotUnit = null;
        savedMountCount = 0;
        cancelPanDelay();
    }

    static void onUpdate() {
        boolean freeCam = FreeCameraFeature.isFreeCam();
        JoystickFeature jf = FeatureManager.getFeature(JoystickFeature.class);
        boolean joystickActive = jf != null && jf.isEnabled();
        if (!freeCam && !joystickActive) {
            restoreDetachCamera();
            return;
        }

        if (isMobileInput()) {
            restoreDetachCamera();
            if (joystickActive) {
                ensureGestureDetector();
            }
            return;
        }

        if (freeCam && isDesktopInput() && Core.settings != null) {
            if (!detachOverrideActive && !Core.settings.getBool(DETACH_CAMERA_KEY, false)) {
                Core.settings.put(DETACH_CAMERA_KEY, true);
                detachOverrideActive = true;
            }
        } else {
            restoreDetachCamera();
        }
    }

    static void onAfterGameUpdate() {
        snapshotValid = false;
        snapshotUnit = null;
        savedMountCount = 0;

        boolean freeCam = FreeCameraFeature.isFreeCam();
        JoystickFeature jf = FeatureManager.getFeature(JoystickFeature.class);
        boolean joystickActive = jf != null && jf.isEnabled();
        AutoplayFeature af = FeatureManager.getFeature(AutoplayFeature.class);
        boolean autoplaying = af != null && af.isEnabled();
        if (!freeCam && !joystickActive && !autoplaying) {
            return;
        }

        if (Vars.state == null || !Vars.state.isGame() || Vars.player == null || Vars.player.dead()) {
            return;
        }
        Unit unit = Vars.player.unit();
        if (unit == null || unit.dead || unit.type == null) {
            return;
        }

        snapshotUnit = unit;
        savedVelX = unit.vel.x;
        savedVelY = unit.vel.y;
        savedRotation = unit.rotation;
        savedAimX = unit.aimX;
        savedAimY = unit.aimY;
        savedIsShooting = unit.isShooting;
        savedBoosting = Vars.player.boosting;
        savedPlayerMouseX = Vars.player.mouseX;
        savedPlayerMouseY = Vars.player.mouseY;
        savedPlayerShooting = Vars.player.shooting;
        if (autoplaying && unit.mounts != null) {
            snapshotMounts(unit.mounts);
        }
        snapshotValid = true;
    }

    static void onPreDraw() {
        restoreDetachCamera();

        boolean hasSnapshot = snapshotValid;
        Unit savedUnit = snapshotUnit;
        snapshotValid = false;
        snapshotUnit = null;

        boolean freeCam = FreeCameraFeature.isFreeCam();
        JoystickFeature jf = FeatureManager.getFeature(JoystickFeature.class);
        boolean joystickActive = jf != null && jf.isEnabled();
        AutoplayFeature af = FeatureManager.getFeature(AutoplayFeature.class);
        boolean autoplaying = af != null && af.isEnabled();
        if (!freeCam && !joystickActive && !autoplaying) {
            return;
        }

        if (Vars.state == null || !Vars.state.isGame() || Vars.player == null || Vars.player.dead()) {
            return;
        }
        Unit unit = Vars.player.unit();
        if (unit == null || unit.dead || unit.type == null) {
            return;
        }

        boolean mobile = isMobileInput();
        if (hasSnapshot && savedUnit == unit) {
            if (mobile) {
                applyMobilePostControl(unit, jf, joystickActive, freeCam, autoplaying);
            } else {
                applyDesktopPostControl(unit, jf, joystickActive, freeCam, autoplaying);
            }
        }
        if (mobile && joystickActive && !freeCam) {
            updateMobileCamera(unit);
        }
    }

    private static void applyDesktopPostControl(Unit unit, @Nullable JoystickFeature jf, boolean joystickActive,
            boolean freeCam, boolean autoplaying) {
        Vec2 joystick = joystickActive && jf != null ? jf.moveVector : Vec2.ZERO;
        boolean hasJoystickVec = !joystick.isZero();
        if (!freeCam && !hasJoystickVec && !autoplaying) {
            return;
        }

        float speed = unit.speed();
        float xa = freeCam || Core.input == null ? 0f : Core.input.axis(Binding.moveX);
        float ya = freeCam || Core.input == null ? 0f : Core.input.axis(Binding.moveY);

        if (autoplaying) {
            restoreAutoplayState(unit);
            computeDesktopMovement(speed, xa, ya, joystick, hasJoystickVec, freeCam);
            if (!movement.isZero()) {
                unit.movePref(movement);
            }
            return;
        }

        boolean boosted = unit instanceof Mechc && unit.isFlying();
        unit.vel.set(savedVelX, savedVelY);
        if (!isAimingCursor(unit, boosted)) {
            unit.rotation = savedRotation;
        }
        if (hasJoystickVec) {
            computeDesktopMovement(speed, xa, ya, joystick, true, freeCam);
            unit.movePref(movement);
        } else {
            movement.setZero();
            unit.movePref(movement);
        }
    }

    private static void computeDesktopMovement(float speed, float xa, float ya, Vec2 joystick, boolean hasJoystickVec,
            boolean freeCam) {
        if (hasJoystickVec) {
            movement.set(xa, ya);
            if (movement.len() > 1f) {
                movement.nor();
            }
            movement.add(joystick).limit(1f).scl(speed);
        } else if (!freeCam && Core.input != null && Core.input.keyDown(Binding.mouseMove)) {
            movement.set(xa, ya).nor().scl(speed);
            float mousePull = 1f / 25f * speed;
            movement.add((Core.input.mouseWorldX() - Vars.player.x) * mousePull,
                    (Core.input.mouseWorldY() - Vars.player.y) * mousePull).limit(speed);
        } else {
            movement.set(xa, ya).nor().scl(speed);
        }
    }

    private static void applyMobilePostControl(Unit unit, @Nullable JoystickFeature jf, boolean joystickActive,
            boolean freeCam, boolean autoplaying) {
        if (!freeCam && !joystickActive && !autoplaying) {
            return;
        }

        InputHandler input = Vars.control != null ? Vars.control.input : null;
        if (!autoplaying && input instanceof MobileInput && ((MobileInput) input).payloadTarget != null) {
            return;
        }

        float speed = unit.speed();
        if (autoplaying) {
            restoreAutoplayState(unit);
            if (joystickActive && jf != null && jf.isKnobHeld() && !jf.moveVector.isZero()) {
                targetPos.set(Vars.player).add(tmpVec.set(jf.moveVector).nor().scl(JOYSTICK_OFFSET));
                movement.set(targetPos).sub(Vars.player).limit(speed);
                movement.setAngle(Mathf.slerp(movement.angle(), unit.vel.angle(), 0.05f));
                if (!Vars.player.within(targetPos, ATTRACT_DISTANCE) && !movement.isZero()) {
                    unit.movePref(movement);
                }
            }
            return;
        }

        boolean boosted = unit instanceof Mechc && unit.isFlying();
        unit.vel.set(savedVelX, savedVelY);
        if (!isAimingCursor(unit, boosted)) {
            unit.rotation = savedRotation;
        }

        if (joystickActive && jf != null) {
            if (!jf.moveVector.isZero() && !Vars.player.dead()) {
                targetPos.set(Vars.player).add(tmpVec.set(jf.moveVector).nor().scl(JOYSTICK_OFFSET));
            } else {
                targetPos.set(Vars.player);
            }
            movement.set(targetPos).sub(Vars.player).limit(speed);
            movement.setAngle(Mathf.slerp(movement.angle(), unit.vel.angle(), 0.05f));
            if (Vars.player.within(targetPos, ATTRACT_DISTANCE)) {
                movement.setZero();
                unit.vel.approachDelta(Vec2.ZERO, speed * unit.type.accel / 2f);
            }
            Vars.player.boosting = isSolidOverlap(unit) || !unit.within(targetPos, BOOST_DISTANCE);
            unit.movePref(movement);
        } else {
            movement.setZero();
            unit.vel.approachDelta(Vec2.ZERO, speed * unit.type.accel / 2f);
            Vars.player.boosting = isSolidOverlap(unit);
        }
    }

    static void updateMobileCamera(Unit unit) {
        if (isPanning || pinchPanning || Time.timeSinceMillis(lastPanTime) <= PAN_FOLLOW_DELAY_MILLIS) {
            return;
        }
        InputHandler input = Vars.control != null ? Vars.control.input : null;
        if (input instanceof MobileInput) {
            MobileInput mobileInput = (MobileInput) input;
            if (mobileInput.lineMode || mobileInput.selecting || mobileInput.mode != PlaceMode.none) {
                return;
            }
        }
        Core.camera.position.lerpDelta(unit, 0.08f);
    }

    private static void restoreAutoplayState(Unit unit) {
        unit.vel.set(savedVelX, savedVelY);
        unit.rotation = savedRotation;
        unit.aimX = savedAimX;
        unit.aimY = savedAimY;
        unit.isShooting = savedIsShooting;
        Vars.player.boosting = savedBoosting;
        Vars.player.mouseX = savedPlayerMouseX;
        Vars.player.mouseY = savedPlayerMouseY;
        Vars.player.shooting = savedPlayerShooting;
        if (unit.mounts != null && savedMountCount > 0) {
            int count = Math.min(savedMountCount, unit.mounts.length);
            for (int i = 0; i < count; i++) {
                WeaponMount mount = unit.mounts[i];
                mount.aimX = savedMountAimX[i];
                mount.aimY = savedMountAimY[i];
                mount.shoot = savedMountShoot[i];
                mount.rotate = savedMountRotate[i];
            }
        }
    }

    private static void snapshotMounts(WeaponMount[] mounts) {
        int len = mounts.length;
        if (savedMountAimX.length < len) {
            savedMountAimX = new float[len];
            savedMountAimY = new float[len];
            savedMountShoot = new boolean[len];
            savedMountRotate = new boolean[len];
        }
        for (int i = 0; i < len; i++) {
            WeaponMount mount = mounts[i];
            savedMountAimX[i] = mount.aimX;
            savedMountAimY[i] = mount.aimY;
            savedMountShoot[i] = mount.shoot;
            savedMountRotate[i] = mount.rotate;
        }
        savedMountCount = len;
    }

    private static boolean isAimingCursor(Unit unit, boolean boosted) {
        return unit.type.omniMovement && Vars.player.shooting && unit.type.hasWeapons()
                && unit.type.faceTarget && !boosted;
    }

    private static boolean isSolidOverlap(Unit unit) {
        if (Vars.collisions == null) {
            return false;
        }
        unit.hitbox(hitboxRect);
        hitboxRect.grow(4f);
        return Vars.collisions.overlapsTile(hitboxRect, SOLID_PRED);
    }

    private static boolean isMobileInput() {
        InputHandler input = Vars.control != null ? Vars.control.input : null;
        if (input instanceof MobileInput) {
            return true;
        }
        if (input instanceof DesktopInput) {
            return false;
        }
        return Vars.mobile;
    }

    private static boolean isDesktopInput() {
        InputHandler input = Vars.control != null ? Vars.control.input : null;
        if (input instanceof DesktopInput) {
            return true;
        }
        if (input instanceof MobileInput) {
            return false;
        }
        return !Vars.mobile;
    }

    private static class ModGestureListener implements GestureListener {

        @Override
        public boolean touchDown(float x, float y, int pointer, KeyCode button) {
            return false;
        }

        @Override
        public boolean tap(float x, float y, int count, KeyCode button) {
            return false;
        }

        @Override
        public boolean longPress(float x, float y) {
            return false;
        }

        @Override
        public boolean fling(float velocityX, float velocityY, KeyCode button) {
            return false;
        }

        @Override
        public boolean pan(float x, float y, float deltaX, float deltaY) {
            isPanning = true;
            lastPanTime = Time.millis();
            return false;
        }

        @Override
        public boolean panStop(float x, float y, int pointer, KeyCode button) {
            isPanning = false;
            lastPanTime = Time.millis();
            return false;
        }

        @Override
        public boolean zoom(float initialDistance, float distance) {
            return false;
        }

        @Override
        public boolean pinch(Vec2 initialPointer1, Vec2 initialPointer2, Vec2 pointer1, Vec2 pointer2) {
            JoystickFeature jf = FeatureManager.getFeature(JoystickFeature.class);
            if (jf == null || !jf.isEnabled() || !jf.isKnobHeld()) {
                return false;
            }
            Vec2 panPointer = jf.activePointer == 0 ? pointer2 : pointer1;
            if (!pinchPanning) {
                pinchPanning = true;
                lastPinchPan.set(panPointer);
            } else {
                float dx = panPointer.x - lastPinchPan.x;
                float dy = panPointer.y - lastPinchPan.y;
                lastPinchPan.set(panPointer);
                if (Vars.control != null && Vars.control.input != null) {
                    Vars.control.input.pan(panPointer.x, panPointer.y, dx, dy);
                }
            }
            isPanning = true;
            lastPanTime = Time.millis();
            return true;
        }

        @Override
        public void pinchStop() {
            pinchPanning = false;
            isPanning = false;
            lastPanTime = Time.millis();
        }
    }
}
