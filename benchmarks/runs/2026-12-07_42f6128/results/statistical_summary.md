# DROPS-UTM Quantitative Monte Carlo Benchmark Summary

- Main Ablation Runs: `800` rows across densities `[10, 25, 50, 100]`
- Component Ablation Runs: `100` rows (`static_fixed` vs `adaptive_tube_astar`, N=50)
- Robustness Sweep Runs: `180` rows (GPS noise 0..10m x C2 latency 0..5s, N=50)

## Experiment 1: Main Ablation Study (Mean [95% Bootstrap CI])

| N | Mode | NMAC | LoS | NFZ | L1 Int (%) | ACAS RA | dT (s) | dE (Wh) | dSOC (%) | Tick p95 (ms) | Exec p95 (ms) | Cold LLM p50 (ms) | Cache Hit (%) |
|---:|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 10 | BASELINE | 7.00 [7.00, 7.00] | 7.00 | 0.00 | 0.0 | 0.00 | 0.0 | 0.00 | 0.00 | 0.00 | 0.00 | 0 | 0.0 |
| 10 | ACAS_ONLY | 1.18 [0.98, 1.38] | 3.06 | 0.00 | 0.0 | 19.90 | 0.0 | 0.49 | 0.10 | 0.00 | 0.00 | 0 | 0.0 |
| 10 | TWO_LAYER_DETERMINISTIC | 0.00 [0.00, 0.00] | 0.40 | 0.30 | 80.3 | 1.82 | 4.0 | 0.57 | 0.11 | 52.44 | 145.73 | 0 | 0.0 |
| 10 | TWO_LAYER_HYBRID_AI | 0.00 [0.00, 0.00] | 0.38 | 0.30 | 81.2 | 1.78 | 6.5 | 0.73 | 0.15 | 30.32 | 86.45 | 2717 | 82.5 |
| 25 | BASELINE | 18.98 [18.88, 19.10] | 19.62 | 0.12 | 0.0 | 0.00 | 0.0 | 0.00 | 0.00 | 0.00 | 0.00 | 0 | 0.0 |
| 25 | ACAS_ONLY | 2.98 [2.76, 3.20] | 8.46 | 0.12 | 0.0 | 44.84 | 0.0 | 0.37 | 0.07 | 0.00 | 0.00 | 0 | 0.0 |
| 25 | TWO_LAYER_DETERMINISTIC | 0.00 [0.00, 0.00] | 1.74 | 0.28 | 61.6 | 7.24 | 9.3 | 0.96 | 0.19 | 137.95 | 290.11 | 0 | 0.0 |
| 25 | TWO_LAYER_HYBRID_AI | 0.12 [0.04, 0.22] | 1.88 | 0.28 | 60.3 | 7.82 | 8.6 | 0.92 | 0.18 | 93.78 | 211.34 | 2603 | 85.3 |
| 50 | BASELINE | 25.60 [25.36, 25.86] | 27.98 | 0.34 | 0.0 | 0.00 | 0.0 | 0.00 | 0.00 | 0.00 | 0.00 | 0 | 0.0 |
| 50 | ACAS_ONLY | 3.90 [3.68, 4.12] | 11.12 | 0.34 | 0.0 | 58.80 | 0.0 | 0.27 | 0.05 | 0.00 | 0.00 | 0 | 0.0 |
| 50 | TWO_LAYER_DETERMINISTIC | 0.08 [0.00, 0.18] | 2.74 | 0.46 | 61.4 | 9.96 | 6.4 | 0.68 | 0.14 | 429.89 | 819.97 | 0 | 0.0 |
| 50 | TWO_LAYER_HYBRID_AI | 0.20 [0.08, 0.32] | 3.38 | 0.44 | 54.2 | 13.02 | 5.9 | 0.65 | 0.13 | 298.38 | 596.92 | 2611 | 82.7 |
| 100 | BASELINE | 27.68 [27.18, 28.20] | 39.54 | 0.58 | 0.0 | 0.00 | 0.0 | 0.00 | 0.00 | 0.00 | 0.00 | 0 | 0.0 |
| 100 | ACAS_ONLY | 3.86 [3.54, 4.18] | 14.78 | 0.58 | 0.0 | 73.56 | 0.0 | 0.21 | 0.04 | 0.00 | 0.00 | 0 | 0.0 |
| 100 | TWO_LAYER_DETERMINISTIC | 0.22 [0.10, 0.36] | 5.48 | 0.60 | 57.3 | 18.16 | 5.2 | 0.56 | 0.11 | 1805.52 | 2630.98 | 0 | 0.0 |
| 100 | TWO_LAYER_HYBRID_AI | 0.66 [0.48, 0.86] | 5.94 | 0.62 | 48.9 | 23.86 | 4.8 | 0.54 | 0.11 | 1203.41 | 1820.14 | 2593 | 73.7 |

## Statistical Significance (Paired Wilcoxon Signed-Rank Test)

| N | Comparison | NMAC p-value | LoS p-value | ACAS RA p-value |
|---:|---|---:|---:|---:|
| 10 | HYBRID_AI vs BASELINE | 1.5375e-12 | 1.5248e-10 | - |
| 10 | HYBRID_AI vs ACAS_ONLY | 8.0893e-09 | - | 7.4096e-10 |
| 25 | HYBRID_AI vs BASELINE | 8.7163e-11 | 6.4959e-10 | - |
| 25 | HYBRID_AI vs ACAS_ONLY | 4.6763e-10 | - | 7.4500e-10 |
| 50 | HYBRID_AI vs BASELINE | 4.9472e-10 | 6.8691e-10 | - |
| 50 | HYBRID_AI vs ACAS_ONLY | 4.4558e-10 | - | 7.4500e-10 |
| 100 | HYBRID_AI vs BASELINE | 6.3264e-10 | 7.3261e-10 | - |
| 100 | HYBRID_AI vs ACAS_ONLY | 5.4817e-10 | - | 7.5058e-10 |

## Experiment 2: Component Ablation Summary (N=50, Harsh Wind + Pop-Up NFZ)

- **static_fixed**: NMAC=`0.08 [0.00, 0.20]`, LoS=`2.74`, NFZ=`0.36`, ACAS RA=`12.80 [11.10, 14.66]`, L1 Interception=`53.2% [49.1, 57.1]`
- **adaptive_tube_astar**: NMAC=`0.06 [0.00, 0.14]`, LoS=`2.60`, NFZ=`0.52`, ACAS RA=`11.20 [9.88, 12.48]`, L1 Interception=`57.7% [54.2, 61.2]`
- **Wilcoxon (NMAC)**: `p = 6.5472e-01`
- **Wilcoxon (ACAS RA)**: `p = 2.7611e-01`
- **Wilcoxon (L1 Interception %)**: `p = 1.0111e-01`