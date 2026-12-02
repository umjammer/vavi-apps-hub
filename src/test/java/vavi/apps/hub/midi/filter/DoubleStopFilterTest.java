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

import vavi.apps.hub.MenuEntry;
import vavi.apps.hub.midi.MidiFilterChain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;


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
        filter.ksBase = -1; // no key switches except tests for them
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
    void testHarmonyTransposed() {
        filter.transpose = 12; // SWAM transpose +12 for an EWI
        assertEquals(47, filter.harmony(50)); // D3 → B2, sounds B3 in SWAM
        assertEquals(52, filter.harmony(43)); // G2 (sounds G3) → a sixth above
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
    void testLegatoVoiceByVoice() throws Exception {
        on(60);
        chain.setSwitch(true);
        on(62); // legato, the harmony waits for the note off of 60
        assertEquals(List.of("on 60", "on 57", "on 62"), sent);
        off(60); // the upper voice moves, then the lower voice
        assertEquals(List.of("on 60", "on 57", "on 62", "off 60", "on 59", "off 57"), sent);
        off(62);
        assertEquals(List.of("on 60", "on 57", "on 62", "off 60", "on 59", "off 57", "off 62", "off 59"), sent);
    }

    @Test
    void testLegatoNextReleasedFirst() throws Exception {
        chain.setSwitch(true);
        on(60);
        on(62);
        off(62); // released before the previous note, never harmonized
        off(60);
        assertEquals(List.of("on 60", "on 57", "on 62", "off 62", "off 60", "off 57"), sent);
    }

    @Test
    void testKeySwitch() throws Exception {
        filter.ksBase = 24;
        on(64);
        chain.setSwitch(true); // B+D# (double/hold), then the double stop
        assertEquals(List.of("on 64", "on 35", "on 27", "off 27", "off 35", "on 60"), sent);
        sent.clear();
        chain.setSwitch(false); // the double stop off, then B+C (mono string crossing)
        assertEquals(List.of("off 60", "on 35", "on 24", "off 24", "off 35"), sent);
        sent.clear();
        filter.monophony = "";
        chain.setSwitch(true);
        chain.setSwitch(false);
        assertEquals(List.of("on 35", "on 27", "off 27", "off 35", "on 60", "off 60"), sent);
    }

    @Test
    void testTwoPedals() throws Exception {
        on(64);
        chain.setSwitch(0); // left: a third below
        assertEquals(List.of("on 64", "on 60"), sent);
        chain.setSwitch(1); // right: a third above, new harmony on, then old one off
        assertEquals(List.of("on 64", "on 60", "on 67", "off 60"), sent);
        on(65); // legato with the right pedal
        off(64);
        assertEquals(List.of("on 64", "on 60", "on 67", "off 60", "on 65", "off 64", "on 69", "off 67"), sent);
        chain.setSwitch(-1);
        off(65);
        assertEquals(List.of("on 64", "on 60", "on 67", "off 60", "on 65", "off 64", "on 69", "off 67",
                "off 69", "off 65"), sent);
        assertEquals(76, filter.harmony(72, 1)); // C5 → E5
        assertEquals(91, filter.harmony(100, 1)); // E7 → G7 is out of range (F7), a sixth below G6
    }

    @Test
    void testMenu() throws Exception {
        int[] changed = {0};
        List<MenuEntry> menu = chain.menu(() -> changed[0]++);
        assertEquals(2, menu.size());
        MenuEntry left = menu.get(0), right = menu.get(1);
        assertTrue(left.isMenu());
        assertTrue(left.label().endsWith("Left pedal: 3rd below"));
        assertTrue(right.label().endsWith("Right pedal: 3rd above"));
        MenuEntry third = left.children().stream().filter(MenuEntry::checked).findFirst().get();
        assertEquals("3rd below", third.label());

        // changes the interval of the sounding left pedal
        on(64);
        chain.setSwitch(0);
        MenuEntry sixth = left.children().stream().filter(e -> e.label().equals("6th below")).findFirst().get();
        sixth.action().accept(true);
        assertEquals(1, changed[0]);
        assertEquals(List.of("on 64", "on 60", "on 55", "off 60"), sent); // E: C (a 3rd below) → G (a 6th below)
        assertTrue(chain.menu(() -> {}).get(0).label().endsWith("Left pedal: 6th below"));

        // the right pedal is not sounding, nothing sent
        MenuEntry octave = right.children().stream().filter(e -> e.label().equals("octave above")).findFirst().get();
        octave.action().accept(true);
        assertEquals(4, sent.size());
        assertEquals(76, filter.harmony(64, 1));

        // the fixed semitones are cleared by the menu
        filter.semitones = "-4";
        assertTrue(chain.menu(() -> {}).get(0).label().endsWith("Left pedal: -4 semitones"));
        assertTrue(chain.menu(() -> {}).get(0).children().stream().noneMatch(MenuEntry::checked));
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
