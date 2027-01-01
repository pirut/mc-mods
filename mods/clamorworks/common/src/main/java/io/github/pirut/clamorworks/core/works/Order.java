package io.github.pirut.clamorworks.core.works;

import io.github.pirut.clamorworks.core.Research;
import io.github.pirut.clamorworks.core.Ways;
import io.github.pirut.clamorworks.core.plate.Plate;
import io.github.pirut.clamorworks.logistics.ArmKind;
import io.github.pirut.clamorworks.logistics.BeltTier;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/** What is to be made, and how the player wants it made: put it together, then give it to {@link Planner#plan}. Everything left alone is chosen well. */
public final class Order {
    /** Things and how many of each a minute. Full ids, "fluid:steam", or {@link Planner#POWER} (then: power a tick, as on the machines' own pages). */
    public final Map<String, Double> wants = new LinkedHashMap<>();

    /** What is known. Null: everything is, and nothing has a bonus. */
    public Research research;

    /** By a thing: the key ({@link Planner#key}) of the way it is to be made. */
    public final Map<String, String> ways = new HashMap<>();
    /** Things that are brought in from elsewhere, so nobody asks where they come from. */
    public final Set<String> given = new HashSet<>();

    /** By a thing: the full id of the machine that is to make it. Goes before {@link #machines}. */
    public final Map<String, String> machineFor = new HashMap<>();
    /** Full ids of machines to take wherever they can do the work: one fabricator, one drill, one furnace. Without any: the best that is researched. */
    public final Set<String> machines = new HashSet<>();

    /** By the full id of a machine: the plates in each of them. */
    public final Map<String, List<Plate>> plates = new HashMap<>();
    /** The plates of each tuning mast that every machine has in reach. */
    public final List<List<Plate>> masts = new ArrayList<>();

    /** Null: the best that is researched. */
    public BeltTier belt;
    public ArmKind arm;

    /** What burns in drills, boilers and furnaces, and for how many ticks. */
    public String fuel = "minecraft:coal";
    public int fuelTicks = 1600;

    /** Plan the power it takes along with it. What makes it is a way like any other: see {@link Planner#choices} for {@link Planner#POWER}. */
    public boolean power;
    /** Go out of the way to find a use for everything that comes along, even where that saves nothing. */
    public boolean useUp;

    /** The pace of echo chambers: 0.25 in silence, up to 4 where it is loud ({@link io.github.pirut.clamorworks.core.echo.Echo#pace}). */
    public double echo = 1;

    /** Ways only the game knows: its crafting table, its furnaces. Asked for once by each thing. Null for none. */
    public Function<String, List<Ways.Way>> more;

    public Order() {}

    public Order(String item, double perMinute) {
        wants.put(item, perMinute);
    }
}
