from __future__ import annotations

import argparse
from pathlib import Path
from typing import Dict, List, Tuple

import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt
import numpy as np
import pandas as pd
import seaborn as sns
from scipy import stats


MODE_ORDER = [
    "BASELINE",
    "ACAS_ONLY",
    "TWO_LAYER_DETERMINISTIC",
    "TWO_LAYER_HYBRID_AI",
]

PALETTE = {
    "BASELINE": "#D55E00",
    "ACAS_ONLY": "#E69F00",
    "TWO_LAYER_DETERMINISTIC": "#0072B2",
    "TWO_LAYER_HYBRID_AI": "#009E73",
}

LINESTYLES = {
    "BASELINE": "--",
    "ACAS_ONLY": "-.",
    "TWO_LAYER_DETERMINISTIC": ":",
    "TWO_LAYER_HYBRID_AI": "-",
}

MARKERS = {
    "BASELINE": "o",
    "ACAS_ONLY": "s",
    "TWO_LAYER_DETERMINISTIC": "^",
    "TWO_LAYER_HYBRID_AI": "D",
}

LABELS = {
    "en": {
        "modes": {
            "BASELINE": "Baseline (No Deconfliction)",
            "ACAS_ONLY": "Layer-2 Only (ACAS RA)",
            "TWO_LAYER_DETERMINISTIC": "2-Layer Deterministic",
            "TWO_LAYER_HYBRID_AI": "2-Layer + Hybrid AI (Proposed)",
        },
        "uav_density": "Active UAV Count (N)",
        "fig1_title": "Safety Scaling Under Increasing Airspace Density (Monte Carlo, n=50 seeds)",
        "fig1_nmac_y": "NMAC Episodes / Run (<50m horiz, <15m vert)",
        "fig1_los_y": "Loss of Separation Episodes / Run (<150m horiz, <30m vert)",
        "fig2_title": "Proactive Layer-1 Conflict Interception vs. Layer-2 ACAS RA Fallbacks",
        "fig2_l1_y": "Layer-1 4D Foresight Interception Rate (%)",
        "fig2_acas_y": "Layer-2 ACAS RA Fallback Triggers / Run",
        "fig3_title": "Operational Overhead Across Deconfliction Architectures",
        "fig3_delay_y": "Mean Arrival Delay Δt (s)",
        "fig3_energy_y": "Mean Extra Energy ΔE (Wh)",
        "fig3_dist_y": "Mean Extra Flight Distance Δd (m)",
        "fig4_title": "Real-Time Computational Scaling & Verified-First Intent Caching Speedup",
        "fig4_left_sub": "(a) 4D Watchdog Cycle Latency Scaling",
        "fig4_right_sub": "(b) Cold LLM Call vs. Cached Auto-ATC Median Cycle",
        "fig4_tick_y": "Watchdog Evaluation Latency (ms)",
        "fig4_exec_y": "Latency (ms, log scale)",
        "fig4_cold_llm": "Cold LLM Advisory Call (p50)",
        "fig4_cached_exec": "Intent-Cached Watchdog Tick (p50)",
        "fig4_budget": "2000 ms Watchdog Period",
        "fig4_target": "50 ms Real-Time Target",
        "fig5_title": "Component Ablation: Wind Uncertainty Tube & Local A* Under Gusts & Dynamic NFZ (N=50)",
        "fig5_static": "Static Buffer + Simple Bypass",
        "fig5_adaptive": "Dynamic Uncertainty Tube + Local A*",
        "fig5_y": "Mean Value (95% CI)",
        "fig5_metrics": ["NMAC Episodes / Run", "ACAS RA Fallbacks / Run", "Layer-1 Interception (%)"],
        "fig6_title": "Perturbation Robustness: GPS Noise σ vs. C2 Command Latency (2-Layer Hybrid AI, N=50)",
        "fig6_left": "Mean NMAC Episodes / Run",
        "fig6_right": "Layer-1 Interception Rate (%)",
        "fig6_x": "Max C2 Command Latency (s)",
        "fig6_y": "GPS Position Noise σ (m)",
    },
    "vi": {
        "modes": {
            "BASELINE": "Baseline (Không giải tỏa)",
            "ACAS_ONLY": "Chỉ Tầng 2 (ACAS RA)",
            "TWO_LAYER_DETERMINISTIC": "2 Tầng Tất định (4D + ACAS)",
            "TWO_LAYER_HYBRID_AI": "2 Tầng + Hybrid AI (Đề xuất)",
        },
        "uav_density": "Số lượng UAV hoạt động đồng thời (N)",
        "fig1_title": "Đánh giá An toàn Bay theo Mật độ Không phận (Monte Carlo, 50 lượt/mức)",
        "fig1_nmac_y": "Số sự cố NMAC / lượt (<50m ngang, <15m dọc)",
        "fig1_los_y": "Số lần Mất phân cách LoS / lượt (<150m, <30m)",
        "fig2_title": "Tỷ lệ Chặn Xung đột Tầng 1 (4D Foresight) & Lượt rơi xuống ACAS RA",
        "fig2_l1_y": "Tỷ lệ chặn thành công ở Tầng 1 (%)",
        "fig2_acas_y": "Số lần kích hoạt ACAS RA Tầng 2 / lượt",
        "fig3_title": "So sánh Chi phí Khai thác: Độ trễ, Năng lượng & Quãng đường tăng thêm",
        "fig3_delay_y": "Độ trễ đến đích trung bình Δt (giây)",
        "fig3_energy_y": "Năng lượng tiêu thụ tăng thêm ΔE (Wh)",
        "fig3_dist_y": "Quãng đường bay tăng thêm Δd (m)",
        "fig4_title": "Hiệu năng Thời gian thực & Tăng tốc độ Phản hồi nhờ Intent Caching",
        "fig4_left_sub": "(a) Độ trễ chu kỳ quét 4D Watchdog theo N",
        "fig4_right_sub": "(b) Gọi LLM trực tiếp vs. Chu kỳ Watchdog qua Intent Cache",
        "fig4_tick_y": "Độ trễ đánh giá chu kỳ (ms)",
        "fig4_exec_y": "Độ trễ phản hồi (ms, thang log)",
        "fig4_cold_llm": "Gọi LLM trực tiếp (p50)",
        "fig4_cached_exec": "Chu kỳ Watchdog Intent Cache (p50)",
        "fig4_budget": "Chu kỳ Watchdog 2000 ms",
        "fig4_target": "Ngưỡng thời gian thực 50 ms",
        "fig5_title": "Đối chứng Thành phần: Ống Bất định Gió & Local A* dưới Gió giật + NFZ (N=50)",
        "fig5_static": "Vùng đệm Tĩnh + Né đơn điểm",
        "fig5_adaptive": "Ống Bất định Động + Local A* NFZ",
        "fig5_y": "Giá trị trung bình / lượt (95% CI)",
        "fig5_metrics": ["Số sự cố NMAC / lượt", "Kích hoạt ACAS RA / lượt", "Tỷ lệ chặn Tầng 1 (%)"],
        "fig6_title": "Kiểm chứng Độ bền vững dưới Nhiễu GPS σ & Độ trễ C2 (Hybrid AI, N=50)",
        "fig6_left": "Số sự cố NMAC trung bình / lượt",
        "fig6_right": "Tỷ lệ chặn ở Tầng 1 (%)",
        "fig6_x": "Độ trễ lệnh C2 tối đa (giây)",
        "fig6_y": "Nhiễu định vị GPS σ (m)",
    },
}


