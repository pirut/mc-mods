package io.github.pirut.chunks3.mixin;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.server.level.DistanceManager;
import net.minecraft.server.level.Ticket;
import net.minecraft.util.SortedArraySet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** A level's chunk tickets by chunk, which {@link io.github.pirut.chunks3.ChunkTickets} turns into cube holds in the Earth. */
@Mixin(DistanceManager.class)
public interface DistanceManagerAccess {
    @Accessor("tickets")
    Long2ObjectOpenHashMap<SortedArraySet<Ticket<?>>> chunks3$tickets();
}
