package io.github.pirut.clamorworks.choir;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.core.choir.Dig;
import io.github.pirut.clamorworks.machine.FillerBlock;
import io.github.pirut.clamorworks.skarn.GeodeBlock;
import io.github.pirut.clamorworks.skarn.LodeBlock;
import io.github.pirut.clamorworks.skarn.SeepBlock;
import io.github.pirut.clamorworks.world.Awake;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.Lands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CraftingTableBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.block.RedStoneWireBlock;
import net.minecraft.world.level.block.RedstoneTorchBlock;
import net.minecraft.world.level.block.ScaffoldingBlock;
import net.minecraft.world.level.block.TorchBlock;
import net.minecraft.world.level.block.state.BlockState;

/** The land under and round one very large pair of feet. Caves, roofs and lava are all the same to it. Never loads anything. */
final class Terrain {
    /** {@link #floor}: higher than one can step; nothing underfoot; land that isn't there. */
    static final double WALL = Double.POSITIVE_INFINITY, PIT = Double.NEGATIVE_INFINITY, AWAY = Double.NaN;
    /** So deep the giant wades. */
    private static final int WADES = 4;
    /** Changes blocks without telling their neighbours and without drops: for rock by the hundred. */
    static final int QUIET = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;

    /** What one could stand on in a column, from {@code up} above a height down to {@code down} below it. In lava, its bed, or a few blocks under its surface. */
    static double floor(ServerLevel level, int x, int z, double y, double up, double down) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        int from = Mth.floor(y + up), to = Math.max(Mth.floor(y - down), Lands.bottom(level));
        double surface = PIT;
        for (int by = from; by >= to; by--) {
            BlockState s = Chunks.state(level, p.set(x, by, z));
            if (s == null) return AWAY;
            if (!s.getFluidState().isEmpty()) {
                if (surface == PIT) surface = by + 0.9;
                if (surface - by >= WADES) return surface - WADES;
                continue;
            }
            double top = top(level, p, s);
            if (top <= 0) continue;
            if (by + top > y + up + 0.01) return WALL;
            return by + top;
        }
        return surface == PIT ? PIT : Math.max(surface - WADES, to);
    }

    /** How high a block stands for a giant: 0 for what it walks through, nests of its own kind among them. */
    static double top(ServerLevel level, BlockPos pos, BlockState s) {
        if (s.isAir() || own(level, pos, s)) return 0;
        var shape = s.getCollisionShape(level, pos);
        return shape.isEmpty() ? 0 : Math.min(1, shape.max(Direction.Axis.Y));
    }

    private static boolean own(ServerLevel level, BlockPos pos, BlockState s) {
        return s.getBlock() instanceof GeodeBlock || s.getBlock() instanceof FillerBlock && level.getBlockState(FillerBlock.controllerPos(s, pos)).getBlock() instanceof GeodeBlock;
    }

    /** Rock, earth and what grows on it, in either world: it gives way to a giant without leaving anything. */
    static boolean natural(BlockState s) {
        return s.is(BlockTags.BASE_STONE_NETHER) || s.is(BlockTags.BASE_STONE_OVERWORLD) || s.is(BlockTags.NYLIUM) || s.is(BlockTags.WART_BLOCKS) || s.is(BlockTags.DIRT)
                || s.is(BlockTags.SAND) || s.is(BlockTags.CRIMSON_STEMS) || s.is(BlockTags.WARPED_STEMS) || s.is(BlockTags.LEAVES) || s.is(BlockTags.LOGS) || s.is(Blocks.GRAVEL)
                || s.is(Blocks.SOUL_SAND) || s.is(Blocks.SOUL_SOIL) || s.is(Blocks.MAGMA_BLOCK) || s.is(Blocks.GLOWSTONE) || s.is(Blocks.SHROOMLIGHT) || s.is(Blocks.NETHER_QUARTZ_ORE)
                || s.is(Blocks.NETHER_GOLD_ORE) || s.is(Blocks.BONE_BLOCK);
    }

    /** What a block says about whether somebody lives in nether land. Of a block the mod doesn't know at all it takes the worse. */
    static Dig.Sign sign(ServerLevel level, BlockPos pos) {
        BlockState s = Chunks.state(level, pos);
        if (s == null || s.isAir()) return Dig.Sign.LAND;
        Block b = s.getBlock();
        if (b instanceof FillerBlock || b instanceof GeodeBlock) return own(level, pos, s) ? Dig.Sign.LAND : Dig.Sign.HOME;
        if (b instanceof BaseRailBlock || b instanceof TorchBlock || b instanceof RedstoneTorchBlock || b instanceof LanternBlock || b instanceof LadderBlock || b instanceof ScaffoldingBlock || b instanceof DoorBlock
                || b instanceof BedBlock || b instanceof NetherPortalBlock || b instanceof RedStoneWireBlock || b instanceof CraftingTableBlock || s.is(BlockTags.RAILS)) return Dig.Sign.HOME;
        String from = BuiltInRegistries.BLOCK.getKey(b).getNamespace();
        if (from.equals(Clamorworks.MOD_ID)) return b instanceof LodeBlock || b instanceof SeepBlock ? Dig.Sign.LAND : Dig.Sign.HOME;
        return grown(s, from.equals(ResourceLocation.DEFAULT_NAMESPACE)) ? Dig.Sign.LAND : Dig.Sign.BUILT;
    }

    /** As the Nether makes it, with what the halls themselves are made of. {@code games}: it is one of the game's own blocks; of others the tags have to tell. */
    private static boolean grown(BlockState s, boolean games) {
        if (!s.getFluidState().isEmpty() || s.is(BlockTags.FIRE) || s.is(BlockTags.BASE_STONE_NETHER) || s.is(BlockTags.NYLIUM) || s.is(BlockTags.WART_BLOCKS)) return true;
        if (!games) return s.is(BlockTags.NETHER_CARVER_REPLACEABLES) || s.is(BlockTags.LEAVES) || s.canBeReplaced();
        return s.canBeReplaced() || s.is(Blocks.SOUL_SAND) || s.is(Blocks.SOUL_SOIL) || s.is(Blocks.MAGMA_BLOCK) || s.is(Blocks.GRAVEL) || s.is(Blocks.SMOOTH_BASALT)
                || s.is(Blocks.GLOWSTONE) || s.is(Blocks.SHROOMLIGHT) || s.is(Blocks.NETHER_QUARTZ_ORE) || s.is(Blocks.NETHER_GOLD_ORE) || s.is(Blocks.ANCIENT_DEBRIS)
                || s.is(Blocks.BONE_BLOCK) || s.is(Blocks.BEDROCK) || s.is(Blocks.CRIMSON_STEM) || s.is(Blocks.WARPED_STEM) || s.is(Blocks.CRIMSON_FUNGUS) || s.is(Blocks.WARPED_FUNGUS)
                || s.is(Blocks.WEEPING_VINES) || s.is(Blocks.WEEPING_VINES_PLANT) || s.is(Blocks.TWISTING_VINES) || s.is(Blocks.TWISTING_VINES_PLANT)
                || s.is(Blocks.BROWN_MUSHROOM) || s.is(Blocks.RED_MUSHROOM);
    }

    /** Whether a creature at a place would move: otherwise it is better kept as a few numbers, for those the game doesn't save are forgotten where they stand. */
    static boolean lives(ServerLevel level, double x, double y, double z) {
        return Awake.running(level) && Chunks.alive(level, x, y, z);
    }

    static boolean mayBreak(ServerLevel level) {
        return level.getGameRules().getBoolean(GameRules.RULE_MOBGRIEFING);
    }

    /** Open blocks over a place, up to {@code most}: air, or what one walks through. */
    static int room(ServerLevel level, int x, int y, int z, int most) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int i = 0; i < most; i++) {
            BlockState s = Chunks.state(level, p.set(x, y + i, z));
            if (s == null || !s.getFluidState().isEmpty() || top(level, p, s) > 0) return i;
        }
        return most;
    }

    private Terrain() {}
}
