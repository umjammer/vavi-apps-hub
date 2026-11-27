/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.apps.hub.midi.filter;

import java.util.ArrayList;
import java.util.List;

import javax.sound.midi.MidiMessage;
import javax.sound.midi.Receiver;
import javax.sound.midi.ShortMessage;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import vavi.apps.hub.midi.MidiFilterChain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;


/**
 * DoubleStopFilterTest.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-11-27 nsano initial version <br>
 */
class DoubleStopFilterTest {

    /** "on 64" "off 60" ... */
    final List<String> sent = new ArrayList<>();

    final Receiver out = new Receiver() {
        @Override public void send(MidiMessage message, long timeStamp) {
            ShortMessage sm = (ShortMessage) message;
            switch (sm.getCommand()) {
            case ShortMessage.NOTE_ON -> sent.add("on " + sm.getData1());
            case ShortMessage.NOTE_OFF -> sent.add("off " + sm.getData1());
            default -> sent.add("cmd " + sm.getCommand());
            }
        }
        @Override public void close() {}
    };

    DoubleStopFilter filter;
    MidiFilterChain chain;

    @BeforeEach
    void setup() {
        filter = new DoubleStopFilter();
        chain = new MidiFilterChain(List.of(filter), out);
    }

    void on(int note) throws Exception {
        chain.send(new ShortMessage(ShortMessage.NOTE_ON, 0, note, 100), -1);
    }

    void off(int note) throws Exception {
        chain.send(new ShortMessage(ShortMessage.NOTE_OFF, 0, note, 0), -1);
    }

    @Test
    void testDiatonic() {
        // C major
        assertEquals(60, filter.diatonic(64, -3)); // E → C
        assertEquals(65, filter.diatonic(69, -3)); // A → F
        assertEquals(59, filter.diatonic(62, -3)); // D → B
        assertEquals(76, filter.diatonic(67, 6));  // G → E
        assertEquals(76, filter.diatonic(64, 8));  // E → E
        assertEquals(64, filter.diatonic(67, -3)); // G → E
        assertEquals(69, filter.diatonic(72, -3)); // C5 → A4
    }

    @Test
    void testDiatonicChromaticAndKey() {
        // C# (out of C major) keeps its offset from C: C# → A#
        assertEquals(58, filter.diatonic(61, -3));
        filter.key = "G";
        assertEquals(66, filter.diatonic(69, -3)); // A → F#
        filter.key = "Bb";
        filter.scale = "minor";
        assertEquals(61, filter.diatonic(65, -3)); // F → Db in Bb minor
    }

    @Test
    void testHarmonyInvertedOutOfRange() {
        // G3 (55) third below is E3, out of violin range → a sixth above, E4
        assertEquals(64, filter.harmony(55));
        filter.semitones = "-4";
        assertEquals(56, filter.harmony(60)); // C4 - 4 = G#3
        assertEquals(64, filter.harmony(56)); // E3 < G3 → + 8
    }

    @Test
    void testSwitchOff() throws Exception {
        on(64);
        off(64);
        assertEquals(List.of("on 64", "off 64"), sent);
    }

    @Test
    void testSwitchOnWhileSounding() throws Exception {
        on(64);
        chain.setSwitch(true); // remembered current note gets a double stop
        assertEquals(List.of("on 64", "on 60"), sent);
        on(67); // legato: next note before note off, its harmony 64 is already sounding, not re-attacked
        off(64); // 64 keeps sounding as the harmony of 67
        assertEquals(List.of("on 64", "on 60", "on 67", "off 60"), sent);
        chain.setSwitch(false);
        off(67);
        assertEquals(List.of("on 64", "on 60", "on 67", "off 60", "off 64", "off 67"), sent);
    }

    @Test
    void testReset() throws Exception {
        chain.setSwitch(true);
        on(69);
        chain.close();
        assertEquals(List.of("on 69", "on 65", "off 65", "off 69"), sent);
    }

    @Test
    void testPassThrough() throws Exception {
        chain.send(new ShortMessage(ShortMessage.CONTROL_CHANGE, 0, 2, 64), -1); // breath
        assertEquals(List.of("cmd " + ShortMessage.CONTROL_CHANGE), sent);
    }

    @Test
    void testLoad() {
        assertInstanceOf(DoubleStopFilter.class, MidiFilterChain.loadFilters("doubleStop").get(0));
    }
}
