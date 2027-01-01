package io.github.pirut.clamorworks.world;

/** A block entity that makes, uses or stores power. All numbers are per tick at full output. Fed by PowerGrid. */
public interface PowerNode {
    /** Power wanted this tick. */
    default double demand() { return 0; }

    /** Power this could make this tick. */
    default double supply() { return 0; }

    default double stored() { return 0; }

    default double capacity() { return 0; }

    /** Called every tick: {@code satisfaction} 0..1 of the demand was met; {@code used} 0..1 of the supply was drawn. */
    void powerTick(double satisfaction, double used);

    /** Storage only: change the stored amount by this much. */
    default void addStored(double delta) {}
}
