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
import java.io.File;

/**
 * Trajectory cluster analysis (as in TrajStat):
 * k-means on whole trajectories with either Euclidean distance (lon/lat, degrees)
 * or the angle distance, which compares the
 * direction of each point as seen from the receptor.
 * Several random k-means++ starts are made and the lowest total spatial variance kept.
 */
public class TrajectoryCluster {

    public enum Distance { EUCLIDEAN("Euclidean"), ANGLE("Angle"), WARD("Ward"), HYSPLIT("HYSPLIT method"), HYSPLIT_EXE("HYSPLIT cluster.exe");
        public final String label; Distance(String l) { label = l; } }

    public static class Result {
        public int k;
        public Distance distance;
        public int nPoints;                 // points per trajectory used
        public int[] assign;                // cluster (0..k-1) per trajectory, -1 = not clustered
        public double[][] meanLon, meanLat, meanAlt;   // [cluster][point]
        public int[] count;
        public double tsv;                  // total spatial variance of this solution
        public int excluded;                // trajectories too short to cluster
    }

    /** Points per trajectory used: the most common trajectory length. */
    public static int commonLength(List<TdumpParser.Trajectory> trajs) {
        Map<Integer, Integer> freq = new HashMap<>();
        int best = 0, bestN = -1;
        for (TdumpParser.Trajectory t : trajs) {
            int n = t.points.size();
            int f = freq.merge(n, 1, Integer::sum);
            if (f > bestN || (f == bestN && n > best)) { best = n; bestN = f; }
        }
        return best;
    }

    /** Keep the cluster IDs of a full-period solution but count and average only the trajectories in keep (paper method). */
    public static Result restrict(Result full, boolean[] keep, List<TdumpParser.Trajectory> trajs) {
        Result r = new Result();
        r.k = full.k; r.distance = full.distance; r.nPoints = full.nPoints; r.tsv = full.tsv; r.excluded = full.excluded;
        r.assign = new int[full.assign.length];
        r.count = new int[full.k];
        r.meanLon = new double[full.k][]; r.meanLat = new double[full.k][]; r.meanAlt = new double[full.k][];
        double[][] sx = new double[full.k][full.nPoints], sy = new double[full.k][full.nPoints], sz = new double[full.k][full.nPoints];
        for (int i = 0; i < full.assign.length; i++) {
            int c = keep[i] ? full.assign[i] : -1;
            r.assign[i] = c;
            if (c < 0) continue;
            r.count[c]++;
            List<TdumpParser.TrajectoryPoint> pts = trajs.get(i).points;
            for (int j = 0; j < full.nPoints && j < pts.size(); j++) {
                sx[c][j] += pts.get(j).lon; sy[c][j] += pts.get(j).lat; sz[c][j] += pts.get(j).alt;
            }
        }
        for (int c = 0; c < full.k; c++) {
            if (r.count[c] == 0) { r.meanLon[c] = full.meanLon[c].clone(); r.meanLat[c] = full.meanLat[c].clone(); r.meanAlt[c] = full.meanAlt[c].clone(); continue; }
            r.meanLon[c] = new double[full.nPoints]; r.meanLat[c] = new double[full.nPoints]; r.meanAlt[c] = new double[full.nPoints];
            for (int j = 0; j < full.nPoints; j++) {
                r.meanLon[c][j] = sx[c][j] / r.count[c]; r.meanLat[c][j] = sy[c][j] / r.count[c]; r.meanAlt[c][j] = sz[c][j] / r.count[c];
            }
        }
        return r;
    }

    /** A result computed on a subset, spread back over all n loaded trajectories (index[i] = position of subset item i). */
    public static Result expand(Result sub, int[] index, int n) {
        Result r = new Result();
        r.k = sub.k; r.distance = sub.distance; r.nPoints = sub.nPoints; r.tsv = sub.tsv; r.excluded = sub.excluded;
        r.meanLon = sub.meanLon; r.meanLat = sub.meanLat; r.meanAlt = sub.meanAlt; r.count = sub.count;
        r.assign = new int[n];
        Arrays.fill(r.assign, -1);
        for (int i = 0; i < index.length; i++) r.assign[index[i]] = sub.assign[i];
        return r;
    }


