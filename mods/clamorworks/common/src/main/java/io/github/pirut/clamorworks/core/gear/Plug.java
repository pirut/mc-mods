package io.github.pirut.clamorworks.core.gear;

/**
 * What can be plugged into armour: how many cells of the grid it takes, and what it does. Charge is the armour's own small store, filled by
 * sun plates and by standing near a power pole.
 */
public enum Plug {
    //        wide high  charge it holds / makes / uses
    CELL      ("plug_cell", 1, 1),
    BIG_CELL  ("plug_big_cell", 2, 2),
    SUN       ("plug_sun", 1, 1),
    SHIELD    ("plug_shield", 2, 2),
    RUNNER    ("plug_runner", 2, 1),
    SPRING    ("plug_spring", 2, 1),
    NIGHT     ("plug_night", 2, 1),
    ZAPPER    ("plug_zapper", 2, 2),
    PULSE     ("plug_pulse", 2, 2),
    DOCK      ("plug_dock", 2, 2),
    HUSH      ("plug_hush", 2, 1),
    ECHO      ("plug_echo", 2, 1),
    CINDER    ("plug_cinder", 2, 2);

    /** Charge in one cell and one big cell. */
    public static final double CELL_HOLDS = 160, BIG_CELL_HOLDS = 1000;
    /** Charge a sun plate makes in a tick of full daylight, and the whole suit takes in near a power pole. */
    public static final double SUN_MAKES = 0.07, POLE_GIVES = 2.5;
    /** Damage one shield plug takes, what it wins back in a tick, and the charge a point of that costs. */
    public static final double SHIELD_HOLDS = 12, SHIELD_REGROWS = 0.05, SHIELD_COSTS = 5;
    /** Ticks without a blow before shields grow back. */
    public static final int SHIELD_WAITS = 80;
    /** Pace added by one runner; the second adds as much, any more half. */
    public static final double RUNNER_PACE = 0.2, RUNNER_COSTS = 0.14;
    public static final double SPRING_JUMP = 0.16, SPRING_STEP = 0.5, SPRING_COSTS = 5;
    public static final double NIGHT_COSTS = 0.05;
    /** The zapper: damage, creatures at a time per plug, blocks, ticks between, charge per creature. */
    public static final double ZAP_DAMAGE = 6, ZAP_REACH = 5, ZAP_COSTS = 9;
    public static final int ZAP_AT_ONCE = 3, ZAP_EVERY = 10;
    public static final double PULSE_REACH = 8, PULSE_COSTS = 35;
    public static final int PULSE_EVERY = 60, PULSE_LASTS = 80;
    /** Drones one dock looks after, and what it takes off the noise of its wearer's guns and engines. */
    public static final int DOCK_HOLDS = 4;
    public static final double HUSH_TAKES = 0.45;
    /** What one look through rock takes; and what a tick on lava or in fire does: a big cell lasts for a minute and a half of it. */
    public static final double ECHO_COSTS = 40, CINDER_COSTS = 0.55;

    /** Item id. */
    public final String id;
    public final int w, h;

    Plug(String id, int w, int h) {
        this.id = id;
        this.w = w;
        this.h = h;
    }

    /** Whether it can be switched off on the armour's screen. Cells and sun plates always work. */
    public boolean hasSwitch() {
        return this != CELL && this != BIG_CELL && this != SUN;
    }

    public static Plug byId(String id) {
        for (Plug p : values()) if (p.id.equals(id)) return p;
        return null;
    }
}
