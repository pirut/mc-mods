package io.github.pirut.chunks3.util;

import java.util.function.Supplier;
import javax.annotation.Nullable;

/**
 * Holds at most one of something made on first use and closed once, with one lock over both: two threads asking at
 * once get the same one, and once {@link #close} has run nothing is made again, however late a caller asks. Any thread.
 */
public final class ClosableSlot<T extends AutoCloseable> {
    @Nullable private T current;
    private boolean closed;
    private int made;

    /** The one held, made with {@code make} if there is none yet; null once closed. */
    @Nullable public synchronized T get(Supplier<? extends T> make) {
        if (closed) return null;
        if (current == null) {
            current = make.get();
            made++;
        }
        return current;
    }

    /** The one held, if any, without making one. */
    @Nullable public synchronized T peek() { return closed ? null : current; }

    /** Closes the one held, if any, and makes sure none is made again. */
    public synchronized void close() {
        if (closed) return;
        closed = true;
        T held = current;
        current = null;
        if (held != null) {
            try { held.close(); }
            catch (Exception failure) { throw new IllegalStateException("could not close " + held, failure); }
        }
    }

    public synchronized boolean closed() { return closed; }

    /** How many were ever made: at most one. */
    public synchronized int made() { return made; }
}
