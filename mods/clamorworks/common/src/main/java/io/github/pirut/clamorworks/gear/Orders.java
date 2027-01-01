package io.github.pirut.clamorworks.gear;

import io.github.pirut.clamorworks.machine.Txt;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/** Pointing at a place: through the game's own spyglass, or on a map. Long guns fire there, or a walker goes there. */
public final class Orders {
    private static final double SEES = 400, CALLS = 400;
    private static final Map<ServerLevel, Set<LongGunBlockEntity>> GUNS = new IdentityHashMap<>();

    /** Every gun says each tick that it is there. */
    static void know(ServerLevel level, LongGunBlockEntity gun) {
        GUNS.computeIfAbsent(level, k -> Collections.newSetFromMap(new IdentityHashMap<>())).add(gun);
    }

    static void clear() {
        GUNS.clear();
    }

    /** Every loaded long gun in reach gives that place three shells. Returns how many guns that is. */
    public static int fireAt(ServerLevel level, BlockPos at) {
        Set<LongGunBlockEntity> guns = GUNS.get(level);
        if (guns == null) return 0;
        guns.removeIf(g -> g.isRemoved() || g.getLevel() != level);
        int n = 0;
        for (LongGunBlockEntity g : guns) {
            if (g.empty() || !g.reaches(at)) continue;
            g.order(at);
            n++;
        }
        return n;
    }

    /** The player's walker sets off: the one they ride, or else the nearest empty one. False if there is none. */
    public static boolean walkTo(ServerPlayer player, BlockPos to) {
        Walker w = walker(player);
        if (w == null) return false;
        w.order(to);
        return true;
    }

    @Nullable
    private static Walker walker(ServerPlayer player) {
        if (player.getVehicle() instanceof Walker w) return w;
        Walker best = null;
        for (Walker w : player.serverLevel().getEntities(GearContent.WALKER.get(), w -> !w.isVehicle() && !w.broken() && w.distanceToSqr(player) < CALLS * CALLS)) {
            if (best == null || w.distanceToSqr(player) < best.distanceToSqr(player)) best = w;
        }
        return best;
    }

    /** From the spyglass: where the player looks. */
    static void spyglass(ServerPlayer player, boolean walk) {
        if (!player.isScoping() || player.isSpectator()) return;
        BlockHitResult hit = Targets.sight(player.serverLevel(), player.getEyePosition(), player.getLookAngle(), SEES);
        if (hit.getType() == HitResult.Type.MISS) {
            player.displayClientMessage(Txt.of("mark.nothing", "Nothing there to point at"), true);
            return;
        }
        BlockPos at = hit.getBlockPos();
        ServerLevel level = player.serverLevel();
        if (walk) {
            boolean goes = walkTo(player, at);
            player.displayClientMessage(goes ? Txt.of("mark.walks", "The Walker is on its way") : Txt.of("mark.no_walker", "No Walker near enough to hear you"), true);
            if (!goes) return;
        } else {
            BlockPos nest = io.github.pirut.clamorworks.machine.BigBlock.resolve(level, at);
            int n = fireAt(level, nest);
            player.displayClientMessage(n == 0 ? Txt.of("mark.no_gun", "No loaded Long Gun reaches that") : n == 1 ? Txt.of("mark.one_gun", "The Long Gun turns to it")
                    : Txt.of("mark.guns", "%s Long Guns turn to it", n), true);
            if (n == 0) return;
        }
        level.sendParticles(player, ParticleTypes.END_ROD, true, hit.getLocation().x, hit.getLocation().y + 1, hit.getLocation().z, 30, 0.05, 1.5, 0.05, 0.01);
    }

    private Orders() {}
}
