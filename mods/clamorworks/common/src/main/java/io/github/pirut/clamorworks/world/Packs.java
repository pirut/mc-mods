package io.github.pirut.clamorworks.world;

import net.minecraft.world.item.ItemStack;

/**
 * A block entity whose insides go along when the spanner picks its block up: they stay on the item, as the game keeps a block's data
 * ({@code BlockItem.setBlockEntityData}), and are back in the block where it is put down.
 */
public interface Packs {
    /** Puts what is inside on the item the block becomes. The block goes right after that, and must not give any of it a second time. */
    void pack(ItemStack item);
}
