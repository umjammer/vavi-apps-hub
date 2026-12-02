/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.apps.hub.plugin;

import java.io.IOException;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.function.Predicate;

import javax.sound.midi.MidiDevice;
import javax.sound.midi.MidiSystem;
import javax.sound.midi.MidiUnavailableException;
import javax.sound.midi.Sequencer;
import javax.sound.midi.Synthesizer;

import net.java.games.input.ControllerEnvironment;
import net.java.games.input.ControllerEvent;
import net.java.games.input.ControllerListener;
import net.java.games.input.InputEvent;
import net.java.games.input.usb.HidController;
import net.java.games.input.usb.HidControllerEnvironment;
import net.java.games.input.usb.HidInputEvent;
import vavi.apps.hub.Context;
import vavi.apps.hub.MenuEntry;
import vavi.apps.hub.Plugin;
import vavi.apps.hub.midi.MidiFilter;
import vavi.apps.hub.midi.MidiFilterChain;
import vavi.util.event.GenericEvent;
import vavi.util.properties.annotation.Property;
import vavi.util.properties.annotation.PropsEntity;


/**
 * A usb foot switch drives midi filters.
 * <pre>
 * midi in (e.g. EWI) → {@link MidiFilter}s (enabled by the foot switch) → midi out (e.g. IAC Bus)
 * </pre>
 * the foot switch (PCsensor FootSwitch) is a composite hid device which sends keyboard (report id 1),
 * mouse (report id 2) or consumer (report id 3) reports depending on its setting.
 * any non-empty report means "down".
 * <p>
 * properties ({@code local.properties})
 * <ul>
 *  <li>{@code mid3}, {@code pid3} ... vendor id, product id of the foot switch</li>
 *  <li>{@code footswitch.midi.in} ... a part of the name, vendor or description of the midi input device,
 *      default "EWI"</li>
 *  <li>{@code footswitch.midi.out} ... the same for the midi output device, default "IAC Bus 1"</li>
 *  <li>{@code footswitch.filters} ... comma separated {@link MidiFilter#name()}s, default "doubleStop"</li>
 *  <li>{@code footswitch.mode} ... "momentary" (on while pressed, default) or "toggle"</li>
 *  <li>{@code footswitch.enabled} ... initial on/off of the foot switch, default true,
 *      also switchable by the tray menu</li>
 *  <li>{@code footswitch.pedals} ... comma separated hid keyboard usage codes of pedals in the order of
 *      left (index 0), right (index 1), ..., default "0x6d,0x6e" (F18, F19), an unknown key is the pedal 0.
 *      when pedals are down, the last pressed one is active.</li>
 *  <li>{@code footswitch.tapIgnoreMs} ... an empty report within this time after a key report is ignored,
 *      default 100, 0 disables. the PCsensor FootSwitch in keyboard mode sends a key tap (key, then empty
 *      after ~20 ms) when pressed, and another empty report when released.</li>
 * </ul>
 * sleep mode
 * <ul>
 *  <li>when the hub goes to sleep, filters are switched off (toggle state is also reset)</li>
 *  <li>while the hub is sleeping, pressing the switch only wakes the hub up, filters are not switched on</li>
 *  <li>midi is passed through regardless of the sleep mode and the on/off</li>
 * </ul>
 * requirements
 * <ul>
 *  <li>"Input Monitoring" permission for the process running this</li>
 *  <li>add {@code -Dvavi.games.input.hid4java.usages=0x01:0x05,0x01:0x06} for keyboard detection by hid4java</li>
 *  <li>the foot switch is not opened exclusively, so its key is also typed to the front most application,
 *      set the switch to a harmless key (e.g. F18) by the vendor's tool</li>
 * </ul>
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-11-27 nsano initial version <br>
 */
@PropsEntity(url = "file:local.properties")
public class FootSwitch implements Plugin {

    private static final Logger logger = System.getLogger(FootSwitch.class.getName());

    @Property(name = "mid3")
    String mid;
    @Property(name = "pid3")
    String pid;
    @Property(name = "footswitch.midi.in")
    String midiIn = "EWI";
    @Property(name = "footswitch.midi.out")
    String midiOut = "IAC Bus 1";
    @Property(name = "footswitch.filters")
    String filterNames = "doubleStop";
    @Property(name = "footswitch.mode")
    String mode = "momentary";
    @Property(name = "footswitch.enabled")
    boolean enabled = true;
    @Property(name = "footswitch.tapIgnoreMs")
    long tapIgnoreMs = 100;
    @Property(name = "footswitch.pedals")
    String pedalKeys = "0x6d,0x6e";

