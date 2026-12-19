/*
 * Copyright (c) 2024 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.games.input.listener;

import java.awt.DisplayMode;
import java.awt.GraphicsEnvironment;
import java.awt.MouseInfo;
import java.awt.Point;
import java.awt.Rectangle;
import java.io.IOException;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.NoSuchElementException;
import java.util.Properties;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import net.java.games.input.Event;
import vavi.games.input.listener.GamepadInputEventListener.AppInfo;
import vavi.games.input.listener.GamepadInputEventListener.Context;
import vavi.games.input.robot.Key;
import vavi.games.input.robot.RococaRobot;
import vavi.util.event.GenericEvent;

import static org.rococoa.carbon.CarbonCoreLibrary.kVK_ANSI_0;
import static org.rococoa.carbon.CarbonCoreLibrary.kVK_ANSI_2;
import static org.rococoa.carbon.CarbonCoreLibrary.kVK_ANSI_5;
import static org.rococoa.carbon.CarbonCoreLibrary.kVK_ANSI_A;
import static org.rococoa.carbon.CarbonCoreLibrary.kVK_ANSI_D;
import static org.rococoa.carbon.CarbonCoreLibrary.kVK_ANSI_E;
import static org.rococoa.carbon.CarbonCoreLibrary.kVK_ANSI_F;
import static org.rococoa.carbon.CarbonCoreLibrary.kVK_ANSI_Q;
import static org.rococoa.carbon.CarbonCoreLibrary.kVK_ANSI_S;
import static org.rococoa.carbon.CarbonCoreLibrary.kVK_ANSI_W;
import static org.rococoa.carbon.CarbonCoreLibrary.kVK_Control;
import static org.rococoa.carbon.CarbonCoreLibrary.kVK_Escape;
import static org.rococoa.carbon.CarbonCoreLibrary.kVK_F3;
import static org.rococoa.carbon.CarbonCoreLibrary.kVK_F5;
import static org.rococoa.carbon.CarbonCoreLibrary.kVK_F8;
import static org.rococoa.carbon.CarbonCoreLibrary.kVK_Option;
import static org.rococoa.carbon.CarbonCoreLibrary.kVK_Shift;
import static org.rococoa.carbon.CarbonCoreLibrary.kVK_Space;
import static org.rococoa.cocoa.coregraphics.CoreGraphicsLibrary.kCGMouseButtonLeft;
import static org.rococoa.cocoa.coregraphics.CoreGraphicsLibrary.kCGMouseButtonRight;
import static vavi.games.input.helper.JavaVMAppInfo.getPidByMainClassName;


/**
 * MinecraftListener.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2024-03-20 nsano initial version <br>
 */
public class MinecraftListener extends GamepadAdapter {

    private static final Logger logger = System.getLogger(MinecraftListener.class.getName());

    private static final String bundleId = "com.mojang.Minecraft";

    /** minecraft launchers descriptor#dusplayName */
    private static final String[] mcLaunchers;

    static {
        try {
            Properties props = new Properties();
            props.load(MinecraftListener.class.getResourceAsStream("/minecraft.properties"));
            mcLaunchers = props.stringPropertyNames().toArray(String[]::new);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** updates {@link #bounds}, single thread because {@link AppInfo#bounds()} reuses its result object */
    private static final ScheduledExecutorService boundsExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "MinecraftBounds");
        t.setDaemon(true);
        return t;
    });

    /**
     * the interval in milliseconds to poll the minecraft window bounds while minecraft is frontmost,
     * the window moving, resizing is not notified as an app change event.
     */
    private static final long boundsInterval = Long.getLong("vavi.games.input.listener.minecraft.boundsInterval", 1000);

    /** the minecraft app info, for polling the window bounds */
    private volatile AppInfo appInfo;

    /** the polling task of the window bounds, accessed only in synchronized methods */
    private ScheduledFuture<?> boundsTask;

    @Override
    public boolean match(AppInfo a) {
        try {
            if (a.pid() == getPidByMainClassName(mcLaunchers)) {
                appInfo = a;
                boundsExecutor.execute(this::updateBounds);
                return true;
            }
        } catch (NoSuchElementException e) {
//logger.log(Level.ERROR, e.getMessage(), e);
        }
        return false;
    }

