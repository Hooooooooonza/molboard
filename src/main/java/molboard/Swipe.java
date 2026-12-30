package molboard;

import java.awt.*;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;

/**
 * Sideways scrolling with two fingers on a touchpad or with a tilting wheel. Windows and macOS report it as a wheel with
 * Shift, on Linux Java takes it for the mouse buttons 4 and 5. There it is turned into the same wheel with Shift, for all windows.
 */
final class Swipe {
    private Swipe() {}

    static void install() {
        Toolkit t = Toolkit.getDefaultToolkit();
        // Elsewhere the buttons 4 and 5 are real ones at the side of the mouse; here those are 6 and 7.
        if (!t.getClass().getName().equals("sun.awt.X11.XToolkit")) return;
        t.getSystemEventQueue().push(new EventQueue() {
            @Override
            protected void dispatchEvent(AWTEvent e) {
                AWTEvent n = translate(e);
                if (n != null) super.dispatchEvent(n);
            }
        });
    }

    /** The event to handle instead of the given one, null for none. */
    static AWTEvent translate(AWTEvent a) {
        if (!(a instanceof MouseEvent e) || e instanceof MouseWheelEvent || e.getButton() != 4 && e.getButton() != 5) return a;
        if (e.getID() != MouseEvent.MOUSE_PRESSED && e.getID() != MouseEvent.MOUSE_RELEASED && e.getID() != MouseEvent.MOUSE_CLICKED) return a;
        // With Ctrl the wheel zooms, which has no sideways.
        if (e.getID() != MouseEvent.MOUSE_PRESSED || e.isControlDown()) return null;
        int keys = e.getModifiersEx() & (InputEvent.ALT_DOWN_MASK | InputEvent.META_DOWN_MASK | InputEvent.BUTTON1_DOWN_MASK);
        return new MouseWheelEvent(e.getComponent(), MouseEvent.MOUSE_WHEEL, e.getWhen(), keys | InputEvent.SHIFT_DOWN_MASK, e.getX(), e.getY(),
                e.getXOnScreen(), e.getYOnScreen(), 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, e.getButton() == 4 ? -1 : 1);
    }

    /** Keeps scrolling in one direction: fingers never move quite straight and the page would shake. */
    static final class Lock {
        private boolean sideways;
        private long last = Long.MIN_VALUE / 2;
        private double against;

        /** Should this movement be followed? */
        boolean allows(boolean side, double amount, long when) {
            if (side != sideways && when - last < 250) {
                against += Math.abs(amount);
                if (against < 2.5) return false;
            }
            sideways = side;
            last = when;
            against = 0;
            return true;
        }
    }
}