    private static final String MENU_ID = "footswitch.enabled";

    int vendorId;
    int productId;

    /** package private for tests */
    Context context;
    private HidController controller;
    private boolean controllerOpened;

    private MidiDevice inDevice;
    private MidiDevice outDevice;
    private MidiFilterChain chain;

    private PedalDetector detector = new PedalDetector(100, 0x6d, 0x6e);
    /** pedals down in the pressed order */
    private final List<Integer> held = new ArrayList<>();
    /** toggle mode state, the toggled pedal, -1 is off */
    private int toggled = -1;
    /** the current active pedal, -1 is off */
    private int switched = -1;

    @Override
    public void init(Context context) {
        this.context = context;
        try {
            PropsEntity.Util.bind(this);

            detector = new PedalDetector(tapIgnoreMs, Arrays.stream(pedalKeys.split(","))
                    .map(String::trim).filter(k -> !k.isEmpty()).mapToInt(Integer::decode).toArray());
            vendorId = Integer.decode(mid);
            productId = Integer.decode(pid);

            openMidi();
            context.addObserver(this::onContextEvent);
            publishMenu();
            Runtime.getRuntime().addShutdownHook(new Thread(this::closeMidi));

            String name = "vavi.games.input.hid4java";
            HidControllerEnvironment environment = (HidControllerEnvironment) ControllerEnvironment.getEnvironmentByName(name);

            environment.addControllerListener(new ControllerListener() {
                @Override
                public void controllerRemoved(ControllerEvent ev) {
                    if (ev.getController() instanceof HidController c && isFootSwitch(c)) {
                        logger.log(Level.INFO, "the foot switch %04x:%04x is disconnected".formatted(vendorId, productId));
                        synchronized (FootSwitch.this) {
                            controller = null;
                            controllerOpened = false;
                        }
                        release();
                    }
                }

                @Override
                public void controllerAdded(ControllerEvent ev) {
                    if (ev.getController() instanceof HidController c && isFootSwitch(c)) {
                        setupController(c);
                        logger.log(Level.INFO, "the foot switch %04x:%04x is (re)connected".formatted(vendorId, productId));
                    }
                }
            });

            try {
                setupController(environment.getController(vendorId, productId));
            } catch (NoSuchElementException e) {
                logger.log(Level.DEBUG, "foot switch not found initially: " + e.getMessage());
            }
        } catch (Exception e) {
            logger.log(Level.ERROR, e.getMessage(), e);
            throw new IllegalStateException(e);
        }
    }

    private boolean isFootSwitch(HidController c) {
        return c.getVendorId() == vendorId && c.getProductId() == productId;
    }

    private synchronized void setupController(HidController c) {
        this.controller = c;
        if (c != null && !controllerOpened) {
            c.addInputEventListener(this::onInput);
            try {
                c.open();
                controllerOpened = true;
                logger.log(Level.INFO, "foot switch opened: " + c);
            } catch (IOException e) {
                logger.log(Level.ERROR, "Failed to open the foot switch: " + e.getMessage(), e);
            }
        }
    }

    private void onInput(InputEvent event) {
        for (PedalDetector.Change c : detector.update(event)) { // tracks the state also while off or sleeping
            onPedal(c.pedal(), c.down());
        }
    }

    /** for a single pedal */
    void onPedal(boolean down) {
        onPedal(0, down);
    }

    /**
     * @param pedal the pedal index
     * @param down the pedal state changed to
     */
    synchronized void onPedal(int pedal, boolean down) {
        held.remove((Integer) pedal);
        if (down) {
            held.add(pedal);
        }
        if (!enabled) return;
        if (context != null) {
            if (context.isSleeping()) {
                if (down) {
                    logger.log(Level.INFO, "foot switch pressed: waking up Hub");
                    context.touch(); // sleep mode: only wakes up
                }
                return;
            }
            context.touch(); // extends the inactivity timeout
        }
        if ("toggle".equalsIgnoreCase(mode)) {
            if (down) {
                toggled = toggled == pedal ? -1 : pedal; // the other pedal changes, the same one turns off
                pedal(toggled);
            }
        } else {
            pedal(held.isEmpty() ? -1 : held.get(held.size() - 1));
        }
    }

    /** switches filters off and resets the toggle state */
    private synchronized void release() {
        toggled = -1;
        pedal(-1);
    }

    /** on/off of the foot switch, filters are switched off when off */
    void setEnabled(boolean enabled) {
        synchronized (this) {
            this.enabled = enabled;
            if (!enabled) {
                release();
            }
        }
        logger.log(Level.INFO, "foot switch: " + (enabled ? "enabled" : "disabled"));
        publishMenu();
    }

