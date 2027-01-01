package io.github.pirut.clamorworks.client.gear;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pirut.clamorworks.client.ClientTech;
import io.github.pirut.clamorworks.core.book.GearBook;
import io.github.pirut.clamorworks.core.gear.Gun;
import io.github.pirut.clamorworks.core.gear.Rig;
import io.github.pirut.clamorworks.core.gear.Trigger;
import io.github.pirut.clamorworks.gear.GearNet;
import io.github.pirut.clamorworks.gear.GunItem;
import io.github.pirut.clamorworks.gear.GunPlay;
import io.github.pirut.clamorworks.gear.Vehicle;
import io.github.pirut.clamorworks.machine.BigBlock;
import io.github.pirut.lib.Net;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import org.lwjgl.glfw.GLFW;

/**
 * The player's own hands on the trigger and the wheel. The server is told when the key goes down and up; until it answers, this side
 * already kicks, flashes and sounds at the same pace, so a gun feels the same on a slow line.
 */
final class Feel {
    private static final int HAND = 0, GUN = 1, SPRAYER = 2;

    private static final Trigger MINE = new Trigger(), MINE_TOO = new Trigger();
    private static int mode = -1, age;
    private static boolean firing, spraying, useWas, pointWas, passed;
    /** How far the view still has to come back down after kicks. */
    private static float risen;
    /** Ticks since the last hit was reported, and whether it killed. */
    static int hitAge = 1000;
    static boolean hitKilled;

    static void tick() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        age++;
        hitAge++;
        if (p == null) return;
        // A shield in the other hand goes up with the first click and is taken down again: the gun comes first
        boolean able = mc.screen == null && p.isAlive() && !p.isSpectator() && !(p.isUsingItem() && p.getUsedItemHand() == InteractionHand.MAIN_HAND);
        point(mc, p);

        Gun gun = GunItem.of(p.getMainHandItem());
        Vehicle v = p.getVehicle() instanceof Vehicle x && x.armed() && !x.broken() && x.gunner() == p ? x : null;
        int now = gun != null ? HAND : v != null ? GUN : -1;
        if (now != mode) {
            if (firing) tell(mode, firing = false);
            if (spraying) tell(SPRAYER, spraying = false);
            MINE.drop();
            MINE_TOO.drop();
            mode = now;
            // Whatever the key was held for, it was not this
            passed = true;
        }
        boolean use = now >= 0 && able && held(mc, mc.options.keyUse);
        if (use && !useWas) passed = now == HAND && meant(mc);
        useWas = now >= 0 && held(mc, mc.options.keyUse);
        // The game would go on using whatever is in view every few ticks
        if (use) mc.options.keyUse.setDown(false);
        boolean pull = use && !passed;
        if (pull != firing || pull && age % 10 == 0) tell(now, firing = pull);
        boolean spray = v != null && now == GUN && v.rig == Rig.CRAWLER && able && mc.options.keyJump.isDown();
        if (spray != spraying || spray && age % 10 == 0) tell(SPRAYER, spraying = spray);

