package io.github.pirut.clamorworks.world;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.world.item.ItemStack;

/** Items in tags that come from outside: plans that people pass around, copied settings, packets. */
public final class Stacks {
    /**
     * The item in a tag; EMPTY if there is none, or none that exists here. Unlike {@link ItemStack#parseOptional} it says nothing about
     * that: anybody can send rubbish, and nobody should be able to fill the log with it.
     */
    public static ItemStack quietly(HolderLookup.Provider registries, CompoundTag tag) {
        if (tag.isEmpty()) return ItemStack.EMPTY;
        return ItemStack.CODEC.parse(registries.createSerializationContext(NbtOps.INSTANCE), tag).result().orElse(ItemStack.EMPTY);
    }

    private Stacks() {}
}
