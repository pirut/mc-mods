# Fonts

Downloaded from [google/fonts](https://github.com/google/fonts) at commit
`5026800714d07231937d92eb4cceabf06e05d74e`. Each family is under the SIL Open Font License 1.1; its `OFL.txt` ships
next to it and must ship wherever its files go.

| File | google/fonts path | SHA-256 |
|---|---|---|
| `jersey15/Jersey15-Regular.ttf` | `ofl/jersey15/Jersey15-Regular.ttf` | `dbe00479d62bb3b9fcf0d28f88a021ffc4bd7b01d6ad5c6f74b5fa371bb210ed` |
| `inter/Inter[opsz,wght].ttf` | `ofl/inter/Inter[opsz,wght].ttf` | `29160a80ff49ddcab2c97711247e08b1fab27a484a329ce8b813d820dc559031` |
| `jetbrainsmono/JetBrainsMono[wght].ttf` | `ofl/jetbrainsmono/JetBrainsMono[wght].ttf` | `48715a42ec242c21e9f02692891e147d022299a52e48d5e413e1a942193ffeda` |

`build.py` makes static instances from the variable fonts (Inter 400/600/700 at `opsz` 14, JetBrains Mono 500/700),
outlines every word in the SVG exports, and embeds WOFF2 subsets in `brand-guide.html`.

Jersey 15 is drawn on a 50-unit grid: one font-pixel is 50 units, the cap height is 15 font-pixels. The wordmark is
tracked +1 font-pixel (50 units).
