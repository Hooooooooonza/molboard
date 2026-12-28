package molboard;

import javax.swing.SwingUtilities;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Work done behind the window for something that keeps changing: one job runs at a time and only the last one asked for counts. */
final class Latest<T> {
    private static final ExecutorService POOL = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "background");
        t.setDaemon(true);
        t.setPriority(Thread.NORM_PRIORITY - 1);
        return t;
    });

    private Runnable next;
    private boolean running;

    /** Call from the window thread; the result comes there too. The job must not touch anything the window is changing. */
    void ask(Supplier<T> job, Consumer<T> done) {
        next = () -> POOL.execute(() -> {
            T v = null;
            try {
                v = job.get();
            } catch (RuntimeException | StackOverflowError e) {
                System.err.println("Background work failed: " + e);
            }
            T result = v;
            SwingUtilities.invokeLater(() -> {
                running = false;
                if (next != null) start();
                else if (result != null) done.accept(result);
            });
        });
        if (!running) start();
    }

    private void start() {
        Runnable r = next;
        next = null;
        running = true;
        r.run();
    }
}