        double rate = 1 + Math.max(0, ClientTech.research().bonus(GearBook.GUN_SPEED));
        if (now == HAND) {
            follow(MINE, pull);
            for (int n = MINE.tick(gun.every, rate); n > 0; n--) hand(mc, p, gun);
        } else if (now == GUN) {
            follow(MINE, pull);
            for (int n = MINE.tick(v.pace(), rate); n > 0; n--) mounted(mc, p, v);
            follow(MINE_TOO, spray);
            for (int n = MINE_TOO.tick(Gun.LANCE.every, 1); n > 0; n--) {
                if (v.shots(true) > 0 || p.hasInfiniteMaterials()) Fx.show(v, Gun.LANCE, SPRAYER, 1, 0, sprayYaw(p, v), Mth.clamp(p.getXRot(), -15, 20));
            }
        }
        // The view sinks back most of the way
        if (risen > 0.02f) {
            float back = risen * 0.2f;
            risen -= back;
            p.turn(0, back * 0.75 / 0.15);
        }
    }

    private static void follow(Trigger t, boolean on) {
        if (on) t.press();
        else t.release();
    }

    static float sprayYaw(LocalPlayer p, Vehicle v) {
        return v.getYRot() + Mth.clamp(Mth.wrapDegrees(p.getYRot() - v.getYRot()), -75, 75);
    }

    /** Whether this click is meant for what is in view, and not a shot: a door, a button, a chest, a machine, a cart, a villager. */
    private static boolean meant(Minecraft mc) {
        if (mc.hitResult instanceof EntityHitResult h) return friendly(h.getEntity());
        if (!(mc.hitResult instanceof BlockHitResult b) || b.getType() == HitResult.Type.MISS || mc.player.isSecondaryUseActive()) return false;
        BlockState s = mc.level.getBlockState(b.getBlockPos());
        return s.is(BlockTags.DOORS) || s.is(BlockTags.TRAPDOORS) || s.is(BlockTags.FENCE_GATES) || s.is(BlockTags.BUTTONS) || s.is(Blocks.LEVER)
                || s.is(BlockTags.BEDS) || mc.level.getBlockEntity(BigBlock.resolve(mc.level, b.getBlockPos())) instanceof MenuProvider;
    }

    /** Creatures and carts that a click is meant for. */
    private static boolean friendly(Entity e) {
        return !(e instanceof LivingEntity) || e instanceof AbstractVillager || e instanceof OwnableEntity o && o.getOwnerUUID() != null;
    }

    private static void tell(int which, boolean on) {
        CompoundTag t = new CompoundTag();
        t.putByte("m", (byte) which);
        t.putBoolean("on", on);
        Net.sendToServer(GearNet.TRIGGER, t);
    }

    // ------------------------------------------------------------------ firing, as it feels

    private static void hand(Minecraft mc, LocalPlayer p, Gun gun) {
        if (!loaded(p, gun)) {
            MINE.dry(2);
            return;
        }
        GearHud.fired();
        float roll = p.getRandom().nextFloat();
        Fx.show(p, gun, HAND, gun.load(ammo(p, gun)).pellets(), roll, p.getYRot(), p.getXRot());
        p.playNotifySound(GunPlay.sound(gun), SoundSource.PLAYERS, GunPlay.loudness(gun) * 0.8f, GunPlay.pitch(gun, roll));
        kick(p, gun.kick * (p.isCrouching() ? 0.6f : 1));
    }

    private static void mounted(Minecraft mc, LocalPlayer p, Vehicle v) {
        if (v.shots(false) <= 0) return;
        Gun gun = v.gun();
        float roll = p.getRandom().nextFloat();
        float[] a = v.aim(1);
        Fx.show(v, gun, GUN, 1, roll, a[0], a[1]);
        boolean big = v.rig == Rig.CRAWLER;
        p.playNotifySound(big ? SoundEvents.FIREWORK_ROCKET_LARGE_BLAST : GunPlay.sound(gun), SoundSource.PLAYERS, big ? 1 : 0.7f, big ? 0.5f : GunPlay.pitch(gun, roll));
        kick(p, big ? 3 : 0.4f);
    }

    private static void kick(LocalPlayer p, float degrees) {
        float up = degrees * (0.8f + 0.4f * p.getRandom().nextFloat()), side = degrees * 0.3f * (p.getRandom().nextFloat() - 0.5f);
        // Entity.turn counts in mouse steps of 0.15 degrees, and never leaves the view hanging between two frames
        p.turn(side / 0.15, -up / 0.15);
        risen = Math.min(14, risen + up);
    }

    /** A shot is in the gun as far as this side knows: from the opened clip, or a single shell that needs no opening. */
    private static boolean loaded(LocalPlayer p, Gun gun) {
        if (p.hasInfiniteMaterials() || GearHud.left(gun) > 0) return true;
        Gun.Load l = next(p, gun);
        return l != null && l.shots() == 1;
    }

    private static String ammo(LocalPlayer p, Gun gun) {
        String open = GearHud.ammo(gun);
        if (gun.load(open) != null) return open;
        Gun.Load l = next(p, gun);
        return l == null ? gun.loads.get(0).item() : l.item();
    }

    /** What the server will open next: see {@link GunPlay}. */
    private static Gun.Load next(LocalPlayer p, Gun gun) {
        ItemStack off = p.getOffhandItem();
        Gun.Load l = off.isEmpty() ? null : GunPlay.load(gun, off);
        for (int i = 0; l == null && i < p.getInventory().items.size(); i++) {
            ItemStack s = p.getInventory().items.get(i);
            if (!s.isEmpty()) l = GunPlay.load(gun, s);
        }
        return l;
    }

    static void hit(CompoundTag t) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) return;
        hitKilled = t.getShort("dead") > 0;
        if (hitAge > 1) p.playNotifySound(SoundEvents.ARROW_HIT_PLAYER, SoundSource.PLAYERS, hitKilled ? 0.28f : 0.14f, hitKilled ? 0.8f : 1.5f);
        hitAge = 0;
    }

    // ------------------------------------------------------------------ keys

    /** Whether a key is down right now, asked of the keyboard or mouse itself: the game's own note of it is taken away above. */
    private static boolean held(Minecraft mc, KeyMapping key) {
        if (key.isDown()) return true;
        InputConstants.Key k = InputConstants.getKey(key.saveString());
        long window = mc.getWindow().getWindow();
        if (k.getValue() < 0) return false;
        return k.getType() == InputConstants.Type.MOUSE ? GLFW.glfwGetMouseButton(window, k.getValue()) == GLFW.GLFW_PRESS
                : k.getType() == InputConstants.Type.KEYSYM && InputConstants.isKeyDown(window, k.getValue());
    }

    /** Through the spyglass: a click marks a place for the long guns, a click while crouching sends the walker there. */
    private static void point(Minecraft mc, LocalPlayer p) {
        boolean down = mc.options.keyAttack.isDown();
        if (down && !pointWas && p.isScoping()) {
            CompoundTag t = new CompoundTag();
            t.putBoolean("walk", p.isCrouching());
            Net.sendToServer(GearNet.MARK, t);
        }
        pointWas = down;
    }

    /** The driver's keys, read right before his vehicle moves: see {@link Vehicle#keys}. */
    static void drive(Vehicle v) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || v.getControllingPassenger() != mc.player || mc.screen != null) return;
        Options o = mc.options;
        v.throttle = (o.keyUp.isDown() ? 1 : 0) - (o.keyDown.isDown() ? 1 : 0);
        v.turn = (o.keyRight.isDown() ? 1 : 0) - (o.keyLeft.isDown() ? 1 : 0);
        v.hand = v.rig == Rig.BUGGY && o.keyJump.isDown();
    }

    /** A walker on its way by itself: any of the driver's keys takes it over. */
    static void takeOver() {
        Minecraft mc = Minecraft.getInstance();
        if (age % 5 != 0 || mc.player == null || mc.screen != null || !(mc.player.getVehicle() instanceof Vehicle v) || !v.ordered() || v.getFirstPassenger() != mc.player) return;
        Options o = mc.options;
        if (o.keyUp.isDown() || o.keyDown.isDown() || o.keyLeft.isDown() || o.keyRight.isDown()) Net.sendToServer(GearNet.TAKE_OVER, new CompoundTag());
    }

    private Feel() {}
}
