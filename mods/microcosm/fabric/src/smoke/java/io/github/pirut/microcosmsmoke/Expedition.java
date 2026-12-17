package io.github.pirut.microcosmsmoke;

import static io.github.pirut.microcosmsmoke.GardenSmoke.hits;
import static io.github.pirut.microcosmsmoke.GardenSmoke.look;
import static io.github.pirut.microcosmsmoke.GardenSmoke.pick;
import static io.github.pirut.microcosmsmoke.GardenSmoke.stand;
import static io.github.pirut.microcosmsmoke.Smoke.call;
import static io.github.pirut.microcosmsmoke.Smoke.mc;
import static io.github.pirut.microcosmsmoke.Smoke.onServer;
import static io.github.pirut.microcosmsmoke.Smoke.run;
import static io.github.pirut.microcosmsmoke.Smoke.serverPlayer;
import static io.github.pirut.microcosmsmoke.Survival.RAY;
import static io.github.pirut.microcosmsmoke.Survival.await;
import static io.github.pirut.microcosmsmoke.Survival.check;
import static io.github.pirut.microcosmsmoke.Survival.done;
import static io.github.pirut.microcosmsmoke.Survival.earned;

import io.github.pirut.microcosm.FieldJournal;
import io.github.pirut.microcosm.InPlace;
import io.github.pirut.microcosm.MicroSpace;
import io.github.pirut.microcosm.Microcosm;
import io.github.pirut.microcosm.Shrinking;
import io.github.pirut.microcosm.Slots;
import io.github.pirut.microcosm.Waymark;
import io.github.pirut.microcosm.client.Handoff;
import io.github.pirut.microcosm.client.JournalScreen;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Objects;
import javax.imageio.ImageIO;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** MICROCOSM_EXPEDITION=1, after all boundary fieldwork assertions in a fresh Survival world. */
final class Expedition {
    private static final Logger LOG = LoggerFactory.getLogger("microcosmsmoke");
    private static final Item SILK = item("dew_silk"), RESIN = item("sun_resin");
    private static final Item PETAL = item("petal_sail"), SUN = item("sun_sail"), LANTERN = item("field_lantern");
    private static final Block LAMP = block("field_lantern");
    private final Survival survival;
    private int frames;

    Expedition(Survival survival) {
        this.survival = survival;
        WorldRenderEvents.END.register(context -> frames++);
    }

    private static Item item(String name) { return BuiltInRegistries.ITEM.getOptional(Microcosm.id(name)).orElseThrow(); }
    private static Block block(String name) { return BuiltInRegistries.BLOCK.getOptional(Microcosm.id(name)).orElseThrow(); }

    void play(BlockPos start, BlockPos built) throws Exception {
        onServer(() -> {
            var p = serverPlayer();
            for (var name : new String[]{"dew_silk", "sun_resin", "petal_sail", "sun_sail", "field_lantern"}) {
                check(!done(name) && p.getInventory().countItem(item(name)) == 0, "already got " + name);
            }
            for (var name : new String[]{"petal_sail", "sun_sail", "field_lantern"}) {
                check(!done("recipes/" + name) && !p.getRecipeBook().contains(Microcosm.id(name)), "already unlocked " + name);
            }
            return null;
        });
        GardenSmoke.gather(this, start, block("dewbell"), SILK, "dewbell");
        check(!onServer(() -> done("sun_resin") || done("recipes/sun_sail")), "Dewbell unlocked Sun Sail");
        GardenSmoke.gather(this, start.south(), block("sunbell"), RESIN, "sunbell");

        BlockPos camp = built.north(2); // The open sand where the player stood to place the original plank.
        stand(camp);
        daylight(5000);
        gear();
        supply();
        craft("petal_sail", SILK, Items.STRING, Items.STICK, Items.STICK);
        FlightSmoke.petal(survival);
        craft("sun_sail", PETAL, RESIN, Items.COPPER_INGOT);
        FlightSmoke.sun(survival);
        // Leave the first light beside the banner when we grow. Craft the other for the full-size test.
        for (int i = 0; i < 2; i++) craft("field_lantern", SILK, RESIN, Items.COPPER_INGOT, Items.GLASS);
        check(onServer(() -> {
            var inv = serverPlayer().getInventory();
            return inv.countItem(SILK) + inv.countItem(RESIN) + inv.countItem(PETAL) == 0
                    && inv.countItem(SUN) == 1 && inv.countItem(LANTERN) == 2;
        }), "unexpected gear or leftover harvest");
        markCamp(camp, start);
        fullSize(start);
        LOG.info("[smoke] Expedition complete, two gardens, three recipes, Gear, amber camp and normal-scale checks");
    }