def setup_matplotlib_style() -> None:
    sns.set_theme(style="whitegrid", context="paper")
    plt.rcParams.update({
        "font.family": "sans-serif",
        "font.sans-serif": ["DejaVu Sans", "Arial", "Helvetica"],
        "axes.titlesize": 12.5,
        "axes.titleweight": "bold",
        "axes.labelsize": 11,
        "xtick.labelsize": 9.5,
        "ytick.labelsize": 9.5,
        "legend.fontsize": 9.2,
        "figure.titlesize": 13.5,
        "figure.titleweight": "bold",
        "axes.spines.top": False,
        "axes.spines.right": False,
        "grid.alpha": 0.35,
    })


def bootstrap_ci(values: np.ndarray, n_boot: int = 2000, seed: int = 42) -> Tuple[float, float, float]:
    arr = np.asarray(values, dtype=float)
    arr = arr[~np.isnan(arr)]
    if len(arr) == 0:
        return 0.0, 0.0, 0.0
    mean_val = float(np.mean(arr))
    if len(arr) == 1 or np.allclose(arr, mean_val):
        return mean_val, mean_val, mean_val
    rng = np.random.default_rng(seed)
    idx = rng.integers(0, len(arr), size=(n_boot, len(arr)))
    boot_means = np.mean(arr[idx], axis=1)
    lo, hi = np.percentile(boot_means, [2.5, 97.5])
    return mean_val, float(lo), float(hi)


