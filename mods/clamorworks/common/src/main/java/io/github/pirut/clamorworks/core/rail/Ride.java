package io.github.pirut.clamorworks.core.rail;

import io.github.pirut.clamorworks.core.rail.RailGraph.Cell;
import java.util.function.Consumer;

/**
 * A train with somebody on board never runs into land that isn't there: it slows down until it is. So whatever it may have to wait for has to be asked for
 * as long as it does wait, standing still as well as under way.
 */
public final class Ride {
    public interface Land {
        /** Whether the land a rail lies on is there, and creatures move on it. Asked for many rails in a row. */
        boolean there(Cell c);

        /** Has it loaded for some seconds. */
        void ask(Cell c);
    }

    /** Before every tick of a train that is ridden. */
    public static void hold(RailNet net, Train t, Land land) {
        int[] n = {0, -1};
        net.ahead(t, (int) net.stopping(t) + 8, c -> {
            if (n[1] < 0 && !land.there(c)) n[1] = n[0];
            n[0]++;
        });
        // No rail is shorter than that; and some more, for the car behind the front
        if (n[1] >= 0) net.stopWithin(t, n[1] * 0.78 - 3);
    }

    /**
     * Every half second for a train that is ridden.
     *
     * @param all ask for the whole way, not only from a portal on: what lies before that the rider's own presence loads in the end, what is behind it
     *            nobody else does
     */
    public static void ask(RailNet net, Train t, Land land, boolean all) {
        way(net, t, 4, all, land::ask);
    }

    /** One rail in each piece of land on a train's way, from its tail on: for as far as it gets in some seconds and for longer than it takes to stop. */
    public static void way(RailNet net, Train t, double seconds, boolean all, Consumer<Cell> to) {
        Cell[] last = {null};
        boolean[] beyond = {false};
        int far = Math.max((int) net.stopping(t) + 16, 24 + (int) (t.speed() * 20 * seconds));
        Consumer<Cell> look = c -> {
            beyond[0] |= c.mouth >= 0;
            Cell o = last[0];
            if (!all && !beyond[0] || o != null && o.w == c.w && o.x >> 4 == c.x >> 4 && o.y >> 4 == c.y >> 4 && o.z >> 4 == c.z >> 4) return;
            last[0] = c;
            to.accept(c);
        };
        // The front may be through a portal long before who rides in the last car
        for (long i = t.firstStep(); i < t.noseStep(); i++) look.accept(t.stepCell(i));
        net.ahead(t, far, look);
    }

    private Ride() {}
}