    /** gets the current minecraft window bounds, runs on {@link #boundsExecutor} */
    private void updateBounds() {
        try {
            AppInfo a = appInfo;
            if (a == null) {
                return;
            }
            Rectangle b = a.bounds();
            if (b != null && b.width > 0 && b.height > 0) {
                Rectangle nb = new Rectangle(b); // AppInfo#bounds() returns a reused object
                Rectangle ob = bounds.getAndSet(nb);
                if (!nb.equals(ob)) {
logger.log(Level.DEBUG, "minecraft window bounds: " + nb);
                }
            }
        } catch (Throwable t) {
            // don't let the exception kill the scheduled polling
logger.log(Level.DEBUG, t.getMessage(), t);
        }
    }

    /** starts polling the window bounds */
    private synchronized void startBoundsPolling() {
        if (boundsTask == null || boundsTask.isDone()) {
            boundsTask = boundsExecutor.scheduleWithFixedDelay(this::updateBounds, 0, boundsInterval, TimeUnit.MILLISECONDS);
        }
    }

    /** stops polling the window bounds */
    private synchronized void stopBoundsPolling() {
        if (boundsTask != null) {
            boundsTask.cancel(false);
            boundsTask = null;
        }
    }

    // ----

    private final RococaRobot robot = new RococaRobot();

    private long prev = System.currentTimeMillis();

    private final DisplayMode dm = GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice().getDisplayMode();
    private static final float deadZone = 6;
    private static final float threshold = 30;
    private static final int intervalWheel = 6;
    private static final float d = 1600;

    private Point point;
    private int dx, dy;

    private boolean moved;

    private final AtomicReference<Rectangle> bounds = new AtomicReference<>();

    /**
     * the cursor moved by the gamepad is kept this pixels inside of edges,
     * not to fire screen edge/corner features (e.g. hot corners) when the window is full screen.
     */
    private static final int edgeMargin = Integer.getInteger("vavi.games.input.listener.minecraft.edgeMargin", 8);

    /**
     * @after {@link #point}
     */
    private void normalizePoint() {
        Rectangle b = bounds.get();
        if (b != null) {
            clampPoint(b.x, b.y, b.width, b.height);
        } else {
            clampPoint(0, 0, dm.getWidth(), dm.getHeight());
        }
    }

    /** clamps {@link #point} into the area shrunk by {@link #edgeMargin} */
    private void clampPoint(int x, int y, int width, int height) {
        int m = Math.max(0, Math.min(edgeMargin, Math.min(width, height) / 2 - 1));
        point.x = Math.max(x + m, Math.min(point.x, x + width - 1 - m));
        point.y = Math.max(y + m, Math.min(point.y, y + height - 1 - m));
    }

    class RobotKey extends HeldKey {
        RobotKey(int code) {
            super(code, robot::keyPress, robot::keyRelease);
        }
    }

    class RobotKey2 extends HeldKey {
        RobotKey2(int code) {
            super(code, robot::keyPressRaw, robot::keyReleaseRaw);
        }
    }

    class RobotMouseKey extends HeldKey {
        RobotMouseKey(int code) {
            super(code, robot::mousePress, robot::mouseRelease);
        }
    }

    // TODO configurable
    final Key key_D = new RobotKey(kVK_ANSI_D);
    final Key key_A = new RobotKey(kVK_ANSI_A);
    final Key key_S = new RobotKey(kVK_ANSI_S);
    final Key key_W = new RobotKey(kVK_ANSI_W);
    final Key key_F = new RobotKey(kVK_ANSI_F);
    final Key key_F8 = new RobotKey(kVK_F8);
    final Key key_0 = new RobotKey(kVK_ANSI_0);
    final Key key_SPACE = new RobotKey(kVK_Space);
    final Key key_2 = new RobotKey(kVK_ANSI_2);
    final Key key_5 = new RobotKey(kVK_ANSI_5);
    final Key mouseKey_0 = new RobotMouseKey(kCGMouseButtonLeft);
    final Key mouseKey_1 = new RobotMouseKey(kCGMouseButtonRight);
    final Key key_CONTROL = new RobotKey2(kVK_Control);
    final Key key_SHIFT = new RobotKey2(kVK_Shift);
    final Key key_ESCAPE = new RobotKey(kVK_Escape);
    final Key key_Q = new RobotKey(kVK_ANSI_Q);
    final Key key_OPTION = new RobotKey2(kVK_Option);
    final Key key_F5 = new RobotKey(kVK_F5);
    final Key key_F3 = new RobotKey(kVK_F3);
    final Key key_E = new RobotKey(kVK_ANSI_E);

