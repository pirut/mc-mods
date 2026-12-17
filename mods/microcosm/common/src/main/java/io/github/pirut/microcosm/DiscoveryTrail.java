package io.github.pirut.microcosm;

import java.util.HashSet;
import java.util.Set;
import javax.annotation.Nullable;

/** Per visit, on the server thread. Only vanilla advancement progress survives a visit. */
final class DiscoveryTrail {
    static final int SAMPLE_TICKS = 5;
    private static final int SETTLE = 20 / SAMPLE_TICKS, QUIET = 140 / SAMPLE_TICKS;
    private static final int ACTION_BAR = 60 / SAMPLE_TICKS;
    private final Set<String> surveyed = new HashSet<>();
    private final Set<String> announced = new HashSet<>();
    private String candidate, first;
    private int samples, quiet, missing;
    private boolean crossed, helped;
    private Cue pending = Cue.NONE;

    enum Cue { NONE, ARRIVAL, LANDSCAPE, RESCUE, GEAR, HIGH_LIFT, MAX_LIFT, PRISM_WAKE }

    /** Vanilla just granted this bit. Removing it reconstructs the previous rank without a second read. */
    void stamped(int index, long seen) {
        long before = seen & ~(1L << index);
        if (before == seen) return;
        if (before == 0) {
            if (announced.isEmpty() && quiet == 0) pending = Cue.GEAR;
            return;
        }
        int rank = SailProgress.rank(seen);
        if (rank > SailProgress.rank(before)) {
            // An unlock can replace its own landscape announcement, never a later one or the first landing.
            if (!announced.isEmpty()) announced.add(candidate);
            pending = switch (rank) {
                case 1 -> Cue.HIGH_LIFT;
                case 2 -> Cue.MAX_LIFT;
                case 3 -> Cue.PRISM_WAKE;
                default -> Cue.NONE;
            };
        }
    }

    void dismissGear() {
        if (pending == Cue.GEAR) pending = Cue.NONE;
    }

    void prompt() {
        dismissGear();
        // A prompt can arrive just before sample() decrements quiet in this same tick.
        quiet = QUIET + 1;
    }

    /** Missing or out-of-range slots are never discoveries. Looking around must not allocate a slot. */
    static @Nullable Slots.Slot slotAt(Slots slots, int x, int y, int z) {
        Slots.Slot slot = slots.atReal(x, z);
        if (slot == null) return null;
        int nx = slot.normalX(x), ny = slot.normalY(y), nz = slot.normalZ(z);
        return slot.holds(nx, ny, nz) && MicroSpace.covers(nx, ny, nz) ? slot : null;
    }

    /** True just once, on a second distinct, settled landscape, even when the action bar is quiet. */
    boolean sample(@Nullable String name) {
        if (quiet > 0) quiet--;
        if (name == null || !name.equals(candidate)) {
            dismissGear();
            candidate = name;
            samples = 0;
        }
        if (name == null || samples >= SETTLE) return false;
        samples++;
        if (samples < SETTLE) return false;
        if (first == null) first = name;
        if (crossed || first.equals(name)) return false;
        crossed = true;
        return true;
    }

    @Nullable String settled() { return samples >= SETTLE ? candidate : null; }

    /** A survey can happen during quiet time, rescue, or after the original crossing milestone. */
    @Nullable String survey(boolean fireResistant) {
        String name = settled();
        if (name == null || ("lava".equals(name) && !fireResistant)) return null;
        return surveyed.add(name) ? name : null;
    }

    /** A lost ray takes priority. Never queue a place name that may be stale by the time it can be shown. */
    Cue cue(boolean survival, boolean hasRay) {
        if (!helped) {
            missing = !survival || hasRay ? 0 : missing + 1;
            if (missing >= SETTLE) {
                helped = true;
                pending = Cue.NONE;
                quiet = QUIET;
                return Cue.RESCUE;
            }
        }
        // Leave the first landing and any live action bar visible for its full three seconds.
        if (pending != Cue.NONE && !announced.isEmpty() && quiet <= QUIET - ACTION_BAR) {
            Cue reward = pending;
            pending = Cue.NONE;
            if (reward != Cue.GEAR) quiet = QUIET;
            return reward;
        }
        if (quiet > 0 || samples < SETTLE || !announced.add(candidate)) return Cue.NONE;
        quiet = QUIET;
        return announced.size() == 1 ? Cue.ARRIVAL : Cue.LANDSCAPE;
    }
}