    /** The paper's method: Ward clustering of hourly positions 1..H, longitude scaled by cos(receptor latitude);
     *  clusters numbered by the first trajectory in time order that belongs to them. */
    static Result wardRun(List<TdumpParser.Trajectory> trajs, int k) {
        int n = commonLength(trajs);
        List<Integer> use = new ArrayList<>();
        for (int i = 0; i < trajs.size(); i++) if (trajs.get(i).points.size() >= n && n >= 2) use.add(i);
        if (use.size() < k) throw new IllegalArgumentException("Only " + use.size() + " trajectories have " + n + " points; need at least " + k + ".");
        use.sort(Comparator.comparingLong(i -> startKey(trajs.get(i))));
        int H = n - 1, m = use.size();
        StudyEngine.Settings set = new StudyEngine.Settings();
        TdumpParser.TrajectoryPoint p0 = trajs.get(use.get(0)).points.get(0);
        set.lat0 = p0.lat; set.lon0 = p0.lon;
        StudyEngine.Tracks t = new StudyEngine.Tracks();
        t.direction = "trajectories"; t.nHours = H;
        t.start = new java.time.LocalDateTime[m];
        t.lat = new float[m][n]; t.lon = new float[m][n]; t.hgt = new float[m][n];
        for (int u = 0; u < m; u++) {
            List<TdumpParser.TrajectoryPoint> pts = trajs.get(use.get(u)).points;
            t.start[u] = java.time.LocalDateTime.of(2000, 1, 1, 0, 0);
            for (int a = 0; a < n; a++) { t.lat[u][a] = (float) pts.get(a).lat; t.lon[u][a] = (float) pts.get(a).lon; t.hgt[u][a] = (float) pts.get(a).alt; }
        }
        int[] lab = new StudyEngine(set).ward(t, k, null);
        Result r = new Result();
        r.k = k; r.distance = Distance.WARD; r.nPoints = n; r.excluded = trajs.size() - m;
        r.assign = new int[trajs.size()];
        Arrays.fill(r.assign, -1);
        r.count = new int[k];
        double[][] sx = new double[k][n], sy = new double[k][n], sz = new double[k][n];
        for (int u = 0; u < m; u++) {
            int c = lab[u] - 1;
            r.assign[use.get(u)] = c;
            r.count[c]++;
            for (int a = 0; a < n; a++) { sx[c][a] += t.lon[u][a]; sy[c][a] += t.lat[u][a]; sz[c][a] += t.hgt[u][a]; }
        }
        r.meanLon = new double[k][n]; r.meanLat = new double[k][n]; r.meanAlt = new double[k][n];
        for (int c = 0; c < k; c++) for (int a = 0; a < n; a++) {
            int cnt = Math.max(1, r.count[c]);
            r.meanLon[c][a] = sx[c][a] / cnt; r.meanLat[c][a] = sy[c][a] / cnt; r.meanAlt[c][a] = sz[c][a] / cnt;
        }
        double cs = Math.cos(Math.toRadians(set.lat0)), tsv = 0;
        for (int u = 0; u < m; u++) {
            int c = lab[u] - 1;
            for (int a = 1; a < n; a++) {
                double dy = t.lat[u][a] - r.meanLat[c][a], dx = (t.lon[u][a] - r.meanLon[c][a]) * cs;
                tsv += dx * dx + dy * dy;
            }
        }
        r.tsv = tsv;
        return r;
    }