    static void unlocked(String name) throws Exception {
        earned("recipes/" + name);
        var id = Microcosm.id(name);
        await("both recipe books know " + id, () -> onServer(() -> serverPlayer().getRecipeBook().contains(id))
                && call(() -> mc().player.getRecipeBook().contains(id)));
    }

    private static void supply() throws Exception {
        onServer(() -> {
            var p = serverPlayer();
            var vanilla = new ItemStack[]{new ItemStack(Items.STRING), new ItemStack(Items.STICK, 2),
                    new ItemStack(Items.COPPER_INGOT, 3), new ItemStack(Items.GLASS, 2)};
            for (int i = 0; i < vanilla.length; i++) {
                check(p.getInventory().getItem(9 + i).isEmpty(), "occupied ingredient slot");
                p.getInventory().setItem(9 + i, vanilla[i]);
            }
            p.inventoryMenu.broadcastChanges();
            return null;
        });
        await("vanilla ingredients", () -> call(() -> mc().player.getInventory().countItem(Items.GLASS) == 2));
    }

    private void craft(String name, Item... ingredients) throws Exception {
        var id = Microcosm.id(name);
        var output = item(name);
        var expected = onServer(() -> {
            var inv = serverPlayer().getInventory();
            var counts = new HashMap<Item, Integer>();
            for (Item input : ingredients) counts.put(input, inv.countItem(input));
            for (Item input : ingredients) counts.merge(input, -1, Integer::sum);
            check(counts.values().stream().allMatch(n -> n >= 0), "missing ingredients for " + name);
            int before = inv.countItem(output);
            if (before == 0) check(!done(name), "earned " + name + " before crafting");
            counts.put(output, before + 1);
            return counts;
        });
        run(() -> {
            var p = mc().player;
            check(p.containerMenu == p.inventoryMenu && p.inventoryMenu.getGridWidth() == 2, "expected 2x2 grid");
            mc().setScreen(new InventoryScreen(p));
            mc().gameMode.handlePlaceRecipe(p.inventoryMenu.containerId, mc().level.getRecipeManager().byKey(id).orElseThrow(), false);
        });
        await(name + " in 2x2 result", () -> call(() -> mc().player.inventoryMenu.getSlot(0).getItem().is(output)));
        if (expected.get(output) == 1) photo("recipe-" + name);
        run(() -> mc().gameMode.handleInventoryMouseClick(mc().player.inventoryMenu.containerId, 0, 0, ClickType.QUICK_MOVE, mc().player));
        await("consumption and output for " + name, () -> onServer(() -> {
            var p = serverPlayer();
            return p.inventoryMenu.getCraftSlots().isEmpty() && expected.entrySet().stream()
                    .allMatch(e -> p.getInventory().countItem(e.getKey()) == e.getValue());
        }) && call(() -> mc().player.getInventory().countItem(output) == expected.get(output)));
        run(() -> mc().player.closeContainer());
        earned(name);
        LOG.info("[smoke] Expedition crafted {} in the player grid", name);
    }

    // Fieldwork leaves two rays. Keep using the one that remembers the cyan banner.
    static void hold(Item item) throws Exception {
        run(() -> {
            var inv = mc().player.getInventory();
            for (int i = 0; i < 9; i++) {
                var stack = inv.getItem(i);
                if (!(item == Items.AIR ? stack.isEmpty() : stack.is(item))) continue;
                if (item == RAY && Waymark.read(stack) == null) continue;
                inv.selected = i;
                return;
            }
            throw new IllegalStateException("missing hotbar item " + item);
        });
        await("holding " + item, () -> onServer(() -> {
            var hand = serverPlayer().getMainHandItem();
            return item == Items.AIR ? hand.isEmpty() : hand.is(item) && (item != RAY || Waymark.read(hand) != null);
        }));
    }

