package io.github.pirut.microcosm;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReferenceArray;
import javax.annotation.Nullable;

/**
 * Where the small world of each part of the normal world is kept. The small world is real blocks, 128 to a block of the
 * normal world each way, far too many to keep one whole copy of the world: so the hidden zone of a Cubic world (block X
 * {@link MicroSpace#ZONE_MIN_X} and beyond) is cut into <em>slots</em>, and a slot is given to a piece of the normal
 * world (a <em>sector</em>, {@link #SPAN} blocks wide and {@link #SPAN_Y} high, at any height and any distance) the
 * first time anyone shrinks in or near it. Which sector has which slot is kept with the world.
 *
 * <p>A sector is given the slot beside its neighbour's wherever that slot is free, so the small world of a whole
 * countryside is one unbroken piece of real blocks, however far it grows: a small player walks from sector to sector
 * as they walk anywhere. Only where two such pieces that began far apart grow into each other, and between a sector
 * and the one above or below it, is there an edge; a player who crosses one is handed over (see {@code Shrinking}).
 *
 * <p>Places in the small world are spoken of in two ways: <em>real</em>, the block of the hidden zone, and
 * <em>in place</em>, the normal world's own position times 128 (what {@link InPlace} and the terrain use). Plain
 * arithmetic and a table, no Minecraft classes.
 */
public final class Slots {
    /** Small blocks across a slot, and its power of two. */
    public static final int SHIFT = 18, SIZE = 1 << SHIFT;
    /** Normal blocks across a slot and up it: the whole height of a Cubic world is one slot high. */
    public static final int SPAN = SIZE / MicroSpace.SCALE, SPAN_Y = 256;
    /** Normal blocks across a sector: all of its slot. (Slots once shared a margin with their neighbours.) */
    public static final int MARGIN = 0, CORE = SPAN;
    /** Normal blocks up a sector, and how far under a multiple of it sectors start: so the heights -64 to 191 are one sector. */
    public static final int CORE_Y = SPAN_Y, MARGIN_Y = 64;
    /** The lowest block of a Cubic world: every slot starts there. */
    public static final int FLOOR = -16384;
    /** Slots along X and Z, and the real block Z of the first. */
    public static final int COUNT_X = 48, COUNT_Z = 224, MIN_Z = -(COUNT_Z / 2) << SHIFT;
    public static final int COUNT = COUNT_X * COUNT_Z;
    /** A client's copy of the slots of the world it is in, as the server told them. */
    public static final Slots CLIENT = new Slots(null);
    private static final String FILE = "microcosm-slots.txt";

    /** One slot and the sector it was given to. */
    public record Slot(int index, int sx, int sy, int sz) {
        /** The real block the slot starts at. */
        public int originX() { return MicroSpace.ZONE_MIN_X + (index % COUNT_X << SHIFT); }
        public int originZ() { return MIN_Z + (index / COUNT_X << SHIFT); }
        /** The lowest normal block the slot holds, margins and all. */
        public int baseX() { return sx * CORE - MARGIN; }
        public int baseY() { return sy * CORE_Y - MARGIN_Y; }
        public int baseZ() { return sz * CORE - MARGIN; }

        /** A real block as a small block in place. */
        public int ix(int realX) { return realX - originX() + baseX() * MicroSpace.SCALE; }
        public int iy(int realY) { return realY - FLOOR + baseY() * MicroSpace.SCALE; }
        public int iz(int realZ) { return realZ - originZ() + baseZ() * MicroSpace.SCALE; }
        /** A small block in place as a real block of this slot. */
        public int realX(int ix) { return ix - baseX() * MicroSpace.SCALE + originX(); }
        public int realY(int iy) { return iy - baseY() * MicroSpace.SCALE + FLOOR; }
        public int realZ(int iz) { return iz - baseZ() * MicroSpace.SCALE + originZ(); }

        /** An exact point of the normal world as a point of this slot, and back. */
        public double toRealX(double normalX) { return originX() + (normalX - baseX()) * MicroSpace.SCALE; }
        public double toRealY(double normalY) { return FLOOR + (normalY - baseY()) * MicroSpace.SCALE; }
        public double toRealZ(double normalZ) { return originZ() + (normalZ - baseZ()) * MicroSpace.SCALE; }
        public double toNormalX(double realX) { return (realX - originX()) / MicroSpace.SCALE + baseX(); }
        public double toNormalY(double realY) { return (realY - FLOOR) / MicroSpace.SCALE + baseY(); }
        public double toNormalZ(double realZ) { return (realZ - originZ()) / MicroSpace.SCALE + baseZ(); }

