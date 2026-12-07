# Benchmark Comparison: Baseline (`b9249da`, 2026-12-04) vs. Post-Waves (`42f6128`, 2026-12-07)

## Configuration Parity
- **Old Baseline**: `benchmarks/results/` (`800` ablation / `100` component / `180` robustness rows, 50 seeds)
- **New Run**: `benchmarks/runs/2026-12-07_42f6128/results/` (`800` ablation / `100` component / `180` robustness rows, 50 seeds)
- **Key Code Changes Between Runs (`b9249da..42f6128` in `intelligence/`)**:
  - `bddd795`: Tactical altitude arming/activation/resume scheduling, en-route speed deconfliction (`CONFIGURE` / `RESUME` speed restore), updated `MultiObjectiveCostEvaluator` weights & speed/altitude cost model.
  - `01ce255`: Backend i18n message decoupling.
  - `d1c9b3c`: ASTM F3411 Remote ID & 4D conformance SLA.
  - `3631d8d`: `SERA.3210` right-of-way arbitration, `DO-365B` SUM accuracy padding, M-of-N persistence & 5s hysteresis, RTH/diverted 4D contingency projection.

## Experiment 1: Main Ablation (2-Layer Modes — Old -> New)

> Note: `BASELINE` and `ACAS_ONLY` matched identically across all 4 densities (`delta = 0.00` on NMAC, LoS, NFZ, ACAS RA, dT, dWh), confirming exact seed reproducibility.

| N | Mode | NMAC (Old -> New) | NMAC p | LoS (Old -> New) | NFZ (Old -> New) | L1 Int % (Old -> New) | ACAS RA (Old -> New) | dT s (Old -> New) | dWh (Old -> New) | Tick p50 ms (Old -> New) | Tick p95 ms (Old -> New) | Exec p95 ms (Old -> New) | Cache Hit % (Old -> New) |
|---:|---|---|---:|---|---|---|---|---|---|---|---|---|---|
| 10 | TWO_LAYER_DETERMINISTIC | 0.06 -> **0.00** (-0.06 (-100.0%)) | 1.80e-01 | 0.90 -> 0.40 (-0.50) | 0.16 -> 0.30 (+0.14) | 75.5% -> 80.3% (+4.8 pp) | 2.56 -> 1.82 (-0.74) | 5.6 -> 4.0 (-1.6) | 0.71 -> 0.57 (-0.14) | 0.9 -> 1.4 | 31.5 -> 52.4 | 76.3 -> 145.7 | 0.0% -> 0.0% |
| 10 | TWO_LAYER_HYBRID_AI | 0.02 -> **0.00** (-0.02 (-100.0%)) | 3.17e-01 | 0.72 -> 0.38 (-0.34) | 0.08 -> 0.30 (+0.22) | 79.5% -> 81.2% (+1.7 pp) | 2.00 -> 1.78 (-0.22) | 5.3 -> 6.5 (+1.1) | 0.68 -> 0.73 (+0.05) | 0.5 -> 1.4 | 20.8 -> 30.3 | 49.6 -> 86.4 | 80.1% -> 82.5% |
| 25 | TWO_LAYER_DETERMINISTIC | 0.20 -> **0.00** (-0.20 (-100.0%)) | 1.57e-03 | 2.24 -> 1.74 (-0.50) | 0.22 -> 0.28 (+0.06) | 65.7% -> 61.6% (-4.1 pp) | 6.52 -> 7.24 (+0.72) | 8.6 -> 9.3 (+0.8) | 0.91 -> 0.96 (+0.05) | 1.5 -> 7.5 | 88.1 -> 137.9 | 184.1 -> 290.1 | 0.0% -> 0.0% |
| 25 | TWO_LAYER_HYBRID_AI | 0.18 -> **0.12** (-0.06 (-33.3%)) | 3.17e-01 | 2.04 -> 1.88 (-0.16) | 0.18 -> 0.28 (+0.10) | 66.7% -> 60.3% (-6.4 pp) | 6.26 -> 7.82 (+1.56) | 8.7 -> 8.6 (-0.1) | 0.92 -> 0.92 (-0.00) | 1.3 -> 5.7 | 59.6 -> 93.8 | 125.7 -> 211.3 | 86.5% -> 85.3% |
| 50 | TWO_LAYER_DETERMINISTIC | 0.22 -> **0.08** (-0.14 (-63.6%)) | 9.73e-02 | 3.22 -> 2.74 (-0.48) | 0.36 -> 0.46 (+0.10) | 65.2% -> 61.4% (-3.8 pp) | 9.52 -> 9.96 (+0.44) | 5.9 -> 6.4 (+0.5) | 0.65 -> 0.68 (+0.03) | 9.1 -> 21.5 | 289.5 -> 429.9 | 509.5 -> 820.0 | 0.0% -> 0.0% |
| 50 | TWO_LAYER_HYBRID_AI | 0.26 -> **0.20** (-0.06 (-23.1%)) | 5.59e-01 | 3.08 -> 3.38 (+0.30) | 0.34 -> 0.44 (+0.10) | 64.7% -> 54.2% (-10.5 pp) | 9.80 -> 13.02 (+3.22) | 5.8 -> 5.9 (+0.1) | 0.64 -> 0.65 (+0.01) | 9.1 -> 18.7 | 197.2 -> 298.4 | 347.8 -> 596.9 | 83.6% -> 82.7% |
| 100 | TWO_LAYER_DETERMINISTIC | 0.66 -> **0.22** (-0.44 (-66.7%)) | 1.62e-03 | 6.08 -> 5.48 (-0.60) | 0.58 -> 0.60 (+0.02) | 60.4% -> 57.3% (-3.1 pp) | 17.42 -> 18.16 (+0.74) | 4.4 -> 5.2 (+0.8) | 0.52 -> 0.56 (+0.04) | 7.4 -> 85.4 | 279.0 -> 1805.5 | 445.4 -> 2631.0 | 0.0% -> 0.0% |
| 100 | TWO_LAYER_HYBRID_AI | 0.82 -> **0.66** (-0.16 (-19.5%)) | 2.90e-01 | 6.52 -> 5.94 (-0.58) | 0.58 -> 0.62 (+0.04) | 57.0% -> 48.9% (-8.1 pp) | 20.46 -> 23.86 (+3.40) | 4.2 -> 4.8 (+0.6) | 0.51 -> 0.54 (+0.03) | 6.9 -> 70.2 | 162.0 -> 1203.4 | 254.9 -> 1820.1 | 76.5% -> 73.7% |

