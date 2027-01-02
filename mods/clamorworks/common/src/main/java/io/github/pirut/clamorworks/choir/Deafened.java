package io.github.pirut.clamorworks.choir;

import io.github.pirut.clamorworks.gear.DefenceBlockEntity;
import io.github.pirut.clamorworks.skarn.TurretBlockEntity;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.SignalPort;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.function.BiPredicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;

/**
 * Turrets that a roar has turned off for some seconds. To them it is as if the condition on their signal cable were not met: every one of them
 * asks for that before it does anything. Not saved: after a restart they hear again.
 */
public final class Deafened {
    private static final Map<Level, Map<BlockPos, Long>> UNTIL = new IdentityHashMap<>();
    /** The roars themselves, for guns that have no place of their own: on trains and ships. */
    private static final Map<Level, List<Roar>> ROARS = new IdentityHashMap<>();

    private record Roar(Vec3 at, double radius, long until) {}

    /** Puts itself between the turrets and their cables. After the logic has started. */
    static void init() {
        BiPredicate<Level, BlockPos> cables = SignalPort.Hook.allowed;
        SignalPort.Hook.allowed = (level, pos) -> !at(level, pos) && cables.test(level, pos);
    }

    static boolean at(Level level, BlockPos pos) {
        if (UNTIL.isEmpty()) return false;
        Map<BlockPos, Long> here = UNTIL.get(level);
        Long until = here == null ? null : here.get(pos);
        return until != null && level.getGameTime() < until;
    }

    /** For a gun that moves: whether the last roar reaches where it is now. Whoever works it by hand can go on. */
    public static boolean here(Level level, Vec3 at) {
        if (ROARS.isEmpty()) return false;
        List<Roar> all = ROARS.get(level);
        if (all == null) return false;
        long now = level.getGameTime();
        for (Roar r : all) if (now < r.until && at.distanceToSqr(r.at) <= r.radius * r.radius) return true;
        return false;
    }

    static boolean turret(BlockEntity be) {
        return be instanceof TurretBlockEntity || be instanceof DefenceBlockEntity;
    }

    /** All turrets, guns and posts within so many blocks of a place. */
    static List<BlockEntity> turrets(ServerLevel level, Vec3 at, double radius) {
        List<BlockEntity> out = new ArrayList<>();
        for (int cx = (int) Math.floor(at.x - radius) >> 4; cx <= (int) Math.floor(at.x + radius) >> 4; cx++) {
            for (int cz = (int) Math.floor(at.z - radius) >> 4; cz <= (int) Math.floor(at.z + radius) >> 4; cz++) {
                for (BlockEntity be : Chunks.things(level, cx, cz, (int) at.y, (int) radius)) if (turret(be) && be.getBlockPos().distToCenterSqr(at) <= radius * radius) out.add(be);
            }
        }
        return out;
    }

    /** The roar: every turret round a place hears nothing but that for so many ticks. Returns how many. */
    static int roar(ServerLevel level, Vec3 at, double radius, int ticks) {
        List<BlockEntity> all = turrets(level, at, radius);
        Map<BlockPos, Long> here = UNTIL.computeIfAbsent(level, k -> new HashMap<>());
        for (BlockEntity be : all) here.merge(be.getBlockPos().immutable(), level.getGameTime() + ticks, Math::max);
        ROARS.computeIfAbsent(level, k -> new ArrayList<>()).add(new Roar(at, radius, level.getGameTime() + ticks));
        return all.size();
    }

    /** Every tick of a level: they can be seen to be out of order. */
    static void tick(ServerLevel level) {
        List<Roar> roars = ROARS.get(level);
        if (roars != null && roars.removeIf(r -> level.getGameTime() >= r.until) && roars.isEmpty()) ROARS.remove(level);
        Map<BlockPos, Long> here = UNTIL.get(level);
        if (here == null) return;
        long now = level.getGameTime();
        for (Iterator<Map.Entry<BlockPos, Long>> i = here.entrySet().iterator(); i.hasNext(); ) {
            Map.Entry<BlockPos, Long> e = i.next();
            if (now >= e.getValue()) i.remove();
            else if ((now + e.getKey().hashCode()) % 8 == 0) level.sendParticles(ParticleTypes.NOTE, e.getKey().getX() + 0.5, e.getKey().getY() + 2.2, e.getKey().getZ() + 0.5, 1, 0.3, 0.2, 0.3, 1);
        }
        if (here.isEmpty()) UNTIL.remove(level);
    }

    static void clear() {
        UNTIL.clear();
        ROARS.clear();
    }

    private Deafened() {}
}
