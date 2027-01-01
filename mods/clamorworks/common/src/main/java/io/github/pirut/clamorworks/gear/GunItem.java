package io.github.pirut.clamorworks.gear;

import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.core.gear.Gun;
import io.github.pirut.clamorworks.machine.TipItem;
import io.github.pirut.clamorworks.machine.Txt;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * A gun in the hand. Holding the use key fires it; the client says when the key goes down and up and {@link GunPlay} does the rest, so the
 * item itself does nothing when used, except that a crouching player can work blocks with it in hand.
 */
public final class GunItem extends TipItem {
    public final Gun gun;

    public GunItem(Gun gun, Properties properties) {
        super(properties);
        this.gun = gun;
    }

    /** The gun a stack is, or null. */
    @Nullable
    public static Gun of(ItemStack stack) {
        return stack.getItem() instanceof GunItem g ? g.gun : null;
    }

    /** Client: the last click went to a block, so it is no shot. Whoever reads it clears it. */
    public static boolean touched;

    /**
     * Only a crouching player's click gets here (see {@link GearContent}). The game passes over the block when somebody crouches with something
     * in hand, so the block is asked from here. If it has nothing to say the gun fires, and the other hand puts no torch down.
     */
    @Override
    public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null || !player.isSecondaryUseActive()) return InteractionResult.FAIL;
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        BlockHitResult hit = new BlockHitResult(context.getClickLocation(), context.getClickedFace(), pos, context.isInside());
        InteractionResult result = level.getBlockState(pos).useWithoutItem(level, player, hit);
        if (!result.consumesAction()) return InteractionResult.FAIL;
        if (level.isClientSide()) touched = true;
        return result;
    }

    /** A butt is no pickaxe. */
    @Override
    public boolean canAttackBlock(BlockState state, Level level, BlockPos pos, Player player) {
        return !player.isCreative();
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        super.appendHoverText(stack, context, lines, flag);
        lines.add(Txt.of("gun.takes", "Takes %s", ammo(gun)).withStyle(ChatFormatting.DARK_GRAY));
        lines.add(Txt.of("gun.crouch", "Crouch to use blocks with it in hand").withStyle(ChatFormatting.DARK_GRAY));
    }

    /** "Bolt Clip, Hard Clip" */
    static Component ammo(Gun gun) {
        MutableComponent out = Component.empty();
        boolean more = false;
        for (Gun.Load l : gun.loads) {
            Item item = ModItems.item("clamorworks:" + l.item());
            if (item == Items.AIR) continue;
            if (more) out.append(", ");
            out.append(item.getDescription());
            more = true;
        }
        return out;
    }
}
