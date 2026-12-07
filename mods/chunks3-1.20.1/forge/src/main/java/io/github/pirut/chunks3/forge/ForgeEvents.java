package io.github.pirut.chunks3.forge;

import io.github.pirut.chunks3.Cubic;
import io.github.pirut.chunks3.CubicEvents;
import io.github.pirut.chunks3.CubicPoiClaims;
import io.github.pirut.chunks3.CubicSpawns;
import io.github.pirut.chunks3.compat.PortalReturn;
import io.github.pirut.chunks3.compat.axiom.AxiomCubes;
import io.github.pirut.chunks3.platform.Loader;
import io.github.pirut.chunks3.portal.CubicTravel;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityTravelToDimensionEvent;
import net.minecraftforge.event.entity.SpawnPlacementRegisterEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Forge's events, on both sides, handed to the engine. Where Forge 1.20.1 has no event the 1.21.1 build uses, a mixin
 * in {@code io.github.pirut.chunks3.forge.mixin} stands in (the respawn position: {@code PlayerListRespawnMixin}).
 */
@Mod.EventBusSubscriber(modid = Cubic.MOD_ID)
public final class ForgeEvents {
    private ForgeEvents() {}

    /** Setup and registration, on the mod's own event bus. */
    @Mod.EventBusSubscriber(modid = Cubic.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD)
    public static final class Setup {
        private Setup() {}

        @SubscribeEvent public static void placements(SpawnPlacementRegisterEvent event) {
            CubicSpawns.placements(new CubicSpawns.Rules() {
                @Override public <T extends Entity> void or(EntityType<T> type, SpawnPlacements.SpawnPredicate<T> rule) {
                    event.register(type, rule, SpawnPlacementRegisterEvent.Operation.OR);
                }
            });
        }
    }

    /** The world's Cubic-type dimensions are adopted before its levels load, and dropped when it stops. */
    @SubscribeEvent public static void starting(ServerAboutToStartEvent event) {
        Cubic.adopt(event.getServer().registryAccess().registryOrThrow(Registries.LEVEL_STEM));
    }
    @SubscribeEvent public static void stopped(ServerStoppedEvent event) { Cubic.adopt(java.util.List.of()); }

    @SubscribeEvent public static void load(LevelEvent.Load event) { CubicEvents.load(event.getLevel()); }
    @SubscribeEvent public static void save(LevelEvent.Save event) { CubicEvents.save(event.getLevel()); }
    @SubscribeEvent public static void unload(LevelEvent.Unload event) { CubicEvents.unload(event.getLevel()); }
    @SubscribeEvent public static void stopping(ServerStoppingEvent event) { CubicEvents.stopping(event.getServer()); }

    @SubscribeEvent public static void levelTick(TickEvent.LevelTickEvent event) {
        if (event.phase == TickEvent.Phase.END) CubicEvents.tick(event.level);
    }

    @SubscribeEvent public static void join(EntityJoinLevelEvent event) {
        if (event.loadedFromDisk()) CubicPoiClaims.join(event.getEntity(), event.getLevel());
    }

    @SubscribeEvent public static void travel(EntityTravelToDimensionEvent event) {
        if (PortalReturn.fallFromAether(event.getEntity(), event.getDimension())) event.setCanceled(true);
    }

    @SubscribeEvent public static void commands(RegisterCommandsEvent event) { CubicEvents.commands(event.getDispatcher()); }

    private static final boolean AXIOM = Loader.INSTANCE.hasMod("axiom");

    /** Axiom (through Sinytra Connector) edits cubes in batches: its server-side changes go out once a tick. */
    @SubscribeEvent public static void serverTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END && AXIOM) AxiomCubes.flush(false);
    }

    @SubscribeEvent public static void changedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) CubicTravel.changedDimension(player, event.getFrom(), event.getTo());
    }
}
