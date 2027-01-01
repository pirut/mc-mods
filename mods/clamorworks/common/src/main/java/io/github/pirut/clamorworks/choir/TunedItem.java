package io.github.pirut.clamorworks.choir;

import io.github.pirut.clamorworks.core.settings.AllSettings;
import io.github.pirut.clamorworks.machine.TipItem;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.team.Teams;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;

/** A Stone Guard, curled up: fresh from the Tuning Stand, or taken up with a spanner, with its name and its cracks. Set down, it wakes. */
public final class TunedItem extends TipItem {
    private static final String WHOLE = "whole";
    private final boolean monolith;

    public TunedItem(Item.Properties properties, boolean monolith) {
        super(properties);
        this.monolith = monolith;
    }

    static ItemStack of(boolean monolith, double health, @Nullable Component name) {
        ItemStack out = new ItemStack(monolith ? ChoirContent.TUNED_MONOLITH.get() : ChoirContent.TUNED_RAM.get());
        if (health < 0.995) {
            CompoundTag t = new CompoundTag();
            t.putDouble(WHOLE, health);
            out.set(DataComponents.CUSTOM_DATA, CustomData.of(t));
        }
        if (name != null) out.set(DataComponents.CUSTOM_NAME, name);
        return out;
    }

    private static double whole(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        CompoundTag t = data == null ? null : data.copyTag();
        return t == null || !t.contains(WHOLE) ? 1 : Mth.clamp(t.getDouble(WHOLE), 0.001, 1);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        if (!(context.getLevel() instanceof ServerLevel level) || !(context.getPlayer() instanceof ServerPlayer p)) return InteractionResult.SUCCESS;
        BlockPos clicked = context.getClickedPos();
        BlockPos at = level.getBlockState(clicked).getCollisionShape(level, clicked).isEmpty() ? clicked : clicked.relative(context.getClickedFace());
        int high = monolith ? 5 : 2;
        if (Terrain.room(level, at.getX(), at.getY(), at.getZ(), high) < high) {
            p.displayClientMessage(Txt.of("guard.no_room", "It needs %s blocks of room over it", high), true);
            return InteractionResult.FAIL;
        }
        ItemStack stack = context.getItemInHand();
        Guards guards = Guards.of(level.getServer());
        if (guards.wake(level, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, p.getYRot() + 180, monolith, whole(stack), stack.get(DataComponents.CUSTOM_NAME), p.getUUID()) == null) {
            p.displayClientMessage(Txt.of("guard.too_many", "Your team has %s of %s awake. A Monolith counts as three", guards.count(Teams.team(p)), AllSettings.STONE_GUARDS.whole()).withStyle(ChatFormatting.YELLOW), true);
            return InteractionResult.FAIL;
        }
        stack.consume(1, p);
        return InteractionResult.CONSUME;
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> lines, TooltipFlag flag) {
        double whole = whole(stack);
        if (whole < 0.995) lines.add(Txt.of("guard.whole", "%s%% whole", Math.round(whole * 100)).withStyle(ChatFormatting.YELLOW));
        super.appendHoverText(stack, context, lines, flag);
    }
}
