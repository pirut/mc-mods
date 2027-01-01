package io.github.pirut.clamorworks.skarn;

import io.github.pirut.clamorworks.machine.BigBlock;
import io.github.pirut.clamorworks.machine.FillerBlock;
import io.github.pirut.clamorworks.world.Works;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Damage the Skarn have done to blocks. It shows as the vanilla cracks, breaks the block when it adds up to the block's
 * {@link Solid#toughness}, and is forgotten when nobody has hit the block for a while. Nothing here is saved.
 */
final class BlockWounds {
    private static final class Wound {
        final int id = nextId--;
        float dealt;
        long last, sent;
        int shown = -1;
    }

    /** Crack overlays are told apart by a number; vanilla uses entity ids, which are never negative. */
    private static int nextId = -4000;
    private static final int FORGET_AFTER = 1200;
    /** A blow this hard is seen and heard on the far side of a wall. */
    private static final float HEAVY = 8;
    private static final Map<ServerLevel, Map<BlockPos, Wound>> ALL = new WeakHashMap<>();

    static boolean allowed(ServerLevel level) {
        return level.getGameRules().getBoolean(GameRules.RULE_MOBGRIEFING);
    }

    /** True for anything a player built with this mod: machines, belts, posts, turrets; and for rails. Not the ground or the nests. */
    static boolean isWorks(BlockGetter level, BlockPos pos, BlockState state) {
        Solid s = Solid.of(state);
        if (!s.works || !s.filler(state)) return s.works;
        BlockState whole = level.getBlockState(FillerBlock.controllerPos(state, pos));
        return Solid.of(whole).works && !Solid.of(whole).filler(whole);
    }

    /**
     * One blow at the block in {@code pos} (or the machine it is part of). Does nothing if mobs may not change blocks.
     * Returns true if the block broke.
     */
    static boolean hit(ServerLevel level, BlockPos pos, float damage, @Nullable Entity by) {
        if (damage <= 0 || !allowed(level)) return false;
        BlockPos at = BigBlock.resolve(level, pos).immutable();
        BlockState state = level.getBlockState(at);
        float toughness = Solid.of(state).toughness;
        if (toughness < 0) return false;
        Map<BlockPos, Wound> wounds = ALL.computeIfAbsent(level, k -> new HashMap<>());
        Wound w = wounds.computeIfAbsent(at, k -> new Wound());
        long now = level.getGameTime();
        w.dealt += damage;
        w.last = now;
        boolean works = isWorks(level, at, state);
        if (works) Works.alert(level, at, w.dealt >= toughness ? Works.Alert.DESTROYED : Works.Alert.ATTACKED, state.getBlock().getName());
        if (w.dealt >= toughness) {
            if (w.shown >= 0) level.destroyBlockProgress(w.id, at, -1);
            wounds.remove(at);
            Mending.lost.lost(level, at, state);
            // What players built drops as usual; earth and trees that are merely in the way are crushed
            return level.destroyBlock(at, !Solid.of(state).loose, by);
        }
        if (damage >= HEAVY) {
            // Dust off both sides of a wall, and a thud that goes through it
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, state), at.getX() + 0.5, at.getY() + 0.5, at.getZ() + 0.5, 12, 0.45, 0.4, 0.45, 0.05);
            level.playSound(null, at, state.getSoundType().getHitSound(), SoundSource.BLOCKS, 1.6f, 0.5f);
        }
        // The cracks go to everyone near: only when they grow, or before clients would forget them
        int stage = Mth.clamp((int) (w.dealt / toughness * 10), 0, 9);
        if (stage != w.shown || now - w.sent > 200) {
            w.sent = now;
            level.destroyBlockProgress(w.id, at, w.shown = stage);
        }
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

    /** Blocks with damage on them, for {@link Mending}. */
    static List<BlockPos> hurt(ServerLevel level) {
        Map<BlockPos, Wound> wounds = ALL.get(level);
        return wounds == null ? List.of() : new ArrayList<>(wounds.keySet());
    }

    /** As good as new. */
    static void heal(ServerLevel level, BlockPos pos) {
        Map<BlockPos, Wound> wounds = ALL.get(level);
        Wound w = wounds == null ? null : wounds.remove(pos);
        if (w != null && w.shown >= 0) level.destroyBlockProgress(w.id, pos, -1);
    }

    private BlockWounds() {}
}
