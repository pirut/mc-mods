package io.github.pirut.clamorworks.neoforge;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.Platform;
import io.github.pirut.clamorworks.Reg;
import io.github.pirut.clamorworks.skarn.SkarnContent;
import io.github.pirut.clamorworks.world.BlockUse;
import net.minecraft.core.Registry;
import net.minecraft.world.InteractionResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.registries.RegisterEvent;

/** NeoForge fires RegisterEvent once per registry, in an order where blocks come before items and block entities. */
@Mod(Clamorworks.MOD_ID)
public final class ClamorworksNeoForge {
    public ClamorworksNeoForge(IEventBus modBus, Dist dist, ModContainer container) {
        Platform.Holder.instance = new NeoForgePlatform();
        Clamorworks.init();
        NeoForgePipes.init(modBus);
        modBus.addListener((RegisterEvent e) -> {
            for (Reg<?> r : Reg.in(e.getRegistryKey())) register(e.getRegistry(), r);
        });
        modBus.addListener((EntityAttributeCreationEvent e) -> SkarnContent.attributes((type, builder) -> e.put(type, builder.build())));
        NeoForge.EVENT_BUS.addListener((PlayerInteractEvent.RightClickBlock e) -> {
            InteractionResult result = BlockUse.click(e.getEntity(), e.getHand(), e.getHitVec());
            if (result == InteractionResult.PASS) return;
            e.setCanceled(true);
            e.setCancellationResult(result);
        });
        if (dist.isClient()) ClamorworksNeoForgeClient.init(modBus, container);
    }

    /** {@link Reg} keeps each thing under the key of its own registry, so the cast is safe. */
    @SuppressWarnings("unchecked")
    private static <T> void register(Registry<T> registry, Reg<?> r) {
        Registry.register(registry, r.id, (T) r.create());
    }
}
