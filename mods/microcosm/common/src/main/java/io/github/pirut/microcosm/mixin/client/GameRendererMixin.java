package io.github.pirut.microcosm.mixin.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/** A small eye sees what is close to it: the nearest thing the game draws is as much nearer as the eye is smaller. */
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
    @ModifyConstant(method = "getProjectionMatrix", constant = @Constant(floatValue = 0.05F))
    private float microcosm$near(float near) {
        return Minecraft.getInstance().getCameraEntity() instanceof LivingEntity living ? near * Math.min(1.0F, living.getScale()) : near;
    }
}
