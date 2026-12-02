/*
 * Copyright (c) 2024 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.apps.hub.plugin;

import java.awt.AWTException;
import java.awt.CheckboxMenuItem;
import java.awt.EventQueue;
import java.awt.Image;
import java.awt.Menu;
import java.awt.MenuItem;
import java.awt.PopupMenu;
import java.awt.SystemTray;
import java.awt.TrayIcon;
import java.awt.event.ActionListener;
import java.awt.event.ItemEvent;
import java.awt.event.ItemListener;
import java.io.IOException;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.imageio.ImageIO;

import vavi.apps.hub.Context;
import vavi.apps.hub.MenuEntry;
import vavi.apps.hub.Plugin;
import vavi.util.event.GenericEvent;


/**
 * Tray.
 * <p>
 * plugin independent, shows {@link MenuEntry}s which plugins publish through the {@link Context} event system.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2024-03-25 nsano initial version <br>
 */
public class Tray implements Plugin {

    private static final Logger logger = System.getLogger(Tray.class.getName());

    /** */
    private PopupMenu popup;

    /** plugin entries, in published order, accessed only on the event dispatch thread */
    private final Map<String, MenuEntry> entries = new LinkedHashMap<>();

    /** awt items for {@link #entries}, accessed only on the event dispatch thread */
    private final Map<String, MenuItem> items = new LinkedHashMap<>();

    /** */
    MenuItem sleepToggleItem;

    /** */
    private TrayIcon trayIcon;

    private Context context;

    /** the hub state */
    void updateTray() {
        if (popup == null || context == null) {
            return;
        }
        boolean sleeping = context.isSleeping();
        sleepToggleItem.setLabel(sleeping ? "⚡ Awake" : "💤 Sleep");
        if (trayIcon != null) {
            trayIcon.setToolTip(sleeping ? "HUB (Sleeping)" : "HUB (Active)");
        }
    }

    /** reflects {@link #entries} to the popup, entries are placed before the hub items */
    private void updateEntries() {
        if (popup == null) {
            return;
        }
        // removed entries
        items.entrySet().removeIf(e -> {
            if (!entries.containsKey(e.getKey())) {
                popup.remove(e.getValue());
                return true;
            }
            return false;
        });
        int index = 0;
        for (MenuEntry entry : entries.values()) {
            MenuItem item = items.get(entry.id());
            if (item != null && !isTypeOf(item, entry)) {
                popup.remove(item); // the type changed
                items.remove(entry.id());
                item = null;
            }
            if (item == null) {
                item = create(entry);
                popup.insert(item, index);
                items.put(entry.id(), item);
            }
            apply(item, entry);
            index++;
        }
    }

    private static boolean isTypeOf(MenuItem item, MenuEntry entry) {
        return entry.isMenu() ? item instanceof Menu :
                entry.checkable() ? item instanceof CheckboxMenuItem : !(item instanceof Menu || item instanceof CheckboxMenuItem);
    }

    private static MenuItem create(MenuEntry entry) {
        return entry.isMenu() ? new Menu() : entry.checkable() ? new CheckboxMenuItem() : new MenuItem();
    }

    /** sets the entry's properties to the awt item, listeners are replaced to the entry's */
    private static void apply(MenuItem item, MenuEntry entry) {
        item.setLabel(entry.label());
        item.setEnabled(entry.enabled());
        if (item instanceof Menu menu) {
            // rebuilds children, reuses items of the same type at the same position
            for (int i = 0; i < entry.children().size(); i++) {
                MenuEntry child = entry.children().get(i);
                MenuItem c = i < menu.getItemCount() ? menu.getItem(i) : null;
                if (c == null || !isTypeOf(c, child)) {
                    if (c != null) menu.remove(i);
                    c = create(child);
                    menu.insert(c, i);
                }
                apply(c, child);
            }
            while (menu.getItemCount() > entry.children().size()) {
                menu.remove(menu.getItemCount() - 1);
            }
        } else if (item instanceof CheckboxMenuItem checkbox) {
            for (ItemListener l : checkbox.getItemListeners()) {
                checkbox.removeItemListener(l);
            }
            checkbox.setState(entry.checked());
            if (entry.action() != null) {
                checkbox.addItemListener(e -> entry.action().accept(e.getStateChange() == ItemEvent.SELECTED));
            }
        } else {
            for (ActionListener l : item.getActionListeners()) {
                item.removeActionListener(l);
            }
            if (entry.action() != null) {
                item.addActionListener(e -> entry.action().accept(false));
            }
        }
    }

    void onEvent(GenericEvent event) {
        EventQueue.invokeLater(() -> {
            switch (event.getName()) {
            case MenuEntry.EVENT_UPDATE -> {
                MenuEntry entry = (MenuEntry) event.getArguments()[0];
                entries.put(entry.id(), entry);
                updateEntries();
            }
            case MenuEntry.EVENT_REMOVE -> {
                entries.remove((String) event.getArguments()[0]);
                updateEntries();
            }
            case "hub.state.changed" -> updateTray();
            default -> {}
            }
        });
    }

    @Override
    public void init(Context context) {
        this.context = context;
        context.addObserver(this::onEvent);

        EventQueue.invokeLater(() -> {
            // Check if the system tray is supported.
            if (!SystemTray.isSupported()) {
logger.log(Level.DEBUG, "SystemTray is not supported");
                return;
            }

            // Get the system tray object.
            SystemTray tray = SystemTray.getSystemTray();

            // Create an image to be displayed in the system tray.
            Image image;
            try {
                image = ImageIO.read(Tray.class.getResourceAsStream("/hub.png"));
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
            java.awt.Dimension trayDim = tray.getTrayIconSize();
            Image scaledImage = image.getScaledInstance(trayDim.width, trayDim.height, Image.SCALE_SMOOTH);

            // Create a popup menu.
            popup = new PopupMenu();

            // hub items, plugin entries are inserted before these
            popup.addSeparator();

            sleepToggleItem = new MenuItem();
            sleepToggleItem.addActionListener(e -> {
                if (context.isSleeping()) {
                    context.awake();
                } else {
                    context.sleep();
                }
            });
            popup.add(sleepToggleItem);

            // Create a menu item to close the application.
            MenuItem closeItem = new MenuItem("Close");
            closeItem.addActionListener(e -> System.exit(0));
            popup.add(closeItem);

            // Create a TrayIcon object.
            trayIcon = new TrayIcon(scaledImage, "HUB", popup);
            trayIcon.setImageAutoSize(true);
            trayIcon.setToolTip("HUB");

            // Add the TrayIcon to the system tray.
            try {
                tray.add(trayIcon);
            } catch (AWTException e) {
                throw new IllegalStateException(e);
            }

            updateEntries(); // entries published before the popup is created
            updateTray();

logger.log(Level.DEBUG, "SystemTray is set");
        });

        // for plugins initialized before this
        context.fireEventHappened(new GenericEvent(this, MenuEntry.EVENT_REQUEST));
    }
}
