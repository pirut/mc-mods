package io.github.pirut.axismundi.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import io.github.pirut.axismundi.AxisAtmosphere;
import io.github.pirut.axismundi.client.AxisClientLook;
import net.irisshaders.iris.Iris;
import net.irisshaders.iris.shaderpack.DimensionId;
import net.irisshaders.iris.shaderpack.materialmap.NamespacedId;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/** Iris prepares its pipeline every frame. Select the dominant atmosphere when a pack has no explicit Axis program. */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.Iris", remap = false)
abstract class AxisIrisDimensionMixin {
    @ModifyReturnValue(method = "getCurrentDimension", at = @At("RETURN"))
    private static NamespacedId axismundi$layerProgram(NamespacedId original) {
        if (!AxisClientLook.active(Minecraft.getInstance().level)) return original;
        var pack = Iris.getCurrentPack();
        if (pack.isEmpty() || pack.get().getDimensionMap().containsKey(original)) return original;
        double y = AxisClientLook.cameraY();
        if (AxisAtmosphere.netherWeight(y) >= 0.5F) return DimensionId.NETHER;
        if (AxisAtmosphere.endWeight(y) >= 0.5F) return DimensionId.END;
        return DimensionId.OVERWORLD;
    }
}
