package io.github.pirut.chunks3.compat;

import io.github.pirut.chunks3.Cubic;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/** Client side of Physics Mod's support in the cubic world. */
public final class PhysicsModCompat {
    private PhysicsModCompat() {}

    /** Whether the client is in a cubic world. */
    public static boolean inCubicWorld() {
        var level = Minecraft.getInstance().level;
        return cubic(level == null ? null : level.dimension());
    }

    static boolean cubic(@Nullable ResourceKey<Level> dimension) { return Cubic.isCubic(dimension); }
}
