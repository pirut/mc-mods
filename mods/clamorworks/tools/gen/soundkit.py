"""What the sounds of sounds.py are made of: struck metal, stone, wood, bells, crystal, steam, bubbles, motors, and how loud they come out.

Everything is a mono numpy array at 44.1 kHz. Nothing is recorded: a struck thing is a sum of decaying partials that are not in tune with each
other, rubble and steam are noise shaped in time and pitch. All chance comes from generators that are seeded by name, so a sound comes out the
same every time.

A loop is made on a ring: noise is shaped by its spectrum over the whole length (so its end runs into its start), steady tones have a whole number
of swings, and what is struck near the end rings on at the beginning (Ring.put).
"""
import subprocess
import zlib

import numpy as np
from scipy.signal import butter, lfilter, sosfilt

SR = 44100
TAU = 2 * np.pi


def rng(name):
    return np.random.default_rng(zlib.crc32(name.encode()))


def n(sec):
    return int(round(sec * SR))


def axis(sec):
    return np.arange(n(sec)) / SR


# ------------------------------------------------------------------------------------------------------------- shapes in time
def decay(sec, tau, attack=0.0012):
    """Up at once, then down by half a lot of times: what is struck."""
    t = axis(sec)
    return (1 - np.exp(-t / max(attack, 1e-5))) * np.exp(-t / tau)


def swell(sec, up, hold=0.0, down=None):
    """Up, stay, down, on smooth slopes. Seconds."""
    down = sec - up - hold if down is None else down
    t = axis(sec)
    k = np.clip(t / max(up, 1e-4), 0, 1)
    k = k * k * (3 - 2 * k)
    d = np.clip((t - up - hold) / max(down, 1e-4), 0, 1)
    return k * (1 - d * d * (3 - 2 * d))


def points(sec, pts):
    """A line through (seconds, value)."""
    return np.interp(axis(sec), [p[0] for p in pts], [p[1] for p in pts])


def fade(x, a=0.001, b=0.01):
    """No click at either end."""
    x = np.array(x, dtype=float)
    i, j = min(len(x), n(a)), min(len(x), n(b))
    if i: x[:i] *= np.linspace(0, 1, i)
    if j: x[-j:] *= np.cos(np.linspace(0, np.pi / 2, j)) ** 2
    return x


def mix(*parts):
    """Adds sounds: each an array, or (array, start in seconds), or (array, start, gain)."""
    ps = [p if isinstance(p, tuple) else (p,) for p in parts]
    ps = [(p[0], n(p[1]) if len(p) > 1 else 0, p[2] if len(p) > 2 else 1.0) for p in ps]
    out = np.zeros(max(len(a) + s for a, s, g in ps))
    for a, s, g in ps: out[s:s + len(a)] += a * g
    return out


def unit(x):
    """So that its loudest point is 1."""
    return x / (np.max(np.abs(x)) + 1e-12)


# ------------------------------------------------------------------------------------------------------------- noise
def band(x, lo=None, hi=None, order=2):
    nyq = SR / 2
    if lo and hi: sos = butter(order, [lo / nyq, min(hi, nyq * 0.98) / nyq], 'band', output='sos')
    elif lo: sos = butter(order, lo / nyq, 'high', output='sos')
    else: sos = butter(order, min(hi, nyq * 0.98) / nyq, 'low', output='sos')
    return sosfilt(sos, x)


def hiss(r, sec, lo, hi, order=2):
    """Noise between two pitches, with a level of about 1."""
    lead = n(0.02)
    x = band(r.standard_normal(n(sec) + lead), lo, hi, order)[lead:]
    return x / (np.sqrt(np.mean(x * x)) + 1e-9)


def sweep(r, sec, f0, f1, width=0.6, curve=1.0):
    """Noise whose pitch moves from f0 to f1: a swish. Made of overlapping grains, each filtered for its moment."""
    size, hop = 1024, 256
    total = n(sec)
    out = np.zeros(total + size)
    win = np.hanning(size)
    f = np.fft.rfftfreq(size, 1 / SR) + 1
    for s in range(0, total, hop):
        k = (s / total) ** curve
        c = f0 * (f1 / f0) ** k
        shape = np.exp(-0.5 * (np.log2(f / c) / width) ** 2)
        g = np.fft.irfft(np.fft.rfft(r.standard_normal(size)) * shape, size)
        out[s:s + size] += g * win
    out = out[:total]
    return out / (np.sqrt(np.mean(out * out)) + 1e-9)


