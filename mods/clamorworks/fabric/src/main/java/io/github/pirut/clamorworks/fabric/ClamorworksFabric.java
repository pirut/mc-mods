package io.github.pirut.clamorworks.fabric;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.Platform;
import io.github.pirut.clamorworks.Reg;
import io.github.pirut.clamorworks.heat.HeatContent;
import io.github.pirut.clamorworks.skarn.SkarnContent;
import io.github.pirut.clamorworks.world.BlockUse;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.biome.v1.BiomeModifications;
import net.fabricmc.fabric.api.biome.v1.BiomeSelectors;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.fabricmc.fabric.api.registry.FuelRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.BiomeTags;

public final class ClamorworksFabric implements ModInitializer {
    /** Things that others are made of come first: an item may come with a component, a block item needs its block, a tab icon its item. */
    private static final List<ResourceKey<? extends Registry<?>>> ORDER = List.of(Registries.DATA_COMPONENT_TYPE, Registries.BLOCK, Registries.ENTITY_TYPE, Registries.ITEM,
            Registries.BLOCK_ENTITY_TYPE, Registries.MENU, Registries.FEATURE, Registries.SOUND_EVENT, Registries.PARTICLE_TYPE,
            Registries.CREATIVE_MODE_TAB);

    @Override
    public void onInitialize() {
        Platform.Holder.instance = new FabricPlatform();
        Clamorworks.init();

        Set<ResourceKey<?>> done = new HashSet<>();
        for (ResourceKey<? extends Registry<?>> key : ORDER) {
            registerAll(BuiltInRegistries.REGISTRY.get(key.location()));
            done.add(key);
        }
        for (Registry<?> registry : BuiltInRegistries.REGISTRY) {
            if (done.add(registry.key())) registerAll(registry);
        }

        FabricPipes.init();
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> BlockUse.click(player, hand, hit));
        FuelRegistry.INSTANCE.add(HeatContent.FUEL_BRICK.get(), HeatContent.FUEL_BRICK_TICKS);
        SkarnContent.attributes(FabricDefaultAttributeRegistry::register);
        for (SkarnContent.Placed p : SkarnContent.placedFeatures()) {
            BiomeModifications.addFeature(BiomeSelectors.foundInOverworld(), p.step(), p.key());
        }
        for (SkarnContent.Placed p : SkarnContent.netherFeatures()) {
            BiomeModifications.addFeature(BiomeSelectors.tag(BiomeTags.IS_NETHER), p.step(), p.key());
        }
    }

    /** {@link Reg} keeps each thing under the key of its own registry, so the cast is safe. */
    @SuppressWarnings("unchecked")
    private static <T> void registerAll(Registry<T> registry) {
        for (Reg<?> r : Reg.in(registry.key())) Registry.register(registry, r.id, (T) r.create());
    }
}
