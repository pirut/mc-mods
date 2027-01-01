package io.github.pirut.clamorworks.client.jei;

import java.util.function.Consumer;
import java.util.function.Supplier;

/** What the tests ask of the recipe list without touching a class of it, as it may not be there. */
public final class Jei {
    /** How many recipes it shows, in "name=value" words; null while it isn't there, or not ready. */
    public static Supplier<String> check;
    /** What it finds on the screen that is open now, in the same way: whether it stands beside it, places to drag coal to, click areas, a plus. */
    public static Supplier<String> look = () -> "";
    /** Opens one of our pages in it, by name as in {@code core.access.Pages}. */
    public static Consumer<String> open = page -> {};

    private Jei() {}
}
