package io.github.pirut.clamorworks.gear;

import io.github.pirut.clamorworks.core.Waking;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.machine.TuningForkItem;
import io.github.pirut.clamorworks.skarn.GeodeBlockEntity;
import io.github.pirut.clamorworks.skarn.SkarnEntity;
import io.github.pirut.clamorworks.skarn.SkarnWorld;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.Lands;
import io.github.pirut.clamorworks.world.Sounds;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Long shells on their way. They are no entities: between the gun and the nest lies land that isn't loaded. The chunk they fall in is, by the
 * time they get there.
 */
final class LongShots {
    private static final double RADIUS = 6;
    /** Ticks between two warnings about the same gun. */
    private static final int WARN_EVERY = 600;

    /** @param home where the gun stood when it fired */
    private record Shot(LongGunCore gun, BlockPos home, Vec3 to, long due, double damage) {}

    private static final Map<ServerLevel, List<Shot>> ALL = new IdentityHashMap<>();
    private static final Map<BlockPos, Long> WARNED = new java.util.HashMap<>();

    static void launch(ServerLevel level, LongGunCore gun, BlockPos home, Vec3 from, Vec3 to, int ticks, double damage) {
        ALL.computeIfAbsent(level, k -> new ArrayList<>()).add(new Shot(gun, home.immutable(), to, level.getGameTime() + ticks, damage));
        BlockPos at = BlockPos.containing(to);
        // The ticket of a portal: it lets go by itself after fifteen seconds
        level.getChunkSource().addRegionTicket(TicketType.PORTAL, new ChunkPos(at), 2, at);
        Chunks.keep(level, List.of("clamorworks_shell", at), 300, at, 1);
        GearNet.longShot(level, from, to, ticks);
    }

    static void tick(MinecraftServer server) {
        if (ALL.isEmpty() || !server.tickRateManager().runsNormally()) return;
        for (Map.Entry<ServerLevel, List<Shot>> e : ALL.entrySet()) {
            ServerLevel level = e.getKey();
            long now = level.getGameTime();
            List<Shot> due = null;
            for (Iterator<Shot> i = e.getValue().iterator(); i.hasNext(); ) {
                Shot s = i.next();
                if (now < s.due || !level.isLoaded(BlockPos.containing(s.to)) && now < s.due + 60) continue;
                i.remove();
                if (due == null) due = new ArrayList<>();
                due.add(s);
            }
            if (due != null) for (Shot s : due) land(level, s);
        }
    }

    static void clear() {
        ALL.clear();
        WARNED.clear();
    }

    private static void land(ServerLevel level, Shot s) {
        BlockPos at = BlockPos.containing(s.to);
        if (!level.isLoaded(at)) return;
        GeodeBlockEntity nest = Targets.nest(level, at);
        boolean hit = nest != null;
        // From the map only x and z are known: it goes off on the ground
        Vec3 to = hit ? s.to : new Vec3(s.to.x, Lands.surface(level, Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at.getX(), at.getZ(), s.to.y), s.to.z);
        // The burst hurts nests in its circle by itself
        Bursts.burst(level, to.add(0, 0.6, 0), RADIUS, s.damage, null, null);
        // Spires that nobody is near enough to see are only numbers
        boolean spire = SkarnWorld.at(level, at).shelled(to, RADIUS, s.damage);
        Sounds.LONG_GUN_LAND.at(level, to.x, to.y, to.z);
        s.gun.landed(level, at, hit || spire);
        if (hit || spire) answer(level, at, s.home);
    }

    /** They come to see who that was: all who stand round the nest, and if those are few some that it wakes. */
    private static void answer(ServerLevel level, BlockPos nest, BlockPos gun) {
        SkarnWorld world = SkarnWorld.at(level, nest);
        // While the great bell holds them, in peaceful, or with the Skarn switched off, nobody gets up
        if (world.asleep()) return;
        int n = 0;
        for (SkarnEntity e : level.getEntitiesOfClass(SkarnEntity.class, new AABB(nest).inflate(44), e -> e.isAlive() && !e.tuned())) {
            if (n >= 24) break;
            e.march(gun);
            n++;
        }
        long now = level.getGameTime();
        Long last = WARNED.get(gun);
        boolean tell = last == null || Math.abs(now - last) > WARN_EVERY;
        if (n < 8 && tell) {
            Waking.Wave wave = Waking.wave(world.waking(), 60, level.random.nextLong()).capped(12 + world.grade() * 6);
            n += world.begin(level, nest, gun, wave);
        }
        if (n == 0 || !tell) return;
        WARNED.put(gun.immutable(), now);
        for (ServerPlayer p : level.players()) {
            if (p.distanceToSqr(Vec3.atCenterOf(gun)) > 200 * 200) continue;
            p.displayClientMessage(Txt.of("long_gun.answer", "The nest answers: about %s Skarn are coming for the Long Gun, from the %s", n,
                    TuningForkItem.way(nest.getX() - gun.getX(), nest.getZ() - gun.getZ())), false);
        }
        Sounds.POST_WARN.at(level, gun, 1, 0.9f);
    }

    private LongShots() {}
}
