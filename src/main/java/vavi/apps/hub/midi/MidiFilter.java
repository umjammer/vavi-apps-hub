/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.apps.hub.midi;

import javax.sound.midi.MidiMessage;
import javax.sound.midi.Receiver;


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
     */
    default void switched(boolean on, Receiver out) {
    }

    /** sends messages to stop everything this filter added */
    default void reset(Receiver out) {
    }
}
