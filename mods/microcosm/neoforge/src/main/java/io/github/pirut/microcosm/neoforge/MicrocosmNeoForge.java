package io.github.pirut.microcosm.neoforge;

import io.github.pirut.microcosm.GliderItem;
import io.github.pirut.microcosm.Microcosm;
import io.github.pirut.microcosm.ShrinkRayItem;
import io.github.pirut.microcosm.Shrinking;
import net.minecraft.world.item.CreativeModeTabs;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

@Mod(Microcosm.MOD_ID)
public final class MicrocosmNeoForge {
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(Microcosm.MOD_ID);
    public static final DeferredItem<ShrinkRayItem> SHRINK_RAY = ITEMS.registerItem("shrink_ray", ShrinkRayItem::new);
    public static final DeferredItem<GliderItem> GLIDER = ITEMS.registerItem("dandelion_glider", GliderItem::new);

    public MicrocosmNeoForge(IEventBus modBus) {
        ITEMS.register(modBus);
        modBus.addListener(BuildCreativeModeTabContentsEvent.class, event -> {
            if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) {
                event.accept(SHRINK_RAY.get());
                event.accept(GLIDER.get());
            }
        });
        NeoForge.EVENT_BUS.addListener(ServerTickEvent.Post.class, event -> Shrinking.tick(event.getServer()));
        if (FMLEnvironment.dist == Dist.CLIENT) MicrocosmNeoForgeClient.init();
        Microcosm.init("neoforge");
    }
}
