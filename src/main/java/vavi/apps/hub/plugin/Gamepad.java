/*
 * Copyright (c) 2024 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.apps.hub.plugin;

import java.io.IOException;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.NoSuchElementException;

import net.java.games.input.ControllerEvent;
import net.java.games.input.ControllerListener;
import net.java.games.input.usb.HidController;
import vavi.apps.hub.Context;
import vavi.apps.hub.MenuEntry;
import vavi.apps.hub.Plugin;
import vavi.games.input.listener.GamepadInputEventListener;
import vavi.games.input.listener.HeldKey;
import vavi.util.event.GenericEvent;
import vavi.util.properties.annotation.Property;
import vavi.util.properties.annotation.PropsEntity;


/**
 * Gamepad.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2024-03-06 nsano initial version <br>
 */
@PropsEntity(url = "file:local.properties")
public class Gamepad implements Plugin {

    private static final Logger logger = System.getLogger(Gamepad.class.getName());

    static {
        System.setProperty("net.java.games.input.InputEvent.fillAll", "true");
        System.setProperty("net.java.games.input.ControllerEnvironment.excludes", "net.java.games.input");

        System.setProperty("vavi.games.input.listener.period", "100");
        System.setProperty("vavi.games.input.listener.warmup", "500");
    }

    @Property(name = "mid")
    String mid;
    @Property(name = "pid")
    String pid;

    int vendorId;
    int productId;

    private Context context;
    private HidController controller;
    private GamepadInputEventListener inputEventListener;
    private boolean controllerOpened = false;
    private volatile String currentAppBundleId = null;
    /** the target app was changed, keys pressed for the previous one must be released */
    private volatile boolean appChanged;
    /** the bundle id shown in the menu, null when the controller is disconnected or no target app */
    private volatile String shownBundleId = null;

    private static final String MENU_ID = "gamepad.app";

    @Override
    public void init(Context context) {
        this.context = context;
        try {
            PropsEntity.Util.bind(this);

            vendorId = Integer.decode(mid);
            productId = Integer.decode(pid);

            inputEventListener = new GamepadInputEventListener();
            inputEventListener.addObserver(this::onGamepadListenerEvent);
            context.addObserver(this::onContextEvent);
            publishMenu();

            HidEnvironment environment = HidEnvironment.getInstance();

            environment.addControllerListener(new ControllerListener() {
                @Override
                public void controllerRemoved(ControllerEvent ev) {
                    if (ev.getController() instanceof HidController hidController) {
                        if (hidController.getVendorId() == vendorId && hidController.getProductId() == productId) {
                            logger.log(Level.INFO, "the controller %s:%s is disconnected".formatted(vendorId, productId));
                            controller = null;
                            controllerOpened = false;
                            HeldKey.releaseAll(); // no more reports
                            context.fireEventHappened(new GenericEvent(this, "gamepad.listener.changed", (Object) null));
                        }
                    }
                }

                @Override
                public void controllerAdded(ControllerEvent ev) {
                    if (ev.getController() instanceof HidController hidController) {
                        if (hidController.getVendorId() == vendorId && hidController.getProductId() == productId) {
                            setupController(hidController);
                            logger.log(Level.INFO, "the controller %s:%s is (re)connected".formatted(vendorId, productId));
                            if (currentAppBundleId != null) {
                                context.touch();
                            }
                        }
                    }
                }
            });

            try {
                HidController c = environment.getController(vendorId, productId);
                setupController(c);
logger.log(Level.INFO, controller);
            } catch (NoSuchElementException e) {
logger.log(Level.DEBUG, "gamepad not found initially: " + e.getMessage());
            }
        } catch (Exception e) {
logger.log(Level.ERROR, e.getMessage(), e);
            throw new IllegalStateException(e);
        }
    }

    private synchronized void setupController(HidController c) {
        this.controller = c;
        if (c != null && !controllerOpened) {
            c.addInputEventListener(event -> {
                // the listener gets no releases in these states. done here (the pad always sends reports),
                // not on events, because a report being processed might press keys again after that
                if (context.isSleeping() || currentAppBundleId == null || appChanged) {
                    appChanged = false;
                    HeldKey.releaseAll();
                }
                if (context.isSleeping()) {
                    net.java.games.input.Event ev = new net.java.games.input.Event();
                    while (event.getNextEvent(ev)) {
                        if (isOperated(ev.getComponent().getName(), ev.getValue())) {
                            logger.log(Level.INFO, "Gamepad operated: waking up Hub");
                            context.touch();
                            break;
                        }
                    }
                    return;
                }
                inputEventListener.onInput(event);
            });
            try {
                c.open();
                controllerOpened = true;
                logger.log(Level.INFO, "Controller opened: " + c);
            } catch (IOException e) {
                logger.log(Level.ERROR, "Failed to open controller: " + e.getMessage(), e);
            }
        }
    }

    /**
     * whether the component is operated by a user
     *
     * @param name the component name, e.g. "ButtonUsageId(1)", "X(48)"
     */
    static boolean isOperated(String name, float value) {
        return switch (name) {
            case "X(48)", "Y(49)", "Z(50)", "RZ(53)" -> Math.abs(value - 128) > 40; // sticks
            default -> name.startsWith("Button") && value != 0;
        };
    }

    private void onGamepadListenerEvent(GenericEvent event) {
        if (event.getName().equals("gamepad.listener.changed")) {
            String bundleId = (String) event.getArguments()[0];
            currentAppBundleId = bundleId;
            appChanged = true;
            if (bundleId != null) {
                logger.log(Level.INFO, "Target app activated: " + bundleId);
                context.touch();
            } else {
                // don't sleep here, other plugins may be in use. the inactivity timeout does
                logger.log(Level.INFO, "Target app deactivated");
            }
            context.fireEventHappened(event);
        }
    }

    private void onContextEvent(GenericEvent event) {
        switch (event.getName()) {
        case "gamepad.listener.changed" -> {
            shownBundleId = (String) event.getArguments()[0];
            publishMenu();
        }
        case "hub.state.changed", MenuEntry.EVENT_REQUEST -> publishMenu();
        default -> {}
        }
    }

    /** an informative entry: the target app and the hub state */
    private void publishMenu() {
        String bundleId = shownBundleId;
        String label = "🎮 " + (bundleId != null ? bundleId : "none") + (context.isSleeping() ? " (sleep)" : "");
        MenuEntry.label(MENU_ID, label).publish(context);
    }
}
