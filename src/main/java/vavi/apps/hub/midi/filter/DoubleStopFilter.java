/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.apps.hub.midi.filter;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.sound.midi.InvalidMidiDataException;
import javax.sound.midi.MidiMessage;
import javax.sound.midi.Receiver;
import javax.sound.midi.ShortMessage;

import vavi.apps.hub.MenuEntry;
import vavi.apps.hub.midi.MidiFilter;
import vavi.util.properties.annotation.Property;
import vavi.util.properties.annotation.PropsEntity;


/**
 * Violin like double stops, while the foot switch is on, a harmonized note is added to every played note.
 * <p>
 * with a two pedal foot switch, the left (1st) pedal uses {@code interval} (default a third below),
 * the right (2nd) pedal uses {@code interval2} (default a third above).
 * pressing the other pedal while one is on changes the harmony.
 * <p>
 * when the switch is turned on while a note is sounding (a remembered current note), the harmonized note
 * is added immediately, when the switch is turned off, harmonized notes are released.
 * so a monophonic instrument (e.g. EWI) can play double stops.
 * <p>
 * the harmony is a diatonic interval in the key (default), or fixed semitones.
 * when the harmonized note is out of {@code lowest}..{@code highest} (default: SWAM Violin regular range G3..F7),
 * the inverted interval is used (e.g. a third below → a sixth above, like a violinist on the lower string).
 * <p>
 * notes are reference counted per channel, so a harmonized note which equals to a played note
 * is not cut off by another note off.
 * <p>
 * "SWAM Violin" (and the most of physical modeling instruments) is monophonic by default,
 * overlapping notes are legato, so a harmonized note just replaces the played note.
 * this filter switches SWAM's "Bow Polyphony" by key switches,
 * to {@code polyphony} (default "Double/Hold", B+D#) when the switch is turned on,
 * back to {@code monophony} (default "Mono String Crossing", B+C) when off.
 * SWAM's "KS Octave" must agree with {@code ks.base}.
 * <p>
 * a legato played with the switch on is sent voice by voice, so at most 3 notes overlap.
 * <pre>
 * {A, H(A)} → on B → {A, H(A), B} → off A → {H(A), B} → on H(B) → off H(A) → {B, H(B)}
 * </pre>
 * <p>
 * properties ({@code local.properties})
 * <ul>
 *  <li>{@code footswitch.doubleStop.key} ... tonic, C, G, Bb, F#, ... default C</li>
 *  <li>{@code footswitch.doubleStop.scale} ... major, minor, harmonicMinor, default major</li>
 *  <li>{@code footswitch.doubleStop.interval} ... diatonic interval, negative is below.
 *      -3 (a third below, default), 3, -6, 6, 8 (an octave), 5, ...</li>
 *  <li>{@code footswitch.doubleStop.semitones} ... fixed interval in semitones instead of diatonic, e.g. -4</li>
 *  <li>{@code footswitch.doubleStop.interval2}, {@code footswitch.doubleStop.semitones2} ... the same for the
 *      right (2nd) pedal, default 3 (a third above)</li>
 *  <li>{@code footswitch.doubleStop.lowest}, {@code footswitch.doubleStop.highest} ... note number range,
 *      default 55 (G3), 101 (F7)</li>
 *  <li>{@code footswitch.doubleStop.transpose} ... SWAM's "Transpose" in semitones (e.g. 12 for an EWI),
 *      {@code lowest}/{@code highest} are compared with the transposed note, default 0</li>
 *  <li>{@code footswitch.doubleStop.velocity} ... velocity ratio of harmonized notes, default 1.0</li>
 *  <li>{@code footswitch.doubleStop.ks.base} ... the note number of C of SWAM's key switch octave (SWAM names Middle C (60) as C3, so KS Octave C-1 = 12, C0 = 24, C1 = 36, C2 = 48),
 *      default 24 (C0, SWAM's default "KS Octave"), -1 disables key switches
 *      (set SWAM's "Bow Polyphony" to "Double/Hold" manually then)</li>
 *  <li>{@code footswitch.doubleStop.polyphony} ... SWAM "Bow Polyphony" while the switch is on,
 *      doubleHold (default), double, auto</li>
 *  <li>{@code footswitch.doubleStop.monophony} ... SWAM "Bow Polyphony" while the switch is off,
 *      monoStringCrossing (default), monoPolyRelease, blank means not changed</li>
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
    /** for the 2nd pedal */
    @Property(name = "footswitch.doubleStop.interval2")
    int interval2 = 3;
    /** for the 2nd pedal, blank means diatonic */
    @Property(name = "footswitch.doubleStop.semitones2")
    String semitones2 = "";
    @Property(name = "footswitch.doubleStop.lowest")
    int lowest = 55;
    @Property(name = "footswitch.doubleStop.highest")
    int highest = 101;
    @Property(name = "footswitch.doubleStop.transpose")
    int transpose = 0;
    @Property(name = "footswitch.doubleStop.velocity")
    float velocity = 1.0f;
    @Property(name = "footswitch.doubleStop.ks.base")
    int ksBase = 24;
    @Property(name = "footswitch.doubleStop.polyphony")
    String polyphony = "doubleHold";
    @Property(name = "footswitch.doubleStop.monophony")
    String monophony = "monoStringCrossing";

    /** SWAM "Bow Polyphony" key switches, B (the 2nd page) + these offsets from C */
    static final Map<String, Integer> polyphonies = Map.of(
            "monoStringCrossing", 0,
            "monoPolyRelease", 1,
            "double", 2,
            "doubleHold", 3,
            "auto", 4
    );

    /** the 2nd page key switch B */
    static final int KS_PAGE2 = 11;

    /** the active pedal, -1 is off */
    private int pedal = -1;

    /** sounding played notes (channel << 8 | note) → velocity, in the order of note on */
    private final Map<Integer, Integer> playing = new LinkedHashMap<>();

    /** played note (channel << 8 | note) → its harmonized note number */
    private final Map<Integer, Integer> harmonized = new HashMap<>();

    /** played notes (channel << 8 | note) whose harmony waits for the note off of the previous note (legato) */
    private final Set<Integer> pending = new LinkedHashSet<>();

    /** note on count per channel and note at the output */
    private final int[][] counts = new int[16][128];

    /** the channel for key switches, the last played channel */
    private int lastChannel;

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
        lastChannel = channel;
        boolean legato = playing.keySet().stream().anyMatch(p -> p >> 8 == channel);
        playing.put(k, vel);
        send(ShortMessage.NOTE_ON, channel, note, vel, timeStamp, out);
        if (pedal >= 0) {
            if (legato) {
                pending.add(k); // harmonized at the note off of the previous note
            } else {
                harmonize(channel, note, vel, timeStamp, out);
            }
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
        pending.remove(k);
        Integer h = harmonized.remove(k);
        // legato: harmonies of the following notes take over voice by voice
        List<Integer> next = pending.stream().filter(p -> p >> 8 == channel).toList();
        boolean shared = next.stream().anyMatch(p -> harmony(p & 0x7f) == note);
        if (shared) { // the next harmony is this note, keep it sounding
            harmonizePending(next, timeStamp, out);
            send(ShortMessage.NOTE_OFF, channel, note, vel, timeStamp, out);
        } else {
            send(ShortMessage.NOTE_OFF, channel, note, vel, timeStamp, out);
            harmonizePending(next, timeStamp, out);
        }
        if (h != null) {
            send(ShortMessage.NOTE_OFF, channel, h, 0, timeStamp, out);
        }
    }

    private void harmonizePending(List<Integer> keys, long timeStamp, Receiver out) {
        for (int p : keys) {
            pending.remove(p);
            Integer v = playing.get(p);
            if (v != null) {
                harmonize(p >> 8, p & 0x7f, v, timeStamp, out);
            }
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
    public void switched(int pedal, Receiver out) {
        if (pedal < 0) pedal = -1;
        if (this.pedal == pedal) return;
        int old = this.pedal;
        this.pedal = pedal;
        if (pedal >= 0) {
            if (old < 0) {
                keySwitch(polyphony, out);
            }
            reharmonize(out);
        } else {
            pending.clear();
            for (Iterator<Map.Entry<Integer, Integer>> i = harmonized.entrySet().iterator(); i.hasNext(); ) {
                Map.Entry<Integer, Integer> e = i.next();
                send(ShortMessage.NOTE_OFF, e.getKey() >> 8, e.getValue(), 0, -1, out);
                i.remove();
            }
            keySwitch(monophony, out);
        }
    }

    /**
     * harmonizes the sounding notes again for the current pedal or interval,
     * new harmonies on, then old ones off (shared notes are kept by reference counting)
     */
    private void reharmonize(Receiver out) {
        Map<Integer, Integer> olds = new LinkedHashMap<>(harmonized);
        harmonized.clear();
        // the remembered current note (the last one per channel) gets a double stop now
        Map<Integer, Map.Entry<Integer, Integer>> lasts = new LinkedHashMap<>();
        for (Map.Entry<Integer, Integer> e : playing.entrySet()) {
            lasts.put(e.getKey() >> 8, e);
        }
        for (Map.Entry<Integer, Integer> e : lasts.values()) {
            harmonize(e.getKey() >> 8, e.getKey() & 0x7f, e.getValue(), -1, out);
        }
        for (Map.Entry<Integer, Integer> e : olds.entrySet()) {
            send(ShortMessage.NOTE_OFF, e.getKey() >> 8, e.getValue(), 0, -1, out);
        }
    }

    /** diatonic intervals selectable in the menu */
    static final int[] menuIntervals = {-8, -7, -6, -5, -4, -3, -2, 2, 3, 4, 5, 6, 7, 8};

    /** @return e.g. "3rd below", "octave above" */
    static String intervalName(int interval) {
        int a = Math.abs(interval);
        String n = switch (a) {
            case 1 -> "unison";
            case 2 -> "2nd";
            case 3 -> "3rd";
            case 8 -> "octave";
            default -> a + "th";
        };
        return a == 1 ? n : n + (interval < 0 ? " below" : " above");
    }

    /** @return the interval name of the pedal */
    String pedalIntervalName(int pedal) {
        String st = pedal == 0 ? semitones : semitones2;
        if (st != null && !st.isBlank()) {
            return st.trim() + " semitones";
        }
        return intervalName(pedal == 0 ? interval : interval2);
    }

    /**
     * sets the diatonic interval of the pedal, the fixed semitones are cleared.
     * when the pedal is active, the sounding harmonies are changed.
     */
    void setInterval(int pedal, int interval, Receiver out) {
        if (pedal == 0) {
            this.interval = interval;
            this.semitones = "";
        } else {
            this.interval2 = interval;
            this.semitones2 = "";
        }
        logger.log(Level.INFO, "double stop: pedal " + pedal + ": " + intervalName(interval));
        if (this.pedal == pedal) {
            reharmonize(out);
        }
    }

    /** submenus to select the interval of the left and right pedals */
    @Override
    public List<MenuEntry> menu(Receiver out) {
        List<MenuEntry> result = new ArrayList<>();
        String[] names = {"Left", "Right"};
        for (int p = 0; p < names.length; p++) {
            int pedal = p;
            int current = p == 0 ? interval : interval2;
            String st = p == 0 ? semitones : semitones2;
            boolean diatonic = st == null || st.isBlank();
            List<MenuEntry> items = new ArrayList<>();
            for (int i : menuIntervals) {
                items.add(MenuEntry.checkbox("footswitch.doubleStop." + p + "." + i, intervalName(i),
                        diatonic && i == current, b -> setInterval(pedal, i, out)));
            }
            result.add(MenuEntry.menu("footswitch.doubleStop." + p,
                    "    " + names[p] + " pedal: " + pedalIntervalName(p), items));
        }
        return result;
    }

    /** sends SWAM's "Bow Polyphony" key switch, B (held) + the mode key */
    private void keySwitch(String mode, Receiver out) {
        if (ksBase < 0 || ksBase + KS_PAGE2 > 127 || mode == null || mode.isBlank()) return;
        Integer ks = polyphonies.get(mode.trim());
        if (ks == null) {
            logger.log(Level.WARNING, "unknown polyphony: " + mode);
            return;
        }
        logger.log(Level.DEBUG, "key switch: " + mode);
        out.send(shortMessage(ShortMessage.NOTE_ON, lastChannel, ksBase + KS_PAGE2, 100), -1);
        out.send(shortMessage(ShortMessage.NOTE_ON, lastChannel, ksBase + ks, 100), -1);
        out.send(shortMessage(ShortMessage.NOTE_OFF, lastChannel, ksBase + ks, 0), -1);
        out.send(shortMessage(ShortMessage.NOTE_OFF, lastChannel, ksBase + KS_PAGE2, 0), -1);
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
        if (pedal >= 0) {
            keySwitch(monophony, out);
        }
        pedal = -1;
    }

    private void clear(int channel) {
        playing.keySet().removeIf(k -> k >> 8 == channel);
        harmonized.keySet().removeIf(k -> k >> 8 == channel);
        pending.removeIf(k -> k >> 8 == channel);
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
     * @return the harmonized note number for the active pedal (the 1st when off),
     *         -1 when no note is available in the range
     */
    int harmony(int note) {
        return harmony(note, Math.max(pedal, 0));
    }

    /** @param pedal the pedal index */
    int harmony(int note, int pedal) {
        int h = transpose(note, false, pedal);
        if (!inRange(h)) {
            h = transpose(note, true, pedal);
        }
        return inRange(h) ? h : -1;
    }

    /** @param h a note number sent, it is transposed by SWAM */
    private boolean inRange(int h) {
        return h >= 0 && h <= 127 && h + transpose >= lowest && h + transpose <= highest;
    }

    /** @param invert uses the inverted interval in the other direction, e.g. -3 → 6 */
    private int transpose(int note, boolean invert, int pedal) {
        String semitones = pedal == 0 ? this.semitones : semitones2;
        if (semitones != null && !semitones.isBlank()) {
            int s = Integer.parseInt(semitones.trim());
            if (invert) {
                s = s == 0 ? 0 : (s > 0 ? s - 12 * ((s + 11) / 12) : s + 12 * ((-s + 11) / 12));
            }
            return note + s;
        }
        int i = pedal == 0 ? interval : interval2;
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
                ", semitones=" + semitones + ", interval2=" + interval2 + ", semitones2=" + semitones2 + ", range=" + lowest + ".." + highest + ", transpose=" + transpose + ", velocity=" + velocity +
                ", ksBase=" + ksBase + ", polyphony=" + polyphony + ", monophony=" + monophony + '}';
    }
}
