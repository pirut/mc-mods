package io.github.pirut.bloodfeud.feud.tactics;

import java.util.function.Supplier;

/**
 * Starts the Clojure runtime nested in the mod, and runs calls into Clojure with the class loader they need
 * (DECISIONS.md, D-30). Measured on a real NeoForge server: the mod's class loader can't see the resources of the
 * Clojure jar, which sits in another module layer, so starting Clojure with it fails ({@code clojure/version.properties}
 * isn't found). Clojure is therefore started with its own class loader, and the mod's namespaces are then loaded with
 * the mod's, which sees both the mod's classes and Clojure's. On Fabric both are one class loader, and this changes
 * nothing.
 */
public final class ClojureRuntime {
    private static volatile boolean started;
    private static volatile long startNanos;

    private ClojureRuntime() {
    }

    /** Starts the runtime (about half a second, once per JVM: call it off the server thread). */
    public static void start() {
        if (started) return;
        synchronized (ClojureRuntime.class) {
            if (started) return;
            long t0 = System.nanoTime();
            ClassLoader clojure = clojure.lang.RT.class.getClassLoader();
            Thread t = Thread.currentThread();
            ClassLoader before = t.getContextClassLoader();
            t.setContextClassLoader(clojure);
            try {
                Class.forName("clojure.java.api.Clojure", true, clojure);
            } catch (ClassNotFoundException e) {
                throw new IllegalStateException("the Clojure runtime isn't in the mod", e);
            } finally {
                t.setContextClassLoader(before);
            }
            startNanos = System.nanoTime() - t0;
            started = true;
        }
    }

    /** How long {@link #start} took, in nanoseconds (0 until it has run). */
    public static long startNanos() {
        return startNanos;
    }

    /** Runs {@code call} (which calls into Clojure) with the mod's class loader as the thread's context loader. */
    public static <T> T call(Supplier<T> call) {
        start();
        Thread t = Thread.currentThread();
        ClassLoader before = t.getContextClassLoader();
        t.setContextClassLoader(ClojureRuntime.class.getClassLoader());
        try {
            return call.get();
        } finally {
            t.setContextClassLoader(before);
        }
    }
}
