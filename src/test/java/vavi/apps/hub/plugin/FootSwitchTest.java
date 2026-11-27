/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.apps.hub.plugin;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;


/**
 * FootSwitchTest.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-11-27 nsano initial version <br>
 */
class FootSwitchTest {

    @Test
    void testPedalDetector() {
        FootSwitch.PedalDetector d = new FootSwitch.PedalDetector();
        assertNull(d.update(new byte[] {1, 0, 0, 0, 0, 0, 0, 0, 0}));
        assertEquals(true, d.update(new byte[] {1, 0, 0, 0x05, 0, 0, 0, 0, 0})); // key 'b'
        assertNull(d.update(new byte[] {1, 0, 0, 0x05, 0, 0, 0, 0, 0}));
        assertEquals(false, d.update(new byte[] {1, 0, 0, 0, 0, 0, 0, 0, 0}));
        assertEquals(true, d.update(new byte[] {1, 0x02, 0, 0, 0, 0, 0, 0, 0})); // left shift
        assertEquals(false, d.update(new byte[] {1, 0, 0, 0, 0, 0, 0, 0, 0}));
        assertNull(d.update(new byte[] {2, 0, 5, 5, 0})); // mouse move only
        assertEquals(true, d.update(new byte[] {2, 1, 0, 0, 0})); // left button
        assertEquals(false, d.update(new byte[] {2, 0, 0, 0, 0}));
        assertEquals(true, d.update(new byte[] {3, (byte) 0xe9, 0})); // volume up
        assertEquals(false, d.update(new byte[] {3, 0, 0}));
    }
}
