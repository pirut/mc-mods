package io.github.pirut.clamorworks.core.drone;

/**
 * What flying costs, in the power that machines run on. A drone pays for every block it flies, more with something in its crate, and a pad
 * puts back exactly what was spent. So things moved by drone cost about {@code 6} power a piece and block there and back; belts cost
 * nothing, and that is the point.
 *
 * <p>Research makes crates bigger. A bigger crate needs stronger rotors, so a full one costs more to fly: a piece never gets more than a
 * third cheaper, however big crates become. Batteries and pads grow with them, so a charge lasts as far and takes as long as before.
 */
public final class Cost {
    /** Pieces a crate holds before any research. */
    public static final int CRATE = 8;
    /** Power a block with nothing in the crate. */
    public static final double EMPTY = 18;
    /** Getting up and down takes as much as this many more blocks; less for a hop. */
    static final double CLIMB = 4;
    /** Builders are light on power: theirs is work you can't give to a belt. */
    public static final double BUILDER = 0.5;
    /** The small drones of an armour dock, against full-sized ones. Theirs comes from the cells in the armour. */
    public static final double SMALL = 0.1;
    /** Ticks from empty to full on a pad that gets all the power it asks for. */
    public static final int FILL_TICKS = 180;
    /** What a tower takes all the time, and what each drone at rest in it adds. */
    public static final double TOWER = 3, SIP = 0.1;
    /** Noise of a block flown: a tower whose pads are never empty is about as loud as an ore drill. */
    public static final double DIN = 0.13;
    /** How far a drone got on a full battery when that was still counted in blocks. */
    private static final double OLD_BATTERY = 320;

    /** Power a block for each piece carried, with crates that hold {@code crate}. */
    static double piece(int crate) {
        return 4 - 20.0 / Math.max(CRATE, crate);
    }

    /** Blocks a flight counts for. */
    public static double blocks(double way) {
        return way + Math.min(CLIMB, way);
    }

    /** One flight of a carrier. */
    public static double flight(double way, int pieces, int crate) {
        return blocks(way) * (EMPTY + piece(crate) * pieces);
    }

    public static double flight(DroneGrid.Kind kind, double way, int pieces, int crate) {
        return flight(way, pieces, crate) * (kind == DroneGrid.Kind.BUILDER ? BUILDER : 1);
    }

    /** What an armour's cells pay for a small drone that goes somewhere with a few pieces and comes back. */
    public static double small(double way, int pieces) {
        return (flight(way, pieces, CRATE) + flight(way, 0, CRATE)) * SMALL;
    }

    /** What a battery holds: 8,100 to begin with. */
    public static double battery(int crate) {
        return 675 * (Math.max(CRATE, crate) + 4);
    }

    /** What a pad draws: 45 to begin with. */
    public static double pad(int crate) {
        return battery(crate) / FILL_TICKS;
    }

    /** A charge from a world saved when it was still counted in blocks. */
    public static double fromBlocks(double blocks) {
        return Math.max(0, Math.min(1, blocks / OLD_BATTERY)) * battery(CRATE);
    }

    private Cost() {}
}
