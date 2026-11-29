package io.github.pirut.compat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.pirut.compat.EarthCompat;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "com.kyanite.deeperdarker.content.items.WardenHeartItem", remap = false)
public abstract class DeeperDarkerWardenHeartMixin {
    @WrapOperation(
        method = "useOn(Lnet/minecraft/world/item/context/UseOnContext;)Lnet/minecraft/world/InteractionResult;",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;dimension()Lnet/minecraft/resources/ResourceKey;"),
        require = 0
    )
    private ResourceKey<Level> pirutcompat$allowLightingOnEarth(
        Level level,
        Operation<ResourceKey<Level>> original
    ) {
        return EarthCompat.isEarth(level) ? Level.OVERWORLD : original.call(level);
    }
}
