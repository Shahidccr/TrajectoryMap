/*
 * TrajectoryMap - a MeteoInfoMap plugin for HYSPLIT trajectory and dispersion analysis
 * Copyright (C) 2026 Shahidul Islam <shahidccr@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU Lesser General Public License as published by the Free Software Foundation, either version 3
 * of the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without
 * even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU
 * Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License along with this program.
 * If not, see <https://www.gnu.org/licenses/>.
 */
package org.meteothink.trajmap;

import java.util.*;

/**
 * Grid-based trajectory analysis methods for receptor modeling.
 * Implements: Frequency, CFA, CWT, PSCF, RTWC, SQRT-CWT
 *
 * Grid covers the trajectory domain with configurable resolution.
 * Each cell accumulates trajectory passage counts and concentration-weighted values.
 */
public class GridAnalysis {

    /** Analysis method types */
    public enum Method {
        FREQUENCY("Frequency"),
        CFA("CFA"),        // Concentration Field Analysis
        CWT("CWT"),        // Concentration Weighted Trajectory
        PSCF("PSCF"),      // Potential Source Contribution Function
        RTWC("RTWC"),      // Residence Time Weighted Concentration
        SQRT_CWT("SQRT-CWT"),   // square root of CWT
        CONCENTRATION("Concentration");   // HYSPLIT cdump (not a trajectory method)

        public final String label;
        Method(String label) { this.label = label; }

        /** How the values are computed, in one sentence. */
        public String about() {
            switch (this) {
                case FREQUENCY: return "Share of the trajectories that pass through each cell, each trajectory counted once";
                case CFA: return "Mean concentration of the trajectories that cross each cell (without the logarithm and time weights of the published method)";
                case CWT: return "Mean concentration weighted by the time the trajectories spend in each cell";
                case PSCF: return "Share of the trajectory hours in each cell that belong to high-concentration trajectories";
                case RTWC: return "Mean concentration weighted by the share of travel time spent in each cell (without the redistribution step of the published method)";
                case SQRT_CWT: return "Square root of CWT, which brings out weaker areas";
                default: return label;
            }
        }
    }

    /** Grid configuration */
    public static class GridConfig {
        public double minLon, maxLon, minLat, maxLat;
        public double cellSize = 0.5; // degrees
        public int nRows, nCols;

        public GridConfig(double minLon, double maxLon, double minLat, double maxLat, double cellSize) {
            this.minLon = minLon;
            this.maxLon = maxLon;
            this.minLat = minLat;
            this.maxLat = maxLat;
            this.cellSize = cellSize;
            this.nCols = (int) Math.ceil((maxLon - minLon) / cellSize);
            this.nRows = (int) Math.ceil((maxLat - minLat) / cellSize);
        }
    }

    /** Result of grid analysis */
    public static class GridResult {
        public final GridConfig config;
        public final Method method;
        public final double[][] values;
        public double minValue, maxValue;
        public String label;
        /** Permutation test results (null until a test is run). */
        public double[][] pValue;
        public boolean[][] significant;
        public int permutations;
        public double alpha;
        /** Colours on a log10 scale (HYSPLIT concentrations span many orders of magnitude). */
        public boolean logScale;

        public GridResult(GridConfig config, Method method, double[][] values) {
            this.config = config;
            this.method = method;
            this.values = values;
            this.label = method.label;
            computeRange();
        }

        private void computeRange() {
            minValue = Double.MAX_VALUE;
            maxValue = -Double.MAX_VALUE;
            for (double[] row : values) {
                for (double v : row) {
                    if (!Double.isNaN(v) && v > 0) {
                        minValue = Math.min(minValue, v);
                        maxValue = Math.max(maxValue, v);
                    }
                }
            }
            if (minValue == Double.MAX_VALUE) { minValue = 0; maxValue = 1; }
        }

        /** Apply Gaussian smoothing (focus) */
        public GridResult smooth(int radius) {
            double[][] smoothed = gaussianSmooth(values, radius);
            GridResult r = new GridResult(config, method, smoothed);
            r.label = label + " (Smoothed)";
            return r;
        }

