package io.github.pirut.clamorworks.core.rail;

import io.github.pirut.clamorworks.core.rail.RailGraph.Piece;
import io.github.pirut.clamorworks.core.rail.RailGraph.Station;
/** A way to a station: the pieces to run through, in order. */
final class Route {
    final Station goal;
    /** True if the train has to turn round first. */
    final boolean back;
    final Piece[] pieces;
    /** The ends it comes in and goes out by. In the last piece it only goes as far as the cell {@link #last}. */
    final int[] in, out;
    /** The cell of the first piece it starts with, and the one of the last piece it stops on. */
    final int first, last;
    final double cost;
    /** Of the way, in blocks. */
    final double length;

    Route(Station goal, boolean back, Piece[] pieces, int[] in, int[] out, int first, int last, double cost, double length) {
        this.goal = goal;
        this.back = back;
        this.pieces = pieces;
        this.in = in;
        this.out = out;
        this.first = first;
        this.last = last;
        this.cost = cost;
        this.length = length;
    }

    /** Whether the pieces from one on are still part of the track. */
    boolean stands(int from) {
        for (int i = from; i < pieces.length; i++) if (pieces[i].dead) return false;
        return true;
    }
}
