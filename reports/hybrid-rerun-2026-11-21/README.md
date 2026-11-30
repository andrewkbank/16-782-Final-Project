# Hybrid rerun and visual analysis — 2026-11-21

83 fresh matches of the current, unchanged hybrid planner: 273,727 observed baby
turns, no exceptions or bytecode-limit hits, and a peak of 14,185 bytecodes.
The previously reproduced king-cycle bug has **not** been fixed in this build.
Earlier benchmark outputs and replays were preserved.

## Performance overview

![Performance overview](overview.png)

| Experiment | Matches | Reached / reachable | Invalid goals | Completed-route stretch |
|---|---:|---:|---:|---:|
| Forty-map path suite, fixed targets | 40 | 683 / 702 | 98 | 1.428× |
| Fresh concave escapes and open controls | 8 | 8 / 8 | 0 | 1.135× |
| Concave maps, fixed target schedule | 8 | 141 / 149 | 11 | 1.553× |
| Traffic: five configurations on four maps | 20 | 80 / 80 | 0 | 1.537× |
| Static boundary trap | 1 | 1 / 1 | 0 | 1.000× |
| King and invalid-goal reproductions | 4 | 1 / 2 | 2 | 1.000× on the sole success |
| BugNavTest and BugNavAdversarial, fixed targets | 2 | 36 / 36 | 4 | 1.406× |

Fixed-target experiments use 200-round windows. Fresh escapes and obstruction
reproductions retain one target through round 2,000; traffic releases goals at
round 25 and runs through round 600. Do not combine these different completion
windows into a single success-rate claim.

Path stretch is total movement steps divided by total static BFS-optimal steps
on completed reachable assignments only. Read it alongside completion: failed
routes do not contribute to that ratio. Static BFS accounts for terrain and
initial king footprints but ignores moving robot traffic and turning costs.

## All forty path-suite maps

![Per-map completion and stretch](path-suite.png)

The path suite repeats the previous 683/702 reachable completions. Rooms and
rings stay close to optimal. Combs have the largest aggregate stretch (1.854×)
and ten of the nineteen reachable failures. PathSuite09_Combs accounts for seven
of those failures, completing 9/16 reachable assignments. Spirals average
1.709× stretch. These results identify where to investigate; they do not establish
the cause of every unfinished route.

The 98 invalid path-suite assignments comprise 85 wall goals and 13 stationary
king-footprint goals. They remain in the run and are labeled separately, rather
than counted as reachable failures. Other fixed-schedule tests also contain
invalid destinations, as shown in the table. Goal selection was not changed.

## Recorded stress-case routes

![Recorded routes and static optima](stress-routes.png)

- All six concave escapes and both open controls complete. The large U takes
  102 moves versus 92 optimal; the large comb takes 92 versus 87.
- All 80 traffic trips complete. With eight opposing robots, the last arrival
  takes 66 rounds in one lane, 56 with passing bays, 51 in three lanes, and 48
  in five lanes. These durations start at the shared target-assignment round.
- The boundary trap completes in the optimal three moves.
- The straight-across king control completes in six moves, with one waiting
  round. The diagonal king case still alternates between `(3,5)` and `(2,5)`
  through round 2,000, despite a six-move feasible route to `(0,8)`.
- Wall and stationary-king goals are physically unreachable. Their wandering
  is visible in the traces and is not classified as a reachable navigation failure.

The inline route explorer contains all 83 scenarios and all 1,093 assignments.
Its scenario/assignment selectors and round slider use recorded engine positions;
they do not simulate new movement. Other robots are shown for traffic cases.
The dashed route is an independently computed, omniscient static shortest path.
Maps are exported from the actual `.map26` files. The viewport crops unused space.

## Artifacts and validation

- [Summary data](summary.json), [per-match metrics](trials.csv), and [all assignments](episodes.csv).
- [Overview SVG](overview.svg), [path-suite SVG](path-suite.svg), and [stress routes SVG](stress-routes.svg).
- [Replay-path data and map geometry](routes.json), [source/map hashes](provenance.json).
- Raw traces and logs: `analysis/hybrid-rerun-2026-11-21/`.
- Fresh replays: `analysis/hybrid-rerun-2026-11-21/replays/`.

Every run was checked for a complete observation horizon, bot exceptions, and
bytecode-limit hits. Every recorded episode's optimal distance was checked with
an independent BFS. Recorded movement counts, neighboring-cell transitions,
and absence of terrain/king overlap were checked against the replay data.
The static figures were visually inspected. Offline DOM-contract checks exercised
scenario selection and end-of-episode scrubbing for all 1,093 assignments; those
checks validate interaction logic, not browser layout.

## Reproduce

```powershell
.\tools\benchmark_hybrid_rerun.ps1
# Resume only after an interrupted run; the initial measurement above was fresh:
.\tools\benchmark_hybrid_rerun.ps1 -Resume
node tools/analyze_hybrid_rerun.mjs
node tools/build_hybrid_route_explorer.mjs
node tools/validate_hybrid_route_explorer.mjs
# Python with the plotting dependencies installed into the project build directory:
python -m pip install --target build/plot-deps -r tools/hybrid_plot_requirements.txt
python tools/plot_hybrid_rerun.py
```

The figures use Matplotlib. The inline fragment is generated from
`tools/hybrid_routes_template.html` and `routes.json`; it is under the 1 MiB
inline visualization limit and has no network dependency.
