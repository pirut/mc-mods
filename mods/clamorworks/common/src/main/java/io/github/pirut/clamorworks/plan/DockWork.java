package io.github.pirut.clamorworks.plan;

import io.github.pirut.clamorworks.core.drone.Cost;
import io.github.pirut.clamorworks.core.drone.Flight;
import io.github.pirut.clamorworks.drone.DroneLevel;
import io.github.pirut.clamorworks.drone.ItemKey;
import io.github.pirut.clamorworks.world.PersonalDrones;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * The small drones of an armour dock: they build what is planned near their wearer, out of the wearer's pockets, with nothing in hand. They
 * pay by the same rule as the big ones ({@link Cost}), from the cells in the armour and when they set out.
 */
final class DockWork implements PersonalDrones.Core {
    /** Blocks they go, blocks a tick, and ticks over a block. */
    private static final int REACH = 9, HOLD = 8;
    private static final double PACE = 0.45;
    private static final int[][] AROUND = HandWork.around(REACH);

    /** One of them under way: there, and then back. */
    private static final class Job {
        final ServerPlayer player;
        final Ghosts plans;
        final Ghosts.Ghost ghost;
        final int id;
        final Vec3 there;
        boolean back;
        long next;

        Job(ServerPlayer player, Ghosts plans, Ghosts.Ghost ghost, int id) {
            this.player = player;
            this.plans = plans;
            this.ghost = ghost;
            this.id = id;
            there = new Vec3(ghost.pos.getX() + 0.5, ghost.pos.getY() + 1.1, ghost.pos.getZ() + 0.5);
        }
    }

    private static final List<Job> JOBS = new ArrayList<>();
    /** Below 0, where no tower's drone is. */
    private static int lastId;

    static void clear() {
        JOBS.clear();
    }

    private static Vec3 dock(ServerPlayer p) {
        return p.position().add(0, 1.6, 0);
    }

    @Override
    public double look(ServerPlayer player, int drones, double charge) {
        if (!player.mayBuild()) return 0;
        ServerLevel level = player.serverLevel();
        Ghosts plans = Ghosts.of(level);
        if (plans.ghosts.isEmpty()) return 0;
        Map<ItemKey, Integer> has = new HashMap<>();
        int free = drones;
        for (Job j : JOBS) {
            if (j.player != player) continue;
            free--;
            // What they are on their way with is still in the pockets
            if (!j.back) has.merge(j.ghost.site.item, -j.ghost.site.count, Integer::sum);
        }
        if (free <= 0) return 0;
        Map<ItemKey, Integer> left = new HashMap<>();
        Vec3 from = dock(player);
        BlockPos middle = BlockPos.containing(from);
        double used = 0;
        for (int[] s : AROUND) {
            BlockPos at = middle.offset(s[0], s[1], s[2]);
            Ghosts.Ghost g = plans.ghosts.get(at);
            if (g == null || g.site == null || g.site.taken() || level.getGameTime() < g.refused || underWay(g)) continue;
            ItemKey item = g.site.item;
            int n = g.site.count;
            if (!player.hasInfiniteMaterials() && left.computeIfAbsent(item, k -> HandWork.count(player, k) + has.getOrDefault(k, 0)) < n) continue;
            if (!plans.canBuild(g) || !level.mayInteract(player, at)) continue;
            Job j = new Job(player, plans, g, --lastId);
            double cost = Cost.small(from.distanceTo(j.there), n);
            if (used + cost > charge) break;
            used += cost;
            left.merge(item, -n, Integer::sum);
            JOBS.add(j);
            fly(j, level, from, j.there, item.stack(1));
            if (--free <= 0) break;
        }
        return used;
    }

    private static boolean underWay(Ghosts.Ghost g) {
        for (Job j : JOBS) if (j.ghost == g && !j.back) return true;
        return false;
    }

    private static void fly(Job j, ServerLevel level, Vec3 from, Vec3 to, ItemStack cargo) {
        int ticks = Flight.ticks(to.x - from.x, to.y - from.y, to.z - from.z, PACE);
        j.next = level.getGameTime() + ticks + (j.back ? 0 : HOLD);
        DroneLevel.of(level).small(j.id, from, to, ticks, j.back ? 0 : HOLD, !j.back, cargo);
    }

    static void tickAll(MinecraftServer server) {
        if (JOBS.isEmpty() || !server.tickRateManager().runsNormally()) return;
        for (Iterator<Job> i = JOBS.iterator(); i.hasNext(); ) {
            Job j = i.next();
            ServerLevel level = j.plans.level();
            boolean lost = j.player.hasDisconnected() || !j.player.isAlive() || j.player.serverLevel() != level;
            if (!lost && level.getGameTime() < j.next) continue;
            if (!lost && !j.back) {
                // Somebody may have been faster, or the pockets are empty by now: then it was for nothing
                if (j.plans.ghosts.get(j.ghost.pos) == j.ghost && level.mayInteract(j.player, j.ghost.pos)) HandWork.build(j.player, j.plans, j.ghost);
                j.back = true;
                fly(j, level, j.there, dock(j.player), ItemStack.EMPTY);
                continue;
            }
            DroneLevel.of(level).smallGone(j.id);
            i.remove();
        }
    }
}
