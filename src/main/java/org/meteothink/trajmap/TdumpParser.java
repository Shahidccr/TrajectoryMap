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

import java.io.*;
import java.util.*;

/**
 * Parses HYSPLIT tdump (trajectory dump) files.
 * Format reference: NOAA HYSPLIT trajectory output.
 *
 * Header lines:
 *   Line 1: number of meteorological grids used
 *   Next N lines: grid info
 *   Next line: number of trajectories, direction, vertical motion
 *   Next M lines: start info per trajectory (year month day hour lat lon alt)
 *   Next line: number of diagnostic output variables + variable names
 *   Data lines: traj# grid# year month day hour min age lat lon alt [+ diag vars]
 */
public class TdumpParser {

    /**
     * Represents a single trajectory with multiple points
     */
    public static class Trajectory {
        public int id;
        public int startYear, startMonth, startDay, startHour;
        public double startLat, startLon, startAlt;
        public final List<TrajectoryPoint> points = new ArrayList<>();
        public String label = "";
        /** File the trajectory was read from, and its folder label (one map layer per folder). */
        public File source;
        /** Position (0-based) among the trajectories of that file. */
        public int fileIndex;
        public String group = "";
        /** Per-trajectory attribute values from a shapefile table (e.g. PM10, Cluster). */
        public final Map<String, Double> attributes = new LinkedHashMap<>();

        public double getMinLat() {
            double min = Double.MAX_VALUE;
            for (TrajectoryPoint p : points) min = Math.min(min, p.lat);
            return min;
        }
        public double getMaxLat() {
            double max = -Double.MAX_VALUE;
            for (TrajectoryPoint p : points) max = Math.max(max, p.lat);
            return max;
        }
        public double getMinLon() {
            double min = Double.MAX_VALUE;
            for (TrajectoryPoint p : points) min = Math.min(min, p.lon);
            return min;
        }
        public double getMaxLon() {
            double max = -Double.MAX_VALUE;
            for (TrajectoryPoint p : points) max = Math.max(max, p.lon);
            return max;
        }
    }

    /**
     * A single point along a trajectory
     */
    public static class TrajectoryPoint {
        public int trajId;
        public int year, month, day, hour, minute;
        public double age;   // hours from start (negative = backward)
        public double lat, lon, alt;
        public Map<String, Double> diagnostics = new LinkedHashMap<>();

        public String getDateString() {
            return String.format(Locale.ROOT, "%04d/%02d/%02d", year < 100 ? year + 2000 : year, month, day);
        }
    }

    /**
     * Result of parsing a tdump file
     */
    public static class TdumpData {
        public final List<Trajectory> trajectories = new ArrayList<>();
        public final List<String> diagnosticNames = new ArrayList<>();
        /** Numeric per-trajectory attribute fields available (shapefile input). */
        public final List<String> attributeNames = new ArrayList<>();
        /** Meteorological data names from the tdump header (e.g. GDAS1). */
        public final List<String> metModels = new ArrayList<>();
        public String direction = "FORWARD";
        /** Directions of all files read together, and the trajectories left out because another file holds the same ones. */
        public final Set<String> directions = new LinkedHashSet<>();
        public int copies;

        public double getMinLat() {
            double min = Double.MAX_VALUE;
            for (Trajectory t : trajectories) min = Math.min(min, t.getMinLat());
            return min;
        }
        public double getMaxLat() {
            double max = -Double.MAX_VALUE;
            for (Trajectory t : trajectories) max = Math.max(max, t.getMaxLat());
            return max;
        }
        public double getMinLon() {
            double min = Double.MAX_VALUE;
            for (Trajectory t : trajectories) min = Math.min(min, t.getMinLon());
            return min;
        }
        public double getMaxLon() {
            double max = -Double.MAX_VALUE;
            for (Trajectory t : trajectories) max = Math.max(max, t.getMaxLon());
            return max;
        }
    }

    /** HYSPLIT writes 2-digit years: 00-49 -> 2000s, 50-99 -> 1900s. */
    public static int fullYear(int y) {
        if (y <= 0 || y >= 100) return y;
        return y < 50 ? 2000 + y : 1900 + y;
    }

