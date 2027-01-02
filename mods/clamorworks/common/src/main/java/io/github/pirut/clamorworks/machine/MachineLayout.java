package io.github.pirut.clamorworks.machine;

import io.github.pirut.clamorworks.core.MachineSpec;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.Nullable;

/**
 * Where things are on each machine's screen, in pixels from the panel's corner (tools/mock/SCREENS.md). The menu puts its
 * slots here and the screen draws round them, so both read the same numbers. Positions are {x, y}; null = not there.
 */
public final class MachineLayout {
    public static final int WIDTH = 176;
    /** Recipes are 9 across, 3 rows at a time, from here. */
    public static final int PICK_X = 8, PICK_Y = 22, PICK_COLUMNS = 9, PICK_ROWS = 3;
    /** A narrow panel to the right of the main one, for what not every machine has: tuning plates, and the line with its condition. */
    public static final int SIDE_X = 178, SIDE_Y = 18, SIDE_W = 66, PLATE_COLUMNS = 3;
    private static final Map<MachineSpec, MachineLayout> ALL = new EnumMap<>(MachineSpec.class);

    /** What a name-value-bar block shows. TANK_n is the machine's n-th tank. */
    public enum Show { POWER, FUEL, ORE, TANK_0, TANK_1, TANK_2, LOAD, MADE, SUN, STORED, CASTS }

    public record Block(Show show, int x, int y, int w) {}

    /** The progress rule: from x0 to x1 at y. */
    public record Line(int x0, int x1, int y) {}

    public final int height;
    /** Whether recipes are picked from a tray at the top. */
    public final boolean picker;
    public final int statusY;
    public int[][] inputs = {}, outputs = {};
    @Nullable
    public int[] fuel;
    /** The first output sits in a wide outline by itself. */
    public boolean result;
    @Nullable
    public Line line;
    public List<Block> blocks = List.of();
    /** Tuning plates in the panel itself; null = in the side panel. */
    @Nullable
    public int[][] plates;

    private MachineLayout(int height, boolean picker, int statusY) {
        this.height = height;
        this.picker = picker;
        this.statusY = statusY;
    }

    public static MachineLayout of(MachineSpec spec) {
        return ALL.computeIfAbsent(spec, MachineLayout::make);
    }

    /** Where the i-th tuning plate goes, in the side panel. */
    public static int[] plate(int i) {
        return at(SIDE_X + 7 + 18 * (i % PLATE_COLUMNS), SIDE_Y + 7 + 18 * (i / PLATE_COLUMNS));
    }

    /** Where the i-th tuning plate of this machine goes. */
    public int[] plateAt(int i) {
        return plates == null ? plate(i) : plates[i];
    }

    /** The player's own slots start here; the hotbar is 58 further down. */
    public int inventoryY() {
        return height - 82;
    }

