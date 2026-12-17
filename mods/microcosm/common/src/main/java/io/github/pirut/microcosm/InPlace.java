package io.github.pirut.microcosm;

import io.github.pirut.microcosm.gen.Cells;
import io.github.pirut.microcosm.gen.Gardens;
import io.github.pirut.microcosm.gen.MicroGenerator;
import io.github.pirut.microcosm.gen.MicroTerrain;
import io.github.pirut.microcosm.gen.Noise;
import io.github.pirut.microcosm.gen.Profile;
import io.github.pirut.microcosm.gen.Seas;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * The small world where it is: on the blocks of the normal world, 128 times smaller. A small player never leaves
 * the spot they shrank on. The ground, the trees and the rest of a block's small world stand on the block's top, and
 * are solid to anyone small enough to walk on them.
 *
 * <p>A place of the small world is counted in small blocks from the normal world's own origin: small block
 * {@code (ix, iy, iz)} is the 1/128-block cube whose low corner is at {@code (ix, iy, iz) / 128}.
 */
public final class InPlace {
    private InPlace() {}

    /** The size of a small player. */
    public static final double SMALL = 1.0 / MicroSpace.SCALE;
    /** Anything this size or smaller walks on the small world; anything bigger walks through it. */
    public static final double WALKS = 1.0 / 32;
    /** How many small blocks the small ground stands up from a block's top at the most. */
    public static final int RELIEF = Profile.DEEPEST;
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final int SHIFT = Integer.numberOfTrailingZeros(MicroSpace.SCALE), MASK = MicroSpace.SCALE - 1;

    /** The client's own terrain for the level it is in, set by the client; null where it has none. */
    public static volatile Function<Level, MicroTerrain> clientTerrain = level -> null;

    /** The small world's terrain for a level, or null where it has none. */
    public static @Nullable MicroTerrain terrain(Level level) {
        if (level instanceof ServerLevel server) {
            MicroGenerator generator = Microcosm.generator(server);
            return generator == null ? null : generator.terrain();
        }
        return clientTerrain.apply(level);
    }

    /**
     * The small world's terrain for a level as seen from near a place: the view to ask about small blocks there.
     * Small-block ints wrap far from X 0 and Z 0, and the view says which normal block each is in.
     */
    public static @Nullable MicroTerrain terrain(Level level, double x, double z) {
        MicroTerrain terrain = terrain(level);
        return terrain == null ? null : terrain.near(net.minecraft.util.Mth.floor(x), net.minecraft.util.Mth.floor(z));
    }

    /** What players placed and dug, on the client: null where nothing was changed, air where a small block was dug away. */
    public interface Changes {
        @Nullable BlockState at(Level level, long space, int local);
    }

    /** The client's own record of what was placed and dug, set by the client. */
    public static volatile Changes clientChanges = (level, space, local) -> null;

    /** What a player made of a small block: null where nobody changed it, air where it was dug away. */
    public static @Nullable BlockState changed(Level level, int ix, int iy, int iz) {
        MicroTerrain terrain = terrain(level);
        return terrain == null ? null : changed(level, terrain, ix, iy, iz);
    }

    /** The same, with the terrain's view for the place: it says which block space a small block far out lies in. */
    public static @Nullable BlockState changed(Level level, MicroTerrain terrain, int ix, int iy, int iz) {
        long space = BlockPos.asLong(terrain.spaceX(ix), iy >> SHIFT, terrain.spaceZ(iz));
        int local = Builds.local(ix & MASK, iy & MASK, iz & MASK);
        if (level instanceof ServerLevel server) {
            MicroGenerator generator = Microcosm.generator(server);
            if (generator == null) return null;
            Builds.Space held = generator.builds().space(space);
            return held == null ? null : held.blocks.get(local);
        }
        return clientChanges.at(level, space, local);
    }

    /** Whether there is a small world at a small block at all: only in the open, not inside a block of the normal world. */
    public static boolean open(MicroTerrain terrain, int ix, int iy, int iz) {
        int bx = terrain.spaceX(ix), by = iy >> SHIFT, bz = terrain.spaceZ(iz);
        if (!MicroSpace.covers(bx, by, bz) || !MicroSpace.covers(bx, by - 1, bz)) return false;
        Cells.Kind kind = terrain.cells().at(bx, by, bz).kind();
        // Water and lava are part of it too: a block of water is a sea, with a bed and shores. And a slab's, stairs' or
        // chest's own block: the thing itself is small blocks there, with ground on its tops and open air round it.
        return kind == Cells.Kind.AIR || kind == Cells.Kind.PLANT || kind == Cells.Kind.FLUID || kind == Cells.Kind.SHAPED;
    }