    private void gear() throws Exception {
        Survival.rayReady();
        hold(RAY);
        long seen = onServer(() -> FieldJournal.seen(serverPlayer()));
        try {
            run(() -> {
                mc().player.setXRot(-90);
                mc().options.keyShift.setDown(true);
            });
            await("crouching at the sky", () -> onServer(() -> {
                var p = serverPlayer();
                return p.isShiftKeyDown() && p.getXRot() < -89 && p.pick(p.blockInteractionRange(), 1, false).getType() == HitResult.Type.MISS;
            }));
            run(() -> mc().gameMode.useItem(mc().player, InteractionHand.MAIN_HAND));
            await("field journal", () -> call(() -> mc().screen instanceof JournalScreen));
        } finally {
            run(() -> mc().options.keyShift.setDown(false));
        }
        var journal = call(() -> (JournalScreen) mc().screen);
        run(() -> {
            check(journal.seen() == seen && !journal.gearOpen(), "unexpected journal state");
            check(journal.keyPressed(GLFW.GLFW_KEY_G, 0, 0) && journal.gearOpen(), "G did not open Gear");
            // Keep the top row of chapter tabs visible even on a 720p display.
            mc().getToasts().clear();
        });
        photo("journal-gear");
        for (int page : new int[]{2, 3}) {
            run(() -> check(journal.keyPressed(GLFW.GLFW_KEY_1 + page - 1, 0, 0) && journal.gearOpen(),
                    "could not select Gear recipe " + page));
            photo("journal-gear-" + page);
        }
        run(() -> {
            // Click the center of the eighth landscape tab at the journal's current physical pixel scale.
            float fit = Math.min(journal.width / 312f, journal.height / 176f);
            float pixels = (float) mc().getWindow().getGuiScale();
            float scale = Math.min(fit, Math.max(1, Math.round(fit * 0.84f * pixels) / pixels));
            check(journal.mouseClicked(journal.width / 2.0 + 122 * scale, journal.height / 2.0 - 81 * scale, 0)
                    && !journal.gearOpen() && journal.selected() / 4 == 7 && journal.seen() == seen, "tab did not exit Gear");
        });
        photo("journal-after-gear");
        run(() -> journal.keyPressed(GLFW.GLFW_KEY_ESCAPE, 0, 0));
        await("closed Gear journal", () -> call(() -> mc().screen == null) && onServer(() -> !serverPlayer().isShiftKeyDown()));
    }

    private Path photo(String name) throws Exception {
        // Several ticks can run in a single frame. Wait for actual renders after a turn, screen or light change.
        int before = call(() -> frames);
        await("render " + name, () -> call(() -> frames >= before + 4 && !Handoff.holding()));
        return survival.shot(name);
    }

    private static void daylight(int time) throws Exception {
        onServer(() -> {
            var level = serverPlayer().serverLevel();
            level.setWeatherParameters(12000, 0, false, false);
            level.setDayTime(time);
            return null;
        });
        await("clear sky at " + time, () -> call(() -> {
            long elapsed = mc().level.getDayTime() % 24000 - time;
            return elapsed >= 0 && elapsed < 1200 && mc().level.getRainLevel(1) == 0;
        }));
    }

    void hero(String name, int time) throws Exception {
        daylight(time);
        boolean hidden = call(() -> mc().options.hideGui);
        try {
            run(() -> mc().options.hideGui = true);
            photo(name);
        } finally {
            run(() -> mc().options.hideGui = hidden);
        }
    }

    private static void place(BlockPos lamp) throws Exception {
        hold(LANTERN);
        int before = onServer(() -> serverPlayer().getInventory().countItem(LANTERN));
        run(() -> {
            look(Vec3.atBottomCenterOf(lamp));
            var hit = pick(lamp.below());
            check(hit.getDirection() == Direction.UP && mc().gameMode.useItemOn(mc().player, InteractionHand.MAIN_HAND, hit)
                    .consumesAction(), "could not place lantern at " + lamp);
        });
        await("lantern placed, consumed and lighting the air at " + lamp, () -> onServer(() -> {
            var p = serverPlayer();
            return p.getInventory().countItem(LANTERN) == before - 1 && lit(p.serverLevel(), lamp);
        }) && call(() -> mc().player.getInventory().countItem(LANTERN) == before - 1 && lit(mc().level, lamp)));
    }

