package vavi.apps.hub.plugin;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import net.java.games.input.ControllerEvent;
import net.java.games.input.ControllerListener;
import net.java.games.input.usb.GenericDesktopUsageId;
import net.java.games.input.usb.HidControllerEnvironment;
import net.java.games.input.usb.UsagePage;
import org.junit.jupiter.api.Test;
import vavi.apps.hub.Context;
import vavi.games.input.listener.HeldKey;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;


class GamepadTest {

    /** names must be same as ones the environment gives */
    @Test
    void testIsOperated() {
        for (GenericDesktopUsageId stick : List.of(GenericDesktopUsageId.X, GenericDesktopUsageId.Y,
                GenericDesktopUsageId.Z, GenericDesktopUsageId.RZ)) {
            assertTrue(Gamepad.isOperated(stick.toString(), 0), stick.toString());
            assertTrue(Gamepad.isOperated(stick.toString(), 255), stick.toString());
            assertFalse(Gamepad.isOperated(stick.toString(), 130), stick.toString());
        }
        String button = UsagePage.BUTTON.mapUsage(1).toString();
        assertTrue(Gamepad.isOperated(button, 1));
        assertFalse(Gamepad.isOperated(button, 0));
        assertFalse(Gamepad.isOperated("Gyro X", 1000));
    }

    @Test
    void testHeldKey() {
        Context context = new Context();
        List<String> log = new ArrayList<>();
        HeldKey key = new HeldKey(1, c -> log.add("press"), c -> log.add("release"));

        key.press();
        key.press();
        assertFalse(context.isSleeping()); // an activity
        assertEquals(List.of("press"), log);

        HeldKey.releaseAll();
        HeldKey.releaseAll();
        key.release();
        assertEquals(List.of("press", "release"), log);

        key.press(); // usable again
        key.release();
        assertEquals(List.of("press", "release", "press", "release"), log);
    }

    /** a failing plugin doesn't prevent others from getting events */
    @Test
    void testSharedEnvironment() {
        List<ControllerListener> registered = new ArrayList<>();
        HidControllerEnvironment env = (HidControllerEnvironment) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] {HidControllerEnvironment.class}, (p, m, a) -> {
                    if (m.getName().equals("addControllerListener")) registered.add((ControllerListener) a[0]);
                    return null;
                });
        HidEnvironment shared = new HidEnvironment(env);
        List<String> log = new ArrayList<>();
        shared.addControllerListener(new ControllerListener() {
            @Override public void controllerRemoved(ControllerEvent ev) { throw new IllegalStateException("test"); }
            @Override public void controllerAdded(ControllerEvent ev) { log.add("1 added"); }
        });
        shared.addControllerListener(new ControllerListener() {
            @Override public void controllerRemoved(ControllerEvent ev) { log.add("2 removed"); }
            @Override public void controllerAdded(ControllerEvent ev) { log.add("2 added"); }
        });
        assertEquals(1, registered.size());
        registered.get(0).controllerRemoved(new ControllerEvent(null));
        registered.get(0).controllerAdded(new ControllerEvent(null));
        assertEquals(List.of("2 removed", "1 added", "2 added"), log);
    }
}
