package io.github.pirut.clamorworks.core.heat;

/** The heat exchanger's numbers: water in, dry steam out, for heat. The hotter it is, the faster it goes; hot water from a turbine takes less heat than cold. */
public final class Exchange {
    /** Heat units to warm an exchanger by a degree, and the same for a heat pipe. */
    public static final double MASS = 400, PIPE_MASS = 120;
    /** Below LOW degrees there is no steam, at HIGH it runs at full pace. */
    public static final double LOW = 260, HIGH = 700;
    /** Heat for one unit of dry steam. */
    public static final double FROM_COLD = 45, FROM_HOT = 36;
    /** A turbine gives this much hot water back for each unit of dry steam. */
    public static final double BACK = 0.9;

    /** 0..1 of the full pace at this temperature. */
    public static double pace(double temp) {
        return Math.max(0, Math.min(1, (temp - LOW) / (HIGH - LOW)));
    }

    private Exchange() {}
}
