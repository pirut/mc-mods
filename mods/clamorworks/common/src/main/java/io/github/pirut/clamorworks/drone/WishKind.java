package io.github.pirut.clamorworks.drone;

import io.github.pirut.clamorworks.core.drone.Role;
import io.github.pirut.clamorworks.machine.Txt;
import net.minecraft.network.chat.Component;

/** The screens in which things are asked for. */
public enum WishKind {
    SUPPLY(Role.SUPPLY, false, false), REQUEST(Role.REQUEST, true, true), STORE(Role.STORE, true, false), BUFFER(Role.BUFFER, true, true), PLAYER(Role.PLAYER, true, true);

    final Role role;
    /** Has places for items; each with an amount. */
    public final boolean items, amounts;

    WishKind(Role role, boolean items, boolean amounts) {
        this.role = role;
        this.items = items;
        this.amounts = amounts;
    }

    static WishKind of(Role role) {
        for (WishKind k : values()) if (k.role == role) return k;
        return SUPPLY;
    }

    public Role role() {
        return role;
    }

    Component title() {
        return switch (this) {
            case SUPPLY -> Txt.of("wish.supply", "Supply");
            case REQUEST -> Txt.of("wish.request", "Request");
            case STORE -> Txt.of("wish.store", "Store");
            case BUFFER -> Txt.of("wish.buffer", "Buffer");
            case PLAYER -> Txt.of("wish.player", "Drone Radio");
        };
    }

    // ------------------------------------------------------------------ layout, from the panel's corner

    public static final int GRID_X = 8, GRID_Y = 20;

    /** The row with the chosen item's amount, or the switch of a supply. */
    public int rowY() {
        return items ? GRID_Y + 40 : 22;
    }

    /** The line that says what the chosen item costs. */
    public int costY() {
        return rowY() + 18;
    }

    /** The bin of a player's radio. */
    public int binY() {
        return costY() + 26;
    }

    public int inventoryY() {
        return (this == PLAYER ? binY() + 18 : rowY() + (amounts || !items ? 18 : 0)) + 14;
    }

    public int height() {
        return inventoryY() + 82;
    }
}