    /** Year of a dated line in a file: HYSPLIT writes the year 2000 as 0. */
    static int fileYear(int y, int month) { return y == 0 && month >= 1 ? 2000 : fullYear(y); }

    /** Time of a point in hours since 1970 (UTC), or NaN when the date is unknown. */
    public static double epochHours(int y, int mo, int d, int h, int mi) {
        if (y <= 0 || mo < 1 || mo > 12 || d < 1) return Double.NaN;
        try {
            return java.time.LocalDateTime.of(fullYear(y), mo, d, Math.max(0, h), Math.max(0, mi))
                    .toEpochSecond(java.time.ZoneOffset.UTC) / 3600.0;
        } catch (Exception e) {
            return Double.NaN;
        }
    }

    /**
     * Parse a HYSPLIT tdump file
     */
    public static TdumpData parse(String filePath) throws IOException {
        return parse(new File(filePath));
    }

    /**
     * Open any supported trajectory file:
     * HYSPLIT tdump, MeteoInfoMap/TrajStat TGS (.tgs, comma-separated),
     * CSV/TSV trajectory tables, and TrajStat trajectory shapefiles (.shp).
     */
    public static TdumpData parse(File file) throws IOException {
        TdumpData data = read(file);
        for (Trajectory t : data.trajectories) {
            // no jump in longitude where the path crosses the date line: it goes on past 180 (or -180)
            double shift = 0, before = Double.NaN;
            for (TrajectoryPoint p : t.points) {
                double d = p.lon - before;
                before = p.lon;
                if (d > 180) shift -= 360; else if (d < -180) shift += 360;
                if (shift != 0) p.lon += shift;
            }
        }
        return data;
    }

    /** Longitude in -180..180, for labels, place names and other programs. */
    static double wrapLon(double lon) {
        if (Math.abs(lon) > 3600) lon %= 360;       // a damaged number would keep the loops busy for ever
        while (lon > 180) lon -= 360;
        while (lon < -180) lon += 360;
        return lon;
    }

    /** Refuses a position that is not on the globe (a damaged file). */
    static void checkPosition(double lat, double lon) throws IOException {
        if (!(Math.abs(lat) <= 90 && Math.abs(lon) <= 360))
            throw new IOException("a position is outside the world: latitude " + lat + ", longitude " + lon + ". The file is damaged, or the columns are in another order");
    }

    /** Text from a file for labels and lists: Swing would show a name such as "<html><img ...>" as a web page. */
    static String plain(String s) { return s == null ? null : s.replaceAll("<(?=[A-Za-z/!])", "< "); }

