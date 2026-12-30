package molboard;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLightLaf;

import javax.swing.*;
import java.io.File;

public final class Main {
    public static void main(String[] args) throws Exception {
        if (args.length == 1 && args[0].equals("--install-naming")) {
            Namer.install(System.out::println);
            return;
        }
        if (Updater.handOver(args)) System.exit(0);
        java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(Dialogs::buttonKeys);
        // Gives the window a proper name in the task bar.
        try {
            var tk = java.awt.Toolkit.getDefaultToolkit();
            var f = tk.getClass().getDeclaredField("awtAppClassName");
            f.setAccessible(true);
            f.set(tk, "molboard");
        } catch (ReflectiveOperationException | RuntimeException e) {
            // cosmetic only
        }
        Swipe.install();
        SwingUtilities.invokeLater(() -> {
            theme();
            MainWindow w = new MainWindow();
            w.setVisible(true);
            Updater.started();
            w.canvas.requestFocusInWindow();
            for (String a : args) w.open(new File(a).getAbsoluteFile());
            w.recover();
            if (Settings.updates) w.checkUpdates(false);
        });
    }

    static void theme() {
        java.util.Map<String, String> m = java.util.Map.of("@accentColor", "#0F8B8D", "defaultFont", "13 SansSerif");
        com.formdev.flatlaf.FlatLaf.setGlobalExtraDefaults(m);
        if (Settings.dark) FlatDarkLaf.setup();
        else FlatLightLaf.setup();
    }
}
