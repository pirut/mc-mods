package io.github.pirut.clamorworks.choir;

import io.github.pirut.clamorworks.Platform;
import io.github.pirut.clamorworks.Reg;
import io.github.pirut.clamorworks.gear.DefenceBlock;
import io.github.pirut.clamorworks.machine.BigBlockItem;
import io.github.pirut.clamorworks.machine.TipItem;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.skarn.SkarnKind;
import io.github.pirut.clamorworks.world.Works;
import io.github.pirut.lib.ServerEvents;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;

/** What the Nether is remembered for: the Howler, the Mother Seam with its Colossus, and Skarn of one's own. */
public final class ChoirContent {
    /** For the creative tab, in order. */
    public static final List<Reg<? extends Item>> ITEMS = new ArrayList<>();

    // ------------------------------------------------------------------ the Howler

    public static final Reg<DefenceBlock> HOWLER = Reg.of(Registries.BLOCK, "howler", () -> new DefenceBlock(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_ORANGE)
            .strength(5, 14).sound(SoundType.COPPER).noOcclusion().pushReaction(PushReaction.BLOCK), 0, 2, false, HowlerBlockEntity::new));
    public static final Reg<BlockEntityType<HowlerBlockEntity>> HOWLER_ENTITY = Reg.of(Registries.BLOCK_ENTITY_TYPE, "howler",
            () -> Platform.get().blockEntityType(HowlerBlockEntity::new, List.of(HOWLER.get())));

    static {
        item("howler", () -> new BigBlockItem(HOWLER.get(), new Item.Properties()));
    }

    // ------------------------------------------------------------------ the Mother Seam and its Colossus

    public static final Reg<MotherSeamBlock> MOTHER_SEAM = Reg.of(Registries.BLOCK, "mother_seam", () -> new MotherSeamBlock(BlockBehaviour.Properties.of()
            .mapColor(MapColor.COLOR_BLACK).strength(60, 1200).sound(SoundType.DEEPSLATE).lightLevel(s -> s.getValue(MotherSeamBlock.SHUT) ? 3 : 9).noOcclusion()
            .pushReaction(PushReaction.BLOCK)));
    public static final Reg<BlockEntityType<MotherSeamBlockEntity>> MOTHER_SEAM_ENTITY = Reg.of(Registries.BLOCK_ENTITY_TYPE, "mother_seam",
            () -> Platform.get().blockEntityType(MotherSeamBlockEntity::new, List.of(MOTHER_SEAM.get())));
    public static final Reg<EntityType<Colossus>> COLOSSUS = Reg.of(Registries.ENTITY_TYPE, SkarnKind.COLOSSUS.id, () -> EntityType.Builder.<Colossus>of(Colossus::new, MobCategory.MONSTER)
            .sized(SkarnKind.COLOSSUS.width, SkarnKind.COLOSSUS.height).fireImmune().clientTrackingRange(12).updateInterval(5).build(SkarnKind.COLOSSUS.id));
    public static final Reg<EntityType<FallingPipe>> COLOSSUS_SHARD = Reg.of(Registries.ENTITY_TYPE, "colossus_shard", () -> EntityType.Builder.<FallingPipe>of(FallingPipe::new, MobCategory.MISC)
            .sized(0.75f, 2).fireImmune().clientTrackingRange(10).updateInterval(100).build("colossus_shard"));

    static {
        item("mother_seam", () -> new BigBlockItem(MOTHER_SEAM.get(), new Item.Properties().rarity(Rarity.EPIC)));
    }

    /** Lava does nothing to it: it has lain in it long enough. */
    public static final Reg<Item> SEAM_HEART = item("seam_heart", () -> new TipItem(new Item.Properties().stacksTo(16).fireResistant().rarity(Rarity.EPIC)));
    public static final Reg<Item> COLOSSUS_EGG = item("colossus_egg", () -> new ColossusEggItem(new Item.Properties()));

    // ------------------------------------------------------------------ the Stone Guard

    public static final Reg<Item> TUNED_RAM = item("tuned_ram", () -> new TunedItem(new Item.Properties().stacksTo(1).fireResistant().rarity(Rarity.RARE), false));
    public static final Reg<Item> TUNED_MONOLITH = item("tuned_monolith", () -> new TunedItem(new Item.Properties().stacksTo(1).fireResistant().rarity(Rarity.RARE), true));

    // ------------------------------------------------------------------ hooks

    /** Loading the class declares the content; this adds the hooks. After the logic's: a roar comes between turrets and their cables. */
    public static void init() {
        Deafened.init();
        Guards.init();
        ServerEvents.onTick(SeamWorld::tickAll);
        ServerEvents.onTick(Guards::tickAll);
        ServerEvents.onStopped(server -> {
            Deafened.clear();
            Guards.clear();
        });
        Works.mapLayer("seams", Txt.of("seam.layer", "Mother Seams"), "clamorworks:seam_heart", SeamWorld::map);
    }

    /** Living entities need their attributes registered by the loader: {@code SkarnContent.attributes} passes this on. */
    public static void attributes(BiConsumer<EntityType<? extends LivingEntity>, AttributeSupplier.Builder> out) {
        out.accept(COLOSSUS.get(), Monster.createMonsterAttributes().add(Attributes.MAX_HEALTH, SkarnKind.COLOSSUS.health(0)).add(Attributes.ATTACK_DAMAGE, 1)
                .add(Attributes.MOVEMENT_SPEED, 0).add(Attributes.KNOCKBACK_RESISTANCE, 1).add(Attributes.FOLLOW_RANGE, 64));
    }

    private static Reg<Item> item(String id, Supplier<Item> factory) {
        Reg<Item> item = Reg.of(Registries.ITEM, id, factory);
        ITEMS.add(item);
        return item;
    }

    private ChoirContent() {}
}
