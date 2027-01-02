package io.github.pirut.clamorworks.mixin;

import io.github.pirut.clamorworks.gear.Skyship;
import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** From outside one sees the whole Skyship, not the inside of its balloon. Can be done without: nothing breaks where the game does this differently. */
@Mixin(Camera.class)
public abstract class CameraMixin {
    @Shadow
    public abstract Entity getEntity();

    @ModifyVariable(method = "getMaxZoom", at = @At("HEAD"), argsOnly = true, require = 0)
    private float clamorworks$back(float far) {
        Entity e = getEntity();
        return e != null && e.getVehicle() instanceof Skyship ? far * 3.5f : far;
    }
}
