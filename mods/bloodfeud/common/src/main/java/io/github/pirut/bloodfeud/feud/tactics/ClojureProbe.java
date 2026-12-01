package io.github.pirut.bloodfeud.feud.tactics;

import clojure.java.api.Clojure;

/**
 * Feasibility test C0.1 (DECISIONS.md, D-29, D-30): starts the Clojure runtime nested in the mod, loads the
 * AOT-compiled {@code bloodfeud.tactics.probe} namespace and runs it.
 */
public final class ClojureProbe {
    private ClojureProbe() {
    }

    /**
     * The real doctrine, from the jar: the symbolic commander gives the same plans and orders as the Java reference on a
     * small battle, and how long loading it took.
     */
    public static String doctrine() {
        long t0 = System.nanoTime();
        Commander symbolic = SymbolicCommander.load();
        long loaded = System.nanoTime();
        Commander reference = new DoctrineCommander();
        java.util.List<Field.Band> bands = new java.util.ArrayList<>();
        int id = 0;
        for (int b = 0; b < 6; b++) {
            java.util.List<Field.Unit> units = new java.util.ArrayList<>();
            for (int i = 0; i < 12; i++) {
                units.add(new Field.Unit(id++, Field.Role.values()[i % 4], b * 30 + i, b * -20 + i * 2, i % 5 == 0 ? 0.2 : 0.9));
            }
            bands.add(new Field.Band(b, b * 30, b * -20, b == 5 ? 0.2 : 0.8, units));
        }
        Field field = new Field(1, true, new Field.Enemy(40, 15, 0.9, Field.Weapon.BOW, true, false), bands);
        java.util.List<Field.BandPlan> plans = ClojureRuntime.call(() -> symbolic.plan(field, 7));
        boolean same = plans.equals(reference.plan(field, 7));
        int orders = 0;
        for (Field.BandPlan plan : reference.plan(field, 7)) {
            java.util.List<Field.Order> got = ClojureRuntime.call(() -> symbolic.lead(field, plan, 7));
            same &= got.equals(reference.lead(field, plan, 7));
            orders += got.size();
        }
        return String.format(java.util.Locale.ROOT, "doctrine same=%s plans=%d orders=%d loadMs=%.1f", same, plans.size(),
                orders, (loaded - t0) / 1e6);
    }

    /** What the probe says, how long starting Clojure and loading the namespace took, and whether it came from AOT. */
    public static String run() {
        long t0 = System.nanoTime();
        ClojureRuntime.start();
        long started = System.nanoTime();
        return ClojureRuntime.call(() -> {
            Clojure.var("clojure.core", "require").invoke(Clojure.read("bloodfeud.tactics.probe"));
            long loaded = System.nanoTime();
            String report = (String) Clojure.var("bloodfeud.tactics.probe", "report").invoke();
            long done = System.nanoTime();
            boolean aot = ClojureProbe.class.getClassLoader().getResource("bloodfeud/tactics/probe__init.class") != null;
            return report + String.format(java.util.Locale.ROOT, " aot=%s startMs=%.1f requireMs=%.1f callMs=%.3f", aot,
                    (started - t0) / 1e6, (loaded - started) / 1e6, (done - loaded) / 1e6);
        });
    }
}
