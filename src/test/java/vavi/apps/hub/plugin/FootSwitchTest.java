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

    static final byte[] EMPTY = {1, 0, 0, 0, 0, 0, 0, 0, 0};

    static byte[] key(int k) {
        return new byte[] {1, 0, 0, (byte) k, 0, 0, 0, 0, 0};
    }

    static List<FootSwitch.PedalDetector.Change> changes(Object... pairs) {
        List<FootSwitch.PedalDetector.Change> result = new ArrayList<>();
        for (int i = 0; i < pairs.length; i += 2) {
            result.add(new FootSwitch.PedalDetector.Change((Integer) pairs[i], (Boolean) pairs[i + 1]));
        }
        return result;
    }

    /** the PCsensor FootSwitch (keyboard mode, left F18, right F19) recorded */
    @Test
    void testPedalDetectorTap() {
        FootSwitch.PedalDetector d = new FootSwitch.PedalDetector(100, 0x6d, 0x6e);
        // left
        assertEquals(changes(0, true), d.update(key(0x6d), 22130));
        assertEquals(changes(), d.update(EMPTY, 22139)); // key up of the tap, ignored
        assertEquals(changes(0, false), d.update(EMPTY, 25486)); // released
        // right
        assertEquals(changes(1, true), d.update(key(0x6e), 29451));
        assertEquals(changes(), d.update(EMPTY, 29470));
        assertEquals(changes(1, false), d.update(EMPTY, 32337));
        // both
        assertEquals(changes(1, true), d.update(key(0x6e), 36923));
        assertEquals(changes(), d.update(EMPTY, 36943));
        assertEquals(changes(0, true), d.update(key(0x6d), 36944));
        assertEquals(changes(), d.update(EMPTY, 36963));
        assertEquals(changes(1, false), d.update(EMPTY, 40625)); // unknown which one, the oldest
        assertEquals(changes(0, false), d.update(EMPTY, 40630));
        assertEquals(changes(), d.update(EMPTY, 40700)); // already released
    }

    @Test
    void testPedalDetectorHold() {
        FootSwitch.PedalDetector d = new FootSwitch.PedalDetector(0, 0x6d, 0x6e);
        assertEquals(changes(), d.update(EMPTY, 0));
        assertEquals(changes(0, true), d.update(key(0x05), 0)); // key 'b', unknown is the pedal 0
        assertEquals(changes(), d.update(key(0x05), 0));
        assertEquals(changes(0, false), d.update(EMPTY, 0));
        assertEquals(changes(0, true), d.update(new byte[] {1, 0x02, 0, 0, 0, 0, 0, 0, 0}, 0)); // left shift
        assertEquals(changes(0, false), d.update(EMPTY, 0));
        assertEquals(changes(1, true), d.update(key(0x6e), 0));
        assertEquals(changes(0, true), d.update(new byte[] {1, 0, 0, 0x6e, 0x6d, 0, 0, 0, 0}, 0));
        assertEquals(changes(1, false), d.update(key(0x6d), 0));
        assertEquals(changes(0, false), d.update(EMPTY, 0));
        assertEquals(changes(), d.update(new byte[] {2, 0, 5, 5, 0}, 0)); // mouse move only
        assertEquals(changes(0, true), d.update(new byte[] {2, 1, 0, 0, 0}, 0)); // left button
        assertEquals(changes(0, false), d.update(new byte[] {2, 0, 0, 0, 0}, 0));
        assertEquals(changes(0, true), d.update(new byte[] {3, (byte) 0xe9, 0}, 0)); // volume up
        assertEquals(changes(0, false), d.update(new byte[] {3, 0, 0}, 0));
    }

    @Test
    void testTwoPedals() {
        Context context = new Context();
        FootSwitch fs = footSwitch(context);
        context.awake();

        fs.onPedal(0, true);
        assertEquals(0, fs.getPedal());
        fs.onPedal(1, true); // the last pressed is active
        assertEquals(1, fs.getPedal());
        fs.onPedal(1, false);
        assertEquals(0, fs.getPedal());
        fs.onPedal(0, false);
        assertEquals(-1, fs.getPedal());

        fs.mode = "toggle";
        fs.onPedal(0, true);
        fs.onPedal(0, false);
        assertEquals(0, fs.getPedal());
        fs.onPedal(1, true); // the other pedal changes
        fs.onPedal(1, false);
        assertEquals(1, fs.getPedal());
        fs.onPedal(1, true); // the same pedal turns off
        fs.onPedal(1, false);
        assertEquals(-1, fs.getPedal());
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
