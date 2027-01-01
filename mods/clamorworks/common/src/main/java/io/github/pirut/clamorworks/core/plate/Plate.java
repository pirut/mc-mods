package io.github.pirut.clamorworks.core.plate;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A tuning plate: what it does to the machine it sits in. All numbers are added up over a machine's plates ({@link Tuning}) and mean
 * "this much more", as fractions; below zero is less. Every kind gives one thing and takes another.
 */
public enum Plate {
    //                     speed  power  extra noise
    STONE_SWIFT     (Mark.SWIFT,   0,  0.15,  0.25, 0,     0.10),
    STONE_THRIFTY   (Mark.THRIFTY, 0, -0.03, -0.17, 0,     0),
    STONE_PLENTY    (Mark.PLENTY,  0, -0.08,  0.18, 0.03,  0.04),
    STONE_QUIET     (Mark.QUIET,   0, -0.02,  0.04, 0,    -0.18),
    IRON_SWIFT      (Mark.SWIFT,   1,  0.35,  0.55, 0,     0.22),
    IRON_THRIFTY    (Mark.THRIFTY, 1, -0.05, -0.30, 0,     0),
    IRON_PLENTY     (Mark.PLENTY,  1, -0.14,  0.42, 0.07,  0.08),
    IRON_QUIET      (Mark.QUIET,   1, -0.04,  0.07, 0,    -0.36),
    DIAMOND_SWIFT   (Mark.SWIFT,   2,  0.70,  1.05, 0,     0.40),
    DIAMOND_THRIFTY (Mark.THRIFTY, 2, -0.08, -0.46, 0,     0),
    DIAMOND_PLENTY  (Mark.PLENTY,  2, -0.20,  0.85, 0.12,  0.12),
    DIAMOND_QUIET   (Mark.QUIET,   2, -0.06,  0.10, 0,    -0.58);

    /** What it is for. */
    public enum Mark { SWIFT, THRIFTY, PLENTY, QUIET }

    /** Tiers by number, as their items are called. */
    public static final List<String> TIERS = List.of("stone", "iron", "diamond");

    private static final Map<String, Plate> BY_ID = new HashMap<>();

    static {
        for (Plate p : values()) BY_ID.put(p.id, p);
    }

    public final Mark mark;
    /** 0 stone, 1 iron, 2 diamond. */
    public final int tier;
    public final double speed, power, extra, noise;
    private final String id;

    Plate(Mark mark, int tier, double speed, double power, double extra, double noise) {
        this.mark = mark;
        this.tier = tier;
        this.speed = speed;
        this.power = power;
        this.extra = extra;
        this.noise = noise;
        // TIERS isn't there yet while the constants are made
        id = name().substring(0, name().indexOf('_')).toLowerCase(Locale.ROOT) + "_" + mark.name().toLowerCase(Locale.ROOT) + "_plate";
    }

    /** The item's bare name: "iron_swift_plate". */
    public String id() {
        return id;
    }

    /** Null when that is no plate. */
    public static Plate byId(String id) {
        return BY_ID.get(id);
    }

    /** In the order of the creative tab: tier by tier. */
    public static List<String> ids() {
        List<String> out = new ArrayList<>();
        for (Plate p : values()) out.add(p.id);
        return out;
    }
}
