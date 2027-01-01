package io.github.pirut.clamorworks.client;

import io.github.pirut.clamorworks.client.skarn.GeodeRenderer;
import io.github.pirut.clamorworks.client.skarn.ShotRenderer;
import io.github.pirut.clamorworks.client.skarn.SkarnRenderer;
import io.github.pirut.clamorworks.client.skarn.SpireRenderer;
import io.github.pirut.clamorworks.client.skarn.TurretRenderer;
import io.github.pirut.clamorworks.client.sound.Loops;
import io.github.pirut.clamorworks.skarn.DinMap;
import io.github.pirut.clamorworks.skarn.GeodeBlockEntity;
import io.github.pirut.clamorworks.skarn.SkarnContent;
import io.github.pirut.clamorworks.skarn.SkarnEntity;
import io.github.pirut.clamorworks.skarn.SkarnKind;
import io.github.pirut.clamorworks.skarn.SkarnShot;
import io.github.pirut.clamorworks.skarn.SkarnSpire;
import io.github.pirut.clamorworks.skarn.TurretBlockEntity;
import io.github.pirut.clamorworks.world.Sounds;
import io.github.pirut.lib.Net;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;

/** The client side of the Skarn: renderers, and the Din map the server sends on request. */
public final class SkarnClient {
    private static final int ASK_EVERY = 20;
    private static int askIn;
    @Nullable
    private static Level level;

    public static void init() {}

    public static void register(ClientSink sink) {
        sink.<SkarnEntity>entity(SkarnContent.CHIPPER.get(), c -> new SkarnRenderer(c, SkarnKind.CHIPPER));
        sink.<SkarnEntity>entity(SkarnContent.RAM.get(), c -> new SkarnRenderer(c, SkarnKind.RAM));
        sink.<SkarnEntity>entity(SkarnContent.LOBBER.get(), c -> new SkarnRenderer(c, SkarnKind.LOBBER));
        sink.<SkarnEntity>entity(SkarnContent.MONOLITH.get(), c -> new SkarnRenderer(c, SkarnKind.MONOLITH));
        sink.<SkarnSpire>entity(SkarnContent.SPIRE.get(), SpireRenderer::new);
        sink.<SkarnShot>entity(SkarnContent.SHOT.get(), ShotRenderer::new);
        sink.<SkarnShot>entity(SkarnContent.SPIRE_SHARD.get(), c -> new ShotRenderer(c, "spire_shard", true));
        sink.<GeodeBlockEntity>blockEntity(SkarnContent.GEODE_ENTITY.get(), GeodeRenderer::new);
        sink.<TurretBlockEntity>blockEntity(SkarnContent.BOLT_TURRET_ENTITY.get(), TurretRenderer::new);
        sink.<TurretBlockEntity>blockEntity(SkarnContent.LENS_TURRET_ENTITY.get(), TurretRenderer::new);
    }

    public static void tick() {
        Level now = Minecraft.getInstance().level;
        if (now != level) {
            level = now;
            DinMap.forget();
            askIn = 0;
        }
        if (askIn > 0) askIn--;
        SkarnRenderer.tick();
        if (++rumble % 6 == 0) rumble();
    }

    private static int rumble;

    /**
     * What a crowd sounds like as a whole. Their steps are their own ({@link SkarnEntity}); from a dozen on there is a rumble under them, which comes
     * from where they are and carries much farther. And now and then one of those close by has something to say.
     */
    private static void rumble() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.isPaused()) return;
        int walking = 0, close = 0;
        SkarnEntity one = null;
        RandomSource random = mc.level.random;
        float each = swell;
        for (Entity e : mc.level.entitiesForRendering()) {
            if (!(e instanceof SkarnEntity s) || s.isDeadOrDying()) continue;
            double d = s.distanceToSqr(mc.player);
            // Each of them with the same chance, without a list
            if (d < 24 * 24 && s.kind() != SkarnKind.COLOSSUS && random.nextInt(++close) == 0) one = s;
            if (d > 96 * 96 || s.pace(1) < 0.5f || s.tuned()) continue;
            walking++;
            float heavy = s.kind() == SkarnKind.CHIPPER ? 0.1f : s.kind() == SkarnKind.MONOLITH ? 0.35f : 0.18f;
            if (each > 0) Loops.tell(Sounds.SKARN_HORDE, 0, s.getId(), s.getX(), s.getY(), s.getZ(), 1, heavy * each);
        }
        swell = Mth.clamp((walking - 10) / 20f, 0, 1);
        if (one == null || random.nextFloat() > 0.05f + Math.min(0.2f, close * 0.01f)) return;
        if (one.tuned()) {
            Sounds.GUARD_IDLE.from(one);
            return;
        }
        one.voice().idle().from(one, 1, one.getVoicePitch());
        if (one.cinder()) Sounds.SKARN_CINDER_IDLE.from(one);
    }

    /** 0 for a few of them, 1 from about thirty on: how much of a horde they are. As of the last look. */
    private static float swell;

    /** Asks the server for a fresh map. Call it as often as you like while a map or a fork is in view; it asks once a second. */
    public static void askDinMap() {
        if (askIn > 0) return;
        askIn = ASK_EVERY;
        Net.sendToServer(DinMap.ASK, new CompoundTag());
    }

    /** The last map the server sent, or null before the first answer. */
    @Nullable
    public static DinMap dinMap() {
        return DinMap.latest();
    }

    /** Seconds since a wave was announced near the player; a large number if none was. */
    public static float waveSeconds() {
        DinMap.Wave w = DinMap.wave();
        return w == null ? 1e6f : (System.nanoTime() - w.nanos()) / 1e9f;
    }

    private SkarnClient() {}
}