def paired_wilcoxon_p(df: pd.DataFrame, mode_a: str, mode_b: str, density: int, col: str) -> float:
    sub_a = df[(df["mode"] == mode_a) & (df["uav_count"] == density)].sort_values("seed")
    sub_b = df[(df["mode"] == mode_b) & (df["uav_count"] == density)].sort_values("seed")
    merged = pd.merge(sub_a[["seed", col]], sub_b[["seed", col]], on="seed", suffixes=("_a", "_b"))
    if merged.empty:
        return 1.0
    x = merged[f"{col}_a"].to_numpy(dtype=float)
    y = merged[f"{col}_b"].to_numpy(dtype=float)
    if np.allclose(x, y):
        return 1.0
    _, p_val = stats.wilcoxon(x, y)
    return float(p_val)


def save_figure(fig: plt.Figure, out_dir: Path, name: str) -> None:
    out_dir.mkdir(parents=True, exist_ok=True)
    fig.savefig(out_dir / f"{name}.png", dpi=300, bbox_inches="tight")
    fig.savefig(out_dir / f"{name}.pdf", bbox_inches="tight")
    plt.close(fig)


def plot_fig1_safety_scaling(df: pd.DataFrame, out_dir: Path, lang: str) -> None:
    t = LABELS[lang]
    densities = sorted(df["uav_count"].unique())
    fig, axes = plt.subplots(1, 2, figsize=(11.8, 4.8), sharex=True)

    for ax, metric, ylabel in [
        (axes[0], "nmac_count", t["fig1_nmac_y"]),
        (axes[1], "los_count", t["fig1_los_y"]),
    ]:
        for mode in MODE_ORDER:
            means, err_lo, err_hi = [], [], []
            for d in densities:
                vals = df[(df["mode"] == mode) & (df["uav_count"] == d)][metric].to_numpy()
                m, lo, hi = bootstrap_ci(vals)
                means.append(m)
                err_lo.append(max(0.0, m - lo))
                err_hi.append(max(0.0, hi - m))
            ax.errorbar(
                densities,
                means,
                yerr=[err_lo, err_hi],
                label=t["modes"][mode],
                color=PALETTE[mode],
                linestyle=LINESTYLES[mode],
                marker=MARKERS[mode],
                linewidth=2.2,
                markersize=6.5,
                capsize=4,
            )
        ax.set_xlabel(t["uav_density"])
        ax.set_ylabel(ylabel)
        ax.set_xticks(densities)
        ax.set_ylim(bottom=0)
        sns.despine(ax=ax)

    handles, labels = axes[0].get_legend_handles_labels()
    fig.legend(handles, labels, loc="upper center", bbox_to_anchor=(0.5, 0.94), ncol=2, frameon=True)
    fig.suptitle(t["fig1_title"], y=1.02)
    fig.tight_layout(rect=[0, 0, 1, 0.85])
    save_figure(fig, out_dir, "fig1_safety_nmac_los_scaling")


