package io.github.pirut.compat.mixin;

import com.sk89q.worldedit.registry.state.Property;
import com.sk89q.worldedit.world.block.BlockState;
import com.sk89q.worldedit.world.block.BlockType;
import java.util.Map;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Invoker;

/** WorldEdit 7.3.8's package-private and private {@code BlockState} members used by {@link WorldEditStateMapMixin}. */
@Pseudo
@Mixin(targets = "com.sk89q.worldedit.world.block.BlockState", remap = false)
public interface WorldEditBlockStateInvoker {
    @Invoker(value = "<init>", remap = false)
    static BlockState pirutcompat$create(BlockType blockType) {
        throw new AssertionError();
    }

    @Invoker(value = "setState", remap = false)
    BlockState pirutcompat$setState(Property<?> property, Object value);

    @Invoker(value = "withValue", remap = false)
    Map<Property<?>, Object> pirutcompat$withValue(Property<?> property, Object value);
}