        /** Find peak cells */
        public List<int[]> findPeaks(double threshold) {
            List<int[]> peaks = new ArrayList<>();
            double thresh = maxValue * threshold;
            for (int r = 1; r < config.nRows - 1; r++) {
                for (int c = 1; c < config.nCols - 1; c++) {
                    double v = values[r][c];
                    if (Double.isNaN(v) || v < thresh) continue;
                    boolean isPeak = true;
                    for (int dr = -1; dr <= 1 && isPeak; dr++) {
                        for (int dc = -1; dc <= 1 && isPeak; dc++) {
                            if (dr == 0 && dc == 0) continue;
                            if (values[r + dr][c + dc] > v) isPeak = false;
                        }
                    }
                    if (isPeak) peaks.add(new int[]{r, c});
                }
            }
            return peaks;
        }

        /** Get the lat/lon of grid cell center */
        public double getCellLat(int row) {
            return config.maxLat - (row + 0.5) * config.cellSize;
        }
        public double getCellLon(int col) {
            return config.minLon + (col + 0.5) * config.cellSize;
        }
    }

    /** Run any concentration method by enum. */
    public static GridResult compute(Method m, List<TdumpParser.Trajectory> trajs, double[] conc,
                                     double pscfThreshold, GridConfig cfg) {
        switch (m) {
            case FREQUENCY: return frequency(trajs, cfg);
            case CFA: return cfa(trajs, conc, cfg);
            case CWT: return cwt(trajs, conc, cfg);
            case PSCF: return pscf(trajs, conc, pscfThreshold, cfg);
            case RTWC: return rtwc(trajs, conc, cfg);
            case SQRT_CWT: return sqrtCwt(trajs, conc, cfg);
            default: throw new IllegalArgumentException(m.label);
        }
    }

    /** Progress callback for long runs: return false to cancel. */
    public interface Progress { boolean update(int done, int total); }

    /**
     * Permutation (randomisation) significance test. The concentrations are shuffled among
     * the trajectories {@code n} times and the grid recomputed; a cell's p-value is the share of
     * shuffled grids whose value is at least the observed one: p = (b + 1) / (n + 1).
     * Cells with p < alpha are significant: high values there are unlikely to arise by chance
     * from the trajectory pattern alone. The PSCF threshold is kept fixed.
     * Returns the observed result with pValue / significant filled in, or null if cancelled.
     */
    public static GridResult permutationTest(Method m, List<TdumpParser.Trajectory> trajs, double[] conc,
                                             double pscfThreshold, GridConfig cfg, int n, double alpha,
                                             long seed, Progress progress) {
        if (m == Method.FREQUENCY) throw new IllegalArgumentException("Frequency does not use concentrations.");
        GridResult obs = compute(m, trajs, conc, pscfThreshold, cfg);
        int[][] exceed = new int[cfg.nRows][cfg.nCols];
        List<Integer> valid = new ArrayList<>();
        for (int i = 0; i < Math.min(conc.length, trajs.size()); i++) if (!Double.isNaN(conc[i])) valid.add(i);
        double[] vals = new double[valid.size()];
        for (int i = 0; i < vals.length; i++) vals[i] = conc[valid.get(i)];
        Random rnd = new Random(seed);
        double[] perm = conc.clone();
        for (int it = 0; it < n; it++) {
            for (int i = vals.length - 1; i > 0; i--) {            // Fisher-Yates shuffle
                int j = rnd.nextInt(i + 1);
                double t = vals[i]; vals[i] = vals[j]; vals[j] = t;
            }
            for (int i = 0; i < vals.length; i++) perm[valid.get(i)] = vals[i];
            GridResult g = compute(m, trajs, perm, pscfThreshold, cfg);
            for (int r = 0; r < cfg.nRows; r++)
                for (int c = 0; c < cfg.nCols; c++) {
                    double o = obs.values[r][c], v = g.values[r][c];
                    if (!Double.isNaN(o) && !Double.isNaN(v) && v >= o - 1e-12) exceed[r][c]++;
                }
            if (progress != null && !progress.update(it + 1, n)) return null;
        }
        obs.pValue = new double[cfg.nRows][cfg.nCols];
        obs.significant = new boolean[cfg.nRows][cfg.nCols];
        for (int r = 0; r < cfg.nRows; r++)
            for (int c = 0; c < cfg.nCols; c++) {
                if (Double.isNaN(obs.values[r][c]) || obs.values[r][c] <= 0) { obs.pValue[r][c] = Double.NaN; continue; }
                obs.pValue[r][c] = (exceed[r][c] + 1.0) / (n + 1.0);
                obs.significant[r][c] = obs.pValue[r][c] < alpha;
            }
        obs.permutations = n;
        obs.alpha = alpha;
        return obs;
    }

