package io.github.pirut.clamorworks.demo;

import io.github.pirut.clamorworks.core.Tech;
import io.github.pirut.clamorworks.core.TechTree;
import io.github.pirut.clamorworks.machine.TechState;

/** Research handed out, for the demo and the command. */
public final class DemoTech {
    /** Finishes a tech and all it needs; returns how many were new. */
    public static int learn(TechState state, String id) {
        Tech tech = TechTree.byId(id);
        if (tech == null) throw new IllegalStateException("no research " + id);
        if (state.has(id)) return 0;
        int n = 1;
        for (String need : tech.needs()) n += learn(state, need);
        state.finish(id);
        return n;
    }

    private DemoTech() {}
}
