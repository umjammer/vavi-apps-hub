/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.apps.hub.midi;

import java.util.List;
import javax.sound.midi.MidiMessage;
import javax.sound.midi.Receiver;

import vavi.apps.hub.MenuEntry;


/**
 * A pluggable midi filter driven by a foot switch.
 * <p>
 * implementations are found by {@link java.util.ServiceLoader},
 * register a class name at {@code META-INF/services/vavi.apps.hub.midi.MidiFilter}
 * and select it by {@link #name()} with the {@code footswitch.filters} property.
 * <p>
 * if the implementation class is annotated by {@link vavi.util.properties.annotation.PropsEntity},
 * it is bound before use, so it can be configured by {@code local.properties}.
 * <p>
 * methods are never called concurrently (callers synchronize).
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-11-27 nsano initial version <br>
 */
public interface MidiFilter {

    /** the name to select this filter */
    String name();

    /**
     * filters a message. a filter must send messages it does not consume to {@code out}.
     *
     * @param timeStamp -1 when unknown
     */
    void filter(MidiMessage message, long timeStamp, Receiver out);

    /**
     * the foot switch state is changed.
     * the filter may send messages to {@code out} (e.g. sounding notes harmonized).
     * the default implementation calls {@link #switched(boolean, Receiver)}.
     *
     * @param pedal the active pedal index (0: left or a single pedal, 1: right, ...), -1 means off
     */
    default void switched(int pedal, Receiver out) {
        switched(pedal >= 0, out);
    }

    /**
     * for filters which do not care which pedal is active.
     * @see #switched(int, Receiver)
     */
    default void switched(boolean on, Receiver out) {
    }

    /**
     * menu entries to configure this filter at runtime, shown in the tray under the foot switch entry.
     * actions are called with the chain locked (not concurrently with other methods),
     * the menu is published again after an action.
     *
     * @param out the filter may send messages to it in actions (e.g. sounding harmonies are changed)
     */
    default List<MenuEntry> menu(Receiver out) {
        return List.of();
    }

    /** sends messages to stop everything this filter added */
    default void reset(Receiver out) {
    }
}
