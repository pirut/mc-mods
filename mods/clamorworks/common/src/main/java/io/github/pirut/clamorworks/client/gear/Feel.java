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
import io.github.pirut.clamorworks.gear.Skyship;
import io.github.pirut.clamorworks.gear.Targets;
import io.github.pirut.clamorworks.gear.Vehicle;
import io.github.pirut.clamorworks.gear.WagonGun;
import io.github.pirut.clamorworks.world.Sounds;
import io.github.pirut.lib.Net;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HasCustomInventoryScreen;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

/**
 * The player's own hands on the trigger and the wheel. The server is told when the key goes down and up; until it answers, this side
 * already kicks, flashes and sounds at the same pace, so a gun feels the same on a slow line.
 */
final class Feel {
    private static final int HAND = 0, GUN = 1, SPRAYER = 2, WAGON = 3, RACK = 4, SEAT = 5;

    private static final Trigger MINE = new Trigger(), MINE_TOO = new Trigger();
    private static int mode = -1, age;
    private static boolean firing, spraying, useWas, pointWas, passed, jumpWas;
    /** How far the view still has to come back down after kicks. */
    private static float risen;
    private static int sincePull = 1000;
    /** Ticks until the new clip is in, and how many that was. */
    private static int changing, change = 1;
    /** How hard the ground shakes, in degrees, and how far the view is off because of it right now. */
    private static float shaking, offYaw, offPitch;
    /** Ticks since the last hit was reported, and whether it killed. */
    static int hitAge = 1000;
    static boolean hitKilled;

    static void tick() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        age++;
        hitAge++;
        if (p == null) return;
        quake(mc, p);
        EarView.tick(p);
        // A shield in the other hand goes up with the first click and is taken down again: the gun comes first
        boolean able = mc.screen == null && p.isAlive() && !p.isSpectator() && !(p.isUsingItem() && p.getUsedItemHand() == InteractionHand.MAIN_HAND);
        point(mc, p);

        pace = p.getVehicle() instanceof Vehicle ride ? pace + (ride.speed() - pace) * 0.25 : 0;
        Gun gun = GunItem.of(p.getMainHandItem());
        Vehicle v = p.getVehicle() instanceof Vehicle x && x.armed() && !x.broken() && x.gunner() == p ? x : null;
        int now = gun != null ? HAND : v != null ? GUN : p.getVehicle() instanceof Skyship s && s.place(p) == Skyship.PILOT ? RACK
                : p.getVehicle() instanceof WagonGun.Seat s && s.wagonGun(p) != null ? WAGON : -1;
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
        GunItem.touched = false;
        useWas = now >= 0 && held(mc, mc.options.keyUse);
        // The game would go on using whatever is in view every few ticks
        if (use) mc.options.keyUse.setDown(false);
        boolean pull = use && !passed;
        if (pull != firing || pull && age % (now == WAGON ? 2 : 10) == 0) tell(now, firing = pull);
        boolean spray = v != null && now == GUN && v.rig == Rig.CRAWLER && able && mc.options.keyJump.isDown();
        if (spray != spraying || spray && age % 10 == 0) tell(SPRAYER, spraying = spray);

        // On a Skyship: to another place. For the pilot the same key is up
        boolean jump = mc.screen == null && mc.options.keyJump.isDown();
        if (jump && !jumpWas && p.getVehicle() instanceof Skyship s && s.place(p) != Skyship.PILOT) tell(SEAT, true);
        jumpWas = jump;

        sincePull = pull || spray ? 0 : sincePull + 1;

        if (changing > 0) {
            changing = gun == null ? 0 : changing - 1;
            // The gun goes down out of sight, and is back up when it is ready
            if (changing > 3) mc.gameRenderer.itemInHandRenderer.itemUsed(InteractionHand.MAIN_HAND);
            if (changing == 1) Sounds.GUN_LOAD.to(p, 0.5f, 1.3f);
        }

