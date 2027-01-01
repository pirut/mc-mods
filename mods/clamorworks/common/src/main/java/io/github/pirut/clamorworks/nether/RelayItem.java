package io.github.pirut.clamorworks.nether;

import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.world.Spot;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/** An echo relay in hand. It may be tied to one that stands somewhere already; then it shines. */
public final class RelayItem extends BlockItem {
    private static final String TWIN = "twin";

    public RelayItem(RelayBlock block, Properties properties) {
        super(block, properties);
    }

    static ItemStack tuned(ItemStack stack, GlobalPos twin) {
        CompoundTag t = new CompoundTag();
        t.putString("world", twin.dimension().location().toString());
        Spot.put(t, "at", twin.pos());
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.put(TWIN, t));
        return stack;
    }

    /** Where the relay stands that this one is tied to, or null. */
    @Nullable
    static GlobalPos twin(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) return null;
        CompoundTag t = data.copyTag().getCompound(TWIN);
        ResourceLocation world = t.contains("at") ? ResourceLocation.tryParse(t.getString("world")) : null;
        return world == null ? null : GlobalPos.of(ResourceKey.create(Registries.DIMENSION, world), Spot.get(t, "at"));
    }

    @Override
    public boolean isFoil(ItemStack stack) {
        return super.isFoil(stack) || twin(stack) != null;
    }

    static void tip(ItemStack stack, List<Component> lines) {
        GlobalPos twin = twin(stack);
        if (twin != null) lines.add(tied(twin).withStyle(ChatFormatting.AQUA));
        Txt.tip(stack.getDescriptionId(), lines);
    }

    static MutableComponent tied(GlobalPos twin) {
        return Txt.of("relay.tied", "Tied to the relay at %s", place(twin));
    }

    static MutableComponent carry() {
        return Txt.of("relay.carry", "The one in your hand is tied to this one now. Put it where it should answer, in any world");
    }

    static MutableComponent lost() {
        return Txt.of("relay.lost", "The relay it was tied to is gone. Use this one's twin on it to tie them again");
    }

    /** "12 64 -30, the nether". */
    static Component place(GlobalPos at) {
        return Component.literal(at.pos().getX() + " " + at.pos().getY() + " " + at.pos().getZ() + ", " + world(at.dimension()));
    }

    /** The game has no names for its worlds, so this is the last part of the id. */
    private static String world(ResourceKey<Level> world) {
        return world.location().getPath().replace('_', ' ');
    }
}
