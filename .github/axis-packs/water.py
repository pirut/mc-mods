"""Compare the same Overworld pools in the two installed Fabric packs."""
import statistics
import sys
from pathlib import Path

from PIL import Image

root = Path(sys.argv[1])
for view, bounds in [("forward", (.27, .64, .29, .66)), ("reverse", (.48, .64, .52, .66))]:
    colors = []
    for pack in ("Fabric", "Fabric-ImmersivePortals"):
        path, = (root / f"windows-{pack}").rglob(f"water-{view}.png")
        with Image.open(path) as image:
            box = tuple(round(v * image.size[i % 2]) for i, v in enumerate(bounds))
            pixels = list(image.convert("RGB").crop(box).getdata())
        colors.append(tuple(statistics.median(channel) for channel in zip(*pixels)))
    ref, portal = colors
    print(f"{view}: direct RGB {ref}, immersive RGB {portal}", flush=True)
    assert ref[2] > ref[0] + 20, f"{view}: reference pool missing"
    assert max(abs(a - b) for a, b in zip(ref, portal)) <= 24, f"{view}: water changed"
