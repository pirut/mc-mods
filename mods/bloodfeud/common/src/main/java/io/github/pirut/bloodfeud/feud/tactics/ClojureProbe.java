package io.github.pirut.bloodfeud.feud.tactics;

import clojure.java.api.Clojure;

/**
 * Feasibility test C0.1 (DECISIONS.md, D-29, D-30): starts the Clojure runtime nested in the mod, loads the
 * AOT-compiled {@code bloodfeud.tactics.probe} namespace and runs it.
 */
public final class ClojureProbe {
    private ClojureProbe() {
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