def ring_noise(r, count, shape):
    """Noise that runs in a ring of so many samples. shape: a function of frequency (Hz, an array) giving the strength."""
    f = np.fft.rfftfreq(count, 1 / SR)
    spec = (r.standard_normal(len(f)) + 1j * r.standard_normal(len(f))) * shape(np.maximum(f, 1))
    spec[0] = 0
    x = np.fft.irfft(spec, count)
    return x / (np.sqrt(np.mean(x * x)) + 1e-12)


def hump(lo, hi, slope=2.0):
    """A band for ring_noise: flat between lo and hi, falling off on both sides."""
    return lambda f: 1 / np.sqrt(1 + (lo / f) ** (2 * slope)) / np.sqrt(1 + (f / hi) ** (2 * slope))


# ------------------------------------------------------------------------------------------------------------- struck things
def partials(sec, freqs, amps, taus, r=None, detune=0.0, attack=0.0006):
    """Decaying tones."""
    t = axis(sec)
    out = np.zeros(len(t))
    for i, (f, a, d) in enumerate(zip(freqs, amps, taus)):
        if f > 15000: continue
        if r is not None:
            f = f * (1 + detune * r.standard_normal())
            ph = r.uniform(0, TAU)
        else:
            ph = 0
        out += a * np.exp(-t / d) * np.sin(TAU * f * t + ph)
    return out * (1 - np.exp(-t / attack))


BAR = (1, 2.756, 5.404, 8.933, 13.345, 18.64)
PLATE = (1, 1.51, 1.94, 2.38, 2.95, 3.53, 4.21, 4.77, 5.66, 6.53, 7.9, 9.3)


def metal(r, sec, f, ring=0.2, bright=0.6, ratios=PLATE, hit=0.5, detune=0.012):
    """Struck iron: f its lowest partial, ring how long that sounds, bright how strong and long the high ones are, hit the knock itself."""
    k = np.arange(len(ratios))
    fr = f * np.array(ratios)
    amps = bright ** (k * 0.34) * r.uniform(0.5, 1, len(k))
    taus = ring * (0.35 + 0.65 * bright) ** (k * 0.5) + 0.004
    x = unit(partials(sec, fr, amps, taus, r, detune))
    c = hiss(r, min(sec, 0.03), max(300, f), min(14000, f * 14)) * decay(min(sec, 0.03), 0.004, 0.0003)
    return mix(x, (unit(c), 0, hit))


def stone(r, sec, f, damp=0.03, grit=0.6, body=0.5, modes=9):
    """Stone on stone: many short, low partials close together, a knock, and grit that breaks off."""
    fr = f * np.cumprod(np.concatenate([[1], r.uniform(1.18, 1.62, modes - 1)]))
    amps = r.uniform(0.5, 1, modes) * np.linspace(1, 0.35, modes)
    taus = damp * np.linspace(1, 0.35, modes) * r.uniform(0.7, 1.2, modes)
    x = unit(partials(sec, fr, amps, taus, r, 0.01, 0.0004))
    knock = unit(hiss(r, sec, f * 0.8, f * 9) * decay(sec, damp * 0.45, 0.0004))
    low = thump(sec, f * 0.55, f * 0.28, damp * 1.8)
    return mix(x * 0.9, (knock, 0, grit), (low, 0, body))


def wood(r, sec, f, damp=0.045, hollow=0.6):
    """A knock on a plank or a crate."""
    x = partials(sec, f * np.array([1, 2.57, 4.1, 5.9, 8.2]), [1, hollow, 0.35, 0.22, 0.12], damp * np.array([1, 0.6, 0.42, 0.3, 0.2]), r, 0.02)
    c = unit(hiss(r, sec, f, f * 10) * decay(sec, 0.005, 0.0003))
    return mix(unit(x), (c, 0, 0.35))


