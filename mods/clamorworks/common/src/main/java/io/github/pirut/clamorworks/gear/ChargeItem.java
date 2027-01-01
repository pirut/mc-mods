package io.github.pirut.clamorworks.gear;

import io.github.pirut.clamorworks.machine.TipItem;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** Something to throw: a blast, goo, or a handful of tin hoppers. */
public final class ChargeItem extends TipItem {
    private final Shell.Kind kind;

    public ChargeItem(Shell.Kind kind, Properties properties) {
        super(properties);
        this.kind = kind;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.SNOWBALL_THROW, SoundSource.PLAYERS, 0.6f, 0.5f);
        if (level instanceof ServerLevel server) {
            Shell s = new Shell(level, player, kind, kind.damage * GearDamage.guns(server));
            s.shootFromRotation(player, player.getXRot(), player.getYRot(), -6, 1.05f, 0.8f);
            level.addFreshEntity(s);
        }
        player.getCooldowns().addCooldown(this, 12);
        stack.consume(1, player);
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
    }
}
