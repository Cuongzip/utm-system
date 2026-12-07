# DROPS-UTM Quantitative Monte Carlo Benchmark Summary

- Main Ablation Runs: `800` rows across densities `[10, 25, 50, 100]`
- Component Ablation Runs: `100` rows (`static_fixed` vs `adaptive_tube_astar`, N=50)
- Robustness Sweep Runs: `180` rows (GPS noise 0..10m x C2 latency 0..5s, N=50)

## Experiment 1: Main Ablation Study (Mean [95% Bootstrap CI])

| N | Mode | NMAC | LoS | NFZ | L1 Int (%) | ACAS RA | dT (s) | dE (Wh) | dSOC (%) | Tick p95 (ms) | Exec p95 (ms) | Cold LLM p50 (ms) | Cache Hit (%) |
|---:|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 10 | BASELINE | 7.00 [7.00, 7.00] | 7.00 | 0.00 | 0.0 | 0.00 | 0.0 | 0.00 | 0.00 | 0.00 | 0.00 | 0 | 0.0 |
| 10 | ACAS_ONLY | 1.18 [0.98, 1.38] | 3.06 | 0.00 | 0.0 | 19.90 | 0.0 | 0.49 | 0.10 | 0.00 | 0.00 | 0 | 0.0 |
| 10 | TWO_LAYER_DETERMINISTIC | 0.00 [0.00, 0.00] | 0.74 | 0.44 | 64.8 | 3.28 | 6.5 | 0.80 | 0.16 | 46.73 | 88.70 | 0 | 0.0 |
| 10 | TWO_LAYER_HYBRID_AI | 0.00 [0.00, 0.00] | 0.82 | 0.44 | 63.7 | 3.36 | 6.3 | 0.79 | 0.16 | 30.62 | 58.30 | 2705 | 72.8 |
| 25 | BASELINE | 18.98 [18.88, 19.10] | 19.62 | 0.12 | 0.0 | 0.00 | 0.0 | 0.00 | 0.00 | 0.00 | 0.00 | 0 | 0.0 |
| 25 | ACAS_ONLY | 2.98 [2.76, 3.20] | 8.46 | 0.12 | 0.0 | 44.84 | 0.0 | 0.37 | 0.07 | 0.00 | 0.00 | 0 | 0.0 |
| 25 | TWO_LAYER_DETERMINISTIC | 0.04 [0.00, 0.10] | 1.66 | 0.36 | 59.5 | 7.62 | 10.2 | 1.05 | 0.21 | 23.09 | 37.75 | 0 | 0.0 |
| 25 | TWO_LAYER_HYBRID_AI | 0.04 [0.00, 0.10] | 1.66 | 0.36 | 59.5 | 7.62 | 10.2 | 1.05 | 0.21 | 19.20 | 32.77 | 2617 | 79.8 |
| 50 | BASELINE | 25.60 [25.36, 25.86] | 27.98 | 0.34 | 0.0 | 0.00 | 0.0 | 0.00 | 0.00 | 0.00 | 0.00 | 0 | 0.0 |
| 50 | ACAS_ONLY | 3.90 [3.68, 4.12] | 11.12 | 0.34 | 0.0 | 58.80 | 0.0 | 0.27 | 0.05 | 0.00 | 0.00 | 0 | 0.0 |
| 50 | TWO_LAYER_DETERMINISTIC | 0.02 [0.00, 0.06] | 1.98 | 0.48 | 60.9 | 10.30 | 6.6 | 0.71 | 0.14 | 28.87 | 47.16 | 0 | 0.0 |
| 50 | TWO_LAYER_HYBRID_AI | 0.02 [0.00, 0.06] | 1.98 | 0.48 | 60.9 | 10.30 | 6.6 | 0.71 | 0.14 | 28.80 | 44.49 | 2607 | 79.2 |
| 100 | BASELINE | 27.68 [27.18, 28.20] | 39.54 | 0.58 | 0.0 | 0.00 | 0.0 | 0.00 | 0.00 | 0.00 | 0.00 | 0 | 0.0 |
| 100 | ACAS_ONLY | 3.86 [3.54, 4.18] | 14.78 | 0.58 | 0.0 | 73.56 | 0.0 | 0.21 | 0.04 | 0.00 | 0.00 | 0 | 0.0 |
| 100 | TWO_LAYER_DETERMINISTIC | 0.24 [0.10, 0.40] | 4.86 | 0.66 | 60.9 | 16.48 | 5.1 | 0.56 | 0.11 | 60.42 | 83.55 | 0 | 0.0 |
| 100 | TWO_LAYER_HYBRID_AI | 0.24 [0.10, 0.40] | 4.84 | 0.66 | 60.8 | 16.56 | 5.1 | 0.56 | 0.11 | 61.73 | 81.61 | 2591 | 72.0 |

## Statistical Significance (Paired Wilcoxon Signed-Rank Test)

| N | Comparison | NMAC p-value | LoS p-value | ACAS RA p-value |
|---:|---|---:|---:|---:|
| 10 | HYBRID_AI vs BASELINE | 1.5375e-12 | 3.4243e-10 | - |
| 10 | HYBRID_AI vs ACAS_ONLY | 8.0893e-09 | - | 7.3727e-10 |
| 25 | HYBRID_AI vs BASELINE | 5.9596e-11 | 6.4320e-10 | - |
| 25 | HYBRID_AI vs ACAS_ONLY | 4.3393e-10 | - | 7.4584e-10 |
| 50 | HYBRID_AI vs BASELINE | 3.5031e-10 | 6.6985e-10 | - |
| 50 | HYBRID_AI vs ACAS_ONLY | 4.4931e-10 | - | 7.4567e-10 |
| 100 | HYBRID_AI vs BASELINE | 6.3981e-10 | 7.2747e-10 | - |
| 100 | HYBRID_AI vs ACAS_ONLY | 5.6334e-10 | - | 7.4872e-10 |

## Experiment 2: Component Ablation Summary (N=50, Harsh Wind + Pop-Up NFZ)

- **static_fixed**: NMAC=`0.06 [0.00, 0.12]`, LoS=`2.66`, NFZ=`0.36`, ACAS RA=`11.92 [10.42, 13.56]`, L1 Interception=`56.2% [52.2, 59.9]`
- **adaptive_tube_astar**: NMAC=`0.06 [0.00, 0.16]`, LoS=`2.62`, NFZ=`0.50`, ACAS RA=`12.54 [11.12, 14.18]`, L1 Interception=`54.6% [51.0, 58.0]`
- **Wilcoxon (NMAC)**: `p = 1.0000e+00`
- **Wilcoxon (ACAS RA)**: `p = 6.2226e-01`
- **Wilcoxon (L1 Interception %)**: `p = 9.0893e-01`