def thump(sec, f0, f1, tau, attack=0.0015):
    """The body of a blow: a low tone that falls."""
    t = axis(sec)
    f = f1 + (f0 - f1) * np.exp(-t / (tau * 0.4))
    return np.sin(TAU * np.cumsum(f) / SR) * (1 - np.exp(-t / attack)) * np.exp(-t / tau)


def bell(r, sec, f, ring=3.0, bright=0.7, shimmer=0.0016):
    """A cast bell by its own partials: hum, prime, tierce, quint, nominal and those above. Each is two tones a hair apart, which makes it beat."""
    table = [(0.5, 0.55, 1.0), (1, 0.85, 0.62), (1.19, 0.75, 0.5), (1.5, 0.3, 0.36), (2, 1.0, 0.33), (2.51, 0.45, 0.2), (2.67, 0.38, 0.18), (3.01, 0.5, 0.17),
             (4.17, 0.42, 0.11), (5.43, 0.3, 0.075), (6.8, 0.22, 0.05), (8.2, 0.16, 0.035)]
    out = np.zeros(n(sec))
    for k, (ratio, amp, life) in enumerate(table):
        a = amp * bright ** max(0, k - 4)
        for side in (-1, 1):
            out += partials(sec, [f * ratio * (1 + side * shimmer * r.uniform(0.6, 1.3))], [a * 0.5], [ring * life], r, 0, 0.0015)
    return unit(out)


def crystal(r, sec, f, ring=0.5, air=0.12, attack=0.004, count=6):
    """Glass and crystal: few high partials, a soft start, a breath of air."""
    ratios = np.array([1, 2.32, 4.25, 6.63, 9.38, 12.2])[:count]
    amps = np.array([1, 0.85, 0.6, 0.42, 0.25, 0.12])[:count] * r.uniform(0.75, 1.1, count)
    x = np.zeros(n(sec))
    for side in (-1, 1): x += partials(sec, f * ratios * (1 + side * 0.0021), amps, ring * np.array([1, 0.75, 0.55, 0.4, 0.28, 0.2])[:count], r, 0.002, attack)
    return mix(unit(x), (unit(hiss(r, sec, f * 2, min(14000, f * 9)) * decay(sec, ring * 0.25, attack)), 0, air))


def bubble(sec, f, rise=0.5, tau=0.03):
    """One bubble: a tone that climbs as it bursts."""
    t = axis(sec)
    return np.sin(TAU * np.cumsum(f * (1 + rise * t / sec)) / SR) * (1 - np.exp(-t / 0.002)) * np.exp(-t / tau)


def chunks(r, sec, count, f, damp=0.02, spread=1.0, when=None, size=(0.3, 1)):
    """Rubble: so many small stones, each a knock of its own. when: how likely a moment is, as a curve over the time; None is early more than late."""
    out = np.zeros(n(sec) + n(0.2))
    for _ in range(count):
        k = r.random() ** 1.8 if when is None else when(r)
        s = int(np.clip(k, 0, 0.999) * n(sec))
        g = stone(r, 0.12, f * 2 ** r.uniform(-spread, spread), damp * r.uniform(0.5, 1.3), 0.8, 0.25, 6) * r.uniform(*size) * (1 - 0.6 * k)
        out[s:s + len(g)] += g
    return out[:n(sec)]


def gravel(r, sec, rate, lo, hi, tau=0.004, env=None):
    """Grit that is ground or poured: hundreds of tiny grains a second, each ringing for a moment at its own pitch."""
    total = n(sec)
    out = np.zeros(total + 2000)
    for _ in range(int(rate * sec)):
        s = r.integers(0, total)
        f = lo * (hi / lo) ** r.random()
        d = tau * r.uniform(0.5, 1.8)
        m = min(1500, n(d * 6))
        t = np.arange(m) / SR
        g = np.exp(-t / d) * np.sin(TAU * f * t + r.uniform(0, TAU)) * r.random() ** 2
        out[s:s + m] += g * (1 if env is None else env[s])
    return unit(out[:total])


