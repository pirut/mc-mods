package io.github.pirut.clamorworks.skarn;

import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.Reg;
import javax.annotation.Nullable;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** The four clips and what they make of a crossbow turret. What they are worth in a gun is in {@link io.github.pirut.clamorworks.core.gear.Gun}. */
public enum Clip {
    STONE(ModItems.BOLT_CLIP, 3, 24, 0.9f), IRON(ModItems.HARD_CLIP, 6, 26, 0.75f), DIAMOND(ModItems.DIAMOND_CLIP, 10, 28, 1.15f),
    /** Only through the Nether. */
    NETHERITE(ModItems.NETHERITE_CLIP, 16, 30, 0.6f);

    private final Reg<Item> item;
    /** Damage of a bolt, and how far a turret shoots it, in blocks. Spires throw {@link SkarnSpire#RANGE}. */
    public final double damage, range;
    /** How the bow sounds. */
    public final float pitch;

    Clip(Reg<Item> item, double damage, double range, float pitch) {
        this.item = item;
        this.damage = damage;
        this.range = range;
        this.pitch = pitch;
    }

    public Item item() {
        return item.get();
    }

    /** The clip a stack is, or null. */
    @Nullable
    public static Clip of(ItemStack stack) {
        for (Clip c : values()) if (stack.is(c.item())) return c;
        return null;
    }
}
