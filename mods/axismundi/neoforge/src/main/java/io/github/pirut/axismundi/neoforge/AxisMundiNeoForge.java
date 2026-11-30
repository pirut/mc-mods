package io.github.pirut.axismundi.neoforge;

import io.github.pirut.axismundi.AxisMundi;
import io.github.pirut.axismundi.SpawnReady;
import io.github.pirut.axismundi.client.AxisFirstDisplay;
import net.minecraft.network.codec.StreamCodec;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

@Mod(AxisMundi.MOD_ID)
public final class AxisMundiNeoForge {
    public AxisMundiNeoForge(IEventBus bus) {
        bus.addListener((RegisterPayloadHandlersEvent event) -> event.registrar("1")
                .playToClient(SpawnReady.TYPE, StreamCodec.unit(SpawnReady.INSTANCE),
                        (payload, context) -> AxisFirstDisplay.landed(context.listener())));
        AxisMundi.init("neoforge");
    }
}