Baseline/ACAS_ONLY max absolute seed-level diff: `0` mismatches.

## Experiment 2: Component Ablation (N=50, Harsh Wind + Pop-Up NFZ)

| Tag | NMAC (Old -> New) | NMAC p | LoS (Old -> New) | NFZ (Old -> New) | ACAS RA (Old -> New) | L1 Int % (Old -> New) | dT s (Old -> New) | Tick p95 ms (Old -> New) |
|---|---|---:|---|---|---|---|---|---|
| `static_fixed` | 0.40 -> **0.08** (-0.32 (-80.0%)) | 3.63e-03 | 3.12 -> 2.74 (-0.38) | 0.40 -> 0.36 (-0.04) | 13.02 -> 12.80 (-0.22) | 53.5% -> 53.2% (-0.3 pp) | 6.4 -> 7.5 | 207.6 -> 209.3 |
| `adaptive_tube_astar` | 0.30 -> **0.06** (-0.24 (-80.0%)) | 1.09e-02 | 3.12 -> 2.60 (-0.52) | 0.42 -> 0.52 (+0.10) | 11.26 -> 11.20 (-0.06) | 59.6% -> 57.7% (-1.9 pp) | 7.0 -> 7.8 | 278.3 -> 282.5 |

## Experiment 3: Robustness Sweep (GPS Noise sigma x C2 Latency, Hybrid AI, N=50, 20 seeds/cell)

