package io.github.pirut.clamorworks.core.logic;

/**
 * What a sensor looks for in the block it is on.
 *
 * @param as say everything together as this one signal; null = each thing as itself
 */
public record Sense(Mode mode, String as) {
    public enum Mode {
        /** All it has to tell: items, fluids, power. */
        ALL,
        /** How full it is, 0 to 100. */
        FULL,
        /** The strength of the redstone it gives, 0 to 15: of a wire, or what a comparator would read. */
        REDSTONE,
        /** Belts: each item once, in the tick it comes by. */
        PASSING
    }

    public static final Sense NEW = new Sense(Mode.ALL, null);

    public String text() {
        return mode.name() + "\t" + (as == null ? "" : as);
    }

    /** Null if it is no good. */
    public static Sense parse(String s) {
        String[] p = s == null ? new String[0] : s.split("\t", -1);
        if (p.length != 2 || !p[1].isEmpty() && !Sig.valid(p[1])) return null;
        for (Mode m : Mode.values()) if (m.name().equals(p[0])) return new Sense(m, p[1].isEmpty() ? null : p[1]);
        return null;
    }
}
