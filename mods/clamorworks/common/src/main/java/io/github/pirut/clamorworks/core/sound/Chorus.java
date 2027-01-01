package io.github.pirut.clamorworks.core.sound;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Who of a whole factory is heard. Things near the listener say what they sound like, again and again, for as long as they do; this makes a few
 * voices of them: one for a field of equal things close together, as loud as all of it, which seems to come from where most of it is. The
 * nearest and loudest get a voice, and every voice comes, goes and moves softly.
 *
 * <p>Work grows with what is in earshot and with nothing else. No Minecraft in here; {@code client/sound/Loops} gives the voices a sound.
 *
 * @param <K> what can be one voice: the same sound
 */
public final class Chorus<K> {
    /** Voices at most, all together and of one kind. */
    public static final int MOST = 32, OF_A_KIND = 3;
    /** Blocks round the loudest of a field that count as the same field. */
    public static final double FIELD = 11;
    /** Ticks after which what says nothing any more is taken to be over. */
    public static final int FORGET = 16;
    /** One machine alone is played this loud, so that there is room above it for a field of them. */
    public static final float ALONE = 0.6f;
    /** When all voices together get louder than about so many single machines right here, everything is turned down a little. */
    private static final double PLENTY = 2.2;
    /** Ticks from one look at who is to be heard to the next. */
    public static final int EVERY = 4;
    /** A voice follows its field over to where that is now; farther than this it is another field. */
    private static final double SAME = 26;

    private static final class Source {
        double x, y, z;
        float pitch, loud;
        int told;
        // For the look that is going on
        double gain;
        boolean taken;
    }

    private static final class Kind {
        final Map<Long, Source> sources = new HashMap<>();
        double range;
    }

    /** One sound that is played. What it should be, and what it is just now on the way there. */
    public static final class Voice<K> {
        public final K kind;
        public double x, y, z;
        /** 0..1 and 0.5..2. */
        public float volume, pitch;
        /** For whoever plays it. */
        public Object player;
        private double toX, toY, toZ;
        private float toVolume, toPitch;
        private boolean wanted = true;

        private Voice(K kind) {
            this.kind = kind;
        }

        /** It has faded out: take its sound away. */
        public boolean over() {
            return !wanted && volume < 0.004f;
        }

        private void step() {
            volume += (toVolume - volume) * (toVolume > volume ? 0.16f : 0.13f);
            pitch += (toPitch - pitch) * 0.14f;
            x += (toX - x) * 0.25;
            y += (toY - y) * 0.25;
            z += (toZ - z) * 0.25;
        }
    }

    private final Map<K, Kind> kinds = new HashMap<>();
    private final List<Voice<K>> voices = new ArrayList<>();
    private int clock, most = MOST;

    /** Fewer voices than {@link #MOST}. */
    public void most(int n) {
        most = Math.max(1, Math.min(MOST, n));
    }

    /**
     * Something sounds just now.
     *
     * @param who  tells it from others of its kind: a place, an entity's number
     * @param loud 0..1
     * @param range blocks at which it is just gone
     */
    public void tell(K kind, long who, double x, double y, double z, float pitch, float loud, double range) {
        Kind k = kinds.computeIfAbsent(kind, q -> new Kind());
        k.range = range;
        Source s = k.sources.computeIfAbsent(who, q -> new Source());
        s.x = x;
        s.y = y;
        s.z = z;
        s.pitch = pitch;
        s.loud = loud;
        s.told = clock;
    }

    /** One tick, with the listener there. The voices are in {@link #voices()} afterwards; those that are {@link Voice#over} are gone with the next. */
    public void tick(double ex, double ey, double ez) {
        voices.removeIf(Voice::over);
        if (clock++ % EVERY == 0) look(ex, ey, ez);
        for (Voice<K> v : voices) v.step();
    }

    public List<Voice<K>> voices() {
        return Collections.unmodifiableList(voices);
    }

    /** Another world: nothing of it holds any more. Whoever plays the voices has to stop them first. */
    public void clear() {
        kinds.clear();
        voices.clear();
    }

    // ------------------------------------------------------------------ who is heard