    private Context context;

    @Override
    public void init(Context context) {
        this.context = context;
    }

    @Override
    public void active() {
        startBoundsPolling();
        context.fireEventHappened(new GenericEvent(this, "gamepad.listener.changed", bundleId));
    }

    @Override
    public void deactive() {
        stopBoundsPolling();
        // TODO redundant
        context.fireEventHappened(new GenericEvent(this, "gamepad.listener.changed", (Object) null));
    }

    @Override
    public void before() {
        moved = false;
        point = MouseInfo.getPointerInfo().getLocation();
    }

    /** L3 X Axis ... - 'A' 0x00, + 'D' 0x02 */
    @Override
    public void onX(Event e) {
        float v = e.getValue() - 128;
        float a = Math.abs(v);

        if (a > threshold) {
            if (Math.signum(v) > 0) {
                key_D.press();
logger.log(Level.TRACE, "L3 axis x+ ... D");
            } else {
                key_A.press();
logger.log(Level.TRACE, "L3 axis x- ... A");
            }
        } else {
            key_D.release();
            key_A.release();
        }
    }

    /** L3 Y Axis ... - 'S' 0x01, + 'W' 0x0d */
    @Override
    public void onY(Event e) {
        float v = e.getValue() - 128;
        float a = Math.abs(v);

        if (a > threshold) {
            if (Math.signum(v) > 0) {
                key_S.press();
logger.log(Level.TRACE, "L3 axis y- ... S");
            } else {
                key_W.press();
logger.log(Level.TRACE, "L3 axis y+ ... W");
            }
        } else {
            key_S.release();
            key_W.release();
        }
    }

    /** R3 X Axis ... Mouse X Axis  */
    @Override
    public void onZ(Event e) {
        float v = e.getValue() - 128;
        float a = Math.abs(v);
        if (a > deadZone) {
            v = v * a / d;
            dx = (int) v;
            point.x += dx;
            moved = true;
logger.log(Level.TRACE, "R3 axis x ... " + (v > 0 ? "+" : "") + v + ", " + a);
        }
    }

    /** R3 Y Axis ... Mouse Y Axis */
    @Override
    public void onRZ(Event e) {
        float v = e.getValue() - 128;
        float a = Math.abs(v);
        if (a > deadZone) {
            v = v * a / d;
            dy = (int) -v;
            point.y += dy;
            moved = true;
logger.log(Level.TRACE, "R3 axis y ... " + (v > 0 ? "+" : "") + v + ", " + a);
        }
    }

    /**
     * 0: ↑ ... 'F' 0x03
     * 1: ↗
     * 2: → ... Mouse Wheel 1 +
     * 3: ↘
     * 4: ↓ ... F8 0x68
     * 5: ↙
     * 6: ← ... Mouse Wheel 1 -
     * 7: ↖
     */
    @Override
    public void onHatSwitch(Event e) {
        int v = (int) e.getValue();
        switch (v) {
            case 0 -> {
                key_F.press();
logger.log(Level.TRACE, "↑");
            }
            case 2 -> {
                if (System.currentTimeMillis() - prev > intervalWheel) {
                    touch();
                    robot.mouseWheel(-1);
logger.log(Level.TRACE, "→ ... mouse wheel +");
                    prev = System.currentTimeMillis();
                }
            }
            case 4 -> {
                key_F8.press();
logger.log(Level.TRACE, "↓");
            }
            case 6 -> {
                if (System.currentTimeMillis() - prev > intervalWheel) {
                    touch();
                    robot.mouseWheel(+1);
logger.log(Level.TRACE, "← ... mouse wheel +");
                    prev = System.currentTimeMillis();
                }
            }
            default -> {
                key_F.release();
                key_F8.release();
            }
        }
    }

    /** □ ... '0' 0x52 */
    @Override
    public void onButton1(Event e) {
        boolean v = e.getValue() != 0;

        if (v) {
            key_0.press();
logger.log(Level.TRACE, "□ ... 0");
        } else {
            key_0.release();
        }
    }