    /**
     * The small block of a sea at a place inside a block of water or lava of the normal world: its bed and beaches, the
     * rock of the full blocks beside it deep down, its water plants, and the fluid itself up to the water line.
     */
    public static BlockState sea(MicroTerrain terrain, int ix, int iy, int iz) {
        Seas.Shore shore = Seas.shore(terrain, terrain.spaceX(ix), iy >> SHIFT, terrain.spaceZ(iz));
        int ly = iy & MASK;
        BlockState state = shore.block(shore.bed(ix, iz), ix, ly, iz);
        // Well under the beach the side of a full block is a rock face, as it is in the open.
        // (Not in a waterfall: a ledge of rock under falling water is a foot for it to spread from.)
        if (!state.blocksMotion() && !shore.falls && Seas.under(shore, ly) > 30) {
            BlockState rock = cliff(terrain, ix, iy, iz);
            if (rock != null) return rock;
        }
        return state;
    }

    /**
     * What is left where a small block was dug away: open air, or the water or lava of the sea that flows in.
     */
    public static BlockState dug(MicroTerrain terrain, int ix, int iy, int iz) {
        Cells.Cell cell = terrain.cells().at(terrain.spaceX(ix), iy >> SHIFT, terrain.spaceZ(iz));
        if (cell.kind() != Cells.Kind.FLUID) return AIR;
        Seas.Shore shore = Seas.shore(terrain, terrain.spaceX(ix), iy >> SHIFT, terrain.spaceZ(iz));
        return (iy & MASK) > shore.line ? AIR : shore.fluid;
    }

    /**
     * The small block the terrain itself has at a place in the open, before anything players did: the ground, the trees
     * and the small plants on the ground, which are blocks like any other (looked at, broken, and gone with their floor).
     */
    public static BlockState made(MicroTerrain terrain, int ix, int iy, int iz) {
        return made(terrain, ix, iy, iz, true);
    }

    /** Coarse far columns omit small vegetation, so a single distant sample need not plan a whole garden. */
    public static BlockState made(MicroTerrain terrain, int ix, int iy, int iz, boolean gardens) {
        int bx = terrain.spaceX(ix), by = iy >> SHIFT, bz = terrain.spaceZ(iz);
        Cells.Cell cell = terrain.cells().at(bx, by, bz);
        Cells.Kind kind = cell.kind();
        if (kind == Cells.Kind.FLUID) return sea(terrain, ix, iy, iz);
        // The thing a block space holds, where it is not a whole cube: a slab, stairs or a chest, or a thin thing
        // standing in open air (a fence, a wall, a pane, a torch). Its own shape, in small blocks of what it is made of.
        if (cell.boxes().length > 0 && cell.inside(ix & MASK, iy & MASK, iz & MASK)) {
            return cell.glowTop() && (iy & MASK) >= cell.shapeTop() - 16 ? Blocks.GLOWSTONE.defaultBlockState() : cell.bulk();
        }
        BlockState rock = cliff(terrain, ix, iy, iz);
        if (rock != null) return rock;
        // Something built here long ago, or lost here: there whatever the ground is, or filling in under itself where the ground falls away.
        io.github.pirut.microcosm.gen.Wonders.Built built = kind == Cells.Kind.AIR ? io.github.pirut.microcosm.gen.Wonders.of(terrain, bx, by, bz) : null;
        int at = ix & MASK | (iz & MASK) << 7 | (iy & MASK) << 14;
        if (built != null) {
            BlockState hard = built.hard(at);
            if (hard != null) return hard;
        }
        BlockState ground = ground(terrain, ix, iy, iz);
        if (built != null && ground.isAir()) {
            BlockState soft = built.soft.get(at);
            if (soft != null) return soft;
        }
        if (gardens && kind == Cells.Kind.AIR && ground.isAir() && (iy & MASK) < Gardens.LIMIT) {
            BlockState bell = terrain.garden(bx, by, bz).at(at);
            if (bell != null) return bell;
        }
        if (kind == Cells.Kind.PLANT && !ground.blocksMotion()) {
            // A plant of the normal world stands here, grown of small blocks: over the small grass, not under the ground.
            BlockState grown = io.github.pirut.microcosm.gen.Flora.at(terrain, ix, iy, iz);
            if (grown != null) return grown;
        }
        return ground;
    }

