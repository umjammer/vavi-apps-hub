/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.games.input.listener;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

import vavi.apps.hub.Context;
import vavi.games.input.robot.Key;


/**
 * A key which can be released from outside of the listener,
 * because a listener gets no more events (i.e. releases) when the hub sleeps,
 * the target application is changed or the controller is disconnected.
 * <p>
 * holding a key is also an activity which prevents the hub from sleeping.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-18 nsano initial version <br>
 */
public class HeldKey extends Key {

    /** keys currently pressed */
    private static final Set<HeldKey> held = ConcurrentHashMap.newKeySet();

    public HeldKey(int code, Consumer<Integer> pressAction, Consumer<Integer> releaseAction) {
        super(code, pressAction, releaseAction);
    }

    /** called for each report while the button is down */
    @Override
    public synchronized void press() {
        Context context = Context.getInstance();
        if (context != null) {
            context.touch();
        }
        held.add(this);
        super.press();
    }

    @Override
    public synchronized void release() {
        super.release();
        held.remove(this);
    }

    /** releases all keys currently pressed */
    public static void releaseAll() {
        held.forEach(HeldKey::release);
    }
}
