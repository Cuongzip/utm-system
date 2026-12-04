# DROPS-UTM Quantitative Monte Carlo Benchmark Summary

- Main Ablation Runs: `800` rows across densities `[10, 25, 50, 100]`
- Component Ablation Runs: `100` rows (`static_fixed` vs `adaptive_tube_astar`, N=50)
- Robustness Sweep Runs: `180` rows (GPS noise 0..10m x C2 latency 0..5s, N=50)

## Experiment 1: Main Ablation Study (Mean [95% Bootstrap CI])

| N | Mode | NMAC | LoS | NFZ | L1 Int (%) | ACAS RA | dT (s) | dE (Wh) | dSOC (%) | Tick p95 (ms) | Exec p95 (ms) | Cold LLM p50 (ms) | Cache Hit (%) |
|---:|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 10 | BASELINE | 7.00 [7.00, 7.00] | 7.00 | 0.00 | 0.0 | 0.00 | 0.0 | 0.00 | 0.00 | 0.00 | 0.00 | 0 | 0.0 |
| 10 | ACAS_ONLY | 1.18 [0.98, 1.38] | 3.06 | 0.00 | 0.0 | 19.90 | 0.0 | 0.49 | 0.10 | 0.00 | 0.00 | 0 | 0.0 |
| 10 | TWO_LAYER_DETERMINISTIC | 0.06 [0.00, 0.16] | 0.90 | 0.16 | 75.5 | 2.56 | 5.6 | 0.71 | 0.14 | 31.51 | 76.27 | 0 | 0.0 |
| 10 | TWO_LAYER_HYBRID_AI | 0.02 [0.00, 0.06] | 0.72 | 0.08 | 79.5 | 2.00 | 5.3 | 0.68 | 0.14 | 20.78 | 49.56 | 2718 | 80.1 |
| 25 | BASELINE | 18.98 [18.88, 19.10] | 19.62 | 0.12 | 0.0 | 0.00 | 0.0 | 0.00 | 0.00 | 0.00 | 0.00 | 0 | 0.0 |
| 25 | ACAS_ONLY | 2.98 [2.76, 3.20] | 8.46 | 0.12 | 0.0 | 44.84 | 0.0 | 0.37 | 0.07 | 0.00 | 0.00 | 0 | 0.0 |
| 25 | TWO_LAYER_DETERMINISTIC | 0.20 [0.10, 0.30] | 2.24 | 0.22 | 65.7 | 6.52 | 8.6 | 0.91 | 0.18 | 88.09 | 184.12 | 0 | 0.0 |
| 25 | TWO_LAYER_HYBRID_AI | 0.18 [0.08, 0.30] | 2.04 | 0.18 | 66.7 | 6.26 | 8.7 | 0.92 | 0.18 | 59.62 | 125.72 | 2623 | 86.5 |
| 50 | BASELINE | 25.60 [25.36, 25.86] | 27.98 | 0.34 | 0.0 | 0.00 | 0.0 | 0.00 | 0.00 | 0.00 | 0.00 | 0 | 0.0 |
| 50 | ACAS_ONLY | 3.90 [3.68, 4.12] | 11.12 | 0.34 | 0.0 | 58.80 | 0.0 | 0.27 | 0.05 | 0.00 | 0.00 | 0 | 0.0 |
| 50 | TWO_LAYER_DETERMINISTIC | 0.22 [0.10, 0.36] | 3.22 | 0.36 | 65.2 | 9.52 | 5.9 | 0.65 | 0.13 | 289.51 | 509.45 | 0 | 0.0 |
| 50 | TWO_LAYER_HYBRID_AI | 0.26 [0.12, 0.42] | 3.08 | 0.34 | 64.7 | 9.80 | 5.8 | 0.64 | 0.13 | 197.17 | 347.79 | 2617 | 83.6 |
| 100 | BASELINE | 27.68 [27.18, 28.20] | 39.54 | 0.58 | 0.0 | 0.00 | 0.0 | 0.00 | 0.00 | 0.00 | 0.00 | 0 | 0.0 |
| 100 | ACAS_ONLY | 3.86 [3.54, 4.18] | 14.78 | 0.58 | 0.0 | 73.56 | 0.0 | 0.21 | 0.04 | 0.00 | 0.00 | 0 | 0.0 |
| 100 | TWO_LAYER_DETERMINISTIC | 0.66 [0.40, 0.94] | 6.08 | 0.58 | 60.4 | 17.42 | 4.4 | 0.52 | 0.10 | 279.00 | 445.36 | 0 | 0.0 |
| 100 | TWO_LAYER_HYBRID_AI | 0.82 [0.56, 1.08] | 6.52 | 0.58 | 57.0 | 20.46 | 4.2 | 0.51 | 0.10 | 162.00 | 254.93 | 2590 | 76.5 |

## Statistical Significance (Paired Wilcoxon Signed-Rank Test)

| N | Comparison | NMAC p-value | LoS p-value | ACAS RA p-value |
|---:|---|---:|---:|---:|
| 10 | HYBRID_AI vs BASELINE | 2.4630e-12 | 2.4309e-10 | - |
| 10 | HYBRID_AI vs ACAS_ONLY | 1.2639e-08 | - | 7.7461e-10 |
| 25 | HYBRID_AI vs BASELINE | 1.2251e-10 | 6.3366e-10 | - |
| 25 | HYBRID_AI vs ACAS_ONLY | 6.3523e-10 | - | 7.3794e-10 |
| 50 | HYBRID_AI vs BASELINE | 4.0819e-10 | 7.0790e-10 | - |
| 50 | HYBRID_AI vs ACAS_ONLY | 5.0343e-10 | - | 7.4702e-10 |
| 100 | HYBRID_AI vs BASELINE | 6.4869e-10 | 7.3061e-10 | - |
| 100 | HYBRID_AI vs ACAS_ONLY | 1.2865e-09 | - | 7.4956e-10 |

## Experiment 2: Component Ablation Summary (N=50, Harsh Wind + Pop-Up NFZ)

- **static_fixed**: NMAC=`0.40 [0.24, 0.58]`, LoS=`3.12`, NFZ=`0.40`, ACAS RA=`13.02 [11.18, 15.00]`, L1 Interception=`53.5% [48.8, 58.5]`
- **adaptive_tube_astar**: NMAC=`0.30 [0.14, 0.46]`, LoS=`3.12`, NFZ=`0.42`, ACAS RA=`11.26 [9.70, 12.90]`, L1 Interception=`59.6% [55.6, 63.7]`
- **Wilcoxon (NMAC)**: `p = 4.0831e-01`
- **Wilcoxon (ACAS RA)**: `p = 6.6763e-02`
- **Wilcoxon (L1 Interception %)**: `p = 9.9535e-03`