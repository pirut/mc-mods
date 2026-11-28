package io.github.pirut.chunks3;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.LongPredicate;

/** One unloading pass over cubes picked to go. */
final class CubeEviction {
    private CubeEviction() {}

    /**
     * Stores and then forgets each cube, unless it is held by then: storing and forgetting run block entity callbacks,
     * and a mod may lease a cube picked to go later in the same pass, which must stay. Returns how many were forgotten.
     */
    static int evict(List<Cube> drop, LongPredicate held, Consumer<Cube> store, Consumer<Cube> forget) {
        int forgotten = 0;
        for (Cube cube : drop) {
            if (held.test(cube.key)) continue;
            store.accept(cube);
            if (held.test(cube.key)) continue;
            forget.accept(cube);
            forgotten++;
        }
        return forgotten;
    }
}
