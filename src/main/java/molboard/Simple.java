package molboard;

import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/** Small Swing helpers. */
final class Simple {
    /** Refreshes a popup menu just before it is shown. */
    record OnOpen(Runnable r) implements javax.swing.event.PopupMenuListener {
        public void popupMenuWillBecomeVisible(javax.swing.event.PopupMenuEvent e) {
            r.run();
        }

        public void popupMenuWillBecomeInvisible(javax.swing.event.PopupMenuEvent e) { }

        public void popupMenuCanceled(javax.swing.event.PopupMenuEvent e) { }
    }

    record OnChange(Runnable r) implements DocumentListener {
        public void insertUpdate(DocumentEvent e) {
            r.run();
        }

        public void removeUpdate(DocumentEvent e) {
            r.run();
        }

        public void changedUpdate(DocumentEvent e) {
            r.run();
        }
    }
}
