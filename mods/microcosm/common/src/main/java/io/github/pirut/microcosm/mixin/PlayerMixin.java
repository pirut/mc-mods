package io.github.pirut.microcosm.mixin;

import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Nothing left here: a small player's pace and flying speed are the game's own, in their own size, since motion is
 * made small only where the body moves (LivingEntityMixin).
 */
@Mixin(Player.class)
abstract class PlayerMixin {}
