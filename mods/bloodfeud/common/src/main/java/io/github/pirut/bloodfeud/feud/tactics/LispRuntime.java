package io.github.pirut.bloodfeud.feud.tactics;

import java.util.function.Supplier;

/**
 * Loads classes compiled from the mod's Kawa sources and runs calls into them (DECISIONS.md D-35). Kawa compiles
 * Scheme to ordinary classes, so there is no runtime to start the way Clojure had one (D-30); the thread's context class
 * loader is still set to the mod's around each call, for any of Kawa's run-time look-ups by name.
 */
public final class LispRuntime {
    private LispRuntime() {
    }

    /** A new instance of the compiled class {@code name}, as {@code type}. */
    public static <T> T make(String name, Class<T> type) {
        try {
            Class<?> c = Class.forName(name, true, LispRuntime.class.getClassLoader());
            return type.cast(c.getDeclaredConstructor().newInstance());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("the compiled Kawa class " + name + " isn't in the mod", e);
        }
    }

    /** Runs {@code call} with the mod's class loader as the thread's context loader. */
    public static <T> T call(Supplier<T> call) {
        Thread t = Thread.currentThread();
        ClassLoader before = t.getContextClassLoader();
        t.setContextClassLoader(LispRuntime.class.getClassLoader());
        try {
            return call.get();
        } finally {
            t.setContextClassLoader(before);
        }
    }
}
