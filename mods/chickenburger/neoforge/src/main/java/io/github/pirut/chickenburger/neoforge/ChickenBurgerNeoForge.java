package io.github.pirut.chickenburger.neoforge;

import io.github.pirut.chickenburger.ChickenBurger;
import io.github.pirut.chickenburger.ChickenBurgerItem;
import net.minecraft.core.registries.Registries;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.item.CreativeModeTabs;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

@Mod(ChickenBurger.MOD_ID)
public final class ChickenBurgerNeoForge {
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(ChickenBurger.MOD_ID);
    public static final DeferredItem<ChickenBurgerItem> CHICKEN_BURGER = ITEMS.register("chicken_burger", ChickenBurgerItem::new);

    private static final DeferredRegister<SoundEvent> SOUNDS = DeferredRegister.create(Registries.SOUND_EVENT, ChickenBurger.MOD_ID);

    static {
        SOUNDS.register("chicken_burgah", () -> ChickenBurger.CHICKEN_BURGAH);
    }

    public ChickenBurgerNeoForge(IEventBus modBus) {
        ITEMS.register(modBus);
        SOUNDS.register(modBus);
        modBus.addListener(BuildCreativeModeTabContentsEvent.class, e -> {
            if (e.getTabKey() == CreativeModeTabs.FOOD_AND_DRINKS) e.accept(CHICKEN_BURGER.get());
        });
    }
}
