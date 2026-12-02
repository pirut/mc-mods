package io.github.pirut.bloodfeud.feud;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;

/**
 * A fixed, seeded world played for a number of nights, reduced to a fingerprint of the engine's whole state. It only
 * uses what the original engine (0.1.0-beta.3) already had, so the same class compiled against the original engine
 * produced the reference values in {@link LegacyEquivalenceTest}.
 */
public final class LegacyScenario {
    private LegacyScenario() {
    }

    public static String fingerprintOf(Feud f) {
        return fingerprint(f);
    }

    static String fingerprint(Feud f) {
        StringBuilder sb = new StringBuilder();
        for (Brute b : f.brutes.values()) {
            sb.append(b.id).append(b.level).append(b.alive).append(b.finalDeath).append(b.pack)
                    .append(b.x).append(',').append(b.z).append(b.timesReturned).append(b.traits).append(b.scars)
                    .append(b.hunting).append(b.epithet).append(';');
        }
        for (Pack p : f.packs.values()) {
            sb.append(p.id).append(p.grunts).append(p.boss).append(p.liege).append(p.tier).append(p.ruined)
                    .append(p.homeX).append(',').append(p.homeZ).append(p.settling).append(p.chronicle.size()).append(';');
        }
        return Integer.toHexString(sb.toString().hashCode());
    }

    /** Builds the world for {@code seed}; {@code setup} may change the feud (turn the strategy on) before anything rises. */
    static Feud world(long seed, boolean camps, java.util.function.Consumer<Feud> setup) {
        Feud f = new Feud(new Random(seed));
        f.maxPacks = seed % 3 == 0 ? 24 : 64;
        f.campsEnabled = camps;
        setup.accept(f);
        return f;
    }

    /** Plays the scenario and returns one number for the whole run (every night's fingerprint and news count). */
    static int play(long seed, boolean camps, int nights, java.util.function.Consumer<Feud> setup) {
        String[] dims = {"minecraft:overworld", "minecraft:the_nether"};
        Family[] fams = Family.values();
        Feud f = world(seed, camps, setup);
        Random w = new Random(seed * 31);
        UUID player = new UUID(seed, 1);
        long now = 0;
        int n = 40 + (int) (seed % 13) * 12;
        for (int i = 0; i < n; i++) {
            Family fam = fams[w.nextInt(fams.length)];
            Brute b = f.rise("minecraft:zombie", fam, dims[w.nextInt(3) == 0 ? 1 : 0], w.nextInt(6000) - 3000,
                    w.nextInt(6000) - 3000, player, Memory.Kind.ROSE, DeathCause.MELEE, null, now);
            if (w.nextInt(3) == 0) f.killedPlayer(b.id, player, DeathCause.MELEE, now);
        }
        StringBuilder out = new StringBuilder();
        for (int night = 1; night <= nights; night++) {
            now += Feud.DAY;
            List<Feud.PlayerSpot> spots = List.of(new Feud.PlayerSpot(player, "minecraft:overworld",
                    (night * 90) % 2500 - 1200, (night * 37) % 2000 - 900));
            f.night(now, spots, (r, d, x, z) -> "Place" + (x & 3));
            if (night % 7 == 0) { // players act in between nights
                for (Pack p : new ArrayList<>(f.packs.values())) if (w.nextInt(4) == 0) f.gruntKilled(p, now);
                for (Brute b : new ArrayList<>(f.brutes.values())) {
                    if (b.alive && w.nextInt(9) == 0) f.killedByPlayer(b.id, player, DeathCause.MELEE, w.nextInt(4) == 0, now);
                }
            }
            int news = f.drainNews().size();
            out.append(fingerprint(f)).append('/').append(news).append(' ');
        }
        return out.toString().hashCode();
    }

    /** Prints the reference values: run against the original engine. */
    public static void main(String[] args) {
        StringBuilder sb = new StringBuilder();
        for (long seed = 1; seed <= 20; seed++) {
            sb.append(play(seed, seed % 2 == 0, 100, f -> {
            })).append(", ");
        }
        System.out.println(sb);
    }
}
