package io.github.pirut.chunks3;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** One unloading pass over cubes picked to go. */
final class CubeEviction {
    private CubeEviction() {}

    /**
     * Stores and then forgets each cube, unless by then it must {@code stay}: storing and forgetting run block entity
     * callbacks, and a mod may lease a cube picked to go later in the same pass, which must stay; so must a cube whose
     * store failed. Returns how many were forgotten.
     */
    static int evict(List<Cube> drop, Predicate<Cube> stay, Consumer<Cube> store, Consumer<Cube> forget) {
        int forgotten = 0;
        for (Cube cube : drop) {
            if (stay.test(cube)) continue;
            store.accept(cube);
            if (stay.test(cube)) continue;
            forget.accept(cube);
            forgotten++;
        }
        return forgotten;
    }
}
