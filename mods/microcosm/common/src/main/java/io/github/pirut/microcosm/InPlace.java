package io.github.pirut.microcosm;

import io.github.pirut.microcosm.gen.Cells;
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

    /** What players placed and dug, on the client: null where nothing was changed, air where a small block was dug away. */
    public interface Changes {
        @Nullable BlockState at(Level level, long space, int local);
    }

    /** The client's own record of what was placed and dug, set by the client. */
    public static volatile Changes clientChanges = (level, space, local) -> null;

    /** What a player made of a small block: null where nobody changed it, air where it was dug away. */
    public static @Nullable BlockState changed(Level level, int ix, int iy, int iz) {
        long space = BlockPos.asLong(ix >> SHIFT, iy >> SHIFT, iz >> SHIFT);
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
        int bx = ix >> SHIFT, by = iy >> SHIFT, bz = iz >> SHIFT;
        if (!MicroSpace.covers(bx, by, bz) || !MicroSpace.covers(bx, by - 1, bz)) return false;
        Cells.Kind kind = terrain.cells().at(bx, by, bz).kind();
        // Water and lava are part of it too: a block of water is a sea, with a bed and shores.
        return kind == Cells.Kind.AIR || kind == Cells.Kind.PLANT || kind == Cells.Kind.FLUID;
    }

    /**
     * The small block of a sea at a place inside a block of water or lava of the normal world: its bed and beaches, the
     * rock of the full blocks beside it deep down, its water plants, and the fluid itself up to the water line.
     */
    public static BlockState sea(MicroTerrain terrain, int ix, int iy, int iz) {
        Seas.Shore shore = Seas.shore(terrain, ix >> SHIFT, iy >> SHIFT, iz >> SHIFT);
        int ly = iy & MASK;
        BlockState state = shore.block(shore.bed(ix, iz), ix, ly, iz);
        // Well under the beach the side of a full block is a rock face, as it is in the open.
        if (!state.blocksMotion() && Seas.under(shore, ly) > 30) {
            BlockState rock = cliff(terrain, ix, iy, iz);
            if (rock != null) return rock;
        }
        return state;
    }

    /**
     * What is left where a small block was dug away: open air, or the water or lava of the sea that flows in.
     */
    public static BlockState dug(MicroTerrain terrain, int ix, int iy, int iz) {
        Cells.Cell cell = terrain.cells().at(ix >> SHIFT, iy >> SHIFT, iz >> SHIFT);
        if (cell.kind() != Cells.Kind.FLUID) return AIR;
        Seas.Shore shore = Seas.shore(terrain, ix >> SHIFT, iy >> SHIFT, iz >> SHIFT);
        return shore.surface && (iy & MASK) > Seas.TOP ? AIR : shore.fluid;
    }

    /**
     * The small block the terrain itself has at a place in the open, before anything players did: the ground, the trees
     * and the small plants on the ground, which are blocks like any other (looked at, broken, and gone with their floor).
     */
    public static BlockState made(MicroTerrain terrain, int ix, int iy, int iz) {
        int bx = ix >> SHIFT, by = iy >> SHIFT, bz = iz >> SHIFT;
        Cells.Kind kind = terrain.cells().at(bx, by, bz).kind();
        if (kind == Cells.Kind.FLUID) return sea(terrain, ix, iy, iz);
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
        if (kind == Cells.Kind.PLANT && !ground.blocksMotion()) {
            // A plant of the normal world stands here, grown of small blocks: over the small grass, not under the ground.
            BlockState grown = io.github.pirut.microcosm.gen.Flora.at(terrain, ix, iy, iz);
            if (grown != null) return grown;
        }
        return ground;
    }

    /** The small ground, trees and small plants at a place in the open. */
    private static BlockState ground(MicroTerrain terrain, int ix, int iy, int iz) {
        int bx = ix >> SHIFT, by = iy >> SHIFT, bz = iz >> SHIFT, ly = iy & MASK;
        if (ly < RELIEF) {
            // The ground of the block underneath, standing up from its top.
            Cells.Cell below = terrain.cells().at(bx, by - 1, bz);
            if (below.kind() != Cells.Kind.SOLID || !below.openTop() || below.profile() == null) return AIR;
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
        if (lx >= CLIFF && lx <= top && lz >= CLIFF && lz <= top) return null;
        int bx = ix >> SHIFT, by = iy >> SHIFT, bz = iz >> SHIFT;
        BlockState rock = null;
        if (lx < CLIFF) rock = face(terrain, bx - 1, by, bz, 0, bx << SHIFT, lx, iz, iy);
        if (rock == null && lx > top) rock = face(terrain, bx + 1, by, bz, 0, bx + 1 << SHIFT, MASK - lx, iz, iy);
        if (rock == null && lz < CLIFF) rock = face(terrain, bx, by, bz - 1, 1, bz << SHIFT, lz, ix, iy);
        if (rock == null && lz > top) rock = face(terrain, bx, by, bz + 1, 1, bz + 1 << SHIFT, MASK - lz, ix, iy);
        return rock;
    }

    /** Whether any side of a block space is the face of a full block, so the space has cliffs in it. */
    public static boolean cliffs(MicroTerrain terrain, int bx, int by, int bz) {
        return terrain.cells().at(bx - 1, by, bz).kind() == Cells.Kind.SOLID || terrain.cells().at(bx + 1, by, bz).kind() == Cells.Kind.SOLID
                || terrain.cells().at(bx, by, bz - 1).kind() == Cells.Kind.SOLID || terrain.cells().at(bx, by, bz + 1).kind() == Cells.Kind.SOLID;
    }

    /**
     * The cliff of one face at a small block {@code out} small blocks out from it, or null. {@code axis} is 0 for a face
     * across x and 1 for one across z, {@code plane} where the face is, {@code along} the small block along the face.
     */
    private static @Nullable BlockState face(MicroTerrain terrain, int nx, int ny, int nz, int axis, int plane, int out, int along, int iy) {
        Cells.Cell cell = terrain.cells().at(nx, ny, nz);
        if (cell.kind() != Cells.Kind.SOLID) return null;
        // The same face of rock runs on along a wall of several blocks, so the noise is of the plane the face is in.
        long seed = Noise.hash(terrain.seed() ^ 0x5C1FFL, plane, axis);
        double broad = Noise.smooth(seed, along / 11.0, iy / 7.0);
        double fine = Noise.smooth(seed ^ 0x51L, along / 3.0, iy / 2.5);
        double ledges = Noise.smooth(seed ^ 0x1ED6EL, 0.5, iy / 5.0);
        // Smooth noise keeps near its middle: stretched, so the face has deep dents and bold bulges.
        broad = Math.max(0, Math.min(1, (broad - 0.5) * 2.0 + 0.5));
        int depth = 1 + (int) (broad * 4.5 + fine * 1.8 + ledges * 2.0);
        if (out >= Math.min(depth, CLIFF)) return null;
        int down = MASK - (iy & MASK);
        Profile profile = cell.profile();
        if (cell.hollow() || profile == null) {
            BlockState sparse = cell.sparse();
            return sparse != null && Noise.hash(seed, along / 2, iy / 2, out) % 1000 < 25 ? sparse : cell.bulk();
        }
        // A grass block's side is a lip of grass over dirt: the cliff is the block's own top hanging a little way
        // over its filler, with clumps of its core and what runs through that showing low down.
        if (cell.openTop() && down < 1 + (int) (Noise.smooth(seed ^ 0x7095L, along / 4.0, 0.5) * 3)) return profile.top();
        if (down < 80 || Noise.smooth(seed ^ 0xC0BEL, along / 6.0, iy / 6.0) < 0.62) return profile.filler();
        BlockState vein = Profile.pick(profile.veins(), (int) (Noise.hash(seed, along / 3, iy / 3, out / 3) % 1000));
        return vein != null ? vein : profile.core();
    }

    /** The small block at a place, with what players placed and dug; null where there is no small world. */
    public static @Nullable BlockState block(Level level, MicroTerrain terrain, int ix, int iy, int iz) {
        if (!open(terrain, ix, iy, iz)) return null;
        BlockState changed = changed(level, ix, iy, iz);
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
    private static final java.util.Map<java.util.UUID, Long> BROKE = new java.util.HashMap<>();

    /**
     * A small player places the block in their hand at a small block, or breaks the small block there. The player's own
     * game has shown it already; whatever comes of it here is sent back, so the two agree.
     */
    public static void edit(ServerPlayer player, int ix, int iy, int iz, boolean place) {
        ServerLevel level = player.serverLevel();
        MicroGenerator generator = Microcosm.generator(level);
        if (generator == null || player.getScale() > WALKS || player.isSpectator()) return;
        int scale = MicroSpace.SCALE;
        long space = BlockPos.asLong(ix >> SHIFT, iy >> SHIFT, iz >> SHIFT);
        int local = Builds.local(ix & MASK, iy & MASK, iz & MASK);
        Vec3 eye = player.getEyePosition();
        double dx = (ix + 0.5) / scale - eye.x, dy = (iy + 0.5) / scale - eye.y, dz = (iz + 0.5) / scale - eye.z;
        boolean done = false;
        BlockState now = dx * dx + dy * dy + dz * dz > REACH * REACH / (scale * scale) ? null : block(level, generator.terrain(), ix, iy, iz);
        if (now != null && place) {
            AABB cube = new AABB((double) ix / scale, (double) iy / scale, (double) iz / scale, (double) (ix + 1) / scale, (double) (iy + 1) / scale, (double) (iz + 1) / scale);
            // Into open air, or over what gives way to a block at full size too (grass, ferns, water): not over a flower.
            if ((now.isAir() || now.canBeReplaced()) && player.getMainHandItem().getItem() instanceof BlockItem item) {
                BlockState state = item.getBlock().defaultBlockState();
                if (state.getRenderShape() == RenderShape.MODEL && !(state.blocksMotion() && cube.intersects(player.getBoundingBox()))) {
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
            Long last = BROKE.get(player.getUUID());
            boolean soon = !free && pace < 1 && last != null && time - last < Math.ceil(1 / pace) * 0.7 - 2;
            if (pace > 0 && !soon) {
                // What was put there goes; what the ground itself has there is marked as dug away.
                done = generator.builds().set(space, local, made(generator.terrain(), ix, iy, iz).isAir() ? null : AIR);
            }
            if (done) {
                BROKE.put(player.getUUID(), time);
                sound(level, player, new AABB((double) ix / scale, (double) iy / scale, (double) iz / scale, (double) ix / scale, (double) iy / scale, (double) iz / scale),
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
        MicroTerrain terrain = generator.terrain();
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
        long space = BlockPos.asLong(x >> SHIFT, y >> SHIFT, z >> SHIFT);
        int local = Builds.local(x & MASK, y & MASK, z & MASK);
        BlockState made = made(generator.terrain(), x, y, z);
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
        if (!(entity instanceof LivingEntity living) || living.getScale() > WALKS) return others;
        MicroTerrain terrain = terrain(entity.level());
        if (terrain == null) return others;
        int scale = MicroSpace.SCALE;
        int x0 = (int) Math.floor(box.minX * scale), y0 = (int) Math.floor(box.minY * scale), z0 = (int) Math.floor(box.minZ * scale);
        int x1 = (int) Math.floor(box.maxX * scale), y1 = (int) Math.floor(box.maxY * scale), z1 = (int) Math.floor(box.maxZ * scale);
        if ((long) (x1 - x0 + 1) * (y1 - y0 + 1) * (z1 - z0 + 1) > 32_768) return others;
        List<VoxelShape> all = null;
        try {
            for (int ix = x0; ix <= x1; ix++) for (int iz = z0; iz <= z1; iz++) for (int iy = y0; iy <= y1; iy++) {
                if (!solid(entity.level(), terrain, ix, iy, iz)) continue;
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
        MicroTerrain terrain = terrain(entity.level());
        if (terrain == null) return null;
        int scale = MicroSpace.SCALE;
        try {
            BlockState state = block(entity.level(), terrain, (int) Math.floor(entity.getX() * scale), (int) Math.floor(entity.getY() * scale - 0.2),
                    (int) Math.floor(entity.getZ() * scale));
            return state != null && state.blocksMotion() ? state : null;
        } catch (RuntimeException failure) {
            return null;
        }
    }

    /** The height to stand at in a spot: on the highest small block at or a little over the feet, or where the feet are. */
    public static double floor(Level level, MicroTerrain terrain, double x, double y, double z) {
        int scale = MicroSpace.SCALE;
        int ix = (int) Math.floor(x * scale), iz = (int) Math.floor(z * scale), feet = (int) Math.floor(y * scale);
        for (int iy = feet + RELIEF + 2; iy >= feet - 2; iy--) {
            if (solid(level, terrain, ix, iy, iz)) return (double) (iy + 1) / scale;
        }
        return y;
    }
}