    private static MachineLayout make(MachineSpec spec) {
        boolean tray = switch (spec.category()) {
            case CRAFT, CHEM, ECHO, DEEP, TUNE -> true;
            default -> false;
        };
        MachineLayout l = switch (spec.category()) {
            case CRAFT, CHEM, DEEP, TUNE -> new MachineLayout(222, true, 127);
            // A line more, for how loud it is
            case ECHO -> new MachineLayout(238, true, 143);
            case REFINE, REACTOR -> new MachineLayout(200, false, 101);
            default -> new MachineLayout(166, false, 67);
        };
        Block power = new Block(Show.POWER, 138, tray ? 88 : 28, 31);
        switch (spec.category()) {
            case CRAFT, TUNE -> {
                l.inputs = new int[spec.inputs()][];
                for (int i = 0; i < l.inputs.length; i++) l.inputs[i] = at(8 + 18 * (i % 3), 86 + 18 * (i / 3));
                l.line = new Line(62, 99, 103);
                l.result(104, 95);
                l.blocks = List.of(power);
            }
            case CHEM, ECHO -> {
                l.inputs = new int[][] {{8, 86}, {26, 86}, {44, 86}};
                l.line = new Line(62, 99, 95);
                l.outputs = new int[][] {{104, 86}, {104, 104}};
                // Its fluids change with the recipe: the screen draws those
                l.blocks = List.of(power);
            }
            case DEEP -> {
                l.line = new Line(8, 99, 95);
                l.outputs = new int[][] {{104, 86}};
                l.blocks = List.of(power);
            }
            case REFINE -> {
                l.line = new Line(86, 99, 42);
                l.result(104, 34);
                l.blocks = List.of(new Block(Show.TANK_0, 8, 28, 34), new Block(Show.TANK_1, 48, 28, 34), new Block(Show.POWER, 8, 62, 34),
                        new Block(Show.TANK_2, 99, 62, 70));
            }
            case DRILL -> {
                l.result(104, 34);
                if (spec.fuel()) {
                    l.fuel = at(8, 34);
                    l.line = new Line(68, 99, 42);
                    l.blocks = List.of(new Block(Show.FUEL, 32, 28, 30), new Block(Show.ORE, 132, 28, 37));
                } else {
                    l.line = new Line(60, 99, 42);
                    l.blocks = List.of(new Block(Show.ORE, 8, 28, 46), power);
                }
            }
            case SMELT -> {
                l.inputs = new int[][] {{8, 34}};
                l.result(104, 34);
                l.line = new Line(30, 99, 42);
                l.blocks = List.of(power);
            }
            case BOIL -> {
                l.fuel = at(8, 34);
                l.blocks = List.of(new Block(Show.FUEL, 32, 28, 30), new Block(Show.TANK_0, 72, 28, 42), new Block(Show.TANK_1, 124, 28, 45));
            }
            case ENGINE, LAVA -> l.blocks = List.of(new Block(Show.TANK_0, 8, 28, 48), new Block(Show.LOAD, 66, 28, 48), new Block(Show.MADE, 124, 28, 45));
            case PUMP -> l.blocks = List.of(new Block(Show.TANK_0, 8, 28, 161));
            case SEEP -> l.blocks = List.of(new Block(Show.TANK_0, 8, 28, 118), power);
            case SUN -> l.blocks = List.of(new Block(Show.SUN, 8, 28, 161));
            case FLYWHEEL -> l.blocks = List.of(new Block(Show.STORED, 8, 28, 161));
            case RESEARCH -> {
                l.inputs = new int[7][];
                for (int i = 0; i < 7; i++) l.inputs[i] = at(8 + 18 * i, 34);
                l.blocks = List.of(power);
            }
            // What else is on the screens of these four is in client/heat
            case MAST -> {
                l.plates = new int[][] {{8, 34}, {26, 34}, {44, 34}};
                l.blocks = List.of(power);
            }
            case MOVE -> l.blocks = List.of(power);
            case REACTOR -> {
                // Cells, then the frame that mends it
                l.inputs = new int[][] {{74, 28}, {152, 28}};
                l.result(127, 28);
            }
            case EXCHANGE -> {
            }
            case TURBINE -> l.blocks = List.of(new Block(Show.TANK_0, 8, 28, 52), new Block(Show.TANK_1, 66, 28, 50), new Block(Show.MADE, 124, 28, 45));
            case DYNAMO -> l.blocks = List.of(new Block(Show.MADE, 124, 28, 45));
            // What else is there is in client/heat
            case HUSH -> {
                l.inputs = new int[][] {{8, 34}};
                l.blocks = List.of(power);
            }
            case BELL -> {
                l.inputs = new int[][] {{8, 34}};
                l.blocks = List.of(new Block(Show.CASTS, 32, 28, 82), power);
            }
            case NONE -> {
            }
            default -> {
                // Until somebody lays it out: all its slots in a row, so that it opens
                l.inputs = new int[spec.inputs()][];
                for (int i = 0; i < l.inputs.length; i++) l.inputs[i] = at(8 + 18 * i, 34);
                l.outputs = new int[spec.outputs()][];
                for (int i = 0; i < l.outputs.length; i++) l.outputs[i] = at(104 + 18 * i, 34);
                if (spec.fuel()) l.fuel = at(80, 34);
                if (spec.powerUse() > 0) l.blocks = List.of(power);
            }
        }
        return l;
    }

    private void result(int x, int y) {
        outputs = new int[][] {{x, y}};
        result = true;
    }

    private static int[] at(int x, int y) {
        return new int[] {x, y};
    }
}