    /** ids of filter menu entries published */
    private final Set<String> filterMenuIds = new LinkedHashSet<>();

    /**
     * a checkbox entry: on/off, the label shows the hub state,
     * followed by entries of filters (e.g. intervals of pedals) when midi is opened
     */
    void publishMenu() {
        String label = "🦶 Foot Switch" + (context.isSleeping() ? " (sleep)" : "");
        MenuEntry.checkbox(MENU_ID, label, enabled, this::setEnabled).publish(context);

        MidiFilterChain c;
        synchronized (this) {
            c = chain;
        }
        List<MenuEntry> entries = c != null ? c.menu(this::publishMenu) : List.of();
        Set<String> ids = new LinkedHashSet<>();
        for (MenuEntry entry : entries) {
            entry.publish(context);
            ids.add(entry.id());
        }
        synchronized (filterMenuIds) {
            for (String id : filterMenuIds) {
                if (!ids.contains(id)) MenuEntry.remove(context, id);
            }
            filterMenuIds.clear();
            filterMenuIds.addAll(ids);
        }
    }

    /** @return the current filters switch */
    synchronized boolean isSwitched() {
        return switched >= 0;
    }

    /** @return the active pedal, -1 is off */
    synchronized int getPedal() {
        return switched;
    }

    /** @param pedal the active pedal, -1 is off */
    private synchronized void pedal(int pedal) {
        logger.log(Level.DEBUG, "foot switch: " + (pedal >= 0 ? "pedal " + pedal : "off"));
        switched = pedal;
        boolean on = pedal >= 0;
        MidiFilterChain c = chain;
        if (c == null && on) {
            openMidi(); // devices may be connected after init
            c = chain;
        }
        if (c != null) {
            c.setSwitch(pedal);
        }
    }

    /** opens midi devices and connects them through filters, does nothing when already opened */
    synchronized void openMidi() {
        if (chain != null) return;
        try {
            MidiDevice in = findDevice(midiIn, d -> d.getMaxTransmitters() != 0);
            MidiDevice out = findDevice(midiOut, d -> d.getMaxReceivers() != 0);
            out.open();
            in.open();
            MidiFilterChain c = new MidiFilterChain(MidiFilterChain.loadFilters(filterNames), out.getReceiver());
            in.getTransmitter().setReceiver(c);
            inDevice = in;
            outDevice = out;
            chain = c;
            logger.log(Level.INFO, "midi: %s → %s → %s".formatted(in.getDeviceInfo().getDescription(),
                    filterNames, out.getDeviceInfo().getDescription()));
            if (context != null) publishMenu();
        } catch (NoSuchElementException | MidiUnavailableException e) {
            logger.log(Level.WARNING, "midi is not ready: " + e.getMessage());
            closeMidi();
        }
    }

    synchronized void closeMidi() {
        if (chain != null) {
            chain.close(); // sends note offs for added notes
            chain = null;
        }
        if (inDevice != null) {
            inDevice.close();
            inDevice = null;
        }
        if (outDevice != null) {
            outDevice.close();
            outDevice = null;
        }
        if (context != null && !filterMenuIds.isEmpty()) publishMenu();
    }

    /**
     * @param key a part of the name, vendor or description, case insensitive
     * @throws NoSuchElementException not found
     */
    static MidiDevice findDevice(String key, Predicate<MidiDevice> direction) throws MidiUnavailableException {
        String k = key.toLowerCase();
        for (MidiDevice.Info info : MidiSystem.getMidiDeviceInfo()) {
            if (!(info.getName() + "\n" + info.getVendor() + "\n" + info.getDescription()).toLowerCase().contains(k)) {
                continue;
            }
            MidiDevice device = MidiSystem.getMidiDevice(info);
            if (device instanceof Sequencer || device instanceof Synthesizer) continue;
            if (direction.test(device)) {
                return device;
            }
        }
        throw new NoSuchElementException("midi device: " + key);
    }

    void onContextEvent(GenericEvent event) {
        switch (event.getName()) {
        case "hub.awake" -> openMidi(); // retry when devices are connected later
        case "hub.sleep" -> release(); // sleep mode
        default -> {}
        }
        switch (event.getName()) {
        case "hub.state.changed", MenuEntry.EVENT_REQUEST -> publishMenu();
        default -> {}
        }
    }

