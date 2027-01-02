package io.github.pirut.clamorworks.demo;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.core.Category;
import io.github.pirut.clamorworks.core.Recipe;
import io.github.pirut.clamorworks.core.Recipes;
import io.github.pirut.clamorworks.core.heat.Reactor;
import io.github.pirut.clamorworks.machine.MachineBlockEntity;
import io.github.pirut.clamorworks.world.Builder;
import java.util.List;
import java.util.Random;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;

/**
 * Whether every kind of block with settings takes them from a plan or the paste key and hands the same ones out again; and whether it
 * shrugs off a tag that makes no sense. Puts one block after the other on a free spot of five by five and takes it away again.
 */
final class Keeps {
    private static final List<String> KEYS = List.of("recipe", "filter", "drive", "shut", "mode", "name", "color", "limit", "pipes", "first_out", "filter_out", "first_in", "cut", "tied");

    private final ServerLevel level;
    private final BlockPos at;
    /** What went wrong, by block; "" if nothing did. */
    private final StringBuilder wrong = new StringBuilder();
    private int tried;

    Keeps(ServerLevel level, BlockPos at) {
        this.level = level;
        this.at = at;
    }

    /** "8_kinds" if all is well, else the blocks that failed. */
    String run() {
        CompoundTag gold = ModItems.stack("minecraft:gold_ingot", 1).save(level.registryAccess()) instanceof CompoundTag t ? t : new CompoundTag();
        // Known from the start, so research doesn't matter
        Recipe plain = Recipes.all().stream().filter(r -> r.category() == Category.CRAFT && r.tech() == null && r.in().size() <= 2 && r.out().size() == 1).findFirst().orElse(null);
        if (plain != null) same("stone_fabricator", t -> t.putString("recipe", plain.id()));
        same("pump", t -> t.putBoolean("shut", true));
        same("ember_reactor", t -> t.putByte("drive", (byte) 2));
        same("quick_arm", t -> t.put("filter", gold.copy()));
        same("iron_divider", t -> {
            t.put("filter", gold.copy());
            t.putByte("first_out", (byte) 1);
            t.putByte("filter_out", (byte) 2);
            t.putByte("first_in", (byte) 0);
        });
        same("station_post", t -> {
            t.putString("name", "Keeps");
            t.putByte("color", (byte) 4);
            t.putByte("limit", (byte) 3);
            t.putByte("pipes", (byte) 1);
        });
        same("long_gun", t -> t.putByte("mode", (byte) 2));
        same("line_post", t -> t.putLongArray("cut", new long[] {BlockPos.asLong(3, 0, 1)}));
        // Nothing hidden on an arm without a slot for it
        check("swing_arm", b -> {
            CompoundTag t = new CompoundTag(), now = new CompoundTag();
            t.put("filter", gold.copy());
            b.pasteSettings(t, Mirror.NONE, Rotation.NONE);
            b.copySettings(now);
            if (!now.isEmpty()) fail("swing_arm");
        });
        // Nobody else's plan sets a reactor to crack
        check("ember_reactor", b -> {
            CompoundTag t = new CompoundTag(), now = new CompoundTag();
            t.putByte("drive", (byte) Reactor.DRIVES);
            b.pasteSettings(t, Mirror.NONE, Rotation.NONE);
            b.copySettings(now);
            if (now.getByte("drive") > Reactor.GENTLE) fail("drive");
        });
        return wrong.isEmpty() ? tried + "_kinds" : wrong.toString();
    }

    boolean fine() {
        return wrong.isEmpty();
    }

    private void fail(String what) {
        wrong.append(wrong.isEmpty() ? "" : ",").append(what);
    }

    private void same(String id, Consumer<CompoundTag> with) {
        check(id, b -> {
            tried++;
            CompoundTag want = new CompoundTag(), got = new CompoundTag();
            with.accept(want);
            b.pasteSettings(want.copy(), Mirror.NONE, Rotation.NONE);
            b.copySettings(got);
            if (!want.equals(got)) fail(id);
            Random r = new Random(id.hashCode());
            for (int i = 0; i < 80; i++) b.pasteSettings(junk(r, gold(want)), i % 3 == 0 ? Mirror.FRONT_BACK : Mirror.NONE, Rotation.values()[i % 4]);
            // And is as good as before
            b.pasteSettings(want.copy(), Mirror.NONE, Rotation.NONE);
            got = new CompoundTag();
            b.copySettings(got);
            if (!want.equals(got)) fail(id + "_after_junk");
        });
    }

    private static CompoundTag gold(CompoundTag want) {
        return want.getCompound("filter");
    }

    /** Right keys, wrong things in them. */
    private static CompoundTag junk(Random r, CompoundTag item) {
        CompoundTag t = new CompoundTag();
        for (String k : KEYS) {
            switch (r.nextInt(7)) {
                case 0 -> t.putByte(k, (byte) r.nextInt());
                case 1 -> t.putInt(k, r.nextInt());
                case 2 -> t.putString(k, r.nextBoolean() ? "minecraft:nothing_of_the_kind" : "\u00a7k x ".repeat(r.nextInt(60)));
                case 3 -> {
                    CompoundTag broken = item.copy();
                    broken.putString(r.nextBoolean() ? "id" : "count", "no such thing");
                    t.put(k, broken);
                }
                case 4 -> t.putDouble(k, Double.NaN);
                default -> {
                }
            }
        }
        return t;
    }

    private void check(String id, Consumer<Builder> with) {
        try {
            level.setBlock(at, Part.block(id).defaultBlockState(), Block.UPDATE_ALL);
            if (level.getBlockEntity(at) instanceof Builder b) with.accept(b);
            else fail(id + "_keeps_nothing");
            // Else it would work, or drop, what the junk left in it
            if (level.getBlockEntity(at) instanceof MachineBlockEntity m) m.clearContent();
        } catch (RuntimeException e) {
            Clamorworks.LOG.error("Settings of {}", id, e);
            fail(id + "_" + e.getClass().getSimpleName());
        } finally {
            level.setBlock(at, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
    }
}
