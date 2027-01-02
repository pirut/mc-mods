package io.github.pirut.clamorworks.core;

/** What a machine does. SMELT, CRAFT, CHEM, REFINE, ECHO, DEEP and TUNE have recipes; the others work from {@link MachineSpec} numbers alone. */
public enum Category {
    NONE, DRILL, SMELT, CRAFT, CHEM, REFINE, PUMP, SEEP, BOIL, ENGINE, SUN, FLYWHEEL, RESEARCH, BELL,
    /** Heavy industry: shares its plates, moves fluid one way, burns ember cells, turns heat into dry steam, and that into power. */
    MAST, MOVE, REACTOR, EXCHANGE, TURBINE,
    /** The Nether: power from lava, recipes worked by sound, a post that swallows noise, power from noise, and ore out of the world's floor. */
    LAVA, ECHO, HUSH, DYNAMO, DEEP,
    /** The Tuning Stand: recipes like a fabricator's, and what comes out is alive. */
    TUNE
}
