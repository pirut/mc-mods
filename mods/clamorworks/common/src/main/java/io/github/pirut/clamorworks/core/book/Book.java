package io.github.pirut.clamorworks.core.book;

import java.util.List;

/** One system's recipes and techs, added to the base game's in core.Recipes and core.TechTree. Texts use the same short form as there. */
public interface Book {
    List<Book> ALL = List.of(new RailBook(), new DroneBook(), new LogicBook(), new GearBook(), new HeatBook(), new NetherBook(), new ChoirBook());

    /** Ids of our own items and blocks this book brings, separated by spaces. */
    String items();

    /**
     * Those of {@link #items} that no recipe makes, separated by ";": found in the world ("raw_ember") or given by a machine, then with what
     * that takes ("spent_cell: ember_reactor ember_cell").
     */
    default String given() {
        return "";
    }

    /** Ids of recipes of this book that also get a crafting-table recipe, separated by spaces: tech null, one result, at most 9 ingredient items. */
    default String hand() {
        return "";
    }

    void recipes(Recipes r);

    void techs(Techs t);

    /** Ingredients as "3 iron_ingot, 1 cog", fluids as "40 WATER"; tech null when known from the start. */
    interface Recipes {
        void craft(String id, String tech, int ticks, String in, String out);

        void smelt(String id, String tech, int ticks, String in, String out);

        void mix(String id, String tech, int ticks, String in, String fluids, String out, String fluidOut);

        void refine(String id, String tech, int ticks, String in, String fluids, String out, String fluidOut);

        /** For a deep drill: grease in, ore out. */
        default void deep(String id, String tech, int ticks, String fluids, String out) {
            mix(id, tech, ticks, "", fluids, out, null);
        }

        /** For the tuning stand. */
        default void tune(String id, String tech, int ticks, String in, String out) {
            craft(id, tech, ticks, in, out);
        }

        /** For an echo chamber. */
        default void echo(String id, String tech, int ticks, String in, String fluids, String out, String fluidOut) {
            mix(id, tech, ticks, in, fluids, out, fluidOut);
        }
    }

    /** needs and cards separated by spaces ("brass iron"), bonus as "arm_speed 0.1, felt 0.2". */
    interface Techs {
        void tech(String id, String name, String blurb, String icon, String needs, String cards, int units, int ticks, String bonus, int x, int y);

        /** A step that no cards pay for: it is done when somebody does {@code what} ("Bring down ..."), and the game says so with TechState.deed. */
        default void deed(String id, String name, String blurb, String icon, String needs, String what, int x, int y) {
            io.github.pirut.clamorworks.core.TechTree.deed(id, name, blurb, icon, needs, what, x, y);
        }

        /** Makes a tech added just before endless: it can be done again and again, each round {@code growth} times as dear, its bonus adding up. */
        default void endless(String id, double growth) {
            io.github.pirut.clamorworks.core.TechTree.endless(id, growth);
        }
    }
}
