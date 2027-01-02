package io.github.pirut.clamorworks.client.screen;

/**
 * Every colour the screens use: the game's own container look in a stone tone, with copper as the one accent. Opaque
 * ARGB unless it says otherwise.
 */
public final class Theme {
    // The raised panel
    public static final int EDGE = 0xFF000000;
    public static final int STONE = 0xFFC3C2BD, STONE_LIGHT = 0xFFF7F6F1, STONE_DARK = 0xFF5B5A57;

    // Anything sunk into it: slots, the recipe tray
    public static final int SLOT = 0xFF8B8A87, SLOT_DARK = 0xFF38373A, SLOT_LIGHT = 0xFFFAF9F5;
    /** The dark inside of gauges. */
    public static final int WELL = 0xFF2B2B31;

    // Small raised plates: recipes, techs that can be started
    public static final int PLATE = 0xFFA9A8A4, PLATE_LIGHT = 0xFFD9D8D3, PLATE_DARK = 0xFF6B6A68;
    /** Plates that can't be used yet. */
    public static final int DIM = 0xFF5E5F68, DIM_LIGHT = 0xFF73747D, DIM_DARK = 0xFF3A3A42;

    /** What is done, or under way. */
    public static final int COPPER = 0xFFC56F4E, COPPER_LIGHT = 0xFFE9A17C, COPPER_DARK = 0xFF7A3B28;

    /** The game's usual label on a panel. */
    public static final int LABEL = 0xFF404040;
    /** Names beside a value. */
    public static final int SOFT = 0xFF5A5955;
    /** Something is missing. */
    public static final int ALERT = COPPER_DARK;
    public static final int WHITE = 0xFFFFFFFF;

    /** Laid over an item that is only wanted, in a slot. */
    public static final int SLOT_VEIL = 0xB08B8A87;
    /** Laid over an item on a plate that can't be used yet. */
    public static final int DIM_VEIL = 0x985E5F68;

    // Fire, for fuel, from the rim in
    public static final int FIRE_RIM = 0xFFC8641E, FIRE = 0xFFF09A32, FIRE_CORE = 0xFFFFD070, FIRE_HEART = 0xFFFFF2C0;

    /** The same colour, {@code by} of the way (0..1) to white, or to black if negative. */
    public static int shade(int argb, float by) {
        int to = by > 0 ? 255 : 0;
        float k = Math.abs(by);
        int r = argb >> 16 & 255, g = argb >> 8 & 255, b = argb & 255;
        return 0xFF000000 | Math.round(r + (to - r) * k) << 16 | Math.round(g + (to - g) * k) << 8 | Math.round(b + (to - b) * k);
    }

    private Theme() {}
}
