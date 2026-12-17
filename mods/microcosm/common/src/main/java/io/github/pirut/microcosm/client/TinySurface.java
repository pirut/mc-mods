package io.github.pirut.microcosm.client;

import io.github.pirut.microcosm.InPlace;
import io.github.pirut.microcosm.MicroSpace;
import io.github.pirut.microcosm.gen.Cells;
import io.github.pirut.microcosm.gen.MicroTerrain;
import it.unimi.dsi.fastutil.ints.Int2ByteOpenHashMap;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;

/** The same rising ground under miniature players and the foundations of their builds. */
public final class TinySurface {
    // One cache per block space. A tower needs just one terrain sample, even across frames.
    private final Int2ByteOpenHashMap feet = new Int2ByteOpenHashMap();
    private MicroTerrain source;
    private int epoch, layer;

    TinySurface() {}

    // Keep the top of a tall build with its base when it crosses into another block space.
    // The search crosses only open spaces and never goes beyond the range of the models.
    private static int groundSpace(MicroTerrain terrain, int x, int y, int z) {
        int bottom = Math.max(MicroSpace.PLACE_MIN_Y, y - TinyBuilds.KEPT);
        while (y > bottom) {
            Cells.Kind below = terrain.cells().at(x, y - 1, z).kind();
            if (below != Cells.Kind.AIR && below != Cells.Kind.PLANT) break;
            y--;
        }
        return y;
    }

    /** Height of the first block above the natural ground, in small blocks from the space's base. */
    private static int foot(MicroTerrain terrain, int mx, int y, int mz) {
        int base = MicroSpace.microY(y);
        int ground = terrain.groundY(mx, mz, base + 1);
        if (ground == Integer.MIN_VALUE) return InPlace.RELIEF;
        return Math.clamp(ground + 1 - base + InPlace.RELIEF, 0, InPlace.RELIEF);
    }

    /** The normal block hides the ground until it rises past its top. */
    static double sink(int foot, double rise) {
        return Math.min(foot, InPlace.RELIEF - rise * MicroSpace.SCALE);
    }

    double columnSink(@Nullable MicroTerrain terrain, int x, int y, int z, int local, double rise) {
        if (terrain == null) return sink(InPlace.RELIEF, rise);
        // Resolve wrapped coordinates from the build. near() reuses the same view as the camera moves.
        terrain = terrain.near(x, z);
        if (source != terrain || epoch != terrain.cells().epoch()) {
            feet.clear();
            source = terrain;
            epoch = terrain.cells().epoch();
            layer = groundSpace(terrain, x, y, z);
        }
        int column = local & 0x3fff;
        int foot = feet.getOrDefault(column, (byte) -1);
        if (foot < 0) {
            foot = foot(terrain, MicroSpace.microX(x) + (column & 127), layer, MicroSpace.microZ(z) + (column >> 7));
            feet.put(column, (byte) foot);
        }
        return sink(foot, rise);
    }

    /** Normal-world Y as drawn this frame, for a moving speck or a camera looking at its build. */
    public static double displayY(double x, double y, double z) {
        var level = Minecraft.getInstance().level;
        MicroTerrain terrain = InPlace.terrain(level);
        double rise = MiniWorlds.rise();
        if (terrain != null) {
            double support = TinyBuilds.support(level, terrain, x, y, z, rise);
            if (!Double.isNaN(support)) return y - support / MicroSpace.SCALE;
        }
        return displayY(terrain, x, y, z, rise);
    }

    static double displayY(@Nullable MicroTerrain terrain, double x, double y, double z, double rise) {
        if (terrain == null) return y - sink(InPlace.RELIEF, rise) / MicroSpace.SCALE;
        int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
        terrain = terrain.near(bx, bz);
        int layer = groundSpace(terrain, bx, (int) Math.floor(y), bz);
        int foot = foot(terrain, MicroSpace.ORIGIN_X + MicroSpace.small(x), layer, MicroSpace.small(z));
        return y - sink(foot, rise) / MicroSpace.SCALE;
    }
}
