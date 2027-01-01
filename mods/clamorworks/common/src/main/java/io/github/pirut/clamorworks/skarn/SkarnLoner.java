package io.github.pirut.clamorworks.skarn;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;

/**
 * One that goes its own way: it stands in the crowd like a rock, and turrets and blasts find it like any other, but the swarm neither walks it nor
 * thinks for it. Spires are such, and the giant of the Nether.
 */
public abstract class SkarnLoner extends SkarnEntity {
    protected SkarnLoner(EntityType<? extends SkarnLoner> type, Level level) {
        super(type, level);
    }

    /** Every tick, when the others have moved. {@link #strikeStep} is there for those who strike as others do. */
    public abstract void stand(ServerLevel level, Swarm swarm, long now);

    @Override
    void land(ServerLevel level) {}

    /** It goes where it will. */
    @Override
    public void march(BlockPos target) {}

    /** It takes more than that. */
    @Override
    public void topple(int ticks) {}

    /**
     * A blow at a block: it shows cracks, breaks when it has had enough, drones put it back, and the others know of the new way through. Returns
     * whether it broke.
     */
    protected final boolean smash(ServerLevel level, BlockPos pos, float damage) {
        return world(level).swarm().dig(pos, damage, this);
    }

    /** Players who can be fought: alive, and neither in creative nor watching. */
    protected final List<ServerPlayer> people(ServerLevel level) {
        return world(level).swarm().players();
    }
}
