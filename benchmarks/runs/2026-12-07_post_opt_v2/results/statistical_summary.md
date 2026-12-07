# DROPS-UTM Quantitative Monte Carlo Benchmark Summary

- Main Ablation Runs: `800` rows across densities `[10, 25, 50, 100]`
- Component Ablation Runs: `100` rows (`static_fixed` vs `adaptive_tube_astar`, N=50)
- Robustness Sweep Runs: `180` rows (GPS noise 0..10m x C2 latency 0..5s, N=50)

## Experiment 1: Main Ablation Study (Mean [95% Bootstrap CI])

| N | Mode | NMAC | LoS | NFZ | L1 Int (%) | ACAS RA | dT (s) | dE (Wh) | dSOC (%) | Tick p95 (ms) | Exec p95 (ms) | Cold LLM p50 (ms) | Cache Hit (%) |
|---:|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 10 | BASELINE | 7.00 [7.00, 7.00] | 7.00 | 0.00 | 0.0 | 0.00 | 0.0 | 0.00 | 0.00 | 0.00 | 0.00 | 0 | 0.0 |
| 10 | ACAS_ONLY | 1.18 [0.98, 1.38] | 3.06 | 0.00 | 0.0 | 19.90 | 0.0 | 0.49 | 0.10 | 0.00 | 0.00 | 0 | 0.0 |
| 10 | TWO_LAYER_DETERMINISTIC | 0.00 [0.00, 0.00] | 0.64 | 0.00 | 74.6 | 1.92 | 5.9 | 0.70 | 0.14 | 30.04 | 41.13 | 0 | 0.0 |
| 10 | TWO_LAYER_HYBRID_AI | 0.00 [0.00, 0.00] | 0.60 | 0.00 | 74.2 | 1.86 | 5.7 | 0.69 | 0.14 | 26.46 | 36.12 | 2725 | 72.6 |
| 25 | BASELINE | 18.98 [18.88, 19.10] | 19.62 | 0.12 | 0.0 | 0.00 | 0.0 | 0.00 | 0.00 | 0.00 | 0.00 | 0 | 0.0 |
| 25 | ACAS_ONLY | 2.98 [2.76, 3.20] | 8.46 | 0.12 | 0.0 | 44.84 | 0.0 | 0.37 | 0.07 | 0.00 | 0.00 | 0 | 0.0 |
| 25 | TWO_LAYER_DETERMINISTIC | 0.00 [0.00, 0.00] | 1.14 | 0.12 | 76.9 | 3.52 | 5.2 | 0.61 | 0.12 | 34.17 | 50.19 | 0 | 0.0 |
| 25 | TWO_LAYER_HYBRID_AI | 0.00 [0.00, 0.00] | 1.14 | 0.12 | 76.9 | 3.52 | 5.2 | 0.61 | 0.12 | 26.86 | 37.12 | 2617 | 82.2 |
| 50 | BASELINE | 25.60 [25.36, 25.86] | 27.98 | 0.34 | 0.0 | 0.00 | 0.0 | 0.00 | 0.00 | 0.00 | 0.00 | 0 | 0.0 |
| 50 | ACAS_ONLY | 3.90 [3.68, 4.12] | 11.12 | 0.34 | 0.0 | 58.80 | 0.0 | 0.27 | 0.05 | 0.00 | 0.00 | 0 | 0.0 |
| 50 | TWO_LAYER_DETERMINISTIC | 0.02 [0.00, 0.06] | 1.44 | 0.36 | 77.4 | 5.08 | 3.9 | 0.47 | 0.09 | 14.90 | 21.75 | 0 | 0.0 |
| 50 | TWO_LAYER_HYBRID_AI | 0.02 [0.00, 0.06] | 1.44 | 0.36 | 77.4 | 5.08 | 3.9 | 0.47 | 0.09 | 14.28 | 21.26 | 2610 | 81.1 |
| 100 | BASELINE | 27.68 [27.18, 28.20] | 39.54 | 0.58 | 0.0 | 0.00 | 0.0 | 0.00 | 0.00 | 0.00 | 0.00 | 0 | 0.0 |
| 100 | ACAS_ONLY | 3.86 [3.54, 4.18] | 14.78 | 0.58 | 0.0 | 73.56 | 0.0 | 0.21 | 0.04 | 0.00 | 0.00 | 0 | 0.0 |
| 100 | TWO_LAYER_DETERMINISTIC | 0.14 [0.04, 0.26] | 3.56 | 0.60 | 74.7 | 9.62 | 3.2 | 0.39 | 0.08 | 24.06 | 30.50 | 0 | 0.0 |
| 100 | TWO_LAYER_HYBRID_AI | 0.14 [0.04, 0.26] | 3.56 | 0.60 | 74.7 | 9.64 | 3.2 | 0.39 | 0.08 | 24.23 | 31.54 | 2588 | 73.7 |

## Statistical Significance (Paired Wilcoxon Signed-Rank Test)

| N | Comparison | NMAC p-value | LoS p-value | ACAS RA p-value |
|---:|---|---:|---:|---:|
| 10 | HYBRID_AI vs BASELINE | 1.5375e-12 | 2.6684e-10 | - |
| 10 | HYBRID_AI vs ACAS_ONLY | 8.0893e-09 | - | 7.3477e-10 |
| 25 | HYBRID_AI vs BASELINE | 3.7601e-11 | 4.7108e-10 | - |
| 25 | HYBRID_AI vs ACAS_ONLY | 4.0496e-10 | - | 7.4432e-10 |
| 50 | HYBRID_AI vs BASELINE | 3.6575e-10 | 6.3731e-10 | - |
| 50 | HYBRID_AI vs ACAS_ONLY | 4.4082e-10 | - | 7.3761e-10 |
| 100 | HYBRID_AI vs BASELINE | 6.4839e-10 | 7.2912e-10 | - |
| 100 | HYBRID_AI vs ACAS_ONLY | 5.4332e-10 | - | 7.4652e-10 |

## Experiment 2: Component Ablation Summary (N=50, Harsh Wind + Pop-Up NFZ)

- **static_fixed**: NMAC=`0.02 [0.00, 0.06]`, LoS=`1.78`, NFZ=`0.36`, ACAS RA=`7.26 [6.02, 8.62]`, L1 Interception=`69.6% [66.0, 73.2]`
- **adaptive_tube_astar**: NMAC=`0.04 [0.00, 0.10]`, LoS=`1.76`, NFZ=`0.38`, ACAS RA=`5.86 [4.98, 6.76]`, L1 Interception=`74.8% [71.7, 78.0]`
- **Wilcoxon (NMAC)**: `p = 3.1731e-01`
- **Wilcoxon (ACAS RA)**: `p = 6.0536e-02`
- **Wilcoxon (L1 Interception %)**: `p = 1.1327e-02`