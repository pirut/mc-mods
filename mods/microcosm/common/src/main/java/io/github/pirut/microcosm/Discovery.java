package io.github.pirut.microcosm;

import com.google.common.collect.MapMaker;
import io.github.pirut.chunks3.CubeWorld;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.microcosm.gen.Cells;
import io.github.pirut.microcosm.gen.MicroGenerator;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.ChatFormatting;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Private travel sounds, landscape names and vanilla advancements. Run after Shrinking on both loaders. */
public final class Discovery {
    // Weak keys use identity. A replacement player may have the same entity ID after respawn.
    private static final Map<ServerPlayer, Discovery> ACTIVE = new MapMaker().weakKeys().makeMap();
    private record Placement(BlockPos pos, BlockState state) {}
    @Nullable private Placement placement;
    private final DiscoveryTrail trail = new DiscoveryTrail();

    private Discovery() {}

    public static void tick(MinecraftServer server) {
        MicroGenerator generator = Microcosm.generator(server.overworld());
        if (generator == null) {
            ACTIVE.clear();
            return;
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.level() != generator.level() || !player.isAlive() || player.isSpectator()) {
                ACTIVE.remove(player);
                continue;
            }
            Discovery visit = ACTIVE.get(player);
            if (visit != null && visit.placement != null) visit.confirmPlacement(player);
            if (Shrinking.onTrip(player)) continue;
            Slots.Slot slot = slotOf(player, generator);
            if (slot == null) {
                if (visit != null) ACTIVE.remove(player);
                continue;
            }
            ACTIVE.computeIfAbsent(player, p -> new Discovery()).explore(player, generator, slot);
        }
    }

    private static @Nullable Slots.Slot slotOf(ServerPlayer player, MicroGenerator generator) {
        if (!Shrinking.inside(player)) return null;
        return DiscoveryTrail.slotAt(generator.slots(), player.getBlockX(), player.getBlockY(), player.getBlockZ());
    }

    /** Only a completed change of size counts. Crossings and recovery teleports can also end a trip. */
    static void arrived(ServerPlayer player, boolean grew) {
        if (player.isSpectator()) return;
        if (grew) {
            chime(player, 1.5F);
            award(player, "return");
        } else {
            chime(player, 0.75F);
            award(player, "root");
            AdvancementHolder back = player.server.getAdvancements().get(Microcosm.id("return"));
            if (back != null && player.getAdvancements().getOrStartProgress(back).isDone()) award(player, "revisit");
        }
    }

    /** A pause while terrain loads must not repeat a note. */
    static void travel(ServerPlayer player, float previous, float scale) {
        if (player.isSpectator()) return;
        if (previous > 1 / 4F && scale <= 1 / 4F) chime(player, 1.5F);
        else if (previous < 1 / 32F && scale >= 1 / 32F) chime(player, 0.75F);
        else if (previous > 1 / 32F && scale <= 1 / 32F || previous < 1 / 4F && scale >= 1 / 4F) chime(player, 1.0F);
    }

    private static void chime(ServerPlayer player, float pitch) {
        if (Extras.SMALL_SOUNDS.on()) player.playNotifySound(SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.28F, pitch);
    }

    static void prompt(ServerPlayer player) {
        Discovery visit = ACTIVE.get(player);
        if (visit != null) visit.trail.prompt();
    }

    static void journalOpened(ServerPlayer player) {
        Discovery visit = ACTIVE.get(player);
        if (visit != null) visit.trail.dismissGear();
    }

    /** Reuse the regular survey. Opening a journal never samples terrain or assigns a slot. */
    static @Nullable String current(ServerPlayer player) {
        Discovery visit = ACTIVE.get(player);
        if (visit == null || !player.isAlive() || player.isSpectator() || Shrinking.onTrip(player)) return null;
        MicroGenerator generator = Microcosm.generator(player.serverLevel());
        return generator != null && slotOf(player, generator) != null ? visit.trail.settled() : null;
    }

    private void explore(ServerPlayer player, MicroGenerator generator, Slots.Slot slot) {
        if (player.tickCount % DiscoveryTrail.SAMPLE_TICKS != 0) return;
        Cells.Cell cell = ground(generator.terrain().cells(), slot, player.getBlockX(), player.getBlockY(), player.getBlockZ());
        String name = cell == null ? null : landscape(cell);
        if (trail.sample(name)) award(player, "landscapes");
        String surveyed = trail.survey(player.hasEffect(MobEffects.FIRE_RESISTANCE));
        if (surveyed != null) FieldJournal.record(player, surveyed, trail);
        // The countdown owns the action bar while the player holds the rescue gesture.
        if (Shrinking.escaping(player)) return;
        DiscoveryTrail.Cue cue = trail.cue(LostRay.survival(player), LostRay.hasRay(player));
        switch (cue) {
            case NONE -> {}
            case RESCUE -> player.displayClientMessage(Component.translatable("microcosm.discovery.rescue"), true);
            case ARRIVAL, LANDSCAPE -> {
                if (cell == null) return;
                String key = cue == DiscoveryTrail.Cue.ARRIVAL ? "microcosm.discovery.arrival" : "microcosm.discovery.landscape";
                player.displayClientMessage(Component.translatable(key,
                        Component.translatable("microcosm.landscape." + name).withStyle(ChatFormatting.AQUA),
                        cell.original().getName()), true);
            }
            case GEAR -> {
                if (player.isHolding(stack -> stack.getItem() instanceof ShrinkRayItem ray
                        && !player.getCooldowns().isOnCooldown(ray))) {
                    player.displayClientMessage(Component.translatable("microcosm.discovery.gear"), true);
                }
            }
            case HIGH_LIFT, MAX_LIFT, PRISM_WAKE -> {
                String key = "microcosm.discovery." + cue.name().toLowerCase(java.util.Locale.ROOT);
                player.displayClientMessage(Component.translatable(key).withStyle(ChatFormatting.GOLD), true);
                chime(player, 1.75F);
            }
        }
    }

    /** Feet may be just over the cell boundary or among tall plants. Never scan down an entire column of sky. */
    static @Nullable Cells.Cell ground(Cells cells, Slots.Slot slot, int x, int y, int z) {
        int nx = slot.normalX(x), ny = slot.normalY(y), nz = slot.normalZ(z);
        for (int down = 0; down <= 2; down++) {
            Cells.Cell cell = cells.at(nx, ny - down, nz);
            if (cell.kind() != Cells.Kind.AIR && cell.kind() != Cells.Kind.PLANT) return cell;
        }
        return null;
    }

    static String landscape(Cells.Cell cell) {
        if (cell.kind() == Cells.Kind.FLUID) return cell.bulk().is(Blocks.LAVA) ? "lava" : "water";
        if (cell.kind() == Cells.Kind.SHAPED) return "terraces";
        if (cell.hollow()) return "canopy";
        return cell.profile().name();
    }

    static void placed(ServerPlayer player, MicroGenerator generator, BlockPos pos, BlockState state) {
        if (player.level() != generator.level() || !player.isAlive() || player.isSpectator()
                || Shrinking.onTrip(player) || slotOf(player, generator) == null) return;
        Discovery visit = ACTIVE.computeIfAbsent(player, p -> new Discovery());
        visit.placement = new Placement(pos.immutable(), state);
    }

    /** NeoForge can still roll a successful BlockItem.place back. Check once at tick end, without loading a cube. */
    private void confirmPlacement(ServerPlayer player) {
        Placement placed = placement;
        placement = null;
        CubeWorld world = CubicLevel.of(player.level());
        if (world != null && world.isLoaded(placed.pos) && world.getBlockState(placed.pos) == placed.state) award(player, "build");
    }

    /** Look up the current data pack each time. A pack may remove or replace any of these. */
    private static void award(ServerPlayer player, String path) {
        AdvancementHolder advancement = player.server.getAdvancements().get(Microcosm.id(path));
        if (advancement != null) player.getAdvancements().award(advancement, "discovered");
    }
}
