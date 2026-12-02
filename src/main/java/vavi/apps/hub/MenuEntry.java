/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.apps.hub;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

import vavi.util.event.GenericEvent;


/**
 * A menu entry which a plugin publishes for a ui (e.g. the tray) through the {@link Context} event system.
 * <p>
 * events
 * <ul>
 *  <li>{@value #EVENT_UPDATE} [{@link MenuEntry}] ... a plugin adds or updates (by {@link #id()}) an entry</li>
 *  <li>{@value #EVENT_REMOVE} [{@link String} id] ... a plugin removes an entry</li>
 *  <li>{@value #EVENT_REQUEST} [] ... a ui requests plugins to publish their entries again</li>
 * </ul>
 * a plugin should publish its entries at init, every time its state changes and on {@value #EVENT_REQUEST}.
 *
 * @param id unique id of the entry, e.g. "footswitch.enabled"
 * @param label label to show
 * @param checkable true: a checkbox entry, false: a plain entry
 * @param checked the checkbox state, ignored when not checkable
 * @param enabled false: grayed out
 * @param action called on the ui thread when selected with the new checkbox state (or false when not checkable),
 *               nullable
 * @param children entries of a submenu, empty for a plain or checkbox entry
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-11-28 nsano initial version <br>
 */
public record MenuEntry(String id, String label, boolean checkable, boolean checked, boolean enabled,
                        Consumer<Boolean> action, List<MenuEntry> children) {

    public MenuEntry {
        children = children == null ? List.of() : List.copyOf(children);
    }

    /** without children */
    public MenuEntry(String id, String label, boolean checkable, boolean checked, boolean enabled,
                     Consumer<Boolean> action) {
        this(id, label, checkable, checked, enabled, action, List.of());
    }

    public static final String EVENT_UPDATE = "menu.update";
    public static final String EVENT_REMOVE = "menu.remove";
    public static final String EVENT_REQUEST = "menu.request";

    /** a plain informative entry, disabled */
    public static MenuEntry label(String id, String label) {
        return new MenuEntry(id, label, false, false, false, null);
    }

    /** a plain clickable entry */
    public static MenuEntry item(String id, String label, Runnable action) {
        return new MenuEntry(id, label, false, false, true, b -> action.run());
    }

    /** a checkbox entry */
    public static MenuEntry checkbox(String id, String label, boolean checked, Consumer<Boolean> action) {
        return new MenuEntry(id, label, true, checked, true, action);
    }

    /** a submenu entry */
    public static MenuEntry menu(String id, String label, List<MenuEntry> children) {
        return new MenuEntry(id, label, false, false, true, null, children);
    }

    /** @return true when this is a submenu */
    public boolean isMenu() {
        return !children.isEmpty();
    }

    /** @return a copy whose action and children's actions are wrapped by {@code wrapper} */
    public MenuEntry wrap(UnaryOperator<Consumer<Boolean>> wrapper) {
        return new MenuEntry(id, label, checkable, checked, enabled, action == null ? null : wrapper.apply(action),
                children.stream().map(c -> c.wrap(wrapper)).toList());
    }

    /** publishes this entry */
    public void publish(Context context) {
        context.fireEventHappened(new GenericEvent(this, EVENT_UPDATE, this));
    }

    /** removes the entry */
    public static void remove(Context context, String id) {
        context.fireEventHappened(new GenericEvent(id, EVENT_REMOVE, id));
    }
}
