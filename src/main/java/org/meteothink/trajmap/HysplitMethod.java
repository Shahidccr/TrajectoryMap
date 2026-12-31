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

import java.util.Arrays;
import java.util.function.Consumer;

/**
 * HYSPLIT's trajectory clustering (cluster.exe) reimplemented: every pass joins the two clusters whose union
 * raises the total spatial variance (TSV) the least. SPVAR of a cluster = sum over its trajectories and endpoints
 * of the squared great-circle distance to the cluster-mean endpoint (arithmetic mean of latitudes and longitudes).
 * Clusters are numbered by their earliest trajectory in input order, as cluslist.exe does.
 * Verified against cluster.exe on HYSPLIT's own example (all 60 passes, CLUSLIST and DELPCT identical).
 * Only the pairs involving the newly joined cluster are recomputed after each pass, so it runs in minutes.
 */
public final class HysplitMethod {
    private HysplitMethod() {}

    public static class Result {
        public int n;
        public int[][] merges;     // [pass][a, b] (cluster ids = smallest member index)
        public double[] tsv;       // TSV after each pass (radians^2)
        public int[] labels(int k) {
            int[] parent = new int[n];
            for (int i = 0; i < n; i++) parent[i] = i;
            for (int p = 0; p < n - k && p < merges.length; p++) {
                int a = find(parent, merges[p][0]), b = find(parent, merges[p][1]);
                parent[b] = a;
            }
            int[] lab = new int[n], id = new int[n];
            Arrays.fill(id, 0);
            int next = 0;
            for (int i = 0; i < n; i++) {
                int r = find(parent, i);
                if (id[r] == 0) id[r] = ++next;
                lab[i] = id[r];
            }
            return lab;
        }
        /** % change in TSV when going to `left` clusters (as in DELPCT). */
        public double delpct(int left) {
            int p = n - 1 - left;
            if (p < 1 || p >= tsv.length || tsv[p - 1] <= 0) return Double.NaN;
            return 100 * (tsv[p] - tsv[p - 1]) / tsv[p - 1];
        }
    }

    static int find(int[] p, int x) { while (p[x] != x) { p[x] = p[p[x]]; x = p[x]; } return x; }

    static double d2(double sa, double ca, double lo, double sm, double cm, double lom) {
        double c = sa * sm + ca * cm * Math.cos(lo - lom);
        if (c > 1) c = 1; else if (c < -1) c = -1;
        double d = Math.acos(c);
        return d * d;
    }

