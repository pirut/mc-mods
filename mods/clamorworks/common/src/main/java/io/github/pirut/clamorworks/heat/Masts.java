package io.github.pirut.clamorworks.heat;

import io.github.pirut.clamorworks.core.plate.Plate;
import io.github.pirut.clamorworks.core.plate.Tuning;
import io.github.pirut.clamorworks.world.Spot;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * The tuning masts that are running. A mast says so once a second, a machine asks once a second who is near; a mast that has been
 * silent for two seconds is forgotten, so breaking, unloading and power cuts need no care. Server thread only.
 */
public final class Masts {
    /** Masts are heard this far up and down. */
    private static final int HIGH = 6;
    private static final int SILENT = 45;
    private static final Map<ServerLevel, Long2ObjectOpenHashMap<Mast>> ALL = new IdentityHashMap<>();

    private static final class Mast {
        BlockPos pos;
        List<Plate> plates = List.of();
        long said;
        int asked, tuned;
    }

    /** From a mast, every 20 ticks while it has power. Returns how many machines took its tuning since the last time. */
    public static int say(ServerLevel level, BlockPos pos, List<Plate> plates) {
        Mast m = ALL.computeIfAbsent(level, l -> new Long2ObjectOpenHashMap<>()).computeIfAbsent(Spot.key(pos), k -> new Mast());
        m.pos = pos;
        m.plates = plates;
        m.said = level.getGameTime();
        m.tuned = m.asked;
        m.asked = 0;
        return m.tuned;
    }

    /** Whether a mast reaches a machine with this radius. Both sides: the mast's screen shows who is near. */
    public static boolean reaches(BlockPos mast, BlockPos machine, int radius) {
        int reach = Tuning.REACH + 1 + radius;
        return Math.abs(mast.getX() - machine.getX()) <= reach && Math.abs(mast.getZ() - machine.getZ()) <= reach && Math.abs(mast.getY() - machine.getY()) <= HIGH;
    }

    /** The plates of every mast that reaches a machine. */
    static List<List<Plate>> around(ServerLevel level, BlockPos pos, int radius) {
        Long2ObjectOpenHashMap<Mast> here = ALL.get(level);
        if (here == null || here.isEmpty()) return List.of();
        long now = level.getGameTime();
        List<List<Plate>> out = null;
        boolean old = false;
        for (Mast m : here.values()) {
            if (Math.abs(now - m.said) > SILENT) {
                old = true;
                continue;
            }
            if (!reaches(m.pos, pos, radius)) continue;
            m.asked++;
            if (m.plates.isEmpty()) continue;
            if (out == null) out = new ArrayList<>(2);
            out.add(m.plates);
        }
        if (old) here.values().removeIf(m -> Math.abs(now - m.said) > SILENT);
        return out == null ? List.of() : out;
    }

    static void clear() {
        ALL.clear();
    }

    private Masts() {}
}
