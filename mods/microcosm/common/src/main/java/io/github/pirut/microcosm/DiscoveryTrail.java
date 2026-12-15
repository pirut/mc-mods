package io.github.pirut.microcosm;

import java.util.HashSet;
import java.util.Set;
import javax.annotation.Nullable;

/** Per visit, on the server thread. Only vanilla advancement progress survives a visit. */
final class DiscoveryTrail {
    static final int SAMPLE_TICKS = 5;
    private static final int SETTLE = 20 / SAMPLE_TICKS, QUIET = 140 / SAMPLE_TICKS;
    private final Set<String> surveyed = new HashSet<>();
    private final Set<String> announced = new HashSet<>();
    private String candidate, first;
    private int samples, quiet, missing;
    private boolean crossed, helped;

    enum Cue { NONE, ARRIVAL, LANDSCAPE, RESCUE }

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
                quiet = QUIET;
                return Cue.RESCUE;
            }
        }
        if (quiet > 0 || samples < SETTLE || !announced.add(candidate)) return Cue.NONE;
        quiet = QUIET;
        return announced.size() == 1 ? Cue.ARRIVAL : Cue.LANDSCAPE;
    }
}
