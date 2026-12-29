package io.github.pirut.chunks3.mixin.compat;

import com.llamalad7.mixinextras.sugar.Local;
import io.github.pirut.chunks3.compat.DeepSeasOcclusion;
import net.minecraft.client.renderer.ShaderInstance;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * With Create: Deep Seas and Sodium: its hull test in the translucent terrain shader as Veil, which
 * Sable brings, rebuilds it after the game. Veil reads the source again, hands each stage to the
 * shader on the render thread and builds the new program without the game's {@code Program} class.
 * The method is one Veil's own mixin adds, so this mixin has to go in after it.
 */
@Mixin(value = ShaderInstance.class, priority = 1500)
public class DeepSeasVeilShaderMixin {
    @Shadow @Final private String name;
    /** Veil hands the vertex stage over first. */
    @Unique private String chunks3$veilVertex;

    @ModifyVariable(method = "veil$recompile(ZLjava/lang/String;I)V", at = @At("HEAD"), argsOnly = true, remap = false)
    private String chunks3$dryHulls(String source, @Local(argsOnly = true) boolean vertex) {
        DeepSeasOcclusion occlusion = DeepSeasOcclusion.game();
        if (occlusion == null || !DeepSeasOcclusion.terrain(name)) return source;
        if (vertex) {
            chunks3$veilVertex = source;
            return source;
        }
        return occlusion.coreFragment(name, chunks3$veilVertex, source);
    }
}
