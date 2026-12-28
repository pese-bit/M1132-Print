package android.os;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class Handler {
    private static final List<Runnable> DELAYED =
            Collections.synchronizedList(new ArrayList<Runnable>());

    public Handler() {}
    public Handler(Looper looper) {}

    public boolean post(Runnable runnable) {
        runnable.run();
        return true;
    }

    public boolean postDelayed(Runnable runnable, long delayMillis) {
        DELAYED.add(runnable);
        return true;
    }

    public void removeCallbacks(Runnable runnable) {
        DELAYED.remove(runnable);
    }

    /** Test-only: fires the currently scheduled delayed callbacks once. */
    public static void runDelayed() {
        List<Runnable> snapshot;
        synchronized (DELAYED) {
            snapshot = new ArrayList<>(DELAYED);
            DELAYED.clear();
        }
        for (Runnable r : snapshot) r.run();
    }

    public static int pendingDelayed() {
        return DELAYED.size();
    }
}