    /** Copy of a result showing only significant cells (others empty). */
    public static GridResult maskNonSignificant(GridResult g) {
        double[][] v = new double[g.config.nRows][g.config.nCols];
        for (int r = 0; r < v.length; r++)
            for (int c = 0; c < v[0].length; c++)
                v[r][c] = g.significant != null && g.significant[r][c] ? g.values[r][c] : Double.NaN;
        GridResult out = new GridResult(g.config, g.method, v);
        out.label = g.label + " (p<" + g.alpha + ")";
        out.pValue = g.pValue; out.significant = g.significant;
        out.permutations = g.permutations; out.alpha = g.alpha;
        return out;
    }

    // ================================================================
    // Sampling of trajectories into grid cells
    // ================================================================

    /**
     * When true, each hourly segment between two trajectory points is split into
     * short time-weighted steps so every cell the line crosses is counted
     * (weights of one hour's steps sum to 1). When false, only the trajectory
     * endpoints (HYSPLIT points) are counted, as in TrajStat.
     */
    public static boolean segmentMode = false;

    /** Cell visits of one trajectory: cell key -> residence weight (hours). Ordered by first visit. */
    static LinkedHashMap<Long, Double> cellWeights(TdumpParser.Trajectory traj, GridConfig cfg) {
        LinkedHashMap<Long, Double> m = new LinkedHashMap<>();
        List<TdumpParser.TrajectoryPoint> pts = traj.points;
        if (!segmentMode || pts.size() < 2) {
            for (TdumpParser.TrajectoryPoint p : pts) add(m, cfg, p.lon, p.lat, 1.0);
            return m;
        }
        double stepDeg = cfg.cellSize / 4.0;
        for (int k = 0; k + 1 < pts.size(); k++) {
            TdumpParser.TrajectoryPoint a = pts.get(k), b = pts.get(k + 1);
            double dLon = b.lon - a.lon, dLat = b.lat - a.lat;
            if (Math.abs(dLon) > 180) { add(m, cfg, a.lon, a.lat, 1.0); continue; }  // dateline jump
            int n = Math.max(1, (int) Math.ceil(Math.hypot(dLon, dLat) / stepDeg));
            for (int i = 0; i < n; i++) {
                double f = (i + 0.5) / n;
                add(m, cfg, a.lon + f * dLon, a.lat + f * dLat, 1.0 / n);
            }
        }
        return m;
    }

    private static void add(Map<Long, Double> m, GridConfig cfg, double lon, double lat, double w) {
        int col = lonToCol(lon, cfg), row = latToRow(lat, cfg);
        if (row >= 0 && row < cfg.nRows && col >= 0 && col < cfg.nCols) {
            m.merge((long) row * cfg.nCols + col, w, Double::sum);
        }
    }

