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
 * Reads a receptor concentration file and pairs it with trajectories.
 * <ul>
 *   <li>With a date column (TrajStat style: {@code Date,PM10} with 20040301, or 2004030106,
 *       2004-03-01, 2004-03-01 06:00): values are matched to trajectories by start date
 *       (and hour, when the file has hours), after the start time (UTC) is moved to the time of the file.
 *       Several trajectories on one day share the daily value.</li>
 *   <li>Without dates: values are paired with trajectories in file order.</li>
 * </ul>
 */
public class ConcentrationData {

    public final List<String> valueColumns = new ArrayList<>();
    final List<double[]> rowValues = new ArrayList<>();
    private final List<Long> rowKeys = new ArrayList<>();   // null when no date column
    public boolean hasDates = false;
    public boolean hourly = false;
    /** A date such as 01/02/2024 when nothing in the file tells whether the day or the month comes first, else null. */
    public String unclearDate;
    /** Rows left out because their first column is no date, and the first such text. */
    public int skipped;
    public String firstSkipped;

    public static ConcentrationData read(File f) throws IOException { return read(f, null); }

    /** monthFirst: order of dates such as 01/02/2024; null = the file decides, else day/month. */
    public static ConcentrationData read(File f, Boolean monthFirst) throws IOException {
        List<String[]> rows = new ArrayList<>();
        char sep = 0;            // blank = columns separated by blanks
        String[] header = null;
        for (String line : StudyEngine.readText(f).split("\\r?\\n|\\r")) {
            line = line.trim();
            if (line.isEmpty()) continue;
            if (sep == 0) sep = line.contains(",") ? ',' : line.contains("\t") ? '\t' : line.contains(";") ? ';' : ' ';
            String[] p = sep == ' ' ? line.replace("\"", "").split("\\s+") : StudyEngine.splitCsv(line, sep);
            for (int i = 0; i < p.length; i++) p[i] = p[i].trim();
            if (header == null && rows.isEmpty() && !isNumberOrDate(p[0])) { header = p; continue; }
            rows.add(p);
        }
        List<String> firstCol = new ArrayList<>();
        for (String[] r : rows) firstCol.add(r[0]);
        String unclear = unclearDate(firstCol);
        boolean mf = unclear != null && monthFirst != null ? monthFirst : monthFirst(firstCol);
        for (String[] r : rows) r[0] = isoDate(r[0], mf);
        if (rows.isEmpty()) throw new IOException("No data rows in " + f.getName());

        ConcentrationData c = new ConcentrationData();
        c.unclearDate = unclear;
        int nCols = rows.get(0).length;
        // first column is a date if most entries parse as a date; other rows (such as "Total") are left out and counted
        int dateHits = 0, total = 0;
        for (String[] r : rows) {
            if (r[0].isEmpty()) continue;
            total++;
            if (dateKey(r[0]) != null) dateHits++;
        }
        c.hasDates = nCols >= 2 && dateHits > 0 && 2 * dateHits > total;
        if (nCols >= 2 && !c.hasDates && (dateHits > 0 || !isNumberOrDate(rows.get(0)[0]) && rows.get(0)[0].matches(".*\\d.*[-/. ].*\\d.*")))
            throw new IOException("The dates in the first column cannot be read (first: " + rows.get(0)[0] + ").\nUse the form 2024-01-31 or 2024-01-31 06:00.");
        int first = c.hasDates ? 1 : 0;
        for (int k = first; k < nCols; k++) {
            String name = header != null && k < header.length && !header[k].isEmpty() ? TdumpParser.plain(header[k]) : "Column " + (k + 1);
            c.valueColumns.add(c.valueColumns.contains(name) ? name + " (column " + (k + 1) + ")" : name);
        }
        for (String[] r : rows) {
            if (c.hasDates && dateKey(r[0]) == null) {
                if (c.skipped++ == 0) c.firstSkipped = r[0];
                continue;
            }
            double[] v = new double[nCols - first];
            for (int k = first; k < nCols; k++) v[k - first] = parse(k < r.length ? r[k] : "", sep);
            c.rowValues.add(v);
            if (c.hasDates) {
                long[] dk = dateKey(r[0]);
                c.rowKeys.add(dk[0]);
                if (dk[1] == 1) c.hourly = true;
            } else {
                c.rowKeys.add(null);
            }
        }
        if (c.hourly) {   // normalise: rows without an hour mean hour 0
            for (int i = 0; i < c.rowKeys.size(); i++) {
                Long k = c.rowKeys.get(i);
                if (k != null && k < 100000000L) c.rowKeys.set(i, k * 100);
            }
        }
        return c;
    }

    /** Result of pairing: concentrations aligned with the trajectory list (NaN = no value). */
    public static class Match {
        public double[] values;
        public int matched;
        public String mode;
    }

    /** Hours to add to UTC for the local day at a longitude: the nautical time zone. */
    public static double utcOffset(double lon) { return Math.rint(TdumpParser.wrapLon(lon) / 15) + 0.0; }

    /** The days and hours of the file are UTC + this many hours. */
    public double utcOffset;
    /** Values below zero count as missing. */
    public boolean noNegatives;
    /** The value column in use. */
    public int column;

    /** Values below zero in a column (often a code for missing, such as -99): their number and the first one. */
    public double[] negatives(int column) {
        double[] r = {0, 0};
        for (double[] v : rowValues) if (v[column] < 0 && r[0]++ == 0) r[1] = v[column];
        return r;
    }

