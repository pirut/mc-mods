package io.github.pirut.microcosm.gen;

import io.github.pirut.chunks3.CubeKey;
import io.github.pirut.chunks3.CubeWorld;
import io.github.pirut.chunks3.PalettedContainerDeepCopy;
import io.github.pirut.chunks3.ServerCubeWorld;
import io.github.pirut.chunks3.far.Far;
import io.github.pirut.chunks3.gen.CubeGenerator;
import io.github.pirut.chunks3.gen.FarColumn;
import io.github.pirut.microcosm.Builds;
import io.github.pirut.microcosm.MicroSpace;
import io.github.pirut.microcosm.InPlace;
import io.github.pirut.microcosm.Microcosm;
import io.github.pirut.microcosm.Slots;
import io.github.pirut.microcosm.gen.Cells.Cell;
import io.github.pirut.microcosm.gen.Cells.Kind;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.IdMap;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;

/**
 * Makes the micro-world: the zone of a Cubic world's overworld where every block of the normal world is a region of
 * {@link MicroSpace#SCALE} blocks each way (see {@link MicroTerrain}). Near terrain is sampled block by block; the far
 * terrain past a normal block or so is the main generator's own far terrain of the normal world, moved into place, so
 * the normal world stands round a shrunken player as a giant landscape out to the horizon.
 */
public final class MicroGenerator implements CubeGenerator {
    public static final String ID = "microcosm-v1";
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState STILL_WATER = Blocks.WATER.defaultBlockState();
    /** The far level whose voxels are one normal block: from here up the main generator's far terrain is used. */
    private static final int NORMAL_LEVEL = MicroSpace.SHIFT;

    private final CubeGenerator main;
    private final Edits edits;
    private Builds builds = Builds.none();
    private Slots slots = new Slots(null);
    private final Source source;
    private final Cells cells;
    private final MicroTerrain terrain;
    private final IdMap<Holder<Biome>> biomeIds;
    private final Registry<Biome> biomes;
    private final Holder<Biome> plains;
    @Nullable private volatile ServerLevel level;

    public MicroGenerator(long seed, Registry<Biome> biomes, CubeGenerator main, Edits edits) {
        this(seed, biomes, main, edits, Gardens.Heads.registered());
    }

    MicroGenerator(long seed, Registry<Biome> biomes, CubeGenerator main, Edits edits, Gardens.Heads heads) {
        this.main = main;
        this.edits = edits;
        this.source = new Source(main, edits);
        this.cells = new Cells(new Cells.Normal() {
            @Override public BlockState block(int x, int y, int z) {
                BlockState there = live(x, y, z);
                return there != null ? there : source.block(x, y, z);
            }

            @Override public void changed(int x, int z) { source.changed(x, z); }

            @Override public boolean settled(int x, int y, int z) { return live(x, y, z) != null; }
        });
        this.terrain = new MicroTerrain(cells, MicroTerrain.seedOf(seed), heads);
        this.biomes = biomes;
        this.biomeIds = biomes.asHolderIdMap();
        this.plains = biomes.getHolderOrThrow(Biomes.PLAINS);
    }

    /** Opens the micro-world of a Cubic world's overworld, as {@code Cubic.worldTypeZone} asks. */
    public static CubeGenerator open(ServerLevel level, Path folder, CubeGenerator main) {
        MicroGenerator generator = new MicroGenerator(level.getSeed(), level.registryAccess().registryOrThrow(Registries.BIOME), main, Edits.load(folder));
        generator.builds = Builds.load(folder);
        // The hidden zone is where this world's own generator leaves room: an Earth keeps it past its own edge.
        Slots.layout(main.zoneArea().minAbsZ());
        generator.slots = Slots.load(folder);
        return generator;
    }

    /**
     * The block that is in the world itself at a place, for the small world where it is: what a small player stands
     * beside is the world as it is now, whatever was built there before this mod came or changed without a word. Null
     * off the server thread and where the world is not loaded: there the world as it was first made, with what is
     * known to have changed since, stands in (see {@link Source}).
     */
    private @Nullable BlockState live(int x, int y, int z) {
        ServerLevel level = this.level;
        if (level == null || !CubeWorld.inRange(y)) return null;
        try {
            CubeWorld world = io.github.pirut.chunks3.CubicLevel.of(level);
            if (world == null || !world.isOwnerThread()) return null;
            BlockPos pos = new BlockPos(x, y, z);
            return world.isLoaded(pos) ? world.getBlockState(pos) : null;
        } catch (RuntimeException failure) {
            return null;
        }
    }

    public MicroTerrain terrain() { return terrain; }
    /** Which piece of the normal world each slot of the hidden zone holds. */
    public Slots slots() { return slots; }
    /** What players built in the micro-world, for the normal world to show. */
    public Builds builds() { return builds; }

    /**
     * The height a micro block is shown at in the normal world. The micro ground lies a little under its block's top,
     * inside the block as the normal world draws it, so everything is shown lifted by as much as the ground under it is
     * sunk: what stands on the ground of the micro-world stands on the top of its block.
     */
    public int shownY(int x, int y, int z) {
        // Where it is: the normal world shows the micro ground itself now, sunk in its block as it is.
        return y;
    }
    public Edits edits() { return edits; }
    /** The level this generator makes cubes for, once it is attached. */
    public @Nullable ServerLevel level() { return level; }