    /**
     * Trajectory frequency: share of trajectories passing through each cell
     * (each trajectory counted once per cell).
     */
    public static GridResult frequency(List<TdumpParser.Trajectory> trajectories, GridConfig config) {
        double[][] count = new double[config.nRows][config.nCols];
        int totalTrajs = trajectories.size();
        for (TdumpParser.Trajectory traj : trajectories) {
            for (long key : cellWeights(traj, config).keySet()) {
                count[(int) (key / config.nCols)][(int) (key % config.nCols)]++;
            }
        }
        if (totalTrajs > 0) {
            for (double[] row : count) for (int c = 0; c < row.length; c++) row[c] /= totalTrajs;
        }
        return new GridResult(config, Method.FREQUENCY, count);
    }

    /**
     * Concentration field (CFA), simple form: mean concentration of the trajectories passing through
     * each cell, each trajectory counted once per cell. The published method averages the logarithm of the
     * concentration weighted by residence time instead.
     */
    public static GridResult cfa(List<TdumpParser.Trajectory> trajectories,
                                  double[] concentrations, GridConfig config) {
        double[][] sumConc = new double[config.nRows][config.nCols];
        double[][] count = new double[config.nRows][config.nCols];
        for (int t = 0; t < trajectories.size(); t++) {
            if (t >= concentrations.length || Double.isNaN(concentrations[t])) continue;
            double conc = concentrations[t];
            for (long key : cellWeights(trajectories.get(t), config).keySet()) {
                int r = (int) (key / config.nCols), c = (int) (key % config.nCols);
                sumConc[r][c] += conc;
                count[r][c]++;
            }
        }
        double[][] result = new double[config.nRows][config.nCols];
        for (int r = 0; r < config.nRows; r++)
            for (int c = 0; c < config.nCols; c++)
                result[r][c] = count[r][c] > 0 ? sumConc[r][c] / count[r][c] : Double.NaN;
        return applyWeightFunction(new GridResult(config, Method.CFA, result), count);
    }

    /**
     * Concentration Weighted Trajectory (CWT):
     * C_ij = sum_l(C_l * tau_ijl) / sum_l(tau_ijl), tau = residence time (endpoints or hours).
     */
    public static GridResult cwt(List<TdumpParser.Trajectory> trajectories,
                                  double[] concentrations, GridConfig config) {
        double[][] sumConcTau = new double[config.nRows][config.nCols];
        double[][] sumTau = new double[config.nRows][config.nCols];
        for (int t = 0; t < trajectories.size(); t++) {
            if (t >= concentrations.length || Double.isNaN(concentrations[t])) continue;
            double conc = concentrations[t];
            for (Map.Entry<Long, Double> e : cellWeights(trajectories.get(t), config).entrySet()) {
                int r = (int) (e.getKey() / config.nCols), c = (int) (e.getKey() % config.nCols);
                sumConcTau[r][c] += conc * e.getValue();
                sumTau[r][c] += e.getValue();
            }
        }
        double[][] result = new double[config.nRows][config.nCols];
        for (int r = 0; r < config.nRows; r++)
            for (int c = 0; c < config.nCols; c++)
                result[r][c] = sumTau[r][c] > 0 ? sumConcTau[r][c] / sumTau[r][c] : Double.NaN;
        return applyWeightFunction(new GridResult(config, Method.CWT, result), sumTau);
    }

    /**
     * Potential Source Contribution Function (PSCF): PSCF_ij = m_ij / n_ij, where
     * n_ij = number of trajectory endpoints in the cell and m_ij = endpoints of
     * trajectories whose concentration is at or above the threshold
     * (standard definition, as in TrajStat).
     */
    public static GridResult pscf(List<TdumpParser.Trajectory> trajectories,
                                   double[] concentrations, double threshold, GridConfig config) {
        double[][] highCount = new double[config.nRows][config.nCols];
        double[][] totalCount = new double[config.nRows][config.nCols];
        for (int t = 0; t < trajectories.size(); t++) {
            if (t >= concentrations.length || Double.isNaN(concentrations[t])) continue;
            boolean isHigh = concentrations[t] >= threshold;
            for (Map.Entry<Long, Double> e : cellWeights(trajectories.get(t), config).entrySet()) {
                int r = (int) (e.getKey() / config.nCols), c = (int) (e.getKey() % config.nCols);
                totalCount[r][c] += e.getValue();
                if (isHigh) highCount[r][c] += e.getValue();
            }
        }
        double[][] result = new double[config.nRows][config.nCols];
        for (int r = 0; r < config.nRows; r++)
            for (int c = 0; c < config.nCols; c++)
                result[r][c] = totalCount[r][c] > 0 ? highCount[r][c] / totalCount[r][c] : Double.NaN;
        return applyWeightFunction(new GridResult(config, Method.PSCF, result), totalCount);
    }

