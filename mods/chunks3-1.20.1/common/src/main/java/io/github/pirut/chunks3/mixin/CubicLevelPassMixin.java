package io.github.pirut.chunks3.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.PoseStack;
import io.github.pirut.chunks3.client.CubicClient;
import io.github.pirut.chunks3.client.LevelPasses;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;

/** Marks each time the level is drawn, which a VR mod does once per eye; see {@link LevelPasses}. */
@Mixin(GameRenderer.class)
abstract class CubicLevelPassMixin {
    @WrapMethod(method = "renderLevel")
    private void chunks3$levelPass(float partialTick, long finishTimeNano, PoseStack pose, Operation<Void> original) {
        if (!LevelPasses.renderingLevel()) CubicClient.levelPass();
        LevelPasses.begin();
        try {
            original.call(partialTick, finishTimeNano, pose);
        } finally {
            LevelPasses.end();
        }
    }
}
