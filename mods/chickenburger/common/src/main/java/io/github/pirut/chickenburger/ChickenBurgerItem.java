package io.github.pirut.chickenburger;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.core.particles.ItemParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.level.Level;

/**
 * Bread, cooked chicken, bread. Eating one fills the hunger bar and saturation all the way, and gives 30 seconds of
 * Slow Falling ("flutter like a chicken") with a cluck and a puff of feathers. One time in ten you also lay an egg.
 */
public class ChickenBurgerItem extends Item {
    /** Slow Falling after eating, in ticks. */
    public static final int FLUTTER_TICKS = 30 * 20;
    /** The chance of laying an egg when you eat one. */
    public static final float EGG_CHANCE = 0.1f;

    public ChickenBurgerItem() {
        // nutrition 20 and saturation 20 (20 x 0.5 x 2) fill an empty bar to the top; edible when full.
        super(new Item.Properties().food(new FoodProperties.Builder().nutrition(20).saturationModifier(0.5f).alwaysEdible().build()));
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
        ItemStack result = super.finishUsingItem(stack, level, entity);
        if (entity instanceof Player player) {
            // Belt and braces: whatever the bar held before, it ends full.
            player.getFoodData().setFoodLevel(20);
            player.getFoodData().setSaturation(20f);
        }
        if (!level.isClientSide) {
            entity.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, FLUTTER_TICKS, 0, false, true, true));
            level.playSound(null, entity.getX(), entity.getY(), entity.getZ(), SoundEvents.CHICKEN_AMBIENT, SoundSource.PLAYERS, 1.0f,
                    0.9f + level.random.nextFloat() * 0.3f);
            if (level instanceof ServerLevel server) {
                server.sendParticles(new ItemParticleOption(ParticleTypes.ITEM, new ItemStack(Items.FEATHER)),
                        entity.getX(), entity.getY() + entity.getBbHeight() * 0.6, entity.getZ(), 16, 0.3, 0.3, 0.3, 0.05);
            }
            if (level.random.nextFloat() < EGG_CHANCE) {
                level.playSound(null, entity.getX(), entity.getY(), entity.getZ(), SoundEvents.CHICKEN_EGG, SoundSource.PLAYERS, 1.0f,
                        (level.random.nextFloat() - level.random.nextFloat()) * 0.2f + 1.0f);
                level.addFreshEntity(new ItemEntity(level, entity.getX(), entity.getY(), entity.getZ(), new ItemStack(Items.EGG)));
            }
        }
        return result;
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> lines, TooltipFlag flag) {
        lines.add(Component.translatable("item.chickenburger.chicken_burger.tooltip.full").withStyle(ChatFormatting.GOLD));
        lines.add(Component.translatable("item.chickenburger.chicken_burger.tooltip.flutter").withStyle(ChatFormatting.GRAY));
    }
}
