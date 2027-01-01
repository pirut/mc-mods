package io.github.pirut.clamorworks.core;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * The numbers of every machine in the "Machines" table of the spec (turrets, tanks, posts and belts are not here).
 *
 * <p>What {@link #speed()} means depends on the category:
 * <ul>
 * <li>DRILL: one item every {@link #DRILL_TICKS} / speed ticks
 * <li>SMELT, CRAFT, CHEM, REFINE, TUNE: a recipe takes ticks / speed
 * <li>ECHO: the same, times what the noise around it makes of it ({@link io.github.pirut.clamorworks.core.echo.Echo#pace})
 * <li>DEEP: a recipe takes ticks / speed, and only grease
 * <li>DYNAMO: its full output is what it makes in the loudest yard ({@link io.github.pirut.clamorworks.core.echo.Echo#hum})
 * <li>RESEARCH: a unit takes ticks / speed
 * <li>PUMP, SEEP: fluid units made per tick
 * <li>BOIL: water turned into the same amount of steam, units per tick
 * <li>ENGINE, TURBINE, LAVA: steam or lava used per tick at full output
 * <li>HUSH: noise swallowed per second, at most
 * <li>MOVE: fluid units moved per tick
 * <li>EXCHANGE: dry steam made per tick when hot enough
 * </ul>
 * Din is per tick of work.
 */
public enum MachineSpec {
    //               r  h  use make din   speed category           in out fuel   tank store
    BURNER_DRILL    (0, 2, 0,   0,  0.50, 0.50, Category.DRILL,    0, 1, true,  0,   0),
    BORE            (1, 3, 6,   0,  1.10, 1.60, Category.DRILL,    0, 1, false, 240, 0),
    ARC_KILN        (1, 2, 12,  0,  0.45, 2.50, Category.SMELT,    1, 1, false, 0,   0),
    STONE_FABRICATOR(1, 2, 5,   0,  0.30, 0.50, Category.CRAFT,    4, 1, false, 0,   0),
    IRON_FABRICATOR (1, 2, 10,  0,  0.55, 1.00, Category.CRAFT,    6, 1, false, 0,   0),
    DIAMOND_FABRICATOR(1, 2, 20,  0,  0.95, 2.00, Category.CRAFT,    6, 1, false, 0,   0),
    MIXER           (1, 3, 14,  0,  0.60, 1.00, Category.CHEM,     3, 2, false, 600, 0),
    STILL           (1, 4, 24,  0,  0.85, 1.00, Category.REFINE,   0, 1, false, 900, 0),
    INTAKE_PUMP     (0, 1, 0,   0,  0.05, 21.0, Category.PUMP,     0, 0, false, 200, 0),
    SEEP_JACK       (1, 3, 8,   0,  0.90, 1.50, Category.SEEP,     0, 0, false, 400, 0),
    BOILER          (1, 2, 0,   0,  0.40, 7.00, Category.BOIL,     0, 0, true,  500, 0),
    STEAM_ENGINE    (1, 2, 0,   60, 0.75, 5.00, Category.ENGINE,   0, 0, false, 300, 0),
    SUNPLATE        (1, 1, 0,   6,  0.00, 1.00, Category.SUN,      0, 0, false, 0,   0),
    FLYWHEEL        (1, 2, 0,   0,  0.15, 1.00, Category.FLYWHEEL, 0, 0, false, 0,   2000),
    RECKONER        (1, 2, 8,   0,  0.15, 1.00, Category.RESEARCH, 7, 0, false, 0,   0),
    GREAT_BELL      (2, 6, 200, 0,  4.00, 1.00, Category.BELL,     1, 0, false, 0,   0),
    TUNING_MAST     (1, 4, 18,  0,  0.35, 1.00, Category.MAST,     0, 0, false, 0,   0),
    PUMP            (0, 1, 3,   0,  0.10, 25.0, Category.MOVE,     0, 0, false, 100, 0),
    EMBER_REACTOR   (1, 3, 0,   0,  0.00, 1.00, Category.REACTOR,  2, 1, false, 0,   0),
    HEAT_EXCHANGER  (1, 2, 0,   0,  0.25, 12.0, Category.EXCHANGE, 0, 0, false, 600, 0),
    TURBINE         (1, 2, 0,   360, 2.00, 10.0, Category.TURBINE, 0, 0, false, 600, 0),
    LAVA_ENGINE     (1, 2, 0,   150, 3.20, 6.00, Category.LAVA,    0, 0, false, 300, 0),
    ECHO_CHAMBER    (1, 3, 16,  0,  0.30, 1.00, Category.ECHO,     3, 2, false, 600, 0),
    HUSH_POST       (0, 3, 40,  0,  0.00, 400,  Category.HUSH,     1, 0, false, 0,   0),
    DIN_DYNAMO      (1, 3, 0,   240, 0.00, 1.00, Category.DYNAMO,  0, 0, false, 0,   0),
    DEEP_DRILL      (2, 6, 220, 0,  3.40, 1.00, Category.DEEP,     0, 1, false, 400, 0),
    NETHERITE_FABRICATOR(1, 2, 40, 0, 1.50, 4.00, Category.CRAFT,  6, 1, false, 0,   0),
    TUNER           (1, 3, 60,  0,  0.80, 1.00, Category.TUNE,     3, 1, false, 0,   0);

    /** Ticks a drill of speed 1 needs for one item. */
    public static final int DRILL_TICKS = 70;
    /** bell_cast the great bell wants before it can ring. */
    public static final int BELL_CASTS = 60;

    private static final Map<String, MachineSpec> BY_ID = new HashMap<>();

    static {
        for (MachineSpec s : values()) BY_ID.put(s.id, s);
    }

    private final String id = name().toLowerCase(Locale.ROOT);
    private final int radius, height, inputs, outputs, tank;
    private final double powerUse, powerMake, din, speed, store;
    private final Category category;
    private final boolean fuel;

    MachineSpec(int radius, int height, double powerUse, double powerMake, double din, double speed, Category category,
                int inputs, int outputs, boolean fuel, int tank, double store) {
        this.radius = radius;
        this.height = height;
        this.powerUse = powerUse;
        this.powerMake = powerMake;
        this.din = din;
        this.speed = speed;
        this.category = category;
        this.inputs = inputs;
        this.outputs = outputs;
        this.fuel = fuel;
        this.tank = tank;
        this.store = store;
    }

    public String id() { return id; }
    /** 0 = 1x1, 1 = 3x3, 2 = 5x5. */
    public int radius() { return radius; }
    public int height() { return height; }
    /** Power used per tick of work. */
    public double powerUse() { return powerUse; }
    /** Power made per tick at full output. */
    public double powerMake() { return powerMake; }
    public double din() { return din; }
    public double speed() { return speed; }
    public Category category() { return category; }
    /** Item slots that take ingredients (fuel has its own slot). */
    public int inputs() { return inputs; }
    public int outputs() { return outputs; }
    /** Burns coal and the like. */
    public boolean fuel() { return fuel; }
    /** Room for each fluid the machine handles. */
    public int tank() { return tank; }
    /** Slots for tuning plates. */
    public int plates() {
        return switch (this) {
            case BURNER_DRILL, STONE_FABRICATOR, INTAKE_PUMP, PUMP -> 1;
            case ARC_KILN, IRON_FABRICATOR, SEEP_JACK, RECKONER, ECHO_CHAMBER -> 2;
            case BORE, MIXER, STILL, TUNING_MAST, DEEP_DRILL -> 3;
            case DIAMOND_FABRICATOR, NETHERITE_FABRICATOR -> 4;
            default -> 0;
        };
    }
    /** Power it can store (flywheel). */
    public double store() { return store; }

    /** Null when there is no such machine. */
    public static MachineSpec byId(String id) {
        return BY_ID.get(id);
    }
}
