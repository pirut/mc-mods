package io.github.pirut.microcosmsmoke;

import static io.github.pirut.microcosmsmoke.Smoke.call;
import static io.github.pirut.microcosmsmoke.Smoke.mc;
import static io.github.pirut.microcosmsmoke.Smoke.onServer;
import static io.github.pirut.microcosmsmoke.Smoke.run;
import static io.github.pirut.microcosmsmoke.Smoke.serverPlayer;
import static io.github.pirut.microcosmsmoke.Survival.RAY;
import static io.github.pirut.microcosmsmoke.Survival.await;
import static io.github.pirut.microcosmsmoke.Survival.check;

import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.microcosm.Extras;
import io.github.pirut.microcosm.FieldJournal;
import io.github.pirut.microcosm.Microcosm;
import io.github.pirut.microcosm.Shrinking;
import io.github.pirut.microcosm.Slots;
import io.github.pirut.microcosm.Waymark;
import io.github.pirut.microcosm.client.Handoff;
import io.github.pirut.microcosm.client.JournalScreen;
import io.github.pirut.microcosm.client.SmallLife;
import io.github.pirut.microcosm.gen.Seas;
import java.util.Objects;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** MICROCOSM_FIELDWORK=1 extends the Survival boundary run in a fresh world. */
final class Fieldwork {
    private static final Logger LOG = LoggerFactory.getLogger("microcosmsmoke");
    private static final long MEADOW = 1L, DESERT = 1L << 2;
    private final Survival survival;
    private int raySlot;
    private Waymark mark;

    Fieldwork(Survival survival) { this.survival = survival; }

    void firstTrip(BlockPos start) throws Exception {
        raySlot = call(() -> mc().player.getInventory().findSlotMatchingItem(new ItemStack(RAY)));
        check(raySlot >= 0 && raySlot < 9, "ray outside hotbar");
        int version = onServer(() -> {
            var slots = Microcosm.generator(serverPlayer().serverLevel()).slots();
            check(slots.all().length == 0, "fresh world already assigned a slot");
            return slots.version();
        });
        journal("empty", 0, -1);
        check(onServer(() -> Microcosm.generator(serverPlayer().serverLevel()).slots().version() == version),
                "opening the journal allocated a slot");

        int before = Handoff.count;
        crouchUse(start.below(), 180, 75, false);
        await("travel from crouch-use on grass", () -> onServer(() -> Shrinking.onTrip(serverPlayer())
                && serverPlayer().getCooldowns().isOnCooldown(RAY)));
        run(() -> { mc().player.setYRot(0); mc().player.setXRot(8); });
        Survival.landed(true, before);
    }

    // Wait for the server to see the pose and aim before sending the actual use packet.
    private void crouchUse(BlockPos target, float yaw, float pitch, boolean banner) throws Exception {
        try {
            run(() -> {
                mc().player.getInventory().selected = raySlot;
                mc().player.setYRot(yaw);
                mc().player.setXRot(pitch);
                mc().options.keyShift.setDown(true);
            });
            await("crouch and aim at " + target, () -> onServer(() -> {
                var p = serverPlayer();
                return p.isShiftKeyDown() && p.getMainHandItem().is(RAY) && Math.abs(p.getXRot() - pitch) < 0.1
                        && aimed(p.pick(p.blockInteractionRange(), 1, false), target);
            }));
            run(() -> {
                var p = mc().player;
                var hit = p.pick(p.blockInteractionRange(), 1, false);
                check(p.isShiftKeyDown() && aimed(hit, target), "client missed " + target + " with " + hit);
                if (target != null) {
                    // Clear the pin while the client is missing its mapping. A PASS would also send useItem.
                    int[] mapping = banner && Waymark.read(p.getMainHandItem()) != null ? Slots.CLIENT.all() : null;
                    InteractionResult result;
                    try {
                        if (mapping != null) Slots.CLIENT.forget();
                        result = mc().gameMode.useItemOn(p, InteractionHand.MAIN_HAND, (BlockHitResult) hit);
                    } finally {
                        if (mapping != null) Slots.CLIENT.told(mapping);
                    }
                    if (banner) {
                        check(result.consumesAction(), "banner did not consume ray use");
                        return;
                    }
                    check(result == InteractionResult.PASS, "ordinary ground intercepted the ray");
                }
                mc().gameMode.useItem(p, InteractionHand.MAIN_HAND);
            });
        } finally {
            run(() -> mc().options.keyShift.setDown(false));
        }
    }

    private static boolean aimed(HitResult hit, BlockPos target) {
        return target == null ? hit.getType() == HitResult.Type.MISS
                : hit.getType() == HitResult.Type.BLOCK && ((BlockHitResult) hit).getBlockPos().equals(target);
    }

    private static void stayed(int before, boolean inside) throws Exception {
        check(onServer(() -> Shrinking.inside(serverPlayer()) == inside && !Shrinking.onTrip(serverPlayer())
                && !serverPlayer().getCooldowns().isOnCooldown(RAY)), "unexpected travel or cooldown");
        check(call(() -> Handoff.count == before && !Handoff.holding() && Shrinking.inside(mc().player) == inside
                && !mc().player.getCooldowns().isOnCooldown(RAY) && mc().screen == null), "unexpected handoff, cooldown or screen");
    }

