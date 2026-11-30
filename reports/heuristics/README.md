# Reading the LRTA* heuristic replays

Start with `matches/01-lrta-heuristics/escape/Concave03_CombBays40/`.
Open `01-full.bc26` in the Battlecode client, enable indicator dots/lines,
and select the **team-A baby rat** to see its indicator text. Team B is not
painted, so two different heuristic maps cannot obscure one another.

Every map folder has three synchronized replays:

| File | Overlay |
| --- | --- |
| `01-full.bc26` | One dot on every tile, including gray dots on known walls |
| `02-updates.bc26` | Dots only where the numerical heuristic increased during that turn |
| `00-control.bc26` | No drawing; retains debug metadata for equivalence checks |

Both views show **post-backup** heuristic values, after that turn's learning.
Updates-only means actual increases, not all expanded states, first-time
caching of the default heuristic, or changes caused by resetting the target.
Dots are per-frame, not a cumulative history. Target-assignment frames have
no update dots; once the rat finishes, the full map remains visible and the
updates view becomes empty.

## Colors and exact values

![Heuristic legend](legend.png)

Colors use **local contrast**, not a fixed absolute scale: `h(tile) - h0`,
where `h0` is the post-backup heuristic at the **search origin** (the rat's
position before its move). The robot's indicator prints the numerical `h0`.
Blue is lower, white is equal, and red is higher. Differences beyond -8/+8
saturate. Every tile uses the same scale within a frame and both views use
identical colors. As `h0` changes between frames, an unchanged tile can change
color; consult the updates-only view to distinguish actual learning.

Known impassable terrain is gray. Unknown tiles, including walls not yet seen
by the robot, retain the planner's optimistic heuristic coloring. This view
does not give the planner information from the complete replay map. Uncached
heuristics are displayed as their effective Chebyshev estimate **without
writing anything into the planner's cache**.

The indicator's `N,NE,E,SE,S,SW,W,NW` list gives exact post-backup neighbor
heuristics around the search origin: `#` means known blocked, `X` off-map.

## Why the rat moved there

- **White lines:** the parent-chain path to the selected lookahead frontier.
- **Cyan line:** the actual move made this turn.
- **Magenta cross:** the current target. This uses lines, so it adds no dots
  to the updates-only view.
- `F=[x,y] g/h/f=...`: the selected frontier's **pre-backup** search values.
  The search orders by `f=g+h`, then `h`, then the state index.
- `step=...`: actual movement; `fallback/wait` means it did not execute the
  first step of the selected path, for example because the step was blocked.
- `k`: expanded states; `raised`: tiles whose heuristic increased this turn.
- `hash`: checksum of the complete effective post-backup heuristic map,
  used to verify that the two visual modes do not alter learning.

LRTA* here is the bounded-lookahead **LSS-LRTA*** variant. The white path is
selected by the local A* search **before** the reverse shortest-path backup.
The dot colors are **after** that backup. Consequently, the cyan step need not
point to the bluest adjacent dot. Use the white path and exact frontier
`g/h/f` to understand the current choice; use the colored map and raised cells
to understand what the robot learned for subsequent searches.

## Suggested inspection points

The `escape/` replays use a single moving rat and one fixed goal, so they are
the cleanest way to study concavity:

- **Small comb:** `Concave03_CombBays40`; target assigned at round 2, first
  exits its bay at round 115, reaches the goal at round 144 (142 moves).
- **Large comb:** `Concave06_CombBays56`; first exits at round 692, enters the
  adjacent bay at round 693, leaves that bay at round 1424, and reaches the
  goal at round 1481 (1,479 moves). Compare the learned region behind it with
  the low, optimistic values in the next unexplored pocket.

The `fixed-schedule/` folders cover all eight original `PathSuite*_Combs`
maps. They preserve the original two-robot benchmark behavior and change
targets every 200 rounds. Heuristics reset on target changes while learned
terrain persists. Only the team-A baby's heuristic is drawn. Do not interpret
a target reset's color change as a learning update.

Each map's `frames.csv` in this directory records round, position, expansion
count, raise count, anchor, heuristic hash, dot counts, and engine bytecodes.
The companion `audit.csv` verifies the recorded data across all three views.

## Reproduce and validate

From the repository root:

```powershell
.\tools\render_heuristic_replays.ps1
# Or one map:
.\tools\render_heuristic_replays.ps1 -Maps Concave06_CombBays56
.\tools\organize_replays.ps1
```

Rendering runs inside the engine's bytecode-exempt `void debug_` mechanism
with `-Pdebug=true`; the production planning loops are unchanged. The small
debug-call overhead is after search. All three new views are checked for
identical positions, directions, cooldowns, bytecodes, search metadata, and
heuristic hashes. The audit also verifies full tile coverage, exact raised-dot
counts, and matching colors on corresponding dots. The no-drawing control is
not a replacement for performance measurements of a non-debug bot.

Unit tests verify read-only cache access, update filtering, reset/idle behavior,
the frontier path metadata, and the color endpoints. Rendering can cost real
wall-clock time and larger replay files even though it does not spend the
robot's search bytecodes.

The replay library's `matches/README.md` lists all files. Existing replays are
grouped by experiment without changing their filenames. Original-to-new paths
and verified move hashes are in `reports/replay-relocations.json`; the current
catalog is `reports/replay-catalog.json`.