        /** The normal block a real block lies in. */
        public int normalX(int realX) { return (realX - originX() >> MicroSpace.SHIFT) + baseX(); }
        public int normalY(int realY) { return (realY - FLOOR >> MicroSpace.SHIFT) + baseY(); }
        public int normalZ(int realZ) { return (realZ - originZ() >> MicroSpace.SHIFT) + baseZ(); }

        /** Whether a normal block is in the slot at all, margins and all. */
        public boolean holds(int nx, int ny, int nz) {
            return nx >= baseX() && nx < baseX() + SPAN && ny >= baseY() && ny < baseY() + SPAN_Y && nz >= baseZ() && nz < baseZ() + SPAN;
        }

        /** The slot's place in the grid of slots. */
        public int gridX() { return index % COUNT_X; }
        public int gridZ() { return index / COUNT_X; }
    }

    public static int sectorX(int normalX) { return Math.floorDiv(normalX, CORE); }
    public static int sectorY(int normalY) { return Math.floorDiv(normalY + MARGIN_Y, CORE_Y); }

    public static int sectorZ(int normalZ) { return Math.floorDiv(normalZ, CORE); }

    private static long key(int sx, int sy, int sz) { return ((long) sx & 0x1FFFFF) << 42 | ((long) sy & 0xFFFFF) << 22 | ((long) sz & 0x3FFFFF); }

    /** The slot index a real block column lies in, or -1 outside the slots. */
    public static int indexAt(int realX, int realZ) {
        int x = realX - MicroSpace.ZONE_MIN_X >> SHIFT, z = realZ - MIN_Z >> SHIFT;
        return realX < MicroSpace.ZONE_MIN_X || x >= COUNT_X || z < 0 || z >= COUNT_Z ? -1 : z * COUNT_X + x;
    }

    private final AtomicReferenceArray<Slot> byIndex = new AtomicReferenceArray<>(COUNT);
    private final ConcurrentHashMap<Long, Slot> bySector = new ConcurrentHashMap<>();
    @Nullable private final Path file;
    private volatile boolean dirty;
    /** Counts every slot given out: those who tell others of the slots tell again when it moves. */
    private volatile int version;

    public Slots(@Nullable Path folder) { this.file = folder == null ? null : folder.resolve(FILE); }

