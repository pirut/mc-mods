package io.github.pirut.clamorworks.demo;

import io.github.pirut.clamorworks.core.gear.Plug;
import io.github.pirut.clamorworks.core.gear.PlugGrid;
import io.github.pirut.clamorworks.gear.Plugs;
import java.util.List;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** A suit of diamond armour with something plugged into every piece, for the rack and for pictures. */
public final class DemoGear {
    /** Head, chest, legs, feet. */
    public static List<ItemStack> suit() {
        return List.of(
                piece(Items.DIAMOND_HELMET, PlugGrid.Piece.HEAD, Plug.NIGHT, Plug.SUN, Plug.SUN, Plug.CELL),
                piece(Items.DIAMOND_CHESTPLATE, PlugGrid.Piece.CHEST, Plug.SHIELD, Plug.BIG_CELL, Plug.ZAPPER, Plug.SUN, Plug.SUN, Plug.CELL),
                piece(Items.DIAMOND_LEGGINGS, PlugGrid.Piece.LEGS, Plug.SHIELD, Plug.PULSE, Plug.CELL, Plug.CELL),
                piece(Items.DIAMOND_BOOTS, PlugGrid.Piece.FEET, Plug.RUNNER, Plug.SPRING, Plug.HUSH));
    }

    private static ItemStack piece(Item armour, PlugGrid.Piece piece, Plug... plugs) {
        ItemStack stack = new ItemStack(armour);
        int[] size = Plugs.size(stack, piece);
        if (size == null) return stack;
        PlugGrid grid = PlugGrid.EMPTY;
        for (Plug p : plugs) {
            int[] at = grid.room(p, size[0], size[1]);
            PlugGrid next = at == null ? null : grid.with(p, at[0], at[1], size[0], size[1]);
            if (next != null) grid = next;
        }
        stack.set(Plugs.COMPONENT.get(), grid);
        return stack;
    }

    private DemoGear() {}
}
