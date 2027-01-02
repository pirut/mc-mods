package io.github.pirut.clamorworks.skarn;

import io.github.pirut.clamorworks.world.Nether;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.gameevent.GameEvent;

/** Places one Skarn of this world's grade. Used on a Skarn of its own kind, it raises that one's grade instead. */
public class SkarnEggItem extends Item {
    public final SkarnKind kind;
    /** One of the Nether's, wherever it is put down. The others are what the place makes of them. */
    private final boolean cinder;

    public SkarnEggItem(SkarnKind kind, boolean cinder, Item.Properties properties) {
        super(properties);
        this.kind = kind;
        this.cinder = cinder;
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        if (!(context.getLevel() instanceof ServerLevel level)) return InteractionResult.SUCCESS;
        BlockPos clicked = context.getClickedPos();
        BlockPos at = level.getBlockState(clicked).getCollisionShape(level, clicked).isEmpty() ? clicked : clicked.relative(context.getClickedFace());
        boolean nether = cinder || Nether.at(level, at);
        SkarnEntity e = SkarnEntity.create(level, kind, SkarnWorld.of(level, nether).grade(), nether, at.getX() + 0.5, at.getY(), at.getZ() + 0.5,
                level.random.nextFloat() * 360);
        if (e == null) return InteractionResult.FAIL;
        e.setPersistenceRequired();
        if (!level.addFreshEntity(e)) return InteractionResult.FAIL;
        context.getItemInHand().consume(1, context.getPlayer());
        level.gameEvent(context.getPlayer(), GameEvent.ENTITY_PLACE, at);
        return InteractionResult.CONSUME;
    }

    @Override
    public InteractionResult interactLivingEntity(ItemStack stack, Player player, LivingEntity target, InteractionHand hand) {
        if (!(target instanceof SkarnEntity skarn) || skarn.kind() != kind) return InteractionResult.PASS;
        if (!player.level().isClientSide) skarn.setGrade((skarn.grade() + 1) % 4);
        return InteractionResult.sidedSuccess(player.level().isClientSide);
    }
}