    /** A block of the normal world changed: the micro-world is made from the new block from now on. */
    public void normalBlockChanged(BlockPos pos, BlockState state) {
        if (!MicroSpace.covers(pos.getX(), pos.getY(), pos.getZ())) return;
        edits.put(pos.getX(), pos.getY(), pos.getZ(), state);
        if (TRACE) Microcosm.LOGGER.info("[trace] normal block {} {} {} is now {}; slot {}", pos.getX(), pos.getY(), pos.getZ(), state, slots.of(pos.getX(), pos.getY(), pos.getZ()));
        cells.changed(pos.getX(), pos.getY(), pos.getZ());
        retop.add(BlockPos.asLong(pos.getX(), 0, pos.getZ()));
        // Every region whose terrain reads this block (see revision): remade where it is loaded, a few a tick.
        for (int dy = BELOW; dy >= -ABOVE; dy--) for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
            int y = pos.getY() + dy;
            if (MicroSpace.covers(pos.getX() + dx, y, pos.getZ() + dz)) stale.add(BlockPos.asLong(pos.getX() + dx, y, pos.getZ() + dz));
        }
    }

    /** How far below and above its own normal block a region's terrain reads: the ground it stands on, what grows down into it. */
    private static final int BELOW = 2, ABOVE = 3;
    /** Regions (as normal block positions) whose loaded cubes may be out of date. Server thread. */
    private final it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet stale = new it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet();
    /** Says in the log what becomes of each change to the normal world, for finding out why one did not show (set MICROCOSM_TRACE). */
    private static final boolean TRACE = System.getenv("MICROCOSM_TRACE") != null;
    /** Regions looked at in a tick: most have no cube loaded and cost next to nothing. */
    private static final int REGIONS_A_TICK = 48;

    /**
     * Columns of the normal world (as block positions at height 0) in which a block changed: the sky over their small
     * world may have shut or opened far above every loaded cube, as under a roof one block up, which is 128 small
     * blocks up. Server thread.
     */
    private final it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet retop = new it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet();

    /** When each column in {@link #retop} was first looked at, in this generator's ticks; and those ticks. */
    private final it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap retopSince = new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap();
    private int ticks;
    /** The longest the sky over a column is left open for the normal world's shade to be known first: five seconds. */
    private static final int RETOP_WAIT = 100;

    /**
     * Whether reading a column's sky tops again now would shut the sky over small ground that has no shade let into
     * it yet: a roof was laid over it in the normal world, and the light under the roof there is still being worked
     * out. Shut now, the small world under it would be black until it is. Opening the sky never waits.
     */
    private boolean shutsUnlit(ServerCubeWorld world, Slots.Slot slot, int nx, int nz) {
        int x = slot.realX((nx << MicroSpace.SHIFT) + MicroSpace.SCALE / 2), z = slot.realZ((nz << MicroSpace.SHIFT) + MicroSpace.SCALE / 2);
        if (skyTopY(x, z) - world.skyTop(x, z) < MicroSpace.SCALE / 2) return false;
        // The space under the new roof: the first air under the highest block of the column.
        int y = source.top(nx, nz);
        for (int down = 0; down < 16 && !source.block(nx, y, nz).isAir(); down++) y--;
        return source.block(nx, y, nz).isAir() && !io.github.pirut.microcosm.ZoneLight.shaded(nx, y, nz);
    }

    /**
     * Run once a server tick: remakes the loaded cubes of a few regions whose normal blocks changed, and has the sky
     * tops and the far terrain of one changed column of the normal world made again.
     */
    public void tick(ServerCubeWorld world) {
        ticks++;
        // The first changed column that need not wait; those that wait go to the back of the line.
        for (int looked = retop.size(); looked > 0; looked--) {
            long column = retop.removeFirstLong();
            int nx = BlockPos.getX(column), nz = BlockPos.getZ(column), across = MicroSpace.SCALE >> 4;
            int since = retopSince.get(column);
            if (since == 0) retopSince.put(column, since = ticks);
            boolean waits = false;
            java.util.ArrayList<Slots.Slot> held = new java.util.ArrayList<>(1);
            // Every slot that holds the column: one for each sector up the world that has been given one.
            int[] all = slots.all();
            for (int i = 0; i + 3 < all.length; i += 4) {
                if (all[i + 1] != Slots.sectorX(nx) || all[i + 3] != Slots.sectorZ(nz)) continue;
                Slots.Slot slot = slots.ofSector(all[i + 1], all[i + 2], all[i + 3]);
                if (slot == null) continue;
                held.add(slot);
                waits |= ticks - since < RETOP_WAIT && shutsUnlit(world, slot, nx, nz);
            }
            if (waits) {
                retop.add(column);
                continue;
            }
            retopSince.remove(column);
            for (Slots.Slot slot : held) {
                int cx = slot.realX(nx << MicroSpace.SHIFT) >> 4, cz = slot.realZ(nz << MicroSpace.SHIFT) >> 4;
                // The far terrain too, to the level whose voxels are a normal block: a roof 128 small blocks up is only ever seen so.
                world.terrainChanged(cx, cz, cx + across - 1, cz + across - 1, NORMAL_LEVEL);
                if (TRACE) Microcosm.LOGGER.info("[trace] sky tops and far terrain of normal column {} {} made again after {} ticks (cube columns from {} {}): now {} at its middle", nx, nz, ticks - since, cx, cz, skyTopY((cx << 4) + 64, (cz << 4) + 64));
            }
            break;
        }
        // While someone stays put, check for departures twice a second without tying up a worker.
        if (occupants.waiting() && ticks % 10 == 0) checkOccupants(world);
        // The regions made again meanwhile on the engine's threads are put in; the server never waits for them.
        for (java.util.Iterator<Remaking> each = remaking.iterator(); each.hasNext(); ) {
            Remaking under = each.next();
            if (!under.remake.ready()) continue;
            each.remove();
            checkOccupants(world);
            // A player may have entered since submission. Chunks3 installs a batch as a whole, so
            // discard this completed result and submit the region again without the newly occupied cubes.
            if (occupants.intersects(under.keys)) {
                stale.add(under.region);
                continue;
            }
            int remade = 0;
            try {
                remade = world.finishRemake(under.remake);
            } catch (RuntimeException failed) {
                Microcosm.LOGGER.warn("A region of the small world could not be made again", failed);
            }
            if (TRACE) Microcosm.LOGGER.info("[trace] region {} {} {}: {} of {} stale cubes remade after {} ticks", BlockPos.getX(under.region), BlockPos.getY(under.region), BlockPos.getZ(under.region), remade, under.remake.size(), ticks - under.since);
        }
        if (stale.isEmpty() || remaking.size() >= REMAKES_AT_ONCE) return;
        int cubes = MicroSpace.SCALE >> 4;
        long[] keys = new long[cubes * cubes * cubes];
        for (int done = 0; done < REGIONS_A_TICK && !stale.isEmpty() && remaking.size() < REMAKES_AT_ONCE; done++) {
            long region = stale.removeFirstLong();
            boolean under = false;
            for (Remaking each : remaking) under |= each.region == region;
            // Changed again while it is being made: once more when that is done.
            if (under) { stale.add(region); continue; }
            int nx = BlockPos.getX(region), ny = BlockPos.getY(region), nz = BlockPos.getZ(region);
            Slots.Slot slot = slots.of(nx, ny, nz);
            if (slot == null) {
                if (TRACE) Microcosm.LOGGER.info("[trace] region {} {} {} has no slot", nx, ny, nz);
                continue;
            }
            int cx = slot.realX(nx << MicroSpace.SHIFT) >> 4, cy = slot.realY(ny << MicroSpace.SHIFT) >> 4, cz = slot.realZ(nz << MicroSpace.SHIFT) >> 4;
            int loaded = 0;
            for (int y = 0; y < cubes; y++) for (int z = 0; z < cubes; z++) for (int x = 0; x < cubes; x++) {
                long key = CubeKey.pack(cx + x, cy + y, cz + z);
                if (world.cube(key) != null) keys[loaded++] = key;
            }
            if (loaded == 0) continue;
            checkOccupants(world);
            long[] available = occupants.available(region, keys, loaded);
            ServerCubeWorld.Remake remake = available.length == 0 ? null : world.beginRemake(available);
            if (remake != null) remaking.add(new Remaking(region, remake, ticks, available));
            if (TRACE) {
                int mx = slot.realX((nx << MicroSpace.SHIFT) + 64), my = slot.realY((ny << MicroSpace.SHIFT) + 64), mz = slot.realZ((nz << MicroSpace.SHIFT) + 64);
                Microcosm.LOGGER.info("[trace] region {} {} {} (cubes from {} {} {}): {} of {} loaded, {} stale and being remade, revision {}, makes {} at its middle, normal block there {}",
                        nx, ny, nz, cx, cy, cz, loaded, keys.length, remake == null ? 0 : remake.size(), revision(cx, cy, cz), real(slot, mx, my, mz, true), live(nx, ny, nz) + " / " + source.block(nx, ny, nz));
            }
        }
    }

    private final OccupiedCubes occupants = new OccupiedCubes();
    private int checkedAt;

    /** At most once per server tick, and only for loaded remakes or their deferred cubes. */
    private void checkOccupants(ServerCubeWorld world) {
        if (checkedAt == ticks) return;
        checkedAt = ticks;
        occupants.update(world.level().players().stream()
                .filter(player -> player.isAlive() && !player.isSpectator())
                .map(player -> player.getBoundingBox()), stale);
    }

    /** A region being made again, and the real cube keys submitted to the workers. */
    private record Remaking(long region, ServerCubeWorld.Remake remake, int since, long[] keys) {}

    private final java.util.ArrayList<Remaking> remaking = new java.util.ArrayList<>();
    /** Regions made again at the same time: each takes the engine's near workers for itself while it lasts. */
    private static final int REMAKES_AT_ONCE = 3;

    /**
     * What a cube is made from: the normal blocks its region's terrain reads, which are its own block, the ones round
     * it (the ground runs on across their edges) and a few above and below. When one changes, the cube is made again.
     */
    @Override public int revision(int cubeX, int cubeY, int cubeZ) {
        Slots.Slot slot = slots.atReal(cubeX << 4, cubeZ << 4);
        if (slot == null) return 0;
        int nx = slot.normalX(cubeX << 4), ny = slot.normalY(cubeY << 4), nz = slot.normalZ(cubeZ << 4);
        if (!MicroSpace.covers(nx, nz)) return 0;
        // The wall at a slot's side goes when the sector beside it is given the slot beside this one.
        // Only the cubes at that side hold any of the wall: the rest of the slot is left as it is.
        int ox = (cubeX << 4) - slot.originX(), oz = (cubeZ << 4) - slot.originZ(), hash = 1;
        if (ox == 0 && slots.joined(slot, -1, 0)) hash += 2;
        if (ox == Slots.SIZE - 16 && slots.joined(slot, 1, 0)) hash += 4;
        if (oz == 0 && slots.joined(slot, 0, -1)) hash += 8;
        if (oz == Slots.SIZE - 16 && slots.joined(slot, 0, 1)) hash += 16;
        for (int dy = -BELOW; dy <= ABOVE; dy++) for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
            hash = hash * 31 + Block.getId(source.block(nx + dx, ny + dy, nz + dz));
        }
        // Only cubes with actual garden blocks need a new revision in existing worlds. Chunks3 keeps edited cubes.
        int ly = MicroSpace.local(slot.iy(cubeY << 4));
        if (ly < Gardens.LIMIT && terrain.garden(nx, ny, nz).touches(MicroSpace.local(ox), ly, MicroSpace.local(oz))) {
            hash ^= 0x42454C4C;
        }
        // A raised leaf shell can straddle the top cube of the leaves and either of the first two above.
        if ((ly == MicroSpace.SCALE - 16 || ly < InPlace.RELIEF)
                && terrain(slot).crownTouches(nx, ny, nz, MicroSpace.local(ox), ly, MicroSpace.local(oz))) {
            hash ^= 0x4C454146;
        }
        return hash == 0 ? 1 : hash;
    }

    @Override public String id() { return ID; }
    @Override public void attach(ServerLevel level) {
        this.level = level;
        Microcosm.attached(this);
    }
    @Override public void detach() {
        save();
        Microcosm.detached(this);
        level = null;
    }
    @Override public void serverStopping() { save(); }

    /** Save dirty data with the level, including autosaves and /save-all. */
    public void save() {
        slots.save();
        edits.save();
        builds.save();
    }

    /** Both NBT files keep the last good copy until the replacement is complete. */
    public static void saveData(Path file, CompoundTag data) throws IOException {
        Files.createDirectories(file.getParent());
        Path fresh = Files.createTempFile(file.getParent(), file.getFileName().toString(), ".tmp");
        try {
            NbtIo.writeCompressed(data, fresh);
            try (FileChannel channel = FileChannel.open(fresh, StandardOpenOption.WRITE)) {
                channel.force(true);
            }
            Files.move(fresh, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(fresh);
        }
    }

    // Cubes ----------------------------------------------------------------------------------

    private LevelChunkSection section(BlockState fill, Holder<Biome> biome) {
        LevelChunkSection section = new LevelChunkSection(
                new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, fill, PalettedContainer.Strategy.SECTION_STATES),
                new PalettedContainer<>(biomeIds, biome, PalettedContainer.Strategy.SECTION_BIOMES));
        section.recalcBlockCounts();
        return section;
    }

    /**
     * The small block at a real block of a slot. In the open it is the small world as it stands in place (see
     * {@link InPlace#made}): the ground on each block, the cliffs of the blocks beside it, seas and plants. Inside a
     * full block of the normal world it is that block's own stuff, the same ground carried on down.
     */
    public BlockState real(Slots.Slot slot, int x, int y, int z, boolean plants) {
        if (edge(slot, x, z)) return WALL;
        int ix = slot.ix(x), iy = slot.iy(y), iz = slot.iz(z);
        MicroTerrain terrain = terrain(slot);
        if (InPlace.open(terrain, ix, iy, iz)) {
            BlockState made = InPlace.made(terrain, ix, iy, iz, plants);
            return plants || made.blocksMotion() || !made.getFluidState().isEmpty() ? made : AIR;
        }
        return inside(terrain, ix, iy, iz);
    }

    /**
     * The terrain as seen from a slot's part of the world: a slot's small blocks are numbered by ints that wrap far
     * from X 0 and Z 0, and the view takes each for the normal block of the slot's own sector.
     */
    private MicroTerrain terrain(Slots.Slot slot) { return terrain.near(slot.baseX() + Slots.SPAN / 2, slot.baseZ() + Slots.SPAN / 2); }

    /** Expected support when shrinking from the top of a leaf, or the original search height elsewhere. */
    public int crownFloor(int x, int y, int z) {
        Slots.Slot slot = slots.atReal(x, z);
        if (slot == null) return y;
        int nx = slot.normalX(x), ny = slot.normalY(y), nz = slot.normalZ(z);
        Cell below = cells.at(nx, ny - 1, nz);
        if (!below.hollow() || !below.openTop()) return y;
        int base = MicroSpace.microY(ny);
        int ground = terrain(slot).groundY(MicroSpace.ORIGIN_X + slot.ix(x), slot.iz(z), base + 1);
        return ground == Integer.MIN_VALUE ? y : y + InPlace.RELIEF + (ground - base);
    }

    /** What stands between one slot and the next, which holds another part of the world: nothing is seen of it, and no water passes. */
    private static final BlockState WALL = Blocks.BARRIER.defaultBlockState();

    /** Whether a real column is the outermost of its slot on a side where the small world does not run on into the next slot. */
    private boolean edge(Slots.Slot slot, int x, int z) {
        int dx = x - slot.originX(), dz = z - slot.originZ();
        if (dx != 0 && dz != 0 && dx != Slots.SIZE - 1 && dz != Slots.SIZE - 1) return false;
        return dx == 0 && !slots.joined(slot, -1, 0) || dx == Slots.SIZE - 1 && !slots.joined(slot, 1, 0)
                || dz == 0 && !slots.joined(slot, 0, -1) || dz == Slots.SIZE - 1 && !slots.joined(slot, 0, 1);
    }

    private static BlockState inside(MicroTerrain terrain, int ix, int iy, int iz) {
        int bx = terrain.spaceX(ix), by = iy >> MicroSpace.SHIFT, bz = terrain.spaceZ(iz);
        if (!MicroSpace.covers(bx, by, bz)) return AIR;
        return terrain.at(MicroSpace.microX(bx) + MicroSpace.local(ix), MicroSpace.microY(by) + MicroSpace.local(iy) - InPlace.RELIEF, MicroSpace.microZ(bz) + MicroSpace.local(iz), true);
    }

    /** What a whole cube is, where that is known without looking at each block; else null. */
    private @Nullable BlockState uniform(Slots.Slot slot, int x0, int y0, int z0) {
        if (edge(slot, x0, z0) || edge(slot, x0 + 15, z0 + 15)) return null;
        MicroTerrain terrain = terrain(slot);
        int ix = slot.ix(x0), iy = slot.iy(y0), iz = slot.iz(z0), bx = terrain.spaceX(ix), by = iy >> MicroSpace.SHIFT, bz = terrain.spaceZ(iz);
        if (!MicroSpace.covers(bx, by, bz)) return AIR;
        Cell cell = cells.at(bx, by, bz);
        int ly = MicroSpace.local(iy);
        if (cell.kind() == Kind.SOLID) {
            // Clear of the block below's ground, which stands up into the foot of this one's space as rock does.
            if (ly < 32 || cell.hollow() || cell.sparse() != null) return null;
            if (cell.profile() == null) return cell.bulk();
            return cell.covered() && cell.profile().veins().length == 0 ? cell.profile().core() : null;
        }
        // Not a space with a fence, a wall or a torch standing in it: that has its post to make.
        if (cell.kind() == Kind.AIR && cell.boxes().length == 0 && InPlace.open(terrain, ix, iy, iz)) {
            // Over the ground and the trees on it, away from any cliff: open air.
            if (ly < InPlace.RELIEF + MicroTerrain.TREE_HEIGHT + 16 || InPlace.cliffs(terrain, bx, by, bz)) return null;
            return InPlace.made(terrain, ix, iy, iz).isAir() && InPlace.made(terrain, ix + 15, iy + 15, iz + 15).isAir() ? AIR : null;
        }
        return null;
    }

    @Override public LevelChunkSection generate(int cubeX, int cubeY, int cubeZ) {
        int x0 = cubeX << 4, y0 = cubeY << 4, z0 = cubeZ << 4;
        Slots.Slot slot = slots.atReal(x0, z0);
        // No part of the normal world has this slot yet: nothing is here.
        if (slot == null) return section(AIR, plains);
        Holder<Biome> biome = biomeAt(x0, y0, z0);
        BlockState uniform = uniform(slot, x0, y0, z0);
        if (uniform != null) return section(uniform, biome);
        LevelChunkSection section = section(AIR, biome);
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) for (int y = 0; y < 16; y++) {
            BlockState state = real(slot, x0 + x, y0 + y, z0 + z, true);
            if (!state.isAir()) section.setBlockState(x, y, z, state, false);
        }
        return section;
    }

    private Holder<Biome> biomeAt(int x, int y, int z) {
        Slots.Slot slot = slots.atReal(x, z);
        if (slot == null) return plains;
        int nx = slot.normalX(x), ny = slot.normalY(y), nz = slot.normalZ(z);
        if (!MicroSpace.covers(nx, ny, nz)) return plains;
        Cell cell = cells.at(nx, ny, nz);
        // The air over a block belongs to the world on that block.
        if (cell.kind() == Kind.AIR || cell.kind() == Kind.PLANT) cell = cells.at(nx, ny - 1, nz);
        Profile profile = cell.profile();
        return profile == null ? plains : biomes.getHolderOrThrow(profile.biome());
    }

    @Override public @Nullable Holder<Biome> biome(int x, int y, int z) { return biomeAt(x, y, z); }

    // Heights --------------------------------------------------------------------------------

    /** The real height of the top small block of a normal block's space in a slot, kept inside the world. */
    private static int regionTop(Slots.Slot slot, int normalY) {
        return Math.clamp((long) slot.realY((normalY + 1) << MicroSpace.SHIFT) - 1, CubeWorld.MIN_Y, CubeWorld.MAX_Y);
    }

    /** The lowest the ground of a column can lie: its normal block's top, less the deepest hills can cut. */
    @Override public int surfaceY(int x, int z) {
        Slots.Slot slot = slots.atReal(x, z);
        if (slot == null) return CubeWorld.MIN_Y;
        int nx = slot.normalX(x), nz = slot.normalZ(z);
        if (!MicroSpace.covers(nx, nz)) return CubeWorld.MIN_Y;
        return Math.max(CubeWorld.MIN_Y, regionTop(slot, source.ground(nx, nz)) - Profile.DEEPEST);
    }
    @Override public int lowestGround(int cubeX, int cubeZ) { return surfaceY(cubeX << 4, cubeZ << 4); }
    @Override public int lowestSurface(int cubeX, int cubeZ) { return surfaceY(cubeX << 4, cubeZ << 4); }
    @Override public int highestSurface(int cubeX, int cubeZ) { return skyTopY(cubeX << 4, cubeZ << 4); }

    @Override public int waterY(int x, int z) {
        Slots.Slot slot = slots.atReal(x, z);
        if (slot == null) return Integer.MIN_VALUE;
        int nx = slot.normalX(x), nz = slot.normalZ(z);
        if (!MicroSpace.covers(nx, nz)) return Integer.MIN_VALUE;
        int water = main.waterY(nx, nz);
        if (water == Integer.MIN_VALUE || water < slot.baseY() || water >= slot.baseY() + Slots.SPAN_Y) return Integer.MIN_VALUE;
        return slot.realY(water << MicroSpace.SHIFT) + Seas.TOP;
    }

    /**
     * The top of the highest normal block of the column that is not air, and the ground that stands on it. A small
     * plant does not count: it is no block of the small world, and the sky reaches the ground under it.
     */
    @Override public int skyTopY(int x, int z) {
        Slots.Slot slot = slots.atReal(x, z);
        if (slot == null) return CubeWorld.MIN_Y;
        int nx = slot.normalX(x), nz = slot.normalZ(z);
        if (!MicroSpace.covers(nx, nz)) return CubeWorld.MIN_Y;
        int top = source.top(nx, nz);
        while (top > MicroSpace.NORMAL_MIN_Y && leavesNothing(cells.at(nx, top, nz))) top--;
        int high = regionTop(slot, top) + InPlace.RELIEF;
        // A block with a shape of its own (a layer of snow, a slab, a torch) fills its space only as high as its shape
        // stands, with its ground on that. Counted as a whole block, the top lay a hundred small blocks over a small
        // player standing on snow, above every cube loaded round them, so nothing brought it down: no sky at noon.
        Cells.Cell cell = cells.at(nx, top, nz);
        if (cell.kind() == Kind.SHAPED) high = Math.min(high, slot.realY(top << MicroSpace.SHIFT) + cell.shapeTop() + InPlace.RELIEF);
        return Math.min(CubeWorld.MAX_Y, high);
    }

    /**
     * Whether a block of the normal world that is not air leaves no block in the small world: a plant, or a thing with
     * no shape to walk into (a single layer of snow, a rail's own space, a pressure plate). The sky reaches down
     * through it: counted as the column's top, it shut the sky a whole block's height over open ground, and all the
     * snowy land was dark when small. (From the zone thread's PR 195.)
     */
    private static boolean leavesNothing(Cell cell) {
        return cell.kind() == Kind.PLANT || cell.kind() == Kind.AIR && cell.boxes().length == 0;
    }

    @Override public int seaLevel() { return main.seaLevel(); }
    @Override public int highestGenerated() { return CubeWorld.MAX_Y; }
    @Override public boolean zoomSnapshotsOffThread() { return true; }
    @Override public boolean farBlocks() { return true; }

    @Override public String describe(BlockPos feet) {
        Slots.Slot slot = slots.atReal(feet.getX(), feet.getZ());
        if (slot == null) return "In the small world's space, where nothing is yet";
        int nx = slot.normalX(feet.getX()), ny = slot.normalY(feet.getY()), nz = slot.normalZ(feet.getZ());
        return "In the micro-world, on the block at " + nx + ", " + ny + ", " + nz + " of the normal world";
    }

    // Far terrain ----------------------------------------------------------------------------

    @Override public void farColumn(int level, int columnX, int columnZ, FarColumn out) {
        out.packet = null;
        out.sections.clear();
        java.util.Arrays.fill(out.drops, (short) 0);
        if (level >= NORMAL_LEVEL && (level > NORMAL_LEVEL || main.farBlocks())) normalColumn(level, columnX, columnZ, out);
        else sampledColumn(level, columnX, columnZ, out);
    }

    /**
     * A far column whose voxels are whole normal blocks (or more): the main generator's far column of the same piece
     * of the normal world, lifted into the micro-world's heights. At one block a voxel, what players changed is laid
     * over it.
     */
    private void normalColumn(int level, int columnX, int columnZ, FarColumn out) {
        int normalLevel = level - NORMAL_LEVEL, width = 16 << normalLevel;
        // Nothing here unless filled below: no ground at any height.
        out.bottom = CubeWorld.MIN_Y >> (level + 4);
        Slots.Slot slot = slots.atReal(columnX << (level + 4), columnZ << (level + 4));
        if (slot == null) return;
        int x0 = slot.normalX(columnX << (level + 4)), z0 = slot.normalZ(columnZ << (level + 4));
        // A slot starts on a multiple of 128 normal blocks: columns wider than that do not line up with the normal world's.
        if (Math.floorMod(x0, width) != 0 || Math.floorMod(z0, width) != 0 || Math.floorMod(slot.baseY(), width) != 0) return;
        if (!MicroSpace.covers(x0, z0) || !MicroSpace.covers(x0 + width - 1, z0 + width - 1)) return;
        int normalColumnX = Math.floorDiv(x0, width), normalColumnZ = Math.floorDiv(z0, width);
        FarColumn normal = new FarColumn();
        main.farColumn(normalLevel, normalColumnX, normalColumnZ, normal);
        List<LevelChunkSection> sections = new ArrayList<>(normal.sections);
        int bottom = normal.bottom;
        if (normalLevel == 0) overlay(normalColumnX, normalColumnZ, normal, sections);
        // The slot's lowest normal block is the world's floor: so many sections of this level down.
        int shift = Math.floorDiv(slot.baseY(), width) - (CubeWorld.MIN_Y >> (level + 4));
        int lowest = CubeWorld.MIN_Y >> (level + 4), highest = CubeWorld.MAX_Y >> (level + 4);
        int first = Math.max(0, lowest - (bottom - shift));
        int last = Math.min(sections.size(), highest - (bottom - shift) + 1);
        if (first >= last) return;
        seaSurface(slot, x0, z0, normalLevel, normal, sections, out);
        out.bottom = bottom - shift + first;
        out.sections.addAll(sections.subList(first, last));
    }

    // A normal drop moves the whole stack. Use it only as a depth measurement for an
    // exposed sea voxel, and only when it agrees with still water at this sea level.
    private void seaSurface(Slots.Slot slot, int x0, int z0, int normalLevel, FarColumn normal,
                            List<LevelChunkSection> sections, FarColumn out) {
        int sea = main.seaLevel();
        if (sea < slot.baseY() || sea >= slot.baseY() + Slots.SPAN_Y) return;
        int voxel = 1 << normalLevel, row = sea >> normalLevel, index = (row >> 4) - normal.bottom;
        if (index < 0 || index >= sections.size() || sections.get(index) == null) return;
        int drop = Math.round((voxel - Math.floorMod(sea, voxel) - Far.WATER_SURFACE) * Far.DROP_UNIT);
        BlockState water = Far.water(voxel - drop / (float) Far.DROP_UNIT, voxel);
        if (water == null || water == STILL_WATER) return;
        LevelChunkSection section = sections.get(index);
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            if (Short.toUnsignedInt(normal.drops[x + 16 * z]) != drop
                    || section.getBlockState(x, row & 15, z) != STILL_WATER || covered(sections, index, x, row & 15, z)) continue;
            int nx = x0 + x * voxel, nz = z0 + z * voxel;
            if (normalEditsIn(nx, nz, voxel)
                    || out.editedIn(slot.realX(nx * MicroSpace.SCALE), slot.realZ(nz * MicroSpace.SCALE), voxel * MicroSpace.SCALE)) continue;
            writable(normal, sections, index).setBlockState(x, row & 15, z, water, false);
        }
    }

    private static boolean covered(List<LevelChunkSection> sections, int index, int x, int y, int z) {
        for (int i = index; i < sections.size(); i++) {
            LevelChunkSection section = sections.get(i);
            if (section == null) continue;
            for (int h = i == index ? y + 1 : 0; h < 16; h++) if (!section.getBlockState(x, h, z).isAir()) return true;
        }
        return false;
    }

    private boolean normalEditsIn(int x, int z, int voxel) {
        for (int dz = 0; dz < voxel; dz++) for (int dx = 0; dx < voxel; dx++) {
            if (edits.lowest(x + dx, z + dz) != Integer.MAX_VALUE) return true;
        }
        return false;
    }

    // The list is local but its sections can still belong to the normal generator.
    private static LevelChunkSection writable(FarColumn normal, List<LevelChunkSection> sections, int index) {
        LevelChunkSection section = sections.get(index);
        if (index < normal.sections.size() && section == normal.sections.get(index)) {
            section = new LevelChunkSection(copyStates(section.getStates()), section.getBiomes());
            sections.set(index, section);
        }
        return section;
    }

    // Vanilla copy() keeps the source palette's resize handler. Adding a 17th state would
    // grow the source while the copy still has only four bits per voxel.
    private static PalettedContainer<BlockState> copyStates(PalettedContainer<BlockState> source) {
        if (source instanceof PalettedContainerDeepCopy.ContainerHook<?> hook) {
            try {
                @SuppressWarnings("unchecked")
                var states = (PalettedContainerDeepCopy.ContainerHook<BlockState>) hook;
                return states.chunks3$deepCopy();
            } catch (RuntimeException unsupported) {
                // A modded palette may not support the Chunks3 fast copy.
            }
        }
        var copy = source.recreate();
        BlockState fill = copy.get(0, 0, 0);
        for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            BlockState state = source.get(x, y, z);
            if (state != fill) copy.getAndSetUnchecked(x, y, z, state);
        }
        return copy;
    }

    /** Lays the changed blocks of a 16 by 16 column of normal blocks over its far sections. */
    private void overlay(int chunkX, int chunkZ, FarColumn normal, List<LevelChunkSection> sections) {
        edits.forEachIn(chunkX, chunkZ, (x, y, z, state) -> {
            int index = (y >> 4) - normal.bottom;
            if (index < 0 || index >= Far.MAX_SECTIONS) return;
            while (sections.size() <= index) sections.add(null);
            if (sections.get(index) == null) {
                if (state.isAir()) return;
                sections.set(index, section(AIR, plains));
            }
            writable(normal, sections, index).setBlockState(x & 15, y & 15, z & 15, state.isAir() ? AIR : farState(state), false);
        });
    }

    /** A block as far terrain shows it: whole cubes only. */
    private static BlockState farState(BlockState state) {
        Cell cell = Cells.classify(state, AIR);
        return cell.kind() == Kind.AIR || cell.kind() == Kind.PLANT ? AIR : cell.kind() == Kind.SOLID && cell.profile() != null ? cell.profile().top() : cell.bulk();
    }

    // A coarse centre can fall below a meadow's one-block grass skin. Keep the voxel
    // in place and borrow only the visible grass between this centre and the next.
    private boolean meadowTop(Slots.Slot slot, int x, int y, int z, int voxel) {
        int ny = slot.normalY(y + voxel - 1), base = slot.realY(ny << MicroSpace.SHIFT);
        if (y >= base + InPlace.RELIEF - 1) return false;
        int nx = slot.normalX(x), nz = slot.normalZ(z);
        if (source.top(nx, nz) != ny - 1 || cells.at(nx, ny - 1, nz).profile() != Profile.MEADOW) return false;
        int zero = MicroSpace.microY(ny);
        int ground = terrain(slot).groundY(MicroSpace.ORIGIN_X + slot.ix(x), slot.iz(z), zero + 1);
        if (ground == Integer.MIN_VALUE) return false;
        int top = base + InPlace.RELIEF + (ground - zero);
        // At a shore or cliff the actual block can differ from the meadow profile.
        return top > y && top < y + voxel && real(slot, x, top, z, false).is(Blocks.GRASS_BLOCK);
    }

    // A flowing pool can have still blocks inside it. Check the normal source as well as
    // the actual water line, which may be sand or rock at the edge of a lake.
    private boolean openWater(Slots.Slot slot, int x, int top, int z) {
        int nx = slot.normalX(x), ny = slot.normalY(top), nz = slot.normalZ(z);
        Cell cell = cells.at(nx, ny, nz);
        return cell.original() == Blocks.WATER && cell.sparse() == null && cell.surface()
                && source.top(nx, nz) == ny
                && real(slot, x, top, z, false) == STILL_WATER
                && real(slot, x, top + 1, z, false).isAir();
    }

    /** A far column whose voxels are smaller than a normal block: sampled from the micro-world itself, without its small plants. */
    private void sampledColumn(int level, int columnX, int columnZ, FarColumn out) {
        int voxel = 1 << level, width = 16 * voxel, x0 = columnX * width, z0 = columnZ * width, half = voxel >> 1;
        // Nothing here unless filled below: no ground at any height.
        out.bottom = CubeWorld.MIN_Y >> (level + 4);
        Slots.Slot slot = slots.atReal(x0, z0);
        if (slot == null) return;
        int nx0 = slot.normalX(x0), nx1 = slot.normalX(x0 + width - 1), nz0 = slot.normalZ(z0), nz1 = slot.normalZ(z0 + width - 1);
        if (!MicroSpace.covers(nx0, nz0) || !MicroSpace.covers(nx1, nz1)) return;
        // From the lowest ground in and beside the column (a cliff's foot shows its face) to the highest thing in it.
        int low = Integer.MAX_VALUE, high = Integer.MIN_VALUE;
        for (int nz = nz0 - 1; nz <= nz1 + 1; nz++) for (int nx = nx0 - 1; nx <= nx1 + 1; nx++) {
            if (!MicroSpace.covers(nx, nz)) continue;
            low = Math.min(low, source.ground(nx, nz));
            if (nx >= nx0 && nx <= nx1 && nz >= nz0 && nz <= nz1) high = Math.max(high, source.top(nx, nz));
        }
        int minY = Math.max(regionTop(slot, low) - Profile.DEEPEST - voxel, CubeWorld.MIN_Y);
        int maxY = Math.min(regionTop(slot, high) + InPlace.RELIEF + MicroTerrain.TREE_HEIGHT + 1, CubeWorld.MAX_Y);
        if (maxY < minY) return;
        int bottom = minY >> (level + 4), highest = maxY >> (level + 4);
        // Columns taller than the section budget keep their top, where the view is.
        bottom = Math.max(bottom, highest - Far.MAX_SECTIONS + 1);
        out.bottom = bottom;
        Holder<Biome> biome = biomeAt(x0 + width / 2, regionTop(slot, high), z0 + width / 2);
        // Only the voxel containing the water line needs a fractional fill. Its centre
        // can lie in air (level 4) or in the lake (level 5). Leave the bed in place.
        int waterRow = Seas.TOP / voxel * voxel;
        BlockState waterTop = level == Far.FINEST_LEVEL ? null : Far.water(Seas.TOP - waterRow + Far.WATER_SURFACE, voxel);
        boolean coarse = level > Far.FINEST_LEVEL && level < NORMAL_LEVEL;
        for (int index = 0; index <= highest - bottom; index++) {
            int y0 = (bottom + index) * width;
            LevelChunkSection section = null;
            // The dirt and the first air above it can fall in different sections.
            LevelChunkSection previous = coarse && index > 0 ? out.sections.get(index - 1) : null;
            for (int cz = 0; cz < 16; cz++) for (int cx = 0; cx < 16; cx++) {
                int x = x0 + cx * voxel + half, z = z0 + cz * voxel + half;
                BlockState below = previous == null ? AIR : previous.getBlockState(cx, 15, cz);
                for (int vy = 0; vy < 16; vy++) {
                    int y = y0 + vy * voxel + half;
                    BlockState state = real(slot, x, y, z, level == Far.FINEST_LEVEL);
                    if (waterTop != null && MicroSpace.local(slot.iy(y - half)) == waterRow
                            && (state == STILL_WATER || state.isAir() && below == STILL_WATER)
                            && openWater(slot, x, y - half + Seas.TOP - waterRow, z)
                            && !out.editedIn(x - half, z - half, voxel)) {
                        state = waterTop;
                    }
                    if (!state.isAir()) {
                        if (section == null) section = section(AIR, biome);
                        section.setBlockState(cx, vy, cz, state, false);
                    } else if (coarse && below.is(Blocks.DIRT)
                            && meadowTop(slot, x, y - voxel, z, voxel) && !out.editedIn(x - half, z - half, voxel)) {
                        (vy == 0 ? previous : section).setBlockState(cx, (vy - 1) & 15, cz, Profile.MEADOW.top(), false);
                    }
                    below = state;
                }
            }
            out.sections.add(section);
        }
        // Air at the top is the same as nothing there.
        while (!out.sections.isEmpty() && out.sections.get(out.sections.size() - 1) == null) out.sections.remove(out.sections.size() - 1);
    }
}
