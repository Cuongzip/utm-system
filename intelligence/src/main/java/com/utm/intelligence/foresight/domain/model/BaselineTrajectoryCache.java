package com.utm.intelligence.foresight.domain.model;

import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.AgentState;

import java.util.List;
import java.util.Map;

public final class BaselineTrajectoryCache {

    public final List<AgentState> states;
    public final EnuFrame frame;
    public final int n;
    public final int steps;
    public final int stepSec;
    public final double[] xs;
    public final double[] ys;
    public final double[] zs;
    public final boolean[] terminal;
    public final boolean[] manned;
    public final String[] ids;
    public final double[] winds;
    public final double maxWindMs;
    public final Map<String, Integer> indexById;
    public final double[] segMinX;
    public final double[] segMaxX;
    public final double[] segMinY;
    public final double[] segMaxY;
    public final double[] segMinZ;
    public final double[] segMaxZ;
    public final int[] sortedIdx;
    public final double[] prefixMaxX;

    public BaselineTrajectoryCache(
            List<AgentState> states,
            EnuFrame frame,
            int n,
            int steps,
            int stepSec,
            double[] xs,
            double[] ys,
            double[] zs,
            boolean[] terminal,
            boolean[] manned,
            String[] ids,
            double[] winds,
            double maxWindMs,
            Map<String, Integer> indexById,
            double[] segMinX,
            double[] segMaxX,
            double[] segMinY,
            double[] segMaxY,
            double[] segMinZ,
            double[] segMaxZ,
            int[] sortedIdx,
            double[] prefixMaxX) {
        this.states = states;
        this.frame = frame;
        this.n = n;
        this.steps = steps;
        this.stepSec = stepSec;
        this.xs = xs;
        this.ys = ys;
        this.zs = zs;
        this.terminal = terminal;
        this.manned = manned;
        this.ids = ids;
        this.winds = winds;
        this.maxWindMs = maxWindMs;
        this.indexById = indexById;
        this.segMinX = segMinX;
        this.segMaxX = segMaxX;
        this.segMinY = segMinY;
        this.segMaxY = segMaxY;
        this.segMinZ = segMinZ;
        this.segMaxZ = segMaxZ;
        this.sortedIdx = sortedIdx;
        this.prefixMaxX = prefixMaxX;
    }

    public int indexOf(String id) {
        Integer idx = id != null ? indexById.get(id) : null;
        return idx != null ? idx : -1;
    }

    public void updateAgent(int idx, AgentState updatedState) {
        if (idx < 0 || idx >= n || updatedState == null) {
            return;
        }
        MutableAgentCursor cursor = MutableAgentCursor.fromState(updatedState, frame);
        for (int i = 0; i <= steps; i++) {
            int pos = i * n + idx;
            xs[pos] = cursor.x;
            ys[pos] = cursor.y;
            zs[pos] = cursor.z;
            terminal[pos] = cursor.isTerminalGround();
            if (i < steps) {
                cursor.step(stepSec);
            }
        }
        for (int i = 0; i < steps; i++) {
            int b0 = i * n;
            int b1 = (i + 1) * n;
            double x0 = xs[b0 + idx], x1 = xs[b1 + idx];
            double y0 = ys[b0 + idx], y1 = ys[b1 + idx];
            double z0 = zs[b0 + idx], z1 = zs[b1 + idx];
            segMinX[b0 + idx] = Math.min(x0, x1);
            segMaxX[b0 + idx] = terminal[b0 + idx] ? Double.NEGATIVE_INFINITY : Math.max(x0, x1);
            segMinY[b0 + idx] = Math.min(y0, y1);
            segMaxY[b0 + idx] = Math.max(y0, y1);
            segMinZ[b0 + idx] = Math.min(z0, z1);
            segMaxZ[b0 + idx] = Math.max(z0, z1);
            for (int p = 1; p < n; p++) {
                int keyIdx = sortedIdx[b0 + p];
                double keyVal = segMinX[b0 + keyIdx];
                int q = p - 1;
                while (q >= 0 && segMinX[b0 + sortedIdx[b0 + q]] > keyVal) {
                    sortedIdx[b0 + q + 1] = sortedIdx[b0 + q];
                    q--;
                }
                sortedIdx[b0 + q + 1] = keyIdx;
            }
            double runningMax = Double.NEGATIVE_INFINITY;
            for (int p = 0; p < n; p++) {
                double mx = segMaxX[b0 + sortedIdx[b0 + p]];
                if (mx > runningMax) {
                    runningMax = mx;
                }
                prefixMaxX[b0 + p] = runningMax;
            }
        }
    }
}
