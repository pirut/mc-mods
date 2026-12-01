# War room doctrine (feasibility test C0)

The rules the general and the band leaders follow in the C0 test. The Java reference
(`feud/tactics/DoctrineCommander.java`) and the symbolic implementation in Clojure (`common/src/main/clojure`) both
follow them exactly, so the benchmark compares the same work and `CommanderEquivalenceTest` can demand the same orders
from both. It is a test doctrine, deliberately simple; the real one comes after C0 (DECISIONS.md, D-29).

Distances are in blocks on the ground plane (x, z). `dist(a, b) = hypot(a.x - b.x, a.z - b.z)`.

## Strength

- Threat of the enemy: `10 × health × weaponFactor × (sheltered ? 1.5 : 1) × (elevated ? 1.3 : 1)`, with
  weaponFactor MELEE 1.0, BOW 1.2, FIRE 1.4.
- Strength of a band: `morale × Σ unit.health × roleWeight`, with roleWeight SHIELD 1.2, MELEE 1.0, ARCHER 0.9,
  SCOUT 0.5.
- Total strength: the sum over every band.
- Band centre: the band's own `(x, z)`.

## The general: one plan per band (first rule that holds; `why` is the rule's name)

1. `broken`: morale < 0.25 → RETREAT
2. `outmatched`: total strength < 0.6 × threat → RETREAT
3. `sheltered-foe`: the enemy is sheltered and the band has at least 2 archers → SIEGE
4. `night-ambush`: night, dist(band, enemy) > 48 and the enemy's weapon is BOW → AMBUSH
5. `far-harass`: dist(band, enemy) > 64 and archers are at least 30 % of the band's units → HARASS
6. `press`: otherwise → ASSAULT

Plans come out in the order of `Field.bands`.

## A leader: one order per unit (in the order of `Band.units`; `i` is the unit's index in its band)

First, for every plan but AMBUSH: `wounded`: unit.health < 0.25 → FALL_BACK to the retreat point.

Otherwise, by plan:

- RETREAT: every unit → FALL_BACK to the retreat point, why `retreat`.
- SIEGE: SHIELD → SHIELD_WALL on the ring of radius 12; ARCHER → FIRE on ring 20; MELEE → HOLD on ring 16; SCOUT →
  SCOUT on ring 32. Why `siege-<role>` (role in lower case).
- AMBUSH: SCOUT → SCOUT to the point 16 blocks from the band centre toward the enemy; every other unit → HOLD at
  band centre + (2 × (i mod 5) − 4, 2 × ⌊i / 5⌋ mod 10 − 4). Why `ambush-<role>`.
- HARASS: ARCHER → FIRE on ring 24; every other unit → HOLD on ring 30. Why `harass-<role>`.
- ASSAULT: SHIELD → ADVANCE on ring 3; MELEE with i odd → FLANK to the side point (±8, radius 4); MELEE with i even →
  ADVANCE on ring 3; ARCHER → FIRE on ring 16; SCOUT → FLANK to the side point (±16, radius 4). Why `assault-<role>`.

Points:

- Unit vector from the band centre to the enemy: `u = (enemy − centre) / max(1e-9, dist(centre, enemy))`; its
  perpendicular `p = (−u.z, u.x)`.
- Retreat point: `centre − 24 × u`.
- Ring of radius r: the enemy position + r × (cos a, sin a), with `a = 2π × i / n + band.id × 0.7`, n the band's
  number of units.
- Side point (±s, radius r): `enemy − r × u + side × s × p`, with side = +1 for even i, −1 for odd i.

Jitter, applied to every order's point last: `rng = new java.util.Random(seed ^ (unit.id × 0x9E3779B97F4A7C15L))`,
then `x += rng.nextDouble() × 2 − 1` and then `z += rng.nextDouble() × 2 − 1`. Seeding per unit keeps the orders the
same whatever thread or order the leaders run in.

`plan` and `lead` use the same `seed` argument; the general draws no random numbers.
