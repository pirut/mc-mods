package io.github.pirut.clamorworks.plan;

import io.github.pirut.clamorworks.core.drone.DroneGrid;
import io.github.pirut.clamorworks.core.plan.Turn;
import io.github.pirut.clamorworks.drone.DroneLevel;
import io.github.pirut.clamorworks.drone.ItemKey;
import io.github.pirut.clamorworks.logistics.Ports;
import io.github.pirut.clamorworks.machine.BigBlock;
import io.github.pirut.clamorworks.machine.MachineBlockEntity;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.Lands;
import io.github.pirut.clamorworks.world.ItemPort;
import io.github.pirut.clamorworks.world.PlateHolder;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.GameMasterBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;

/** Placing, taking down and changing blocks the way the works' builders do it: nothing in them is lost. Server thread, loaded blocks only. */
final class BlockWork {
    // ------------------------------------------------------------------ room

    /** Whether nothing that can't simply be replaced is where this block (all of it) would be. */
    static boolean fits(ServerLevel level, BlockPos pos, BlockState state) {
        if (state.getBlock() instanceof BigBlock big) return BigBlock.fits(level, pos, big.footRadius(), big.footHeight());
        BlockPos second = Parts.second(state, pos);
        // Above the top of the world there is no place for the second half
        return level.getBlockState(pos).canBeReplaced() && (second == null || !Lands.outside(level, second) && level.getBlockState(second).canBeReplaced());
    }

    /** Whether the land a block takes up, and what it touches, is there now: looking further would stop the game until it is. */
    static boolean there(ServerLevel level, BlockPos pos, BlockState state) {
        int r = (state.getBlock() instanceof BigBlock big ? big.footRadius() : 0) + 1;
        for (int x = -r; x <= r; x += 2 * r) for (int z = -r; z <= r; z += 2 * r) if (!Chunks.there(level, pos.offset(x, 0, z))) return false;
        return true;
    }

    /** False for kelp and the like where there is no water for it. */
    static boolean wet(ServerLevel level, BlockPos pos, BlockState state) {
        Fluid needs = Parts.needs(state);
        if (needs == null) return true;
        BlockPos second = Parts.second(state, pos);
        return level.getFluidState(pos).isSourceOfType(needs) && (second == null || level.getFluidState(second).isSourceOfType(needs));
    }

    /** What is in the way of a block: each once, by the position that stands for it. */
    static List<BlockPos> obstacles(ServerLevel level, BlockPos pos, BlockState state) {
        List<BlockPos> out = new ArrayList<>();
        int r = state.getBlock() instanceof BigBlock big ? big.footRadius() : 0, h = state.getBlock() instanceof BigBlock big ? big.footHeight() : 1;
        for (BlockPos p : BlockPos.betweenClosed(pos.offset(-r, 0, -r), pos.offset(r, h - 1, r))) obstacle(level, p, out);
        BlockPos second = Parts.second(state, pos);
        if (second != null) obstacle(level, second, out);
        return out;
    }

    private static void obstacle(ServerLevel level, BlockPos p, List<BlockPos> out) {
        if (level.getBlockState(p).canBeReplaced()) return;
        BlockPos at = Parts.anchor(level, p);
        if (!out.contains(at)) out.add(at);
    }

    /** Not air, water, bedrock or anything else that nobody can break, and nothing that came with the land. */
    static boolean canTakeDown(ServerLevel level, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        return !s.isAir() && !Parts.wild(s) && !(s.getBlock() instanceof LiquidBlock) && !(s.getBlock() instanceof GameMasterBlock) && s.getDestroySpeed(level, pos) >= 0;
    }

    // ------------------------------------------------------------------ building

