package io.github.pirut.bloodfeud.feud.tactics;

import java.util.List;

/**
 * The war room (blueprint proposal F10, feasibility test C0): a general who gives every band its plan, and a leader per
 * band who turns the plan into an order for each of its mobs. Pure, like {@code Strategist}: it works on an immutable
 * {@link Field} and a seed and changes nothing, so the leaders of all bands can decide at the same time on other
 * threads, and the same field and seed give the same orders wherever they run.
 *
 * <p>The doctrine both implementations follow (Java reference {@link DoctrineCommander}, and the symbolic one in
 * Clojure) is written down in {@code mods/bloodfeud/TACTICS.md}; {@code CommanderEquivalenceTest} holds them to it.
 */
public interface Commander {
    /** The general: one plan per band, in band order. */
    List<Field.BandPlan> plan(Field field, long seed);

    /** One band's leader: one order per unit of the band, in unit order. */
    List<Field.Order> lead(Field field, Field.BandPlan plan, long seed);
}