    private void journal(String name, long mask, int current) throws Exception {
        Survival.rayReady();
        await("journal mask " + mask, () -> onServer(() -> FieldJournal.seen(serverPlayer()) == mask));
        int before = Handoff.count;
        crouchUse(null, 0, -90, false);
        await("journal from server", () -> call(() -> mc().screen instanceof JournalScreen));
        var screen = call(() -> (JournalScreen) mc().screen);
        check(call(() -> screen.seen() == mask && (current < 0 || screen.selected() == current)), "wrong journal for " + name);
        // The discovery toast can cover the last chapter tab at 720p.
        run(() -> mc().getToasts().clear());
        survival.shot("journal-" + name);
        if (current == 0) {
            for (int chapter = 1; chapter < 8; chapter++) {
                run(() -> screen.keyPressed(GLFW.GLFW_KEY_PAGE_DOWN, 0, 0));
                check(call(screen::selected) == chapter * 4, "journal missed chapter " + (chapter + 1));
                if (chapter == 1 || chapter >= 6) survival.shot("journal-chapter-" + (chapter + 1));
            }
            for (int chapter = 6; chapter >= 0; chapter--) {
                run(() -> screen.keyPressed(GLFW.GLFW_KEY_PAGE_UP, 0, 0));
                check(call(screen::selected) == chapter * 4, "journal missed previous chapter " + (chapter + 1));
            }
            run(() -> {
                check(screen.mouseScrolled(0, 0, 0, -1) && screen.selected() == 4, "journal wheel did not advance");
                check(screen.mouseScrolled(0, 0, 0, 1) && screen.selected() == 0, "journal did not return to meadow");
            });
        }
        run(() -> screen.keyPressed(GLFW.GLFW_KEY_ESCAPE, 0, 0));
        await("journal closed", () -> call(() -> mc().screen == null) && onServer(() -> !serverPlayer().isShiftKeyDown()));
        stayed(before, current >= 0);
        LOG.info("[smoke] Survival journal {} mask {}", name, mask);
    }

    void desert(BlockPos built) throws Exception {
        journal("desert", MEADOW | DESERT, 2);
        BlockPos banner = built.above();
        mark = onServer(() -> {
            var p = serverPlayer();
            var slot = Microcosm.generator(p.serverLevel()).slots().atReal(banner.getX(), banner.getZ());
            check(p.getInventory().getItem(1).isEmpty(), "plank not consumed");
            p.getInventory().setItem(1, new ItemStack(Items.CYAN_BANNER));
            p.inventoryMenu.broadcastChanges();
            return new Waymark(Level.OVERWORLD, slot.toNormalX(banner.getX() + 0.5), slot.toNormalY(banner.getY() + 0.5),
                    slot.toNormalZ(banner.getZ() + 0.5), DyeColor.CYAN);
        });
        await("banner in hotbar", () -> call(() -> mc().player.getInventory().getItem(1).is(Items.CYAN_BANNER)
                && !mc().player.isCrouching()));
        run(() -> {
            var p = mc().player;
            p.getInventory().selected = 1;
            p.setYRot(0);
            p.setXRot(17);
            var hit = (BlockHitResult) p.pick(p.blockInteractionRange(), 1, false);
            check(aimed(hit, built) && hit.getDirection() == Direction.UP, "missed top of plank");
            check(mc().gameMode.useItemOn(p, InteractionHand.MAIN_HAND, hit).consumesAction(), "banner placement failed");
        });
        await("standing banner placed and consumed", () -> onServer(() -> serverPlayer().serverLevel().getBlockState(banner).is(Blocks.CYAN_BANNER)
                && serverPlayer().getInventory().countItem(Items.CYAN_BANNER) == 0)
                && call(() -> mc().level.getBlockState(banner).is(Blocks.CYAN_BANNER)));
        int before = Handoff.count;
        for (boolean pin : new boolean[]{true, false, true}) {
            crouchUse(banner, 0, 0, true);
            Waymark expected = pin ? mark : null;
            await(pin ? "banner pinned" : "banner cleared", () -> onServer(() -> !serverPlayer().isShiftKeyDown()
                    && serverPlayer().getMainHandItem().is(RAY) && Objects.equals(expected, Waymark.read(serverPlayer().getMainHandItem())))
                    && call(() -> mc().player.getMainHandItem().is(RAY) && Objects.equals(expected, Waymark.read(mc().player.getMainHandItem()))));
            stayed(before, true);
        }
        compass("tiny", true);
        stayed(before, true);
    }

    void restore(ItemStack lost) throws Exception {
        onServer(() -> {
            var p = serverPlayer();
            check(mark.equals(Waymark.read(lost)) && p.getInventory().getItem(1).isEmpty(), "lost mark or occupied slot");
            p.getInventory().setItem(1, lost);
            p.inventoryMenu.broadcastChanges();
            return null;
        });
        run(() -> mc().player.getInventory().selected = 1);
        compass("normal", false);
    }

