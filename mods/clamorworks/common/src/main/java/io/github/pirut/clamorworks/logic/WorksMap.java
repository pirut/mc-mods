package io.github.pirut.clamorworks.logic;

import io.github.pirut.clamorworks.core.ledger.AlertBook;
import io.github.pirut.clamorworks.gear.DefenceBlockEntity;
import io.github.pirut.clamorworks.logistics.BeltBlockEntity;
import io.github.pirut.clamorworks.logistics.PowerGrid;
import io.github.pirut.clamorworks.skarn.Din;
import io.github.pirut.clamorworks.skarn.SkarnWorld;
import io.github.pirut.clamorworks.skarn.TurretBlockEntity;
import io.github.pirut.clamorworks.team.Teams;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.Lands;
import io.github.pirut.clamorworks.world.Works;
import it.unimi.dsi.fastutil.bytes.ByteArrayList;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.MapColor;

/**
 * The Works Map, server side: draws the chunks around every player, one at a time and now and then again, keeps them, and hands them out to
 * whoever has the map open.
 */
final class WorksMap {
    /** Lodes by the last part of their id: "lode_" and this; and where oil wells up. Index 0 is a tile's 1: new ones at the end. */
    static final List<String> ORES = List.of("iron", "copper", "coal", "stone", "ember", "seep", "quartz", "glow", "ancient");
    /** Chunks around a player that are drawn. */
    private static final int RANGE = 8;
    /** Seconds until a chunk is looked at again: one with works in it, and any other. */
    private static final int FRESH_WORKS = 15, FRESH = 240;
    /** Chunks looked at per player and tick, of which at most one is drawn. */
    private static final int GLANCES = 12;
    /** Most chunks from the middle that a client may ask for, and tiles in one answer. */
    static final int WIDEST = 40;
    private static final int TILES = 48;

    /** Offsets of the chunks in RANGE, the nearest first. */
    private static final int[][] NEAR;

    static {
        int w = 2 * RANGE + 1;
        NEAR = new int[w * w][];
        for (int i = 0; i < NEAR.length; i++) NEAR[i] = new int[] {i % w - RANGE, i / w - RANGE};
        Arrays.sort(NEAR, (a, b) -> Integer.compare(a[0] * a[0] + a[1] * a[1], b[0] * b[0] + b[1] * b[1]));
    }

    private static final Map<ServerPlayer, Integer> CURSORS = new WeakHashMap<>();

