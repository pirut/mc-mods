package io.github.pirut.clamorworks.gear;

import io.github.pirut.clamorworks.machine.BigBlock;
import io.github.pirut.clamorworks.machine.TipItem;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.skarn.Mending;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** Trowel, brick and mortar: takes the cracks out of everything the Skarn have hit around a block, and patches up vehicles. */
public final class RepairKitItem extends TipItem {
    /** Blocks each way that one stroke mends. */
    private static final int WIDE = 3;

    public RepairKitItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        Player player = context.getPlayer();
        if (player == null) return InteractionResult.PASS;
        if (!(level instanceof ServerLevel server)) return InteractionResult.SUCCESS;
        int n = 0;
        BlockPos at = BigBlock.resolve(level, context.getClickedPos());
        for (BlockPos p : Mending.hurt(server)) {
            if (Math.abs(p.getX() - at.getX()) > WIDE || Math.abs(p.getY() - at.getY()) > WIDE || Math.abs(p.getZ() - at.getZ()) > WIDE) continue;
            Mending.heal(server, p);
            n++;
            server.sendParticles(ParticleTypes.HAPPY_VILLAGER, p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5, 4, 0.45, 0.45, 0.45, 0);
        }
        if (n == 0) {
            player.displayClientMessage(Txt.of("kit.whole", "Nothing is damaged here"), true);
            return InteractionResult.CONSUME;
        }
        used(server, context.getClickLocation(), player, context.getItemInHand(), context.getHand());
        return InteractionResult.CONSUME;
    }

    static void used(ServerLevel level, Vec3 at, Player player, ItemStack kit, InteractionHand hand) {
        kit.hurtAndBreak(1, player, LivingEntity.getSlotForHand(hand));
        level.playSound(null, at.x, at.y, at.z, SoundEvents.DEEPSLATE_BRICKS_PLACE, SoundSource.PLAYERS, 1, 1.1f);
        player.getCooldowns().addCooldown(kit.getItem(), 8);
    }
}
