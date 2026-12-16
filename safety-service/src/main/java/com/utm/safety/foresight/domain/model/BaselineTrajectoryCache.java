package com.utm.safety.foresight.domain.model;

import com.utm.safety.foresight.domain.model.ForesightDomainModels.AgentState;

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
            double newMinX = Math.min(x0, x1);
            double newMaxX = terminal[b0 + idx] ? Double.NEGATIVE_INFINITY : Math.max(x0, x1);
            segMinX[b0 + idx] = newMinX;
            segMaxX[b0 + idx] = newMaxX;
            int oldPos = 0;
            while (oldPos < n && sortedIdx[b0 + oldPos] != idx) {
                oldPos++;
            }
            if (oldPos < n) {
                int newPos = oldPos;
                while (newPos > 0 && segMinX[b0 + sortedIdx[b0 + newPos - 1]] > newMinX) {
                    sortedIdx[b0 + newPos] = sortedIdx[b0 + newPos - 1];
                    newPos--;
                }
                while (newPos + 1 < n && segMinX[b0 + sortedIdx[b0 + newPos + 1]] < newMinX) {
                    sortedIdx[b0 + newPos] = sortedIdx[b0 + newPos + 1];
                    newPos++;
                }
                sortedIdx[b0 + newPos] = idx;
                int start = Math.min(oldPos, newPos);
                double runningMax = start > 0 ? prefixMaxX[b0 + start - 1] : Double.NEGATIVE_INFINITY;
                for (int p = start; p < n; p++) {
                    double mx = segMaxX[b0 + sortedIdx[b0 + p]];
                    if (mx > runningMax) runningMax = mx;
                    prefixMaxX[b0 + p] = runningMax;
                }
            }
        }
    }
}
