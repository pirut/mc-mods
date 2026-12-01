package io.github.pirut.bloodfeud.feud.tactics;

import clojure.java.api.Clojure;
import clojure.lang.IFn;

/**
 * Loads the symbolic war room, the Clojure namespace {@code bloodfeud.tactics.doctrine}, and hands out its
 * {@link Commander}. The namespace is required once (the first call pays for starting Clojure and loading the
 * namespace) and the commander it makes is cached; it is stateless, so one instance serves every thread.
 *
 * <p>Clojure is started and called through {@link ClojureRuntime}, which picks the class loaders that work under the
 * mod loaders (Clojure's own to start the runtime, the mod's to load the namespace).
 */
public final class SymbolicCommander {
    private static final String NS = "bloodfeud.tactics.doctrine";
    private static volatile Commander instance;

    private SymbolicCommander() {
    }

    public static Commander load() {
        Commander c = instance;
        if (c != null) return c;
        synchronized (SymbolicCommander.class) {
            if (instance == null) {
                instance = ClojureRuntime.call(() -> {
                    IFn require = Clojure.var("clojure.core", "require");
                    require.invoke(Clojure.read(NS));
                    return (Commander) Clojure.var(NS, "commander").invoke();
                });
            }
            return instance;
        }
    }
}
