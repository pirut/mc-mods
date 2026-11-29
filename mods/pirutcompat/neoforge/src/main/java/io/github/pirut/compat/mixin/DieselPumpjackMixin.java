package io.github.pirut.compat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.pirut.compat.EarthCompat;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "com.jesz.createdieselgenerators.content.pumpjack.PumpjackHoleBlockEntity", remap = false)
public abstract class DieselPumpjackMixin {
    @Unique
    private static final ResourceLocation PIRUTCOMPAT_OIL_DEPOSIT =
        ResourceLocation.fromNamespaceAndPath("createdieselgenerators", "oil_deposit");

    @WrapOperation(
        method = "tick()V",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;getMinBuildHeight()I"),
        require = 0
    )
    private int pirutcompat$minBuildHeight(Level level, Operation<Integer> original) {
        return EarthCompat.isEarth(level) ? EarthCompat.minY(level) : original.call(level);
    }

    @WrapOperation(
        method = "tick()V",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/state/BlockState;is(Lnet/minecraft/tags/TagKey;)Z"),
        require = 0
    )
    private boolean pirutcompat$earthOilDeposit(
        BlockState state,
        TagKey<Block> tag,
        Operation<Boolean> original,
        @Local(ordinal = 0) int pipeLength
    ) {
        if (original.call(state, tag)) {
            return true;
        }
        if (!PIRUTCOMPAT_OIL_DEPOSIT.equals(tag.location())) {
            return false;
        }
        Level level = ((BlockEntity) (Object) this).getLevel();
        if (!EarthCompat.isEarth(level)) {
            return false;
        }
        // On Earth, real bedrock lies at Y = -16384; deepslate begins ~64 blocks below valley
        // floor, and deep mountains have solid base stone for hundreds of blocks.
        if (state.is(Blocks.DEEPSLATE)) {
            return true;
        }
        return pipeLength >= 65 && state.is(BlockTags.BASE_STONE_OVERWORLD);
    }
}
