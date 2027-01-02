package io.github.pirut.clamorworks.logic;

import io.github.pirut.clamorworks.machine.TipItem;
import io.github.pirut.clamorworks.machine.Txt;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

/** Signal cable of one colour. Clicks on blocks that take one go to {@link Cables} before they get here. */
public final class CableItem extends TipItem {
    public final int color;

    public CableItem(int color, Properties properties) {
        super(properties);
        this.color = color;
    }

    /** On a block that takes no cable. */
    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        if (ctx.getPlayer() instanceof ServerPlayer p) {
            p.displayClientMessage(Txt.of("cable.not_here", "No place for a cable. Put a Sensor on it to read it"), true);
        }
        return InteractionResult.sidedSuccess(ctx.getLevel().isClientSide);
    }

    /** In the air: lets go of the cable in hand. */
    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if (player instanceof ServerPlayer p) Cables.drop(p);
        return InteractionResultHolder.pass(player.getItemInHand(hand));
    }
}
