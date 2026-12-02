package io.github.pirut.bloodfeud.feud;

import io.github.pirut.bloodfeud.feud.strategy.NoiseTerrain;
import io.github.pirut.bloodfeud.feud.strategy.Resource;
import io.github.pirut.bloodfeud.feud.strategy.UtilityStrategist;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.UUID;

/**
 * The lab: N packs, M nights, with or without the strategic layer, all awake round one player. Used by the tests
 * (stability, scaling, ablations) and by hand:
 *
 * <pre>java ... StrategyLab packs nights seed on|off [radius] [uniform|varied]</pre>
 */
public final class StrategyLab {
    static final String OW = "minecraft:overworld";
    static final Feud.Places PLACES = (rnd, dm, x, z) -> "Place" + (x & 7);

    final Feud feud;
    final List<Feud.PlayerSpot> spots;
    long now;

    public static StrategyLab of(int packs, long setupSeed, long feudSeed, boolean on, double radius, boolean varied) {
        return new StrategyLab(packs, setupSeed, feudSeed, on, radius, varied);
    }

    public Feud feud() {
        return feud;
    }

    public long now() {
        return now;
    }

    public List<Feud.PlayerSpot> spots() {
        return spots;
    }

    /**
     * @param setupSeed where the packs stand and who they are (the same for every {@code feudSeed})
     * @param feudSeed  the engine's dice from the first night on
     */
    StrategyLab(int packs, long setupSeed, long feudSeed, boolean on, double radius, boolean varied) {
        feud = new Feud(new Random(setupSeed));
        feud.maxPacks = Integer.MAX_VALUE;
        feud.maxBrutes = Integer.MAX_VALUE;
        feud.campsEnabled = true; // the engine's settlement levels (nothing is built outside the game)
        if (on) feud.strategist = new UtilityStrategist();
        if (varied) feud.terrain = new NoiseTerrain(setupSeed, 400);
        Random r = new Random(setupSeed + 1);
        Family[] fam = Family.values();
        for (int i = 0; i < packs; i++) {
            double ang = r.nextDouble() * Math.PI * 2, d = Math.sqrt(r.nextDouble()) * radius;
            int x = (int) (Math.cos(ang) * d), z = (int) (Math.sin(ang) * d);
            Family fa = fam[r.nextInt(fam.length)];
            Brute boss = feud.rise(fa.defaultType, fa, OW, x, z, null, null, null, null, now);
            Pack p = feud.form(boss, PLACES, now, 4);
            for (int k = 0; k < 2; k++) feud.rise(fa.defaultType, fa, OW, x, z, null, null, null, p.id, now);
        }
        feud.drainNews();
        feud.random().setSeed(feudSeed);
        // One player in the middle; a wide world gets a grid of them, so every pack is awake.
        List<Feud.PlayerSpot> ps = new ArrayList<>();
        int reach = (int) Math.ceil(radius / 1800);
        for (int gx = -reach; gx <= reach; gx++) {
            for (int gz = -reach; gz <= reach; gz++) {
                if (radius <= 1500 && (gx != 0 || gz != 0)) continue;
                ps.add(new Feud.PlayerSpot(new UUID(7, ps.size()), OW, gx * 1800, gz * 1800));
            }
        }
        spots = List.copyOf(ps);
    }

    /** Plays one night; returns its cost in nanoseconds. */
    public long night() {
        now += Feud.DAY;
        long s = System.nanoTime();
        feud.night(now, spots, PLACES);
        long e = System.nanoTime() - s;
        feud.drainNews();
        return e;
    }

    String row(int night, long nanos) {
        int g = 0, v = 0;
        double[] st = new double[Resource.COUNT];
        for (Pack p : feud.packs.values()) {
            g += p.grunts;
            if (p.liege != null) v++;
            for (int r = 0; r < st.length; r++) st[r] += p.stores[r];
        }
        int n = Math.max(1, feud.packs.size());
        for (int r = 0; r < st.length; r++) st[r] = Math.round(st[r] / n * 10) / 10.0;
        return String.format(java.util.Locale.ROOT, "%4d %5d %6d %s %7d %6.2f", night, feud.packs.size(), g,
                Arrays.toString(st), v, nanos / 1e6);
    }

    public static void main(String[] a) {
        int n = Integer.parseInt(a[0]), nights = Integer.parseInt(a[1]);
        long seed = Long.parseLong(a[2]);
        boolean on = a[3].equals("on");
        double radius = a.length > 4 ? Double.parseDouble(a[4]) : 1500;
        boolean varied = a.length > 5 && a[5].equals("varied");
        StrategyLab lab = new StrategyLab(n, seed, seed * 7 + 3, on, radius, varied);
        System.out.println("night packs grunts stores(food,water,stone,ore,rare) vassals ms");
        long total = 0, worst = 0;
        List<Long> all = new ArrayList<>();
        for (int i = 1; i <= nights; i++) {
            long e = lab.night();
            total += e;
            worst = Math.max(worst, e);
            all.add(e);
            if (i % Math.max(1, nights / 10) == 0 || i == nights) System.out.println(lab.row(i, e));
        }
        all.sort(null);
        System.out.println("actions: " + lab.feud.strategyStats + " splits=" + lab.feud.splits.size()
                + " stale=" + lab.feud.staleDecisions);
        System.out.printf(java.util.Locale.ROOT, "mean/night=%.2f ms  median=%.2f ms  p95=%.2f ms  worst=%.2f ms%n",
                total / 1e6 / nights, all.get(all.size() / 2) / 1e6, all.get((int) (all.size() * 0.95)) / 1e6, worst / 1e6);
    }
}
