package io.github.pirut.microcosm;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.zip.CRC32C;
import javax.annotation.Nullable;

/**
 * Where the small world of each part of the normal world is kept. The small world is real blocks, 128 to a block of the
 * normal world each way, far too many to keep one whole copy of the world: so the hidden zone of a Cubic world (the bands
 * north and south that the world's own generator leaves free, see {@link #layout}) is cut into <em>slots</em>, and a slot is given to a piece of the normal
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
     * <p>The slots are a grid in each band, {@link #COUNT_X} across from west to east and {@link #rows} deep from the
     * zone's start out: a slot's {@linkplain Slot#gridX grid X} and {@linkplain Slot#gridZ grid Z} go up as real X
     * and Z do, so slots beside each other in the grid ({@link #cell}) are beside each other in the world. The north
     * band's rows are grid Z 0 and up, the south band's -2 and down (-1 is no row: the bands do not touch). Slots are
     * numbered row by row going out, north and south by turns, so a number means the same place however far the rows
     * go. Numbers do depend on where the zone starts: a table kept under another start is not this layout's (see
     * {@link #load}).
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

    /** A slot's place in the grid of slots (see {@link #layout}). */
    public static int gridX(int index) { return index % COUNT_X; }
    public static int gridZ(int index) {
        int band = index / COUNT_X, row = band >> 1;
        return (band & 1) == 0 ? row : -2 - row;
    }

    /** The slot at a place in the grid, or -1 where the grid has none: off its sides, past its last row, or between the bands. */
    public static int cell(int gridX, int gridZ) {
        int row = gridZ >= 0 ? gridZ : -2 - gridZ;
        if (gridX < 0 || gridX >= COUNT_X || gridZ == -1 || row >= layout.rows) return -1;
        return (row * 2 + (gridZ >= 0 ? 0 : 1)) * COUNT_X + gridX;
    }

    /** The real block a slot starts at. */
    public static int originX(int index) { return gridX(index) - COUNT_X / 2 << SHIFT; }
    public static int originZ(int index) {
        int gz = gridZ(index), start = layout.start;
        return gz >= 0 ? start + (gz << SHIFT) : -start + (gz + 1 << SHIFT);
    }
    /** A client's copy of the slots of the world it is in, as the server told them. */
    public static final Slots CLIENT = new Slots(null);
    private static final String FILE = "microcosm-slots.txt";
    /** Its own, by the mod's name: this class knows nothing of the game, and is tested without it. */
    private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger("microcosm");

    /** One slot and the sector it was given to. */
    public record Slot(int index, int sx, int sy, int sz) {
        /** The real block the slot starts at. */
        public int originX() { return Slots.originX(index); }
        public int originZ() { return Slots.originZ(index); }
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

        /** The slot's place in the grid of slots: one more is the next slot east (X) or north in block Z (see {@link Slots#cell}). */
        public int gridX() { return Slots.gridX(index); }
        public int gridZ() { return Slots.gridZ(index); }
    }

    public static int sectorX(int normalX) { return Math.floorDiv(normalX, CORE); }
    public static int sectorY(int normalY) { return Math.floorDiv(normalY + MARGIN_Y, CORE_Y); }

    public static int sectorZ(int normalZ) { return Math.floorDiv(normalZ, CORE); }

    private static long key(int sx, int sy, int sz) { return ((long) sx & 0x1FFFFF) << 42 | ((long) sy & 0xFFFFF) << 22 | ((long) sz & 0x3FFFFF); }

    /** The slot index a real block column lies in, or -1 outside the slots. */
    public static int indexAt(int realX, int realZ) {
        int start = layout.start;
        // South of Z 0 the bands mirror the north: block -1 is to the south what block 0 is to the north.
        int out = realZ >= 0 ? realZ : -realZ - 1;
        if (out < start) return -1;
        int row = out - start >> SHIFT;
        return cell((realX >> SHIFT) + COUNT_X / 2, realZ >= 0 ? row : -2 - row);
    }

    private final AtomicReferenceArray<Slot> byIndex = new AtomicReferenceArray<>(MOST);
    private final ConcurrentHashMap<Long, Slot> bySector = new ConcurrentHashMap<>();
    @Nullable private final Path file;
    private final int zone = zoneStart();
    private boolean damaged;
    @Nullable private Slot pending;
    /** Counts every slot given out: those who tell others of the slots tell again when it moves. */
    private volatile int version;

    private static final String HEADER = "zone ";
    // Older readers ignore two-field lines. Keep the checksum ahead of the rows so even a cut
    // exactly between two complete rows is detectable. Include the zone in the check.
    private static final String CHECK = "#crc32c ";

    public Slots(@Nullable Path folder) {
        file = folder == null ? null : folder.resolve(FILE);
        if (file == null) return;
        try {
            if (!Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) read();
        } catch (IOException | RuntimeException failure) {
            // Leave the original in place so the next launch also refuses to reuse occupied slots.
            damaged = true;
            LOGGER.error("Cannot read {} ({}). Restore it from backup before assigning more small worlds.", file, failure.toString());
        }
    }

    /** Open the world's table after setting its {@link #layout}. Only a valid, different layout is set aside. */
    public static Slots load(Path folder) { return new Slots(folder); }

    private static String checksum(String header, String rows) {
        CRC32C crc = new CRC32C();
        crc.update((header + "\n" + rows).getBytes(StandardCharsets.UTF_8));
        return CHECK + Long.toHexString(crc.getValue());
    }

    private void read() throws IOException {
        // Even four signed int fields and CRLF take less than 64 bytes per slot.
        if (Files.size(file) > (MOST + 2L) * 64) throw new IOException("Oversized slot table");
        String text = Files.readString(file).replace("\r\n", "\n");
        if (!text.endsWith("\n")) throw new IOException("Incomplete slot table");
        String first = text.substring(0, text.indexOf('\n'));
        boolean legacy = !first.startsWith(HEADER);
        int savedZone = legacy ? 0 : Integer.parseInt(first.substring(HEADER.length()));
        // The original headerless layout had 48 columns of 224 slots east of X 16,777,216.
        int limit = legacy ? 48 * 224 : Layout.of(savedZone).rows * 2 * COUNT_X;
        String rows = legacy ? text : text.substring(first.length() + 1);
        if (!legacy && rows.startsWith(CHECK)) {
            int end = rows.indexOf('\n');
            String check = rows.substring(0, end);
            rows = rows.substring(end + 1);
            if (!check.equals(checksum(first, rows))) throw new IOException("Slot checksum mismatch");
        }

        List<Slot> saved = new ArrayList<>();
        Set<Long> sectors = new HashSet<>();
        BitSet indices = new BitSet();
        for (String row : rows.lines().toList()) {
            String[] parts = row.split(" ", -1);
            if (parts.length != 4) throw new IOException("Incomplete slot row");
            Slot slot = new Slot(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]),
                    Integer.parseInt(parts[2]), Integer.parseInt(parts[3]));
            if (slot.index < 0 || slot.index >= limit || !validSector(slot.sx, slot.sy, slot.sz)
                    || indices.get(slot.index) || !sectors.add(key(slot.sx, slot.sy, slot.sz))) {
                throw new IOException("Invalid or duplicate slot " + slot);
            }
            indices.set(slot.index);
            saved.add(slot);
        }
        // Previous versions wrote the file only when at least one slot had been assigned.
        if (saved.isEmpty()) throw new IOException("Missing slot rows");
        if (savedZone != zone) {
            Path backup = file.resolveSibling(FILE + ".old");
            int suffix = 1;
            while (Files.exists(backup, LinkOption.NOFOLLOW_LINKS)) backup = file.resolveSibling(FILE + ".old." + suffix++);
            Files.move(file, backup);
            LOGGER.warn("Saved slots use a different layout. Kept them in {}", backup);
            return;
        }
        saved.forEach(this::put);
    }

    // Old worlds could allocate beyond the usual travel limits. Reject values that wrap a
    // normal block's coordinates or alias a different sector in the packed key.
    private static boolean validSector(int sx, int sy, int sz) {
        return Math.abs((long) sx) < (1 << 20) && Math.abs((long) sz) < (1 << 20)
                && Math.abs((long) sy) < (1 << 19);
    }

    /** Retry a failed allocation on the next level save. Repeated requests near an edge do no disk I/O. */
    public synchronized void save() {
        if (pending == null || file == null || zone != zoneStart()) return;
        try {
            String header = HEADER + zone;
            StringBuilder rows = new StringBuilder();
            for (Slot slot : bySector.values()) append(rows, slot);
            append(rows, pending);
            String text = header + "\n" + checksum(header, rows.toString()) + "\n" + rows;
            Path fresh = file.resolveSibling(FILE + ".tmp");
            Files.createDirectories(file.getParent());
            // A previous process may have stopped mid-write. Never truncate an existing file in place.
            if (Files.isRegularFile(fresh, LinkOption.NOFOLLOW_LINKS)) Files.delete(fresh);
            try (FileChannel channel = FileChannel.open(fresh, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                ByteBuffer bytes = StandardCharsets.UTF_8.encode(text);
                while (bytes.hasRemaining()) channel.write(bytes);
                channel.force(true);
            }
            Files.move(fresh, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | RuntimeException failure) {
            LOGGER.error("Could not save {}. Holding the new slot until the next level save.", file, failure);
            return;
        }
        // A directory sync persists the rename across a power loss on systems that allow it.
        try (FileChannel directory = FileChannel.open(file.getParent(), StandardOpenOption.READ)) {
            directory.force(true);
        } catch (IOException | UnsupportedOperationException | SecurityException failure) {
            LOGGER.debug("Directory sync unavailable for {}", file, failure);
        }
        put(pending);
        pending = null;
    }

    private static void append(StringBuilder rows, Slot slot) {
        rows.append(slot.index).append(' ').append(slot.sx).append(' ').append(slot.sy).append(' ').append(slot.sz).append('\n');
    }

    /** Publish only after the whole table has been read or replaced. */
    private synchronized void put(Slot slot) {
        if (slot.index < 0 || slot.index >= count()) return;
        byIndex.set(slot.index, slot);
        bySector.put(key(slot.sx, slot.sy, slot.sz), slot);
        version++;
    }

    public int version() { return version; }

    /** Forgets every slot: the table of another world. */
    public void forget() { if (file == null) clear(); }

    private synchronized void clear() {
        for (Slot slot : bySector.values()) byIndex.set(slot.index, null);
        bySector.clear();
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
        if (file != null) return;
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
        int at = cell(slot.gridX() + dx, slot.gridZ() + dz);
        Slot beside = at < 0 ? null : byIndex.get(at);
        return beside != null && beside.sx == slot.sx + dx && beside.sz == slot.sz + dz && beside.sy == slot.sy;
    }

    /** Normal blocks ahead of a small player to map, less than half a sector in each direction. */
    private static final int AHEAD = 512;

    /**
     * Map only the sectors within sight on this floor. Give the two sides their slots before the corner so even
     * on the first visit the diagonal sector has a neighbour to join. Existing mappings never move.
     */
    boolean prepareView(Slot slot, int x, int z) {
        int otherX = across(x, slot.baseX()), otherZ = across(z, slot.baseZ());
        if (otherX != x && !mapColumn(otherX, slot.sy, z)) return false;
        if (otherZ != z && !mapColumn(x, slot.sy, otherZ)) return false;
        return otherX == x || otherZ == z || mapColumn(otherX, slot.sy, otherZ);
    }

    private static int across(int block, int base) {
        if (block < base + AHEAD) return base - 1;
        if (block >= base + SPAN - AHEAD) return base + SPAN;
        return block;
    }

    private boolean mapColumn(int x, int sy, int z) {
        return !MicroSpace.covers(x, z) || giveSector(sectorX(x), sy, sectorZ(z)) != null;
    }

    /** The slot of the sector a normal block is in, given out now if it had none. Null if no slot can safely be assigned. */
    public synchronized @Nullable Slot give(int normalX, int normalY, int normalZ) {
        return giveSector(sectorX(normalX), sectorY(normalY), sectorZ(normalZ));
    }

    /** How far, in slots, a piece of the small world that starts afresh is put from every slot in use: room for both to grow. */
    private static final int APART = 6;

    public synchronized @Nullable Slot giveSector(int sx, int sy, int sz) {
        if (damaged || !validSector(sx, sy, sz) || file != null && zone != zoneStart()) return null;
        Slot slot = bySector.get(key(sx, sy, sz));
        if (slot != null || pending != null) return slot;
        int index = -1;
        // Beside a neighbour that has a slot, where that slot's own neighbour is free: the small world runs on unbroken.
        for (int side = 0; side < 4 && index < 0; side++) {
            int dx = side == 0 ? -1 : side == 1 ? 1 : 0, dz = side == 2 ? -1 : side == 3 ? 1 : 0;
            Slot beside = bySector.get(key(sx + dx, sy, sz + dz));
            if (beside == null) continue;
            int at = cell(beside.gridX() - dx, beside.gridZ() - dz);
            if (at >= 0 && byIndex.get(at) == null) index = at;
        }
        // Else a place of its own, far from every slot in use; else any free slot at all.
        // Looked for from the zone's start out, north then south, and from X 0 out, east then west: the first pieces lie
        // nearest the middle of the world, where a game's numbers are finest.
        for (int apart = APART; apart >= 0 && index < 0; apart -= 3) {
            int step = Math.max(1, apart), rows = rows();
            for (int row = apart; row < rows - apart && index < 0; row += step) for (int south = 0; south < 2 && index < 0; south++) {
                int gz = south == 0 ? row : -2 - row;
                for (int out = 0; out < COUNT_X / 2 - apart && index < 0; out += step) for (int west = 0; west < 2 && index < 0; west++) {
                    int gx = COUNT_X / 2 + (west == 0 ? out : -out - 1);
                    if (free(gx, gz, apart)) index = cell(gx, gz);
                }
            }
        }
        if (index < 0) return null;
        slot = new Slot(index, sx, sy, sz);
        if (file == null) put(slot);
        else {
            pending = slot;
            save();
            if (pending != null) return null;
        }
        return slot;
    }

    private boolean free(int gx, int gz, int apart) {
        for (int z = gz - apart; z <= gz + apart; z++) for (int x = gx - apart; x <= gx + apart; x++) {
            int at = cell(x, z);
            if (at >= 0 && byIndex.get(at) != null) return false;
        }
        return true;
    }
}
