package io.github.pirut.clamorworks.rail;

import io.github.pirut.clamorworks.core.rail.CarKind;
import io.github.pirut.clamorworks.core.rail.Train;
import io.github.pirut.clamorworks.machine.TipItem;
import io.github.pirut.clamorworks.machine.Txt;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseRailBlock;

/** A car in the bag. Used on a rail it stands there, looking the way the player does; next to a train it is hitched to it. */
public final class CarItem extends TipItem {
    final CarKind kind;

    public CarItem(CarKind kind, Properties properties) {
        super(properties);
        this.kind = kind;
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        Player player = context.getPlayer();
        BlockPos pos = context.getClickedPos();
        if (!(level.getBlockState(pos).getBlock() instanceof BaseRailBlock)) {
            if (level.isClientSide && player != null) player.displayClientMessage(Txt.of("train.on_rail", "Put it on a rail"), true);
            return InteractionResult.FAIL;
        }
        if (player != null && !RailWorld.may(player, pos)) return InteractionResult.FAIL;
        if (!(level instanceof ServerLevel server)) return InteractionResult.SUCCESS;
        RailWorld w = RailWorld.of(server);
        Train t = w.put(pos, Sides.side(context.getHorizontalDirection()), w.net.newCar(kind));
        if (t == null) {
            if (player != null) player.displayClientMessage(Txt.of("train.no_room", "No room there: a car needs two free rails"), true);
            return InteractionResult.FAIL;
        }
        if (player != null) {
            context.getItemInHand().consume(1, player);
            if (t.cars().size() > 1) player.displayClientMessage(Txt.of("train.hitched", "Hitched: %s cars now", t.cars().size()), true);
        }
        level.playSound(null, pos, SoundEvents.ANVIL_PLACE, SoundSource.BLOCKS, 0.4f, 1.4f);
        return InteractionResult.CONSUME;
    }
}
