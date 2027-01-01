package io.github.pirut.clamorworks.core.book;

/** Signal cable, sensors, the ledger and the map: recipes and techs. */
public final class LogicBook implements Book {
    @Override
    public String items() {
        return "blue_cable yellow_cable sensor comparer calculator constant_board ledger_board";
    }

    @Override
    public void recipes(Recipes r) {
        r.craft("ledger_board", "open_books", 90, "1 lectern, 1 map, 2 copper_ingot, 1 redstone", "1 ledger_board");

        // The game's own redstone parts, taught to count past fifteen.
        r.craft("blue_cable", "bell_wire", 40, "3 wire_coil, 1 redstone, 1 lapis_lazuli", "6 blue_cable");
        r.craft("yellow_cable", "bell_wire", 40, "3 wire_coil, 1 redstone, 1 yellow_dye", "6 yellow_cable");
        r.craft("sensor", "bell_wire", 90, "1 redstone_torch, 1 relay, 2 wire_coil, 1 glass", "1 sensor");
        r.craft("comparer", "the_scales", 90, "1 repeater, 1 redstone_torch, 2 relay, 2 wire_coil", "1 comparer");
        r.craft("constant_board", "slate_and_chalk", 60, "1 oak_sign, 2 redstone_torch, 1 relay", "1 constant_board");
        r.craft("calculator", "quick_fingers", 110, "1 repeater, 2 relay, 3 stick, 2 cog", "1 calculator");
        r.craft("fine_blue_cable", "fine_threads", 70, "1 gold_ingot, 2 resin, 3 redstone, 2 lapis_lazuli", "32 blue_cable");
        r.craft("fine_yellow_cable", "fine_threads", 70, "1 gold_ingot, 2 resin, 3 redstone, 2 yellow_dye", "32 yellow_cable");
    }

    @Override
    public void techs(Techs t) {
        t.tech("open_books", "Open Books", "Write down what goes in and what comes out. Then argue about it.",
                "ledger_board", "opening_bars", "brass", 12, 90, "", 1, 14);
        t.tech("bell_wire", "Bell Wire", "A thin wire that carries no power at all. Only news.",
                "blue_cable", "honest_patina", "brass verdigris", 22, 130, "", 3, 13);
        t.tech("the_scales", "The Scales", "Too little, too much, or just enough: somebody has to say when.",
                "comparer", "bell_wire", "brass verdigris", 28, 140, "", 4, 13);
        t.tech("slate_and_chalk", "Slate and Chalk", "Some numbers are true because you wrote them down.",
                "constant_board", "bell_wire open_books", "brass verdigris", 24, 140, "", 4, 14);
        t.tech("quick_fingers", "Quick Fingers", "Beads on a rod never tire of counting, and never ask what for.",
                "calculator", "the_scales slate_and_chalk heavy_type", "brass verdigris iron", 48, 200, "", 5, 13);
        t.tech("fine_threads", "Fine Threads", "Gold for the word, resin for the silence round it. Enough to wire a town.",
                "yellow_cable", "quick_fingers sour_bath", "brass verdigris iron", 70, 240, "", 7, 13);
    }
}