    private static boolean lit(Level level, BlockPos lamp) {
        return level.getBlockState(lamp).is(LAMP) && level.getBrightness(LightLayer.BLOCK, lamp.above()) >= 13;
    }

    private void markCamp(BlockPos lamp, BlockPos start) throws Exception {
        var feet = onServer(() -> {
            var level = serverPlayer().serverLevel();
            check(level.getBlockState(lamp.south(2).above()).is(Blocks.CYAN_BANNER), "lost fieldwork banner");
            for (int dy : new int[]{0, 1, -1}) for (int dz : new int[]{-1, 0, 1}) for (int dx : new int[]{1, -1, 2, -2}) {
                var pos = lamp.offset(dx, dy, dz);
                if (!level.getBlockState(pos.below()).isCollisionShapeFullBlock(level, pos.below())
                        || !level.isEmptyBlock(pos) || !level.isEmptyBlock(pos.above())) continue;
                var hit = level.clip(new ClipContext(Vec3.atBottomCenterOf(pos).add(0, 1.62, 0),
                        Vec3.atBottomCenterOf(lamp).add(0, -0.01, 0), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, serverPlayer()));
                if (hits(hit, lamp.below()) && hit.getDirection() == Direction.UP) return pos;
            }
            throw new IllegalStateException("no clear view beside camp at " + lamp);
        });
        stand(feet);
        place(lamp);
        run(() -> look(Vec3.atCenterOf(lamp).add(0, 0.05, 0)));
        hero("lantern-night", 18000);
        GardenSmoke.dig(lamp, LAMP, LANTERN);
        stand(feet);
        place(lamp);
        Survival.rayReady();
        hold(RAY);
        var mark = onServer(() -> {
            var p = serverPlayer();
            var slot = Microcosm.generator(p.serverLevel()).slots().atReal(lamp.getX(), lamp.getZ());
            return new Waymark(Level.OVERWORLD, slot.toNormalX(lamp.getX() + 0.5), slot.toNormalY(lamp.getY() + 0.5),
                    slot.toNormalZ(lamp.getZ() + 0.5), DyeColor.ORANGE);
        });
        int before = Handoff.count;
        for (boolean pin : new boolean[]{true, false, true}) {
            try {
                run(() -> mc().options.keyShift.setDown(true));
                await("crouched at lantern", () -> call(() -> mc().player.isCrouching()));
                run(() -> look(Vec3.atCenterOf(lamp)));
                await("server aiming at lantern", () -> onServer(() -> {
                    var p = serverPlayer();
                    return p.isShiftKeyDown() && hits(p.pick(p.blockInteractionRange(), 1, false), lamp);
                }));
                run(() -> check(mc().gameMode.useItemOn(mc().player, InteractionHand.MAIN_HAND, pick(lamp)).consumesAction(),
                        "lantern did not consume crouch-use"));
            } finally {
                run(() -> mc().options.keyShift.setDown(false));
            }
            Waymark expected = pin ? mark : null;
            await("lantern pin " + expected, () -> onServer(() -> !serverPlayer().isShiftKeyDown()
                    && Objects.equals(expected, Waymark.read(serverPlayer().getMainHandItem())))
                    && call(() -> !mc().player.isCrouching() && Objects.equals(expected, Waymark.read(mc().player.getMainHandItem()))));
            check(onServer(() -> Shrinking.inside(serverPlayer()) && !Shrinking.onTrip(serverPlayer())
                    && !serverPlayer().getCooldowns().isOnCooldown(RAY)) && before == Handoff.count, "marking started a trip");
        }
        compass(mark, true);
        run(() -> {
            mc().player.setXRot(30);
            mc().gameMode.useItem(mc().player, InteractionHand.MAIN_HAND);
        });
        Survival.landed(false, before);
        await("tiny camp visible at full size", () -> call(() -> {
            var state = InPlace.changed(mc().level, MicroSpace.small(mark.x()), MicroSpace.small(mark.y()), MicroSpace.small(mark.z()));
            return state != null && state.is(LAMP);
        }));
        stand(start);
        daylight(5000);
        compass(mark, false);
    }

