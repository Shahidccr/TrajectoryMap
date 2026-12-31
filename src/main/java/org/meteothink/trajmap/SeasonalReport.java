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
 * Seasonal statistics of a trajectory set: where the air came from, or went to when the trajectories run forward (direction,
 * distance, countries on the way), how high it travelled, the main pathways per season (clustering), and - with
 * concentration data - which directions bring the highest concentrations. Also writes a plain-language
 * summary per season.
 */
public class SeasonalReport {

    // ------------------------------------------------------------------ season schemes

    public static final String[] SCHEMES = {
            "Bangladesh 3 seasons (Dry/cool winter Nov-Feb, Pre-monsoon/hot summer Mar-May, Wet/monsoon Jun-Oct)",
            "Bangladesh 4 seasons (Winter Dec-Feb, Pre-monsoon Mar-May, Monsoon Jun-Sep, Post-monsoon Oct-Nov)",
            "Meteorological seasons (DJF, MAM, JJA, SON)",
            "Monthly (12 months)",
            "Dry / wet only (Dry Nov-Apr, Wet May-Oct)",
            "Custom (choose the months of each season)..."};
    public static final int CUSTOM = 5;
    public static final String[] MONTHS = {"Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"};

    /** Season names for a built-in scheme. */
    public static String[] seasonNames(int scheme) {
        switch (scheme) {
            case 0: return new String[]{"Dry season - cool winter (Nov-Feb)", "Pre-monsoon - hot summer (Mar-May)",
                    "Wet season - monsoon (Jun-Oct)"};
            case 4: return new String[]{"Dry season (Nov-Apr)", "Wet season (May-Oct)"};
            case 1: return new String[]{"Winter (Dec-Feb)", "Pre-monsoon (Mar-May)", "Monsoon (Jun-Sep)", "Post-monsoon (Oct-Nov)"};
            case 2: return new String[]{"DJF (winter)", "MAM (spring)", "JJA (summer)", "SON (autumn)"};
            default: return new String[]{"January", "February", "March", "April", "May", "June", "July", "August",
                    "September", "October", "November", "December"};
        }
    }

    /** Season index (0-based) of each month (index 0 = January) for a built-in scheme. */
    public static int[] monthMap(int scheme) {
        int[] m = new int[12];
        for (int month = 1; month <= 12; month++) {
            int v;
            switch (scheme) {
                case 0: v = month >= 11 || month <= 2 ? 0 : month <= 5 ? 1 : 2; break;
                case 4: v = month >= 11 || month <= 4 ? 0 : 1; break;
                case 1: v = month == 12 || month <= 2 ? 0 : month <= 5 ? 1 : month <= 9 ? 2 : 3; break;
                case 2: v = month == 12 || month <= 2 ? 0 : month <= 5 ? 1 : month <= 8 ? 2 : 3; break;
                default: v = month - 1;
            }
            m[month - 1] = v;
        }
        return m;
    }

    /** "Nov-Apr" style label of the months in season s (handles wrap over the new year). */
    public static String monthRange(int[] map, int s) {
        StringBuilder b = new StringBuilder();
        // start at a month whose previous month is in another season, so Nov-Apr reads in order
        int start = 0;
        for (int m = 0; m < 12; m++) if (map[m] == s && map[(m + 11) % 12] != s) { start = m; break; }
        List<int[]> runs = new ArrayList<>();
        int m = start, seen = 0;
        while (seen < 12) {
            if (map[m] == s) {
                int a = m, len = 0;
                while (map[m] == s && seen < 12) { m = (m + 1) % 12; seen++; len++; }
                runs.add(new int[]{a, (a + len - 1) % 12});
            } else { m = (m + 1) % 12; seen++; }
        }
        for (int[] r : runs) {
            if (b.length() > 0) b.append(", ");
            b.append(MONTHS[r[0]]);
            if (r[1] != r[0]) b.append('-').append(MONTHS[r[1]]);
        }
        return b.toString();
    }

    // ------------------------------------------------------------------ geography helpers

