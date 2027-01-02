package io.github.pirut.clamorworks.core;

import java.util.Locale;

/** What runs through pipes. These are not Minecraft fluids. */
public enum Fluid {
    WATER(0xFF4C86B8), STEAM(0xFFE6ECEA), CRUDE(0xFF33261F), VAPOR(0xFFC9A6FF), ACID(0xFFA9C23F),
    HEAVY(0xFF6B3F22), LIGHT(0xFFE0912F), GREASE(0xFFD8C98F),
    /** Steam hot enough for a turbine, and the water that one gives back. */
    DRY_STEAM(0xFFFFF3DC), HOT_WATER(0xFF7FB4CF),
    /** Out of the lakes of the Nether, and of the few deep down elsewhere. New ones go at the end: pipes keep them by number. */
    LAVA(0xFFE2501A);

    private final int color;

    Fluid(int color) {
        this.color = color;
    }

    /** Opaque ARGB. */
    public int color() {
        return color;
    }

    /** Lower-case name, for saves, textures and lang keys. */
    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** Null when unknown. */
    public static Fluid byId(String id) {
        for (Fluid f : values()) if (f.id().equals(id)) return f;
        return null;
    }
}