# ------------------------------------------------------------------------------------------------------------- loops
class Ring:
    """A loop under construction: everything put into it goes round."""

    def __init__(self, sec, name):
        self.sec, self.count = sec, n(sec)
        self.x = np.zeros(self.count)
        self.t = np.arange(self.count) / SR
        self.r = rng(name)

    def whole(self, hz):
        """The nearest pitch or pace that fits a whole number of times."""
        return max(1, round(hz * self.sec)) / self.sec

    def put(self, sound, at, gain=1.0):
        s = int(at * SR) % self.count
        for a in range(0, len(sound), self.count):
            p = sound[a:a + self.count]
            k = min(len(p), self.count - s)
            self.x[s:s + k] += p[:k] * gain
            self.x[:len(p) - k] += p[k:] * gain
        return self

    def add(self, x, gain=1.0):
        self.x += x * gain
        return self

    def noise(self, lo, hi, slope=2.0):
        return ring_noise(self.r, self.count, hump(lo, hi, slope))

    def slow(self, hz, depth=0.5):
        """A slow, irregular coming and going around 1."""
        x = ring_noise(self.r, self.count, lambda f: np.exp(-(f / hz) ** 2))
        return np.clip(1 + depth * x / 2, 0, 3)

    def wave(self, hz, depth=1.0, phase=0.0, power=1.0):
        """A steady coming and going between 1 - depth and 1."""
        w = (0.5 + 0.5 * np.sin(TAU * self.whole(hz) * self.t + phase)) ** power
        return 1 - depth + depth * w

    def tone(self, hz, amps, wobble=0.0, pace=1.0, phase=None):
        """Harmonics of a steady pitch, with a slight wobble in it."""
        f = self.whole(hz)
        bend = 0
        if wobble:
            b = ring_noise(self.r, self.count, lambda q: np.exp(-(q / pace) ** 2))
            b = np.cumsum(b - b.mean()) / SR
            # What is left at the end is taken out evenly, so that the ring closes
            bend = wobble * f * TAU * (b - np.linspace(0, b[-1], self.count))
        out = np.zeros(self.count)
        for k, a in enumerate(amps, 1):
            if a and f * k < 16000: out += a * np.sin(k * (TAU * f * self.t + bend) + (self.r.uniform(0, TAU) if phase is None else phase))
        return out / (np.sqrt(np.sum(np.square(amps)) / 2) + 1e-9)

    def often(self, rate, make, jitter=1.0, gain=(0.4, 1)):
        """Many small things at random moments."""
        count = max(1, int(round(rate * self.sec)))
        for i in range(count):
            at = (i + jitter * self.r.random()) / count * self.sec
            self.put(make(self.r), at, self.r.uniform(*gain))
        return self

    def warp(self, sound, lo=None, hi=None):
        """Filters what is in the ring so far as a ring."""
        self.x = around(self.x, lo, hi)
        return self


def around(x, lo=None, hi=None, slope=2.0):
    """Filters a loop so that it stays one."""
    f = np.maximum(np.fft.rfftfreq(len(x), 1 / SR), 1)
    g = np.ones(len(f))
    if lo: g /= np.sqrt(1 + (lo / f) ** (2 * slope))
    if hi: g /= np.sqrt(1 + (f / hi) ** (2 * slope))
    return np.fft.irfft(np.fft.rfft(x) * g, len(x))


def soft(x, drive=1.0):
    """Bends the peaks over, which adds some dirt."""
    return np.tanh(x * drive) / np.tanh(drive)


# ------------------------------------------------------------------------------------------------------------- loudness
def _k_weight():
    """The two filters of ITU-R BS.1770 for 44.1 kHz."""
    f0, g, q = 1681.974450955533, 3.999843853973347, 0.7071752369554196
    k = np.tan(np.pi * f0 / SR)
    vh, vb = 10 ** (g / 20), (10 ** (g / 20)) ** 0.4996667741545416
    a0 = 1 + k / q + k * k
    b1 = np.array([(vh + vb * k / q + k * k) / a0, 2 * (k * k - vh) / a0, (vh - vb * k / q + k * k) / a0])
    a1 = np.array([1, 2 * (k * k - 1) / a0, (1 - k / q + k * k) / a0])
    f0, q = 38.13547087602444, 0.5003270373238773
    k = np.tan(np.pi * f0 / SR)
    a2 = np.array([1, 2 * (k * k - 1) / (1 + k / q + k * k), (1 - k / q + k * k) / (1 + k / q + k * k)])
    return (b1, a1), (np.array([1.0, -2.0, 1.0]), a2)


