package io.github.pirut.chunks3.mixin;

import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import io.github.pirut.chunks3.client.NativeCapacity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Exposes {@link ByteBufferBuilder}'s native allocation capacity for zoom patch memory budgeting. */
@Mixin(ByteBufferBuilder.class)
abstract class ByteBufferBuilderCapacityMixin implements NativeCapacity {
    @Shadow private int capacity;

    @Override
    public int chunks3$capacity() {
        return capacity;
    }
}