    /**
     * detects pedal states from hid reports.
     * report id 1: keyboard [id, modifiers, reserved, key1 ... key6], a key code (modifier bit n is 0xe0 + n)
     * is mapped to a pedal index, an unknown key is the pedal 0,
     * report id 2: mouse [id, buttons, x, y, wheel], buttons are the pedal 0,
     * report id 3: consumer/system [id, ...], any is the pedal 0.
     * <p>
     * tap mode ({@code tapIgnoreMs} &gt; 0): some pedals send a key tap when pressed and
     * an empty report without the key when released:
     * <pre>
     * press:   [1, 0, 0, 0x6e, 0...] → [1, 0, 0, 0, 0...] (~20 ms later, ignored)
     * release: [1, 0, 0, 0, 0...]
     * </pre>
     * so an empty report within {@code tapIgnoreMs} after a key report is ignored, and since the released
     * pedal is unknown, a release is applied to the oldest pressed pedal.
     * <p>
     * hold mode ({@code tapIgnoreMs} = 0): a report shows pedals down at that time.
     */
    static class PedalDetector {

        /** a pedal state change */
        record Change(int pedal, boolean down) {}

        private final long tapIgnoreMs;
        /** key codes per pedal index */
        private final int[] keys;
        /** pedals down, in the pressed order */
        private final List<Integer> downs = new ArrayList<>();
        /** tap mode: the number of key ups of taps to be ignored */
        private int pendingTapUps;
        /** tap mode: the last time of a key report */
        private long lastKeyTime;
        /** hold mode: pedals down per report id */
        private final Map<Integer, Set<Integer>> reported = new HashMap<>();

        /**
         * @param tapIgnoreMs an empty report within this time after a key report is ignored, 0 is hold mode
         * @param keys key codes of pedals
         */
        PedalDetector(long tapIgnoreMs, int... keys) {
            this.tapIgnoreMs = tapIgnoreMs;
            this.keys = keys;
        }

        private int pedalOf(int key) {
            for (int i = 0; i < keys.length; i++) {
                if (keys[i] == key) return i;
            }
            return 0;
        }

        /** @return pedals down in the report */
        private Set<Integer> pedals(int id, byte[] report) {
            Set<Integer> result = new LinkedHashSet<>();
            if (id == 1) {
                for (int bit = 0; bit < 8; bit++) {
                    if ((report[1] & (1 << bit)) != 0) result.add(pedalOf(0xe0 + bit));
                }
                for (int i = 3; i < report.length; i++) {
                    if (report[i] != 0) result.add(pedalOf(report[i] & 0xff));
                }
            } else if (id == 2) {
                if (report[1] != 0) result.add(0); // only buttons, ignores moves
            } else {
                for (int i = 1; i < report.length; i++) {
                    if (report[i] != 0) {
                        result.add(0);
                        break;
                    }
                }
            }
            return result;
        }

        /** @return changes, empty when not changed or not a report */
        List<Change> update(InputEvent event) {
            if (!(event instanceof HidInputEvent hidInputEvent)) {
                return List.of();
            }
            return update(hidInputEvent.getData(), System.currentTimeMillis());
        }

        /**
         * @param now current time in milliseconds
         * @return changes, empty when not changed or not a report
         */
        List<Change> update(byte[] report, long now) {
            if (report == null || report.length < 2) {
                return List.of();
            }
            int id = report[0] & 0xff;
            Set<Integer> pedals = pedals(id, report);
            List<Change> changes = new ArrayList<>();
            if (tapIgnoreMs > 0) {
                if (!pedals.isEmpty()) {
                    pendingTapUps++;
                    lastKeyTime = now;
                    for (int p : pedals) {
                        if (!downs.contains(p)) {
                            downs.add(p);
                            changes.add(new Change(p, true));
                        }
                    }
                } else if (pendingTapUps > 0 && now - lastKeyTime < tapIgnoreMs) {
                    pendingTapUps--;
                    logger.log(Level.TRACE, "key up of a tap is ignored");
                } else {
                    pendingTapUps = 0;
                    if (!downs.isEmpty()) {
                        changes.add(new Change(downs.remove(0), false));
                    }
                }
            } else {
                reported.put(id, pedals);
                Set<Integer> all = new HashSet<>();
                reported.values().forEach(all::addAll);
                for (Integer p : List.copyOf(downs)) {
                    if (!all.contains(p)) {
                        downs.remove(p);
                        changes.add(new Change(p, false));
                    }
                }
                for (int p : pedals) {
                    if (!downs.contains(p)) {
                        downs.add(p);
                        changes.add(new Change(p, true));
                    }
                }
            }
            return changes;
        }
    }
}
