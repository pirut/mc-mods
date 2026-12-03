package io.github.pirut.biblestudy.neoforge;

import io.github.pirut.biblestudy.BibleItem;
import io.github.pirut.biblestudy.BibleStudy;
import io.github.pirut.biblestudy.client.BibleClient;
import net.minecraft.world.item.CreativeModeTabs;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

@Mod(BibleStudy.MOD_ID)
public final class BibleStudyNeoForge {
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(BibleStudy.MOD_ID);
    public static final DeferredItem<BibleItem> BIBLE = ITEMS.register("bible", BibleItem::new);

    public BibleStudyNeoForge(IEventBus modBus) {
        ITEMS.register(modBus);
        modBus.addListener(BuildCreativeModeTabContentsEvent.class, e -> {
            if (e.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) e.accept(BIBLE.get());
        });
        if (FMLEnvironment.dist == Dist.CLIENT) Client.init();
    }

    private static final class Client {
        static void init() {
            BibleClient.init();
        }
    }
}
