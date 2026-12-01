"""Compare fixed material samples from the plain and immersive Fabric portal runs."""
import statistics
import sys
from pathlib import Path

from PIL import Image

root = Path(sys.argv[1])


def sample(pack, view, bounds):
    path = root / pack / f"water-{view}.png"
    with Image.open(path) as image:
        box = tuple(round(v * image.size[i % 2]) for i, v in enumerate(bounds))
        pixels = list(image.convert("RGB").crop(box).getdata())
    return tuple(statistics.median(channel) for channel in zip(*pixels))


errors = []
for view, material, bounds in [
    ("forward", "water", (.34, .64, .36, .66)),
    ("forward", "red glass", (.19, .48, .22, .52)),
    ("reverse", "water", (.48, .64, .52, .66)),
]:
    ref, portal = (sample(pack, view, bounds) for pack in ("Fabric", "Fabric-ImmersivePortals"))
    print(f"{view} {material}: direct RGB {ref}, immersive RGB {portal}", flush=True)
    if not (ref[2] > ref[0] + 20 if material == "water" else ref[0] > ref[2] + 12):
        errors.append(f"{view}: reference {material} missing")
    if max(abs(a - b) for a, b in zip(ref, portal)) > 24:
        errors.append(f"{view}: {material} changed")

# The Nether-side diamond wall must actually be visible through the lit aperture.
red, green, blue = sample("Fabric-ImmersivePortals", "forward", (.65, .48, .68, .52))
if min(green, blue) < red + 35:
    errors.append("Nether marker missing through forward aperture")

if errors:
    sys.exit(", ".join(errors))