| GPS sigma (m) | C2 Latency (s) | NMAC (Old -> New) | LoS (Old -> New) | ACAS RA (Old -> New) | L1 Int % (Old -> New) | Tick p95 ms (Old -> New) |
|---:|---:|---|---|---|---|---|
| 0 | 0 | 0.20 -> 0.25 (+0.05) | 3.15 -> 2.30 (-0.85) | 10.30 -> 12.80 (+2.50) | 63.7% -> 56.4% (-7.3 pp) | 165.9 -> 78.4 |
| 0 | 2 | 0.35 -> 0.20 (-0.15) | 3.15 -> 2.55 (-0.60) | 8.00 -> 10.75 (+2.75) | 67.6% -> 59.4% (-8.2 pp) | 52.2 -> 70.6 |
| 0 | 5 | 0.20 -> 0.40 (+0.20) | 4.05 -> 4.65 (+0.60) | 7.30 -> 9.30 (+2.00) | 70.1% -> 61.7% (-8.4 pp) | 56.0 -> 80.4 |
| 5 | 0 | 0.30 -> 0.25 (-0.05) | 2.75 -> 3.25 (+0.50) | 12.65 -> 15.05 (+2.40) | 57.8% -> 51.1% (-6.7 pp) | 47.7 -> 73.7 |
| 5 | 2 | 0.40 -> 0.30 (-0.10) | 2.85 -> 2.80 (-0.05) | 10.25 -> 11.75 (+1.50) | 62.0% -> 55.9% (-6.0 pp) | 48.1 -> 155.9 |
| 5 | 5 | 0.80 -> 0.60 (-0.20) | 4.95 -> 5.00 (+0.05) | 9.55 -> 10.30 (+0.75) | 62.1% -> 58.8% (-3.4 pp) | 51.9 -> 417.0 |
| 10 | 0 | 0.30 -> 0.30 (+0.00) | 2.50 -> 2.55 (+0.05) | 16.35 -> 15.55 (-0.80) | 51.4% -> 48.0% (-3.5 pp) | 55.9 -> 374.4 |
| 10 | 2 | 0.35 -> 0.35 (+0.00) | 3.20 -> 3.40 (+0.20) | 12.40 -> 14.70 (+2.30) | 56.1% -> 48.5% (-7.6 pp) | 51.6 -> 336.9 |
| 10 | 5 | 0.95 -> 0.45 (-0.50) | 4.60 -> 4.30 (-0.30) | 11.40 -> 11.55 (+0.15) | 58.8% -> 56.0% (-2.7 pp) | 75.4 -> 317.1 |

### Experiment 3 Overall Mean Across All 9 Cells (180 runs)
- **NMAC**: `0.428` -> **`0.344`** (-0.083 (-19.5%))
- **LoS**: `3.467` -> **`3.422`** (-0.044 (-1.3%))
- **NFZ Breaches**: `0.200` -> **`0.233`** (+0.033 (+16.7%))
- **ACAS RA**: `10.91` -> **`12.42`** (+1.51 (+13.8%))
- **L1 Interception %**: `61.1%` -> **`55.1%`** (-6.0 pp)
- **Mean Delay (s)**: `6.49` -> **`6.63`** (+0.14s)
- **Mean Extra Energy (Wh)**: `0.708` -> **`0.719`** (+0.011 Wh)
- **Tick p95 (ms)**: `67.2` -> **`211.6`**

## Additional Operational & Safety Metrics (Experiment 1 — 2-Layer Modes)

| N | Mode | Min Sep m (Old -> New) | ADS-B Breach (Old -> New) | Extra Dist m (Old -> New) | Completion % (Old -> New) |
|---:|---|---|---|---|---|
| 10 | TWO_LAYER_DETERMINISTIC | 145.0 -> 182.1 | 5.96 -> 5.70 | 66.6 -> 41.5 | 99.80% -> 100.00% |
| 10 | TWO_LAYER_HYBRID_AI | 155.9 -> 177.5 | 5.98 -> 5.74 | 67.2 -> 40.7 | 100.00% -> 97.40% |
| 25 | TWO_LAYER_DETERMINISTIC | 84.3 -> 99.0 | 7.38 -> 7.18 | 68.9 -> 46.5 | 99.20% -> 98.16% |
| 25 | TWO_LAYER_HYBRID_AI | 84.5 -> 92.1 | 7.38 -> 7.16 | 67.9 -> 44.0 | 99.04% -> 98.56% |
| 50 | TWO_LAYER_DETERMINISTIC | 60.4 -> 74.4 | 9.60 -> 9.52 | 45.7 -> 30.6 | 99.00% -> 98.32% |
| 50 | TWO_LAYER_HYBRID_AI | 69.4 -> 60.8 | 9.58 -> 9.56 | 42.9 -> 30.0 | 99.08% -> 98.92% |
| 100 | TWO_LAYER_DETERMINISTIC | 31.2 -> 44.1 | 13.82 -> 13.60 | 30.1 -> 18.2 | 99.04% -> 97.92% |
| 100 | TWO_LAYER_HYBRID_AI | 26.3 -> 25.0 | 13.80 -> 13.58 | 26.1 -> 17.5 | 98.98% -> 98.36% |