def plot_fig2_layer1_interception(df: pd.DataFrame, out_dir: Path, lang: str) -> None:
    t = LABELS[lang]
    densities = sorted(df["uav_count"].unique())
    x = np.arange(len(densities))

    fig, axes = plt.subplots(1, 2, figsize=(12.0, 4.8))

    l1_modes = ["TWO_LAYER_DETERMINISTIC", "TWO_LAYER_HYBRID_AI"]
    width = 0.34
    for idx, mode in enumerate(l1_modes):
        means, err_lo, err_hi = [], [], []
        for d in densities:
            vals = df[(df["mode"] == mode) & (df["uav_count"] == d)]["layer1_interception_rate_pct"].to_numpy()
            m, lo, hi = bootstrap_ci(vals)
            means.append(m)
            err_lo.append(max(0.0, m - lo))
            err_hi.append(max(0.0, hi - m))
        offset = (idx - 0.5) * width
        bars = axes[0].bar(
            x + offset, means, width, yerr=[err_lo, err_hi], capsize=3.5,
            label=t["modes"][mode], color=PALETTE[mode], alpha=0.92, edgecolor="white",
        )
        for bar, val, e_hi in zip(bars, means, err_hi):
            axes[0].text(
                bar.get_x() + bar.get_width() / 2.0, val + e_hi + 2.0, f"{val:.1f}%",
                ha="center", va="bottom", fontsize=8.5, fontweight="bold",
            )
    axes[0].set_xticks(x)
    axes[0].set_xticklabels([str(d) for d in densities])
    axes[0].set_xlabel(t["uav_density"])
    axes[0].set_ylabel(t["fig2_l1_y"])
    axes[0].set_ylim(0, 124)
    axes[0].legend(loc="upper center", ncol=2, frameon=True)
    sns.despine(ax=axes[0])

    acas_modes = ["ACAS_ONLY", "TWO_LAYER_DETERMINISTIC", "TWO_LAYER_HYBRID_AI"]
    width3 = 0.25
    for idx, mode in enumerate(acas_modes):
        means, err_lo, err_hi = [], [], []
        for d in densities:
            vals = df[(df["mode"] == mode) & (df["uav_count"] == d)]["acas_ra_trigger_count"].to_numpy()
            m, lo, hi = bootstrap_ci(vals)
            means.append(m)
            err_lo.append(max(0.0, m - lo))
            err_hi.append(max(0.0, hi - m))
        offset = (idx - 1.0) * width3
        axes[1].bar(
            x + offset, means, width3, yerr=[err_lo, err_hi], capsize=3,
            label=t["modes"][mode], color=PALETTE[mode], alpha=0.92, edgecolor="white",
        )
    axes[1].set_xticks(x)
    axes[1].set_xticklabels([str(d) for d in densities])
    axes[1].set_xlabel(t["uav_density"])
    axes[1].set_ylabel(t["fig2_acas_y"])
    axes[1].set_ylim(bottom=0)
    axes[1].legend(loc="upper left", frameon=True)
    sns.despine(ax=axes[1])

    fig.suptitle(t["fig2_title"], y=1.02)
    fig.tight_layout()
    save_figure(fig, out_dir, "fig2_layer1_interception_rate")


def plot_fig3_operational_costs(df: pd.DataFrame, out_dir: Path, lang: str) -> None:
    t = LABELS[lang]
    densities = sorted(df["uav_count"].unique())
    cost_modes = ["ACAS_ONLY", "TWO_LAYER_DETERMINISTIC", "TWO_LAYER_HYBRID_AI"]

    work_df = df.copy()
    work_df["extra_dist_m"] = work_df["mean_extra_distance_km"] * 1000.0

    fig, axes = plt.subplots(1, 3, figsize=(13.8, 4.6), sharex=True)
    metrics = [
        ("mean_delay_sec", t["fig3_delay_y"]),
        ("mean_delta_wh", t["fig3_energy_y"]),
        ("extra_dist_m", t["fig3_dist_y"]),
    ]

    for ax, (col, ylabel) in zip(axes, metrics):
        for mode in cost_modes:
            means, err_lo, err_hi = [], [], []
            for d in densities:
                vals = work_df[(work_df["mode"] == mode) & (work_df["uav_count"] == d)][col].to_numpy()
                m, lo, hi = bootstrap_ci(vals)
                means.append(m)
                err_lo.append(max(0.0, m - lo))
                err_hi.append(max(0.0, hi - m))
            ax.errorbar(
                densities, means, yerr=[err_lo, err_hi],
                label=t["modes"][mode], color=PALETTE[mode],
                linestyle=LINESTYLES[mode], marker=MARKERS[mode],
                linewidth=2.0, markersize=6.0, capsize=3.5,
            )
        ax.set_xlabel(t["uav_density"])
        ax.set_ylabel(ylabel)
        ax.set_xticks(densities)
        ax.set_ylim(bottom=0)
        sns.despine(ax=ax)

    handles, labels = axes[0].get_legend_handles_labels()
    fig.legend(handles, labels, loc="upper center", bbox_to_anchor=(0.5, 0.94), ncol=3, frameon=True)
    fig.suptitle(t["fig3_title"], y=1.02)
    fig.tight_layout(rect=[0, 0, 1, 0.85])
    save_figure(fig, out_dir, "fig3_operational_cost_tradeoff")


