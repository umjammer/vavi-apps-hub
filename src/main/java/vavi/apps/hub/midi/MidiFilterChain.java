/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.apps.hub.midi;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.ServiceLoader;

import javax.sound.midi.MidiMessage;
import javax.sound.midi.Receiver;

import vavi.apps.hub.MenuEntry;
import vavi.util.properties.annotation.PropsEntity;


/**
 * A {@link Receiver} which passes messages through {@link MidiFilter}s to the {@code out} receiver.
 * <pre>
 * in → filter 1 → filter 2 → ... → out
 * </pre>
 * no filter means pass through.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-11-27 nsano initial version <br>
 */
public class MidiFilterChain implements Receiver {

    private static final Logger logger = System.getLogger(MidiFilterChain.class.getName());

    private final List<MidiFilter> filters;

    /** receivers.get(i) is the output of filters.get(i) */
    private final List<Receiver> receivers = new ArrayList<>();

    private final Receiver out;

    /** the active pedal, -1 is off */
    private int pedal = -1;

    public MidiFilterChain(List<MidiFilter> filters, Receiver out) {
        this.filters = List.copyOf(filters);
        this.out = out;
        for (int i = 0; i < this.filters.size(); i++) {
            int next = i + 1;
            receivers.add(new Receiver() {
                @Override public void send(MidiMessage message, long timeStamp) {
                    sendTo(next, message, timeStamp);
                }
                @Override public void close() {
                }
            });
        }
    }

    /** sends a message to the filter at {@code index}, to {@link #out} when index is out of the filters */
    private void sendTo(int index, MidiMessage message, long timeStamp) {
        if (index < filters.size()) {
            filters.get(index).filter(message, timeStamp, receivers.get(index));
        } else {
            out.send(message, timeStamp);
        }
    }

    @Override
    public synchronized void send(MidiMessage message, long timeStamp) {
        try {
            sendTo(0, message, timeStamp);
        } catch (Exception e) {
            logger.log(Level.ERROR, e.getMessage(), e);
        }
    }

    /** the foot switch state, the same as {@code setSwitch(on ? 0 : -1)} */
    public void setSwitch(boolean on) {
        setSwitch(on ? 0 : -1);
    }

    /** @param pedal the active pedal index, -1 is off */
    public synchronized void setSwitch(int pedal) {
        if (pedal < 0) pedal = -1;
        if (this.pedal == pedal) return;
        this.pedal = pedal;
        logger.log(Level.DEBUG, "switch: " + pedal);
        for (int i = 0; i < filters.size(); i++) {
            try {
                filters.get(i).switched(pedal, receivers.get(i));
            } catch (Exception e) {
                logger.log(Level.ERROR, e.getMessage(), e);
            }
        }
    }

    public synchronized boolean isSwitchOn() {
        return pedal >= 0;
    }

    /** @return the active pedal index, -1 is off */
    public synchronized int getPedal() {
        return pedal;
    }

    /** resets all filters, the output receiver is not closed */
    @Override
    public synchronized void close() {
        for (int i = 0; i < filters.size(); i++) {
            try {
                filters.get(i).reset(receivers.get(i));
            } catch (Exception e) {
                logger.log(Level.ERROR, e.getMessage(), e);
            }
        }
    }

    /**
     * menu entries of filters, actions are called with this chain locked.
     *
     * @param changed called after an action, e.g. publishes the menu again
     */
    public synchronized List<MenuEntry> menu(Runnable changed) {
        List<MenuEntry> result = new ArrayList<>();
        for (int i = 0; i < filters.size(); i++) {
            for (MenuEntry entry : filters.get(i).menu(receivers.get(i))) {
                result.add(entry.wrap(action -> b -> {
                    synchronized (this) {
                        try {
                            action.accept(b);
                        } catch (Exception e) {
                            logger.log(Level.ERROR, e.getMessage(), e);
                        }
                    }
                    changed.run();
                }));
            }
        }
        return result;
    }

    public List<MidiFilter> getFilters() {
        return Collections.unmodifiableList(filters);
    }

    /**
     * finds filters by names in the order.
     *
     * @param names comma separated filter names, blank means no filter
     * @throws IllegalArgumentException a filter for a name is not found
     */
    public static List<MidiFilter> loadFilters(String names) {
        List<MidiFilter> result = new ArrayList<>();
        if (names == null || names.isBlank()) {
            return result;
        }
        for (String name : names.split(",")) {
            String n = name.trim();
            if (n.isEmpty()) continue;
            MidiFilter filter = ServiceLoader.load(MidiFilter.class).stream()
                    .map(ServiceLoader.Provider::get)
                    .filter(f -> f.name().equals(n))
                    .findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("no midi filter: " + n));
            if (filter.getClass().isAnnotationPresent(PropsEntity.class)) {
                try {
                    PropsEntity.Util.bind(filter);
                } catch (Exception e) {
                    logger.log(Level.WARNING, "use defaults for " + n + ": " + e.getMessage());
                }
            }
            logger.log(Level.INFO, "midi filter: " + filter);
            result.add(filter);
        }
        return result;
    }
}
