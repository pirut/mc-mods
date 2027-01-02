package io.github.pirut.clamorworks.client.sound;

import io.github.pirut.clamorworks.core.Spots;
import io.github.pirut.clamorworks.core.Spots;
import io.github.pirut.clamorworks.core.belt.BeltGraph;
import io.github.pirut.clamorworks.core.settings.AllSettings;
import io.github.pirut.clamorworks.core.sound.Chorus;
import io.github.pirut.clamorworks.logistics.BeltWorld;
import io.github.pirut.clamorworks.world.Hum;
import io.github.pirut.clamorworks.world.Sounds;
import io.github.pirut.clamorworks.world.Sounds.Sound;
import io.github.pirut.clamorworks.world.Spot;
import io.github.pirut.clamorworks.world.Spot;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Everything that sounds as long as it runs. Things say so through {@link Hum}; what is out of earshot is dropped at once, so a factory costs
 * what stands round the player and no more. {@link Chorus} makes at most 32 voices of the rest, and each of them is one looping sound here.
 *
 * <p>How loud a voice is follows from the distance by our own curve, not the game's, as a voice stands for many things at many distances. The
 * volume sliders work as for any other sound. A loop that the game has dropped (a slider at 0, {@code /stopsound}, new resources) comes back by itself.
 */
public final class Loops implements Hum.Ear {
    /** @param tone keeps belts of different tiers apart, which hum at different pitches */
    private record Kind(Sound sound, int tone) {}

    private static final Chorus<Kind> CHORUS = new Chorus<>();
    /** Ticks before a loop that the game didn't take is tried again. */
    private static final int AGAIN = 80;
    /** Short sounds of which there could be hundreds: so many at once, and one more every so many ticks. */
    private static final int TAPS = 4;
    private static final float TAP_BACK = 0.6f;

    @Nullable
    private static Level level;
    private static Vec3 ear = Vec3.ZERO;
    private static int clock;
    private static float taps = TAPS;
    /** The player's own setting. */
    private static float hum = 1;

    public static void init() {
        Hum.ear = new Loops();
    }

    /** End of every client tick while a level is loaded and the game is not paused. */
    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != level) {
            silence();
            level = mc.level;
        }
        if (mc.level == null || mc.player == null) return;
        ear = mc.gameRenderer.getMainCamera().getPosition();
        clock++;
        taps = Math.min(TAPS, taps + TAP_BACK);
        belts(mc.level);
        hum = (float) AllSettings.HUM.number();
        CHORUS.most(AllSettings.HUM_VOICES.whole());
        CHORUS.tick(ear.x, ear.y, ear.z);
        SoundManager manager = mc.getSoundManager();
        for (Chorus.Voice<Kind> v : CHORUS.voices()) {
            if (v.player instanceof Part p && (manager.isActive(p) || clock < p.again)) continue;
            Part p = new Part(v);
            v.player = p;
            manager.play(p);
        }
    }

    private static void silence() {
        for (Chorus.Voice<Kind> v : CHORUS.voices()) if (v.player instanceof Part p) p.end();
        CHORUS.clear();
    }

    /** One voice. */
    private static final class Part extends AbstractTickableSoundInstance {
        private final Chorus.Voice<Kind> voice;
        private final int again = clock + AGAIN;

        Part(Chorus.Voice<Kind> voice) {
            super(voice.kind.sound.get(), voice.kind.sound.source, SoundInstance.createUnseededRandom());
            this.voice = voice;
            looping = true;
            delay = 0;
            attenuation = Attenuation.NONE;
            follow();
        }

        private void follow() {
            x = voice.x;
            y = voice.y;
            z = voice.z;
            volume = voice.volume * hum;
            pitch = voice.pitch;
        }

        void end() {
            stop();
        }

        @Override
        public boolean canStartSilent() {
            return true;
        }

        @Override
        public void tick() {
            if (voice.over() || voice.player != this) stop();
            else follow();
        }
    }

    // ------------------------------------------------------------------ who sounds

    @Override
    public void block(BlockPos pos, Sound loop, float pitch, float loud) {
        tell(loop, 0, Spot.key(pos), pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, pitch, loud);
    }

    @Override
    public void entity(Entity e, Sound loop, float pitch, float loud) {
        tell(loop, 0, e.getId(), e.getX(), e.getY() + e.getBbHeight() * 0.5, e.getZ(), pitch, loud);
    }

    /** For things that are neither: {@code who} tells one from another of its kind. Client thread, at least every half second. */
    public static void tell(Sound loop, int tone, long who, double x, double y, double z, float pitch, float loud) {
        double dx = x - ear.x, dy = y - ear.y, dz = z - ear.z, far = loop.range + 2;
        if (loud <= 0 || dx * dx + dy * dy + dz * dz > far * far) return;
        CHORUS.tell(new Kind(loop, tone), who, x, y, z, pitch, Math.min(1, loud), loop.range);
    }

    /** A short sound of something there are hundreds of: what is too far away, and what would be too much at once, is left out. */
    @Override
    public void tap(Level in, BlockPos pos, Sound sound, float volume, float pitch) {
        double d = ear.distanceToSqr(Vec3.atCenterOf(pos)), r = sound.range;
        if (taps < 1 || d > r * r || in != level) return;
        // When there is little left, what is near comes first
        if (taps < TAPS / 2f && d > r * r * 0.2) return;
        taps--;
        sound.at(in, pos, volume, pitch);
    }

    // ------------------------------------------------------------------ belts

    /** Blocks round the player in which belts are looked for, and how many layers that is. */
    private static final int AROUND = 9, LAYERS = 9;

    /** One layer a tick, so each belt near by is asked about twice a second, however many there are elsewhere. */
    private static void belts(Level level) {
        BeltWorld world = BeltWorld.of(level);
        int y = Mth.floor(ear.y) - 5 + clock % LAYERS, cx = Mth.floor(ear.x), cz = Mth.floor(ear.z);
        for (int x = cx - AROUND; x <= cx + AROUND; x++) {
            for (int z = cz - AROUND; z <= cz + AROUND; z++) {
                BeltGraph.Cell<ItemStack> c = world.cell(x, y, z);
                if (c == null) continue;
                // An empty belt runs all the same; one that is backed up stands
                boolean empty = c.count(0) + c.count(1) == 0, runs = empty || c.moving(0) || c.moving(1);
                if (!runs) continue;
                int speed = c.spec.speed();
                boolean rush = speed >= 128;
                tell(rush ? Sounds.BELT_RUSH : Sounds.BELT_RUN, speed, Spots.key(x, y, z), x + 0.5, y + 0.3, z + 0.5,
                        rush ? 1 : speed >= 64 ? 1.35f : speed >= 32 ? 1.05f : 0.8f, empty ? 0.45f : 0.8f);
            }
        }
    }
}
