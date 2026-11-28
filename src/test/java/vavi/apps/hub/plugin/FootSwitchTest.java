/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.apps.hub.plugin;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import vavi.apps.hub.Context;
import vavi.apps.hub.MenuEntry;
import vavi.util.event.GenericEvent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;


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

    /** without devices */
    static FootSwitch footSwitch(Context context) {
        FootSwitch fs = new FootSwitch();
        fs.midiIn = "__no_such_device__";
        fs.midiOut = "__no_such_device__";
        fs.context = context;
        context.addObserver(fs::onContextEvent);
        return fs;
    }

    @Test
    void testSleepMode() {
        Context context = new Context();
        FootSwitch fs = footSwitch(context);
        assertTrue(context.isSleeping());

        // while sleeping, a press only wakes up
        fs.onPedal(true);
        assertFalse(context.isSleeping());
        assertFalse(fs.isSwitched());
        fs.onPedal(false);

        fs.onPedal(true);
        assertTrue(fs.isSwitched());

        // going to sleep switches off
        context.sleep();
        assertFalse(fs.isSwitched());
    }

    @Test
    void testToggleSleep() {
        Context context = new Context();
        FootSwitch fs = footSwitch(context);
        fs.mode = "toggle";
        context.awake();

        fs.onPedal(true);
        fs.onPedal(false);
        assertTrue(fs.isSwitched());

        context.sleep();
        assertFalse(fs.isSwitched());

        context.awake();
        fs.onPedal(true); // toggle state is reset by the sleep
        fs.onPedal(false);
        assertTrue(fs.isSwitched());
    }

    @Test
    void testEnabled() {
        Context context = new Context();
        FootSwitch fs = footSwitch(context);
        List<MenuEntry> entries = new ArrayList<>();
        context.addObserver(e -> {
            if (MenuEntry.EVENT_UPDATE.equals(e.getName())) entries.add((MenuEntry) e.getArguments()[0]);
        });
        context.awake();

        fs.onPedal(true);
        assertTrue(fs.isSwitched());

        // the menu turns it off
        entries.clear();
        context.fireEventHappened(new GenericEvent(this, MenuEntry.EVENT_REQUEST));
        MenuEntry entry = entries.get(entries.size() - 1);
        assertEquals("footswitch.enabled", entry.id());
        assertTrue(entry.checkable());
        assertTrue(entry.checked());
        entry.action().accept(false);
        assertFalse(fs.isSwitched());
        assertFalse(entries.get(entries.size() - 1).checked());

        // ignored while off
        fs.onPedal(false);
        fs.onPedal(true);
        assertFalse(fs.isSwitched());

        // on again
        entries.get(entries.size() - 1).action().accept(true);
        assertTrue(entries.get(entries.size() - 1).checked());
        fs.onPedal(false);
        fs.onPedal(true);
        assertTrue(fs.isSwitched());
    }
}
