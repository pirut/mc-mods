package io.github.pirut.clamorworks.core.access;

import java.util.ArrayList;
import java.util.List;

/** The places that touch a machine: beside it, on top of it and under it. */
public final class Beside {
    /** A place, from the machine's middle at the bottom, and the step from there into the machine. */
    public record Place(int x, int y, int z, int toX, int toY, int toZ) {}

    /** @param radius 0 for one by one, 1 for three by three */
    public static List<Place> all(int radius, int height) {
        List<Place> out = new ArrayList<>();
        for (int y = 0; y < height; y++) {
            for (int a = -radius; a <= radius; a++) {
                out.add(new Place(a, y, -radius - 1, 0, 0, 1));
                out.add(new Place(radius + 1, y, a, -1, 0, 0));
                out.add(new Place(a, y, radius + 1, 0, 0, -1));
                out.add(new Place(-radius - 1, y, a, 1, 0, 0));
            }
        }
        for (int x = -radius; x <= radius; x++) {
            for (int z = -radius; z <= radius; z++) {
                out.add(new Place(x, height, z, 0, -1, 0));
                out.add(new Place(x, -1, z, 0, 1, 0));
            }
        }
        return List.copyOf(out);
    }

    private Beside() {}
}