    static void tick(MinecraftServer server) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p.isSpectator()) continue;
            ServerLevel level = p.serverLevel();
            MapGround.Sheet sheet = MapGround.of(p);
            int at = CURSORS.getOrDefault(p, 0), now = (int) (level.getGameTime() / 20);
            for (int i = 0; i < GLANCES; i++) {
                int[] d = NEAR[at];
                at = (at + 1) % NEAR.length;
                int cx = p.chunkPosition().x + d[0], cz = p.chunkPosition().z + d[1];
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                MapRegion region = MapRegion.of(level, sheet.land(), cx >> 5, cz >> 5);
                int k = (cz & 31) * MapRegion.SIZE + (cx & 31);
                MapRegion.Tile old = region.tiles[k];
                if (old != null && now - old.seen < (old.works() || old.half ? FRESH_WORKS : FRESH) && now >= old.seen) continue;
                MapRegion.Tile drawn = draw(sheet, chunk, old, now, MapGround.Look.of(p, sheet, chunk), p.blockPosition().getY());
                // One a tick, whether it comes to anything or not
                if (drawn == null) break;
                region.tiles[k] = drawn;
                region.setDirty();
                MapGround.seen(sheet);
                break;
            }
            CURSORS.put(p, at);
        }
    }

    /** Draws the chunks round a place, as for somebody who stands there. For the demo world. Returns how many columns have a colour. */
    static int explore(MapGround.Sheet sheet, BlockPos at, int reach) {
        ServerLevel level = sheet.level();
        int seen = 0;
        for (int cz = (at.getZ() >> 4) - reach; cz <= (at.getZ() >> 4) + reach; cz++) {
            for (int cx = (at.getX() >> 4) - reach; cx <= (at.getX() >> 4) + reach; cx++) {
                LevelChunk chunk = Chunks.now(level, cx, cz);
                if (chunk == null) continue;
                MapRegion region = MapRegion.of(level, sheet.land(), cx >> 5, cz >> 5);
                int k = (cz & 31) * MapRegion.SIZE + (cx & 31);
                MapRegion.Tile t = draw(sheet, chunk, region.tiles[k], (int) (level.getGameTime() / 20), new MapGround.Look(sheet, chunk, !sheet.under() ? 0 : Lands.cubic(level) ? at.getY() + 12 : MapGround.middle(level)), at.getY());
                if (t == null) continue;
                region.tiles[k] = t;
                region.setDirty();
                for (byte c : t.colors) if (c != 0) seen++;
            }
        }
        if (seen > 0) MapGround.seen(sheet);
        return seen;
    }

    // ------------------------------------------------------------------ drawing

    /**
     * Null if not all of it is loaded; where land is kept in cubes, if none of it is. There somebody high up, on a floor in the sky, has that loaded and not
     * the ground beside it: of what isn't there the map keeps what it had. {@code near}: the height of whoever it is drawn for.
     */
    private static MapRegion.Tile draw(MapGround.Sheet sheet, LevelChunk chunk, MapRegion.Tile old, int now, MapGround.Look look, int near) {
        ServerLevel level = sheet.level();
        byte[] colors = new byte[256];
        int[] above = new int[16];
        LevelChunk north = level.getChunkSource().getChunkNow(chunk.getPos().x, chunk.getPos().z - 1);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int x0 = chunk.getPos().getMinBlockX(), z0 = chunk.getPos().getMinBlockZ();
        byte ore = 0;
        // Columns that aren't there
        BitSet missing = new BitSet(256);
        boolean cubic = Lands.cubic(level);
        MapGround.Look before = north == null ? null : new MapGround.Look(sheet, north, look.from);
        for (int x = 0; x < 16; x++) above[x] = before == null ? MapGround.NONE : before.top(x0 + x, z0 - 1);
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                int y = look.top(x0 + x, z0 + z);
                if (y == MapGround.NONE) {
                    // Between the islands of the End there is nothing, loaded or not
                    if (sheet.land() != Lands.ABOVE) {
                        if (!cubic) return null;
                        missing.set(z * 16 + x);
                    }
                    above[x] = y;
                    continue;
                }
                pos.set(x0 + x, y, z0 + z);
                BlockState s = look.at(x0 + x, y, z0 + z);
                if (s == null) {
                    if (!cubic) return null;
                    missing.set(z * 16 + x);
                    above[x] = MapGround.NONE;
                    continue;
                }
                MapColor color = s.getMapColor(level, pos);
                MapColor.Brightness light;
                if (color == MapColor.WATER) {
                    // Deep water is dark, with a little dithering, as on the game's own maps
                    int depth = 0;
                    while (depth < 12 && wet(look.at(x0 + x, y - depth, z0 + z))) depth++;
                    double shade = depth * 0.1 + (x + z & 1) * 0.2;
                    light = shade < 0.5 ? MapColor.Brightness.HIGH : shade > 0.9 ? MapColor.Brightness.LOW : MapColor.Brightness.NORMAL;
                } else {
                    int next = above[x] == MapGround.NONE ? y : above[x];
                    light = y > next ? MapColor.Brightness.HIGH : y < next ? MapColor.Brightness.LOW : MapColor.Brightness.NORMAL;
                }
                colors[z * 16 + x] = color.getPackedId(light);
                above[x] = y;
                if (ore == 0) ore = (byte) (1 + Finds.kind(s));
            }
        }
        if (missing.cardinality() == 256) return null;
        long[] belts = new long[4];
        ByteArrayList turrets = new ByteArrayList();
        for (BlockEntity be : Chunks.things(level, chunk.getPos().x, chunk.getPos().z, near, Chunks.ALL)) {
            int x = be.getBlockPos().getX() & 15, z = be.getBlockPos().getZ() & 15;
            if (be instanceof BeltBlockEntity) belts[z >> 2] |= 1L << ((z & 3) * 16 + x);
            else if (be instanceof TurretBlockEntity || be instanceof DefenceBlockEntity) turrets.add((byte) (z << 4 | x));
        }
        if (old != null && !missing.isEmpty()) {
            for (int i = missing.nextSetBit(0); i >= 0; i = missing.nextSetBit(i + 1)) {
                colors[i] = old.colors[i];
                belts[i >> 6] |= old.belts[i >> 6] & 1L << (i & 63);
            }
            for (byte b : old.turrets) if (missing.get(b & 255) && !turrets.contains(b)) turrets.add(b);
        }
        // A drill on a lode hides it: what was seen before still counts
        if (ore == 0 && old != null) ore = old.ore;
        MapRegion.Tile drawn = new MapRegion.Tile(colors, belts, turrets.toByteArray(), ore, now, look.from);
        drawn.half = !missing.isEmpty();
        return drawn;
    }

    private static boolean wet(BlockState s) {
        return s != null && !s.getFluidState().isEmpty();
    }

    // ------------------------------------------------------------------ handing out

    /** What a client has, of the sheet it looks at. */
    private static final class Viewer {
        MapGround.Sheet sheet;
        /** The planned blocks it has; null for none yet. */
        long[] cells;
        long cellsAt = NEVER;
        final Long2IntOpenHashMap had = new Long2IntOpenHashMap();
        long answered = NEVER, marked = NEVER;
    }

    /** Long ago, but not so long that the time since then is more than a number holds. */
    private static final long NEVER = Long.MIN_VALUE / 2;
    /** Ticks between two looks at all planned blocks, for each who watches. */
    private static final int CELLS_EVERY = 40;

    private static final Map<ServerPlayer, Viewer> VIEWERS = new WeakHashMap<>();

    static void clear() {
        VIEWERS.clear();
        CURSORS.clear();
    }

    /** {world: a sheet's id, or empty for where the player is; x, z: the chunk in the middle; w, h: chunks to each side; fresh: has nothing yet; layers} */
    static void answer(ServerPlayer player, CompoundTag ask) {
        Viewer v = VIEWERS.computeIfAbsent(player, p -> new Viewer());
        String world = ask.getString("world");
        MapGround.Sheet sheet = world.isEmpty() ? null : MapGround.byId(player.server, world);
        if (sheet == null) sheet = MapGround.of(player);
        ServerLevel level = sheet.level();
        long now = player.server.getTickCount();
        if (!sheet.equals(v.sheet) || ask.getBoolean("fresh")) {
            v.sheet = sheet;
            v.had.clear();
            v.marked = v.cellsAt = NEVER;
            v.cells = null;
        }
        if (now - v.answered < 3) return;
        v.answered = now;
        int cx = Mth.clamp(ask.getInt("x"), -1_900_000, 1_900_000), cz = Mth.clamp(ask.getInt("z"), -1_900_000, 1_900_000);
        int w = Mth.clamp(ask.getInt("w"), 1, WIDEST), h = Mth.clamp(ask.getInt("h"), 1, WIDEST);
        tiles(player, v, cx, cz, w, h);
        if (now - v.marked < 15) return;
        v.marked = now;
        Set<String> layers = new HashSet<>();
        ListTag want = ask.getList("layers", Tag.TAG_STRING);
        for (int i = 0; i < Math.min(32, want.size()); i++) layers.add(want.getString(i));
        CompoundTag marks = marks(sheet, Teams.team(player), cx, cz, w, h, layers);
        marks.putString("world", sheet.id());
        marks.putString("here", MapGround.of(player).id());
        marks.put("worlds", MapGround.list(player.server));
        if (layers.contains("plans")) {
            if (now - v.cellsAt >= CELLS_EVERY) {
                v.cellsAt = now;
                long[] cells = MapPlans.cells(level, cx - w << 4, cz - h << 4, (cx + w + 1 << 4) - 1, (cz + h + 1 << 4) - 1);
                // Only when something changed: this is the big part
                if (!Arrays.equals(cells, v.cells)) marks.putLongArray("cells", v.cells = cells);
            }
            marks.put("works", MapPlans.works(level, Teams.team(player)));
        }
        LogicNet.marks(player, marks);
    }

    private static void tiles(ServerPlayer player, Viewer v, int cx, int cz, int w, int h) {
        LongArrayList chunks = new LongArrayList(), belts = new LongArrayList();
        ByteArrayList colors = new ByteArrayList(), ores = new ByteArrayList(), turrets = new ByteArrayList();
        Long2ObjectOpenHashMap<MapRegion> regions = new Long2ObjectOpenHashMap<>();
        // From the middle outwards, ring by ring
        for (int ring = 0; ring <= Math.max(w, h) && chunks.size() < TILES; ring++) {
            for (int dz = -Math.min(ring, h); dz <= Math.min(ring, h) && chunks.size() < TILES; dz++) {
                int step = Math.abs(dz) == ring ? 1 : 2 * ring;
                for (int dx = -ring; dx <= ring && chunks.size() < TILES; dx += Math.max(1, step)) {
                    if (Math.abs(dx) > w) continue;
                    int x = cx + dx, z = cz + dz;
                    long at = ChunkPos.asLong(x >> 5, z >> 5);
                    if (!regions.containsKey(at)) regions.put(at, MapRegion.find(v.sheet.level(), v.sheet.land(), x >> 5, z >> 5));
                    MapRegion region = regions.get(at);
                    MapRegion.Tile t = region == null ? null : region.tiles[(z & 31) * MapRegion.SIZE + (x & 31)];
                    long key = ChunkPos.asLong(x, z);
                    if (t == null || v.had.get(key) == t.seen + 1) continue;
                    v.had.put(key, t.seen + 1);
                    chunks.add(key);
                    colors.addElements(colors.size(), t.colors);
                    for (long b : t.belts) belts.add(b);
                    ores.add(t.ore);
                    turrets.add((byte) Math.min(127, t.turrets.length));
                    turrets.addElements(turrets.size(), t.turrets, 0, Math.min(127, t.turrets.length));
                }
            }
        }
        if (chunks.isEmpty()) return;
        CompoundTag tag = new CompoundTag();
        tag.putString("world", v.sheet.id());
        tag.putLongArray("chunks", chunks.toLongArray());
        tag.putByteArray("colors", colors.toByteArray());
        tag.putLongArray("belts", belts.toLongArray());
        tag.putByteArray("ores", ores.toByteArray());
        tag.putByteArray("turrets", turrets.toByteArray());
        LogicNet.tiles(player, tag);
    }

    // ------------------------------------------------------------------ marks

    private static CompoundTag marks(MapGround.Sheet sheet, int team, int cx, int cz, int w, int h, Set<String> layers) {
        ServerLevel level = sheet.level();
        CompoundTag tag = new CompoundTag();
        int x0 = cx - w << 4, x1 = cx + w + 1 << 4, z0 = cz - h << 4, z1 = cz + h + 1 << 4;
        if (layers.contains("noise")) {
            // Only what can be heard: {x, z, loudness} for each chunk
            IntArrayList noise = new IntArrayList();
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            int near = Lands.height(level, sheet.land());
            for (int z = cz - h; z <= cz + h; z++) {
                for (int x = cx - w; x <= cx + w; x++) {
                    int loud = (int) Math.round(Din.at(level, pos.set(x << 4, near, z << 4)));
                    if (loud > 0) noise.addAll(IntArrayList.of(x, z, loud));
                }
            }
            tag.putIntArray("noise", noise.toIntArray());
        }
        if (layers.contains("nests")) {
            IntArrayList nests = new IntArrayList();
            IntArrayList spires = new IntArrayList();
            // Those of this land: the nether part of a world has its own
            SkarnWorld.each(level, skarn -> {
                if (skarn.cinder() != sheet.under() || sheet.land() == Lands.ABOVE) return;
                skarn.forEachGeode((pos, full) -> {
                    if (pos.getX() >= x0 && pos.getX() < x1 && pos.getZ() >= z0 && pos.getZ() < z1 && nests.size() < 6000) {
                        nests.addAll(IntArrayList.of(pos.getX(), pos.getZ(), (int) (full * 100)));
                    }
                });
                skarn.forEachSpire((pos, grade) -> {
                    if (pos.getX() >= x0 && pos.getX() < x1 && pos.getZ() >= z0 && pos.getZ() < z1 && spires.size() < 3000) spires.addAll(IntArrayList.of(pos.getX(), pos.getZ()));
                });
                tag.putInt("grade", skarn.cinder() ? 4 : skarn.grade());
            });
            tag.putIntArray("nests", nests.toIntArray());
            tag.putIntArray("spires", spires.toIntArray());
        }
        if (layers.contains("power")) {
            IntArrayList posts = new IntArrayList();
            PowerGrid.forEachPost(level, (pos, reach, met) -> {
                if (pos.getX() >= x0 - 8 && pos.getX() < x1 + 8 && pos.getZ() >= z0 - 8 && pos.getZ() < z1 + 8 && posts.size() < 8000 && sheet.has(pos)) {
                    posts.addAll(IntArrayList.of(pos.getX(), pos.getZ(), reach, met < 0 ? -1 : (int) (met * 100)));
                }
            });
            tag.putIntArray("power", posts.toIntArray());
        }
        boolean teams = !Teams.book(level.getServer()).none();
        if (teams && layers.contains("teams")) {
            // {x, z, place in the list of teams} for each chunk somebody has built in
            IntArrayList whose = new IntArrayList(), known = new IntArrayList();
            for (int z = cz - h; z <= cz + h; z++) {
                for (int x = cx - w; x <= cx + w; x++) {
                    int t = Teams.teamIn(level, x, z);
                    if (t < 0) continue;
                    if (!known.contains(t)) known.add(t);
                    whose.addAll(IntArrayList.of(x, z, known.indexOf(t)));
                }
            }
            ListTag names = new ListTag();
            for (int t : known) {
                CompoundTag n = new CompoundTag();
                n.putString("name", Component.Serializer.toJson(Teams.name(level.getServer(), t), RegistryAccess.EMPTY));
                n.putInt("color", Teams.color(level.getServer(), t));
                names.add(n);
            }
            tag.putIntArray("whose", whose.toIntArray());
            tag.put("teams", names);
        }
        ListTag alerts = new ListTag();
        for (AlertBook.Entry e : Alerts.going(level, team)) {
            CompoundTag a = new CompoundTag();
            a.putInt("kind", e.kind);
            a.putInt("x", e.x);
            a.putInt("z", e.z);
            a.putString("what", e.what);
            alerts.add(a);
        }
        tag.put("alerts", alerts);
        ListTag players = new ListTag();
        for (ServerPlayer p : level.players()) {
            if (p.isSpectator() || p.isInvisible() || !MapGround.of(p).equals(sheet)) continue;
            CompoundTag a = new CompoundTag();
            a.putDouble("x", p.getX());
            a.putDouble("z", p.getZ());
            a.putFloat("yaw", p.getYRot());
            a.putString("name", p.getGameProfile().getName());
            a.putUUID("id", p.getUUID());
            if (teams) a.putInt("color", Teams.color(p.server, Teams.team(p)));
            players.add(a);
        }
        tag.put("players", players);
        ListTag more = new ListTag();
        for (Works.Layer l : Works.mapLayers().values()) {
            if (!layers.contains(l.id())) continue;
            Sink sink = new Sink(team, x0, z0, x1, z1);
            l.marks().list(level, sink);
            sink.out.putString("id", l.id());
            sink.out.putIntArray("lines", sink.lines.toIntArray());
            more.add(sink.out);
        }
        tag.put("more", more);
        return tag;
    }

    private static final class Sink implements Works.MapSink {
        private static final int MOST = 1000;
        private final int team, x0, z0, x1, z1;
        final CompoundTag out = new CompoundTag();
        private final ListTag marks = new ListTag();
        final IntArrayList lines = new IntArrayList();

        Sink(int team, int x0, int z0, int x1, int z1) {
            this.team = team;
            this.x0 = x0;
            this.z0 = z0;
            this.x1 = x1;
            this.z1 = z1;
            out.put("marks", marks);
        }

        @Override
        public void mark(double x, double z, float yaw, int color, Component name) {
            if (!sees(x, z) || marks.size() >= MOST) return;
            CompoundTag m = new CompoundTag();
            m.putDouble("x", x);
            m.putDouble("z", z);
            if (!Float.isNaN(yaw)) m.putFloat("yaw", yaw);
            m.putInt("color", color);
            if (name != null) m.putString("name", Component.Serializer.toJson(name, RegistryAccess.EMPTY));
            marks.add(m);
        }

        @Override
        public void line(double ax, double az, double bx, double bz, int color) {
            // A long one may cross what is seen with both ends outside
            if (Math.max(ax, bx) < x0 || Math.min(ax, bx) >= x1 || Math.max(az, bz) < z0 || Math.min(az, bz) >= z1 || lines.size() >= 5 * 4 * MOST) return;
            lines.addAll(IntArrayList.of((int) Math.floor(ax), (int) Math.floor(az), (int) Math.floor(bx), (int) Math.floor(bz), color));
        }

        @Override
        public int team() {
            return team;
        }

        @Override
        public boolean sees(double x, double z) {
            return x >= x0 && x < x1 && z >= z0 && z < z1;
        }
    }

    private WorksMap() {}
}
