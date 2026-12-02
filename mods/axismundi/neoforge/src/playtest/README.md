# Axis Mundi client play-test (CI only)

The Axis Mundi client play-test workflow runs Minecraft 1.21.1 on Linux Actions runners under Xvfb and llvmpipe.
The scenario, evidence recorder and reference-image comparisons live in `common/src/playtest`. NeoForge loads it from its playtest source set. Fabric uses the existing retailTest driver and shared packtest portal fixture. The workflow inspects the Axis and Chunks3 release jars.

Gameplay and visuals run in parallel disposable worlds of seed 1729. Gameplay keeps the linked portal, spawn
and dragon lifecycle stations together. Visuals includes creative flight, an equipped elytra glide, the lower
transition vent, and matched Axis/vanilla views. The vent station searches candidates within 512 blocks of world spawn in distance order.
It climbs from the natural Nether floor to the Overworld landing and descends again. If all
candidates are sealed, the disposable fixture is diagnostic and §4.5 is inconclusive.

The graphics jobs repeat the visual stations with pinned Sodium and Iris, first with shaders off, then with
MakeUp Ultra Fast 9.6b (LGPL-3.0-or-later). The software-rendered shader jobs split the altitude sweeps and reference images across runners. Fabric's portal job creates a linked shaft without Immersive
Portals and reopens the same save with 6.0.6. The retail driver checks the saved link, samples the remote
marker through the aperture and walks out and back.

Each scenario artifact includes screenshots, the Axis-left/vanilla-right composites under
`screenshots/compare`, logs, and `playtest-report.json`. A failed or unresolved selected check fails the job.

The dedicated `end-fog` station on each loader uses seed 20261130. With the dragon alive, it moves the camera at
X 122, Z 112 from Y 660 to 690, saving one image per block and a contact sheet. It measures the terrain fog end
on every rendered frame, including between screenshots. The allowed step is 5% of the clear-to-boss range plus
0.01 block for float rounding (maximum smoothstep slope 1.5, maximum progress 1/30 per frame). Both endpoints
are checked so a renderer that ignores the boss fog fails too.