    /** ✗ ... SPACE 0x31 */
    @Override
    public void onButton2(Event e) {
        boolean v = e.getValue() != 0;

        if (v) {
            key_SPACE.press();
logger.log(Level.TRACE, "✗ ... SPACE");
        } else {
            key_SPACE.release();
        }
    }

    /** ◯ ... '2' 0x54 */
    @Override
    public void onButton3(Event e) {
        boolean v = e.getValue() != 0;

        if (v) {
            key_2.press();
logger.log(Level.TRACE, "◯ ... 2");
        } else {
            key_2.release();
        }
    }

    /** △ ... '5' 0x57 */
    @Override
    public void onButton4(Event e) {
        boolean v = e.getValue() != 0;

        if (v) {
            key_5.press();
logger.log(Level.TRACE, "△ ... 5");
        } else {
            key_5.release();
        }
    }

    /** L1 ... Mouse Click 0 */
    @Override
    public void onButton5(Event e) {
        boolean v = e.getValue() != 0;

        if (v) {
            mouseKey_0.press();
logger.log(Level.TRACE, "L1 ... Mouse Click 0");
        } else {
            mouseKey_0.release();
        }
    }

    /** R1 ... Mouse Click 1 */
    @Override
    public void onButton6(Event e) {
        boolean v = e.getValue() != 0;

        if (v) {
            mouseKey_1.press();
logger.log(Level.TRACE, "R1 ... Mouse Click 1");
        } else {
            mouseKey_1.release();
        }
    }

    /** L2  ... Control Left 0x3B */
    @Override
    public void onButton7(Event e) {
        boolean v = e.getValue() != 0;

        if (v) {
            key_CONTROL.press();
logger.log(Level.TRACE, "L2 ... Control Left");
        } else {
            key_CONTROL.release();
        }
    }

    /** R2 ... Shift Left 0x38 */
    @Override
    public void onButton8(Event e) {
        boolean v = e.getValue() != 0;

        if (v) {
            key_SHIFT.press();
logger.log(Level.TRACE, "R2 ... Shift Left");
        } else {
            key_SHIFT.release();
        }
    }

    /** SHARE ... ESC 0x35 */
    @Override
    public void onButton9(Event e) {
        boolean v = e.getValue() != 0;

        if (v) {
            key_ESCAPE.press();
logger.log(Level.TRACE, "SHARE ... ESC");
        } else {
            key_ESCAPE.release();
        }
    }

    /** OPTIONS ... 'Q' 0x0c */
    @Override
    public void onButton10(Event e) {
        boolean v = e.getValue() != 0;

        if (v) {
            key_Q.press();
logger.log(Level.TRACE, "OPTIONS ... Q");
        } else {
            key_Q.release();
        }
    }

    /** L3 ... Option Left 0x3A */
    @Override
    public void onButton11(Event e) {
        boolean v = e.getValue() != 0;

        if (v) {
            key_OPTION.press();
logger.log(Level.TRACE, "L3 Button ... Option Left");
        } else {
            key_OPTION.release();
        }
    }

    /** R3 ... F5 0x60 */
    @Override
    public void onButton12(Event e) {
        boolean v = e.getValue() != 0;

        if (v) {
            key_F5.press();
logger.log(Level.TRACE, "R3 Button ... F5");
        } else {
            key_F5.release();
        }
    }

    /** PS ... F3 0x63 */
    @Override
    public void onButton13(Event e) {
        boolean v = e.getValue() != 0;

        if (v) {
            key_F3.press();
logger.log(Level.TRACE, "PS ... F3");
        } else {
            key_F3.release();
        }
    }

    /** PAD ... E 0x0e */
    @Override
    public void onButton14(Event e) {
        boolean v = e.getValue() != 0;

        if (v) {
            key_E.press();
logger.log(Level.TRACE, "PAD: ... E");
        } else {
            key_E.release();
        }
    }

    private static void touch() {
        vavi.apps.hub.Context hubContext = vavi.apps.hub.Context.getInstance();
        if (hubContext != null) {
            hubContext.touch();
        }
    }

    @Override
    public void after() {
        if (moved) {
            touch();
            robot.mouseMoveOnlyAccel(dx, dy);
            normalizePoint();
            robot.mouseMoveOnlyLocation(point.x, point.y);
        }
    }
}
