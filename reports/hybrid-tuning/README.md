# Hybrid BugNav / LSS-LRTA* — Presentation Results Summary

## 1. Hybrid Switching Policy (`HybridNavigator` & `GuidedBugNav`)

- **Default BugNav + Background LSS-LRTA\*:** Runs lightweight `GuidedBugNav` by default while continuously updating LSS-LRTA\* heuristics in the background (`3,500`-bytecode search budget) to break wall-follow side ties using LRTA\*'s lookahead `proposal`.
- **Bounded Recovery & Handback:** Escalates to a bounded LSS-LRTA\* recovery episode upon stalls (`STALL_PATIENCE = 2`), revisits without progress (`REVISIT_TRIGGER = 2`), or opposing-robot blocks (`ROBOT_BLOCK_PATIENCE = 1`, treating stationary `RAT_KING`s and friendly rats without false LRTA\* lock-ins). Hands back to BugNav once clear of the trap (`CLEAR_MOVES_REQUIRED = 2`) or if LSS-LRTA\* itself oscillates (`LRTA_BAILOUT_REVISITS = 2`).

---

## 2. Core Navigation Benchmarks

| Suite | BugNav | LSS-LRTA\* | **Hybrid (Ours)** |
| --- | --- | --- | --- |
| **Held-Out Generalization (32 unseen maps)** | 566/567 (99.8%), 1.344× | 559/567 (98.6%), 1.204× | **566/567 (99.8%), 1.247×** |
| **Concave Escapes (8 U-trap maps)** | 8/8 (100%), 1.135× | 8/8 (100%), 10.532× | **8/8 (100%), 1.135×** |
| **Opposed Traffic (Traffic-8, 4v4)** | 32/32, 2.111×, mk 77.8 | 32/32, 1.480×, mk 48.3 | **32/32, 1.500×, mk 50.8** |
| **Multi-Agent Opposed-12 (6v6, 6 maps)** | 72/72 (100%), 1.403× | 63/72 (87.5%), fail | **72/72 (100%), 1.310×** |
| **Official 43 Maps (Single-Agent, 743 targets)** | 721/743 (97.0%), 1.435×, 3 bc hits | 705/743 (94.9%), 1.364×, 0 hits | **728/743 (98.0%), 1.363×, 0 hits** |
| **Boundary Trap (Static Counterexample)** | 0/1 (stalls forever) | 1/1 (3 steps) | **1/1 (3 steps)** |
| **King Diagonal (3×3 Obstruction)** | 1/1 (6 steps) | 0/1 (oscillates) | **1/1 (6 steps)** |
| **Peak Bytecodes / Limit Hits** | 17,502 / 3 hits | 17,402 / 0 hits | **14,633 / 0 hits** |

---

## 3. All 43 Official Battlecode 2026 Maps — Uncapped Swarm (129 Matches)

Evaluated with progressive rat spawning (`src/cheesefetch/CheeseFetcher.java`) across all 43 official Battlecode 2026 maps (`tools/benchmark_cheesefetch_swarm_all.mjs`, 0 exceptions):

| Mode (All 43 Official Maps) | BugNav Cheese (Rats) | **Hybrid Cheese (Rats)** | Diff | Map Wins |
| --- | ---: | ---: | ---: | --- |
| **Mirror (86 matches)** | 1,438,260 (9,744 rats) | **1,466,700 (9,844 rats)** | **+1.98%** | **Hybrid 28 / 43 (65.1%)** |
| **Head-to-Head (43 matches)** | 677,480 (4,743 rats) | **770,980 (5,035 rats)** | **+13.80%** | **Hybrid 31 / 43 (72.1%)** |

### Top 10 Head-to-Head Hybrid Wins vs. Top 10 BugNav Wins

| Top Hybrid H2H Maps | **Hybrid** | BugNav | Diff | Top BugNav H2H Maps | Hybrid | **BugNav** | Diff |
| --- | ---: | ---: | ---: | --- | ---: | ---: | ---: |
| `whereisthecheese` | **7,260** | 4,260 | **+70.4%** | `uneruesansfin` | 7,980 | **11,260** | -29.1% |
| `tiny` | **8,480** | 5,080 | **+66.9%** | `popthecork` | 14,100 | **18,860** | -25.2% |
| `Meow` | **24,000** | 15,580 | **+54.0%** | `EscapeTheNight` | 15,340 | **19,320** | -20.6% |
| `closeup` | **20,220** | 13,180 | **+53.4%** | `corridorofdoomanddespair` | 7,080 | **8,640** | -18.1% |
| `minimaze` | **14,700** | 9,720 | **+51.2%** | `averyfineline` | 6,420 | **7,200** | -10.8% |
| `dirtfulcat` | **20,360** | 14,320 | **+42.2%** | `streetsofnewyork` | 15,520 | **17,380** | -10.7% |
| `averystrangespace` | **17,520** | 12,500 | **+40.2%** | `wallsofparadis` | 17,620 | **19,580** | -10.0% |
| `cheesebottles` | **15,800** | 11,480 | **+37.6%** | `trapped` | 11,020 | **11,560** | -4.7% |
| `toomuchcheese` | **22,340** | 16,480 | **+35.6%** | `dirtpassageway` | 15,780 | **16,340** | -3.4% |
| `TheHeist` | **8,180** | 6,260 | **+30.7%** | `ZeroDay` | 25,060 | **25,900** | -3.2% |

---

## 4. Live Classroom Showcase (`Demo_Showcase`, 8v8)

Compact `30×26` map (`maps/Demo_Showcase.map26`) with no under-king mines, 1-wide dead-end chutes, and 2-tile map-border chicanes so poor pathfinding directly starves the Rat King:

| Matchup | Hybrid Cheese (Trips) | BugNav Cheese (Trips) | Ratio | Outcome |
| --- | ---: | ---: | ---: | --- |
| **Hybrid (A) vs. BugNav (B)** | **3,500** (83 trips) | 960 (22 trips) | **3.65×** | **Hybrid KO win (round 1730)** |
| **BugNav (A) vs. Hybrid (B)** | **3,840** (86 trips) | 1,320 (31 trips) | **2.91×** | **Hybrid KO win (round 1910)** |

### Presentation Assets & Live Demo
- **Slide 1 GIF:** `presentation/battlecode_pathplanning_demo.gif`
- **Results Slide Chart:** `presentation/results_slide_chart.png`
- **Live Launcher:** `.\tools\live_demo.ps1 -Preset 1 -OpenClient` (~9s live)