    private static final class Field<K> {
        K kind;
        double x, y, z, power;
        float pitch;
        Voice<K> voice;

        double gain() {
            return Math.min(1, ALONE * Math.sqrt(power));
        }

        /** Who sings already is not silenced for somebody who is hardly louder. */
        double rank() {
            return gain() * (voice == null ? 1 : 1.3);
        }
    }

    private void look(double ex, double ey, double ez) {
        List<Field<K>> fields = new ArrayList<>();
        for (Iterator<Map.Entry<K, Kind>> it = kinds.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<K, Kind> e = it.next();
            e.getValue().sources.values().removeIf(s -> clock - s.told > FORGET);
            if (e.getValue().sources.isEmpty()) it.remove();
            else gather(e.getKey(), e.getValue(), ex, ey, ez, fields);
        }
        for (Voice<K> v : voices) v.wanted = false;
        // Each voice stays with the field that is nearest to where it was
        for (Voice<K> v : voices) {
            Field<K> best = null;
            double near = SAME * SAME;
            for (Field<K> f : fields) {
                if (f.voice != null || !f.kind.equals(v.kind)) continue;
                double d = square(f.x - v.toX, f.y - v.toY, f.z - v.toZ);
                if (d < near) {
                    near = d;
                    best = f;
                }
            }
            if (best != null) best.voice = v;
        }
        fields.sort((a, b) -> Double.compare(b.rank(), a.rank()));
        double all = 0;
        for (int i = 0; i < Math.min(most, fields.size()); i++) all += fields.get(i).gain() * fields.get(i).gain();
        double turned = all > PLENTY ? Math.sqrt(PLENTY / all) : 1;
        for (int i = 0; i < Math.min(most, fields.size()); i++) {
            Field<K> f = fields.get(i);
            Voice<K> v = f.voice;
            if (v == null) {
                // Those on their way out still count
                if (voices.size() >= MOST) continue;
                voices.add(v = new Voice<>(f.kind));
                v.x = f.x;
                v.y = f.y;
                v.z = f.z;
                v.pitch = f.pitch;
            }
            v.wanted = true;
            v.toX = f.x;
            v.toY = f.y;
            v.toZ = f.z;
            v.toPitch = Math.max(0.5f, Math.min(2, f.pitch));
            v.toVolume = (float) (f.gain() * turned);
        }
        for (Voice<K> v : voices) if (!v.wanted) v.toVolume = 0;
    }

    /** Makes fields of what is in earshot: the loudest at the listener's ear first, and everything close to it. */
    private void gather(K kind, Kind k, double ex, double ey, double ez, List<Field<K>> out) {
        List<Source> heard = new ArrayList<>(k.sources.size());
        for (Source s : k.sources.values()) {
            double d = Math.sqrt(square(s.x - ex, s.y - ey, s.z - ez));
            s.gain = s.loud * falls(d / k.range);
            s.taken = false;
            if (s.gain > 0.01) heard.add(s);
        }
        for (int n = 0; n < OF_A_KIND; n++) {
            Source first = null;
            for (Source s : heard) if (!s.taken && (first == null || s.gain > first.gain)) first = s;
            if (first == null) return;
            Field<K> f = new Field<>();
            f.kind = kind;
            double pitch = 0;
            for (Source s : heard) {
                // The last one takes all that are left
                if (s.taken || n < OF_A_KIND - 1 && square(s.x - first.x, s.y - first.y, s.z - first.z) > FIELD * FIELD) continue;
                s.taken = true;
                double w = s.gain * s.gain;
                f.power += w;
                f.x += w * s.x;
                f.y += w * s.y;
                f.z += w * s.z;
                pitch += w * s.pitch;
            }
            f.x /= f.power;
            f.y /= f.power;
            f.z /= f.power;
            f.pitch = (float) (pitch / f.power);
            out.add(f);
        }
    }

    /** How much of a sound is left at a share of its range: all of it right there, nothing at the end, and no edge anywhere. */
    public static double falls(double share) {
        return share >= 1 ? 0 : Math.pow(1 - share, 1.4);
    }

    private static double square(double x, double y, double z) {
        return x * x + y * y + z * z;
    }
}
