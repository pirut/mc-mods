package io.github.pirut.bloodfeud.feud.strategy;

/**
 * What one pack feels about another pack or about a player: its own view, which the other need not share. Pack-pack
 * and pack-player feelings use this same class and the same fields (blueprint INV-7).
 *
 * <p>Bounds: {@link #grudge} in [0, {@link #MAX_GRUDGE}], {@link #trust} and {@link #fear} in [0, 1]. Every change
 * goes through {@link #apply(Event)} (a documented delta, then the bounds) or {@link #decay(double)}.
 */
public final class Tie {
    /** Grudge can stack past one, so revenge outweighs a single good night; it never runs away. */
    public static final double MAX_GRUDGE = 2;

    /** Wants revenge, 0 to {@link #MAX_GRUDGE}. */
    public double grudge;
    /** Believes it can count on them, 0 to 1. */
    public double trust;
    /** Dreads them, 0 to 1. */
    public double fear;
    /** No raids between the two before this night (a pact). */
    public long pactUntil = Long.MIN_VALUE;
    /** The last night the two dealt with each other (raided, swore a pact), or {@link Long#MIN_VALUE} if never. */
    public long lastNight = Long.MIN_VALUE;
    /** The last night the other side broke a pact with this one (raided it while sworn to peace), or never. */
    public long betrayedNight = Long.MIN_VALUE;

    /**
     * Everything that moves a feeling, with its delta. Additions apply first, then the factors, then the bounds; the
     * table here is the contract {@code RelationBoundsTest} checks.
     *
     * <pre>
     * event               grudge        trust        fear
     * BEATEN_BY           +0.5                       +0.3      it raided us and won
     * BEAT                                           x0.7      we raided it and won
     * REPELLED_BY         +0.2                       +0.3      we raided it and lost
     * REPELLED            x0.7                                 it raided us and lost
     * PACT_SWORN          x0.5          +0.3                   we swore to leave each other be
     * SPLIT_FROM          +0.6                                 a Brute walked out of it to found us
     * BETRAYED            +1.0          x0                     it raided us while sworn to peace
     * TRADED              x0.9          +0.1                   a fair trade between us
     * TRIBUTE_PAID                      +0.02                  (to our King) we paid what we owe
     * TRIBUTE_MISSED      +0.1                                 (to our King) we couldn't pay
     * MEMBER_KILLED       +0.4                       +0.15     (player) killed one of our Brutes
     * BOSS_KILLED         +0.8                       +0.3      (player) killed our Boss
     * MASSACRE_WITNESSED  +0.3                                 (player) killed our kind in front of us
     * WRECKED_CAMP        +0.5                                 (player) killed our builders
     * KILLED_THEM         x0.8                       x0.5      we killed the player
     * THEY_FLED                                      x0.8      the player ran from us
     * LOST_GROUND         +0.25                      +0.05     it took some of our ground (TERRITORY.md)
 * ROBBED              +0.15                                (player) robbed one of our worksites (WORKSITES.md)
 * WRECKED_WORKS       +0.4                                 (player) broke one of our worksites
     * </pre>
     */
    public enum Event {
        BEATEN_BY(0.5, 0, 0.3, 1, 1, 1),
        BEAT(0, 0, 0, 1, 1, 0.7),
        REPELLED_BY(0.2, 0, 0.3, 1, 1, 1),
        REPELLED(0, 0, 0, 0.7, 1, 1),
        PACT_SWORN(0, 0.3, 0, 0.5, 1, 1),
        SPLIT_FROM(0.6, 0, 0, 1, 1, 1),
        BETRAYED(1.0, 0, 0, 1, 0, 1),
        TRADED(0, 0.1, 0, 0.9, 1, 1),
        TRIBUTE_PAID(0, 0.02, 0, 1, 1, 1),
        TRIBUTE_MISSED(0.1, 0, 0, 1, 1, 1),
        MEMBER_KILLED(0.4, 0, 0.15, 1, 1, 1),
        BOSS_KILLED(0.8, 0, 0.3, 1, 1, 1),
        MASSACRE_WITNESSED(0.3, 0, 0, 1, 1, 1),
        WRECKED_CAMP(0.5, 0, 0, 1, 1, 1),
        KILLED_THEM(0, 0, 0, 0.8, 1, 0.5),
        THEY_FLED(0, 0, 0, 1, 1, 0.8),
        /** It took some of our ground (TERRITORY.md). */
        LOST_GROUND(0.25, 0, 0.05, 1, 1, 1),
        /** (player) robbed one of our worksites (WORKSITES.md). */
        ROBBED(0.15, 0, 0, 1, 1, 1),
        /** (player) broke one of our worksites. */
        WRECKED_WORKS(0.4, 0, 0, 1, 1, 1);

        public final double grudgeAdd, trustAdd, fearAdd, grudgeTimes, trustTimes, fearTimes;

        Event(double grudgeAdd, double trustAdd, double fearAdd, double grudgeTimes, double trustTimes, double fearTimes) {
            this.grudgeAdd = grudgeAdd;
            this.trustAdd = trustAdd;
            this.fearAdd = fearAdd;
            this.grudgeTimes = grudgeTimes;
            this.trustTimes = trustTimes;
            this.fearTimes = fearTimes;
        }
    }

    public Tie copy() {
        Tie t = new Tie();
        t.grudge = grudge;
        t.trust = trust;
        t.fear = fear;
        t.pactUntil = pactUntil;
        t.lastNight = lastNight;
        t.betrayedNight = betrayedNight;
        return t;
    }

    public boolean pact(long night) {
        return pactUntil >= night;
    }

    /** Applies one event's documented delta, then the bounds. */
    public Tie apply(Event e) {
        grudge = (grudge + e.grudgeAdd) * e.grudgeTimes;
        trust = (trust + e.trustAdd) * e.trustTimes;
        fear = (fear + e.fearAdd) * e.fearTimes;
        clamp();
        return this;
    }

    /** Memory fades a little each night: every feeling shrinks by the same share, never below zero. */
    public void decay(double rate) {
        double keep = Math.max(0, Math.min(1, 1 - rate));
        grudge *= keep;
        trust *= keep;
        fear *= keep;
        clamp();
    }

    public void clamp() {
        grudge = bound(grudge, MAX_GRUDGE);
        trust = bound(trust, 1);
        fear = bound(fear, 1);
    }

    private static double bound(double v, double max) {
        return Double.isNaN(v) ? 0 : Math.max(0, Math.min(max, v));
    }

    /** Whether the other side broke a pact with this one within the last {@code nights} nights. */
    public boolean betrayedSince(long night, int nights) {
        return betrayedNight != Long.MIN_VALUE && night - betrayedNight <= nights;
    }

    public boolean faded() {
        return grudge < 0.01 && trust < 0.01 && fear < 0.01 && betrayedNight == Long.MIN_VALUE;
    }

    /** One word for the Ledger: what this feeling amounts to, given the night. */
    public String state(long night) {
        if (pact(night)) return "pact";
        if (grudge >= 0.6) return "hostile";
        if (fear >= 0.5) return "wary";
        if (trust >= 0.4) return "friendly";
        return "neutral";
    }
}
