package io.github.pirut.clamorworks.skarn;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.machine.FillerBlock;
import io.github.pirut.clamorworks.rail.SignalBlock;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** What a block is to a Skarn, worked out once for each block state: how high it stands, and how long it holds. Server thread only. */
final class Solid {
    /** Height of the collision shape from the bottom of the block, in blocks; 0 for none. Fluids: see {@link #fluid}. */
    final float top;
    /** Water and lava: they wade through it, near the surface. */
    final boolean fluid;
    /** Earth and rock as the world makes it, and what grows on it. */
    final boolean ground, plant;
    /** As the world made it, above and in the Nether: rock that they climb, where there are cliffs. */
    final boolean grown;
    /** Earth, sand, netherrack and trees: nothing is left of them when they are broken. */
    final boolean loose;
    /** Something players built with this mod, or rails. Fillers count; whose they are is for {@link BlockWounds#isWorks} to say. */
    final boolean works;
    /** Rails, and the signals beside them: what a marcher bites at on its way. */
    final boolean line;
    /** Damage it takes before it breaks; -1 if the Skarn can't, or won't. */
    final float toughness;

    private static final Reference2ObjectOpenHashMap<BlockState, Solid> ALL = new Reference2ObjectOpenHashMap<>();

    static Solid of(BlockState state) {
        Solid s = ALL.get(state);
        if (s == null) ALL.put(state, s = new Solid(state));
        return s;
    }

    private Solid(BlockState state) {
        Block b = state.getBlock();
        fluid = !state.getFluidState().isEmpty();
        float high = 0;
        try {
            high = (float) state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).max(Direction.Axis.Y);
        } catch (RuntimeException e) {
            // A shape that needs a real level: take it for a full block
            high = 1;
        }
        top = high > 0 ? Math.min(high, 1.5f) : 0;
        ground = Ground.isGround(state) && !state.is(Blocks.COBBLESTONE) || b instanceof LodeBlock || b instanceof SeepBlock;
        plant = state.is(BlockTags.LEAVES) || state.is(BlockTags.LOGS);
        line = state.is(BlockTags.RAILS) || b instanceof SignalBlock;
        works = line || !(b instanceof LodeBlock || b instanceof SeepBlock || b instanceof GeodeBlock)
                && BuiltInRegistries.BLOCK.getKey(b).getNamespace().equals(Clamorworks.MOD_ID);
        toughness = b instanceof GeodeBlock || b instanceof LodeBlock || b instanceof SeepBlock || state.isAir() ? -1 : toughness(state, b);
        grown = ground || Ground.isNether(state);
        loose = plant || grown && toughness < 14;
    }

    /**
     * By vanilla's own numbers, so what holds elsewhere holds here: planks 30, cobblestone 34, deepslate bricks 57, iron blocks 78, obsidian
     * 900. Hardness counts nearly in full, blast resistance makes up to five times as much of it.
     */
    private static float toughness(BlockState state, Block b) {
        float hardness;
        try {
            hardness = state.getDestroySpeed(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
        } catch (RuntimeException e) {
            hardness = 1;
        }
        if (hardness < 0) return -1;
        double blast = Math.pow(1 + Math.min(b.getExplosionResistance(), 100) / 15, 0.8);
        return Mth.clamp((float) (14 * Math.pow(hardness, 0.9) * blast), 2, 900);
    }

    boolean filler(BlockState state) {
        return state.getBlock() instanceof FillerBlock;
    }
}
