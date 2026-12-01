package io.github.pirut.bloodfeud.feud.tactics;

/**
 * The symbolic war room, written in Kawa (a Scheme on the JVM, MIT licence; DECISIONS.md D-35): the class
 * {@value #CLASS}, compiled ahead of time from {@code common/src/main/kawa/bloodfeud/tactics/doctrine.scm} by
 * {@code kawa.gradle}. Loaded by name, so the Java sources compile before the Kawa ones that implement their interface.
 */
public final class SymbolicCommander {
    public static final String CLASS = "bloodfeud.tactics.KawaDoctrine";
    private static volatile Commander instance;

    private SymbolicCommander() {
    }

    public static Commander load() {
        Commander c = instance;
        if (c != null) return c;
        synchronized (SymbolicCommander.class) {
            if (instance == null) instance = LispRuntime.call(() -> LispRuntime.make(CLASS, Commander.class));
            return instance;
        }
    }
}
