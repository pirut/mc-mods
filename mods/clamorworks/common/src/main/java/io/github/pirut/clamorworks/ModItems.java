package io.github.pirut.clamorworks;

import io.github.pirut.clamorworks.machine.SpannerItem;
import io.github.pirut.clamorworks.machine.TipItem;
import io.github.pirut.clamorworks.machine.TuningForkItem;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.Rarity;

/** The plain items: parts, ammunition, punch cards and the two tools. Block items and eggs belong to their own areas. */
public final class ModItems {
    /** All of them, in the order of the creative tab. */
    public static final List<Reg<Item>> ITEMS = new ArrayList<>();

    public static final Reg<Item> SPANNER = add("spanner", () -> new SpannerItem(new Item.Properties().stacksTo(1)));
    public static final Reg<Item> TUNING_FORK = add("tuning_fork", () -> new TuningForkItem(new Item.Properties().stacksTo(1)));

    public static final Reg<Item> COG = plain("cog");
    public static final Reg<Item> WIRE_COIL = plain("wire_coil");
    public static final Reg<Item> RELAY = plain("relay");
    public static final Reg<Item> LOGIC_CORE = plain("logic_core");
    public static final Reg<Item> STEEL_BLEND = plain("steel_blend");
    public static final Reg<Item> STEEL_INGOT = plain("steel_ingot");
    public static final Reg<Item> MOTOR = plain("motor");
    public static final Reg<Item> TAR = plain("tar");
    public static final Reg<Item> RESIN = plain("resin");
    public static final Reg<Item> SULFUR = plain("sulfur");
    public static final Reg<Item> CELL = plain("cell");
    public static final Reg<Item> FRAME = plain("frame");
    public static final Reg<Item> BOLT_CLIP = plain("bolt_clip");
    public static final Reg<Item> HARD_CLIP = plain("hard_clip");
    public static final Reg<Item> DIAMOND_CLIP = plain("diamond_clip");
    public static final Reg<Item> NETHERITE_CLIP = plain("netherite_clip");
    public static final Reg<Item> SKARN_SHARD = plain("skarn_shard");

    public static final Reg<Item> BRASS_CARD = plain("brass_card");
    public static final Reg<Item> VERDIGRIS_CARD = plain("verdigris_card");
    public static final Reg<Item> IRON_CARD = plain("iron_card");
    public static final Reg<Item> TAR_CARD = plain("tar_card");
    public static final Reg<Item> VOLT_CARD = plain("volt_card");
    public static final Reg<Item> STAR_CARD = add("star_card", () -> new TipItem(new Item.Properties().rarity(Rarity.RARE)));
    public static final Reg<Item> BELL_CAST = add("bell_cast", () -> new TipItem(new Item.Properties().rarity(Rarity.UNCOMMON)));

    private static final Map<String, Item> BY_ID = new HashMap<>();

    /** Loading the class declares them; see {@link Content}. */
    public static void init() {}

    private static Reg<Item> plain(String id) {
        return add(id, () -> new TipItem(new Item.Properties()));
    }

    private static Reg<Item> add(String id, Supplier<Item> factory) {
        Reg<Item> r = Reg.of(Registries.ITEM, id, factory);
        ITEMS.add(r);
        return r;
    }

    /**
     * An item by id: a full id of any mod ("minecraft:iron_ingot", "clamorworks:cog"), or a bare name ("cog"), which
     * is looked up here first and in vanilla second. AIR if there is none, or if that can't be an id at all. Only after registration.
     */
    public static Item item(String id) {
        Item known = BY_ID.get(id);
        if (known != null) return known;
        boolean bare = id.indexOf(':') < 0;
        ResourceLocation key = ResourceLocation.tryParse(bare ? Clamorworks.MOD_ID + ":" + id : id);
        if (bare && key != null && !BuiltInRegistries.ITEM.containsKey(key)) key = ResourceLocation.tryParse(id);
        Item item = key == null ? Items.AIR : BuiltInRegistries.ITEM.get(key);
        if (item == Items.AIR) Clamorworks.LOG.warn("No item called {}", id);
        BY_ID.put(id, item);
        return item;
    }

    /** {@code n} of an item by id (see {@link #item}). EMPTY if there is no such item. */
    public static ItemStack stack(String id, int n) {
        Item item = item(id);
        return item == Items.AIR || n <= 0 ? ItemStack.EMPTY : new ItemStack(item, n);
    }

    /** An item's full id, as core's recipes write it. */
    public static String id(Item item) {
        return BuiltInRegistries.ITEM.getKey(item).toString();
    }

    public static String id(ItemStack stack) {
        return id(stack.getItem());
    }

    private ModItems() {}
}
