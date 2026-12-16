package io.github.pirut.bloodfeud.game;

import io.github.pirut.bloodfeud.feud.Caravan;
import io.github.pirut.bloodfeud.feud.Feud;
import io.github.pirut.bloodfeud.feud.Pack;
import io.github.pirut.bloodfeud.feud.strategy.Resource;
import io.github.pirut.bloodfeud.feud.territory.Territory;
import io.github.pirut.bloodfeud.game.camp.CampBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.SlotAccess;
import net.minecraft.world.entity.animal.horse.AbstractChestedHorse;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Caravans in the world (TRADE.md, R1): while players can see where a caravan has got to on its route, it is there,
 * one or two mules with the load in their chests, led by the buyer's grunts, walking the route chunk by chunk; out of
 * sight it leaves the world and the engine walks it on ({@link Feud#caravans}). Take from a chest while its escort lives
 * and you rob it; kill the escort and the mules, with their chests, are yours.
 */
final class Caravans {
    static final String TAG = "bloodfeud.caravan";
    /** How near players must see a caravan's spot for it to be there. */
    static final int SIGHT = 24;
    /** A caravan unseen this long leaves the world. */
    static final long UNSEEN_LEAVE = 600;
    /** A waypoint is reached within this many blocks; one not reached in this long is passed by. */
    static final double REACH = 3.5;
    static final long STUCK = 600;
    /** Chest slots on a mule. */
    static final int SLOTS = 15;

    /** A caravan shown in the world. */
    private static final class Shown {
        final long caravan;
        final List<UUID> mules = new ArrayList<>(), escort = new ArrayList<>();
        /** What the mules' chests held at the last look, by item. */
        final Map<Item, Integer> seen = new HashMap<>();
        boolean leg;
        int waypoint;
        long lastSeen, waypointSince;

        Shown(long caravan, long now) {
            this.caravan = caravan;
            this.lastSeen = now;
            this.waypointSince = now;
        }
    }

    private final Live live;
    private CampBuilder.Sight sight = CampBuilder::seenByPlayer;
    private final Map<Long, Shown> shown = new HashMap<>();
    /** For the bridge. */
    long spawned, left, robbed, broken, nanos, maxNanos, ticks;

    Caravans(Live live) {
        this.live = live;
    }

    void setSight(CampBuilder.Sight sight) {
        this.sight = sight;
    }

    /** The item a unit of a resource is carried as, and how many make a unit (water is in skins nobody sees). */
    static Item item(int r) {
        return switch (Resource.values()[r]) {
            case FOOD -> Items.BREAD;
            case STONE -> Items.COBBLESTONE;
            case ORE -> Items.RAW_IRON;
            case RARE_ORE -> Items.DIAMOND;
            case WOOD -> Items.OAK_LOG;
            case LEATHER -> Items.LEATHER;
            case WOOL -> Items.WHITE_WOOL;
            default -> null;
        };
    }

    static int perUnit(int r) {
        return switch (Resource.values()[r]) {
            case STONE -> 8;
            case ORE -> 2;
            case RARE_ORE -> 1;
            default -> 4;
        };
    }

    // ---------------------------------------------------------------- where on the route

    /** The block position a fraction of the way along a route (0 the buyer's camp, 1 the seller's), on the surface. */
    static double[] point(long[] route, double along) {
        if (route.length == 1) return new double[]{Territory.cx(route[0]) * 16 + 8, Territory.cz(route[0]) * 16 + 8};
        double total = Territory.routeLength(route), want = Math.max(0, Math.min(1, along)) * total, d = 0;
        for (int i = 1; i < route.length; i++) {
            double ax = Territory.cx(route[i - 1]) * 16 + 8, az = Territory.cz(route[i - 1]) * 16 + 8;
            double bx = Territory.cx(route[i]) * 16 + 8, bz = Territory.cz(route[i]) * 16 + 8;
            double step = Math.hypot(bx - ax, bz - az);
            if (d + step >= want || i == route.length - 1) {
                double t = step <= 0 ? 1 : Math.min(1, (want - d) / step);
                return new double[]{ax + (bx - ax) * t, az + (bz - az) * t};
            }
            d += step;
        }
        return new double[]{Territory.cx(route[route.length - 1]) * 16 + 8, Territory.cz(route[route.length - 1]) * 16 + 8};
    }

    /** The waypoints of a leg in walking order (chunk middles), and how far along the leg each is, in blocks. */
    private static double[][] waypoints(Caravan c) {
        int n = c.route.length;
        double[][] out = new double[n][3];
        double d = 0;
        for (int i = 0; i < n; i++) {
            long k = c.route[c.back ? n - 1 - i : i];
            out[i][0] = Territory.cx(k) * 16 + 8;
            out[i][1] = Territory.cz(k) * 16 + 8;
            if (i > 0) d += Math.hypot(out[i][0] - out[i - 1][0], out[i][1] - out[i - 1][1]);
            out[i][2] = d;
        }
        return out;
    }

    private static BlockPos surface(ServerLevel level, double x, double z) {
        int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
        if (level.getChunkSource().getChunkNow(bx >> 4, bz >> 4) == null) return null;
        return new BlockPos(bx, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz), bz);
    }

    // ---------------------------------------------------------------- each tick

    void tick(MinecraftServer server, long gt) {
        long t0 = System.nanoTime();
        try {
            Feud f = live.feud();
            if (gt % 20 == 5) {
                f.caravans(live.now()); // those out of sight walk on (and arrive)
                second(server, f, gt);
            }
            if (gt % 10 == 0) walk(f, gt);
        } finally {
            long took = System.nanoTime() - t0;
            nanos += took;
            maxNanos = Math.max(maxNanos, took);
            ticks++;
        }
    }

    /** Once a second: caravans in sight come into the world, those out of sight leave it; chests are looked at. */
    private void second(MinecraftServer server, Feud f, long gt) {
        for (Caravan c : new ArrayList<>(f.caravans.values())) {
            Pack buyer = f.pack(c.buyer);
            ServerLevel level = live.level(c.dimension);
            if (buyer == null || level == null) continue;
            Shown s = shown.get(c.id);
            double[] at = s == null ? point(c.route, c.along()) : leaderAt(level, s);
            if (at == null) continue;
            BlockPos pos = surface(level, at[0], at[1]);
            boolean seen = pos != null && sight.seen(server, level, pos, SIGHT);
            if (s == null) {
                if (seen) show(level, f, buyer, c, pos, gt);
                continue;
            }
            if (seen) s.lastSeen = gt;
            else if (gt - s.lastSeen > UNSEEN_LEAVE) {
                hide(level, c, s);
                continue;
            }
            if (s.leg != c.back) { // a new leg: the chests now hold what was bought
                s.leg = c.back;
                s.waypoint = 0;
                fill(level, c, s);
            } else {
                chests(level, f, c, s);
            }
        }
        // caravans gone from the engine (home, broken, their pack gone): their mobs leave
        for (Iterator<Map.Entry<Long, Shown>> it = shown.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<Long, Shown> e = it.next();
            if (f.caravans.containsKey(e.getKey())) continue;
            for (ServerLevel level : server.getAllLevels()) dismiss(level, e.getValue(), true);
            it.remove();
        }
    }

    private double[] leaderAt(ServerLevel level, Shown s) {
        for (UUID id : s.escort) {
            if (level.getEntity(id) instanceof Mob m && m.isAlive()) return new double[]{m.getX(), m.getZ()};
        }
        return null;
    }

    /** A caravan comes into the world where it has got to: its mules, their chests full, and its escort. */
    private void show(ServerLevel level, Feud f, Pack buyer, Caravan c, BlockPos pos, long gt) {
        int escort = Math.min(4, 2 + (int) (c.carried() / 6)), mules = c.carried() > 6 ? 2 : 1;
        if (buyer.grunts < escort) return; // nobody to send
        Shown s = new Shown(c.id, gt);
        s.leg = c.back;
        double[][] wp = waypoints(c);
        while (s.waypoint < wp.length - 1 && wp[s.waypoint][2] <= c.progress) s.waypoint++;
        for (int i = 0; i < escort; i++) {
            Mob g = live.hireMiner(level, buyer, pos);
            if (g == null) continue;
            g.addTag(TAG);
            s.escort.add(g.getUUID());
        }
        if (s.escort.isEmpty()) return;
        Mob leader = (Mob) level.getEntity(s.escort.get(0));
        for (int i = 0; i < mules; i++) {
            AbstractChestedHorse mule = EntityType.MULE.create(level);
            if (mule == null) continue;
            // somewhere a mule can stand near its spot on the road (never in a wall, nor on a roof of the camp it left)
            BlockPos stand = io.github.pirut.lib.Spots.near(level, pos, 1, 8, level.getRandom());
            if (stand == null) stand = pos;
            mule.moveTo(stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5, 0, 0);
            mule.finalizeSpawn(level, level.getCurrentDifficultyAt(pos), MobSpawnType.EVENT, null);
            // tamed, with a chest: loaded the way the game loads a chested mule, so its inventory has the chest's slots
            net.minecraft.nbt.CompoundTag tag = new net.minecraft.nbt.CompoundTag();
            mule.saveWithoutId(tag);
            tag.putBoolean("ChestedHorse", true);
            tag.putBoolean("Tame", true);
            mule.load(tag);
            mule.addTag(TAG);
            mule.setPersistenceRequired();
            s.mules.add(mule.getUUID()); // known before it joins the world, so it isn't taken for a stray
            shown.put(c.id, s);
            level.addFreshEntity(mule);
            if (leader != null) mule.setLeashedTo(leader, true);
        }
        shown.put(c.id, s);
        c.shown = true;
        fill(level, c, s);
        spawned++;
    }

    /** Out of sight for long enough: the caravan leaves the world and walks on in the engine. */
    private void hide(ServerLevel level, Caravan c, Shown s) {
        dismiss(level, s, false);
        shown.remove(c.id);
        c.shown = false;
        c.movedAt = live.now();
        left++;
    }

    private void dismiss(ServerLevel level, Shown s, boolean keepMules) {
        for (UUID id : s.escort) {
            live.forgetGrunt(id);
            Entity e = level.getEntity(id);
            if (e != null) e.discard();
        }
        if (!keepMules) {
            for (UUID id : s.mules) {
                Entity e = level.getEntity(id);
                if (e != null) e.discard();
            }
        }
    }

    /** Every half second: the leader walks to the next waypoint, the others keep up; the engine is told how far it got. */
    private void walk(Feud f, long gt) {
        for (Map.Entry<Long, Shown> e : shown.entrySet()) {
            Caravan c = f.caravans.get(e.getKey());
            Shown s = e.getValue();
            ServerLevel level = c == null ? null : live.level(c.dimension);
            if (level == null) continue;
            Mob leader = null;
            for (UUID id : s.escort) if (leader == null && level.getEntity(id) instanceof Mob m && m.isAlive()) leader = m;
            if (leader == null) continue;
            double[][] wp = waypoints(c);
            if (s.waypoint >= wp.length) s.waypoint = wp.length - 1;
            double[] w = wp[s.waypoint];
            double dx = leader.getX() - w[0], dz = leader.getZ() - w[1];
            boolean reached = dx * dx + dz * dz <= REACH * REACH;
            if (reached || gt - s.waypointSince > STUCK) {
                f.caravanAt(c, w[2], live.now());
                if (s.waypoint < wp.length - 1) {
                    s.waypoint++;
                    s.waypointSince = gt;
                } else if (c.progress >= c.length - 1e-6) {
                    continue; // at the end of the leg: the engine hands over and turns it round
                }
                w = wp[s.waypoint];
                leader.getNavigation().stop(); // on to the next one at once
            } else {
                // between waypoints: how far along this stretch it is
                double[] prev = wp[Math.max(0, s.waypoint - 1)];
                double seg = Math.max(1e-6, w[2] - prev[2]);
                double t = 1 - Math.min(1, Math.hypot(dx, dz) / seg);
                f.caravanAt(c, prev[2] + seg * Math.max(0, t), live.now());
            }
            if (leader.getNavigation().isDone()) {
                BlockPos to = surface(level, w[0], w[1]);
                if (to != null) leader.getNavigation().moveTo(to.getX() + 0.5, to.getY(), to.getZ() + 0.5, 1.1);
            }
            for (UUID id : s.escort) {
                if (!(level.getEntity(id) instanceof Mob m) || m == leader || !m.isAlive()) continue;
                if (m.distanceToSqr(leader) > 16 && m.getNavigation().isDone()) m.getNavigation().moveTo(leader, 1.0);
            }
        }
    }

    // ---------------------------------------------------------------- the load in the chests

    private List<AbstractChestedHorse> mules(ServerLevel level, Shown s) {
        List<AbstractChestedHorse> out = new ArrayList<>();
        for (UUID id : s.mules) if (level.getEntity(id) instanceof AbstractChestedHorse m && m.isAlive()) out.add(m);
        return out;
    }

    /** The load as items, shared over the mules' chests. */
    private void fill(ServerLevel level, Caravan c, Shown s) {
        List<AbstractChestedHorse> mules = mules(level, s);
        if (mules.isEmpty()) return;
        for (AbstractChestedHorse m : mules) for (int i = 0; i < SLOTS; i++) m.getSlot(500 + i).set(ItemStack.EMPTY);
        s.seen.clear();
        int mule = 0, slot = 0;
        for (int r = 0; r < Resource.COUNT; r++) {
            Item item = item(r);
            if (item == null) continue;
            int n = (int) Math.round(c.load[r] * perUnit(r));
            if (n > 0) s.seen.merge(item, n, Integer::sum);
            while (n > 0 && mule < mules.size()) {
                int put = Math.min(n, item.getDefaultMaxStackSize());
                SlotAccess a = mules.get(mule).getSlot(500 + slot);
                a.set(new ItemStack(item, put));
                n -= put;
                if (++slot >= SLOTS) {
                    slot = 0;
                    mule++;
                }
            }
        }
    }

    private static Map<Item, Integer> count(List<AbstractChestedHorse> mules) {
        Map<Item, Integer> out = new HashMap<>();
        for (AbstractChestedHorse m : mules) {
            for (int i = 0; i < SLOTS; i++) {
                ItemStack st = m.getSlot(500 + i).get();
                if (!st.isEmpty()) out.merge(st.getItem(), st.getCount(), Integer::sum);
            }
        }
        return out;
    }

    /** Items gone from the chests while a player stood by were taken by that player: the caravan was robbed. */
    private void chests(ServerLevel level, Feud f, Caravan c, Shown s) {
        List<AbstractChestedHorse> mules = mules(level, s);
        if (mules.isEmpty()) return;
        Map<Item, Integer> now = count(mules);
        int had = 0, have = 0;
        for (Map.Entry<Item, Integer> e : s.seen.entrySet()) {
            had += e.getValue();
            have += Math.min(e.getValue(), now.getOrDefault(e.getKey(), 0));
        }
        if (had <= 0 || have >= had) return;
        ServerPlayer by = null;
        for (AbstractChestedHorse m : mules) {
            net.minecraft.world.entity.player.Player p = level.getNearestPlayer(m, 6);
            if (p instanceof ServerPlayer sp && !sp.isSpectator()) by = sp;
        }
        if (by == null) {
            fill(level, c, s); // nobody near: the escort put it back
            return;
        }
        f.caravanRobbed(c, by.getUUID(), by.getGameProfile().getName(), (had - have) / (double) had, live.now());
        robbed++;
        live.changed();
        s.seen.clear();
        s.seen.putAll(now);
    }

    // ---------------------------------------------------------------- deaths

    /** An escort or a mule died. True if it was a caravan's. */
    boolean died(LivingEntity dead, DamageSource source) {
        Feud f = live.feud();
        for (Iterator<Map.Entry<Long, Shown>> it = shown.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<Long, Shown> e = it.next();
            Shown s = e.getValue();
            Caravan c = f.caravans.get(e.getKey());
            ServerPlayer by = source.getEntity() instanceof ServerPlayer sp ? sp : null;
            if (s.escort.remove(dead.getUUID())) {
                live.forgetGrunt(dead.getUUID());
                if (c != null && s.escort.isEmpty() && dead.level() instanceof ServerLevel level) {
                    // the escort is dead: the caravan is broken, its mules and their chests left to whoever is there
                    f.caravanBroken(c, by == null ? null : by.getUUID(), by == null ? null : by.getGameProfile().getName(), live.now());
                    for (AbstractChestedHorse m : mules(level, s)) {
                        m.dropLeash(true, false);
                        m.removeTag(TAG);
                    }
                    s.mules.clear();
                    it.remove();
                    broken++;
                    live.changed();
                }
                return true;
            }
            if (s.mules.remove(dead.getUUID())) {
                if (c != null && dead instanceof AbstractChestedHorse m) {
                    // its chest falls with it: its share of the load is lost
                    int in = 0;
                    for (int i = 0; i < SLOTS; i++) in += m.getSlot(500 + i).get().getCount();
                    int all = 0;
                    for (int v : s.seen.values()) all += v;
                    if (all > 0) {
                        f.caravanRobbed(c, by == null ? null : by.getUUID(), by == null ? null : by.getGameProfile().getName(),
                                Math.min(1, in / (double) all), live.now());
                        live.changed();
                    }
                    if (dead.level() instanceof ServerLevel level) {
                        s.seen.clear();
                        s.seen.putAll(count(mules(level, s)));
                    }
                }
                return true;
            }
        }
        return false;
    }

    /** At server stop: every caravan leaves the world, its load still on the road in the engine. */
    void clearAll(MinecraftServer server) {
        Feud f = live.feud();
        for (Map.Entry<Long, Shown> e : shown.entrySet()) {
            Caravan c = f.caravans.get(e.getKey());
            for (ServerLevel level : server.getAllLevels()) dismiss(level, e.getValue(), false);
            if (c != null) c.shown = false;
        }
        shown.clear();
    }

    boolean tracked(UUID mob) {
        for (Shown s : shown.values()) if (s.mules.contains(mob) || s.escort.contains(mob)) return true;
        return false;
    }

    List<String> report() {
        Feud f = live.feud();
        List<String> out = new ArrayList<>();
        double n = Math.max(1, ticks);
        out.add(String.format(java.util.Locale.ROOT, "caravans out=%d sent=%d home=%d shown=%d spawned=%d left=%d robbed=%d broken=%d meanMs=%.4f maxMs=%.3f",
                f.caravans.size(), f.caravansSent, f.caravansHome, shown.size(), spawned, left, robbed, broken, nanos / n / 1e6, maxNanos / 1e6));
        for (Caravan c : f.caravans.values()) {
            double[] at = point(c.route, c.along());
            Shown s = shown.get(c.id);
            out.add(String.format(java.util.Locale.ROOT,
                    "caravan %d buyer=%s seller=%s give=%s:%.2f take=%s:%.2f back=%s progress=%.0f/%.0f at=%d,%d load=%.2f shown=%s escort=%d mules=%d",
                    c.id, c.buyer, c.seller, Resource.values()[c.give].key(), c.giveAmount, Resource.values()[c.take].key(), c.takeAmount,
                    c.back, c.progress, c.length, (int) at[0], (int) at[1], c.carried(), s != null, s == null ? 0 : s.escort.size(),
                    s == null ? 0 : s.mules.size()));
        }
        return out;
    }
}
