/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.apps.hub.midi.filter;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

import javax.sound.midi.InvalidMidiDataException;
import javax.sound.midi.MidiMessage;
import javax.sound.midi.Receiver;
import javax.sound.midi.ShortMessage;

import vavi.apps.hub.midi.MidiFilter;
import vavi.util.properties.annotation.Property;
import vavi.util.properties.annotation.PropsEntity;


/**
 * Violin like double stops, while the foot switch is on, a harmonized note is added to every played note.
 * <p>
 * when the switch is turned on while a note is sounding (a remembered current note), the harmonized note
 * is added immediately, when the switch is turned off, harmonized notes are released.
 * so a monophonic instrument (e.g. EWI) can play double stops.
 * <p>
 * the harmony is a diatonic interval in the key (default), or fixed semitones.
 * when the harmonized note is out of {@code lowest}..{@code highest} (default: violin range G3..C8),
 * the inverted interval is used (e.g. a third below → a sixth above, like a violinist on the lower string).
 * <p>
 * notes are reference counted per channel, so a harmonized note which equals to a played note
 * is not cut off by another note off.
 * <p>
 * properties ({@code local.properties})
 * <ul>
 *  <li>{@code footswitch.doubleStop.key} ... tonic, C, G, Bb, F#, ... default C</li>
 *  <li>{@code footswitch.doubleStop.scale} ... major, minor, harmonicMinor, default major</li>
 *  <li>{@code footswitch.doubleStop.interval} ... diatonic interval, negative is below.
 *      -3 (a third below, default), 3, -6, 6, 8 (an octave), 5, ...</li>
 *  <li>{@code footswitch.doubleStop.semitones} ... fixed interval in semitones instead of diatonic, e.g. -4</li>
 *  <li>{@code footswitch.doubleStop.lowest}, {@code footswitch.doubleStop.highest} ... note number range,
 *      default 55 (G3), 108 (C8)</li>
 *  <li>{@code footswitch.doubleStop.velocity} ... velocity ratio of harmonized notes, default 1.0</li>
 * </ul>
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-11-27 nsano initial version <br>
 */
@PropsEntity(url = "file:local.properties")
public class DoubleStopFilter implements MidiFilter {

    private static final Logger logger = System.getLogger(DoubleStopFilter.class.getName());

    static final Map<String, int[]> scales = Map.of(
            "major", new int[] {0, 2, 4, 5, 7, 9, 11},
            "minor", new int[] {0, 2, 3, 5, 7, 8, 10},
            "harmonicMinor", new int[] {0, 2, 3, 5, 7, 8, 11}
    );

    static final Map<String, Integer> tonics = new HashMap<>();

    static {
        String[] names = {"C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B"};
        String[] flats = {"C", "Db", "D", "Eb", "E", "F", "Gb", "G", "Ab", "A", "Bb", "B"};
        for (int i = 0; i < 12; i++) {
            tonics.put(names[i], i);
            tonics.put(flats[i], i);
        }
    }

    @Property(name = "footswitch.doubleStop.key")
    String key = "C";
    @Property(name = "footswitch.doubleStop.scale")
    String scale = "major";
    @Property(name = "footswitch.doubleStop.interval")
    int interval = -3;
    /** blank means diatonic */
    @Property(name = "footswitch.doubleStop.semitones")
    String semitones = "";
    @Property(name = "footswitch.doubleStop.lowest")
    int lowest = 55;
    @Property(name = "footswitch.doubleStop.highest")
    int highest = 108;
    @Property(name = "footswitch.doubleStop.velocity")
    float velocity = 1.0f;

    /** the switch state */
    private boolean on;

    /** sounding played notes (channel << 8 | note) → velocity, in the order of note on */
    private final Map<Integer, Integer> playing = new LinkedHashMap<>();

    /** played note (channel << 8 | note) → its harmonized note number */
    private final Map<Integer, Integer> harmonized = new HashMap<>();

    /** note on count per channel and note at the output */
    private final int[][] counts = new int[16][128];

    @Override
    public String name() {
        return "doubleStop";
    }

    @Override
    public void filter(MidiMessage message, long timeStamp, Receiver out) {
        if (!(message instanceof ShortMessage sm)) {
            out.send(message, timeStamp);
            return;
        }
        int channel = sm.getChannel();
        switch (sm.getCommand()) {
        case ShortMessage.NOTE_ON -> {
            if (sm.getData2() == 0) {
                noteOff(channel, sm.getData1(), 0, timeStamp, out);
            } else {
                noteOn(channel, sm.getData1(), sm.getData2(), timeStamp, out);
            }
        }
        case ShortMessage.NOTE_OFF -> noteOff(channel, sm.getData1(), sm.getData2(), timeStamp, out);
        case ShortMessage.CONTROL_CHANGE -> {
            out.send(message, timeStamp);
            if (sm.getData1() == 120 || sm.getData1() == 123) { // all sound off, all notes off
                clear(channel);
            }
        }
        default -> out.send(message, timeStamp);
        }
    }

    private void noteOn(int channel, int note, int vel, long timeStamp, Receiver out) {
        int k = channel << 8 | note;
        if (playing.containsKey(k)) { // re-attack without note off
            noteOff(channel, note, 0, timeStamp, out);
        }
        playing.put(k, vel);
        send(ShortMessage.NOTE_ON, channel, note, vel, timeStamp, out);
        if (on) {
            harmonize(channel, note, vel, timeStamp, out);
        }
    }

