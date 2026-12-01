package io.github.pirut.bloodfeud.game;

import io.github.pirut.bloodfeud.BloodFeud;
import io.github.pirut.bloodfeud.feud.tactics.LispRuntime;
import io.github.pirut.bloodfeud.feud.tactics.Commander;
import io.github.pirut.bloodfeud.feud.tactics.DoctrineCommander;
import io.github.pirut.bloodfeud.feud.tactics.Field;
import io.github.pirut.bloodfeud.feud.tactics.SymbolicCommander;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Feasibility test C0.3 (DECISIONS.md, D-29): real mobs in bands round a moving "enemy" point, commanded once a second
 * by the war room — the general and every band's leader deciding at the same time, off the server thread — with the
 * orders carried out as movement. Only on a test-bridge server ({@code /bloodfeud bridge army ...}). It measures what
 * the war room costs the server (snapshot and orders on the server thread; deciding elsewhere) and where the game itself
 * stops keeping up with the mobs.
 */
final class ArmyTest {
    /** Leaders decide on this many threads at once; the general on the coordinating thread. */
    static final int THREADS = Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() - 1));
    private static final ExecutorService COORDINATOR = Executors.newSingleThreadExecutor(r -> daemon(r, "Blood Feud war room"));
    private static final ExecutorService LEADERS = Executors.newFixedThreadPool(THREADS, r -> daemon(r, "Blood Feud leader"));

    private static Thread daemon(Runnable r, String name) {
        Thread t = new Thread(r, name);
        t.setDaemon(true);
        return t;
    }

    record Soldier(Mob mob, Field.Role role) {
    }

    final ServerLevel level;
    final List<List<Soldier>> bands = new ArrayList<>();
    final List<long[]> forced = new ArrayList<>();
    double enemyX, enemyZ, centreX, centreZ;
    String mode = "off";
    Commander commander;
    CompletableFuture<Result> pending;
    long rounds, appliedOrders, skippedOrders, lastSeed;
    /** Orders waiting for their path: asking the game for a path runs A* on the server thread, so it is rationed. */
    final java.util.ArrayDeque<Field.Order> queue = new java.util.ArrayDeque<>();
    /** Where each mob was last sent, by its unit id: an order to about the same place asks for no new path. */
    final java.util.Map<Integer, double[]> sentTo = new java.util.HashMap<>();
    /** Server-thread time a tick may spend asking for paths (DECISIONS.md, D-31). */
    static final long PATH_BUDGET_NANOS = 2_000_000;
    static final double SAME_PLACE = 3.0;
    int queuePeak;
    long lispLoadNanos;
    double decideMsMax, decideMsSum, generalMsMax, leaderMsMax, snapshotMsMax, applyMsMax;

    record Result(List<Field.Order> orders, double decideMs, double generalMs, double leaderMsMax) {
    }

    ArmyTest(ServerLevel level) {
        this.level = level;
    }

    /** Forces the chunks round (x, z) so the mobs there move (entities only tick in such chunks). */
    void forceArea(int x, int z, int radiusChunks) {
        for (int cx = (x >> 4) - radiusChunks; cx <= (x >> 4) + radiusChunks; cx++) {
            for (int cz = (z >> 4) - radiusChunks; cz <= (z >> 4) + radiusChunks; cz++) {
                level.setChunkForced(cx, cz, true);
                forced.add(new long[]{cx, cz});
            }
        }
    }

    /** {@code count} bands of {@code size} mobs, on a ring 40 to 80 blocks round (x, z). */
    int spawn(int count, int size, int x, int z) {
        centreX = enemyX = x;
        centreZ = enemyZ = z;
        forceArea(x, z, 7);
        int made = 0;
        java.util.Random r = new java.util.Random(count * 31L + size);
        for (int b = 0; b < count; b++) {
            double a = 2 * Math.PI * b / count;
            int bx = x + (int) (Math.cos(a) * (40 + r.nextInt(40))), bz = z + (int) (Math.sin(a) * (40 + r.nextInt(40)));
            List<Soldier> band = new ArrayList<>();
            for (int i = 0; i < size; i++) {
                Field.Role role = switch (i % 10) {
                    case 0, 1, 2 -> Field.Role.SHIELD;
                    case 3, 4, 5 -> Field.Role.MELEE;
                    case 6, 7, 8 -> Field.Role.ARCHER;
                    default -> Field.Role.SCOUT;
                };
                // Mobs that don't burn in daylight: husks fight close, pillagers shoot.
                EntityType<? extends Mob> type = role == Field.Role.ARCHER ? EntityType.PILLAGER : EntityType.HUSK;
                int sx = bx + r.nextInt(9) - 4, sz = bz + r.nextInt(9) - 4;
                BlockPos at = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, new BlockPos(sx, 0, sz));
                Mob mob = type.create(level);
                if (mob == null) continue;
                mob.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, r.nextFloat() * 360, 0);
                mob.finalizeSpawn(level, level.getCurrentDifficultyAt(at), MobSpawnType.COMMAND, null);
                mob.setPersistenceRequired();
                mob.addTag("bloodfeud_armytest");
                if (level.addFreshEntity(mob)) {
                    band.add(new Soldier(mob, role));
                    made++;
                }
            }
            bands.add(band);
        }
        return made;
    }

    void clear() {
        mode = "off";
        for (List<Soldier> band : bands) for (Soldier s : band) s.mob.discard();
        bands.clear();
        for (long[] c : forced) level.setChunkForced((int) c[0], (int) c[1], false);
        forced.clear();
    }

    void run(String how) {
        mode = how;
        commander = switch (how) {
            case "java" -> new DoctrineCommander();
            case "kawa" -> null; // loaded off the server thread, on the first round
            default -> null;
        };
        rounds = appliedOrders = skippedOrders = 0;
        queue.clear();
        sentTo.clear();
        queuePeak = 0;
        decideMsMax = decideMsSum = generalMsMax = leaderMsMax = snapshotMsMax = applyMsMax = 0;
    }

    int alive() {
        int n = 0;
        for (List<Soldier> band : bands) for (Soldier s : band) if (s.mob.isAlive()) n++;
        return n;
    }

    /** Every tick: apply decisions that came back; once a second, move the enemy and send a new snapshot off. */
    void tick(long gameTime) {
        if (mode.equals("off") || bands.isEmpty()) return;
        if (pending != null && pending.isDone()) {
            long t0 = System.nanoTime();
            try {
                Result res = pending.join();
                apply(res.orders);
                rounds++;
                decideMsSum += res.decideMs;
                decideMsMax = Math.max(decideMsMax, res.decideMs);
                generalMsMax = Math.max(generalMsMax, res.generalMs);
                leaderMsMax = Math.max(leaderMsMax, res.leaderMsMax);
            } catch (RuntimeException e) {
                BloodFeud.LOG.error("Blood Feud: the war room test failed", e);
                mode = "off";
            }
            pending = null;
            applyMsMax = Math.max(applyMsMax, (System.nanoTime() - t0) / 1e6);
        }
        drain();
        if (pending != null || gameTime % 20 != 0) return;
        double a = gameTime / 400.0; // the enemy walks a circle of radius 24 every 20 seconds or so
        enemyX = centreX + Math.cos(a) * 24;
        enemyZ = centreZ + Math.sin(a) * 24;
        long t0 = System.nanoTime();
        Field field = snapshot(gameTime);
        snapshotMsMax = Math.max(snapshotMsMax, (System.nanoTime() - t0) / 1e6);
        long seed = lastSeed = gameTime * 0x9E3779B97F4A7C15L;
        String how = mode;
        pending = CompletableFuture.supplyAsync(() -> decide(how, field, seed), COORDINATOR);
    }

    private Field snapshot(long gameTime) {
        List<Field.Band> out = new ArrayList<>();
        int id = 0;
        for (int b = 0; b < bands.size(); b++) {
            List<Field.Unit> units = new ArrayList<>();
            double sx = 0, sz = 0;
            int n = 0;
            for (Soldier s : bands.get(b)) {
                int uid = id++;
                if (!s.mob.isAlive()) continue;
                units.add(new Field.Unit(uid, s.role, s.mob.getX(), s.mob.getZ(), s.mob.getHealth() / s.mob.getMaxHealth()));
                sx += s.mob.getX();
                sz += s.mob.getZ();
                n++;
            }
            if (n == 0) continue;
            out.add(new Field.Band(b, sx / n, sz / n, Math.max(0.3, (double) n / bands.get(b).size()), units));
        }
        boolean night = level.isNight();
        return new Field(gameTime, night, new Field.Enemy(enemyX, enemyZ, 1.0, Field.Weapon.BOW, false, false), out);
    }

    /** Off the server thread: the general, then every band's leader at once on the leaders' pool. */
    private Result decide(String how, Field field, long seed) {
        Commander c = commander;
        if (how.equals("kawa")) {
            if (c == null) {
                long t0 = System.nanoTime();
                c = commander = SymbolicCommander.load(); // loads the Kawa classes here, off the server thread
                lispLoadNanos = System.nanoTime() - t0;
            }
            Commander cc = c;
            return LispRuntime.call(() -> decideWith(cc, field, seed));
        }
        return decideWith(c, field, seed);
    }

    private static Result decideWith(Commander c, Field field, long seed) {
        long t0 = System.nanoTime();
        List<Field.BandPlan> plans = c.plan(field, seed);
        long t1 = System.nanoTime();
        List<Future<long[]>> timings = new ArrayList<>();
        List<Future<List<Field.Order>>> futures = new ArrayList<>();
        ClassLoader loader = Thread.currentThread().getContextClassLoader();
        for (int i = 0; i < plans.size(); i++) {
            Field.BandPlan plan = plans.get(i);
            long[] took = new long[1];
            futures.add(LEADERS.submit(() -> {
                Thread t = Thread.currentThread();
                ClassLoader before = t.getContextClassLoader();
                t.setContextClassLoader(loader);
                long s = System.nanoTime();
                try {
                    return c.lead(field, plan, seed);
                } finally {
                    took[0] = System.nanoTime() - s;
                    t.setContextClassLoader(before);
                }
            }));
            timings.add(CompletableFuture.completedFuture(took));
        }
        List<Field.Order> orders = new ArrayList<>();
        try {
            for (Future<List<Field.Order>> f : futures) orders.addAll(f.get());
            double leaderMax = 0;
            for (Future<long[]> f : timings) leaderMax = Math.max(leaderMax, f.get()[0] / 1e6);
            long t2 = System.nanoTime();
            return new Result(orders, (t2 - t0) / 1e6, (t1 - t0) / 1e6, leaderMax);
        } catch (Exception e) {
            throw new IllegalStateException("a leader failed", e);
        }
    }

    /** New orders replace the ones still waiting; those to about where the mob is already going ask for nothing. */
    private void apply(List<Field.Order> orders) {
        queue.clear();
        for (Field.Order o : orders) {
            double[] was = sentTo.get(o.unit());
            if (was != null && Math.hypot(was[0] - o.x(), was[1] - o.z()) < SAME_PLACE) {
                skippedOrders++;
                continue;
            }
            queue.add(o);
        }
        queuePeak = Math.max(queuePeak, queue.size());
    }

    /** Asks the game for paths, in order, until this tick's budget is spent. */
    private void drain() {
        if (queue.isEmpty()) return;
        List<Soldier> all = new ArrayList<>();
        for (List<Soldier> band : bands) all.addAll(band);
        long start = System.nanoTime();
        while (!queue.isEmpty() && System.nanoTime() - start < PATH_BUDGET_NANOS) {
            Field.Order o = queue.poll();
            if (o.unit() < 0 || o.unit() >= all.size()) continue;
            Mob mob = all.get(o.unit()).mob;
            if (!mob.isAlive()) continue;
            double speed = o.act() == Field.Act.FALL_BACK || o.act() == Field.Act.FLANK ? 1.2 : 1.0;
            if (o.act() == Field.Act.HOLD || o.act() == Field.Act.SHIELD_WALL) speed = 0.8;
            mob.getNavigation().moveTo(o.x(), mob.getY(), o.z(), speed);
            sentTo.put(o.unit(), new double[]{o.x(), o.z()});
            appliedOrders++;
        }
    }

    List<String> status() {
        return List.of(String.format(Locale.ROOT,
                "army mode=%s bands=%d alive=%d threads=%d rounds=%d orders=%d skipped=%d queuePeak=%d queued=%d decideMeanMs=%.2f decideMaxMs=%.2f generalMaxMs=%.3f leaderMaxMs=%.3f snapshotMaxMs=%.3f applyMaxMs=%.3f lispLoadMs=%.1f",
                mode, bands.size(), alive(), THREADS, rounds, appliedOrders, skippedOrders, queuePeak, queue.size(), rounds == 0 ? 0 : decideMsSum / rounds, decideMsMax,
                generalMsMax, leaderMsMax, snapshotMsMax, applyMsMax, lispLoadNanos / 1e6));
    }
}
