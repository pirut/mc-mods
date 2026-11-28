package io.github.pirut.chunks3;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** One unloading pass over cubes picked to go. */
final class CubeEviction {
    private CubeEviction() {}

    /**
     * Stores and then forgets each cube, unless it is {@code held} (checked before storing and again before forgetting:
     * storing and forgetting run block entity callbacks, and a mod may lease a cube picked to go later in the same pass)
     * or still {@code unstored} after its store (the store failed), which keeps it loaded. Returns how many were forgotten.
     */
    static int evict(List<Cube> drop, Predicate<Cube> held, Predicate<Cube> unstored, Consumer<Cube> store, Consumer<Cube> forget) {
        int forgotten = 0;
        for (Cube cube : drop) {
            if (held.test(cube)) continue;
            store.accept(cube);
            if (held.test(cube) || unstored.test(cube)) continue;
            forget.accept(cube);
            forgotten++;
        }
        return forgotten;
    }
}
