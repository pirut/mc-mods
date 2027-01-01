package io.github.pirut.clamorworks.core;

import org.junit.jupiter.api.Test;

/** The same checks as {@link CoreChecks}, for CI. They are plain Java so they also run where JUnit is not at hand. */
class CoreTest {
    @Test void beltThroughput() { BeltChecks.throughput(); }
    @Test void beltLinks() { BeltChecks.links(); }
    @Test void beltInterpolation() { BeltChecks.interpolation(); }
    @Test void beltTakeAndInsert() { BeltChecks.midBelt(); }
    @Test void beltSideLoading() { BeltChecks.sideLoad(); }
    @Test void beltDives() { BeltChecks.dives(); }
    @Test void beltDividers() { BeltChecks.dividers(); }
    @Test void beltLoops() { BeltChecks.loops(); }
    @Test void beltPinwheel() { BeltChecks.pinwheel(); }
    @Test void beltFuzz() { BeltChecks.fuzz(); }
    @Test void beltOrderAndSleep() { BeltChecks.orderAndSleep(); }
    @Test void beltPath() { BeltChecks.path(); }
    @Test void beltBenchmark() { BeltChecks.benchmark(); }
    @Test void machines() { DataChecks.machines(); }
    @Test void recipes() { DataChecks.recipes(); }
    @Test void handRecipes() { DataChecks.hand(); }
    @Test void techTree() { DataChecks.techs(); }
    @Test void costs() { DataChecks.costs(); }
    @Test void research() { DataChecks.research(); }
    @Test void power() { NetChecks.power(); }
    @Test void fluids() { NetChecks.fluids(); }
    @Test void din() { NetChecks.din(); }
    @Test void waking() { NetChecks.waking(); }
}
