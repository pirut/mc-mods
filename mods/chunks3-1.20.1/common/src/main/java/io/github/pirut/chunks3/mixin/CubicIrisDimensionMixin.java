package io.github.pirut.chunks3.mixin;

import java.util.Map;
import net.irisshaders.iris.shaderpack.DimensionId;
import net.irisshaders.iris.shaderpack.materialmap.NamespacedId;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Looks up a cubic dimension's shaders as the Overworld's, unless the pack maps that dimension itself, without changing
 * Iris's pipeline dimension: packs know the Overworld's sky, fog and far terrain, and a mod's cubic dimension is new to them.
 */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.shaderpack.ShaderPack", remap = false)
abstract class CubicIrisDimensionMixin {
    @Unique private static final boolean chunks3$overworld =
            Boolean.parseBoolean(System.getProperty("chunks3.iris.overworld", "true"));

    // Iris 1.7.6 and Oculus 1.8.0 keep this as a private field with no getter. Null until the pack's
    // dimension.properties (or its fallback) is read in the constructor.
    @Shadow private Map<NamespacedId, String> dimensionMap;

    @ModifyVariable(method = "getProgramSet", at = @At("HEAD"), argsOnly = true, ordinal = 0, remap = false)
    private NamespacedId chunks3$shaderDimension(NamespacedId dimension) {
        return chunks3$overworld && dimension != null && chunks3$cubic(dimension) && (dimensionMap == null || !dimensionMap.containsKey(dimension))
                ? DimensionId.OVERWORLD : dimension;
    }

    @Unique private static boolean chunks3$cubic(NamespacedId dimension) {
        net.minecraft.resources.ResourceLocation id = net.minecraft.resources.ResourceLocation.tryBuild(dimension.getNamespace(), dimension.getName());
        return id != null && !id.equals(net.minecraft.world.level.Level.OVERWORLD.location())
                && io.github.pirut.chunks3.Cubic.isCubic(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION, id));
    }
}