    /**
     * Residence-time weighted concentration: each trajectory's concentration weighted by
     * the fraction of its travel time spent in the cell. The iterative redistribution of the published method is not applied.
     */
    public static GridResult rtwc(List<TdumpParser.Trajectory> trajectories,
                                   double[] concentrations, GridConfig config) {
        double[][] sumConcTau = new double[config.nRows][config.nCols];
        double[][] sumTau = new double[config.nRows][config.nCols];
        double[][] trajCount = new double[config.nRows][config.nCols];
        for (int t = 0; t < trajectories.size(); t++) {
            if (t >= concentrations.length || Double.isNaN(concentrations[t])) continue;
            double conc = concentrations[t];
            LinkedHashMap<Long, Double> cw = cellWeights(trajectories.get(t), config);
            double total = 0;
            for (double v : cw.values()) total += v;
            if (total <= 0) continue;
            for (Map.Entry<Long, Double> e : cw.entrySet()) {
                int r = (int) (e.getKey() / config.nCols), c = (int) (e.getKey() % config.nCols);
                double tau = e.getValue() / total;
                sumConcTau[r][c] += conc * tau;
                sumTau[r][c] += tau;
                trajCount[r][c]++;
            }
        }
        double[][] result = new double[config.nRows][config.nCols];
        for (int r = 0; r < config.nRows; r++)
            for (int c = 0; c < config.nCols; c++)
                result[r][c] = sumTau[r][c] > 0 ? sumConcTau[r][c] / sumTau[r][c] : Double.NaN;
        return applyWeightFunction(new GridResult(config, Method.RTWC, result), trajCount);
    }

    /**
     * Square root of CWT, for a more balanced picture. Not the published SQTBA (Simplified Quantitative
     * Transport Bias Analysis), which needs a dispersion model along each trajectory.
     */
    public static GridResult sqrtCwt(List<TdumpParser.Trajectory> trajectories,
                                    double[] concentrations, GridConfig config) {
        GridResult cwtResult = cwt(trajectories, concentrations, config);
        double[][] sqrtValues = new double[config.nRows][config.nCols];

        for (int r = 0; r < config.nRows; r++) {
            for (int c = 0; c < config.nCols; c++) {
                double v = cwtResult.values[r][c];
                sqrtValues[r][c] = Double.isNaN(v) ? Double.NaN : Math.sqrt(Math.abs(v));
            }
        }

        GridResult result = new GridResult(config, Method.SQRT_CWT, sqrtValues);
        return result;
    }

    /**
     * Apply weight function W(n_ij) to reduce uncertainty in cells with few endpoints.
     * Standard approach: W = 1.0 if n >= 3*navg, 0.7 if n >= 1.5*navg,
     * 0.42 if n >= navg, 0.17 otherwise.
     */
    /** User-adjustable weight function W(n_ij) settings. */
    public static class WeightConfig {
        public boolean enabled = true;
        /** n_ij thresholds as multiples of the average endpoints per cell (high to low). */
        public double t1 = 3.0, t2 = 1.5, t3 = 1.0;
        /** Weights for n >= t1, >= t2, >= t3, and below t3. */
        public double w1 = 1.0, w2 = 0.70, w3 = 0.42, w4 = 0.17;
        /** Cells with fewer endpoints than this are left empty (0 = keep all). */
        public int minCount = 0;

        public WeightConfig copy() {
            WeightConfig c = new WeightConfig();
            c.enabled = enabled; c.t1 = t1; c.t2 = t2; c.t3 = t3;
            c.w1 = w1; c.w2 = w2; c.w3 = w3; c.w4 = w4; c.minCount = minCount;
            return c;
        }
    }

