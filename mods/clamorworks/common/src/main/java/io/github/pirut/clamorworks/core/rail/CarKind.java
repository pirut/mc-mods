package io.github.pirut.clamorworks.core.rail;

/** What a train can be made of. Our own cars take two rails each, the vanilla carts one and a half. Saved by number: new ones go to the end. */
public enum CarKind {
    ENGINE("engine", 2, 40, 40), CARGO("cargo_car", 2, 12, 34), TANK("tank_car", 2, 13, 36),
    CHEST_CART("chest_cart", 1.5, 7, 20), HOPPER_CART("hopper_cart", 1.5, 8, 12), CART("cart", 1.5, 5, 5),
    /** The Long Gun Wagon, and the Gun Wagon. */
    GUN("gun_car", 2, 50, 50), WAGON("gun_wagon", 2, 24, 30);

    public final String id;
    /** How much track it takes, in {@link RailGraph#BLOCK}ths of a block. */
    public final long length;
    final double empty, full;

    CarKind(String id, double blocks, double empty, double full) {
        this.id = id;
        this.length = Math.round(blocks * RailGraph.BLOCK);
        this.empty = empty;
        this.full = full;
    }

    /** One of the game's own minecarts. */
    public boolean vanilla() {
        return this == CHEST_CART || this == HOPPER_CART || this == CART;
    }

    /** Whether it carries goods, and so counts for "full" and "empty". */
    public boolean carries() {
        return this != ENGINE && this != CART && this != GUN && this != WAGON;
    }

    private static final CarKind[] ALL = values();

    public static CarKind of(int ordinal) {
        return ALL[Math.max(0, Math.min(ALL.length - 1, ordinal))];
    }
}