    /** The small ground, trees and small plants at a place in the open. */
    private static BlockState ground(MicroTerrain terrain, int ix, int iy, int iz) {
        int bx = terrain.spaceX(ix), by = iy >> SHIFT, bz = terrain.spaceZ(iz), ly = iy & MASK;
        int mx = MicroSpace.microX(bx) + (ix & MASK), mz = MicroSpace.microZ(bz) + (iz & MASK);
        Cells.Cell here = terrain.cells().at(bx, by, bz);
        // The ground on the tops of a slab, stairs or a chest in this very space.
        BlockState ledge = io.github.pirut.microcosm.gen.Ledges.at(terrain, here, mx, mz, ly);
        if (ledge != null) return ledge;
        if (ly < RELIEF) {
            // The ground of the block underneath, standing up from its top: or from the tops of the slab or stairs underneath.
            Cells.Cell below = terrain.cells().at(bx, by - 1, bz);
            if (below.kind() == Cells.Kind.SHAPED) {
                BlockState over = io.github.pirut.microcosm.gen.Ledges.at(terrain, below, mx, mz, ly + MicroSpace.SCALE);
                return over != null ? over : AIR;
            }
            if (below.kind() != Cells.Kind.SOLID || !below.openTop() || below.profile() == null) return AIR;
        } else if (here.kind() == Cells.Kind.SHAPED) {
            // The open part of a slab's own space, higher up: only what reaches in from trees on the ground below or beside.
            return terrain.reaching(mx, MicroSpace.microY(by) + ly - RELIEF, mz);
        }
        return terrain.at(MicroSpace.microX(bx) + (ix & MASK), MicroSpace.microY(by) + ly - RELIEF, MicroSpace.microZ(bz) + (iz & MASK), true);
    }

    /** How far the rock face on the side of a full block reaches out into the small world beside it, in small blocks, at the most. */
    public static final int CLIFF = 9;

    /**
     * The rock face on the side of a full block of the normal world, where a small world lies beside it: seen from
     * small, a block's side is a cliff 128 small blocks high, not a flat wall. The face stands out from the block by one
     * to eight small blocks, with dents, bulges and ledges that run along it, and is made of what the block is made of:
     * a grass block's cliff has a grass lip over dirt over stone, a sand block's is sand over sandstone. It is ground
     * like any other: walked on, climbed, dug and built on. Null where there is no cliff at a small block.
     */
    public static @Nullable BlockState cliff(MicroTerrain terrain, int ix, int iy, int iz) {
        int lx = ix & MASK, lz = iz & MASK, top = MASK - CLIFF;
        boolean west = lx < CLIFF, east = lx > top, north = lz < CLIFF, south = lz > top;
        if (!west && !east && !north && !south) return null;
        int bx = terrain.spaceX(ix), by = iy >> SHIFT, bz = terrain.spaceZ(iz);
        BlockState rock = null;
        if (west) rock = face(terrain, bx - 1, by, bz, 0, bx << SHIFT, lx, iz, iy, (ix & ~MASK) - 1, iz);
        if (rock == null && east) rock = face(terrain, bx + 1, by, bz, 0, bx + 1 << SHIFT, MASK - lx, iz, iy, (ix | MASK) + 1, iz);
        if (rock == null && north) rock = face(terrain, bx, by, bz - 1, 1, bz << SHIFT, lz, ix, iy, ix, (iz & ~MASK) - 1);
        if (rock == null && south) rock = face(terrain, bx, by, bz + 1, 1, bz + 1 << SHIFT, MASK - lz, ix, iy, ix, (iz | MASK) + 1);
        if (rock == null && (west || east) && (north || south)) rock = corner(terrain, bx, by, bz, west, north, ix, iy, iz);
        return rock;
    }