_K = _k_weight()


def weighted(x):
    for b, a in _K: x = lfilter(b, a, x)
    return x


def loudness(x, loop=False):
    """LUFS: of a loop as a whole; of anything else in its loudest 400 ms (the ear's own span), with silence around it if it is shorter."""
    if loop:
        y = weighted(np.concatenate([x, x]))[len(x):]
        return -0.691 + 10 * np.log10(np.mean(y * y) + 1e-12)
    y = weighted(np.concatenate([x, np.zeros(n(0.4))]))
    c = np.concatenate([[0], np.cumsum(y * y)])
    w = n(0.4)
    return -0.691 + 10 * np.log10(np.max(c[w:] - c[:-w]) / w + 1e-12)


def limit(x, top, loop=False):
    """Holds the peaks under a ceiling by turning it down for a moment around them."""
    a = np.abs(x)
    if a.max() <= top: return x
    w = n(0.003)
    pad = (lambda v: np.concatenate([v[-2 * w:], v, v[:2 * w]])) if loop else (lambda v: np.concatenate([np.zeros(2 * w), v, np.zeros(2 * w)]))
    from scipy.ndimage import maximum_filter1d
    g = np.minimum(1, top / (maximum_filter1d(pad(a), 2 * w + 1) + 1e-9))
    k = np.hanning(2 * w + 1)
    g = np.convolve(g, k / k.sum(), 'same')[2 * w:-2 * w]
    return x * g


TOP = 0.80


def level(x, lufs, loop=False, top=TOP):
    """Brings a sound to a loudness, with its peaks held."""
    x = unit(x)
    for _ in range(8):
        d = lufs - loudness(x, loop)
        x = limit(x * 10 ** (d / 20), top, loop)
        if abs(d) < 0.05: break
    return x


# ------------------------------------------------------------------------------------------------------------- files
def click(x):
    """How much the place where a loop's end meets its start stands out from the rest of it: above 1.6 it may be heard."""
    bend, w = np.abs(np.diff(x, 2)), n(0.02)
    there = np.abs(np.diff(np.concatenate([x[-w:], x[:w]]), 2))[w - 12:w + 12].max()
    step = abs(x[0] - x[-1]) / (np.percentile(np.abs(np.diff(x)), 99.5) + 1e-9)
    return max(there / (np.percentile(bend, 99.8) + 1e-9), step)


def encode_loop(x, path, tries=6):
    """The codec is a little off at both ends of a file. A loop has no beginning, so it is cut open where that shows least."""
    w = n(0.03)
    power = np.convolve(np.concatenate([x[-w:] ** 2, x ** 2, x[:w] ** 2]), np.ones(2 * w + 1) / (2 * w + 1), 'valid')
    bend = np.abs(np.roll(x, -1) - x) + np.abs(x)
    best = (9e9, 0)
    for part in np.array_split(np.arange(len(x)), tries):
        s = part[np.argmin(power[part] / power.mean() + 3 * bend[part] / np.abs(x).max())]
        encode(np.roll(x, -s), path)
        best = min(best, (click(decode(path)), int(s)))
        if best[0] < 0.5: break
    if best[1] != s: encode(np.roll(x, -best[1]), path)


def encode(x, path, rate='40k'):
    """Mono Ogg Vorbis, the same bytes for the same sound."""
    pcm = (np.clip(x, -1, 1) * 32767).astype('<i2').tobytes()
    subprocess.run(['ffmpeg', '-v', 'error', '-y', '-f', 's16le', '-ar', str(SR), '-ac', '1', '-i', '-', '-c:a', 'libvorbis', '-b:a', rate, '-map_metadata', '-1',
                    '-fflags', '+bitexact', '-flags:a', '+bitexact', '-serial_offset', '0', '-f', 'ogg', path], input=pcm, check=True)


def decode(path):
    out = subprocess.run(['ffmpeg', '-v', 'error', '-i', path, '-f', 'f32le', '-ac', '1', '-ar', str(SR), '-'], check=True, capture_output=True).stdout
    return np.frombuffer(out, '<f4').astype(float)
