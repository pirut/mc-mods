package io.github.pirut.clamorworks.gear;

import io.github.pirut.clamorworks.machine.BigBlock;
import io.github.pirut.clamorworks.machine.TipItem;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.skarn.Mending;
import io.github.pirut.clamorworks.world.Sounds;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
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

    /** On board of something: mends that, slowly, while it drives or flies. */
    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack held = player.getItemInHand(hand);
        if (!(player.getVehicle() instanceof Vehicle v) || v.health() >= 1) return super.use(level, player, hand);
        if (level instanceof ServerLevel server) {
            v.mend(0.1f);
            used(server, player.position().add(0, 1, 0), player, held, hand);
            player.getCooldowns().addCooldown(this, 30);
            player.displayClientMessage(Txt.of("vehicle.health", "%s%% whole", Math.round(v.health() * 100)), true);
        }
        return InteractionResultHolder.sidedSuccess(held, level.isClientSide());
    }

    /**
     * On something that is no block: a vehicle, a car of a train.
     *
     * @param mend mends a share of it, 0..1, and says whether there was anything to mend. Only called on the server
     */
    public static InteractionResult mend(Player player, InteractionHand hand, Entity what, Predicate<Float> mend) {
        if (!(what.level() instanceof ServerLevel level)) return InteractionResult.SUCCESS;
        if (!mend.test(0.25f)) {
            player.displayClientMessage(Txt.of("kit.whole", "Nothing is damaged here"), true);
            return InteractionResult.CONSUME;
        }
        level.sendParticles(ParticleTypes.HAPPY_VILLAGER, what.getX(), what.getY() + what.getBbHeight() / 2, what.getZ(), 10, 0.7, 0.5, 0.7, 0);
        used(level, what.position().add(0, 1, 0), player, player.getItemInHand(hand), hand);
        return InteractionResult.CONSUME;
    }

    static void used(ServerLevel level, Vec3 at, Player player, ItemStack kit, InteractionHand hand) {
        kit.hurtAndBreak(1, player, LivingEntity.getSlotForHand(hand));
        Sounds.TOOL_REPAIR.at(level, at.x, at.y, at.z);
        player.getCooldowns().addCooldown(kit.getItem(), 8);
    }
}
