package org.m1132print;

/** Main-thread selection. Only a pending request can publish or clear the loading indicator. */
final class PreviewRequests {
    private long generation;
    private int pending = -1;

    long start(int index) {
        pending = index;
        return ++generation;
    }

    boolean current(long token) {
        return pending >= 0 && token == generation;
    }

    int target(int shown) {
        return pending >= 0 ? pending : shown;
    }

    void finish(long token) {
        if (current(token)) pending = -1;
    }

    void cancel() {
        pending = -1;
    }
}