        double rate = 1 + Math.max(0, ClientTech.research().bonus(GearBook.GUN_SPEED));
        if (now == HAND) {
            follow(MINE, pull);
            for (int n = MINE.tick(gun.every, rate); n > 0; n--) hand(mc, p, gun);
        } else if (now == GUN) {
            follow(MINE, pull);
            for (int n = MINE.tick(v.every(), rate); n > 0; n--) mounted(mc, p, v);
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

    /** Whether this click is no shot: a crouching player used a block with it, or it got them into a cart, onto a horse or talking to a villager. */
    private static boolean meant(Minecraft mc) {
        if (GunItem.touched) return true;
        if (!(mc.hitResult instanceof EntityHitResult h)) return false;
        Entity e = h.getEntity();
        return !(e instanceof LivingEntity) || e instanceof AbstractVillager || e instanceof HasCustomInventoryScreen;
    }

    /** The trigger is held, or was a moment ago. */
    static boolean busy() {
        return sincePull < 12;
    }

    /** The server has begun to put a new clip in. */
    static void change(int ticks) {
        changing = change = Math.max(1, ticks);
        MINE.dry(ticks);
    }

    /** 0..1: how far the new clip is in; 1 when there is nothing to wait for. */
    static float changed(float partial) {
        return changing <= 0 ? 1 : Math.min(1, 1 - (changing - partial) / change);
    }

    /** Something big has gone off at a place. {@code degrees}: how much it shakes right there; {@code reach}: how far off nobody feels it any more. */
    static void shake(Vec3 at, float degrees, double reach) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) return;
        double k = 1 - Math.sqrt(p.distanceToSqr(at)) / reach;
        if (k > 0) shaking = Math.max(shaking, degrees * (float) k);
    }

    /** Shakes the view, and always puts back what it took. Players who have turned such effects down in the game's options get less of it. */
    private static void quake(Minecraft mc, LocalPlayer p) {
        if (shaking <= 0 && offYaw == 0 && offPitch == 0) return;
        float much = shaking * mc.options.screenEffectScale().get().floatValue();
        float yaw = much * (p.getRandom().nextFloat() - 0.5f) * 1.4f, pitch = much * (p.getRandom().nextFloat() - 0.5f) * 2;
        shaking = shaking < 0.08f ? 0 : shaking * 0.86f;
        if (shaking <= 0) yaw = pitch = 0;
        p.turn((yaw - offYaw) / 0.15, (pitch - offPitch) / 0.15);
        offYaw = yaw;
        offPitch = pitch;
    }

    private static void tell(int which, boolean on) {
        CompoundTag t = new CompoundTag();
        t.putByte("m", (byte) which);
        t.putBoolean("on", on);
        LocalPlayer p = Minecraft.getInstance().player;
        if (which == WAGON && on && p != null) {
            // On a fast train the server is somewhere else already: it is told the point and not the way
            Vec3 at = aimed(p);
            t.putDouble("x", at.x);
            t.putDouble("y", at.y);
            t.putDouble("z", at.z);
        }
        Net.sendToServer(GearNet.TRIGGER, t);
    }

    /** What the crosshair rests on: a creature, a block, or a point in the air. */
    private static Vec3 aimed(LocalPlayer p) {
        Vec3 eye = p.getEyePosition(), look = p.getLookAngle();
        double range = Gun.REPEATER.range;
        HitResult wall = Targets.sight(p.level(), eye, look, range);
        Vec3 to = wall.getType() == HitResult.Type.MISS ? eye.add(look.scale(range)) : wall.getLocation();
        Entity ride = p.getVehicle();
        for (Entity e : p.level().getEntities(p, new AABB(eye, to).inflate(1), e -> e instanceof LivingEntity l && l.isAlive() && e.getVehicle() != ride)) {
            Vec3 hit = e.getBoundingBox().inflate(0.3).clip(eye, to).orElse(null);
            if (hit != null) to = hit;
        }
        return to;
    }

    /** The gun of a wagon has fired a bolt: whoever aims it feels it. */
    static void wagonKick(WagonGun gun) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p != null && firing && mode == WAGON && p.getVehicle() instanceof WagonGun.Seat s && s.wagonGun(p) == gun) kick(p, 0.25f);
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
        GunPlay.sound(gun).to(p, 0.8f, GunPlay.pitch(gun, roll));
        kick(p, gun.kick * (p.isCrouching() ? 0.6f : 1));
    }

    private static void mounted(Minecraft mc, LocalPlayer p, Vehicle v) {
        if (v.shots(false) <= 0) return;
        Gun gun = v.gun();
        float roll = p.getRandom().nextFloat();
        float[] a = v.aim(1);
        Fx.show(v, gun, GUN, 1, roll, a[0], a[1]);
        boolean big = v.rig == Rig.CRAWLER;
        (big ? Sounds.VEHICLE_CANNON : GunPlay.sound(gun)).to(p, 0.8f, GunPlay.pitch(gun, roll));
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
    static Gun.Load next(LocalPlayer p, Gun gun) {
        return GunPlay.load(gun, GunPlay.next(p, gun));
    }

    static void hit(CompoundTag t) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) return;
        hitKilled = t.getShort("dead") > 0;
        if (hitAge > 1) (hitKilled ? Sounds.HIT_KILL : Sounds.HIT_MARK).to(p);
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

    private static double pace;

    /** How fast the vehicle that the player rides goes, in blocks a second, steady enough to read. */
    static double speed() {
        return pace;
    }

    /** The driver's keys, read right before the vehicle moves: see {@link Vehicle#keys}. */
    static void drive(Vehicle v) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || v.getControllingPassenger() != mc.player || mc.screen != null) return;
        Options o = mc.options;
        v.throttle = (o.keyUp.isDown() ? 1 : 0) - (o.keyDown.isDown() ? 1 : 0);
        v.turn = (o.keyRight.isDown() ? 1 : 0) - (o.keyLeft.isDown() ? 1 : 0);
        v.hand = v.rig == Rig.BUGGY && o.keyJump.isDown();
        if (v instanceof Skyship s) s.lift = (o.keyJump.isDown() ? 1 : 0) - (o.keySprint.isDown() ? 1 : 0);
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