    private static TdumpData read(File file) throws IOException {
        String n = file.getName().toLowerCase(Locale.ROOT);
        if (n.endsWith(".shp") || n.endsWith(".dbf") || n.endsWith(".shx")) return ShapefileTrajReader.read(file);
        if (looksLikeTable(file)) return parseTable(file);
        TdumpData data = new TdumpData();

        try (BufferedReader br = new BufferedReader(new FileReader(file))) {
            // Line 1: number of met grids
            String line = br.readLine();
            if (line == null) throw new IOException("Empty tdump file");
            int numGrids = Integer.parseInt(line.trim().split("\\s+")[0]);

            // Met grid info lines: first token is the meteorological model name (e.g. GDAS1, NGM)
            for (int i = 0; i < numGrids; i++) {
                String g = br.readLine();
                if (g == null) throw new IOException("Unexpected end of file");
                if (!g.trim().isEmpty()) {
                    String model = plain(g.trim().split("\\s+")[0]);
                    if (!data.metModels.contains(model)) data.metModels.add(model);
                }
            }

            // Trajectory count line: numTrajs direction verticalMotion
            line = br.readLine();
            if (line == null) throw new IOException("Unexpected end of file");
            String[] parts = line.trim().split("\\s+");
            int numTrajs = Integer.parseInt(parts[0]);
            if (parts.length > 1) {
                data.direction = parts[1];
            }

            // Start info for each trajectory
            Map<Integer, Trajectory> trajMap = new LinkedHashMap<>();
            for (int i = 0; i < numTrajs; i++) {
                line = br.readLine();
                if (line == null) throw new IOException("Unexpected end of file");
                parts = line.trim().split("\\s+");
                Trajectory t = new Trajectory();
                t.fileIndex = i;
                t.startMonth = Integer.parseInt(parts[1]);
                t.startYear = fileYear(Integer.parseInt(parts[0]), t.startMonth);
                t.startDay = Integer.parseInt(parts[2]);
                t.startHour = Integer.parseInt(parts[3]);
                t.startLat = Double.parseDouble(parts[4]);
                t.startLon = Double.parseDouble(parts[5]);
                t.startAlt = Double.parseDouble(parts[6]);
                checkPosition(t.startLat, t.startLon);
                trajMap.put(i + 1, t);
            }

            // Diagnostic variable names line
            line = br.readLine();
            if (line == null) throw new IOException("Unexpected end of file");
            parts = line.trim().split("\\s+");
            int numDiag = Integer.parseInt(parts[0]);
            for (int i = 1; i <= numDiag && i < parts.length; i++) {
                data.diagnosticNames.add(plain(parts[i]));
            }

            // Data lines
            while ((line = br.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty()) continue;
                parts = line.split("\\s+");
                if (parts.length < 12) continue;

                try {
                    TrajectoryPoint pt = new TrajectoryPoint();
                    pt.trajId = Integer.parseInt(parts[0]);
                    // parts[1] = grid number
                    pt.month = Integer.parseInt(parts[3]);
                    pt.year = fileYear(Integer.parseInt(parts[2]), pt.month);
                    pt.day = Integer.parseInt(parts[4]);
                    pt.hour = Integer.parseInt(parts[5]);
                    pt.minute = Integer.parseInt(parts[6]);
                    // parts[7] = forecast hour
                    pt.age = Double.parseDouble(parts[8]);
                    pt.lat = Double.parseDouble(parts[9]);
                    pt.lon = Double.parseDouble(parts[10]);
                    pt.alt = Double.parseDouble(parts[11]);
                    checkPosition(pt.lat, pt.lon);

                    // Diagnostic variables
                    for (int i = 0; i < numDiag && (12 + i) < parts.length; i++) {
                        if (i < data.diagnosticNames.size()) {
                            pt.diagnostics.put(data.diagnosticNames.get(i),
                                    Double.parseDouble(parts[12 + i]));
                        }
                    }

                    Trajectory traj = trajMap.get(pt.trajId);
                    if (traj != null) {
                        traj.points.add(pt);
                    }
                } catch (NumberFormatException e) {
                    // Skip malformed lines
                }
            }
            // a run that failed at once leaves a start line without positions
            for (Trajectory t : trajMap.values()) {
                if (t.points.isEmpty()) continue;
                t.id = data.trajectories.size() + 1;
                for (TrajectoryPoint p : t.points) p.trajId = t.id;
                t.label = String.format(Locale.ROOT, "%d: %04d/%02d/%02d %02dh  %.0f m", t.id, t.startYear,
                        t.startMonth, t.startDay, t.startHour, t.startAlt);
                data.trajectories.add(t);
            }
            if (data.trajectories.isEmpty()) throw new IOException("The file has no trajectory positions (the HYSPLIT run may have failed).");
        } catch (NumberFormatException | ArrayIndexOutOfBoundsException e) {
            throw new IOException("This is not a HYSPLIT tdump file (" + file.getName() + ").", e);
        }

        return data;
    }

    // ================================================================
    // Table (CSV / TSV) trajectory files
    // ================================================================

    /** True when the first non-empty line is a header row (contains letters in its first field). */
    static boolean looksLikeTable(File file) throws IOException {
        try (BufferedReader br = new BufferedReader(new InputStreamReader(new FileInputStream(file), "UTF-8"))) {
            String line;
            while ((line = br.readLine()) != null) {
                line = line.replace("\uFEFF", "").trim();
                if (line.isEmpty()) continue;
                String first = line.split("[,;\\t ]+")[0].replace("\"", "");
                return first.matches(".*[A-Za-z_].*");
            }
        }
        return false;
    }

