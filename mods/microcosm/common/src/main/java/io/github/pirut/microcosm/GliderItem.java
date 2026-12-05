package io.github.pirut.microcosm;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

/**
 * The Dandelion Glider: held in either hand in the micro-world, it lets a falling player glide the way elytra do. The
 * server starts the glide (see {@link Shrinking#tick}) and {@code LivingEntityMixin} keeps it going without elytra.
 */
public final class GliderItem extends Item {
    public GliderItem(Properties properties) { super(properties.stacksTo(1)); }

    /** Whether a player could be gliding on the glider right now: holding it, small, and in the air. */
    public static boolean canGlide(Player player) {
        if (!MicroSpace.inZone(player.getX()) || player.onGround() || player.isPassenger() || player.isInWater() || player.getAbilities().flying) return false;
        return held(player);
    }

    private static boolean held(Player player) {
        return player.getMainHandItem().getItem() instanceof GliderItem || player.getOffhandItem().getItem() instanceof GliderItem;
    }

    /** Whether a player in the micro-world has the glider in hand, in the air or just landed. */
    public static boolean holding(Player player) { return MicroSpace.inZone(player.getX()) && held(player); }

    @Override public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        lines.add(Component.translatable("item.microcosm.dandelion_glider.hint").withStyle(ChatFormatting.GRAY));
    }
}
