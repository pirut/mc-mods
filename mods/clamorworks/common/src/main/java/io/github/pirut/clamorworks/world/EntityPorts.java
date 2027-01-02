package io.github.pirut.clamorworks.world;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

/**
 * Things an arm can reach into that are no blocks: train cars, vanilla minecarts with a chest. {@code logistics.Ports} asks here
 * when the block at a position has nothing to offer. A finder must be quick: waiting arms ask every tick or two.
 */
public final class EntityPorts {
    public interface Finder {
        /** What stands at this block position right now and can be loaded; null if nothing does. Moving things don't count. */
        @Nullable
        ItemPort at(Level level, BlockPos pos);
    }

    private static final List<Finder> FINDERS = new CopyOnWriteArrayList<>();

    /** Call once, from a content class's init. */
    public static void add(Finder finder) {
        FINDERS.add(finder);
    }

    /** The first finder's answer that isn't null. */
    @Nullable
    public static ItemPort at(Level level, BlockPos pos) {
        for (Finder f : FINDERS) {
            ItemPort port = f.at(level, pos);
            if (port != null) return port;
        }
        return null;
    }

    private EntityPorts() {}
}