    private static int col(Map<String, Integer> idx, String... names) {
        for (String n : names) {
            Integer i = idx.get(n);
            if (i != null) return i;
        }
        return -1;
    }

    /**
     * Parse a trajectory table with a header row. Recognised columns (case-insensitive):
     * latitude/lat, longitude/lon, height/alt, pressure/press, age_hour/hour_along/hour.inc/age,
     * start_year/start_month/start_day/start_hour, year/month/day/hour,
     * date/date2/traj_dt/traj_dt_i/run_datetime, traj/traj_id/trajectory/receptor.
     * Rows are grouped into trajectories by trajectory id, else start time (+ receptor),
     * else a new trajectory begins whenever age returns to 0.
     */
    public static TdumpData parseTable(File file) throws IOException {
        TdumpData data = new TdumpData();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(new FileInputStream(file), "UTF-8"))) {
            String header = null;
            while ((header = br.readLine()) != null) {
                header = header.replace("\uFEFF", "").trim();
                if (!header.isEmpty()) break;
            }
            if (header == null) throw new IOException("Empty file");
            String delim = header.contains(",") ? "," : header.contains("\t") ? "\t"
                    : header.contains(";") ? ";" : "\\s+";
            String[] names = header.split(delim, -1);
            Map<String, Integer> idx = new LinkedHashMap<>();
            for (int i = 0; i < names.length; i++) {
                String n = plain(names[i].replace("\"", "")).trim().toLowerCase(Locale.ROOT).replace('.', '_').replace(' ', '_');
                idx.putIfAbsent(n, i);
            }

            int cLat = col(idx, "latitude", "lat", "y");
            int cLon = col(idx, "longitude", "lon", "long", "lng", "x");
            if (cLat < 0 || cLon < 0) {
                throw new IOException("Trajectory table needs latitude and longitude columns.\n"
                        + "Columns found: " + String.join(", ", idx.keySet()));
            }
            int cHgt = col(idx, "height", "height_m", "height_agl", "agl", "alt", "altitude");
            int cAge = col(idx, "age_hour", "age_hours", "hour_along", "hour_inc", "age", "traj_age", "age_h");
            int cId = col(idx, "traj", "traj_id", "trajectory", "trajectory_id", "tid", "trajid");
            int cRec = col(idx, "receptor", "station", "site");
            int cSY = col(idx, "start_year", "syear", "start_yr"), cSM = col(idx, "start_month", "smonth"),
                cSD = col(idx, "start_day", "sday"), cSH = col(idx, "start_hour", "shour");
            int cSDate = col(idx, "date", "traj_dt_i", "run_datetime", "start_date", "start_time");
            int cY = col(idx, "year", "yr"), cM = col(idx, "month", "mo"), cD = col(idx, "day", "dy"),
                cH = col(idx, "hour", "hr");
            int cDate = col(idx, "date2", "traj_dt", "datetime", "time");

            // remaining numeric columns become diagnostics (pressure first, as in tdump)
            Set<Integer> used = new HashSet<>(Arrays.asList(cLat, cLon, cHgt, cAge, cId, cRec, cSY, cSM, cSD, cSH,
                    cSDate, cY, cM, cD, cH, cDate));
            List<Integer> diagCols = new ArrayList<>();
            int cPres = col(idx, "pressure", "press", "pres");
            if (cPres >= 0) { diagCols.add(cPres); data.diagnosticNames.add("PRESSURE"); used.add(cPres); }
            for (Map.Entry<String, Integer> e : idx.entrySet()) {
                if (used.contains(e.getValue()) || e.getKey().endsWith("_i")) continue;
                diagCols.add(e.getValue());
                data.diagnosticNames.add(e.getKey().toUpperCase(Locale.ROOT));
                used.add(e.getValue());
            }

            Map<String, Trajectory> byKey = new HashMap<>();   // latest trajectory per key
            List<Trajectory> all = new ArrayList<>();
            Trajectory current = null;
            String line;
            int lineNo = 1, bad = 0;
            boolean anyNegativeAge = false;
            while ((line = br.readLine()) != null) {
                lineNo++;
                if (line.trim().isEmpty()) continue;
                String[] f = line.split(delim, -1);
                for (int i = 0; i < f.length; i++) f[i] = f[i].replace("\"", "").trim();
                double lat = num(f, cLat), lon = num(f, cLon);
                if (Double.isNaN(lat) || Double.isNaN(lon) || Math.abs(lat) > 90 || Math.abs(lon) > 360) { bad++; continue; }

                TrajectoryPoint pt = new TrajectoryPoint();
                pt.lat = lat;
                pt.lon = lon > 180 ? lon - 360 : lon;
                pt.alt = num(f, cHgt);
                pt.age = num(f, cAge);
                if (pt.age < 0) anyNegativeAge = true;
                int[] t = timeOf(f, cY, cM, cD, cH, cDate);
                if (t != null) { pt.year = t[0]; pt.month = t[1]; pt.day = t[2]; pt.hour = t[3]; }
                for (int k = 0; k < diagCols.size(); k++) {
                    double v = num(f, diagCols.get(k));
                    if (!Double.isNaN(v)) pt.diagnostics.put(data.diagnosticNames.get(k), v);
                }

                int[] st = null;
                if (cSY >= 0 && cSM >= 0 && cSD >= 0) {
                    st = new int[]{(int) num(f, cSY), (int) num(f, cSM), (int) num(f, cSD),
                            cSH >= 0 ? (int) num(f, cSH) : 0};
                } else if (cSDate >= 0) {
                    st = parseDateTime(get(f, cSDate));
                }
                String key = null;
                if (cId >= 0) key = "id:" + get(f, cId) + (st != null ? "|" + Arrays.toString(st) : "");
                else if (st != null) key = Arrays.toString(st) + (cRec >= 0 ? "|" + get(f, cRec) : "");

                Trajectory traj;
                if (key != null) {
                    traj = byKey.get(key);
                    // same start time seen again at age 0 (e.g. several start heights): new trajectory
                    if (traj == null || (cId < 0 && pt.age == 0 && !traj.points.isEmpty())) {
                        traj = newTraj(st);
                        byKey.put(key, traj);
                        all.add(traj);
                    }
                } else {
                    if (current == null || (pt.age == 0 && !current.points.isEmpty())) {
                        current = newTraj(t);
                        all.add(current);
                    }
                    traj = current;
                }
                traj.points.add(pt);
            }

            int id = 1;
            for (Trajectory traj : all) {
                if (traj.points.isEmpty()) continue;
                // order from the receptor outward (age 0, -1, -2 ...)
                if (cAge >= 0) traj.points.sort(Comparator.comparingDouble(p -> Math.abs(p.age)));
                TrajectoryPoint s0 = traj.points.get(0);
                traj.id = id;
                traj.startLat = s0.lat;
                traj.startLon = s0.lon;
                traj.startAlt = Double.isNaN(s0.alt) ? 0 : s0.alt;
                if (traj.startYear == 0) {
                    traj.startYear = s0.year; traj.startMonth = s0.month;
                    traj.startDay = s0.day; traj.startHour = s0.hour;
                }
                traj.startYear = fileYear(traj.startYear, traj.startMonth);
                for (TrajectoryPoint p : traj.points) p.year = fileYear(p.year, p.month);
                for (TrajectoryPoint p : traj.points) {
                    p.trajId = id;
                    if (Double.isNaN(p.alt)) p.alt = 0;
                }
                traj.label = String.format(Locale.ROOT, "%d: %04d/%02d/%02d %02dh", id, traj.startYear, traj.startMonth,
                        traj.startDay, traj.startHour);
                data.trajectories.add(traj);
                id++;
            }
            if (data.trajectories.isEmpty()) {
                throw new IOException("No valid trajectory rows found (" + bad + " rows skipped).");
            }
            data.direction = anyNegativeAge ? "BACKWARD" : "FORWARD";
        }
        return data;
    }

    private static Trajectory newTraj(int[] start) {
        Trajectory t = new Trajectory();
        if (start != null) {
            t.startYear = start[0]; t.startMonth = start[1]; t.startDay = start[2]; t.startHour = start[3];
        }
        return t;
    }

    private static String get(String[] f, int c) {
        return (c >= 0 && c < f.length) ? f[c] : "";
    }

    private static double num(String[] f, int c) {
        if (c < 0 || c >= f.length) return Double.NaN;
        String v = f[c];
        if (v.isEmpty() || v.equalsIgnoreCase("NA") || v.equalsIgnoreCase("NaN")) return Double.NaN;
        try { return Double.parseDouble(v); } catch (NumberFormatException e) { return Double.NaN; }
    }

    private static int[] timeOf(String[] f, int cY, int cM, int cD, int cH, int cDate) {
        if (cY >= 0 && cM >= 0 && cD >= 0) {
            double y = num(f, cY), m = num(f, cM), d = num(f, cD), h = cH >= 0 ? num(f, cH) : 0;
            if (!Double.isNaN(y) && !Double.isNaN(m) && !Double.isNaN(d))
                return new int[]{(int) y, (int) m, (int) d, Double.isNaN(h) ? 0 : (int) h};
        }
        if (cDate >= 0) return parseDateTime(get(f, cDate));
        return null;
    }

    /** Parses "2025-01-03 06:00:00", "2025/01/03 06", "2025-01-03T06:00Z" -> {y,m,d,h}. */
    static int[] parseDateTime(String s) {
        if (s == null) return null;
        String[] p = s.trim().split("[^0-9]+");
        List<Integer> v = new ArrayList<>();
        for (String x : p) if (!x.isEmpty()) { try { v.add(Integer.parseInt(x)); } catch (NumberFormatException e) { return null; } }
        if (v.size() < 3) return null;
        return new int[]{v.get(0), v.get(1), v.get(2), v.size() > 3 ? v.get(3) : 0};
    }

    /**
     * Parse multiple tdump files and merge trajectories
     */
    public static TdumpData parseMultiple(List<File> files) throws IOException { return parseMultiple(files, null); }

    /** errors: receives the files that cannot be read, with the reason; null = the first such file ends the reading. */
    public static TdumpData parseMultiple(List<File> files, Map<File, String> errors) throws IOException {
        TdumpData merged = new TdumpData();
        Map<UUID, File> seen = new HashMap<>();

        for (File file : files) {
            TdumpData single;
            try { single = parse(file); }
            catch (IOException | RuntimeException e) {
                if (errors == null) throw e;
                errors.put(file, e instanceof IOException ? e.getMessage() : "not a trajectory file");
                continue;
            }
            merged.directions.add(single.direction);
            for (Trajectory t : single.trajectories) t.source = file;
            if (merged.diagnosticNames.isEmpty()) {
                merged.diagnosticNames.addAll(single.diagnosticNames);
                merged.direction = single.direction;
            }
            for (String a : single.attributeNames) if (!merged.attributeNames.contains(a)) merged.attributeNames.add(a);
            for (String a : single.metModels) if (!merged.metModels.contains(a)) merged.metModels.add(a);
            for (Trajectory t : single.trajectories) {
                // a second copy of a file (tdump (1), a backup folder) must not count its trajectories twice
                if (seen.computeIfAbsent(content(t), k -> file) != file) { merged.copies++; continue; }
                t.id = merged.trajectories.size() + 1;
                for (TrajectoryPoint pt : t.points) {
                    pt.trajId = t.id;
                }
                t.label = t.id + ": " + t.label.substring(t.label.indexOf(":") + 2);
                merged.trajectories.add(t);
            }
        }
        if (merged.trajectories.isEmpty() && errors != null && !errors.isEmpty()) throw new IOException(errors.values().iterator().next());

        return merged;
    }

    /** Start and all positions of a trajectory: equal for two copies of one run. */
    private static UUID content(Trajectory t) {
        java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(8 * (5 + 4 * t.points.size()));
        b.putDouble(t.startYear).putDouble(t.startMonth).putDouble(t.startDay).putDouble(t.startHour).putDouble(t.startAlt);
        for (TrajectoryPoint p : t.points) b.putDouble(p.age).putDouble(p.lat).putDouble(p.lon).putDouble(p.alt);
        return UUID.nameUUIDFromBytes(b.array());
    }
}