    /** Whether any side of a block space is the face of a full block, or the edge of a block's ground or corner, so the space has cliffs in it. */
    public static boolean cliffs(MicroTerrain terrain, int bx, int by, int bz) {
        Cells cells = terrain.cells();
        boolean bare = !grounded(cells.at(bx, by - 1, bz));
        for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
            if (dx == 0 && dz == 0) continue;
            if (cells.at(bx + dx, by, bz + dz).kind() == Cells.Kind.SOLID) return true;
            // The ground on a block beside this space, where this space has none of its own: its edge is a cliff too.
            if (bare && (dx == 0 || dz == 0) && grounded(cells.at(bx + dx, by - 1, bz + dz))) return true;
        }
        return false;
    }

    /** Whether a block has small ground standing on its top. */
    private static boolean grounded(Cells.Cell cell) {
        return cell.kind() == Cells.Kind.SOLID && cell.openTop() && cell.profile() != null;
    }

    /**
     * How far the rock of a face stands out from it at a place on it, in small blocks, 1 to 8. The same face of rock
     * runs on along a wall of several blocks, and on up it from block to block, so the noise is of the plane the face is in.
     */
    private static int depth(long seed, int along, int iy) {
        double broad = Noise.smooth(seed, along / 11.0, iy / 7.0);
        double fine = Noise.smooth(seed ^ 0x51L, along / 3.0, iy / 2.5);
        double ledges = Noise.smooth(seed ^ 0x1ED6EL, 0.5, iy / 5.0);
        // Smooth noise keeps near its middle: stretched, so the face has deep dents and bold bulges.
        broad = Math.max(0, Math.min(1, (broad - 0.5) * 2.0 + 0.5));
        return Math.min(CLIFF, 1 + (int) (broad * 4.5 + fine * 1.8 + ledges * 2.0));
    }

    private static long faceSeed(MicroTerrain terrain, int plane, int axis) { return Noise.hash(terrain.seed() ^ 0x5C1FFL, plane, axis); }

    /**
     * The cliff of one face at a small block {@code out} small blocks out from it, or null. {@code axis} is 0 for a face
     * across x and 1 for one across z, {@code plane} where the face is, {@code along} the small block along the face;
     * {@code ex}, {@code ez} is the column just inside the face, in the block space beside this one.
     *
     * <p>A face does not stop at the top of its block. The small ground on the block stands up to 28 small blocks over
     * the block's top, and where the space beside it has no ground of its own (a step down in the land) that ground
     * would end in a sheer flat wall right on the block's edge. The rock face runs on up it instead: the same dents and
     * bulges, made of the ground's own edge, falling away outwards, so that a block's edge is one hillside from the foot
     * of the block to the grass on top.
     */
    private static @Nullable BlockState face(MicroTerrain terrain, int nx, int ny, int nz, int axis, int plane, int out, int along, int iy, int ex, int ez) {
        Cells.Cell cell = terrain.cells().at(nx, ny, nz);
        if (cell.kind() != Cells.Kind.SOLID) {
            if ((iy & MASK) >= RELIEF || cell.kind() == Cells.Kind.SHAPED || cell.kind() == Cells.Kind.FLUID) return null;
            if (!grounded(terrain.cells().at(nx, ny - 1, nz))) return null;
            // Only where this space has no ground of its own to meet the other's with.
            // Which side of the plane, by the difference: small-block ints wrap, and at the wrap the greater is not the further on.
            int bx = axis == 0 ? (ex - plane >= 0 ? nx - 1 : nx + 1) : nx, bz = axis == 1 ? (ez - plane >= 0 ? nz - 1 : nz + 1) : nz;
            if (grounded(terrain.cells().at(bx, ny - 1, bz))) return null;
            if (out >= depth(faceSeed(terrain, plane, axis), along, iy)) return null;
            // The edge of the ground itself, lower the further out: its top block (grass, sand) is the top of the slope.
            BlockState edge = ground(terrain, ex, iy + out / 2, ez);
            if (!edge.blocksMotion() || edge.is(net.minecraft.tags.BlockTags.LOGS) || edge.is(net.minecraft.tags.BlockTags.LEAVES)) return null;
            return edge;
        }
        long seed = faceSeed(terrain, plane, axis);
        if (out >= depth(seed, along, iy)) return null;
        // The grass on a block's top edge is that block's own, right to its corners.
        if (cell.openTop() && cell.profile() != null && !cell.hollow() && (iy & MASK) == MASK) return cell.profile().top();
        // What the rock is made of is asked a little way off along the face and up or down it, the way wandering with
        // smooth noise: where a block of sand stands beside or on a block of dirt, the one runs into the other in
        // tongues, and the wall has no straight line down it at a block's edge.
        // Broad tongues, smaller ones on them, and single blocks at random along their edges.
        long speck = Noise.hash(seed ^ 0x5BECL, along, iy);
        // Layers too: every few blocks of height the one reaches a different way into the other, as beds of rock do.
        int far = along + (int) Math.round(swing(Noise.smooth(seed ^ 0xA10L, along / 34.0, iy / 44.0)) * SMEAR
                + swing(Noise.smooth(seed ^ 0xA12L, along / 70.0, iy / 5.0)) * BEDS
                + (Noise.smooth(seed ^ 0xA11L, along / 8.0, iy / 10.0) - 0.5) * 2 * FINE_SMEAR + ((speck & 0xFF) / 255.0 - 0.5) * 4);
        int high = iy + (int) Math.round((Noise.smooth(seed ^ 0xB17L, along / 30.0, iy / 22.0) - 0.5) * 2 * FINE_SMEAR
                + (Noise.smooth(seed ^ 0xB18L, along / 10.0, iy / 7.0) - 0.5) * 2 * SPECK + ((speck >> 8 & 0xFF) / 255.0 - 0.5) * 2);
        if (far >> SHIFT != along >> SHIFT || high >> SHIFT != iy >> SHIFT) {
            Cells.Cell other = axis == 0 ? terrain.cells().at(nx, high >> SHIFT, terrain.spaceZ(far)) : terrain.cells().at(terrain.spaceX(far), high >> SHIFT, nz);
            if (other.kind() == Cells.Kind.SOLID && !other.hollow() && !cell.hollow()) return rock(other, seed, along, high, out, false);
        }
        return rock(cell, seed, along, iy, out, false);
    }

    /**
     * How far, in small blocks, what a face is made of reaches across the edge of its block into the face of the next:
     * in broad tongues, in beds a few blocks high, in the smaller tongues on them, and block by block at random.
     */
    private static final int SMEAR = 30, BEDS = 22, FINE_SMEAR = 9, SPECK = 5;

    /** Smooth noise, which keeps near its middle, spread to the whole of -1 to 1. */
    private static double swing(double noise) {
        return Math.max(-1, Math.min(1, (noise - 0.5) * 2.4));
    }

    /**
     * What the rock of a full block's face is made of at a place: its filler high up, and clumps of its core and what
     * runs through that showing more and more further down. A block with another on top of it is deep rock all the
     * way, so a wall several blocks high is one face and not a band to each block. {@code lip} gives the top row of a
     * block with open ground its top block (grass over dirt).
     */
    private static BlockState rock(Cells.Cell cell, long seed, int along, int iy, int out, boolean lip) {
        int down = MASK - (iy & MASK);
        Profile profile = cell.profile();
        if (cell.hollow() || profile == null) {
            BlockState sparse = cell.sparse();
            return sparse != null && Noise.hash(seed, along / 2, iy / 2, out) % 1000 < 25 ? sparse : cell.bulk();
        }
        if (lip && cell.openTop() && down == 0) return profile.top();
        if (cell.covered()) down += MASK + 1;
        double fillers = 0.62 + Math.clamp((96 - down) / 64.0, 0.0, 0.5);
        if (Noise.smooth(seed ^ 0xC0BEL, along / 6.0, iy / 6.0) < fillers) return profile.filler();
        BlockState vein = Profile.pick(profile.veins(), (int) (Noise.hash(seed, along / 3, iy / 3, out / 3) % 1000));
        return vein != null ? vein : profile.core();
    }

    /**
     * The corner of a full block that stands cornerwise to a space, with open air on both sides of the corner: the rock
     * of its two faces met each other's ends in mid air there, each cut off square at the block's edge. The corner is
     * filled out as far as each face stands out at its end, so the two faces turn the corner as one.
     */
    private static @Nullable BlockState corner(MicroTerrain terrain, int bx, int by, int bz, boolean west, boolean north, int ix, int iy, int iz) {
        int nx = west ? bx - 1 : bx + 1, nz = north ? bz - 1 : bz + 1;
        Cells.Cell cell = terrain.cells().at(nx, by, nz);
        if (cell.kind() != Cells.Kind.SOLID) return null;
        // With a full block on either side there is a face there already, and no corner in the open.
        if (terrain.cells().at(nx, by, bz).kind() == Cells.Kind.SOLID || terrain.cells().at(bx, by, nz).kind() == Cells.Kind.SOLID) return null;
        int lx = ix & MASK, lz = iz & MASK;
        int planeX = west ? bx << SHIFT : bx + 1 << SHIFT, planeZ = north ? bz << SHIFT : bz + 1 << SHIFT;
        int outX = west ? lx : MASK - lx, outZ = north ? lz : MASK - lz;
        // Each face as it is at its last small block before the corner.
        int endZ = north ? planeZ - 1 : planeZ, endX = west ? planeX - 1 : planeX;
        long seedX = faceSeed(terrain, planeX, 0), seedZ = faceSeed(terrain, planeZ, 1);
        if (outX >= depth(seedX, endZ, iy) || outZ >= depth(seedZ, endX, iy)) return null;
        return outX <= outZ ? rock(cell, seedX, endZ, iy, outX, true) : rock(cell, seedZ, endX, iy, outZ, true);
    }

    /** The small block at a place, with what players placed and dug; null where there is no small world. */
    public static @Nullable BlockState block(Level level, MicroTerrain terrain, int ix, int iy, int iz) {
        if (!open(terrain, ix, iy, iz)) return null;
        BlockState changed = changed(level, terrain, ix, iy, iz);
        if (changed == null) return made(terrain, ix, iy, iz);
        return changed.isAir() ? dug(terrain, ix, iy, iz) : changed;
    }

    /**
     * The outline of a small block, in its own cube (0 to 1 each way): what is looked at and outlined. The game sets
     * flowers off from the middle of their block by where they stand, and the small world draws them so, by their place
     * in small blocks; the outline is asked for at the same place, so it is where the flower is drawn.
     */
    public static VoxelShape shape(BlockState state, int ix, int iy, int iz) {
        return state.getShape(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, new BlockPos(ix, iy, iz));
    }

    /** How far the game draws a small block's model from its cube's own corner: nothing for most, a nudge for grass and flowers. */
    public static Vec3 nudge(BlockState state, int ix, int iy, int iz) {
        return state.getOffset(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, new BlockPos(ix, iy, iz));
    }

    /** Whether a small block is solid. */
    public static boolean solid(Level level, MicroTerrain terrain, int ix, int iy, int iz) {
        BlockState state = block(level, terrain, ix, iy, iz);
        return state != null && state.blocksMotion();
    }

    /** How far a small player reaches, in small blocks: checked with a little to spare. */
    private static final double REACH = 7;
    /** When each player last broke a small block, in game time. */
    private static final java.util.Map<ServerPlayer, Long> BROKE = new java.util.WeakHashMap<>();

    /**
     * A small player places the block in their hand at a small block, or breaks the small block there. The player's own
     * game has shown it already; whatever comes of it here is sent back, so the two agree.
     */
    public static void edit(ServerPlayer player, io.github.pirut.microcosm.net.TinyEditPayload asked) {
        int ix = asked.x(), iy = asked.y(), iz = asked.z();
        boolean place = asked.action() == io.github.pirut.microcosm.net.TinyEditPayload.PLACE;
        ServerLevel level = player.serverLevel();
        MicroGenerator generator = Microcosm.generator(level);
        if (generator == null || player.getScale() > WALKS || player.isSpectator() || !player.isAlive()) return;
        int scale = MicroSpace.SCALE;
        MicroTerrain terrain = generator.terrain().near(player.getBlockX(), player.getBlockZ());
        long space = BlockPos.asLong(terrain.spaceX(ix), iy >> SHIFT, terrain.spaceZ(iz));
        int local = Builds.local(ix & MASK, iy & MASK, iz & MASK);
        Vec3 eye = player.getEyePosition();
        // Where the small block is in the world: its number alone wraps far out.
        double px = terrain.placeX(ix), py = (double) iy / scale, pz = terrain.placeZ(iz), side = 1.0 / scale;
        double dx = px + side / 2 - eye.x, dy = py + side / 2 - eye.y, dz = pz + side / 2 - eye.z;
        boolean done = false;
        BlockState now = dx * dx + dy * dy + dz * dz > REACH * REACH / (scale * scale) ? null : block(level, terrain, ix, iy, iz);
        if (asked.action() == io.github.pirut.microcosm.net.TinyEditPayload.USE) {
            if (now != null && SmallBlocks.works(now)) SmallBlocks.use(player, now);
            return;
        }
        if (now != null && generator.builds().full(space, local)) {
            // Told why, and told what is really there: their game has shown the change already.
            SmallBlocks.say(player, SmallBlocks.FULL);
            TinyWorld.changed(level, generator, space, local, false, player);
            return;
        }
        if (now != null && place) {
            AABB cube = new AABB(px, py, pz, px + side, py + side, pz + side);
            // Into open air, or over what gives way to a block at full size too (grass, ferns, water): not over a flower.
            if ((now.isAir() || now.canBeReplaced()) && player.getMainHandItem().getItem() instanceof BlockItem) {
                BlockState state = SmallBlocks.placed(player.getMainHandItem(), SmallBlocks.face(asked.face()), asked.upper(), player);
                if (state == null) SmallBlocks.say(player, SmallBlocks.WONT_WORK);
                else if (!(state.blocksMotion() && cube.intersects(player.getBoundingBox()))) {
                    done = generator.builds().set(space, local, state);
                    if (done) {
                        sound(level, player, cube, state.getSoundType(), state.getSoundType().getPlaceSound());
                        // The block is used up, as any block put down is.
                        if (!player.isCreative()) player.getMainHandItem().shrink(1);
                    }
                }
            }
        } else if (now != null && !now.isAir() && !(now.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock)) {
            BlockPos at = player.blockPosition();
            boolean free = player.isCreative();
            // Breaking takes as long as the game takes over a block of the kind with what is in hand: one sent too
            // soon after the last is refused, and the player's game is told the block is still there.
            float pace = free ? 1 : now.getDestroyProgress(player, level, at);
            long time = level.getGameTime();
            Long last = BROKE.get(player);
            boolean soon = !free && pace < 1 && last != null && time - last < Math.ceil(1 / pace) * 0.7 - 2;
            if (pace > 0 && !soon) {
                // What was put there goes; what the ground itself has there is marked as dug away.
                done = generator.builds().set(space, local, made(terrain, ix, iy, iz).isAir() ? null : AIR);
            }
            if (done) {
                BROKE.put(player, time);
                sound(level, player, new AABB(px, py, pz, px, py, pz),
                        now.getSoundType(), now.getSoundType().getBreakSound());
                if (!free) {
                    // What the block drops goes straight to the one who broke it: an item on the ground is a boulder here.
                    ItemStack tool = player.getMainHandItem();
                    List<ItemStack> drops = !now.requiresCorrectToolForDrops() || tool.isCorrectToolForDrops(now)
                            ? Block.getDrops(now, level, at, null, player, tool.copy()) : List.of();
                    tool.mineBlock(level, now, at, player);
                    for (ItemStack drop : drops) player.getInventory().placeItemBackInInventory(drop);
                    player.causeFoodExhaustion(0.005F);
                }
            }
        }
        TinyWorld.changed(level, generator, space, local, done, player);
        if (done) settle(level, generator, player, ix, iy, iz);
    }

    /**
     * Block updates in the small world, after a small block changed: a plant, a torch or a carpet with nothing under it
     * any more breaks, and sand and gravel with nothing under them fall, as they do at full size. Each change is passed on
     * to whatever stood on it in turn.
     */
    private static void settle(ServerLevel level, MicroGenerator generator, ServerPlayer player, int ix, int iy, int iz) {
        MicroTerrain terrain = generator.terrain().near(player.getBlockX(), player.getBlockZ());
        java.util.ArrayDeque<int[]> next = new java.util.ArrayDeque<>();
        next.add(new int[] {ix, iy, iz});
        around(next, ix, iy, iz);
        for (int budget = 512; budget > 0 && !next.isEmpty(); budget--) {
            int[] at = next.poll();
            int x = at[0], y = at[1], z = at[2];
            BlockState state = block(level, terrain, x, y, z);
            if (state == null || state.isAir()) continue;
            BlockState below = block(level, terrain, x, y - 1, z);
            boolean floor = below == null || below.blocksMotion();
            if (floor) continue;
            if (state.getBlock() instanceof net.minecraft.world.level.block.FallingBlock) {
                int land = y - 1;
                while (y - land < 256) {
                    BlockState under = block(level, terrain, x, land - 1, z);
                    if (under == null || under.blocksMotion()) break;
                    land--;
                }
                BlockState there = block(level, terrain, x, land, z);
                if (there == null || there.blocksMotion()) continue;
                put(level, generator, player, x, y, z, null);
                put(level, generator, player, x, land, z, state);
                around(next, x, y, z);
            } else if (needsFloor(state)) {
                put(level, generator, player, x, y, z, null);
                if (!player.isCreative()) {
                    for (ItemStack drop : Block.getDrops(state, level, player.blockPosition(), null)) player.getInventory().placeItemBackInInventory(drop);
                }
                around(next, x, y, z);
            }
        }
    }

    private static void around(java.util.ArrayDeque<int[]> next, int x, int y, int z) {
        next.add(new int[] {x, y + 1, z});
        next.add(new int[] {x + 1, y, z});
        next.add(new int[] {x - 1, y, z});
        next.add(new int[] {x, y, z + 1});
        next.add(new int[] {x, y, z - 1});
    }

    /** Whether a block stands only on a floor: plants, floor torches, carpets, snow and rails. */
    private static boolean needsFloor(BlockState state) {
        Block block = state.getBlock();
        return block instanceof net.minecraft.world.level.block.BushBlock || block instanceof net.minecraft.world.level.block.CarpetBlock
                || block instanceof net.minecraft.world.level.block.SnowLayerBlock || block instanceof net.minecraft.world.level.block.BaseRailBlock
                || block instanceof net.minecraft.world.level.block.TorchBlock && !(block instanceof net.minecraft.world.level.block.WallTorchBlock)
                || block instanceof net.minecraft.world.level.block.CactusBlock || block instanceof net.minecraft.world.level.block.SugarCaneBlock;
    }

    /** Puts a block at a small place, or takes it away (null), and tells the players near. */
    private static void put(ServerLevel level, MicroGenerator generator, ServerPlayer by, int x, int y, int z, @Nullable BlockState state) {
        MicroTerrain terrain = generator.terrain().near(by.getBlockX(), by.getBlockZ());
        long space = BlockPos.asLong(terrain.spaceX(x), y >> SHIFT, terrain.spaceZ(z));
        int local = Builds.local(x & MASK, y & MASK, z & MASK);
        BlockState made = made(terrain, x, y, z);
        BlockState change = state == null ? made.isAir() ? null : AIR : state == made ? null : state;
        boolean done = generator.builds().set(space, local, change);
        if (done) TinyWorld.changed(level, generator, space, local, true, by);
    }

    /** The game's own sound for a block broken or put down, for everyone near but the one who did it: their game plays it at once. */
    private static void sound(ServerLevel level, ServerPlayer by, AABB at, net.minecraft.world.level.block.SoundType type, net.minecraft.sounds.SoundEvent sound) {
        level.playSound(by, at.minX, at.minY, at.minZ, sound, net.minecraft.sounds.SoundSource.BLOCKS, (type.getVolume() + 1.0F) / 2.0F, type.getPitch() * 0.8F);
    }

    /** What an entity moving through a box can run into, with the small world's blocks added for one small enough. */
    public static List<VoxelShape> shapes(Entity entity, AABB box, List<VoxelShape> others) {
        if (Sized.of(entity) > WALKS) return others;
        MicroTerrain terrain = terrain(entity.level(), entity.getX(), entity.getZ());
        if (terrain == null) return others;
        int scale = MicroSpace.SCALE;
        // Counted in longs: far from X 0 and Z 0 there are more small blocks than an int counts. The terrain is asked
        // with the int each wraps to, and the shapes stand where the longs say.
        long x0 = (long) Math.floor(box.minX * scale), z0 = (long) Math.floor(box.minZ * scale);
        long x1 = (long) Math.floor(box.maxX * scale), z1 = (long) Math.floor(box.maxZ * scale);
        int y0 = (int) Math.floor(box.minY * scale), y1 = (int) Math.floor(box.maxY * scale);
        if ((x1 - x0 + 1) * (y1 - y0 + 1) * (z1 - z0 + 1) > 32_768) return others;
        List<VoxelShape> all = null;
        try {
            for (long ix = x0; ix <= x1; ix++) for (long iz = z0; iz <= z1; iz++) for (int iy = y0; iy <= y1; iy++) {
                if (!solid(entity.level(), terrain, (int) ix, iy, (int) iz)) continue;
                if (all == null) all = new ArrayList<>(others);
                all.add(Shapes.create((double) ix / scale, (double) iy / scale, (double) iz / scale,
                        (double) (ix + 1) / scale, (double) (iy + 1) / scale, (double) (iz + 1) / scale));
            }
        } catch (RuntimeException failure) {
            return others;
        }
        return all == null ? others : all;
    }

    /** The solid small block a small entity stands on, or null when it stands on none. */
    public static @Nullable BlockState underfoot(Entity entity) {
        MicroTerrain terrain = terrain(entity.level(), entity.getX(), entity.getZ());
        if (terrain == null) return null;
        int scale = MicroSpace.SCALE;
        try {
            BlockState state = block(entity.level(), terrain, MicroSpace.small(entity.getX()), (int) Math.floor(entity.getY() * scale - 0.2),
                    MicroSpace.small(entity.getZ()));
            return state != null && state.blocksMotion() ? state : null;
        } catch (RuntimeException failure) {
            return null;
        }
    }

    /** The height to stand at in a spot: on the highest small block at or a little over the feet, or where the feet are. */
    public static double floor(Level level, MicroTerrain terrain, double x, double y, double z) {
        int scale = MicroSpace.SCALE;
        terrain = terrain.near(net.minecraft.util.Mth.floor(x), net.minecraft.util.Mth.floor(z));
        int ix = MicroSpace.small(x), iz = MicroSpace.small(z), feet = (int) Math.floor(y * scale);
        for (int iy = feet + RELIEF + 2; iy >= feet - 2; iy--) {
            if (solid(level, terrain, ix, iy, iz)) return (double) (iy + 1) / scale;
        }
        return y;
    }
}