    public static final String[] SECTORS = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};
    public static final String[] DIST_CLASSES = {"< 500 km", "500-1500 km", "> 1500 km"};

    /** True for a trajectory that runs forward in time from the receptor; one that ended at once counts as the file says. */
    static boolean isForward(TdumpParser.TdumpData d, TdumpParser.Trajectory t) {
        double age = t.points.isEmpty() ? 0 : t.points.get(t.points.size() - 1).age;
        return age != 0 ? age > 0 : d.direction != null && d.direction.toUpperCase(Locale.ROOT).startsWith("F");
    }

    /** Calls at with points at most 20 km apart on the way from a to b (b included). */
    private static void walk(double latA, double lonA, double latB, double lonB, java.util.function.BiConsumer<Double, Double> at) {
        int n = Math.max(1, (int) Math.ceil(haversineKm(latA, lonA, latB, lonB) / 20));
        double dLon = TdumpParser.wrapLon(lonB - lonA);
        for (int j = 1; j <= n; j++) at.accept(latA + (latB - latA) * j / n, lonA + dLon * j / n);
    }

    /** Countries a trajectory passes over, without the country of the receptor. */
    private static Set<String> countriesPassed(TdumpParser.Trajectory t) {
        Set<String> set = new HashSet<>();
        for (int i = 1; i < t.points.size(); i++) {
            TdumpParser.TrajectoryPoint a = t.points.get(i - 1), b = t.points.get(i);
            walk(a.lat, a.lon, b.lat, b.lon, (la, lo) -> set.add(AdminRegions.country(la, lo)));
        }
        set.remove(null);
        set.remove(AdminRegions.country(t.points.get(0).lat, t.points.get(0).lon));
        return set;
    }

    private static String place(double lat, double lon) {
        String c = AdminRegions.country(lat, lon);
        return c != null ? withArticle(c) : "the " + AdminRegions.sea(lat, lon);
    }

    /** Countries and seas along a line of n points, in the order they are reached from its first point (back: from its last point). */
    private static List<String> places(double[] lat, double[] lon, int n, boolean back) {
        Set<String> set = new LinkedHashSet<>();
        int from = back ? n - 1 : 0, step = back ? -1 : 1;
        set.add(place(lat[from], lon[from]));
        for (int i = 1; i < n; i++) {
            int a = from + step * (i - 1), b = a + step;
            walk(lat[a], lon[a], lat[b], lon[b], (la, lo) -> set.add(place(la, lo)));
        }
        return new ArrayList<>(set);
    }

    private static String withArticle(String country) {
        return country.matches("United .*|.* (Republic|Islands)|DR Congo|Netherlands|Philippines|Maldives|Bahamas|Gambia|Comoros|Seychelles") ? "the " + country : country;
    }

    static double haversineKm(double lat1, double lon1, double lat2, double lon2) {
        double p1 = Math.toRadians(lat1), p2 = Math.toRadians(lat2), dp = p2 - p1, dl = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dp / 2) * Math.sin(dp / 2) + Math.cos(p1) * Math.cos(p2) * Math.sin(dl / 2) * Math.sin(dl / 2);
        return 6371.0 * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    /** Initial bearing (degrees, 0 = N) from point 1 to point 2. */
    static double bearing(double lat1, double lon1, double lat2, double lon2) {
        double p1 = Math.toRadians(lat1), p2 = Math.toRadians(lat2), dl = Math.toRadians(lon2 - lon1);
        double y = Math.sin(dl) * Math.cos(p2), x = Math.cos(p1) * Math.sin(p2) - Math.sin(p1) * Math.cos(p2) * Math.cos(dl);
        return (Math.toDegrees(Math.atan2(y, x)) + 360) % 360;
    }

    static int sector(double brg) { return (int) Math.round(brg / 45.0) % 8; }

    // ------------------------------------------------------------------ results

    public static class Season {
        public String name;
        public final List<Integer> idx = new ArrayList<>();      // trajectory indices
        public String firstDate = "", lastDate = "";
        public final Set<Integer> years = new TreeSet<>();
        public int days;
        public double hours;                                      // typical trajectory length (h)
        public final double[] sectorPct = new double[8];
        public final double[][] sectorDistPct = new double[8][3];  // [sector][distance class]
        public final double[] distClassPct = new double[3];
        public final Map<String, Double> countryPct = new HashMap<>();      // share of the trajectories that pass over a country
        public double seaPct;                                                // share of the hourly positions over the sea
        public double meanOriginKm, medianOriginKm, meanPathKm, meanSpeed;   // km, km/h
        public double meanHeight, pctBelow1000, meanOriginHeight, meanArrivalHeight, meanMaxHeight;
        public final Map<String, Double> diagnostics = new LinkedHashMap<>();
        // concentration
        public int nConc;
        public double concMean = Double.NaN, concMedian = Double.NaN, concP75 = Double.NaN;
        public final double[] sectorConc = new double[8];
        public final int[] sectorConcN = new int[8];
        public final double[] highSectorPct = new double[8];
        public final Map<String, Double> highCountryPct = new HashMap<>();
        // pathways
        public TrajectoryCluster.Result clusters;
        public final List<ClusterPath> paths = new ArrayList<>();
        public final List<String> clusterText = new ArrayList<>();
        // density: % of trajectories passing each grid cell
        public double[][] density;
        public String summary = "";
    }

    /** Plain-language path of one cluster (like "North, Northwest, very short distance ..."). */
    public static class ClusterPath {
        public int cluster;                 // 0-based
        public int n;
        public double pct, pathKm, originKm, meanHeight;
        public String directions = "", description = "", origin = "", over = "";
    }

    static final String[] SECTOR_WORDS = {"north", "northeast", "east", "southeast", "south", "southwest", "west", "northwest"};

    public final int[] monthToSeason;
    public final List<Season> seasons = new ArrayList<>();
    public Season all;
    public final double gridMinLon, gridMaxLat, cell;
    public final int nCols, nRows;
    public final String concName;
    public final boolean hasConc;
    /** The trajectories run forward: directions and countries tell where the air goes, not where it comes from. */
    public final boolean forward;
    public String overall = "";

    /** names: season names; monthToSeason[0..11]: season of Jan..Dec (-1 = leave the month out). */
    public SeasonalReport(TdumpParser.TdumpData data, double[] conc, String concName, String[] names, int[] monthToSeason,
                          int k, double cell, java.util.function.Consumer<String> progress) {
        this.monthToSeason = monthToSeason.clone();
        this.concName = concName == null ? "concentration" : concName;
        boolean hc = false;
        if (conc != null) for (double v : conc) if (!Double.isNaN(v)) { hc = true; break; }
        this.hasConc = hc;
        List<TdumpParser.Trajectory> trajs = data.trajectories;

        // common density grid over all trajectories
        double a = 1e9, b = -1e9, c = 1e9, d = -1e9;
        forward = !trajs.isEmpty() && isForward(data, trajs.get(0));
        List<Set<String>> passed = trajs.parallelStream().map(SeasonalReport::countriesPassed).collect(java.util.stream.Collectors.toList());
        for (TdumpParser.Trajectory t : trajs)
            for (TdumpParser.TrajectoryPoint p : t.points) {
                a = Math.min(a, p.lon); b = Math.max(b, p.lon); c = Math.min(c, p.lat); d = Math.max(d, p.lat);
            }
        this.cell = cell;
        gridMinLon = Math.floor(a / cell) * cell;
        gridMaxLat = Math.ceil(d / cell) * cell;
        nCols = Math.max(1, (int) Math.ceil((b - gridMinLon) / cell) + 1);
        nRows = Math.max(1, (int) Math.ceil((gridMaxLat - c) / cell) + 1);

        for (String n : names) { Season s = new Season(); s.name = n; seasons.add(s); }
        all = new Season();
        all.name = "All seasons";
        for (int i = 0; i < trajs.size(); i++) {
            TdumpParser.Trajectory t = trajs.get(i);
            int m = t.startMonth;
            int si = m >= 1 && m <= 12 ? monthToSeason[m - 1] : -1;
            if (si < 0 || si >= seasons.size()) continue;
            seasons.get(si).idx.add(i);
            all.idx.add(i);
        }
        List<Season> todo = new ArrayList<>(seasons);
        todo.add(all);
        for (Season s : todo) {
            if (progress != null) progress.accept("Analysing " + s.name + " (" + s.idx.size() + " trajectories)...");
            compute(s, trajs, passed, conc, k);
        }
        for (Season s : seasons) s.summary = describe(s);
        all.summary = describe(all);
        overall = compare();
    }

    private static String date(TdumpParser.Trajectory t) {
        return String.format(Locale.ROOT, "%04d-%02d-%02d", TdumpParser.fullYear(t.startYear), t.startMonth, t.startDay);
    }

    private void compute(Season s, List<TdumpParser.Trajectory> trajs, List<Set<String>> passed, double[] conc, int k) {
        int n = s.idx.size();
        if (n == 0) return;
        String first = null, last = null;
        Set<String> dayset = new HashSet<>();
        double sumOrig = 0, sumPath = 0, sumSpeed = 0, sumH = 0, sumOH = 0, sumAH = 0, sumMax = 0, hours = 0;
        long nPts = 0, nLow = 0, nSea = 0, nWay = 0;
        double[] origKm = new double[n];
        int[] sec = new int[n];
        Map<String, double[]> diag = new LinkedHashMap<>();    // name -> {sum, count}
        double[][] dens = new double[nRows][nCols];
        int j = 0;
        for (int ii : s.idx) {
            TdumpParser.Trajectory t = trajs.get(ii);
            String dt = date(t);
            if (first == null || dt.compareTo(first) < 0) first = dt;
            if (last == null || dt.compareTo(last) > 0) last = dt;
            dayset.add(dt);
            s.years.add(TdumpParser.fullYear(t.startYear));
            List<TdumpParser.TrajectoryPoint> pts = t.points;
            TdumpParser.TrajectoryPoint p0 = pts.get(0), pe = pts.get(pts.size() - 1);
            double dKm = haversineKm(p0.lat, p0.lon, pe.lat, pe.lon);
            origKm[j] = dKm;
            sec[j] = sector(bearing(p0.lat, p0.lon, pe.lat, pe.lon));
            for (String c : passed.get(ii)) s.countryPct.merge(c, 100.0 / n, Double::sum);
            int dc = dKm < 500 ? 0 : dKm <= 1500 ? 1 : 2;
            s.sectorPct[sec[j]]++;
            s.sectorDistPct[sec[j]][dc]++;
            s.distClassPct[dc]++;
            double path = 0, mx = 0;
            Set<Long> cells = new HashSet<>();
            for (int q = 0; q < pts.size(); q++) {
                TdumpParser.TrajectoryPoint p = pts.get(q);
                if (q > 0) path += haversineKm(pts.get(q - 1).lat, pts.get(q - 1).lon, p.lat, p.lon);
                mx = Math.max(mx, p.alt);
                sumH += p.alt; nPts++;
                if (p.alt < 1000) nLow++;
                if (q > 0) { nWay++; if (AdminRegions.country(p.lat, p.lon) == null) nSea++; }
                for (Map.Entry<String, Double> e : p.diagnostics.entrySet()) {
                    double[] acc = diag.computeIfAbsent(e.getKey(), x -> new double[2]);
                    if (e.getValue() != null && !e.getValue().isNaN() && e.getValue() > -900) { acc[0] += e.getValue(); acc[1]++; }
                }
                int col = (int) Math.floor((p.lon - gridMinLon) / cell), row = (int) Math.floor((gridMaxLat - p.lat) / cell);
                if (row >= 0 && row < nRows && col >= 0 && col < nCols) cells.add((long) row * nCols + col);
            }
            for (long cc : cells) dens[(int) (cc / nCols)][(int) (cc % nCols)]++;
            double dur = Math.abs(pe.age);
            hours = Math.max(hours, dur);
            sumOrig += dKm; sumPath += path; sumSpeed += dur > 0 ? path / dur : 0;
            sumOH += pe.alt; sumAH += p0.alt; sumMax += mx;
            j++;
        }
        s.firstDate = first; s.lastDate = last; s.days = dayset.size(); s.hours = hours;
        for (int q = 0; q < 8; q++) {
            for (int dc = 0; dc < 3; dc++) s.sectorDistPct[q][dc] *= 100.0 / n;
            s.sectorPct[q] *= 100.0 / n;
        }
        for (int dc = 0; dc < 3; dc++) s.distClassPct[dc] *= 100.0 / n;
        s.seaPct = nWay > 0 ? 100.0 * nSea / nWay : 0;
        double[] sorted = origKm.clone();
        Arrays.sort(sorted);
        s.meanOriginKm = sumOrig / n;
        s.medianOriginKm = StudyEngine.quantile(sorted, 0.5);
        s.meanPathKm = sumPath / n;
        s.meanSpeed = sumSpeed / n;
        s.meanHeight = sumH / nPts;
        s.pctBelow1000 = 100.0 * nLow / nPts;
        s.meanOriginHeight = sumOH / n;
        s.meanArrivalHeight = sumAH / n;
        s.meanMaxHeight = sumMax / n;
        for (Map.Entry<String, double[]> e : diag.entrySet())
            if (e.getValue()[1] > 0) s.diagnostics.put(e.getKey(), e.getValue()[0] / e.getValue()[1]);
        for (double[] row : dens) for (int q = 0; q < row.length; q++) row[q] *= 100.0 / n;
        s.density = dens;

        // concentration by direction
        if (hasConc) {
            List<Double> vals = new ArrayList<>();
            for (int q = 0; q < n; q++) {
                int ii = s.idx.get(q);
                double v = ii < conc.length ? conc[ii] : Double.NaN;
                if (Double.isNaN(v)) continue;
                vals.add(v);
                s.sectorConc[sec[q]] += v;
                s.sectorConcN[sec[q]]++;
            }
            s.nConc = vals.size();
            if (!vals.isEmpty()) {
                Collections.sort(vals);
                double sum = 0;
                for (double v : vals) sum += v;
                s.concMean = sum / vals.size();
                s.concMedian = StudyEngine.quantile(vals.stream().mapToDouble(Double::doubleValue).toArray(), 0.5);
                s.concP75 = vals.get((int) Math.min(vals.size() - 1, Math.floor(0.75 * vals.size())));
                int nHigh = 0;
                for (int q = 0; q < n; q++) {
                    int ii = s.idx.get(q);
                    double v = ii < conc.length ? conc[ii] : Double.NaN;
                    if (Double.isNaN(v) || v < s.concP75) continue;
                    s.highSectorPct[sec[q]]++;
                    for (String c : passed.get(ii)) s.highCountryPct.merge(c, 1.0, Double::sum);
                    nHigh++;
                }
                for (int q = 0; q < 8; q++) {
                    s.sectorConc[q] = s.sectorConcN[q] > 0 ? s.sectorConc[q] / s.sectorConcN[q] : Double.NaN;
                    s.highSectorPct[q] *= nHigh > 0 ? 100.0 / nHigh : 0;
                }
                final double each = 100.0 / Math.max(1, nHigh);
                s.highCountryPct.replaceAll((c, v) -> v * each);
            }
        }

        // main pathways
        if (k > 0 && n >= Math.max(10, 3 * k)) {
            List<TdumpParser.Trajectory> sub = new ArrayList<>();
            for (int ii : s.idx) sub.add(trajs.get(ii));
            try {
                s.clusters = TrajectoryCluster.run(sub, k, TrajectoryCluster.Distance.EUCLIDEAN, 42);
                describePaths(s);
            } catch (Exception ex) {
                s.clusters = null;
            }
        }
    }

    /** Months of a season in time order ("Nov-24", ...) with the % of each month's trajectories in each cluster. */
    public static class MonthClusters {
        public final List<String> months = new ArrayList<>();
        public final List<int[]> counts = new ArrayList<>();      // [cluster]
        public final List<Integer> totals = new ArrayList<>();
        public double pct(int m, int k) { return totals.get(m) == 0 ? 0 : 100.0 * counts.get(m)[k] / totals.get(m); }
    }

    public MonthClusters monthClusters(Season s, List<TdumpParser.Trajectory> trajs) {
        MonthClusters mc = new MonthClusters();
        if (s.clusters == null) return mc;
        TreeMap<Integer, int[]> byMonth = new TreeMap<>();
        for (int q = 0; q < s.idx.size(); q++) {
            int c = q < s.clusters.assign.length ? s.clusters.assign[q] : -1;
            TdumpParser.Trajectory t = trajs.get(s.idx.get(q));
            int key = TdumpParser.fullYear(t.startYear) * 12 + (t.startMonth - 1);
            int[] cnt = byMonth.computeIfAbsent(key, x -> new int[s.clusters.k + 1]);
            if (c >= 0) cnt[c]++;
            cnt[s.clusters.k]++;   // all trajectories of the month
        }
        for (Map.Entry<Integer, int[]> e : byMonth.entrySet()) {
            int y = e.getKey() / 12, m = e.getKey() % 12;
            mc.months.add(MONTHS[m] + "-" + String.format(Locale.ROOT, "%02d", y % 100));
            mc.counts.add(Arrays.copyOf(e.getValue(), s.clusters.k));
            mc.totals.add(e.getValue()[s.clusters.k]);
        }
        return mc;
    }

    /** Path description of every cluster of a season: directions, countries and seas on the way, length. */
    private void describePaths(Season s) {
        TrajectoryCluster.Result r = s.clusters;
        int tot = 0;
        for (int c : r.count) tot += c;
        List<ClusterPath> list = new ArrayList<>();
        for (int k = 0; k < r.k; k++) {
            ClusterPath cp = new ClusterPath();
            cp.cluster = k;
            cp.n = r.count[k];
            cp.pct = 100.0 * r.count[k] / Math.max(1, tot);
            int e = r.nPoints - 1;
            double lat0 = r.meanLat[k][0], lon0 = r.meanLon[k][0];
            double len = 0, h = 0;
            for (int j = 1; j <= e; j++) {
                len += haversineKm(r.meanLat[k][j - 1], r.meanLon[k][j - 1], r.meanLat[k][j], r.meanLon[k][j]);
                h += r.meanAlt[k][j];
            }
            cp.pathKm = len;
            cp.originKm = haversineKm(lat0, lon0, r.meanLat[k][e], r.meanLon[k][e]);
            cp.meanHeight = h / Math.max(1, e);
            // directions seen from the receptor: of the far end, and of the first third of the way (how the air arrives or leaves)
            int far = sector(bearing(lat0, lon0, r.meanLat[k][e], r.meanLon[k][e])), third = Math.max(1, e / 3);
            int near = haversineKm(lat0, lon0, r.meanLat[k][third], r.meanLon[k][third]) < 60 ? far
                    : sector(bearing(lat0, lon0, r.meanLat[k][third], r.meanLon[k][third]));
            cp.directions = cp.originKm < 60 ? "Local (around the receptor)"
                    : forward ? (near == far ? "To the " + SECTOR_WORDS[far] : "Leaving to the " + SECTOR_WORDS[near] + ", then to the " + SECTOR_WORDS[far])
                    : "From the " + SECTOR_WORDS[far] + (near == far ? "" : ", arriving from the " + SECTOR_WORDS[near]);
            String home = place(lat0, lon0);
            List<String> way = places(r.meanLat[k], r.meanLon[k], r.nPoints, !forward);
            way.remove(home);
            if (!way.isEmpty()) cp.origin = way.get(forward ? way.size() - 1 : 0);
            cp.over = String.join(", ", way);
            cp.description = cp.directions + (way.isEmpty() ? ", within " + home
                    : forward ? ", from " + home + " over " + joinAnd(way) : ", over " + joinAnd(way) + " to " + home);
            list.add(cp);
        }
        // lengths relative to the other clusters of the season
        double minL = 1e18, maxL = -1;
        for (ClusterPath cp : list) { minL = Math.min(minL, cp.pathKm); maxL = Math.max(maxL, cp.pathKm); }
        for (ClusterPath cp : list) {
            // length
            String lenWord = cp.pathKm == maxL && list.size() > 1 ? "longest traveled path"
                    : cp.pathKm == minL && list.size() > 1 ? "shortest traveled path"
                    : cp.pathKm < 600 ? "comparatively short traveled path"
                    : cp.pathKm <= 1500 ? "medium traveled path" : "comparatively long traveled path";
            cp.description += String.format(Locale.ROOT, ", %s (about %,.0f km)", lenWord, cp.pathKm);
        }
        s.paths.addAll(list);
        list.sort((x, y) -> Double.compare(y.pct, x.pct));
        for (ClusterPath cp : list)
            s.clusterText.add(String.format(Locale.ROOT, "CL-%d (%.0f%%): %s", cp.cluster + 1, cp.pct, cp.description));
    }

    static String joinAnd(List<String> a) {
        if (a.size() <= 1) return a.isEmpty() ? "" : a.get(0);
        return String.join(", ", a.subList(0, a.size() - 1)) + " and " + a.get(a.size() - 1);
    }

    static int maxIdx(double[] v) {
        int b = 0;
        for (int i = 1; i < v.length; i++) if (v[i] > v[b]) b = i;
        return b;
    }

    /** Top entries of a percentage array, e.g. "W (41%), NW (28%)". */
    static String top(double[] pct, String[] names, int max, double minPct) {
        Integer[] o = new Integer[pct.length];
        for (int i = 0; i < o.length; i++) o[i] = i;
        Arrays.sort(o, (x, y) -> Double.compare(pct[y], pct[x]));
        StringBuilder b = new StringBuilder();
        int n = 0;
        for (int i : o) {
            if (n >= max || pct[i] < minPct) break;
            if (b.length() > 0) b.append(", ");
            b.append(names[i]).append(String.format(Locale.ROOT, " (%.0f%%)", pct[i]));
            n++;
        }
        return b.toString();
    }

    /** Countries with at least minPct, highest first: "India (97% of the trajectories), Nepal (43%) and China (12%)". */
    static String countries(Map<String, Double> pct, double minPct, String unit) {
        List<String> l = new ArrayList<>();
        for (String c : ranked(pct))
            if (pct.get(c) >= minPct)
                l.add(withArticle(c) + String.format(Locale.ROOT, " (%.0f%%%s)", pct.get(c), l.isEmpty() ? unit : ""));
        return joinAnd(l);
    }

    /** Country names, highest share first. */
    static List<String> ranked(Map<String, Double> pct) {
        List<String> l = new ArrayList<>(new TreeSet<>(pct.keySet()));
        l.sort((x, y) -> Double.compare(Math.rint(pct.get(y) * 1e6), Math.rint(pct.get(x) * 1e6)));
        return l;
    }

    String fmtConc(double v) { return Double.isNaN(v) ? "-" : String.format(Locale.ROOT, v >= 100 ? "%.0f" : "%.1f", v); }

    private String describe(Season s) {
        int n = s.idx.size();
        if (n == 0) return s.name + ": no trajectories.";
        StringBuilder t = new StringBuilder();
        t.append(String.format(Locale.ROOT, "%s: %,d %s trajectories on %d days (%s to %s, %s).", s.name, n, forward ? "forward" : "backward", s.days, s.firstDate,
                s.lastDate, s.years.size() == 1 ? "year " + s.years.iterator().next() : s.years.size() + " years"));
        t.append(forward ? " Air mainly went to the " : " Air mainly arrived from the ").append(top(s.sectorPct, SECTORS, 3, 8)).append('.');
        String over = countries(s.countryPct, 10, " of the trajectories");
        t.append(over.isEmpty() ? " No other country was passed by 10% or more of the trajectories" : " On the way it passed over " + over).append('.');
        if (s.seaPct >= 1) t.append(String.format(Locale.ROOT, " It was over the sea for %.0f%% of the time.", s.seaPct));
        String range = s.distClassPct[2] >= 50 ? "mostly long-range transport" : s.distClassPct[0] >= 50
                ? "mostly regional / local air (slow transport)" : "a mix of regional and long-range transport";
        t.append(String.format(Locale.ROOT, " This was %s: the air was on average %,.0f km away %.0f h " + (forward ? "after leaving " : "before arrival ")
                        + "(median %,.0f km; %.0f%% " + (forward ? "went farther than" : "from more than") + " 1,500 km), moving at about %.0f km/h.",
                range, s.meanOriginKm, s.hours, s.medianOriginKm, s.distClassPct[2], s.meanSpeed));
        String low = s.pctBelow1000 >= 70 ? "Air stayed close to the ground" : s.pctBelow1000 >= 40
                ? "Air travelled partly near the ground" : "Air mostly travelled above the boundary layer";
        t.append(String.format(Locale.ROOT, " %s: %.0f%% of hourly positions were below 1,000 m AGL (mean height %,.0f m; "
                        + (forward ? "%,.0f m at the end, %,.0f m at the start)." : "%,.0f m at the origin, %,.0f m on arrival)."),
                low, s.pctBelow1000, s.meanHeight, s.meanOriginHeight, s.meanArrivalHeight));
        Double rain = s.diagnostics.get("RAINFALL");
        if (rain != null) t.append(String.format(Locale.ROOT, " Mean rainfall along the paths: %.2f mm/h.", rain));
        if (!s.clusterText.isEmpty()) {
            t.append(" Main pathways (cluster mean paths): ");
            for (int i = 0; i < s.clusterText.size(); i++) t.append(i > 0 ? "; " : "").append(s.clusterText.get(i));
            t.append('.');
        }
        if (hasConc && s.nConc > 0) {
            int bs = -1;
            for (int q = 0; q < 8; q++)
                if (s.sectorConcN[q] >= Math.max(3, 0.05 * s.nConc) && (bs < 0 || s.sectorConc[q] > s.sectorConc[bs])) bs = q;
            t.append(String.format(Locale.ROOT, " %s: mean %s, median %s (%d trajectories with data).", concName,
                    fmtConc(s.concMean), fmtConc(s.concMedian), s.nConc));
            if (bs >= 0)
                t.append(String.format(Locale.ROOT, forward ? " The mean %s was highest when the air went to the %s (%s)." : " The highest mean %s came with air from the %s (%s).", concName,
                        SECTORS[bs], fmtConc(s.sectorConc[bs])));
            t.append(" On the most polluted quarter of ").append(forward ? "departures" : "arrivals").append(" (>= ").append(fmtConc(s.concP75))
                    .append(") the air ").append(forward ? "went to the " : "came from the ").append(top(s.highSectorPct, SECTORS, 2, 10));
            String high = countries(s.highCountryPct, 10, " of these trajectories");
            if (!high.isEmpty()) t.append(", over ").append(high);
            t.append('.');
        }
        return t.toString();
    }

    private String compare() {
        List<Season> ok = new ArrayList<>();
        for (Season s : seasons) if (!s.idx.isEmpty()) ok.add(s);
        if (ok.size() < 2) return "";
        Season marine = null, longest = null, shortest = null, lowest = null, dirty = null, clean = null;
        for (Season s : ok) {
            if (marine == null || s.seaPct > marine.seaPct) marine = s;
            if (longest == null || s.meanOriginKm > longest.meanOriginKm) longest = s;
            if (shortest == null || s.meanOriginKm < shortest.meanOriginKm) shortest = s;
            if (lowest == null || s.pctBelow1000 > lowest.pctBelow1000) lowest = s;
            if (hasConc && s.nConc > 0) {
                if (dirty == null || s.concMean > dirty.concMean) dirty = s;
                if (clean == null || s.concMean < clean.concMean) clean = s;
            }
        }
        StringBuilder t = new StringBuilder("Comparison: ");
        if (marine.seaPct >= 1)
            t.append(String.format(Locale.ROOT, "%s had the most air over the sea (%.0f%% of the time). ", marine.name, marine.seaPct));
        t.append(String.format(Locale.ROOT, "Transport reached farthest in %s (mean %,.0f km) and was slowest / most local in %s "
                + "(%,.0f km). Air stayed lowest in %s (%.0f%% of positions below 1,000 m).", longest.name,
                longest.meanOriginKm, shortest.name, shortest.meanOriginKm, lowest.name, lowest.pctBelow1000));
        if (dirty != null && clean != null && dirty != clean)
            t.append(String.format(Locale.ROOT, " %s was highest in %s (mean %s) and lowest in %s (mean %s).", concName,
                    dirty.name, fmtConc(dirty.concMean), clean.name, fmtConc(clean.concMean)));
        return t.toString();
    }
}