def plot_fig4_latency_and_caching(df: pd.DataFrame, out_dir: Path, lang: str) -> None:
    t = LABELS[lang]
    densities = sorted(df["uav_count"].unique())
    ai_df = df[df["mode"] == "TWO_LAYER_HYBRID_AI"]

    fig, axes = plt.subplots(1, 2, figsize=(12.4, 5.0))

    for col, lbl, clr, mrk in [
        ("tick_latency_p50_ms", "p50", "#009E73", "o"),
        ("tick_latency_p95_ms", "p95", "#0072B2", "s"),
        ("tick_latency_p99_ms", "p99", "#D55E00", "^"),
    ]:
        ys = [float(ai_df[ai_df["uav_count"] == d][col].mean()) for d in densities]
        axes[0].plot(densities, ys, marker=mrk, linewidth=2.1, markersize=6.5, color=clr, label=lbl)
    axes[0].axhline(2000.0, color="#555555", linestyle="--", linewidth=1.2, label=t["fig4_budget"])
    axes[0].set_title(t["fig4_left_sub"], pad=10)
    axes[0].set_xlabel(t["uav_density"])
    axes[0].set_ylabel(t["fig4_tick_y"])
    axes[0].set_xticks(densities)
    axes[0].set_ylim(bottom=0)
    axes[0].legend(loc="upper left", frameon=True)
    sns.despine(ax=axes[0])

    x = np.arange(len(densities))
    w = 0.34
    cold_vals = [max(0.1, float(ai_df[ai_df["uav_count"] == d]["cold_llm_latency_p50_ms"].mean())) for d in densities]
    cached_vals = [max(0.1, float(ai_df[ai_df["uav_count"] == d]["tick_latency_p50_ms"].mean())) for d in densities]

    b1 = axes[1].bar(x - w / 2, cold_vals, w, color="#CC79A7", label=t["fig4_cold_llm"], edgecolor="white")
    b2 = axes[1].bar(x + w / 2, cached_vals, w, color="#009E73", label=t["fig4_cached_exec"], edgecolor="white")
    axes[1].set_yscale("log")
    axes[1].axhline(50.0, color="#D55E00", linestyle="--", linewidth=1.3, label=t["fig4_target"])
    axes[1].set_ylim(0.3, max(cold_vals) * 35.0)
    for bar, val in zip(b1, cold_vals):
        axes[1].text(bar.get_x() + bar.get_width() / 2.0, val * 1.18, f"{val:.0f}", ha="center", va="bottom", fontsize=8.3, fontweight="bold")
    for bar, val in zip(b2, cached_vals):
        axes[1].text(bar.get_x() + bar.get_width() / 2.0, val * 1.18, f"{val:.1f}", ha="center", va="bottom", fontsize=8.3, fontweight="bold")
    axes[1].set_title(t["fig4_right_sub"], pad=10)
    axes[1].set_xticks(x)
    axes[1].set_xticklabels([str(d) for d in densities])
    axes[1].set_xlabel(t["uav_density"])
    axes[1].set_ylabel(t["fig4_exec_y"])
    axes[1].legend(loc="upper right", frameon=True)
    sns.despine(ax=axes[1])

    fig.suptitle(t["fig4_title"], y=1.02)
    fig.tight_layout()
    save_figure(fig, out_dir, "fig4_realtime_latency_and_caching")


