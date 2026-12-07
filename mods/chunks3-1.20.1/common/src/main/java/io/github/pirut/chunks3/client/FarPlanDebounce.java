package io.github.pirut.chunks3.client;

/**
 * When a zoomed view's changes plan again. Zooming in (or zooming further) plans at the next tick, so what the view
 * looks at is asked for first. A pan while zoomed planned at every tick it turned too, and each plan goes over every
 * held column and the whole view (see {@code FarRenderer#plan}); a pan now plans at once if the last plan is
 * {@code every} ticks old, else once it is, so a steady pan plans every {@code every} ticks and its last turn is
 * always planned for.
 */
final class FarPlanDebounce {
    private final int every;
    private int last = Integer.MIN_VALUE / 2;
    private boolean pending, now;

    FarPlanDebounce(int every) { this.every = Math.max(1, every); }

    /** The zoomed view changed at this tick; {@code started} if it zoomed in or further, not only turned or moved. */
    void changed(boolean started) {
        if (started) now = true;
        else pending = true;
    }

    /** Whether the view's changes want a plan at {@code tick}. */
    boolean due(int tick) { return now || pending && tick - last >= every; }

    /** A plan ran at {@code tick}, for whatever reason, and took in every change so far. */
    void planned(int tick) {
        last = tick;
        now = pending = false;
    }

    /** Forgets a change waiting, as when the view is no longer zoomed. */
    void cancel() { now = pending = false; }
}