    /** Call when {@link Ghosts#canBuild} said so. */
    static boolean place(ServerLevel level, BlockPos pos, BlockState state) {
        BlockState s = state;
        if (s.hasProperty(BlockStateProperties.WATERLOGGED)) s = s.setValue(BlockStateProperties.WATERLOGGED, level.getFluidState(pos).getType() == Fluids.WATER);
        // What is two blocks big (doors, beds, tall plants) turns to air when it is asked before its other half is there. It can stand
        // here, or nobody would have come: then it goes down as planned
        BlockState fitted = Block.updateFromNeighbourShapes(s, level, pos);
        if (fitted.is(s.getBlock())) s = fitted;
        if (!level.setBlock(pos, s, Block.UPDATE_ALL)) return false;
        // Doors and beds put their other half down here. Nobody in particular placed it, so blocks that look at who did leave it alone
        s.getBlock().setPlacedBy(level, pos, s, null, new ItemStack(s.getBlock()));
        SoundType sound = s.getSoundType();
        level.playSound(null, pos, sound.getPlaceSound(), SoundSource.BLOCKS, (sound.getVolume() + 1) / 2, sound.getPitch() * 0.8f);
        level.gameEvent(GameEvent.BLOCK_PLACE, pos, GameEvent.Context.of(s));
        return true;
    }

    // ------------------------------------------------------------------ taking down

