package io.github.pirut.clamorworks.choir;

import io.github.pirut.clamorworks.core.choir.Giant;
import io.github.pirut.clamorworks.machine.TipItem;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;

/** One Colossus, without a seam: for a look at it. He falls like the other one. */
public final class ColossusEggItem extends TipItem {
    public ColossusEggItem(Item.Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        if (!(context.getLevel() instanceof ServerLevel level)) return InteractionResult.SUCCESS;
        if (put(level, context.getClickedPos().above(), Giant.Move.RISE) == null) return InteractionResult.FAIL;
        context.getItemInHand().consume(1, context.getPlayer());
        return InteractionResult.CONSUME;
    }

    /** Puts one down. Null if that isn't possible. */
    static Colossus put(ServerLevel level, BlockPos at, Giant.Move as) {
        Colossus c = ChoirContent.COLOSSUS.get().create(level);
        if (c == null) return null;
        c.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, level.random.nextFloat() * 360, 0);
        c.as(1, 1, 1);
        if (!level.addFreshEntity(c)) return null;
        c.begin(as);
        return c;
    }
}
