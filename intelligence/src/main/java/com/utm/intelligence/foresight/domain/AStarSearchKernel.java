package com.utm.intelligence.foresight.domain;

import com.utm.intelligence.foresight.domain.AStarGeometryOps.EnuPoint;
import com.utm.intelligence.foresight.domain.AStarGridBuilder.SearchWorkspace;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class AStarSearchKernel {

    private static final double SERA_LEFT_SIDE_BIAS = 0.015;
    private static final int[] DX = { 1, -1, 0, 0, 1, 1, -1, -1 };
    private static final int[] DY = { 0, 0, 1, -1, 1, -1, 1, -1 };
    private static final double[] STEP_COST = {
            1.0, 1.0, 1.0, 1.0,
            1.41421356, 1.41421356, 1.41421356, 1.41421356
    };

    private final double nfzBufferM;
    private final double nfzBufferSq;

    public AStarSearchKernel(double nfzBufferM) {
        this.nfzBufferM = Math.max(0.0, nfzBufferM);
        this.nfzBufferSq = this.nfzBufferM * this.nfzBufferM;
    }

    public List<EnuPoint> searchRawPath(
            SearchWorkspace ws,
            double cpaRepulsionRadiusM,
            boolean preferRightTurn) {
        if (ws == null) {
            return List.of();
        }

        EnuPoint cpaEnu = ws.cpaEnu;
        double repulsionR = cpaEnu != null ? Math.max(0.0, cpaRepulsionRadiusM) : 0.0;
        double repulsionRSq = repulsionR * repulsionR;
        double biasRSq = (repulsionR * 2.0) * (repulsionR * 2.0);

        int cols = ws.cols;
        int rows = ws.rows;
        int epoch = ++ws.searchEpoch;
        double[] gScore = ws.gScore;
        int[] cameFrom = ws.cameFrom;
        int[] gEpoch = ws.gEpoch;
        int[] closedEpoch = ws.closedEpoch;

        int startIdx = ws.startRow * cols + ws.startCol;
        int goalIdx = ws.goalRow * cols + ws.goalCol;
        gScore[startIdx] = 0.0;
        gEpoch[startIdx] = epoch;
        cameFrom[startIdx] = -1;

        IndexedMinHeap open = ws.openHeap;
        open.clear();
        open.pushOrDecrease(startIdx, octileDistance(ws.startCol, ws.startRow, ws.goalCol, ws.goalRow));

        boolean reached = false;
        while (!open.isEmpty()) {
            int curIdx = open.pollMin();
            if (curIdx == goalIdx) {
                reached = true;
                break;
            }
            closedEpoch[curIdx] = epoch;

            int curCol = curIdx % cols;
            int curRow = curIdx / cols;
            for (int d = 0; d < DX.length; d++) {
                int nc = curCol + DX[d];
                int nr = curRow + DY[d];
                if (nc < 0 || nc >= cols || nr < 0 || nr >= rows || isCellBlocked(ws, nc, nr)) {
                    continue;
                }
                if (DX[d] != 0 && DY[d] != 0
                        && (isCellBlocked(ws, curCol + DX[d], curRow) || isCellBlocked(ws, curCol, curRow + DY[d]))) {
                    continue;
                }
                int nIdx = nr * cols + nc;
                if (closedEpoch[nIdx] == epoch) {
                    continue;
                }

                double penalty = 0.0;
                if (cpaEnu != null && repulsionR > 1.0) {
                    double nx = ws.searchMinX + nc * ws.stepM;
                    double ny = ws.searchMinY + nr * ws.stepM;
                    double dxCpa = nx - cpaEnu.x();
                    double dyCpa = ny - cpaEnu.y();
                    double distCpaSq = dxCpa * dxCpa + dyCpa * dyCpa;
                    if (distCpaSq < repulsionRSq) {
                        penalty += 5.0 * (1.0 - Math.sqrt(distCpaSq) / repulsionR);
                    }
                    if (preferRightTurn && distCpaSq < biasRSq) {
                        double sideRight = dxCpa * ws.dirUy - dyCpa * ws.dirUx;
                        if (sideRight < 0.0) {
                            penalty += SERA_LEFT_SIDE_BIAS * STEP_COST[d];
                        }
                    }
                }
                double tentativeG = gScore[curIdx] + STEP_COST[d] + penalty;
                if (gEpoch[nIdx] != epoch || tentativeG < gScore[nIdx]) {
                    cameFrom[nIdx] = curIdx;
                    gScore[nIdx] = tentativeG;
                    gEpoch[nIdx] = epoch;
                    double f = tentativeG + octileDistance(nc, nr, ws.goalCol, ws.goalRow);
                    open.pushOrDecrease(nIdx, f);
                }
            }
        }

        if (!reached) {
            return List.of();
        }

        List<EnuPoint> rawGridPoints = new ArrayList<>();
        int trace = goalIdx;
        while (trace != -1) {
            int tc = trace % cols;
            int tr = trace / cols;
            rawGridPoints.add(new EnuPoint(ws.searchMinX + tc * ws.stepM, ws.searchMinY + tr * ws.stepM));
            trace = cameFrom[trace];
        }
        Collections.reverse(rawGridPoints);
        if (!rawGridPoints.isEmpty()) {
            rawGridPoints.set(0, ws.startEnu);
            rawGridPoints.set(rawGridPoints.size() - 1, ws.goalEnu);
        }
        return rawGridPoints;
    }

    private boolean isCellBlocked(SearchWorkspace ws, int col, int row) {
        if ((col == ws.startCol && row == ws.startRow) || (col == ws.goalCol && row == ws.goalRow)) {
            return false;
        }
        int idx = row * ws.cols + col;
        byte state = ws.cellState[idx];
        if (state != 0) {
            return state == 2;
        }
        double cx = ws.searchMinX + col * ws.stepM;
        double cy = ws.searchMinY + row * ws.stepM;
        boolean blocked = AStarGeometryOps.isEnuBlocked(cx, cy, ws.relevantPolygons, nfzBufferM, nfzBufferSq);
        ws.cellState[idx] = (byte) (blocked ? 2 : 1);
        return blocked;
    }

    private static double octileDistance(int c1, int r1, int c2, int r2) {
        int dx = Math.abs(c1 - c2);
        int dy = Math.abs(r1 - r2);
        return Math.max(dx, dy) + 0.41421356 * Math.min(dx, dy);
    }

    static final class IndexedMinHeap {
        private final int[] nodes;
        private final double[] keys;
        private final int[] pos;
        private int size;

        IndexedMinHeap(int capacity) {
            this.nodes = new int[capacity];
            this.keys = new double[capacity];
            this.pos = new int[capacity];
            Arrays.fill(this.pos, -1);
            this.size = 0;
        }

        void clear() {
            for (int i = 0; i < size; i++) {
                pos[nodes[i]] = -1;
            }
            size = 0;
        }

        boolean isEmpty() {
            return size == 0;
        }

        void pushOrDecrease(int node, double key) {
            int p = pos[node];
            if (p >= 0) {
                if (key < keys[p]) {
                    keys[p] = key;
                    siftUp(p);
                }
                return;
            }
            int idx = size++;
            nodes[idx] = node;
            keys[idx] = key;
            pos[node] = idx;
            siftUp(idx);
        }

        int pollMin() {
            int minNode = nodes[0];
            pos[minNode] = -1;
            size--;
            if (size > 0) {
                int lastNode = nodes[size];
                nodes[0] = lastNode;
                keys[0] = keys[size];
                pos[lastNode] = 0;
                siftDown(0);
            }
            return minNode;
        }

        private void siftUp(int i) {
            int node = nodes[i];
            double key = keys[i];
            while (i > 0) {
                int parent = (i - 1) >>> 1;
                if (key >= keys[parent]) {
                    break;
                }
                int pNode = nodes[parent];
                nodes[i] = pNode;
                keys[i] = keys[parent];
                pos[pNode] = i;
                i = parent;
            }
            nodes[i] = node;
            keys[i] = key;
            pos[node] = i;
        }

        private void siftDown(int i) {
            int node = nodes[i];
            double key = keys[i];
            int half = size >>> 1;
            while (i < half) {
                int child = (i << 1) + 1;
                int right = child + 1;
                if (right < size && keys[right] < keys[child]) {
                    child = right;
                }
                if (key <= keys[child]) {
                    break;
                }
                int cNode = nodes[child];
                nodes[i] = cNode;
                keys[i] = keys[child];
                pos[cNode] = i;
                i = child;
            }
            nodes[i] = node;
            keys[i] = key;
            pos[node] = i;
        }
    }
}
