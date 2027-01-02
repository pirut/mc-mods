package io.github.pirut.clamorworks.gear;

import io.github.pirut.clamorworks.machine.BigBlock;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.skarn.SkarnWorld;
import io.github.pirut.clamorworks.world.Works;
import java.util.IdentityHashMap;
import java.util.Map;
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
    /** When each gun was last heard of. */
    private static final Map<ServerLevel, Map<LongGunCore, Long>> GUNS = new IdentityHashMap<>();

    /** Every gun says each tick that it is there. */
    static void know(ServerLevel level, LongGunCore gun) {
        GUNS.computeIfAbsent(level, k -> new IdentityHashMap<>()).put(gun, level.getGameTime());
    }

    static void clear() {
        GUNS.clear();
    }

    /** Every loaded long gun in reach gives that place three shells. Returns how many guns that is. */
    public static int fireAt(ServerLevel level, BlockPos at) {
        Map<LongGunCore, Long> guns = GUNS.get(level);
        if (guns == null) return 0;
        long now = level.getGameTime();
        guns.values().removeIf(last -> now - last > 5);
        int n = 0;
        for (LongGunCore g : guns.keySet()) {
            if (g.shells().isEmpty() || !g.reaches(at)) continue;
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
        ServerLevel level = player.serverLevel();
        if (!(walk ? walk(player, hit.getBlockPos()) : fire(player, BigBlock.resolve(level, hit.getBlockPos())))) return;
        level.sendParticles(player, ParticleTypes.END_ROD, true, hit.getLocation().x, hit.getLocation().y + 1, hit.getLocation().z, 30, 0.05, 1.5, 0.05, 0.01);
    }

    /** Tells the guns, and the player what came of it. */
    private static boolean fire(ServerPlayer player, BlockPos at) {
        int n = fireAt(player.serverLevel(), at);
        player.displayClientMessage(n == 0 ? Txt.of("mark.no_gun", "No loaded Long Gun reaches that") : n == 1 ? Txt.of("mark.one_gun", "The Long Gun turns to it")
                : Txt.of("mark.guns", "%s Long Guns turn to it", n), true);
        return n > 0;
    }

    private static boolean walk(ServerPlayer player, BlockPos at) {
        boolean goes = walkTo(player, at);
        player.displayClientMessage(goes ? Txt.of("mark.walks", "The Walker is on its way") : Txt.of("mark.no_walker", "No Walker near enough to hear you"), true);
        return goes;
    }

    /** The same from the works map. */
    static void init() {
        Works.mapOrder("long_gun", Txt.of("mark.map_fire", "Long Guns: fire here"), "clamorworks:long_shell", (player, at) -> {
            // A nest close to where the map was clicked is what was meant
            BlockPos nest = SkarnWorld.at(player.serverLevel(), at).nearestGeode(at);
            boolean near = nest != null && Math.hypot(nest.getX() - at.getX(), nest.getZ() - at.getZ()) < 12;
            fire(player, near ? nest : at);
        });
        Works.mapOrder("walker", Txt.of("mark.map_walk", "Walker: come here"), "clamorworks:walker", Orders::walk);
    }

    private Orders() {}
}