    /** lat, lon: [n][H] endpoint positions in degrees (ages 1..H at the chosen interval), in input order. */
    public static Result run(double[][] lat, double[][] lon, Consumer<String> progress) {
        int n = lat.length, H = n == 0 ? 0 : lat[0].length;
        StudyEngine.memoryCheck("Clustering with the HYSPLIT method", 8.0 * n * n + 40.0 * n * H, n);
        double[][] sa = new double[n][H], ca = new double[n][H], lo = new double[n][H];
        for (int i = 0; i < n; i++) for (int h = 0; h < H; h++) {
            double r = Math.toRadians(lat[i][h]);
            sa[i][h] = Math.sin(r); ca[i][h] = Math.cos(r); lo[i][h] = Math.toRadians(lon[i][h]);
        }
        double[][] sumLa = new double[n][], sumLo = new double[n][];
        for (int i = 0; i < n; i++) { sumLa[i] = lat[i].clone(); sumLo[i] = lon[i].clone(); }
        int[][] mem = new int[n][];
        for (int i = 0; i < n; i++) mem[i] = new int[]{i};
        double[] sv = new double[n];
        boolean[] alive = new boolean[n];
        Arrays.fill(alive, true);
        double[][] inc = new double[n][];
        for (int i = 0; i < n; i++) { inc[i] = new double[n]; Arrays.fill(inc[i], Double.POSITIVE_INFINITY); }
        double[] sm = new double[H], cm = new double[H], lm = new double[H];
        for (int i = 0; i < n - 1; i++) {
            for (int j = i + 1; j < n; j++) {
                double s = 0;
                for (int h = 0; h < H; h++) {
                    double mla = Math.toRadians((lat[i][h] + lat[j][h]) / 2), mlo = Math.toRadians((lon[i][h] + lon[j][h]) / 2);
                    double smh = Math.sin(mla), cmh = Math.cos(mla);
                    s += d2(sa[i][h], ca[i][h], lo[i][h], smh, cmh, mlo) + d2(sa[j][h], ca[j][h], lo[j][h], smh, cmh, mlo);
                }
                inc[i][j] = s;
            }
            if (progress != null && i % 250 == 0) progress.accept("HYSPLIT method: pair distances " + i + " / " + n);
        }
        // row minima (first minimum in row order)
        double[] rmin = new double[n];
        int[] rarg = new int[n];
        for (int i = 0; i < n; i++) rescan(inc, alive, i, rmin, rarg, n);
        Result R = new Result();
        R.n = n; R.merges = new int[Math.max(0, n - 1)][]; R.tsv = new double[Math.max(0, n - 1)];
        double total = 0;
        for (int p = 0; p < n - 1; p++) {
            int a = -1; double best = Double.POSITIVE_INFINITY;
            for (int i = 0; i < n; i++) if (alive[i] && rmin[i] < best) { best = rmin[i]; a = i; }
            int b = rarg[a];
            total += best;
            R.merges[p] = new int[]{a, b}; R.tsv[p] = total;
            int[] m = new int[mem[a].length + mem[b].length];
            System.arraycopy(mem[a], 0, m, 0, mem[a].length);
            System.arraycopy(mem[b], 0, m, mem[a].length, mem[b].length);
            mem[a] = m; mem[b] = null;
            for (int h = 0; h < H; h++) { sumLa[a][h] += sumLa[b][h]; sumLo[a][h] += sumLo[b][h]; }
            sv[a] = sv[a] + sv[b] + best;
            alive[b] = false;
            Arrays.fill(inc[b], Double.POSITIVE_INFINITY);
            for (int i = 0; i < n; i++) inc[i][b] = Double.POSITIVE_INFINITY;
            rmin[b] = Double.POSITIVE_INFINITY;
            // new increases between a and every other cluster
            for (int c = 0; c < n; c++) {
                if (!alive[c] || c == a) continue;
                double nn = mem[a].length + mem[c].length, s = 0;
                for (int h = 0; h < H; h++) {
                    double mla = Math.toRadians((sumLa[a][h] + sumLa[c][h]) / nn);
                    sm[h] = Math.sin(mla); cm[h] = Math.cos(mla); lm[h] = Math.toRadians((sumLo[a][h] + sumLo[c][h]) / nn);
                }
                for (int[] M : new int[][]{mem[a], mem[c]})
                    for (int t : M) for (int h = 0; h < H; h++) s += d2(sa[t][h], ca[t][h], lo[t][h], sm[h], cm[h], lm[h]);
                double v = s - sv[a] - sv[c];
                if (c < a) inc[c][a] = v; else inc[a][c] = v;
            }
            rescan(inc, alive, a, rmin, rarg, n);
            for (int c = 0; c < a; c++) if (alive[c]) {
                if (rarg[c] == a || rarg[c] == b) rescan(inc, alive, c, rmin, rarg, n);
                else {
                    double v = inc[c][a];
                    if (v < rmin[c] || (v == rmin[c] && a < rarg[c])) { rmin[c] = v; rarg[c] = a; }
                }
            }
            for (int c = a + 1; c < n; c++) if (alive[c] && rarg[c] == b) rescan(inc, alive, c, rmin, rarg, n);
            if (progress != null && p % 250 == 0) progress.accept("HYSPLIT method: pass " + (p + 1) + " / " + (n - 1));
        }
        return R;
    }

    static void rescan(double[][] inc, boolean[] alive, int i, double[] rmin, int[] rarg, int n) {
        double m = Double.POSITIVE_INFINITY; int arg = -1;
        double[] r = inc[i];
        for (int j = i + 1; j < n; j++) if (r[j] < m) { m = r[j]; arg = j; }
        rmin[i] = alive[i] ? m : Double.POSITIVE_INFINITY; rarg[i] = arg;
    }
}