    /** HYSPLIT's own cluster.exe + cluslist.exe; cluster numbers are HYSPLIT's. */
    static Result hysplitRun(List<TdumpParser.Trajectory> trajs, int k) {
        int n = commonLength(trajs);
        List<HysplitCluster.Item> items = new ArrayList<>();
        for (TdumpParser.Trajectory t : trajs) {
            if (t.source == null) throw new IllegalArgumentException("HYSPLIT clustering needs trajectories read from tdump files.");
            items.add(new HysplitCluster.Item(t.source, t.fileIndex, startKey(t)));
        }
        int[] c;
        try { c = HysplitCluster.run(items, k, n - 1, HYSPLIT_LOG); }
        catch (Exception ex) { throw new IllegalArgumentException(ex.getMessage(), ex); }
        Result r = new Result();
        r.k = k; r.distance = Distance.HYSPLIT_EXE; r.nPoints = n;
        r.assign = new int[trajs.size()];
        r.count = new int[k];
        double[][] sx = new double[k][n], sy = new double[k][n], sz = new double[k][n];
        for (int i = 0; i < trajs.size(); i++) {
            int cc = c[i] - 1;
            r.assign[i] = cc >= 0 && cc < k ? cc : -1;
            if (r.assign[i] < 0) { r.excluded++; continue; }
            r.count[cc]++;
            List<TdumpParser.TrajectoryPoint> p = trajs.get(i).points;
            for (int a = 0; a < n && a < p.size(); a++) { sx[cc][a] += p.get(a).lon; sy[cc][a] += p.get(a).lat; sz[cc][a] += p.get(a).alt; }
        }
        r.meanLon = new double[k][n]; r.meanLat = new double[k][n]; r.meanAlt = new double[k][n];
        for (int q = 0; q < k; q++) for (int a = 0; a < n; a++) {
            int cnt = Math.max(1, r.count[q]);
            r.meanLon[q][a] = sx[q][a] / cnt; r.meanLat[q][a] = sy[q][a] / cnt; r.meanAlt[q][a] = sz[q][a] / cnt;
        }
        double tsv = 0;
        for (int i = 0; i < trajs.size(); i++) {
            int q = r.assign[i];
            if (q < 0) continue;
            List<TdumpParser.TrajectoryPoint> p = trajs.get(i).points;
            for (int a = 1; a < n && a < p.size(); a++) {
                double dx = p.get(a).lon - r.meanLon[q][a], dy = p.get(a).lat - r.meanLat[q][a];
                tsv += dx * dx + dy * dy;
            }
        }
        r.tsv = tsv;
        return r;
    }

    /** Receives HYSPLIT's messages while it runs (set by the dialog). */
    public static java.util.function.Consumer<String> HYSPLIT_LOG;

    static List<TdumpParser.Trajectory> lastTrajs; static HysplitMethod.Result lastHm;

    /** HYSPLIT's clustering, computed in Java (identical result to cluster.exe); merge history cached for other k. */
    static Result hysplitMethod(List<TdumpParser.Trajectory> trajs, int k) {
        int n = commonLength(trajs);
        List<Integer> use = new ArrayList<>();
        for (int i = 0; i < trajs.size(); i++) if (trajs.get(i).points.size() >= n && n >= 2) use.add(i);
        if (use.size() < k) throw new IllegalArgumentException("Only " + use.size() + " trajectories have " + n + " points; need at least " + k + ".");
        use.sort(Comparator.comparingLong(i -> startKey(trajs.get(i))));
        int H = n - 1, m = use.size();
        HysplitMethod.Result hm;
        if (lastTrajs != null && lastTrajs.equals(trajs) && lastHm != null && lastHm.n == m) hm = lastHm;
        else {
            double[][] la = new double[m][H], lo = new double[m][H];
            for (int u = 0; u < m; u++) {
                List<TdumpParser.TrajectoryPoint> p = trajs.get(use.get(u)).points;
                for (int a = 1; a <= H; a++) { la[u][a - 1] = p.get(a).lat; lo[u][a - 1] = p.get(a).lon; }
            }
            hm = HysplitMethod.run(la, lo, HYSPLIT_LOG);
            lastTrajs = new ArrayList<>(trajs); lastHm = hm;
        }
        int[] lab = hm.labels(k);
        Result r = new Result();
        r.k = k; r.distance = Distance.HYSPLIT; r.nPoints = n; r.excluded = trajs.size() - m;
        r.assign = new int[trajs.size()];
        Arrays.fill(r.assign, -1);
        r.count = new int[k];
        double[][] sx = new double[k][n], sy = new double[k][n], sz = new double[k][n];
        for (int u = 0; u < m; u++) {
            int c = lab[u] - 1, i = use.get(u);
            r.assign[i] = c; r.count[c]++;
            List<TdumpParser.TrajectoryPoint> p = trajs.get(i).points;
            for (int a = 0; a < n; a++) { sx[c][a] += p.get(a).lon; sy[c][a] += p.get(a).lat; sz[c][a] += p.get(a).alt; }
        }
        r.meanLon = new double[k][n]; r.meanLat = new double[k][n]; r.meanAlt = new double[k][n];
        for (int c = 0; c < k; c++) for (int a = 0; a < n; a++) {
            int cnt = Math.max(1, r.count[c]);
            r.meanLon[c][a] = sx[c][a] / cnt; r.meanLat[c][a] = sy[c][a] / cnt; r.meanAlt[c][a] = sz[c][a] / cnt;
        }
        r.tsv = k <= m - 1 && m - 1 - k >= 0 && m - 1 - k < hm.tsv.length ? hm.tsv[m - 1 - k] : 0;
        return r;
    }

