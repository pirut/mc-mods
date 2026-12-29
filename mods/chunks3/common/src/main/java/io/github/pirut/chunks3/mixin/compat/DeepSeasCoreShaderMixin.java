package io.github.pirut.chunks3.mixin.compat;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.shaders.Program;
import io.github.pirut.chunks3.compat.DeepSeasOcclusion;
import java.util.List;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** With Create: Deep Seas and Sodium: its hull test in the game's translucent terrain shader, which the cubes draw water with. */
@Mixin(Program.class)
public class DeepSeasCoreShaderMixin {
    @WrapOperation(method = "compileShaderInternal",
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/platform/GlStateManager;glShaderSource(ILjava/util/List;)V"))
    private static void chunks3$dryHulls(int shader, List<String> source, Operation<Void> original,
            @Local(argsOnly = true) Program.Type type, @Local(argsOnly = true, ordinal = 0) String name) {
        DeepSeasOcclusion occlusion = DeepSeasOcclusion.game();
        if (occlusion != null && type == Program.Type.FRAGMENT) {
            String joined = String.join("", source);
            String patched = occlusion.coreFragment(name, joined);
            if (!patched.equals(joined)) source = List.of(patched);
        }
        original.call(shader, source);
    }
}
