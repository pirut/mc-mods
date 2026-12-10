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
 * normal world each way, far too many to keep one whole copy of the world: so the hidden zone of a Cubic world (the bands
 * north and south that the world's own generator leaves free, see {@link #layout}) is cut into <em>slots</em>, and a slot is given to a piece of the normal
 * world the first time anyone shrinks there. A slot holds a piece {@link #SPAN} blocks wide and {@link #SPAN_Y} high,
 * at any height and any distance: its middle (the <em>sector</em>, {@link #CORE} wide and {@link #CORE_Y} high) is its
 * own, and the rest is a margin it shares with the slots of the sectors beside it, so a small player near the edge of
 * a sector sees and stands on what lies beyond it. Which sector has which slot is kept with the world.
 *
 * <p>Places in the small world are spoken of in two ways: <em>real</em>, the block of the hidden zone, and
 * <em>in place</em>, the normal world's own position times 128 (what {@link InPlace} and the terrain use), which is
 * the same for a small block whichever slot it is seen through. Plain arithmetic and a table, no Minecraft classes.
 */
public final class Slots {
    /** Small blocks across a slot, and its power of two. */
    public static final int SHIFT = 18, SIZE = 1 << SHIFT;
    /** Normal blocks across a slot and up it: the whole height of a Cubic world is one slot high. */
    public static final int SPAN = SIZE / MicroSpace.SCALE, SPAN_Y = 256;
    /** Normal blocks across a sector and the margin on each side of it. A multiple of 128 each: far terrain lines up. */
    public static final int MARGIN = 128, CORE = SPAN - 2 * MARGIN;
    /** Normal blocks up a sector, and the margin under and over it. */
    public static final int CORE_Y = 128, MARGIN_Y = 64;
    /** The lowest block of a Cubic world: every slot starts there. */
    public static final int FLOOR = -16384;
    /**
     * Slots along X, in every row: from the world's edge in the west to its edge in the east (the last slot ends at
     * block 29,884,416, short of vanilla's border at 29,999,984).
     */
    public static final int COUNT_X = 228;
    /** The real block X and Z no slot goes past, either way. */
    public static final int EDGE = COUNT_X / 2 << SHIFT;
    /** The most slots any layout has: rows from the nearest a zone can start out to the edge, north and south. */
    private static final int MOST = COUNT_X * 2 * (COUNT_X / 2);

    /**
     * Where the slots lie in a world: the world's zone starts {@code zoneStart} blocks north and south of Z 0, the
     * first row of slots {@code start} blocks out (the first multiple of a slot's size in the zone), and there are
     * {@code rows} rows each way.
     */
    private record Layout(int zoneStart, int start, int rows) {
        static Layout of(int zoneStart) {
            if (zoneStart <= 0) throw new IllegalArgumentException("The hidden zone starts north and south of Z 0, not at " + zoneStart);
            long start = ((long) zoneStart + SIZE - 1 >> SHIFT) << SHIFT;
            return new Layout(zoneStart, (int) Math.min(start, EDGE), (int) Math.max(0, EDGE - start >> SHIFT));
        }
    }

    /** As a Cubic world has it when its generator says nothing else: the zone from Z 16,777,216 out. */
    public static final int DEFAULT_ZONE_START = 1 << 24;
    private static volatile Layout layout = Layout.of(DEFAULT_ZONE_START);

    /**
     * Lays the slots out in a world's hidden zone: the bands of every column whose block Z is {@code zoneStart} or
     * more from Z 0, north and south (Chunks3's {@code CubeGenerator.zoneArea().minAbsZ()} for the world's own
     * generator, so a world that reaches further than most, such as an Earth, keeps its small world past its own
     * edge). The server says it when the world opens, before its table is read, and tells its clients.
     *
     * <p>Slots fill the bands row by row going out from the zone's start, north and south by turns, and within a row
     * from X 0 out, east and west by turns: so a slot's number means the same place however far the rows go, and the
     * first slots given out are the nearest to X 0. Numbers do depend on where the zone starts: a table kept under
     * another start is not this layout's (see {@link #load}).
     */
    public static void layout(int zoneStart) {
        Layout next = Layout.of(zoneStart);
        if (next.equals(layout)) return;
        layout = next;
        // What a client was told of another world's slots is of no use in this one.
        CLIENT.clear();
    }

    /** Block Z, north and south of 0, where the hidden zone starts. */
    public static int zoneStart() { return layout.zoneStart; }
    /** Block Z, north and south of 0, where the first row of slots starts. */
    public static int rowStart() { return layout.start; }
    /** Rows of slots in each band, and slots in all. */
    public static int rows() { return layout.rows; }
    public static int count() { return layout.rows * 2 * COUNT_X; }

    /** Whether a block Z lies in the hidden zone. */
    public static boolean inZone(double z) {
        int start = layout.zoneStart;
        return z >= start || z < -start;
    }

    /** The real block a slot starts at. */
    public static int originX(int index) {
        int column = index % COUNT_X;
        return ((column & 1) == 0 ? column >> 1 : -(column + 1 >> 1)) << SHIFT;
    }

    public static int originZ(int index) {
        int band = index / COUNT_X, row = band >> 1, start = layout.start;
        return (band & 1) == 0 ? start + (row << SHIFT) : -start - (row + 1 << SHIFT);
    }
    /** A client's copy of the slots of the world it is in, as the server told them. */
    public static final Slots CLIENT = new Slots(null);
    private static final String FILE = "microcosm-slots.txt";

    /** One slot and the sector it was given to. */
    public record Slot(int index, int sx, int sy, int sz) {
        /** The real block the slot starts at. */
        public int originX() { return Slots.originX(index); }
        public int originZ() { return Slots.originZ(index); }
        /** The lowest normal block the slot holds, margins and all. */
        public int baseX() { return sx * CORE - MARGIN; }
        public int baseY() { return (sy - 1) * CORE_Y; }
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

        /**
         * Whether a point of the normal world is well inside what the slot holds: no nearer its edge than half a margin.
         * A small player who is not is handed on to the slot of the sector they are in.
         */
        public boolean keeps(double normalX, double normalY, double normalZ) {
            return normalX >= baseX() + MARGIN / 2.0 && normalX < baseX() + SPAN - MARGIN / 2.0
                    && normalY >= baseY() + MARGIN_Y / 2.0 && normalY < baseY() + SPAN_Y - MARGIN_Y / 2.0
                    && normalZ >= baseZ() + MARGIN / 2.0 && normalZ < baseZ() + SPAN - MARGIN / 2.0;
        }
    }

    public static int sectorX(int normalX) { return Math.floorDiv(normalX, CORE); }
    public static int sectorY(int normalY) { return Math.floorDiv(normalY + MARGIN_Y, CORE_Y); }
    public static int sectorZ(int normalZ) { return Math.floorDiv(normalZ, CORE); }

    private static long key(int sx, int sy, int sz) { return ((long) sx & 0x1FFFFF) << 42 | ((long) sy & 0xFFFFF) << 22 | ((long) sz & 0x3FFFFF); }

    /** The slot index a real block column lies in, or -1 outside the slots. */
    public static int indexAt(int realX, int realZ) {
        Layout layout = Slots.layout;
        int x = realX >> SHIFT;
        // South of Z 0 the bands mirror the north: block -1 is to the south what block 0 is to the north.
        int out = realZ >= 0 ? realZ : -realZ - 1;
        if (x < -(COUNT_X / 2) || x >= COUNT_X / 2 || out < layout.start) return -1;
        int row = out - layout.start >> SHIFT;
        if (row >= layout.rows) return -1;
        return (row * 2 + (realZ >= 0 ? 0 : 1)) * COUNT_X + (x >= 0 ? x * 2 : -x * 2 - 1);
    }

    private final AtomicReferenceArray<Slot> byIndex = new AtomicReferenceArray<>(MOST);
    private final ConcurrentHashMap<Long, Slot> bySector = new ConcurrentHashMap<>();
    @Nullable private final Path file;
    private int next;
    private volatile boolean dirty;
    /** Counts every slot given out: those who tell others of the slots tell again when it moves. */
    private volatile int version;

    public Slots(@Nullable Path folder) { this.file = folder == null ? null : folder.resolve(FILE); }

    private static final String HEADER = "zone ";

    /**
     * The slots of a world, read from its folder: call {@link #layout} first. A table kept under another layout (the
     * zone started elsewhere, or it is from before the zone was the world's to place) says nothing of where this
     * layout's slots are, so it is set aside as {@code microcosm-slots.txt.old} and the world starts a new one: the
     * small world of a place is then made afresh the next time someone shrinks there.
     */
    public static Slots load(Path folder) {
        Slots slots = new Slots(folder);
        try {
            if (Files.exists(slots.file)) {
                List<String> lines = Files.readAllLines(slots.file);
                String kept = lines.isEmpty() ? "" : lines.get(0).trim();
                if (kept.equals(HEADER + zoneStart())) {
                    for (String line : lines) {
                        String[] parts = line.trim().split(" ");
                        if (parts.length == 4) slots.put(new Slot(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), Integer.parseInt(parts[2]), Integer.parseInt(parts[3])));
                    }
                } else if (!lines.isEmpty()) {
                    Microcosm.LOGGER.warn("The small world's slots in {} were kept for another place ({}), not for a zone from Z {}: set aside, starting anew",
                            slots.file, kept.startsWith(HEADER) ? "a zone from Z " + kept.substring(HEADER.length()) : "the zone east of X 16,777,216", zoneStart());
                    Files.move(slots.file, slots.file.resolveSibling(FILE + ".old"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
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
        lines.add(HEADER + zoneStart());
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
        if (slot.index < 0 || slot.index >= count()) return;
        byIndex.set(slot.index, slot);
        bySector.put(key(slot.sx, slot.sy, slot.sz), slot);
        next = Math.max(next, slot.index + 1);
        dirty = true;
        version++;
    }

    public int version() { return version; }

    /** Forgets every slot: the table of another world. */
    private synchronized void clear() {
        for (Slot slot : bySector.values()) byIndex.set(slot.index, null);
        bySector.clear();
        next = 0;
        version++;
    }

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

    /** The slot of the sector a normal block is in, given out now if it had none. Null when every slot is taken. */
    public synchronized @Nullable Slot give(int normalX, int normalY, int normalZ) {
        int sx = sectorX(normalX), sy = sectorY(normalY), sz = sectorZ(normalZ);
        Slot slot = bySector.get(key(sx, sy, sz));
        if (slot != null) return slot;
        if (next >= count()) return null;
        slot = new Slot(next, sx, sy, sz);
        put(slot);
        return slot;
    }
}