    public static WeightConfig weight = new WeightConfig();

    private static GridResult applyWeightFunction(GridResult result, double[][] count) {
        WeightConfig wc = weight;
        // Calculate average count in cells with data
        double sumCount = 0;
        int numCells = 0;
        for (int r = 0; r < result.config.nRows; r++) {
            for (int c = 0; c < result.config.nCols; c++) {
                if (count[r][c] > 0) {
                    sumCount += count[r][c];
                    numCells++;
                }
            }
        }
        double navg = numCells > 0 ? sumCount / numCells : 1;

        for (int r = 0; r < result.config.nRows; r++) {
            for (int c = 0; c < result.config.nCols; c++) {
                if (!Double.isNaN(result.values[r][c])) {
                    double n = count[r][c];
                    if (wc.minCount > 0 && n < wc.minCount) {
                        result.values[r][c] = Double.NaN;
                        continue;
                    }
                    if (!wc.enabled) continue;
                    double w;
                    if (n >= wc.t1 * navg) w = wc.w1;
                    else if (n >= wc.t2 * navg) w = wc.w2;
                    else if (n >= wc.t3 * navg) w = wc.w3;
                    else w = wc.w4;
                    result.values[r][c] *= w;
                }
            }
        }
        result.computeRange();
        return result;
    }

    // ================================================================
    // Utility methods
    // ================================================================

    private static int lonToCol(double lon, GridConfig config) {
        return (int) Math.floor((lon - config.minLon) / config.cellSize);
    }

    private static int latToRow(double lat, GridConfig config) {
        return (int) Math.floor((config.maxLat - lat) / config.cellSize);
    }

    /** Auto-create grid config from trajectory data with margin */
    public static GridConfig autoGrid(TdumpParser.TdumpData data, double cellSize, double margin) {
        double minLon = data.getMinLon() - margin;
        double maxLon = data.getMaxLon() + margin;
        double minLat = data.getMinLat() - margin;
        double maxLat = data.getMaxLat() + margin;
        // Round to cell boundaries
        minLon = Math.floor(minLon / cellSize) * cellSize;
        maxLon = Math.ceil(maxLon / cellSize) * cellSize;
        minLat = Math.floor(minLat / cellSize) * cellSize;
        maxLat = Math.ceil(maxLat / cellSize) * cellSize;
        return new GridConfig(minLon, maxLon, minLat, maxLat, cellSize);
    }

    /** Gaussian smoothing for grid */
    private static double[][] gaussianSmooth(double[][] input, int radius) {
        int rows = input.length;
        int cols = input[0].length;
        double[][] output = new double[rows][cols];

        // Build Gaussian kernel
        int size = 2 * radius + 1;
        double[][] kernel = new double[size][size];
        double sigma = radius / 2.0;
        double sum = 0;
        for (int i = 0; i < size; i++) {
            for (int j = 0; j < size; j++) {
                double dx = i - radius;
                double dy = j - radius;
                kernel[i][j] = Math.exp(-(dx * dx + dy * dy) / (2 * sigma * sigma));
                sum += kernel[i][j];
            }
        }
        for (int i = 0; i < size; i++)
            for (int j = 0; j < size; j++)
                kernel[i][j] /= sum;

        // Apply
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                double val = 0;
                double wSum = 0;
                for (int kr = -radius; kr <= radius; kr++) {
                    for (int kc = -radius; kc <= radius; kc++) {
                        int rr = r + kr;
                        int cc = c + kc;
                        if (rr >= 0 && rr < rows && cc >= 0 && cc < cols
                                && !Double.isNaN(input[rr][cc])) {
                            double w = kernel[kr + radius][kc + radius];
                            val += input[rr][cc] * w;
                            wSum += w;
                        }
                    }
                }
                output[r][c] = wSum > 0 ? val / wSum : Double.NaN;
            }
        }
        return output;
    }
}
