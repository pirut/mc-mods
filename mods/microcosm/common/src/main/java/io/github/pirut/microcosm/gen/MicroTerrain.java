package io.github.pirut.microcosm.gen;

import io.github.pirut.microcosm.MicroSpace;
import io.github.pirut.microcosm.gen.Cells.Cell;
import io.github.pirut.microcosm.gen.Cells.Kind;
import java.util.EnumMap;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The micro-world as one function: the block at any micro position, worked out from the normal block whose region it
 * lies in and that block's neighbours. Cubes and far terrain both sample it, so they always agree.
 *
 * <p>A normal block with a {@link Profile} and open air above has shaped ground on its top: hills cut into its top
 * {@link Profile#DEEPEST} blocks, a top block, filler and rock, with trees and plants standing on it and reaching
 * into the air block above. Where two such blocks meet at the same height their hills and ground blend across the
 * seam; where they meet at different heights the higher one's side is a cliff. Any thread.
 */
public final class MicroTerrain {
    private static final BlockState AIR = Blocks.AIR.defaultBlockState(), WATER = Blocks.WATER.defaultBlockState();
    /** How high a fluid stands in a region with no fluid above it, of 128. */
    public static final int FLUID_TOP = 112;
    /** Trees stand one to a plot of this many blocks across, reach this far sideways and stand this tall at most. */
    static final int PLOT = 12, TREE_REACH = 3, TREE_HEIGHT = 15;
    /** How thick the shell of a hollow region (a leaf block's) is. */
    private static final int SHELL = 3;
    private static final long HILLS = 0x48494C4CL, FINE = 0x46494E45L, SEAM = 0x5345414DL, TREES = 0x54524545L, PLANTS = 0x504C4E54L,
            VEINS = 0x5645494EL, SHAFTS = 0x53484654L;
    private static final int MEMO = 32;

    private final Cells cells;
    private final Gardens gardens;
    private final long seed;
    /**
     * Where this view of the terrain looks: small-block ints wrap round every 2^25 normal blocks, and a view takes each
     * for the normal block nearest this one. The first view looks at X 0, Z 0, which is right for everything within
     * 2^24 blocks of there; {@link #near} gives the view for anywhere else.
     */
    private final int nearX, nearZ;
    /** Every view of this terrain, by where it looks: they share the cells and the memo. */
    private final MicroTerrain[] views;
    private static final int VIEW_SHIFT = 22, VIEW_REACH = 8, VIEW_SPAN = VIEW_REACH * 2 + 1;

    /** The open ground of one micro column in one normal layer: its height and which profile's ground it is. */
    private static final class Ground {
        int x, z, nx, nz, layer, epoch = -1;
        /** Absolute micro Y of the ground's top block. */
        int y;
        Profile surface;
    }
    private final ThreadLocal<Ground[]> memo;

    public MicroTerrain(Cells cells, long seed) {
        this(cells, seed, Gardens.Heads.registered());
    }

    MicroTerrain(Cells cells, long seed, Gardens.Heads heads) {
        this.gardens = new Gardens(heads);
        this.cells = cells;
        this.seed = seed;
        this.nearX = 0;
        this.nearZ = 0;
        this.views = new MicroTerrain[VIEW_SPAN * VIEW_SPAN];
        this.views[VIEW_REACH * VIEW_SPAN + VIEW_REACH] = this;
        this.memo = ThreadLocal.withInitial(() -> {
            Ground[] grounds = new Ground[MEMO];
            for (int i = 0; i < MEMO; i++) grounds[i] = new Ground();
            return grounds;
        });
    }

    private MicroTerrain(MicroTerrain first, int nearX, int nearZ) {
        this.cells = first.cells;
        this.gardens = first.gardens;
        this.seed = first.seed;
        this.nearX = nearX;
        this.nearZ = nearZ;
        this.views = first.views;
        this.memo = first.memo;
    }

    /**
     * This terrain as seen from near a normal column: the view to ask about small blocks there. The same terrain; only
     * which normal block a wrapped small-block int is taken for differs. Views are kept, one to each 2^22 blocks each
     * way, so this is cheap to call for every block.
     */
    public MicroTerrain near(int normalX, int normalZ) {
        int qx = Math.clamp(normalX + (1 << VIEW_SHIFT - 1) >> VIEW_SHIFT, -VIEW_REACH, VIEW_REACH);
        int qz = Math.clamp(normalZ + (1 << VIEW_SHIFT - 1) >> VIEW_SHIFT, -VIEW_REACH, VIEW_REACH);
        if (qx << VIEW_SHIFT == nearX && qz << VIEW_SHIFT == nearZ) return this;
        int at = (qx + VIEW_REACH) * VIEW_SPAN + qz + VIEW_REACH;
        MicroTerrain view = views[at];
        // Two threads may each make one: they are the same in all that matters, and either will do.
        if (view == null) views[at] = view = new MicroTerrain(this, qx << VIEW_SHIFT, qz << VIEW_SHIFT);
        return view;
    }

    /** Whether this view will do for small blocks round a normal column: it lies well within the view's reach. */
    public boolean sees(int normalX, int normalZ) {
        return Math.abs((long) normalX - nearX) < 1 << 23 && Math.abs((long) normalZ - nearZ) < 1 << 23;
    }

    /** The normal block a micro block lies in, for this view. */
    public int normalX(int microX) { return MicroSpace.near(MicroSpace.normalX(microX), nearX); }
    public int normalZ(int microZ) { return MicroSpace.near(MicroSpace.normalZ(microZ), nearZ); }

    /** The normal block (block space) a small block numbered in place ({@code normal * 128 + local}) lies in, for this view. */
    public int spaceX(int ix) { return MicroSpace.near(ix >> MicroSpace.SHIFT, nearX); }
    public int spaceZ(int iz) { return MicroSpace.near(iz >> MicroSpace.SHIFT, nearZ); }

    /**
     * A micro column's number along X or Z counted on past where the int wraps, for a column in a known normal block:
     * what smooth noise and the plots of trees are laid out by, so that the land runs on unbroken over the lines where
     * the ints start again. The same number as the int wherever the int has not wrapped.
     */
    private static long wideX(int microX, int nx) { return ((long) nx << MicroSpace.SHIFT) + MicroSpace.local(microX) + MicroSpace.ORIGIN_X; }
    private static long wideZ(int microZ, int nz) { return ((long) nz << MicroSpace.SHIFT) + MicroSpace.local(microZ); }

    /** Where the low corner of a small block numbered in place is in the normal world, for this view. */
    public double placeX(int ix) { return spaceX(ix) + (double) MicroSpace.local(ix) / MicroSpace.SCALE; }
    public double placeZ(int iz) { return spaceZ(iz) + (double) MicroSpace.local(iz) / MicroSpace.SCALE; }

    public Cells cells() { return cells; }

    /** Bell clusters in the air space at these normal coordinates, shared by real cubes and both miniature views. */
    public Gardens.Layout garden(int bx, int by, int bz) { return gardens.of(this, bx, by, bz); }

    /** The seed the terrain is made from, for a client to make the same terrain: it does not give the world's seed away. */
    public long seed() { return seed; }

    /** The terrain's seed for a world's seed: one way, so that sending it to clients tells them nothing of the world's. */
    public static long seedOf(long worldSeed) {
        try {
            byte[] hash = java.security.MessageDigest.getInstance("SHA-256").digest(("microcosm:" + worldSeed).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return java.nio.ByteBuffer.wrap(hash).getLong();
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    /** Takes the open ground of one normal block, column by column. */
    public interface Columns {
        /**
         * @param sunk  how far the ground's top block is under the top of the normal block: 0 for level with it
         * @param plant the small plant on it, or null
         */
        void column(int localX, int localZ, int sunk, Profile surface, @Nullable BlockState plant);
    }

    /** The shaped ground on a normal block's open top, every {@code step}th column of it each way; false, and nothing, for a block with none. */
    public boolean surface(int nx, int ny, int nz, int step, Columns out) {
        Cell cell = cells.at(nx, ny, nz);
        if (cell.kind() != Kind.SOLID || !cell.openTop() || cell.profile() == null) return false;
        int x0 = MicroSpace.microX(nx), z0 = MicroSpace.microZ(nz), top = MicroSpace.microY(ny) + MicroSpace.SCALE - 1;
        for (int lz = 0; lz < MicroSpace.SCALE; lz += step) for (int lx = 0; lx < MicroSpace.SCALE; lx += step) {
            Ground ground = ground(x0 + lx, z0 + lz, nx, ny, nz, cell.profile());
            BlockState plant = Profile.pick(ground.surface.plants(), (int) (Noise.hash(seed ^ PLANTS, x0 + lx, z0 + lz) % 1000));
            out.column(lx, lz, top - ground.y, ground.surface, plant);
        }
        return true;
    }

    /** Takes the blocks of the trees on one normal block. */
    public interface TreeBlocks {
        /** @param y blocks above the top of the normal block: 0 for the first above it, less for those sunk in it with the ground */
        void block(int localX, int y, int localZ, BlockState state);
    }

    /** Tree blocks at their actual heights, including any below the normal block's top. */
    public void trees(int nx, int ny, int nz, TreeBlocks out) {
        trees(nx, ny, nz, (x, y, z, sunk, state) -> out.block(x, y, z, state));
    }

    /** As in {@link TreeBlocks}, with the depth of the tree's root even for leaves in another normal block. */
    public interface RootedTreeBlocks {
        void block(int localX, int y, int localZ, int sunk, BlockState state);
    }

    public void trees(int nx, int ny, int nz, RootedTreeBlocks out) {
        Cell cell = cells.at(nx, ny, nz);
        if (cell.kind() != Kind.SOLID || !cell.openTop() || cell.profile() == null) return;
        int last = MicroSpace.SCALE - 1;
        // Plots are counted in longs: the same plots as the ints give, and on past where the ints wrap.
        long x0 = wideX(0, nx), z0 = wideZ(0, nz);
        for (long plotX = Math.floorDiv(x0 - TREE_REACH, PLOT); plotX <= Math.floorDiv(x0 + last + TREE_REACH, PLOT); plotX++) {
            for (long plotZ = Math.floorDiv(z0 - TREE_REACH, PLOT); plotZ <= Math.floorDiv(z0 + last + TREE_REACH, PLOT); plotZ++) {
                long roll = Noise.hash(seed ^ TREES, (int) plotX, (int) plotZ);
                long wideTreeX = plotX * PLOT + 3 + (int) (roll % 6), wideTreeZ = plotZ * PLOT + 3 + (int) ((roll >> 8) % 6);
                int treeX = (int) wideTreeX, treeZ = (int) wideTreeZ;
                int tnx = MicroSpace.near(MicroSpace.normalX(treeX), nx), tnz = MicroSpace.near(MicroSpace.normalZ(treeZ), nz);
                Cell under = cells.at(tnx, ny, tnz);
                if (under.kind() != Kind.SOLID || !under.openTop() || under.profile() == null) continue;
                Ground ground = ground(treeX, treeZ, tnx, ny, tnz, under.profile());
                Profile.Tree tree = Profile.pick(ground.surface.trees(), (int) ((roll >> 16) % 1000));
                if (tree == null) continue;
                int sunk = MicroSpace.microY(ny) + last - ground.y;
                int size = (int) (roll >> 28);
                for (int dx = -TREE_REACH; dx <= TREE_REACH; dx++) for (int dz = -TREE_REACH; dz <= TREE_REACH; dz++) {
                    int lx = (int) (wideTreeX + dx - x0), lz = (int) (wideTreeZ + dz - z0);
                    if (lx < 0 || lx > last || lz < 0 || lz > last) continue;
                    for (int dy = 1; dy <= TREE_HEIGHT; dy++) {
                        BlockState part = part(tree, dx, dy, dz, size);
                        if (part != null) out.block(lx, dy - 1 - sunk, lz, sunk, part);
                    }
                }
            }
        }
    }

    /** The block at a micro position. {@code plants} leaves out the small plants, which far terrain cannot show. */
    public BlockState at(int x, int y, int z, boolean plants) {
        int nx = normalX(x), ny = MicroSpace.normalY(y), nz = normalZ(z);
        if (!MicroSpace.covers(nx, nz)) return AIR;
        Cell cell = cells.at(nx, ny, nz);
        int lx = MicroSpace.local(x), ly = MicroSpace.local(y), lz = MicroSpace.local(z);
        switch (cell.kind()) {
            case AIR:
                return standing(x, y, z, plants);
            case PLANT:
                // A plant of the normal world is no block here: the client draws it as it is, 128 times the size.
                return standing(x, y, z, plants);
            case FLUID:
                return cell.surface() && ly >= FLUID_TOP ? AIR : cell.bulk();
            case SHAPED:
                if (!cell.inside(lx, ly, lz)) return cell.waterlogged() ? WATER : AIR;
                return cell.glowTop() && ly >= cell.shapeTop() - 16 ? Blocks.GLOWSTONE.defaultBlockState() : cell.bulk();
            default:
                break;
        }
        // Keep the old side walls, bottom and daylight shafts. Only an exposed crown can
        // dip below the flat lid, and only the top band needs a ground sample.
        boolean cavity = cell.hollow() && cavity(x, ly, z);
        if (cavity && (!cell.openTop() || ly < MicroSpace.SCALE - Profile.DEEPEST - SHELL)) return AIR;
        Profile profile = cell.profile();
        if (profile == null) {
            return cell.sparse() != null && Noise.hash(seed ^ VEINS, x, y, z) % Cells.SPARSE_ONE_IN == 0 ? cell.sparse() : cell.bulk();
        }
        int top = MicroSpace.microY(ny) + MicroSpace.SCALE - 1;
        Profile surface = profile;
        if (cell.openTop()) {
            Ground ground = ground(x, z, nx, ny, nz, profile);
            if (y > ground.y) return standing(x, y, z, plants);
            if (cavity && ground.y - y >= SHELL) return AIR;
            top = ground.y;
            surface = ground.surface;
        } else if (cell.covered()) {
            return rock(profile, x, y, z);
        }
        int depth = top - y;
        if (depth == 0) return surface.top();
        if (depth <= surface.fillDepth()) return surface.filler();
        return rock(profile, x, y, z);
    }

    /** Inside the flat shell, or in a daylight shaft below the hills. */
    private boolean cavity(int x, int ly, int z) {
        int lx = MicroSpace.local(x), lz = MicroSpace.local(z);
        if (lx >= SHELL && lx < MicroSpace.SCALE - SHELL && ly >= SHELL && ly < MicroSpace.SCALE - SHELL
                && lz >= SHELL && lz < MicroSpace.SCALE - SHELL) return true;
        return ly < MicroSpace.SCALE - Profile.DEEPEST && Noise.hash(seed ^ SHAFTS, x >> 1, z >> 1) % 3 == 0;
    }

    /** Does this cube contain any of the crown that the old flat hollowing cut away? */
    boolean crownTouches(int nx, int ny, int nz, int lx, int ly, int lz) {
        // Work relative to the base of the space above the leaf. The lowest shell blocks can be below it.
        if (ly == MicroSpace.SCALE - 16) ly -= MicroSpace.SCALE;
        else ny--;
        Cell cell = cells.at(nx, ny, nz);
        if (!cell.hollow() || !cell.openTop()) return false;
        int base = MicroSpace.microY(ny + 1) - Profile.DEEPEST;
        int low = base + ly, high = Math.min(low + 15, base + Profile.DEEPEST - SHELL - 1);
        for (int z = lz; z < lz + 16; z++) for (int x = lx; x < lx + 16; x++) {
            int mx = MicroSpace.microX(nx) + x, mz = MicroSpace.microZ(nz) + z;
            if (!cavity(mx, MicroSpace.local(high), mz)) continue;
            int top = ground(mx, mz, nx, ny, nz, cell.profile()).y;
            if (top >= low && top - SHELL + 1 <= high) return true;
            // Plants and trees on a blended seam may also have been clipped above the new shell.
            for (int y = Math.max(low, top + 1); y <= high; y++) if (!standing(mx, y, mz, true).isAir()) return true;
        }
        return false;
    }

    private BlockState rock(Profile profile, int x, int y, int z) {
        BlockState vein = Profile.pick(profile.veins(), (int) (Noise.hash(seed ^ VEINS, x >> 2, y >> 2, z >> 2) % 1000));
        return vein != null ? vein : profile.core();
    }

    /** The profile of a normal block whose top is open, shaped ground; null for any other block. */
    private @Nullable Profile open(int nx, int ny, int nz) {
        Cell cell = cells.at(nx, ny, nz);
        return cell.kind() == Kind.SOLID && cell.openTop() ? cell.profile() : null;
    }

    /**
     * The shaped ground of a micro column on a normal block whose top is open. {@link GroundShape} lays it so that it
     * meets whatever is beside the block with no seam: it runs on into ground at the same height, rounds off where the
     * land steps down, banks up against a higher block and runs down to a beach at water. Which block's ground it is
     * made of wanders across the edge, so one block's grass reaches into the next block's sand.
     */
    private Ground ground(int x, int z, int nx, int ny, int nz, Profile own) {
        Ground[] grounds = memo.get();
        Ground ground = grounds[(int) ((Noise.hash(ny, x, z)) & (MEMO - 1))];
        int epoch = cells.epoch();
        if (ground.epoch == epoch && ground.x == x && ground.z == z && ground.nx == nx && ground.nz == nz && ground.layer == ny) return ground;
        double fx = (MicroSpace.local(x) + 0.5) / MicroSpace.SCALE - 0.5, fz = (MicroSpace.local(z) + 0.5) / MicroSpace.SCALE - 0.5;
        int sx = fx < 0 ? -1 : 1, sz = fz < 0 ? -1 : 1;
        Profile besideX = open(nx + sx, ny, nz), besideZ = open(nx, ny, nz + sz), corner = open(nx + sx, ny, nz + sz);
        int kindX = beside(besideX, nx + sx, ny, nz), kindZ = beside(besideZ, nx, ny, nz + sz), kindCorner = beside(corner, nx + sx, ny, nz + sz);
        double wx = Math.abs(fx), wz = Math.abs(fz);
        double depth = GroundShape.blend(own.depth(), besideX != null, besideX == null ? 0 : besideX.depth(), besideZ != null, besideZ == null ? 0 : besideZ.depth(),
                corner != null, corner == null ? 0 : corner.depth(), wx, wz);
        double relief = GroundShape.blend(own.relief(), besideX != null, besideX == null ? 0 : besideX.relief(), besideZ != null, besideZ == null ? 0 : besideZ.relief(),
                corner != null, corner == null ? 0 : corner.relief(), wx, wz);
        // Smooth noise by the column's number counted on past where the int wraps: no break in the land there.
        double tx = wideX(x, nx), tz = wideZ(z, nz);
        double sunk = GroundShape.sunk(seed, tx, tz, wx, wz, depth, relief, kindX, kindZ, kindCorner, Profile.DEEPEST);
        double beach = GroundShape.beach(seed, tx, tz, GroundShape.toward(GroundShape.WATER, kindX, kindZ, kindCorner, wx, wz));
        if (besideX == null) besideX = own;
        if (besideZ == null) besideZ = own;
        if (corner == null) corner = own;
        int under = (int) Math.round(sunk);
        // Which block's ground this is: the nearest block's, measured from a point nudged by smooth noise, broad, middling
        // and fine, and at random from column to column. One block's grass runs into the next block's sand in long
        // tongues, some tens of small blocks deep, that break up into patches and then into single blocks: the
        // two kinds of ground are mixed over a broad band, and there is no line between them to see.
        long speck = Noise.hash(seed ^ SEAM, x, z);
        double nudgeX = fx + (Noise.smooth(seed ^ SEAM ^ 7, tx / 26.0, tz / 26.0) - 0.5) * 0.30 + (Noise.smooth(seed ^ SEAM, tx / 11.0, tz / 11.0) - 0.5) * 0.28
                + (Noise.smooth(seed ^ SEAM ^ 5, tx / 5.0, tz / 5.0) - 0.5) * 0.14 + ((speck & 0xFF) / 255.0 - 0.5) * 0.03;
        double nudgeZ = fz + (Noise.smooth(seed ^ SEAM ^ 8, tx / 26.0, tz / 26.0) - 0.5) * 0.30 + (Noise.smooth(seed ^ SEAM ^ 1, tx / 11.0, tz / 11.0) - 0.5) * 0.28
                + (Noise.smooth(seed ^ SEAM ^ 6, tx / 5.0, tz / 5.0) - 0.5) * 0.14 + ((speck >> 8 & 0xFF) / 255.0 - 0.5) * 0.03;
        boolean overX = Math.abs(nudgeX) > 0.5, overZ = Math.abs(nudgeZ) > 0.5;
        ground.surface = beach > 0.45 ? Profile.BEACH : overX && overZ ? corner : overX ? besideX : overZ ? besideZ : own;
        ground.y = MicroSpace.microY(ny) + MicroSpace.SCALE - 1 - under;
        ground.x = x;
        ground.z = z;
        ground.nx = nx;
        ground.nz = nz;
        ground.layer = ny;
        ground.epoch = epoch;
        return ground;
    }

    /**
     * How far the gentle ground of a block with no world of its own lies under the most it could stand at, at a micro
     * column: the same rolling of the land as {@link Profile#plain} ground has, so the ground on a slab runs on from the
     * ground on the planks beside it.
     */
    public int plainSunk(int x, int z) {
        double tx = wideX(x, normalX(x)), tz = wideZ(z, normalZ(z));
        double hills = Noise.smooth(seed ^ HILLS, tx / 60.0, tz / 60.0) * 0.86 + Noise.smooth(seed ^ FINE, tx / 17.0, tz / 17.0) * 0.14;
        return (int) Math.round(Math.clamp(2 + 5 * hills, 0, Profile.DEEPEST));
    }

    /**
     * What of a tree on open ground nearby reaches a micro position, or air: for the open part of a slab's or stairs'
     * own block, which has no ground of its own under it but may have the ground of the block below, or a tree beside it.
     */
    public BlockState reaching(int x, int y, int z) { return standing(x, y, z, false); }

    /**
     * What the block beside a block with open ground is to that ground (see {@link GroundShape}): ground like it, the
     * sea, a block standing higher, or nothing at its height, where the ground ends.
     */
    private int beside(@Nullable Profile peer, int nx, int ny, int nz) {
        if (peer != null) return GroundShape.PEER;
        Cell cell = cells.at(nx, ny, nz);
        if (cell.kind() != Kind.SOLID) return cell.kind() == Kind.FLUID && cell.surface() && cell.bulk().is(Blocks.WATER) ? GroundShape.WATER : GroundShape.BRINK;
        return cell.covered() ? GroundShape.WALL : GroundShape.NONE;
    }

    /** The height of the top block of the ground under a micro block (see {@link #groundUnder}), or {@link Integer#MIN_VALUE} for none. */
    public int groundY(int x, int z, int y) {
        Ground ground = groundUnder(x, z, y);
        return ground == null ? Integer.MIN_VALUE : ground.y;
    }

    /** The open ground a thing at height {@code y} of a micro column could stand on: in its own layer or the one below. Null for none. */
    private @Nullable Ground groundUnder(int x, int z, int y) {
        int nx = normalX(x), nz = normalZ(z), ny = MicroSpace.normalY(y);
        if (!MicroSpace.covers(nx, nz)) return null;
        for (int layer = ny; layer >= ny - 1 && layer >= MicroSpace.PLACE_MIN_Y; layer--) {
            Cell cell = cells.at(nx, layer, nz);
            if (cell.kind() == Kind.SOLID && cell.openTop()) {
                Ground ground = ground(x, z, nx, layer, nz, cell.profile());
                return ground.y < y ? ground : null;
            }
            // A thing in the open part of a slab's or stairs' own block stands on the ground under that block.
            if (cell.kind() != Kind.AIR && cell.kind() != Kind.PLANT && !(layer == ny && cell.kind() == Kind.SHAPED)) return null;
        }
        return null;
    }

    /** What stands in the air at a micro position: part of a tree on open ground nearby, a plant on the ground right under it, or nothing. */
    private BlockState standing(int x, int y, int z, boolean plants) {
        long plotX = Math.floorDiv(wideX(x, normalX(x)), PLOT), plotZ = Math.floorDiv(wideZ(z, normalZ(z)), PLOT);
        for (int j = -1; j <= 1; j++) for (int i = -1; i <= 1; i++) {
            long roll = Noise.hash(seed ^ TREES, (int) (plotX + i), (int) (plotZ + j));
            int treeX = (int) ((plotX + i) * PLOT + 3 + (int) (roll % 6)), treeZ = (int) ((plotZ + j) * PLOT + 3 + (int) ((roll >> 8) % 6));
            int dx = x - treeX, dz = z - treeZ;
            if (Math.abs(dx) > TREE_REACH || Math.abs(dz) > TREE_REACH) continue;
            Ground ground = groundUnder(treeX, treeZ, y);
            if (ground == null || y - ground.y > TREE_HEIGHT) continue;
            int groundY = ground.y;
            Profile.Tree tree = Profile.pick(ground.surface.trees(), (int) ((roll >> 16) % 1000));
            if (tree == null) continue;
            BlockState part = part(tree, dx, y - groundY, dz, (int) (roll >> 28));
            if (part != null) return part;
        }
        if (!plants) return AIR;
        Ground ground = groundUnder(x, z, y);
        if (ground == null || y != ground.y + 1) return AIR;
        BlockState plant = Profile.pick(ground.surface.plants(), (int) (Noise.hash(seed ^ PLANTS, x, z) % 1000));
        return plant != null ? plant : AIR;
    }

    private static final BlockState OAK_LOG = Blocks.OAK_LOG.defaultBlockState(), BIRCH_LOG = Blocks.BIRCH_LOG.defaultBlockState(),
            SPRUCE_LOG = Blocks.SPRUCE_LOG.defaultBlockState(), JUNGLE_LOG = Blocks.JUNGLE_LOG.defaultBlockState(),
            OAK_LEAVES = Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true),
            BIRCH_LEAVES = Blocks.BIRCH_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true),
            SPRUCE_LEAVES = Blocks.SPRUCE_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true),
            JUNGLE_LEAVES = Blocks.JUNGLE_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true),
            CACTUS = Blocks.CACTUS.defaultBlockState(), PACKED_ICE = Blocks.PACKED_ICE.defaultBlockState(),
            COBBLESTONE = Blocks.COBBLESTONE.defaultBlockState(), MOSSY_COBBLESTONE = Blocks.MOSSY_COBBLESTONE.defaultBlockState(),
            STEM = Blocks.MUSHROOM_STEM.defaultBlockState(), RED_CAP = Blocks.RED_MUSHROOM_BLOCK.defaultBlockState(),
            BROWN_CAP = Blocks.BROWN_MUSHROOM_BLOCK.defaultBlockState(), SHROOMLIGHT = Blocks.SHROOMLIGHT.defaultBlockState(),
            BASALT = Blocks.BASALT.defaultBlockState(), OBSIDIAN = Blocks.OBSIDIAN.defaultBlockState(),
            BONE_BLOCK = Blocks.BONE_BLOCK.defaultBlockState(), DRIPSTONE_BLOCK = Blocks.DRIPSTONE_BLOCK.defaultBlockState();

    private static BlockState leaves(Block block) { return block.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true); }

    /** The trunk and the crown of each tree that has the broad-leaved shape. */
    private static final Map<Profile.Tree, BlockState> LOGS = new EnumMap<>(Map.of(
            Profile.Tree.OAK, OAK_LOG, Profile.Tree.BIRCH, BIRCH_LOG, Profile.Tree.ACACIA, Blocks.ACACIA_LOG.defaultBlockState(),
            Profile.Tree.DARK_OAK, Blocks.DARK_OAK_LOG.defaultBlockState(), Profile.Tree.MANGROVE, Blocks.MANGROVE_LOG.defaultBlockState(),
            Profile.Tree.CRIMSON_FUNGUS, Blocks.CRIMSON_STEM.defaultBlockState(), Profile.Tree.WARPED_FUNGUS, Blocks.WARPED_STEM.defaultBlockState()));
    private static final Map<Profile.Tree, BlockState> LEAVES = new EnumMap<>(Map.of(
            Profile.Tree.OAK, OAK_LEAVES, Profile.Tree.BIRCH, BIRCH_LEAVES, Profile.Tree.ACACIA, leaves(Blocks.ACACIA_LEAVES),
            Profile.Tree.DARK_OAK, leaves(Blocks.DARK_OAK_LEAVES), Profile.Tree.MANGROVE, leaves(Blocks.MANGROVE_LEAVES),
            Profile.Tree.CRIMSON_FUNGUS, Blocks.NETHER_WART_BLOCK.defaultBlockState(), Profile.Tree.WARPED_FUNGUS, Blocks.WARPED_WART_BLOCK.defaultBlockState()));

    /**
     * The block of a tree (or other standing thing) at a place measured from the ground block it stands on:
     * {@code dy} is 1 for the first block above the ground. {@code roll} picks its size. Null where it has no block.
     */
    static @Nullable BlockState part(Profile.Tree tree, int dx, int dy, int dz, int roll) {
        if (dy < 1) return null;
        int ax = Math.abs(dx), az = Math.abs(dz);
        boolean trunk = dx == 0 && dz == 0;
        switch (tree) {
            case OAK: case BIRCH: case ACACIA: case DARK_OAK: case MANGROVE: case CRIMSON_FUNGUS: case WARPED_FUNGUS: {
                BlockState log = LOGS.get(tree), leaves = LEAVES.get(tree);
                int height = (tree == Profile.Tree.CRIMSON_FUNGUS || tree == Profile.Tree.WARPED_FUNGUS ? 5 : 4) + roll % 3;
                if (trunk && dy <= height) return log;
                if (dy < height - 2 || dy > height + 1) return null;
                int reach = dy >= height ? 1 : 2;
                if (ax > reach || az > reach) return null;
                boolean cornerCut = ax == reach && az == reach && (dy == height + 1 || ((roll >> 4) + dx * 7 + dz * 13 + dy & 1) == 0);
                if (cornerCut) return null;
                // A fungus glows here and there.
                if (leaves.getBlock() != log.getBlock() && !leaves.hasProperty(LeavesBlock.PERSISTENT) && ((roll >> 6) + dx * 5 + dz * 3 + dy) % 9 == 0) return SHROOMLIGHT;
                return leaves;
            }
            case DEAD_TREE:
                return trunk && dy <= 2 + roll % 3 ? OAK_LOG : null;
            case RED_MUSHROOM: {
                int height = 4 + roll % 3;
                if (trunk && dy <= height) return STEM;
                if (dy == height + 1) return ax <= 1 && az <= 1 ? RED_CAP : null;
                if (dy < height - 1 || dy > height) return null;
                return Math.max(ax, az) == 2 && ax + az < 4 ? RED_CAP : null;
            }
            case BROWN_MUSHROOM: {
                int height = 5 + roll % 3;
                if (trunk && dy <= height) return STEM;
                return dy == height + 1 && ax <= 3 && az <= 3 && ax + az < 6 ? BROWN_CAP : null;
            }
            case BASALT_PILLAR: {
                int height = 5 + roll % 9;
                return dy <= height && dx * dx + dz * dz <= 2 - (dy > height - 2 ? 1 : 0) ? BASALT : null;
            }
            case OBSIDIAN_PILLAR: {
                int height = 8 + roll % 7;
                return dy <= height && dx * dx + dz * dz <= 5 ? OBSIDIAN : null;
            }
            case BONE: {
                // A rib: up, then curling over.
                int height = 4 + roll % 4;
                if (trunk && dy <= height) return BONE_BLOCK;
                return dy == height && dz == 0 && dx >= 1 && dx <= 2 || dy == height - 1 && dz == 0 && dx == 3 ? BONE_BLOCK : null;
            }
            case DRIPSTONE: {
                int height = 5 + roll % 8;
                if (dy > height) return null;
                double reach = 1.9 * (1 - dy / (height + 1.0));
                return dx * dx + dz * dz <= reach * reach ? DRIPSTONE_BLOCK : null;
            }
            case SPRUCE: {
                int height = 6 + roll % 3;
                if (trunk && dy <= height) return SPRUCE_LOG;
                if (trunk && dy == height + 1) return SPRUCE_LEAVES;
                if (dy < 3 || dy > height) return null;
                int reach = (height - dy) % 2 == 0 ? 1 : 2;
                if (ax > reach || az > reach || reach == 2 && ax == 2 && az == 2) return null;
                return SPRUCE_LEAVES;
            }
            case JUNGLE: {
                int height = 8 + roll % 4;
                if (trunk && dy <= height) return JUNGLE_LOG;
                if (dy < height - 2 || dy > height + 1) return null;
                int reach = dy > height ? 1 : dy == height ? 2 : 3;
                if (ax > reach || az > reach || reach == 3 && ax == 3 && az == 3) return null;
                return JUNGLE_LEAVES;
            }
            case CACTUS:
                return trunk && dy <= 2 + roll % 3 ? CACTUS : null;
            case ICE_SPIKE: {
                int height = 6 + roll % 7;
                if (dy > height) return null;
                double reach = 2.2 * (1 - dy / (height + 1.0));
                return dx * dx + dz * dz <= reach * reach ? PACKED_ICE : null;
            }
            case BOULDER: {
                int reach = 1 + roll % 2;
                if (dx * dx + (dy - 1) * (dy - 1) + dz * dz > reach * reach + 1) return null;
                return roll % 3 == 0 ? MOSSY_COBBLESTONE : COBBLESTONE;
            }
            default:
                return null;
        }
    }

    /**
     * What a whole cube of 16 blocks is, when it is one block throughout, or null when it has to be worked out block
     * by block: {@code x}, {@code y}, {@code z} are the cube's lowest corner.
     */
    public @Nullable BlockState uniform(int x, int y, int z) {
        int nx = normalX(x), ny = MicroSpace.normalY(y), nz = normalZ(z);
        if (!MicroSpace.covers(nx, nz)) return AIR;
        Cell cell = cells.at(nx, ny, nz);
        int ly = MicroSpace.local(y);
        switch (cell.kind()) {
            case AIR: {
                // Things stand on the open ground of the block below (and its neighbours'), or beside this one.
                if (ly < TREE_HEIGHT + 1) {
                    for (int j = -1; j <= 1; j++) for (int i = -1; i <= 1; i++) if (open(nx + i, ny - 1, nz + j) != null) return null;
                }
                if (ly + 16 > MicroSpace.SCALE - Profile.DEEPEST) {
                    for (int j = -1; j <= 1; j++) for (int i = -1; i <= 1; i++) if ((i != 0 || j != 0) && open(nx + i, ny, nz + j) != null) return null;
                }
                return AIR;
            }
            case FLUID:
                return cell.surface() && ly >= FLUID_TOP ? AIR : cell.bulk();
            case SOLID:
                if (cell.hollow() || cell.sparse() != null) return null;
                if (cell.profile() == null) return cell.bulk();
                // Buried ground with nothing mixed into it is one block throughout.
                return cell.covered() && cell.profile().veins().length == 0 ? cell.profile().core() : null;
            default:
                return null;
        }
    }
}
