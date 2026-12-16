package io.github.pirut.bloodfeud.feud;

import io.github.pirut.bloodfeud.feud.strategy.Resource;

/**
 * Something a pack built on a chunk of its ground to work the land there (WORKSITES.md): a farm, a pen, a fishery or a
 * lumber camp. The engine keeps its accounts (how far it is built, what is left of it, what it holds waiting to be
 * carried home, a pen's herd); the game keeps where its blocks are ({@link #pos}, {@link #facing}, {@link #variant}).
 */
public final class Worksite {
    /** The kinds of worksite. Order is the save format and the order ties go by: append, never reorder. */
    public enum Kind {
        FARM(Resource.FOOD), PEN(Resource.FOOD), FISHERY(Resource.FOOD), LUMBER(Resource.WOOD),
        /** Craft halls (CRAFTS.md): built near the settlement, they work on what the pack has, not on the land. */
        GRANARY(Resource.FOOD), TANNERY(Resource.LEATHER), FORGE(Resource.ORE), TOWER(Resource.STONE);

        public static final int COUNT = values().length;
        /** What it gives first. */
        public final Resource gives;

        Kind(Resource gives) {
            this.gives = gives;
        }

        public String key() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }

        /** A craft hall rather than a worksite that works the land. */
        public boolean hall() {
            return ordinal() >= GRANARY.ordinal();
        }

        public static Kind byKey(String key) {
            for (Kind k : values()) if (k.key().equals(key)) return k;
            return null;
        }
    }

    /** A pen's herd at its fullest, and what it starts with when built. */
    public static final int HERD = 6, HERD_START = 2;
    /** No spot in the world yet. */
    public static final long NOWHERE = Long.MIN_VALUE;

    /** Unique in the world, never reused: the game knows a worksite by it, whichever pack holds it. */
    public final long id;
    public final Kind kind;
    /** The chunk it stands on ({@code Territory.key}). */
    public final long cell;
    /** How far it is built, 0 to 1: it gives only when whole. */
    public double built;
    /** What is left of it, 0 to 1: it gives in proportion, and nothing below a half. */
    public double condition = 1;
    /** What it gave that nobody has carried home yet, by resource. */
    public final double[] stock = new double[Resource.COUNT];
    /** A pen's animals. */
    public int herd;
    /** Where the game put it (a block position, packed), or {@link #NOWHERE}; the way it faces (0 to 3). */
    public long pos = NOWHERE;
    public int facing;
    /** What the game chose to grow or keep there (a crop, an animal, a wood), or "". */
    public String variant = "";

    public Worksite(long id, Kind kind, long cell) {
        this.id = id;
        this.kind = kind;
        this.cell = cell;
    }

    public boolean whole() {
        return built >= 1 - 1e-9;
    }

    public double stocked() {
        double v = 0;
        for (double s : stock) v += s;
        return v;
    }
}
