/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.apps.hub.plugin;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

import net.java.games.input.ControllerEnvironment;
import net.java.games.input.ControllerEvent;
import net.java.games.input.ControllerListener;
import net.java.games.input.usb.HidController;
import net.java.games.input.usb.HidControllerEnvironment;


/**
 * The hid environment shared by plugins.
 * <p>
 * {@link ControllerEnvironment#getEnvironmentByName(String)} creates a new environment for each call,
 * and each environment periodically enumerates all hid devices, so plugins must not create their own.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-18 nsano initial version <br>
 */
final class HidEnvironment {

    private static final Logger logger = System.getLogger(HidEnvironment.class.getName());

    private static final String NAME = "vavi.games.input.hid4java";

    private static HidEnvironment instance;

    private final HidControllerEnvironment environment;

    /** plugins add listeners while the scan thread may be firing events */
    private final List<ControllerListener> listeners = new CopyOnWriteArrayList<>();

    HidEnvironment(HidControllerEnvironment environment) {
        this.environment = environment;
        environment.addControllerListener(new ControllerListener() {
            @Override
            public void controllerRemoved(ControllerEvent ev) {
                fire(l -> l.controllerRemoved(ev));
            }

            @Override
            public void controllerAdded(ControllerEvent ev) {
                fire(l -> l.controllerAdded(ev));
            }
        });
    }

    /** @return the shared instance, created at the first call */
    static synchronized HidEnvironment getInstance() {
        if (instance == null) {
            instance = new HidEnvironment((HidControllerEnvironment) ControllerEnvironment.getEnvironmentByName(NAME));
        }
        return instance;
    }

    /** a failure of a plugin must not prevent others */
    private void fire(Consumer<ControllerListener> action) {
        for (ControllerListener l : listeners) {
            try {
                action.accept(l);
            } catch (Exception e) {
                logger.log(Level.ERROR, e.getMessage(), e);
            }
        }
    }

    void addControllerListener(ControllerListener l) {
        listeners.add(l);
    }

    /** @throws java.util.NoSuchElementException no such device */
    synchronized HidController getController(int vendorId, int productId) {
        return environment.getController(vendorId, productId);
    }
}
