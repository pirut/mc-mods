package io.github.pirut.bloodfeud.feud.strategy;

/**
 * What a pack's ground gives it and what it keeps in store. Food feeds grunts and Brutes; water keeps food coming
 * (short of it, a pack gets half its food); stone and ore raise settlements and arm new Brutes; rare ore makes a Boss
 * stronger; wood raises settlements and worksites (WORKSITES.md); leather and wool,
 * from pens, become grunts' armour (CRAFTS.md). Index order is the save format: append, never
 * reorder.
 */
public enum Resource {
    FOOD("food"), WATER("water"), STONE("stone"), ORE("ore"), RARE_ORE("rare ore"), WOOD("wood"), LEATHER("leather"), WOOL("wool");

    public static final int COUNT = values().length;
    public final String title;

    Resource(String title) {
        this.title = title;
    }

    public String key() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }

    public static Resource byKey(String key) {
        for (Resource r : values()) if (r.key().equals(key)) return r;
        return null;
    }
}
