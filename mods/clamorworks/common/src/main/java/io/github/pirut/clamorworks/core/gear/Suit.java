package io.github.pirut.clamorworks.core.gear;

/** A player's whole armour with its plugs: how many of each are on, and the charge and shield that they share. */
public final class Suit {
    private final int[] count = new int[Plug.values().length];
    /** Saved with the player. */
    public double charge, shield;
    /** Ticks until the shield grows again. */
    private int wait;
    /** A blow was just swallowed: others no stronger, this soon after, are part of it (as the game does for health). */
    private double lastBlow;
    private int grace;

    public void clear() {
        java.util.Arrays.fill(count, 0);
    }

    public void add(PlugGrid grid) {
        for (PlugGrid.Spot s : grid.spots()) if (s.on()) count[s.plug().ordinal()]++;
    }

    public int count(Plug p) {
        return count[p.ordinal()];
    }

    public boolean any() {
        for (int n : count) if (n > 0) return true;
        return false;
    }

    public double holds() {
        return count(Plug.CELL) * Plug.CELL_HOLDS + count(Plug.BIG_CELL) * Plug.BIG_CELL_HOLDS;
    }

    public double shieldHolds() {
        return count(Plug.SHIELD) * Plug.SHIELD_HOLDS;
    }

    /** Takes charge if there is enough of it. */
    public boolean spend(double n) {
        if (charge < n) return false;
        charge -= n;
        return true;
    }

    public void gain(double n) {
        charge = Math.max(0, Math.min(holds(), charge + n));
    }

    /** One tick of shield and charge. {@code sun} 0..1, {@code pole}: power is in reach. */
    public void tick(double sun, boolean pole) {
        gain(count(Plug.SUN) * Plug.SUN_MAKES * Math.max(0, Math.min(1, sun)) + (pole ? Plug.POLE_GIVES : 0));
        if (grace > 0) grace--;
        double most = shieldHolds();
        if (shield > most) shield = most;
        if (wait > 0) {
            wait--;
            return;
        }
        double want = Math.min(most - shield, count(Plug.SHIELD) * Plug.SHIELD_REGROWS);
        if (want <= 0) return;
        double can = Math.min(want, charge / Plug.SHIELD_COSTS);
        shield += can;
        charge -= can * Plug.SHIELD_COSTS;
    }

    /** A blow lands. Returns what gets through to the wearer. */
    public double take(double blow) {
        if (blow <= 0 || shieldHolds() <= 0) return blow;
        wait = Plug.SHIELD_WAITS;
        if (shield <= 0) return blow;
        double more = blow;
        if (grace > 0) {
            if (blow <= lastBlow) return 0;
            more = blow - lastBlow;
        }
        lastBlow = blow;
        grace = 10;
        double held = Math.min(shield, more);
        shield -= held;
        return more - held;
    }

    /** What is added to the pace: two runners count in full, more by half. */
    public double pace() {
        int n = count(Plug.RUNNER);
        return Plug.RUNNER_PACE * (Math.min(2, n) + 0.5 * Math.max(0, n - 2));
    }

    /** How loud the wearer's guns and engines are: 1 is plain. */
    public double loud() {
        return Math.pow(1 - Plug.HUSH_TAKES, Math.min(3, count(Plug.HUSH)));
    }
}