    /** The slots of a world, read from its folder. */
    public static Slots load(Path folder) {
        Slots slots = new Slots(folder);
        try {
            if (Files.exists(slots.file)) for (String line : Files.readAllLines(slots.file)) {
                String[] parts = line.trim().split(" ");
                if (parts.length == 4) slots.put(new Slot(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), Integer.parseInt(parts[2]), Integer.parseInt(parts[3])));
            }
        } catch (IOException | RuntimeException failure) {
            Microcosm.LOGGER.error("Could not read the small world's slots from {}", slots.file, failure);
        }
        slots.dirty = false;
        return slots;
    }

    public synchronized void save() {
        if (!dirty || file == null) return;
        List<String> lines = new ArrayList<>();
        for (Slot slot : bySector.values()) lines.add(slot.index + " " + slot.sx + " " + slot.sy + " " + slot.sz);
        try {
            Files.createDirectories(file.getParent());
            Files.write(file, lines);
            dirty = false;
        } catch (IOException failure) {
            Microcosm.LOGGER.error("Could not save the small world's slots to {}", file, failure);
        }
    }

    /** Takes a slot as told by the server (a client's table) or read from the world. */
    public synchronized void put(Slot slot) {
        if (slot.index < 0 || slot.index >= COUNT) return;
        byIndex.set(slot.index, slot);
        bySector.put(key(slot.sx, slot.sy, slot.sz), slot);
        dirty = true;
        version++;
    }

    public int version() { return version; }

    /** Every slot given out, four numbers each: index and sector. */
    public int[] all() {
        List<Slot> list = new ArrayList<>(bySector.values());
        int[] out = new int[list.size() * 4];
        for (int i = 0; i < list.size(); i++) {
            Slot slot = list.get(i);
            out[i * 4] = slot.index; out[i * 4 + 1] = slot.sx; out[i * 4 + 2] = slot.sy; out[i * 4 + 3] = slot.sz;
        }
        return out;
    }

    public void told(int[] all) {
        for (int i = 0; i + 3 < all.length; i += 4) {
            Slot slot = new Slot(all[i], all[i + 1], all[i + 2], all[i + 3]);
            if (!slot.equals(byIndex.get(slot.index))) put(slot);
        }
    }

    /** The slot a real block column lies in, or null where no sector has that slot. Any thread. */
    public @Nullable Slot atReal(int realX, int realZ) {
        int index = indexAt(realX, realZ);
        return index < 0 ? null : byIndex.get(index);
    }

    /** The slot of the sector a normal block is in, or null when it has none yet. Any thread. */
    public @Nullable Slot of(int normalX, int normalY, int normalZ) {
        return bySector.get(key(sectorX(normalX), sectorY(normalY), sectorZ(normalZ)));
    }

    /** The slot of a sector, or null when it has none yet. Any thread. */
    public @Nullable Slot ofSector(int sx, int sy, int sz) { return bySector.get(key(sx, sy, sz)); }

    /**
     * Whether a slot's side runs straight on into the small world of the sector beside it: {@code dx}, {@code dz} is
     * which side (one of them -1 or 1, the other 0). Where it does not, the slot ends in a wall there.
     */
    public boolean joined(Slot slot, int dx, int dz) {
        int gx = slot.gridX() + dx, gz = slot.gridZ() + dz;
        if (gx < 0 || gx >= COUNT_X || gz < 0 || gz >= COUNT_Z) return false;
        Slot beside = byIndex.get(gz * COUNT_X + gx);
        return beside != null && beside.sx == slot.sx + dx && beside.sz == slot.sz + dz && beside.sy == slot.sy;
    }

    /** The slot of the sector a normal block is in, given out now if it had none. Null when every slot is taken. */
    public synchronized @Nullable Slot give(int normalX, int normalY, int normalZ) {
        return giveSector(sectorX(normalX), sectorY(normalY), sectorZ(normalZ));
    }

    /** How far, in slots, a piece of the small world that starts afresh is put from every slot in use: room for both to grow. */
    private static final int APART = 6;

    public synchronized @Nullable Slot giveSector(int sx, int sy, int sz) {
        Slot slot = bySector.get(key(sx, sy, sz));
        if (slot != null) return slot;
        int index = -1;
        // Beside a neighbour that has a slot, where that slot's own neighbour is free: the small world runs on unbroken.
        for (int side = 0; side < 4 && index < 0; side++) {
            int dx = side == 0 ? -1 : side == 1 ? 1 : 0, dz = side == 2 ? -1 : side == 3 ? 1 : 0;
            Slot beside = bySector.get(key(sx + dx, sy, sz + dz));
            if (beside == null) continue;
            int gx = beside.gridX() - dx, gz = beside.gridZ() - dz;
            if (gx >= 0 && gx < COUNT_X && gz >= 0 && gz < COUNT_Z && byIndex.get(gz * COUNT_X + gx) == null) index = gz * COUNT_X + gx;
        }
        // Else a place of its own, far from every slot in use; else any free slot at all.
        for (int apart = APART; apart >= 0 && index < 0; apart -= 3) {
            for (int gz = apart; gz < COUNT_Z - apart && index < 0; gz += Math.max(1, apart)) for (int gx = apart; gx < COUNT_X - apart && index < 0; gx += Math.max(1, apart)) {
                if (free(gx, gz, apart)) index = gz * COUNT_X + gx;
            }
        }
        if (index < 0) return null;
        slot = new Slot(index, sx, sy, sz);
        put(slot);
        return slot;
    }

    private boolean free(int gx, int gz, int apart) {
        for (int z = gz - apart; z <= gz + apart; z++) for (int x = gx - apart; x <= gx + apart; x++) {
            if (x >= 0 && x < COUNT_X && z >= 0 && z < COUNT_Z && byIndex.get(z * COUNT_X + x) != null) return false;
        }
        return true;
    }
}
