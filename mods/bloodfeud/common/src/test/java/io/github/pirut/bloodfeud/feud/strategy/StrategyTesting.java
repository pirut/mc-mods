package io.github.pirut.bloodfeud.feud.strategy;

import io.github.pirut.bloodfeud.feud.Brute;
import io.github.pirut.bloodfeud.feud.DeathCause;
import io.github.pirut.bloodfeud.feud.Family;
import io.github.pirut.bloodfeud.feud.Feud;
import io.github.pirut.bloodfeud.feud.Memory;
import io.github.pirut.bloodfeud.feud.Pack;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;

/** Small helpers shared by the strategic-layer tests. */
final class StrategyTesting {
    static final String OW = "minecraft:overworld";
    static final UUID PLAYER = new UUID(42, 42);
    static final Feud.Places PLACES = (r, d, x, z) -> "Place" + (x & 3);

    private StrategyTesting() {
    }

    static Feud strategic(long seed) {
        Feud f = new Feud(new Random(seed));
        f.strategist = new UtilityStrategist();
        return f;
    }

    /** A pack of {@code family} at (x, z) with a Boss, {@code extra} more Brutes and {@code grunts} grunts. */
    static Pack pack(Feud f, Family family, int x, int z, int extra, int grunts) {
        Brute boss = f.rise(family.defaultType, family, OW, x, z, null, null, null, null, 0);
        Pack p = f.form(boss, PLACES, 0, grunts);
        for (int i = 0; i < extra; i++) f.rise(family.defaultType, family, OW, x, z, null, null, null, p.id, 0);
        p.grunts = grunts;
        return p;
    }

    static List<Feud.PlayerSpot> at(int x, int z) {
        return List.of(new Feud.PlayerSpot(PLAYER, OW, x, z));
    }

    /** A random world like the legacy scenario's, players acting between nights. Returns the feud after it. */
    static Feud playRandom(long seed, int nights, java.util.function.Consumer<Feud> each) {
        Feud f = strategic(seed);
        f.maxPacks = 64;
        Random w = new Random(seed * 31);
        long now = 0;
        Family[] fams = Family.values();
        for (int i = 0; i < 80; i++) {
            Family fam = fams[w.nextInt(fams.length)];
            Brute b = f.rise(fam.defaultType, fam, OW, w.nextInt(5000) - 2500, w.nextInt(5000) - 2500, PLAYER,
                    w.nextBoolean() ? Memory.Kind.ROSE : Memory.Kind.SAW_KILLS, DeathCause.MELEE, null, now);
            if (w.nextInt(3) == 0) f.killedPlayer(b.id, PLAYER, DeathCause.MELEE, now);
        }
        for (int n = 1; n <= nights; n++) {
            now += Feud.DAY;
            f.night(now, at((n * 90) % 3000 - 1500, (n * 37) % 2400 - 1200), PLACES);
            if (n % 5 == 0) {
                for (Pack p : new ArrayList<>(f.packs.values())) if (w.nextInt(4) == 0) f.gruntKilled(p, now);
                for (Brute b : new ArrayList<>(f.brutes.values())) {
                    if (b.alive && w.nextInt(12) == 0) f.killedByPlayer(b.id, PLAYER, DeathCause.MELEE, w.nextInt(4) == 0, now);
                }
                if (w.nextInt(3) == 0) { // a new Brute rises from a fight
                    Family fam = fams[w.nextInt(fams.length)];
                    f.rise(fam.defaultType, fam, OW, w.nextInt(3000) - 1500, w.nextInt(3000) - 1500, PLAYER,
                            Memory.Kind.SAW_KILLS, null, null, now);
                }
            }
            f.drainNews();
            each.accept(f);
        }
        return f;
    }

    /** Welch's t-test, two-sided p-value for the difference of the means of {@code a} and {@code b}. */
    static double welchP(double[] a, double[] b) {
        double ma = mean(a), mb = mean(b), va = var(a, ma), vb = var(b, mb);
        double sa = va / a.length, sb = vb / b.length;
        if (sa + sb == 0) return ma == mb ? 1 : 0;
        double t = (ma - mb) / Math.sqrt(sa + sb);
        double df = (sa + sb) * (sa + sb) / (sa * sa / (a.length - 1) + sb * sb / (b.length - 1));
        return betaInc(df / 2, 0.5, df / (df + t * t)); // P(|T| > |t|)
    }

    static double mean(double[] x) {
        double s = 0;
        for (double v : x) s += v;
        return s / x.length;
    }

    static double var(double[] x, double m) {
        double s = 0;
        for (double v : x) s += (v - m) * (v - m);
        return s / (x.length - 1);
    }

    /** Regularized incomplete beta I_x(a, b) (Numerical Recipes, continued fraction). */
    static double betaInc(double a, double b, double x) {
        if (x <= 0) return 0;
        if (x >= 1) return 1;
        double bt = Math.exp(lgamma(a + b) - lgamma(a) - lgamma(b) + a * Math.log(x) + b * Math.log(1 - x));
        return x < (a + 1) / (a + b + 2) ? bt * cf(a, b, x) / a : 1 - bt * cf(b, a, 1 - x) / b;
    }

    private static double cf(double a, double b, double x) {
        double qab = a + b, qap = a + 1, qam = a - 1, c = 1, d = 1 - qab * x / qap;
        d = 1 / (Math.abs(d) < 1e-300 ? 1e-300 : d);
        double h = d;
        for (int m = 1; m <= 300; m++) {
            int m2 = 2 * m;
            double aa = m * (b - m) * x / ((qam + m2) * (a + m2));
            d = 1 + aa * d;
            d = 1 / (Math.abs(d) < 1e-300 ? 1e-300 : d);
            c = 1 + aa / c;
            if (Math.abs(c) < 1e-300) c = 1e-300;
            h *= d * c;
            aa = -(a + m) * (qab + m) * x / ((a + m2) * (qap + m2));
            d = 1 + aa * d;
            d = 1 / (Math.abs(d) < 1e-300 ? 1e-300 : d);
            c = 1 + aa / c;
            if (Math.abs(c) < 1e-300) c = 1e-300;
            double del = d * c;
            h *= del;
            if (Math.abs(del - 1) < 1e-12) break;
        }
        return h;
    }

    private static double lgamma(double x) {
        double[] c = {76.18009172947146, -86.50532032941677, 24.01409824083091, -1.231739572450155, 0.1208650973866179e-2, -0.5395239384953e-5};
        double y = x, tmp = x + 5.5;
        tmp -= (x + 0.5) * Math.log(tmp);
        double ser = 1.000000000190015;
        for (double v : c) ser += v / ++y;
        return -tmp + Math.log(2.5066282746310005 * ser / x);
    }
}
