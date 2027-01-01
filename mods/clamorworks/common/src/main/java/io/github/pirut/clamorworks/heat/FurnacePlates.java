package io.github.pirut.clamorworks.heat;

import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.core.plate.Plate;
import io.github.pirut.clamorworks.machine.Txt;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.BlockHitResult;

/**
 * One Swift plate on a furnace, blast furnace or smoker: it burns and smelts that much faster. Use the plate on the furnace; the spanner takes it
 * off again. The furnace knows nothing of it: this keeps where the plates are and gives those furnaces extra ticks.
 */
public final class FurnacePlates extends SavedData {
    private static final String NAME = "clamorworks_furnace_plates";

    private static final class Fitted {
        final BlockPos pos;
        final Plate plate;
        /** Part of an extra tick saved up. */
        double owed;

        Fitted(BlockPos pos, Plate plate) {
            this.pos = pos;
            this.plate = plate;
        }
    }

    private final Long2ObjectOpenHashMap<Fitted> fitted = new Long2ObjectOpenHashMap<>();

    private static FurnacePlates of(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(new SavedData.Factory<>(FurnacePlates::new, FurnacePlates::load, DataFixTypes.LEVEL), NAME);
    }

    // ------------------------------------------------------------------ by hand

    /** {@link io.github.pirut.clamorworks.world.BlockUse}: a plate on a furnace, or the spanner on one that may have a plate. */
    static boolean use(Player player, InteractionHand hand, BlockHitResult hit) {
        ItemStack held = player.getItemInHand(hand);
        Plate plate = Plates.of(held);
        boolean spanner = held.is(ModItems.SPANNER.get());
        if (plate == null && !spanner) return false;
        Level level = player.level();
        BlockPos pos = hit.getBlockPos();
        if (!(level.getBlockEntity(pos) instanceof AbstractFurnaceBlockEntity) || !player.mayBuild() || !level.mayInteract(player, pos)) return false;
        if (!(level instanceof ServerLevel server)) return true;
        FurnacePlates all = of(server);
        Fitted old = all.fitted.get(pos.asLong());
        if (plate != null && plate.mark != Plate.Mark.SWIFT) {
            player.displayClientMessage(Txt.of("furnace.only_swift", "A furnace has no use for this one. Try a Swift plate"), true);
            return true;
        }
        if (plate == null && old == null) {
            player.displayClientMessage(Txt.of("furnace.no_plate", "No plate on it. Use a Swift plate on it to fit one"), true);
            return true;
        }
        if (old != null) {
            all.fitted.remove(pos.asLong());
            player.getInventory().placeItemBackInInventory(ModItems.stack(old.plate.id(), 1));
        }
        Component said;
        if (plate == null) {
            said = Txt.of("furnace.taken", "Took the plate off");
        } else {
            all.fitted.put(pos.asLong(), new Fitted(pos.immutable(), plate));
            held.consume(1, player);
            said = Txt.of("furnace.fitted", "Plate fitted: smelts %s%% faster", Math.round(plate.speed * 100));
        }
        all.setDirty();
        player.displayClientMessage(said, true);
        level.playSound(null, pos, SoundEvents.COPPER_BULB_TURN_ON, SoundSource.BLOCKS, 0.7f, plate == null ? 0.8f : 1.1f);
        return true;
    }

    /** How much faster the furnace here is, in percent; 0 without a plate. */
    public static int faster(ServerLevel level, BlockPos pos) {
        Fitted f = of(level).fitted.get(pos.asLong());
        return f == null ? 0 : (int) Math.round(f.plate.speed * 100);
    }

    // ------------------------------------------------------------------ every tick

    static void tickAll(MinecraftServer server) {
        if (!server.tickRateManager().runsNormally()) return;
        for (ServerLevel level : server.getAllLevels()) {
            FurnacePlates p = of(level);
            if (!p.fitted.isEmpty()) p.tick(level);
        }
    }

    private void tick(ServerLevel level) {
        LongArrayList gone = null;
        for (Fitted f : fitted.values()) {
            // Where blocks don't tick, a furnace doesn't either
            if (!level.shouldTickBlocksAt(f.pos)) continue;
            BlockState state = level.getBlockState(f.pos);
            BlockEntity be = state.hasBlockEntity() ? level.getBlockEntity(f.pos) : null;
            if (!(be instanceof AbstractFurnaceBlockEntity furnace)) {
                if (gone == null) gone = new LongArrayList();
                gone.add(f.pos.asLong());
                continue;
            }
            f.owed += f.plate.speed;
            if (f.owed < 1) continue;
            f.owed -= 1;
            AbstractFurnaceBlockEntity.serverTick(level, f.pos, state, furnace);
            if (level.random.nextInt(24) == 0 && state.hasProperty(BlockStateProperties.LIT) && state.getValue(BlockStateProperties.LIT)) {
                level.sendParticles(ParticleTypes.ELECTRIC_SPARK, f.pos.getX() + 0.5, f.pos.getY() + 1.05, f.pos.getZ() + 0.5, 2, 0.25, 0, 0.25, 0.02);
            }
        }
        if (gone == null) return;
        for (long key : gone) {
            Fitted f = fitted.remove(key);
            Block.popResource(level, f.pos, ModItems.stack(f.plate.id(), 1));
        }
        setDirty();
    }

    // ------------------------------------------------------------------ saving

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Fitted f : fitted.values()) {
            CompoundTag t = new CompoundTag();
            t.putLong("pos", f.pos.asLong());
            t.putString("plate", f.plate.id());
            list.add(t);
        }
        tag.put("fitted", list);
        return tag;
    }

    private static FurnacePlates load(CompoundTag tag, HolderLookup.Provider registries) {
        FurnacePlates p = new FurnacePlates();
        ListTag list = tag.getList("fitted", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag t = list.getCompound(i);
            Plate plate = Plate.byId(t.getString("plate"));
            BlockPos pos = BlockPos.of(t.getLong("pos"));
            if (plate != null) p.fitted.put(pos.asLong(), new Fitted(pos, plate));
        }
        return p;
    }
}
