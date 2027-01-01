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
    @Test void beltDividerRules() { BeltChecks.dividerRules(); }
    @Test void beltLoops() { BeltChecks.loops(); }
    @Test void beltPinwheel() { BeltChecks.pinwheel(); }
    @Test void beltFuzz() { BeltChecks.fuzz(); }
    @Test void beltOrderAndSleep() { BeltChecks.orderAndSleep(); }
    @Test void beltPath() { BeltChecks.path(); }
    @Test void beltBenchmark() { BeltChecks.benchmark(); }
    @Test void books() { DataChecks.books(); }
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
    @Test void signalNames() { LogicChecks.names(); }
    @Test void signalTerms() { LogicChecks.terms(); }
    @Test void signalCircuits() { LogicChecks.circuits(); }
    @Test void signalFuzz() { LogicChecks.fuzz(); }
    @Test void signalBenchmark() { LogicChecks.benchmark(); }
    @Test void ledgerSeries() { LedgerChecks.series(); }
    @Test void ledger() { LedgerChecks.ledger(); }
    @Test void alerts() { LedgerChecks.alerts(); }
    @Test void plates() { HeatChecks.plates(); }
    @Test void heatNetwork() { HeatChecks.network(); }
    @Test void emberReactor() { HeatChecks.reactor(); }
    @Test void emberPlant() { HeatChecks.plant(); }
    @Test void emberLoop() { HeatChecks.loop(); }
    @Test void endlessResearch() { HeatChecks.endless(); }
    @Test void heatBenchmark() { HeatChecks.benchmark(); }
    @Test void flowField() { SwarmChecks.flow(); }
    @Test void flowFieldChanges() { SwarmChecks.flowChanges(); }
    @Test void crowd() { SwarmChecks.crowd(); }
    @Test void columns() { SwarmChecks.columns(); }
    @Test void swarmBenchmark() { SwarmChecks.benchmark(); }
    @Test void guns() { GearChecks.guns(); }
    @Test void blasts() { GearChecks.blasts(); }
    @Test void armourPlugs() { GearChecks.plugs(); }
    @Test void shieldAndCharge() { GearChecks.suit(); }
    @Test void driving() { GearChecks.driving(); }
    @Test void walkerLegs() { GearChecks.legs(); }
    @Test void radarBlips() { GearChecks.blips(); }
    @Test void drones() { DroneChecks.simple(); }
    @Test void droneNets() { DroneChecks.nets(); }
    @Test void droneCharging() { DroneChecks.charging(); }
    @Test void droneLeftovers() { DroneChecks.leftovers(); }
    @Test void droneBuilders() { DroneChecks.builders(); }
    @Test void droneWalkers() { DroneChecks.walkers(); }
    @Test void droneReload() { DroneChecks.reload(); }
    @Test void droneFuzz() { DroneChecks.fuzz(); }
    @Test void droneDeterminism() { DroneChecks.sameEveryTime(); }
    @Test void dronesMeetRequests() { DroneChecks.allMet(); }
    @Test void droneFlights() { DroneChecks.flights(); }
    @Test void droneBenchmark() { DroneChecks.benchmark(); }
    @Test void planTurns() { PlanChecks.turns(); }
    @Test void planText() { PlanChecks.text(); }
    @Test void planBadText() { PlanChecks.badText(); }
    @Test void planLimits() { PlanChecks.limits(); }
    @Test void planTiers() { PlanChecks.tiers(); }
}
