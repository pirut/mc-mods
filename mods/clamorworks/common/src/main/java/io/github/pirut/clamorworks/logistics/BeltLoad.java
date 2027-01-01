package io.github.pirut.clamorworks.logistics;

import io.github.pirut.clamorworks.core.belt.BeltGraph;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;

/** What lies on one belt cell, apart from the graph: on its way to or from disk, the network, or a new block. */
final class BeltLoad {
    static final BeltLoad NONE = new BeltLoad(0);

    /** {@link BeltGraph.Cell#phase}. */
    final int phase;
    /** Per lane, furthest along first. */
    final int[][] pos = {new int[0], new int[0]};
    final List<List<ItemStack>> items = List.of(new ArrayList<>(), new ArrayList<>());

    private BeltLoad(int phase) {
        this.phase = phase;
    }

    boolean isEmpty() {
        return phase == 0 && pos[0].length + pos[1].length == 0;
    }

    static BeltLoad of(BeltGraph.Cell<ItemStack> cell) {
        if (cell.count(0) + cell.count(1) == 0 && cell.phase() == 0) return NONE;
        BeltLoad out = new BeltLoad(cell.phase());
        for (int lane = 0; lane < 2; lane++) {
            out.pos[lane] = new int[cell.count(lane)];
            for (int i = 0; i < out.pos[lane].length; i++) {
                out.pos[lane][i] = cell.pos(lane, i);
                out.items.get(lane).add(cell.item(lane, i));
            }
        }
        return out;
    }

    void into(BeltGraph.Cell<ItemStack> cell) {
        for (int lane = 0; lane < 2; lane++) cell.set(lane, pos[lane], items.get(lane));
        if (cell.phase() != phase) cell.phase(phase);
    }

    // ------------------------------------------------------------------ disk and chunk packets

    /** Each different stack once, then {phase, items in lane 0, and per item: stack number << 16 | position}. */
    CompoundTag save(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        List<ItemStack> kinds = new ArrayList<>();
        ListTag saved = new ListTag();
        int[] data = new int[2 + pos[0].length + pos[1].length];
        data[0] = phase;
        data[1] = pos[0].length;
        int at = 2;
        for (int lane = 0; lane < 2; lane++) {
            for (int i = 0; i < pos[lane].length; i++) {
                ItemStack s = items.get(lane).get(i);
                int k = 0;
                while (k < kinds.size() && !ItemStack.isSameItemSameComponents(kinds.get(k), s)) k++;
                if (k == kinds.size()) {
                    kinds.add(s);
                    saved.add(s.save(registries));
                }
                data[at++] = k << 16 | pos[lane][i];
            }
        }
        tag.put("items", saved);
        tag.putIntArray("at", data);
        return tag;
    }

    static BeltLoad load(CompoundTag tag, HolderLookup.Provider registries) {
        int[] data = tag.getIntArray("at");
        if (data.length < 2) return NONE;
        ListTag saved = tag.getList("items", Tag.TAG_COMPOUND);
        List<ItemStack> kinds = new ArrayList<>();
        for (int i = 0; i < saved.size(); i++) kinds.add(ItemStack.parseOptional(registries, saved.getCompound(i)));
        return read(data[0], data[1], data, 2, data.length - 2, kinds);
    }

    /** @param kinds what the stack numbers mean; items that no longer exist are left out */
    static BeltLoad read(int phase, int inLane0, int[] data, int from, int count, List<ItemStack> kinds) {
        BeltLoad out = new BeltLoad(phase);
        for (int lane = 0; lane < 2; lane++) {
            int a = lane == 0 ? from : from + inLane0, b = lane == 0 ? from + inLane0 : from + count;
            int[] p = new int[Math.max(0, b - a)];
            int n = 0;
            for (int i = a; i < b; i++) {
                int k = data[i] >>> 16;
                if (k >= kinds.size() || kinds.get(k).isEmpty()) continue;
                p[n++] = data[i] & 0xFFFF;
                out.items.get(lane).add(kinds.get(k).copyWithCount(1));
            }
            out.pos[lane] = n == p.length ? p : java.util.Arrays.copyOf(p, n);
        }
        return out;
    }
}