def plot_fig5_component_ablation(comp_df: pd.DataFrame, out_dir: Path, lang: str) -> None:
    t = LABELS[lang]
    cols = ["nmac_count", "acas_ra_trigger_count", "layer1_interception_rate_pct"]
    static_df = comp_df[comp_df["scenario_tag"] == "static_fixed"].sort_values("seed")
    adap_df = comp_df[comp_df["scenario_tag"] == "adaptive_tube_astar"].sort_values("seed")

    fig, axes = plt.subplots(1, 3, figsize=(12.6, 4.7))

    for idx, (ax, col, title) in enumerate(zip(axes, cols, t["fig5_metrics"])):
        sm, sl, sh = bootstrap_ci(static_df[col].to_numpy())
        am, al, ah = bootstrap_ci(adap_df[col].to_numpy())
        s_lo, s_hi = max(0.0, sm - sl), max(0.0, sh - sm)
        a_lo, a_hi = max(0.0, am - al), max(0.0, ah - am)

        merged = pd.merge(static_df[["seed", col]], adap_df[["seed", col]], on="seed", suffixes=("_s", "_a"))
        xv = merged[f"{col}_s"].to_numpy(dtype=float)
        yv = merged[f"{col}_a"].to_numpy(dtype=float)
        if np.allclose(xv, yv):
            p_val = 1.0
        else:
            _, p_val = stats.wilcoxon(xv, yv)
            p_val = float(p_val)

        b1 = ax.bar([0], [sm], 0.55, yerr=[[s_lo], [s_hi]], capsize=4.5, color="#E69F00", label=t["fig5_static"], edgecolor="white")
        b2 = ax.bar([0.7], [am], 0.55, yerr=[[a_lo], [a_hi]], capsize=4.5, color="#009E73", label=t["fig5_adaptive"], edgecolor="white")

        ax.text(0, sm + s_hi + max(0.03, (sm + s_hi) * 0.03), f"{sm:.2f}" if col != "layer1_interception_rate_pct" else f"{sm:.1f}%",
                ha="center", va="bottom", fontsize=9, fontweight="bold")
        ax.text(0.7, am + a_hi + max(0.03, (am + a_hi) * 0.03), f"{am:.2f}" if col != "layer1_interception_rate_pct" else f"{am:.1f}%",
                ha="center", va="bottom", fontsize=9, fontweight="bold")

        if col == "layer1_interception_rate_pct":
            delta_txt = f"+{am - sm:.1f} pp"
        else:
            red = ((am - sm) / sm * 100.0) if sm > 0 else 0.0
            delta_txt = f"{red:.1f}%"
        p_txt = "p < 0.001" if p_val < 0.001 else f"p = {p_val:.3f}"
        top_y = max(sm + s_hi, am + a_hi)
        val_offset = max(0.025, top_y * 0.03)
        y_ann = max(top_y + val_offset + (top_y * 0.14 if top_y > 0 else 0.14), top_y * 1.24)
        ax.text(0.35, y_ann, f"{delta_txt} ({p_txt})",
                ha="center", va="bottom", fontsize=9.0, fontweight="bold",
                bbox=dict(boxstyle="round,pad=0.25", facecolor="#F4F6F8", edgecolor="#CCCCCC"))

        ax.set_xticks([0, 0.7])
        ax.set_xticklabels(["Static", "Adaptive"])
        ax.set_title(title, pad=8)
        ax.set_ylim(0, max(y_ann * 1.18, 0.65))
        if idx == 0:
            ax.set_ylabel(t["fig5_y"])
        sns.despine(ax=ax)

    handles, labels = axes[0].get_legend_handles_labels()
    fig.legend(handles, labels, loc="upper center", bbox_to_anchor=(0.5, 0.93), ncol=2, frameon=True)
    fig.suptitle(t["fig5_title"], y=1.02)
    fig.tight_layout(rect=[0, 0, 1, 0.84])
    save_figure(fig, out_dir, "fig5_uncertainty_tube_astar_ablation")


def plot_fig6_robustness_heatmap(rob_df: pd.DataFrame, out_dir: Path, lang: str) -> None:
    t = LABELS[lang]
    piv_nmac = rob_df.pivot_table(
        index="gps_noise_sigma_m", columns="c2_latency_max_sec", values="nmac_count", aggfunc="mean"
    )
    piv_l1 = rob_df.pivot_table(
        index="gps_noise_sigma_m", columns="c2_latency_max_sec", values="layer1_interception_rate_pct", aggfunc="mean"
    )

    fig, axes = plt.subplots(1, 2, figsize=(11.2, 4.6))
    sns.heatmap(
        piv_nmac, annot=True, fmt=".2f", cmap="YlOrRd", linewidths=0.8,
        cbar_kws={"shrink": 0.85}, ax=axes[0],
    )
    axes[0].set_title(t["fig6_left"])
    axes[0].set_xlabel(t["fig6_x"])
    axes[0].set_ylabel(t["fig6_y"])

    sns.heatmap(
        piv_l1, annot=True, fmt=".1f", cmap="YlGnBu", vmin=0, vmax=100, linewidths=0.8,
        cbar_kws={"shrink": 0.85}, ax=axes[1],
    )
    axes[1].set_title(t["fig6_right"])
    axes[1].set_xlabel(t["fig6_x"])
    axes[1].set_ylabel(t["fig6_y"])

    fig.suptitle(t["fig6_title"], y=1.02)
    fig.tight_layout()
    save_figure(fig, out_dir, "fig6_robustness_gps_c2_heatmap")