    static long startKey(TdumpParser.Trajectory t) {
        int y = t.startYear < 100 ? t.startYear + 2000 : t.startYear;
        return ((((long) y * 13 + t.startMonth) * 32 + t.startDay) * 25 + t.startHour);
    }


    public static Result run(List<TdumpParser.Trajectory> trajs, int k, Distance dist, long seed) {
        if (dist == Distance.WARD) return wardRun(trajs, k);
        if (dist == Distance.HYSPLIT_EXE) return hysplitRun(trajs, k);
        if (dist == Distance.HYSPLIT) return hysplitMethod(trajs, k);
        int n = commonLength(trajs);
        List<Integer> use = new ArrayList<>();
        for (int i = 0; i < trajs.size(); i++) if (trajs.get(i).points.size() >= n && n >= 2) use.add(i);
        if (use.size() < k) throw new IllegalArgumentException(
                "Only " + use.size() + " trajectories have " + n + " points; need at least " + k + ".");

        double[][] X = new double[use.size()][], Y = new double[use.size()][], Z = new double[use.size()][];
        for (int u = 0; u < use.size(); u++) {
            List<TdumpParser.TrajectoryPoint> p = trajs.get(use.get(u)).points;
            X[u] = new double[n]; Y[u] = new double[n]; Z[u] = new double[n];
            for (int j = 0; j < n; j++) { X[u][j] = p.get(j).lon; Y[u][j] = p.get(j).lat; Z[u][j] = p.get(j).alt; }
        }

        Random rnd = new Random(seed);
        int[] bestAssign = null; double bestCost = Double.MAX_VALUE;
        int restarts = 50;
        for (int rs = 0; rs < restarts; rs++) {
            int[] a = kmeans(X, Y, k, dist, rnd);
            double cost = cost(X, Y, a, k, dist);
            if (cost < bestCost) { bestCost = cost; bestAssign = a; }
        }

        Result r = new Result();
        r.k = k; r.distance = dist; r.nPoints = n; r.tsv = bestCost;
        r.excluded = trajs.size() - use.size();
        r.assign = new int[trajs.size()];
        Arrays.fill(r.assign, -1);
        for (int u = 0; u < use.size(); u++) r.assign[use.get(u)] = bestAssign[u];
        // relabel clusters by size (largest = cluster 1)
        int[] cnt = new int[k];
        for (int a : bestAssign) cnt[a]++;
        Integer[] order = new Integer[k];
        for (int i = 0; i < k; i++) order[i] = i;
        Arrays.sort(order, (p, q) -> cnt[q] - cnt[p]);
        int[] relabel = new int[k];
        for (int i = 0; i < k; i++) relabel[order[i]] = i;
        for (int i = 0; i < r.assign.length; i++) if (r.assign[i] >= 0) r.assign[i] = relabel[r.assign[i]];

        r.count = new int[k];
        r.meanLon = new double[k][n]; r.meanLat = new double[k][n]; r.meanAlt = new double[k][n];
        for (int u = 0; u < use.size(); u++) {
            int c = r.assign[use.get(u)];
            r.count[c]++;
            for (int j = 0; j < n; j++) { r.meanLon[c][j] += X[u][j]; r.meanLat[c][j] += Y[u][j]; r.meanAlt[c][j] += Z[u][j]; }
        }
        for (int c = 0; c < k; c++)
            for (int j = 0; j < n; j++) {
                r.meanLon[c][j] /= Math.max(1, r.count[c]);
                r.meanLat[c][j] /= Math.max(1, r.count[c]);
                r.meanAlt[c][j] /= Math.max(1, r.count[c]);
            }
        return r;
    }

    /** Total spatial variance for k = 1..maxK (to choose the number of clusters). */
    public static double[] tsvCurve(List<TdumpParser.Trajectory> trajs, int maxK, Distance dist, long seed) {
        double[] out = new double[maxK + 1];
        for (int k = 1; k <= maxK; k++) out[k] = run(trajs, k, dist, seed).tsv;
        return out;
    }

    // ------------------------------------------------------------------ k-means

