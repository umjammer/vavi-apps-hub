/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.apps.hub.plugin;

import java.io.IOException;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.NoSuchElementException;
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

    private final PedalDetector detector = new PedalDetector();
    /** toggle mode state */
    private boolean toggled;
    /** the current filters switch */
    private boolean switched;

    @Override
    public void init(Context context) {
        this.context = context;
        try {
            PropsEntity.Util.bind(this);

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
        Boolean down = detector.update(event); // tracks the state also while off or sleeping
        if (down != null) {
            onPedal(down);
        }
    }

    /** @param down the pedal state changed to */
    synchronized void onPedal(boolean down) {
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
                toggled = !toggled;
                pedal(toggled);
            }
        } else {
            pedal(down);
        }
    }

    /** switches filters off and resets the toggle state */
    private synchronized void release() {
        toggled = false;
        pedal(false);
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

    /** a checkbox entry: on/off, the label shows the hub state */
    private void publishMenu() {
        String label = "🦶 Foot Switch" + (context.isSleeping() ? " (sleep)" : "");
        MenuEntry.checkbox(MENU_ID, label, enabled, this::setEnabled).publish(context);
    }

    /** @return the current filters switch */
    synchronized boolean isSwitched() {
        return switched;
    }

    private synchronized void pedal(boolean on) {
        logger.log(Level.DEBUG, "foot switch: " + (on ? "on" : "off"));
        switched = on;
        MidiFilterChain c = chain;
        if (c == null && on) {
            openMidi(); // devices may be connected after init
            c = chain;
        }
        if (c != null) {
            c.setSwitch(on);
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
     * detects the foot switch state from hid reports.
     * report id 1: keyboard [id, modifiers, reserved, key1 ... key6],
     * report id 2: mouse [id, buttons, x, y, wheel],
     * report id 3: consumer/system [id, ...].
     */
    static class PedalDetector {

        /** down state per report id */
        private final boolean[] downs = new boolean[256];
        private boolean down;

        /** @return the new state when changed, null when not changed or not a report */
        Boolean update(InputEvent event) {
            if (!(event instanceof HidInputEvent hidInputEvent)) {
                return null;
            }
            return update(hidInputEvent.getData());
        }

        Boolean update(byte[] report) {
            if (report == null || report.length < 2) {
                return null;
            }
            int id = report[0] & 0xff;
            boolean d = false;
            if (id == 2) {
                d = (report[1] & 0xff) != 0; // only buttons, ignores moves
            } else {
                for (int i = 1; i < report.length; i++) {
                    if (id == 1 && i == 2) continue; // reserved
                    if (report[i] != 0) {
                        d = true;
                        break;
                    }
                }
            }
            downs[id] = d;
            boolean any = false;
            for (boolean b : downs) any |= b;
            if (any == down) return null;
            down = any;
            return down;
        }
    }
}
