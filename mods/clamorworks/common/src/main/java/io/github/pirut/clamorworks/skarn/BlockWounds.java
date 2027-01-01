package io.github.pirut.clamorworks.skarn;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.machine.BigBlock;
import io.github.pirut.clamorworks.machine.FillerBlock;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.WeakHashMap;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Damage the Skarn have done to blocks. It shows as the vanilla cracks, breaks the block when it adds up to the block's
 * toughness, and is forgotten when nobody has hit the block for a while. Nothing here is saved.
 */
final class BlockWounds {
    private static final class Wound {
        final int id = nextId--;
        float dealt;
        long last;
        int shown = -1;
    }

    /** Crack overlays are told apart by a number; vanilla uses entity ids, which are never negative. */
    private static int nextId = -4000;
    private static final int FORGET_AFTER = 1200;
    private static final Map<ServerLevel, Map<BlockPos, Wound>> ALL = new WeakHashMap<>();
    private static final Map<Block, Boolean> OURS = new IdentityHashMap<>();

    static boolean allowed(ServerLevel level) {
        return level.getGameRules().getBoolean(GameRules.RULE_MOBGRIEFING);
    }

    /** True for anything a player built with this mod: machines, belts, posts, walls, turrets. Not the ground or the nests. */
    static boolean isWorks(BlockGetter level, BlockPos pos, BlockState state) {
        Block b = state.getBlock();
        if (b instanceof FillerBlock) {
            b = level.getBlockState(FillerBlock.controllerPos(state, pos)).getBlock();
            if (b instanceof FillerBlock) return false;
        }
        return OURS.computeIfAbsent(b, k -> !(k instanceof LodeBlock || k instanceof SeepBlock || k instanceof GeodeBlock || k instanceof FillerBlock)
                && BuiltInRegistries.BLOCK.getKey(k).getNamespace().equals(Clamorworks.MOD_ID));
    }

    /** How much damage a block takes before it breaks, or -1 if the Skarn can't or won't break it. */
    static float toughness(BlockGetter level, BlockPos pos, BlockState state) {
        Block b = state.getBlock();
        if (state.isAir() || b instanceof GeodeBlock || b instanceof LodeBlock || b instanceof SeepBlock) return -1;
        if (b instanceof BulwarkBlock) return 300;
        if (b instanceof TurretBlock) return 130;
        float hardness = state.getDestroySpeed(level, pos);
        if (hardness < 0) return -1;
        return Mth.clamp(hardness * 13, 3, 260);
    }

    /**
     * One blow at the block in {@code pos} (or the machine it is part of). Does nothing if mobs may not change blocks.
     * Returns true if the block broke.
     */
    static boolean hit(ServerLevel level, BlockPos pos, float damage, @Nullable Entity by) {
        if (!allowed(level)) return false;
        BlockPos at = BigBlock.resolve(level, pos).immutable();
        BlockState state = level.getBlockState(at);
        float toughness = toughness(level, at, state);
        if (toughness < 0) return false;
        Map<BlockPos, Wound> wounds = ALL.computeIfAbsent(level, k -> new HashMap<>());
        Wound w = wounds.computeIfAbsent(at, k -> new Wound());
        w.dealt += damage;
        w.last = level.getGameTime();
        if (w.dealt >= toughness) {
            if (w.shown >= 0) level.destroyBlockProgress(w.id, at, -1);
            wounds.remove(at);
            // What players built drops as usual; ground that is merely in the way is crushed
            return level.destroyBlock(at, isWorks(level, at, state), by);
        }
        int stage = Mth.clamp((int) (w.dealt / toughness * 10), 0, 9);
        if (stage != w.shown || level.random.nextInt(4) == 0) level.destroyBlockProgress(w.id, at, w.shown = stage);
        return false;
    }

    /** Every few seconds: lets old damage go. */
    static void fade(ServerLevel level) {
        Map<BlockPos, Wound> wounds = ALL.get(level);
        if (wounds == null) return;
        long now = level.getGameTime();
        for (Iterator<Map.Entry<BlockPos, Wound>> i = wounds.entrySet().iterator(); i.hasNext(); ) {
            Map.Entry<BlockPos, Wound> e = i.next();
            if (now - e.getValue().last < FORGET_AFTER) continue;
            level.destroyBlockProgress(e.getValue().id, e.getKey(), -1);
            i.remove();
        }
    }

    private BlockWounds() {}
}