    private static int[] kmeans(double[][] X, double[][] Y, int k, Distance dist, Random rnd) {
        int m = X.length, n = X[0].length;
        double[][] cx = new double[k][], cy = new double[k][];
        // k-means++ initialisation
        int first = rnd.nextInt(m);
        cx[0] = X[first].clone(); cy[0] = Y[first].clone();
        double[] d2 = new double[m];
        for (int c = 1; c < k; c++) {
            double sum = 0;
            for (int i = 0; i < m; i++) {
                double best = Double.MAX_VALUE;
                for (int q = 0; q < c; q++) best = Math.min(best, d(X[i], Y[i], cx[q], cy[q], dist));
                d2[i] = best * best; sum += d2[i];
            }
            double pick = rnd.nextDouble() * sum; int chosen = m - 1;
            for (int i = 0; i < m; i++) { pick -= d2[i]; if (pick <= 0) { chosen = i; break; } }
            cx[c] = X[chosen].clone(); cy[c] = Y[chosen].clone();
        }
        int[] a = new int[m];
        Arrays.fill(a, -1);
        for (int iter = 0; iter < 200; iter++) {
            boolean changed = false;
            for (int i = 0; i < m; i++) {
                int best = 0; double bd = Double.MAX_VALUE;
                for (int c = 0; c < k; c++) {
                    double dd = d(X[i], Y[i], cx[c], cy[c], dist);
                    if (dd < bd) { bd = dd; best = c; }
                }
                if (a[i] != best) { a[i] = best; changed = true; }
            }
            if (!changed) break;
            for (int c = 0; c < k; c++) {
                double[] sx = new double[n], sy = new double[n]; int cnt = 0;
                for (int i = 0; i < m; i++) if (a[i] == c) {
                    cnt++;
                    for (int j = 0; j < n; j++) { sx[j] += X[i][j]; sy[j] += Y[i][j]; }
                }
                if (cnt == 0) {            // empty cluster: restart it on the farthest trajectory
                    int far = 0; double fd = -1;
                    for (int i = 0; i < m; i++) {
                        double dd = d(X[i], Y[i], cx[a[i]], cy[a[i]], dist);
                        if (dd > fd) { fd = dd; far = i; }
                    }
                    cx[c] = X[far].clone(); cy[c] = Y[far].clone();
                    continue;
                }
                for (int j = 0; j < n; j++) { sx[j] /= cnt; sy[j] /= cnt; }
                cx[c] = sx; cy[c] = sy;
            }
        }
        return a;
    }

    private static double cost(double[][] X, double[][] Y, int[] a, int k, Distance dist) {
        int n = X[0].length;
        double[][] cx = new double[k][n], cy = new double[k][n];
        int[] cnt = new int[k];
        for (int i = 0; i < X.length; i++) {
            cnt[a[i]]++;
            for (int j = 0; j < n; j++) { cx[a[i]][j] += X[i][j]; cy[a[i]][j] += Y[i][j]; }
        }
        for (int c = 0; c < k; c++) for (int j = 0; j < n; j++) {
            cx[c][j] /= Math.max(1, cnt[c]); cy[c][j] /= Math.max(1, cnt[c]);
        }
        double s = 0;
        for (int i = 0; i < X.length; i++) {
            double dd = d(X[i], Y[i], cx[a[i]], cy[a[i]], dist);
            s += dd * dd;
        }
        return s;
    }

    /** Distance between two trajectories (same number of points). */
    static double d(double[] x1, double[] y1, double[] x2, double[] y2, Distance dist) {
        int n = x1.length;
        if (dist == Distance.EUCLIDEAN) {
            double s = 0;
            for (int j = 0; j < n; j++) {
                double dx = x1[j] - x2[j], dy = y1[j] - y2[j];
                s += dx * dx + dy * dy;
            }
            return Math.sqrt(s);
        }
        // Angle distance, receptor = first point
        double x0 = x1[0], y0 = y1[0], s = 0;
        int used = 0;
        for (int j = 1; j < n; j++) {
            double ax = x1[j] - x0, ay = y1[j] - y0, bx = x2[j] - x0, by = y2[j] - y0;
            double A = ax * ax + ay * ay, B = bx * bx + by * by;
            double C = (x2[j] - x1[j]) * (x2[j] - x1[j]) + (y2[j] - y1[j]) * (y2[j] - y1[j]);
            if (A <= 0 || B <= 0) continue;
            double v = 0.5 * (A + B - C) / Math.sqrt(A * B);
            s += Math.acos(Math.max(-1, Math.min(1, v)));
            used++;
        }
        return used > 0 ? s / used : 0;
    }
}
