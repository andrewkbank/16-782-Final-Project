# Hybrid Bugnav / LSS-LRTA* benchmark

207 fresh engine matches; 677,253 observed baby turns. 1778 cross-planner target checks and 338 paired-start checks passed. All recorded turns stayed below 17,500 bytecodes. The runner rejects bot exceptions and incomplete analysis.

## Fixed 200-round target schedule

| Planner | Reached / reachable | Completed-route stretch | Active bytecodes / turn | Peak | Mean / max expansions |
|---|---|---|---|---|---|
| hybrid | 683 / 702 | 1.429 | 10,832.033 | 14,185 | 6.4151 / 10 |
| bugnav | 699 / 702 | 1.605 | 547.729 | 16,013 | — |
| lrta | 683 / 702 | 1.441 | 13,100.189 | 17,298 | 8.5391 / 14 |

All planners receive identical goal schedules. Their later start positions differ as prior routes finish differently. Stretch uses completed reachable routes only, so it must be read alongside completion and is not a paired route comparison. Active bytecodes include the assignment and unfinished episode turns, excluding idle time after arrival. Expansion statistics cover nonzero-search turns. [Matched starts and goals](matched-suite.csv) provide a narrower paired subset.

## Fresh concave escapes and open controls

| Map | Hybrid steps | Bugnav steps | LRTA* steps |
|---|---|---|---|
| Concave01_WideU40 | 62 | 62 | 374 |
| Concave02_Bottle40 | 68 | 68 | 347 |
| Concave03_CombBays40 | 56 | 56 | 289 |
| Concave04_WideU56 | 102 | 102 | 1,547 |
| Concave05_Bottle56 | 116 | 116 | 1,312 |
| Concave06_CombBays56 | 92 | 92 | 799 |
| Concave07_Open40 | 4 | 4 | 4 |
| Concave08_Open56 | 4 | 4 | 4 |

These trials share the exact initial state and goal. The two open maps are controls; the remaining six require escaping a concavity.

## Eight opposing robots

Rounds from the shared target assignment until every robot arrives:

| Map | Hybrid | Bugnav | LRTA* |
|---|---|---|---|
| Traffic01_SingleLane | 66 | 106 | 76 |
| Traffic02_PassingBays | 56 | 100 | 46 |
| Traffic03_Width3 | 51 | 53 | 41 |
| Traffic04_Width5 | 48 | 52 | 30 |

The traffic run also covers solo travel in both directions, eight following robots, and two opposing robots. See [all traffic aggregates](aggregate.csv) and [per-map trials](trials.csv), including stationary rounds and moving revisits. A stationary round does not by itself prove robot blockage. These scenarios do not establish general deadlock freedom.

## Boundary trap

| Planner | Reached | Completed steps |
|---|---|---|
| bugnav | 0 / 1 | unfinished |
| hybrid | 1 / 1 | 3 |
| lrta | 1 / 1 | 3 |

## Implementation and reproduction

The default movement controller is Bugnav. Each turn first completes a bounded LSS-LRTA* search and heuristic backup. Initial wall-following handedness uses the learned candidate values; ties use squared goal distance. Recovery triggers are repeated Bugnav state, failed direction scan with an executable alternative, two confirmed robot-blocked decisions, third cell entry in the last 16 arrivals without new best-distance progress, or two unexplained eligible stationary attempts. Recovery lasts at least four moves (eight on the second episode), requires leaving the trigger region and three clear goal-directed observations before handback, and retains LRTA* control after a third episode. Mode changes retain learning; target changes reset it.

The loop table is fixed-size and directly indexed. Search reserves 3,500 extra bytecodes for hybrid control on top of LRTA* learning/movement reserves. Thresholds are an initial design, not an optimized parameter sweep. Original Bugnav is unchanged. Standalone LRTA* uses the same learning/movement rule through the new planning-only interface; all baselines were rerun. That refactor adds bytecode overhead, which can change budget-limited expansion counts and trajectories. These are comparisons of the current builds, not a bytecode-identical frozen legacy LRTA* baseline.

```powershell
.\tools\benchmark_hybrid.ps1
# Faster equivalent headless runner (PowerShell 7), reusing valid completed runs:
.\tools\benchmark_hybrid.ps1 -Direct -Resume -Workers 3
node tools/analyze_hybrid.mjs analysis/hybrid reports/hybrid
```

Raw traces and logs: `analysis/hybrid/`. Replays: `matches/hybrid-*.bc26`. [Episode summaries](episodes.csv) and [source/map hashes](provenance.json) are retained with this report.
