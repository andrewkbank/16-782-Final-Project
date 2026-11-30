# Rat-king navigation and invalid-goal reproductions

The reachable-goal rat-king bug is reproduced in the engine. This change adds
controlled harnesses, replay assertions, and a goal audit; the navigation fix
and benchmark goal-selection change remain outstanding.

## Reachable goal behind a king: diagonal approach

Use the existing `BugNavSingleAgentTrap` map. The stationary friendly king is
centered at `(2,7)` and occupies the nine cells `x=1..3, y=6..8`. The baby starts
at `(4,5)`, faces northwest before navigation, and targets the free cell `(0,8)`.
Only team A builds a baby, so no moving robot interferes with the experiment.

| Planner | Outcome | Movement steps | Static BFS optimum |
|---|---|---:|---:|
| Hybrid | Oscillates until round 2,000 | 1,997 | 6 |
| Bugnav | Reaches at round 8 | 6 | 6 |
| LRTA* | Oscillates until round 2,000 | 1,998 | 6 |

Bugnav's successful path is:

```text
(4,5) -> (3,5) -> (2,5) -> (1,5) -> (0,6) -> (0,7) -> (0,8)
```

The hybrid waits at round 3, detects a second robot-blocked decision at round 4,
and enters `LRTA_RECOVERY:ROBOT_BLOCK`. Its subsequent path is:

```text
round 4: (3,5)
round 5: (2,5)
round 6: (3,5)
round 7: (2,5)
...same alternating pair through round 2,000...
```

The analyzer asserts that the final 100 positions alternate exactly between
these two cells. Standalone LRTA* produces the same cycle, with the current-cell
heuristic staying at 3 in the logged early and final rounds.

Replays:

- [Hybrid diagonal repro](../../matches/navigation-obstructions/kingdiagonalhybridrepro.bc26)
- [Bugnav diagonal control](../../matches/navigation-obstructions/kingdiagonalbugnavrepro.bc26)
- [LRTA* diagonal repro](../../matches/navigation-obstructions/kingdiagonallrtarepro.bc26)

## Cause

`LearningRealTimeAStar.observeMapInfos()` records terrain passability. The ground
beneath the king is passable, and sensed robot occupancy is not represented in
the search graph. Thus lookahead and heuristic backups retain short paths
through the king. Execution rejects the occupied step, then `bestLegalNeighbor()`
chooses a legal neighbor using those same optimistic heuristics. Its fixed
direction ordering produces the observed two-cell cycle. More search on that
same incorrect graph does not remove the occupied shortcuts.

The hybrid exposes this LRTA* weakness by switching away from working Bugnav
on confirmed robot blockage. Its revisit trigger only runs outside recovery.
During recovery, the clear-goal-neighbor/escape-region handback conditions never
succeed in this cycle, so control stays with LRTA* indefinitely.

A straight-across control starts at `(4,7)` and targets `(0,7)`: all three
planners complete the optimal six-move route. Encounter geometry and the initial
view direction matter; merely placing a king nearby does not guarantee failure.

## Goals inside obstacles

Two additional scenarios confirm the distinction from the reachable-goal bug:

- Wall goal: start `(0,5)`, goal `(0,4)`, which is a wall in the serialized map.
- King goal: start `(4,7)`, goal `(2,7)`, inside the stationary king's footprint.

All three planners fail to arrive in both cases, and static BFS correctly reports
no route. A navigation switch cannot make either exact goal occupiable.

The fixed-schedule benchmarks generate coordinates from map dimensions, spawn,
and epoch without validating the destination. They keep that target for the full
200-round window. This differs from the production hybrid explorer, which
rejects a goal once it senses impassable terrain, but retains robot-occupied goals.

An audit of the actual serialized maps and all 800 hybrid fixed-schedule
assignments found:

| Goal classification | Assignments |
|---|---:|
| Reachable | 702 |
| Wall | 85 |
| Stationary king footprint | 13 |

The three planners share those goal schedules. The previous report's completion
denominator of 702 already excluded the 98 impossible assignments; it did not
count them as reachable failures. However, these trials still waste movement
and compute, appear in the replays, and contribute to all-assignment active
bytecode averages. Intermediate invalid assignments can be labeled `retargeted`
by the general replay analyzer rather than explicitly labeled as invalid goals.

## Follow-up fixes indicated by the evidence

1. Represent sensed king footprints in the planning occupancy model, with
   invalidation if a king moves; do not permanently relabel occupied floor as
   impassable terrain.
2. Detect repeated states during LRTA* recovery too, with a recovery action such
   as handing back to Bugnav. Changing only the fallback tie-break would address
   this specific cycle without fixing the planning-model mismatch.
3. Generate a shared valid goal schedule for performance benchmarks, and keep
   invalid-goal behavior as a separately labeled test. Independent per-planner
   resampling would compromise the matched-goal comparison.

## Reproduction and evidence

```powershell
.\tools\reproduce_navigation_obstructions.ps1
# Only the reachable-goal failure and its two baseline comparisons:
.\tools\reproduce_navigation_obstructions.ps1 -Scenarios kingdiagonal
```

The full script runs 12 matches, audits the previous goal schedule, and asserts
the expected successes, failures, cycle, round horizons, and bytecode limits.
Raw traces and logs are under `analysis/navigation-obstructions/`.

- [All reproduction summaries](summary.csv)
- [Early and final trace excerpts](trace-excerpts.csv)
- [Classification of all 800 scheduled goals](goal-classification.csv)
- [Run counts and source hashes](provenance.json)