    private void compass(String name, boolean tiny) throws Exception {
        await("held marked ray " + name, () -> onServer(() -> mark.equals(Waymark.read(serverPlayer().getMainHandItem())))
                && call(() -> {
                    var p = mc().player;
                    return Shrinking.inside(p) == tiny && mark.equals(Waymark.read(p.getMainHandItem()))
                            && mark.offset(mc().level.dimension(), p.position(), Slots.CLIENT) != null;
                }));
        survival.shot("compass-" + name);
        check(onServer(() -> mark.equals(Waymark.read(serverPlayer().getMainHandItem()))), "ray lost its pin");
    }

    void meadow() throws Exception {
        journal("meadow", MEADOW, 0);
        var flower = onServer(() -> {
            var p = serverPlayer();
            var level = p.serverLevel();
            var cubes = CubicLevel.of(level);
            level.setDayTime(6000);
            level.setWeatherParameters(1200, 0, false, false);
            // Keep the flowers north of the landing, clear of the seam and sand probes.
            BlockPos planted = null;
            for (int x = -6; x <= 6; x++) for (int z = 5; z <= 13; z++) {
                if ((x + z) % 2 != 0) continue;
                for (int y = 4; y >= -5; y--) {
                    BlockPos pos = p.blockPosition().offset(x, y, -z);
                    if (!cubes.isLoaded(pos.below()) || !cubes.isLoaded(pos.above(4))) continue;
                    if (!level.getBlockState(pos.below()).is(Blocks.GRASS_BLOCK) || !level.isEmptyBlock(pos)) continue;
                    if (level.setBlock(pos, Blocks.POPPY.defaultBlockState(), 2)) planted = pos;
                    break;
                }
            }
            check(planted != null, "no meadow for flowers");
            return planted;
        });
        await("daytime meadow flowers", () -> call(() -> mc().level.getBlockState(flower).is(Blocks.POPPY)
                && mc().level.getDayTime() % 24000 < 12000 && !mc().level.isRaining()));
        run(() -> { mc().player.setYRot(180); mc().player.setXRot(5); });
        wildlife(Extras.BEES, 1);
        survival.shot("wildlife-bees");
        run(() -> { mc().player.setYRot(0); mc().player.setXRot(8); });
    }

    static void rain() throws Exception {
        await("bees sheltered during rain", () -> call(() -> SmallLife.counts()[1] == 0));
    }

    // A single source in the raised strip gives a pond 128 small blocks across.
    static BlockPos pond(BlockPos start) { return start.offset(2, -1, 2); }

    void revisit(BlockPos start, BlockPos built) throws Exception {
        await("standing banner after re-entry", () -> onServer(() -> serverPlayer().serverLevel().getBlockState(built.above()).is(Blocks.CYAN_BANNER))
                && call(() -> mc().level.getBlockState(built.above()).is(Blocks.CYAN_BANNER)));
        run(() -> mc().player.getInventory().selected = 1);
        compass("revisit", true);

        var pond = pond(start);
        var under = onServer(() -> {
            var p = serverPlayer();
            var slot = Microcosm.generator(p.serverLevel()).slots().of(pond.getX(), pond.getY(), pond.getZ());
            var pos = BlockPos.containing(slot.toRealX(pond.getX() + 0.5), slot.toRealY(pond.getY()) + Seas.TOP - 10,
                    slot.toRealZ(pond.getZ() + 0.5));
            p.addEffect(new MobEffectInstance(MobEffects.WATER_BREATHING, 2400, 0, false, false));
            p.teleportTo(p.serverLevel(), pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0, 10);
            return pos;
        });
        await("submerged in the pond", () -> call(() -> mc().level.getBlockState(under).is(Blocks.WATER)
                && mc().player.isEyeInFluid(FluidTags.WATER)) && onServer(() -> serverPlayer().isEyeInFluid(FluidTags.WATER)));
        wildlife(Extras.FISH, 0);
        run(() -> {
            var p = mc().player;
            double[] fish = SmallLife.fishNear(p.getX(), p.getEyeY(), p.getZ());
            if (fish == null) return;
            double dx = fish[0] - p.getX(), dz = fish[2] - p.getZ();
            p.setYRot((float) Math.toDegrees(Math.atan2(-dx, dz)));
            p.setXRot((float) Math.toDegrees(Math.atan2(p.getEyeY() - fish[1], Math.hypot(dx, dz))));
        });
        survival.shot("wildlife-fish");
    }

    private static void wildlife(Extras extra, int index) throws Exception {
        boolean enabled = call(extra::on);
        int start = call(() -> mc().player.tickCount);
        // Give disabled spawns the same opportunity to appear before testing for zero.
        await("observing " + extra, () -> call(() -> mc().player.tickCount >= start + 40
                && (!enabled || SmallLife.counts()[index] > 0)));
        int[] counts = call(SmallLife::counts);
        LOG.info("[smoke] Survival {} enabled={}, fish={}, bees={}", extra, enabled, counts[0], counts[1]);
        check(enabled ? counts[index] > 0 : counts[index] == 0, "unexpected population for " + extra);
        check(counts[1 - index] == 0, "wildlife leaked into the wrong habitat");
    }
}
