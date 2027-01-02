package io.github.pirut.clamorworks.drone;

import io.github.pirut.clamorworks.machine.TipItem;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** Asks the drones for things, and has a bin they empty. Works as long as it is somewhere in the inventory. */
public final class RadioItem extends TipItem {
    public RadioItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if (player instanceof ServerPlayer p) {
            Radios.Radio radio = Radios.of(p);
            p.openMenu(new SimpleMenuProvider((id, inventory, q) -> new WishMenu(WishKind.PLAYER, id, inventory, radio.wishes, radio.bin,
                    item -> DroneLevel.of(p.serverLevel()).quote(DroneLevel.of(p.serverLevel()).spot(p), item),
                    who -> who instanceof ServerPlayer s && Radios.carries(s)), WishKind.PLAYER.title()));
        }
        return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide);
    }
}
