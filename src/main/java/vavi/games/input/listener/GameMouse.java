/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.games.input.listener;

import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.MouseInfo;
import java.awt.Point;
import java.awt.PointerInfo;
import java.awt.Rectangle;

import com.sun.jna.Library;
import com.sun.jna.Native;
import vavi.games.input.robot.RococaRobot;


/**
 * The mouse for a game which grabs the mouse cursor (GLFW_CURSOR_DISABLED).
 * <p>
 * a game uses only deltas of mouse events while it grabs the cursor, but macOS still uses the location
 * of events for button events. i.e. pressing a button when the invisible pointer is
 * <ul>
 *  <li>at a window corner ... starts resizing the window, the game gets no events until the release</li>
 *  <li>on the title bar ... the game doesn't get the click</li>
 *  <li>outside of the window ... may activate another application</li>
 * </ul>
 * so the pointer is kept at the center of the window while grabbed. when the cursor is visible
 * (e.g. the inventory screen) the pointer is moved inside of the window.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-24 nsano initial version <br>
 */
class GameMouse {

    /**
     * the pointer is kept this pixels inside of edges, not to grab the window resizing area,
     * and not to fire screen edge/corner features (e.g. hot corners) when the window is full screen.
     */
    private static final int edgeMargin = Integer.getInteger("vavi.games.input.listener.minecraft.edgeMargin", 12);

    /** the height of the title bar, which is included in window bounds */
    private static final int titleBarHeight = 28;

    /** minimal CoreGraphics binding */
    private interface CoreGraphics extends Library {
        CoreGraphics INSTANCE = Native.load("CoreGraphics", CoreGraphics.class);

        /** works for the cursor hidden by another application also */
        int CGCursorIsVisible();
    }

    private final RococaRobot robot;

    /** the area where the pointer can move, null when the window is unknown */
    private volatile Rectangle area;

    /** the location the robot has, null when not moved yet */
    private Point posted;

    GameMouse(RococaRobot robot) {
        this.robot = robot;
    }

    /** @param window the window bounds including the title bar */
    void setWindow(Rectangle window) {
        area = area(window, isFullScreen(window));
    }

    private static boolean isFullScreen(Rectangle window) {
        for (GraphicsDevice device : GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices()) {
            if (window.equals(device.getDefaultConfiguration().getBounds())) {
                return true;
            }
        }
        return false;
    }

    /** the area of the window where the pointer can be placed safely */
    static Rectangle area(Rectangle window, boolean fullScreen) {
        int top = fullScreen ? 0 : Math.min(titleBarHeight, window.height / 2);
        int height = window.height - top;
        int m = Math.max(0, Math.min(edgeMargin, (Math.min(window.width, height) - 1) / 2));
        return new Rectangle(window.x + m, window.y + top + m, window.width - 2 * m, height - 2 * m);
    }

    /**
     * @param area null means unknown
     * @param current the current pointer location
     * @return the location where the pointer should be
     */
    static Point locate(Rectangle area, boolean grabbed, Point current, int dx, int dy) {
        if (area == null) {
            return new Point(current.x + dx, current.y + dy);
        }
        if (grabbed) {
            return new Point(area.x + area.width / 2, area.y + area.height / 2);
        }
        return new Point(
                Math.max(area.x, Math.min(current.x + dx, area.x + area.width - 1)),
                Math.max(area.y, Math.min(current.y + dy, area.y + area.height - 1)));
    }

    /** @return null when the pointer location is unknown */
    private Point locate(int dx, int dy) {
        PointerInfo info = MouseInfo.getPointerInfo();
        Point current = info != null ? info.getLocation() : posted;
        if (current == null) {
            return null;
        }
        return locate(area, CoreGraphics.INSTANCE.CGCursorIsVisible() == 0, current, dx, dy);
    }

    synchronized void move(int dx, int dy) {
        Point p = locate(dx, dy);
        if (p != null && !p.equals(posted)) {
            robot.mouseMoveOnlyLocation(p.x, p.y); // has no delta, so doesn't affect a game grabbing the cursor
            posted = p;
        }
        // always gives the full delta even if the location is limited
        robot.mouseMoveOnlyAccel(dx, dy);
    }

    synchronized void press(int button) {
        Point p = locate(0, 0);
        if (p != null) {
            robot.mousePressWithCoordinate(button, p.x, p.y);
            posted = p;
        } else {
            robot.mousePress(button);
        }
    }

    synchronized void release(int button) {
        Point p = locate(0, 0);
        if (p != null) {
            robot.mouseReleaseWithCoordinate(button, p.x, p.y);
            posted = p;
        } else {
            robot.mouseRelease(button);
        }
    }

    /**
     * converts a stick position to mouse deltas.
     * fractions are carried over, otherwise the pointer doesn't move at all when the stick is tilted slightly.
     */
    static class StickAxis {

        private static final float deadZone = Float.parseFloat(
                System.getProperty("vavi.games.input.listener.minecraft.deadZone", "12"));
        private static final float d = 1600;

        private float rest;

        /**
         * @param v -128 ~ 127, 0 is the center
         * @return delta in pixel
         */
        int delta(float v) {
            float a = Math.abs(v);
            if (a <= deadZone) {
                rest = 0;
                return 0;
            }
            rest += v * a / d;
            int r = (int) rest;
            rest -= r;
            return r;
        }
    }
}
