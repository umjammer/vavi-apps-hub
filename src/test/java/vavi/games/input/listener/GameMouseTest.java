/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.games.input.listener;

import java.awt.Point;
import java.awt.Rectangle;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;


class GameMouseTest {

    static final Rectangle window = new Rectangle(300, 222, 600, 428);

    /** the title bar and edges are excluded */
    @Test
    void testArea() {
        assertEquals(new Rectangle(312, 262, 576, 376), GameMouse.area(window, false));
        assertEquals(new Rectangle(312, 234, 576, 404), GameMouse.area(window, true));
    }

    /** the pointer doesn't walk to edges while the cursor is grabbed */
    @Test
    void testGrabbed() {
        Rectangle area = GameMouse.area(window, false);
        Point center = new Point(600, 450);
        assertEquals(center, GameMouse.locate(area, true, new Point(891, 641), 5, 5));
        assertEquals(center, GameMouse.locate(area, true, new Point(-100, 0), 0, 0));
    }

    @Test
    void testVisible() {
        Rectangle area = GameMouse.area(window, false);
        assertEquals(new Point(605, 447), GameMouse.locate(area, false, new Point(600, 450), 5, -3));
        assertEquals(new Point(887, 637), GameMouse.locate(area, false, new Point(885, 636), 10, 10));
        assertEquals(new Point(312, 262), GameMouse.locate(area, false, new Point(0, 0), -5, -5));
        assertEquals(new Point(5, 5), GameMouse.locate(null, true, new Point(0, 0), 5, 5));
    }

    /** a slight tilt moves the pointer slowly, the center doesn't */
    @Test
    void testStickAxis() {
        for (int sign : new int[] {1, -1}) {
            GameMouse.StickAxis axis = new GameMouse.StickAxis();
            int sum = 0;
            for (int i = 0; i < 100; i++) {
                sum += axis.delta(sign * 20);
            }
            assertEquals(sign * 25, sum, 1);
            assertEquals(0, axis.delta(5));
            assertEquals(sign * 10, axis.delta(sign * 127));
        }
    }
}
