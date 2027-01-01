package io.github.pirut.clamorworks.core.book;

import java.util.List;

/** One system's recipes and techs, added to the base game's in core.Recipes and core.TechTree. Texts use the same short form as there. */
public interface Book {
    List<Book> ALL = List.of(new RailBook(), new DroneBook(), new LogicBook(), new GearBook(), new HeatBook());

    /** Ids of our own items and blocks this book brings, separated by spaces. */
    String items();

    void recipes(Recipes r);

    void techs(Techs t);

    /** Ingredients as "3 iron_ingot, 1 cog", fluids as "40 WATER"; tech null when known from the start. */
    interface Recipes {
        void craft(String id, String tech, int ticks, String in, String out);

        void smelt(String id, String tech, int ticks, String in, String out);

        void mix(String id, String tech, int ticks, String in, String fluids, String out, String fluidOut);

        void refine(String id, String tech, int ticks, String in, String fluids, String out, String fluidOut);
    }

    /** needs and cards separated by spaces ("brass iron"), bonus as "arm_speed 0.1, felt 0.2". */
    interface Techs {
        void tech(String id, String name, String blurb, String icon, String needs, String cards, int units, int ticks, String bonus, int x, int y);
    }
}