    /** What builder drones work with: blocks come away whole. */
    static ItemStack carefully(ServerLevel level) {
        ItemStack tool = new ItemStack(Items.DIAMOND_PICKAXE);
        tool.enchant(level.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.SILK_TOUCH), 1);
        return tool;
    }

    /**
     * First what is inside, as much as there is room for, then the block.
     *
     * @return false if it still stands, because there is more in it
     */
    static boolean takeDown(ServerLevel level, BlockPos pos, int room, DroneGrid.Out<ItemKey> out, ItemStack tool) {
        BlockEntity be = level.getBlockEntity(pos);
        int took = empty(level, pos, be, room, out);
        if (took >= room && !empty(level, pos, be)) return false;
        BlockState state = level.getBlockState(pos);
        // Before the block goes: what it drops may hang on what is saved in it
        List<ItemStack> drops = new ArrayList<>(Block.getDrops(state, level, pos, be, null, tool));
        BlockPos second = Parts.second(state, pos);
        if (second != null && level.getBlockState(second).is(state.getBlock())) {
            // One half of a door or bed drops it all, and it depends on the thing which one
            drops.addAll(Block.getDrops(level.getBlockState(second), level, second, null, null, tool));
            level.setBlock(second, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS);
        }
        ItemStack tag = DroneLevel.of(level).peel(pos);
        if (!tag.isEmpty()) out.add(ItemKey.of(tag), 1);
        for (ItemStack s : drops) if (!s.isEmpty()) out.add(ItemKey.of(s), s.getCount());
        level.destroyBlock(pos, false);
        return true;
    }

    /** Items in something that is being taken down. For what doesn't say, as much as fits into most such things. */
    static long inside(ServerLevel level, BlockPos pos) {
        BlockEntity be = level.getBlockEntity(pos);
        if (!(be instanceof Container c)) return empty(level, pos, be) ? 0 : 1024;
        long n = 0;
        for (int i = 0; i < c.getContainerSize(); i++) n += c.getItem(i).getCount();
        return n;
    }

    /** A box that keeps its contents when it is broken is taken down as it is. */
    private static boolean keeps(BlockEntity be) {
        return be instanceof ShulkerBoxBlockEntity;
    }

    private static boolean empty(ServerLevel level, BlockPos pos, BlockEntity be) {
        if (be == null || keeps(be)) return true;
        if (be instanceof Container c) return c.isEmpty();
        return !(be instanceof ItemPort p) || p.extract(s -> true, 1, true).isEmpty();
    }

    private static int empty(ServerLevel level, BlockPos pos, BlockEntity be, int room, DroneGrid.Out<ItemKey> out) {
        int took = 0;
        if (be == null || keeps(be)) return 0;
        if (be instanceof Container c) {
            for (int i = 0; i < c.getContainerSize() && took < room; i++) {
                ItemStack s = c.getItem(i).isEmpty() ? ItemStack.EMPTY : c.removeItem(i, room - took);
                if (s.isEmpty()) continue;
                out.add(ItemKey.of(s), s.getCount());
                took += s.getCount();
            }
        } else if (be instanceof ItemPort p) {
            while (took < room) {
                ItemStack s = p.extract(x -> true, room - took, false);
                if (s.isEmpty()) break;
                out.add(ItemKey.of(s), s.getCount());
                took += s.getCount();
            }
        }
        return took;
    }

    // ------------------------------------------------------------------ changing

    /** One block for another of its kind: facing, settings and contents stay. What doesn't fit any more, and the old block, go to {@code out}. */
    static boolean swap(ServerLevel level, BlockPos pos, Block to, DroneGrid.Out<ItemKey> out) {
        // At rest: a furnace that burns would leave a blast furnace lit for good
        BlockState old = level.getBlockState(pos), plain = Parts.plain(old);
        Parts.Cost back = plain == null ? null : Parts.cost(plain);
        if (old.is(to) || back == null) return false;
        if (old.hasProperty(BlockStateProperties.WATERLOGGED)) plain = plain.setValue(BlockStateProperties.WATERLOGGED, old.getValue(BlockStateProperties.WATERLOGGED));
        BlockState now = to.withPropertiesOf(plain);
        if (to instanceof BigBlock a && (!(old.getBlock() instanceof BigBlock b) || a.footRadius() > b.footRadius() || a.footHeight() > b.footHeight())) return false;
        BlockEntity be = level.getBlockEntity(pos);
        CompoundTag settings = Settings.copy(level, pos);
        List<ItemStack> plates = new ArrayList<>();
        if (be instanceof PlateHolder h) {
            for (int i = 0; i < h.plateSlots(); i++) {
                plates.add(h.plate(i));
                h.setPlate(i, ItemStack.EMPTY);
            }
        }
        ItemStack[] slots = null;
        List<ItemStack> loose = new ArrayList<>();
        if (be instanceof Container c) {
            slots = new ItemStack[c.getContainerSize()];
            for (int i = 0; i < slots.length; i++) slots[i] = c.removeItemNoUpdate(i);
        } else if (be instanceof ItemPort p) {
            for (ItemStack s = p.extract(x -> true, 64, false); !s.isEmpty() && loose.size() < 64; s = p.extract(x -> true, 64, false)) loose.add(s);
        }
        boolean did = level.setBlock(pos, now, Block.UPDATE_ALL);
        if (did && settings != null) Settings.paste(level, pos, settings, Turn.NONE);
        BlockEntity after = level.getBlockEntity(pos);
        for (int i = 0; i < plates.size(); i++) {
            if (plates.get(i).isEmpty()) continue;
            if (after instanceof PlateHolder h && i < h.plateSlots()) h.setPlate(i, plates.get(i));
            else out.add(ItemKey.of(plates.get(i)), plates.get(i).getCount());
        }
        if (slots != null) {
            // Slot by slot if it has the same ones; a machine may have more
            boolean alike = after instanceof Container c && c.getContainerSize() == slots.length && !(after instanceof MachineBlockEntity);
            for (int i = 0; i < slots.length; i++) {
                if (slots[i].isEmpty()) continue;
                if (alike) ((Container) after).setItem(i, slots[i]);
                else loose.add(slots[i]);
            }
        }
        ItemPort port = loose.isEmpty() ? null : Ports.at(level, pos);
        for (ItemStack s : loose) {
            ItemStack left = port == null ? s : port.insert(s, 0, 0, false);
            if (!left.isEmpty()) out.add(ItemKey.of(left), left.getCount());
        }
        if (!did) return false;
        out.add(back.item(), back.count());
        SoundType sound = now.getSoundType();
        level.playSound(null, pos, sound.getPlaceSound(), SoundSource.BLOCKS, (sound.getVolume() + 1) / 2, sound.getPitch());
        return true;
    }

    static void sparks(ServerLevel level, BlockPos pos) {
        level.sendParticles(ParticleTypes.WAX_ON, pos.getX() + 0.5, pos.getY() + 0.7, pos.getZ() + 0.5, 6, 0.4, 0.4, 0.4, 0.5);
    }

    private BlockWork() {}
}