    private void compass(Waymark mark, boolean tiny) throws Exception {
        await("amber camp compass", () -> call(() -> {
            var p = mc().player;
            var delta = mark.offset(mc().level.dimension(), p.position(), Slots.CLIENT);
            if (Shrinking.inside(p) != tiny || !mark.equals(Waymark.read(p.getMainHandItem())) || delta == null) return false;
            look(p.position().add(delta));
            return true;
        }));
        Path file = photo("compass-amber-" + (tiny ? "tiny" : "normal"));
        // Sample the solid cloth inside the brass border of WaymarkHud, away from the highlight.
        var image = ImageIO.read(file.toFile());
        int x = call(() -> 16 * image.getWidth() / mc().getWindow().getGuiScaledWidth());
        int y = call(() -> 18 * image.getHeight() / mc().getWindow().getGuiScaledHeight());
        int rgb = image.getRGB(x, y), amber = DyeColor.ORANGE.getTextureDiffuseColor();
        for (int shift : new int[]{0, 8, 16})
            check(Math.abs((rgb >> shift & 255) - (amber >> shift & 255)) < 32, "missing amber compass swatch in " + file);
        LOG.info("[smoke] Expedition amber compass tiny={} at {}", tiny, mark);
        check(onServer(() -> mark.equals(Waymark.read(serverPlayer().getMainHandItem()))), "lost camp marker");
    }

    private static void fullSize(BlockPos start) throws Exception {
        var lamp = start.south(2);
        place(lamp);
        GardenSmoke.dig(lamp, LAMP, LANTERN);
        stand(start);
        // The upgrade consumed the Petal Sail. Lend one only for the negative test and remove it afterward.
        int spare = onServer(() -> {
            var p = serverPlayer();
            var inv = p.getInventory();
            int slot = inv.getFreeSlot();
            check(inv.countItem(PETAL) == 0 && slot >= 0 && slot < 9, "no spare sail slot");
            inv.setItem(slot, new ItemStack(PETAL));
            p.inventoryMenu.broadcastChanges();
            return slot;
        });
        try {
            await("temporary Petal Sail", () -> call(() -> mc().player.getInventory().getItem(spare).is(PETAL)));
            for (Item sail : new Item[]{PETAL, SUN}) {
                hold(sail);
                run(() -> check(mc().gameMode.useItem(mc().player, InteractionHand.MAIN_HAND) == InteractionResult.FAIL
                        && !mc().player.isUsingItem(), "client opened " + sail + " at normal size"));
                onServer(() -> {
                    var p = serverPlayer();
                    check(!Shrinking.inside(p) && p.onGround() && !p.isUsingItem() && p.getMainHandItem().is(sail),
                            "unexpected player state for " + sail);
                    var motion = p.getDeltaMovement();
                    float fall = p.fallDistance;
                    try {
                        // Exercise both launch and glide without racing the network during a short fall.
                        for (boolean grounded : new boolean[]{true, false}) {
                            p.setOnGround(grounded);
                            var velocity = grounded ? Vec3.ZERO : new Vec3(0, -0.3, 0);
                            p.setDeltaMovement(velocity);
                            p.fallDistance = grounded ? 0 : 2;
                            var result = p.gameMode.useItem(p, p.serverLevel(), p.getMainHandItem(), InteractionHand.MAIN_HAND);
                            check(result == InteractionResult.FAIL && !p.isUsingItem() && p.getDeltaMovement().equals(velocity)
                                    && p.fallDistance == (grounded ? 0 : 2), "server allowed " + sail + " grounded=" + grounded);
                        }
                    } finally {
                        p.setOnGround(true);
                        p.setDeltaMovement(motion);
                        p.fallDistance = fall;
                    }
                    return null;
                });
                LOG.info("[smoke] Expedition {} refused at normal size on ground and in descent", sail);
            }
        } finally {
            onServer(() -> {
                var p = serverPlayer();
                check(p.getInventory().getItem(spare).is(PETAL), "lost temporary sail");
                p.getInventory().removeItem(spare, 1);
                p.inventoryMenu.broadcastChanges();
                return null;
            });
        }
    }
}
