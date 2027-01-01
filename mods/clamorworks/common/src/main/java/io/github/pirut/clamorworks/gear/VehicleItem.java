package io.github.pirut.clamorworks.gear;

import io.github.pirut.clamorworks.core.gear.Rig;
import io.github.pirut.clamorworks.machine.TipItem;
import io.github.pirut.clamorworks.machine.Txt;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** A vehicle in the bag, with whatever was in its trunk. */
public final class VehicleItem extends TipItem {
    private static final String KEY = "clamorworks_vehicle";

    private final Rig rig;
    private final Supplier<? extends EntityType<? extends Vehicle>> type;

    public VehicleItem(Rig rig, Supplier<? extends EntityType<? extends Vehicle>> type, Properties properties) {
        super(properties);
        this.rig = rig;
        this.type = type;
    }

    /** It has a trunk of its own: not into shulker boxes and bundles. */
    @Override
    public boolean canFitInsideContainerItems() {
        return false;
    }

    static void pack(ItemStack stack, CompoundTag vehicle) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, t -> t.put(KEY, vehicle));
    }

    private static CompoundTag packed(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getCompound(KEY);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        Player player = context.getPlayer();
        if (player == null) return InteractionResult.PASS;
        Vec3 at = context.getClickLocation();
        Vehicle v = type.get().create(level);
        if (v == null) return InteractionResult.FAIL;
        ItemStack stack = context.getItemInHand();
        v.moveTo(at.x, at.y + 0.05, at.z, player.getYRot(), 0);
        if (!level.noCollision(v, v.getBoundingBox().deflate(0.05))) {
            if (level.isClientSide()) {
                int w = Mth.ceil(rig.width), h = Mth.ceil(rig.height);
                player.displayClientMessage(Txt.of("place.no_room", "No room here: it needs %s x %s blocks, %s high", w, w, h), true);
            }
            return InteractionResult.FAIL;
        }
        if (!level.isClientSide()) {
            CompoundTag t = packed(stack);
            v.readAdditionalSaveData(t);
            if (stack.has(DataComponents.CUSTOM_NAME)) v.setCustomName(stack.getHoverName());
            level.addFreshEntity(v);
            level.playSound(null, at.x, at.y, at.z, SoundEvents.ANVIL_PLACE, SoundSource.PLAYERS, 0.5f, 0.7f);
            stack.consume(1, player);
        }
        return InteractionResult.sidedSuccess(level.isClientSide());
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        super.appendHoverText(stack, context, lines, flag);
        CompoundTag t = packed(stack);
        if (t.isEmpty()) return;
        int n = t.getList("Items", Tag.TAG_COMPOUND).size();
        if (n > 0) lines.add(Txt.of("vehicle.packed", "%s stacks in the trunk", n).withStyle(ChatFormatting.DARK_GRAY));
        if (t.contains("health")) lines.add(Txt.of("vehicle.health", "%s%% whole", Mth.ceil(t.getFloat("health") * 100)).withStyle(ChatFormatting.DARK_GRAY));
    }
}
