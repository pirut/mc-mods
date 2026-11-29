package io.github.pirut.chunks3.client;

/**
 * Exposes the retained native allocation capacity of a {@link com.mojang.blaze3d.vertex.ByteBufferBuilder}
 * (implemented via {@code ByteBufferBuilderCapacityMixin} on client runtimes, and optionally by test doubles).
 */
public interface NativeCapacity {
    int chunks3$capacity();
}