    /** Start of a trajectory in the time of a file that is UTC + utcOffset hours, or null if the date is unknown. */
    static java.time.LocalDateTime local(TdumpParser.Trajectory t, double utcOffset) {
        double h = TdumpParser.epochHours(TdumpParser.fileYear(t.startYear, t.startMonth), t.startMonth, t.startDay, t.startHour, 0);
        return Double.isNaN(h) ? null : java.time.LocalDateTime.ofEpochSecond(Math.round((h + utcOffset) * 3600), 0, java.time.ZoneOffset.UTC);
    }

    public Match pair(List<TdumpParser.Trajectory> trajs) {
        Match m = new Match();
        m.values = new double[trajs.size()];
        Arrays.fill(m.values, Double.NaN);
        if (hasDates) {
            Map<Long, double[]> sum = new HashMap<>();   // average duplicates
            for (int i = 0; i < rowKeys.size(); i++) {
                Long k = rowKeys.get(i);
                double v = rowValues.get(i)[column];
                if (k == null || Double.isNaN(v) || noNegatives && v < 0) continue;
                double[] a = sum.computeIfAbsent(k, x -> new double[2]);
                a[0] += v; a[1]++;
            }
            for (int t = 0; t < trajs.size(); t++) {
                TdumpParser.Trajectory tr = trajs.get(t);
                int y = tr.startYear < 100 ? tr.startYear + 2000 : tr.startYear;
                java.time.LocalDateTime at = local(tr, utcOffset);
                if (at == null) continue;
                long day = at.getYear() * 10000L + at.getMonthValue() * 100L + at.getDayOfMonth();
                double[] a = sum.get(hourly ? day * 100 + at.getHour() : day);
                if (a != null) { m.values[t] = a[0] / a[1]; m.matched++; }
            }
            m.mode = hourly ? "matched by date and hour" : "matched by date";
        } else {
            for (int t = 0; t < trajs.size() && t < rowValues.size(); t++) {
                m.values[t] = noNegatives && rowValues.get(t)[column] < 0 ? Double.NaN : rowValues.get(t)[column];
                if (!Double.isNaN(m.values[t])) m.matched++;
            }
            m.mode = "paired by order";
        }
        return m;
    }

    // ------------------------------------------------------------------ helpers

    private static double parse(String s, char sep) {
        double v = StudyEngine.number(s, sep);
        return v <= -999 || Double.isInfinite(v) ? Double.NaN : v;
    }

    private static final java.util.regex.Pattern SLASH = java.util.regex.Pattern.compile("(\\d{1,2})[-/.](\\d{1,2})[-/.](\\d{4})(.*)");

    /** True when dates such as 01/31/2024 put the month first: some second number is above 12 and no first number is. */
    static boolean monthFirst(Iterable<String> dates) {
        boolean second = false;
        for (String s : dates) {
            java.util.regex.Matcher m = SLASH.matcher(s == null ? "" : s.trim());
            if (!m.matches()) continue;
            if (Integer.parseInt(m.group(1)) > 12) return false;
            if (Integer.parseInt(m.group(2)) > 12) second = true;
        }
        return second;
    }

    /** A date such as 01/02/2024 when no date of the list shows the order of day and month (and the two differ), else null. */
    static String unclearDate(Iterable<String> dates) {
        String first = null;
        for (String s : dates) {
            java.util.regex.Matcher m = SLASH.matcher(s == null ? "" : s.trim());
            if (!m.matches()) continue;
            int a = Integer.parseInt(m.group(1)), b = Integer.parseInt(m.group(2));
            if (a > 12 || b > 12) return null;
            if (first == null && a != b) first = s.trim();
        }
        return first;
    }

    /** 31/01/2024 (or 01/31/2024) as 2024-01-31; other text is returned as it is. */
    static String isoDate(String s, boolean monthFirst) {
        java.util.regex.Matcher m = SLASH.matcher(s == null ? "" : s.trim());
        if (!m.matches()) return s;
        return m.group(3) + "-" + m.group(monthFirst ? 1 : 2) + "-" + m.group(monthFirst ? 2 : 1) + m.group(4);
    }

    private static boolean isNumberOrDate(String s) {
        s = isoDate(s, false);
        if (dateKey(s) != null) return true;
        try { Double.parseDouble(s); return true; } catch (NumberFormatException e) { return false; }
    }

    /**
     * Returns {key, hasHour} where key is yyyymmdd (no hour) or yyyymmddhh, or null if not a date.
     * Accepts 20040301, 2004030106, 200403010600, 2004-03-01, 2004/03/01 06:00, 2004-03-01T06:00:00.
     */
    static long[] dateKey(String s) {
        if (s == null) return null;
        s = s.trim();
        int y, mo, d, h = -1;
        if (s.matches("\\d{8}") || s.matches("\\d{10}") || s.matches("\\d{12}") || s.matches("\\d{14}")) {
            y = Integer.parseInt(s.substring(0, 4));
            mo = Integer.parseInt(s.substring(4, 6));
            d = Integer.parseInt(s.substring(6, 8));
            if (s.length() >= 10) h = Integer.parseInt(s.substring(8, 10));
        } else if (s.matches("\\d{4}[-/.]\\d{1,2}[-/.]\\d{1,2}([ T]\\d{1,2}(:\\d{2}){0,2}Z?)?")) {
            String[] p = s.split("[^0-9]+");
            y = Integer.parseInt(p[0]); mo = Integer.parseInt(p[1]); d = Integer.parseInt(p[2]);
            if (p.length > 3) h = Integer.parseInt(p[3]);
        } else {
            return null;
        }
        if (y < 1900 || y > 2100 || mo < 1 || mo > 12 || d < 1 || d > java.time.YearMonth.of(y, mo).lengthOfMonth() || h > 23) return null;
        long day = y * 10000L + mo * 100L + d;
        return h >= 0 ? new long[]{day * 100 + h, 1} : new long[]{day, 0};
    }
}
