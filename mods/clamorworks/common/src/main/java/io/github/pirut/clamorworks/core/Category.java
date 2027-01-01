package io.github.pirut.clamorworks.core;

/** What a machine does. SMELT, CRAFT, CHEM and REFINE have recipes; the others work from {@link MachineSpec} numbers alone. */
public enum Category {
    NONE, DRILL, SMELT, CRAFT, CHEM, REFINE, PUMP, SEEP, BOIL, ENGINE, SUN, FLYWHEEL, RESEARCH, BELL,
    /** Heavy industry: shares its plates, moves fluid one way, burns ember cells, turns heat into dry steam, and that into power. */
    MAST, MOVE, REACTOR, EXCHANGE, TURBINE
}