def generate_reports(
    ablation_df: pd.DataFrame,
    comp_df: pd.DataFrame,
    rob_df: pd.DataFrame,
    results_dir: Path,
) -> None:
    densities = [int(d) for d in sorted(ablation_df["uav_count"].unique())]
    md_lines: List[str] = [
        "# DROPS-UTM Quantitative Monte Carlo Benchmark Summary",
        "",
        f"- Main Ablation Runs: `{len(ablation_df)}` rows across densities `{densities}`",
        f"- Component Ablation Runs: `{len(comp_df)}` rows (`static_fixed` vs `adaptive_tube_astar`, N=50)",
        f"- Robustness Sweep Runs: `{len(rob_df)}` rows (GPS noise 0..10m x C2 latency 0..5s, N=50)",
        "",
        "## Experiment 1: Main Ablation Study (Mean [95% Bootstrap CI])",
        "",
        "| N | Mode | NMAC | LoS | NFZ | L1 Int (%) | ACAS RA | dT (s) | dE (Wh) | dSOC (%) | Tick p95 (ms) | Exec p95 (ms) | Cold LLM p50 (ms) | Cache Hit (%) |",
        "|---:|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|",
    ]

    tex_lines: List[str] = [
        "% Auto-generated by benchmarks/analysis/analyze_and_plot.py",
        "\\begin{table}[htbp]",
        "\\centering",
        "\\caption{Ablation study across airspace densities (10--100 UAVs, 50 Monte Carlo seeds per configuration).}",
        "\\begin{tabular}{r l c c c c c c}",
        "\\hline",
        "$N$ & Configuration & NMAC $\\downarrow$ & LoS $\\downarrow$ & L1 Int. (\\%) $\\uparrow$ & ACAS RA $\\downarrow$ & $\\Delta t$ (s) & Exec $p_{95}$ (ms) \\\\",
        "\\hline",
    ]

    for d in densities:
        for mode in MODE_ORDER:
            sub = ablation_df[(ablation_df["uav_count"] == d) & (ablation_df["mode"] == mode)]
            if sub.empty:
                continue
            nmac_m, nmac_l, nmac_h = bootstrap_ci(sub["nmac_count"].to_numpy())
            los_m, _, _ = bootstrap_ci(sub["los_count"].to_numpy())
            nfz_m, _, _ = bootstrap_ci(sub["nfz_breach_count"].to_numpy())
            l1_m, _, _ = bootstrap_ci(sub["layer1_interception_rate_pct"].to_numpy())
            acas_m, _, _ = bootstrap_ci(sub["acas_ra_trigger_count"].to_numpy())
            dt_m, _, _ = bootstrap_ci(sub["mean_delay_sec"].to_numpy())
            dwh_m, _, _ = bootstrap_ci(sub["mean_delta_wh"].to_numpy())
            dsoc_m, _, _ = bootstrap_ci(sub["mean_delta_soc_pct"].to_numpy())
            tick_p95 = float(sub["tick_latency_p95_ms"].mean())
            exec_p95 = float(sub["auto_atc_exec_latency_p95_ms"].mean())
            cold_p50 = float(sub["cold_llm_latency_p50_ms"].mean())
            hit_m = float(sub["cache_hit_rate_pct"].mean())

            md_lines.append(
                f"| {d} | {mode} | {nmac_m:.2f} [{nmac_l:.2f}, {nmac_h:.2f}] | {los_m:.2f} | {nfz_m:.2f} "
                f"| {l1_m:.1f} | {acas_m:.2f} | {dt_m:.1f} | {dwh_m:.2f} | {dsoc_m:.2f} "
                f"| {tick_p95:.2f} | {exec_p95:.2f} | {cold_p50:.0f} | {hit_m:.1f} |"
            )
            mode_tex = mode.replace("_", "\\_")
            tex_lines.append(
                f"{d} & {mode_tex} & {nmac_m:.2f} & {los_m:.2f} & {l1_m:.1f} & {acas_m:.2f} & {dt_m:.1f} & {exec_p95:.2f} \\\\"
            )
        tex_lines.append("\\hline")

    tex_lines.extend(["\\end{tabular}", "\\end{table}"])

    md_lines.extend([
        "",
        "## Statistical Significance (Paired Wilcoxon Signed-Rank Test)",
        "",
        "| N | Comparison | NMAC p-value | LoS p-value | ACAS RA p-value |",
        "|---:|---|---:|---:|---:|",
    ])
    for d in densities:
        p_nmac_base = paired_wilcoxon_p(ablation_df, "TWO_LAYER_HYBRID_AI", "BASELINE", d, "nmac_count")
        p_los_base = paired_wilcoxon_p(ablation_df, "TWO_LAYER_HYBRID_AI", "BASELINE", d, "los_count")
        p_acas = paired_wilcoxon_p(ablation_df, "TWO_LAYER_HYBRID_AI", "ACAS_ONLY", d, "acas_ra_trigger_count")
        p_nmac_acas = paired_wilcoxon_p(ablation_df, "TWO_LAYER_HYBRID_AI", "ACAS_ONLY", d, "nmac_count")
        md_lines.append(
            f"| {d} | HYBRID_AI vs BASELINE | {p_nmac_base:.4e} | {p_los_base:.4e} | - |"
        )
        md_lines.append(
            f"| {d} | HYBRID_AI vs ACAS_ONLY | {p_nmac_acas:.4e} | - | {p_acas:.4e} |"
        )

    if not comp_df.empty:
        md_lines.extend(["", "## Experiment 2: Component Ablation Summary (N=50, Harsh Wind + Pop-Up NFZ)", ""])
        s_df = comp_df[comp_df["scenario_tag"] == "static_fixed"].sort_values("seed")
        a_df = comp_df[comp_df["scenario_tag"] == "adaptive_tube_astar"].sort_values("seed")
        for tag in ["static_fixed", "adaptive_tube_astar"]:
            sub = comp_df[comp_df["scenario_tag"] == tag]
            nmac_m, nmac_l, nmac_h = bootstrap_ci(sub["nmac_count"].to_numpy())
            acas_m, acas_l, acas_h = bootstrap_ci(sub["acas_ra_trigger_count"].to_numpy())
            l1_m, l1_l, l1_h = bootstrap_ci(sub["layer1_interception_rate_pct"].to_numpy())
            md_lines.append(
                f"- **{tag}**: NMAC=`{nmac_m:.2f} [{nmac_l:.2f}, {nmac_h:.2f}]`, "
                f"LoS=`{sub['los_count'].mean():.2f}`, "
                f"NFZ=`{sub['nfz_breach_count'].mean():.2f}`, "
                f"ACAS RA=`{acas_m:.2f} [{acas_l:.2f}, {acas_h:.2f}]`, "
                f"L1 Interception=`{l1_m:.1f}% [{l1_l:.1f}, {l1_h:.1f}]`"
            )
        for metric_col, metric_lbl in [
            ("nmac_count", "NMAC"),
            ("acas_ra_trigger_count", "ACAS RA"),
            ("layer1_interception_rate_pct", "L1 Interception %"),
        ]:
            merged_c = pd.merge(s_df[["seed", metric_col]], a_df[["seed", metric_col]], on="seed", suffixes=("_s", "_a"))
            xv = merged_c[f"{metric_col}_s"].to_numpy(dtype=float)
            yv = merged_c[f"{metric_col}_a"].to_numpy(dtype=float)
            p_c = 1.0 if np.allclose(xv, yv) else float(stats.wilcoxon(xv, yv)[1])
            md_lines.append(f"- **Wilcoxon ({metric_lbl})**: `p = {p_c:.4e}`")

    (results_dir / "statistical_summary.md").write_text("\n".join(md_lines), encoding="utf-8")
    (results_dir / "tables_latex.tex").write_text("\n".join(tex_lines), encoding="utf-8")