    private void noteOff(int channel, int note, int vel, long timeStamp, Receiver out) {
        int k = channel << 8 | note;
        if (playing.remove(k) == null) {
            if (counts[channel][note] == 0) { // unknown, pass through unless it is sounding as a harmonized note
                out.send(shortMessage(ShortMessage.NOTE_OFF, channel, note, vel), timeStamp);
            }
            return;
        }
        send(ShortMessage.NOTE_OFF, channel, note, vel, timeStamp, out);
        Integer h = harmonized.remove(k);
        if (h != null) {
            send(ShortMessage.NOTE_OFF, channel, h, 0, timeStamp, out);
        }
    }

    private void harmonize(int channel, int note, int vel, long timeStamp, Receiver out) {
        int k = channel << 8 | note;
        if (harmonized.containsKey(k)) return;
        int h = harmony(note);
        if (h < 0) return;
        harmonized.put(k, h);
        int v = Math.max(1, Math.min(127, Math.round(vel * velocity)));
        send(ShortMessage.NOTE_ON, channel, h, v, timeStamp, out);
        logger.log(Level.TRACE, "double stop: %d + %d".formatted(note, h));
    }

    @Override
    public void switched(boolean on, Receiver out) {
        this.on = on;
        if (on) {
            // the remembered current notes get double stops now
            for (Map.Entry<Integer, Integer> e : playing.entrySet()) {
                harmonize(e.getKey() >> 8, e.getKey() & 0x7f, e.getValue(), -1, out);
            }
        } else {
            for (Iterator<Map.Entry<Integer, Integer>> i = harmonized.entrySet().iterator(); i.hasNext(); ) {
                Map.Entry<Integer, Integer> e = i.next();
                send(ShortMessage.NOTE_OFF, e.getKey() >> 8, e.getValue(), 0, -1, out);
                i.remove();
            }
        }
    }

    @Override
    public void reset(Receiver out) {
        for (int c = 0; c < 16; c++) {
            for (int n = 0; n < 128; n++) {
                if (counts[c][n] > 0) {
                    out.send(shortMessage(ShortMessage.NOTE_OFF, c, n, 0), -1);
                }
            }
            clear(c);
        }
        on = false;
    }

    private void clear(int channel) {
        playing.keySet().removeIf(k -> k >> 8 == channel);
        harmonized.keySet().removeIf(k -> k >> 8 == channel);
        java.util.Arrays.fill(counts[channel], 0);
    }

    /** sends a note on/off by reference counting, so a note shared by a played and harmonized one is kept */
    private void send(int command, int channel, int note, int vel, long timeStamp, Receiver out) {
        int[] c = counts[channel];
        if (command == ShortMessage.NOTE_ON) {
            if (c[note]++ == 0) {
                out.send(shortMessage(command, channel, note, vel), timeStamp);
            }
        } else if (c[note] > 0 && --c[note] == 0) {
            out.send(shortMessage(command, channel, note, vel), timeStamp);
        }
    }

    private static ShortMessage shortMessage(int command, int channel, int data1, int data2) {
        try {
            return new ShortMessage(command, channel, data1, data2);
        } catch (InvalidMidiDataException e) {
            throw new IllegalArgumentException(e);
        }
    }

    /**
     * @return the harmonized note number, -1 when no note is available in the range
     */
    int harmony(int note) {
        int h = transpose(note, false);
        if (h < lowest || h > highest || h > 127) {
            h = transpose(note, true);
        }
        return h < lowest || h > highest || h < 0 || h > 127 ? -1 : h;
    }

    /** @param invert uses the inverted interval in the other direction, e.g. -3 → 6 */
    private int transpose(int note, boolean invert) {
        if (semitones != null && !semitones.isBlank()) {
            int s = Integer.parseInt(semitones.trim());
            if (invert) {
                s = s == 0 ? 0 : (s > 0 ? s - 12 * ((s + 11) / 12) : s + 12 * ((-s + 11) / 12));
            }
            return note + s;
        }
        int i = interval;
        if (invert) {
            i = i > 0 ? -(9 - i) : 9 + i; // 3 → -6, -3 → 6, 8 → -1 (unison), ...
        }
        return diatonic(note, i);
    }

    /**
     * transposes the note by a diatonic interval in the key.
     * a note out of the scale keeps its chromatic offset from the scale note below.
     *
     * @param interval 1 is unison, 3 is a third above, -3 is a third below
     */
    int diatonic(int note, int interval) {
        Integer tonic = tonics.get(key.trim());
        if (tonic == null) throw new IllegalArgumentException("unknown key: " + key);
        int[] s = scales.get(scale.trim());
        if (s == null) throw new IllegalArgumentException("unknown scale: " + scale);

        int rel = note - tonic;
        int octave = Math.floorDiv(rel, 12);
        int pc = Math.floorMod(rel, 12);
        int degree = 0;
        for (int d = 0; d < s.length; d++) {
            if (s[d] <= pc) degree = d;
        }
        int offset = pc - s[degree];
        int steps = interval > 0 ? interval - 1 : interval < 0 ? interval + 1 : 0;
        int target = octave * 7 + degree + steps;
        return tonic + Math.floorDiv(target, 7) * 12 + s[Math.floorMod(target, 7)] + offset;
    }

    @Override
    public String toString() {
        return "DoubleStopFilter{key=" + key + ", scale=" + scale + ", interval=" + interval +
                ", semitones=" + semitones + ", range=" + lowest + ".." + highest + ", velocity=" + velocity + '}';
    }
}
