package io.github.pirut.compat;

import java.util.Map;

/** Implemented on WorldEdit 7.3.8's {@code BlockState} by {@code WorldEditStateMapMixin}. */
public interface WorldEditLazyStates {
    /** The block's complete state map, which {@code with} reads instead of a per-state table. */
    void pirutcompat$setStateMap(Map<?, ?> stateMap);
}