def main() -> None:
    parser = argparse.ArgumentParser(description="Analyze DROPS-UTM Monte Carlo results and generate 300-DPI charts.")
    parser.add_argument("--results-dir", type=Path, default=Path("../results"))
    parser.add_argument("--figures-dir", type=Path, default=Path("../figures"))
    parser.add_argument("--lang", choices=["en", "vi"], default="vi")
    args = parser.parse_args()

    setup_matplotlib_style()

    ablation_df = pd.read_csv(args.results_dir / "ablation_runs.csv")
    comp_df = pd.read_csv(args.results_dir / "component_ablation.csv")
    rob_df = pd.read_csv(args.results_dir / "robustness_noise_latency.csv")

    lang_fig_dir = args.figures_dir / args.lang
    plot_fig1_safety_scaling(ablation_df, lang_fig_dir, args.lang)
    plot_fig2_layer1_interception(ablation_df, lang_fig_dir, args.lang)
    plot_fig3_operational_costs(ablation_df, lang_fig_dir, args.lang)
    plot_fig4_latency_and_caching(ablation_df, lang_fig_dir, args.lang)
    if not comp_df.empty:
        plot_fig5_component_ablation(comp_df, lang_fig_dir, args.lang)
    if not rob_df.empty:
        plot_fig6_robustness_heatmap(rob_df, lang_fig_dir, args.lang)

    generate_reports(ablation_df, comp_df, rob_df, args.results_dir)
    print(f"Generated {args.lang} figures in {lang_fig_dir.resolve()} and reports in {args.results_dir.resolve()}")


if __name__ == "__main__":
    main()
