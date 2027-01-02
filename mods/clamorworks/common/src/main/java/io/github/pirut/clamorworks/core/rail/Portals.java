package io.github.pirut.clamorworks.core.rail;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;

/** Which rail goes on at which, where rails lead into both of two portals that are linked. */
public final class Portals {
    /**
     * A rail right before a portal.
     *
     * @param face   the side of the portal it is on: 0 north or west of it, 1 south or east
     * @param height above the lowest row of the portal
     * @param column from the portal's northern or western edge
     */
    public record Rail(int face, int height, int column) {}

    public record Pair(Rail a, Rail b) {}

    private static final Comparator<Rail> ORDER = Comparator.comparingInt(Rail::height).thenComparingInt(Rail::column).thenComparingInt(Rail::face);

    /**
     * One walks into a portal and, straight on, out at the other side of the other one: so do trains, in the same row and column first. What is then left
     * over on that side goes together in order, and last whatever there is: a portal may stand with its back to a wall. Seen from either portal, and in whatever order
     * the rails are given, the answer is the same.
     */
    public static List<Pair> match(Collection<Rail> a, Collection<Rail> b) {
        List<Rail> left = new ArrayList<>(a), right = new ArrayList<>(b);
        left.sort(ORDER);
        right.sort(ORDER);
        List<Pair> out = new ArrayList<>();
        for (Rail r : List.copyOf(left)) {
            Rail o = new Rail(1 - r.face, r.height, r.column);
            if (!right.remove(o)) continue;
            left.remove(r);
            out.add(new Pair(r, o));
        }
        for (Rail r : List.copyOf(left)) {
            for (Rail o : right) {
                if (o.face == r.face) continue;
                left.remove(r);
                right.remove(o);
                out.add(new Pair(r, o));
                break;
            }
        }
        for (int i = 0; i < Math.min(left.size(), right.size()); i++) out.add(new Pair(left.get(i), right.get(i)));
        return out;
    }

    private Portals() {}
}
