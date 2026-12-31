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
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.function.Consumer;

/**
 * "AQI and atmospheric transport" study: links a daily city AQI series to 72-h HYSPLIT
 * trajectories (backward and forward) and to HYSPLIT concentration (cdump) dispersion runs.
 * Java port of the study scripts (study.py, dispersion.py) of the original paper:
 * AQI statistics, local-date matching, Ward clusters, cell statistics (WPSCF / WCWT),
 * within-month regression with block bootstrap, and area-weighted dispersion shares.
 */
public class StudyEngine {

    // ------------------------------------------------------------------ settings

    public static class Settings {
        public double lat0 = 23.7960, lon0 = 90.4248;      // receptor / release point
        public int utcOffset = 6;                           // local day = UTC + offset
        public int seasonScheme = 0;                        // 0 = paper (DJF, MAM, JJAS, ON); 1 = Bangladesh 3 seasons;
                                                            // 2 = meteorological, Northern Hemisphere; 3 = meteorological, Southern Hemisphere;
                                                            // 4 = custom (customSeasons)
        public String customSeasons = "Winter: 12-2; Pre-monsoon: 3-5; Monsoon: 6-9; Post-monsoon: 10-11";
        public String city = "Dhaka";                       // receptor name used in figure and table text
        public String direction = "NW";                     // sector for the daily arrival share: NW NE SE SW N E S W, or AUTO
        public int clusters = 5;
        public int clusterMethod = 1;     // default Ward (paper). 0 HYSPLIT method (Java, same result as cluster.exe), 1 Ward, 2 run HYSPLIT's cluster.exe
        public double high = 150, veryHigh = 200;           // AQI thresholds
        public double cell = 0.5;                           // grid cell (deg) for PSCF / CWT
        public int minDays = 5, minDays2 = 10;              // distinct dates for mapped cells
        public int lag = 48;                                // hours before arrival for the NW share
        public int reps = 3000, block = 7;                  // block bootstrap
        public long seed = 4125;
        public double localKm = 100, farKm = 500;           // dispersion distance summaries
        public String dateOrder = "AUTO";                    // of dates that end with the year: AUTO, DMY, MDY; YMD = only dates that start with the year
        public String dateColumn = "", valueColumn = "";     // header name or number (1 = first) in the daily file; empty = automatic
        public String quantity = "AQI";                      // name and unit of the daily values, e.g. "PM2.5 (unit)"
        public boolean toUsAqi = false;                      // compute the US AQI from PM2.5 or PM10 and study that
        public boolean autoClasses = false;                  // colour classes of Figure 5 from the data
        public boolean relativeWeights = false;              // PSCF / CWT weights: limits are endpoint counts, or multiples of the mean count per occupied cell
        public double[] weightLimits = {10, 20, 80}, weightValues = {1, .72, .42, .05};     // weight 1 above the last limit, then downwards
        public boolean hysplitCompare = false;               // also cluster with the HYSPLIT method (Table S3) when Ward is used
    }

    public static final String[][] SCHEMES = {
            {"DJF", "MAM", "JJAS", "ON"},
            {"NDJF", "MAM", "JJASO"},
            {"DJF", "MAM", "JJA", "SON"},
            {"DJF", "MAM", "JJA", "SON"}};
    public static final String[][] SCHEME_NAMES = {
            {"Winter", "Pre-monsoon", "Monsoon", "Post-monsoon"},
            {"Dry season", "Pre-monsoon", "Wet season"},
            {"Winter", "Spring", "Summer", "Autumn"},
            {"Summer", "Autumn", "Winter", "Spring"}};
    public static final String[][] SCHEME_MONTHS = {
            {"Dec\u2013Feb", "Mar\u2013May", "Jun\u2013Sep", "Oct\u2013Nov"},
            {"Nov\u2013Feb", "Mar\u2013May", "Jun\u2013Oct"},
            {"Dec\u2013Feb", "Mar\u2013May", "Jun\u2013Aug", "Sep\u2013Nov"},
            {"Dec\u2013Feb", "Mar\u2013May", "Jun\u2013Aug", "Sep\u2013Nov"}};

    public final Settings set;
    public StudyEngine(Settings s) { set = s; }

    public static final int CUSTOM = 4;
    static final String[] MON = {"Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"};

    /** A season scheme defined by the user: names, short codes, month labels and the season of each month. */
    public static final class SeasonDef {
        public String[] names, codes, months;
        public int[] ofMonth = new int[13];
    }

    static int monthNo(String t) {
        t = t.trim();
        if (t.matches("\\d{1,2}")) { int m = Integer.parseInt(t); if (m >= 1 && m <= 12) return m; }
        for (int i = 0; i < 12; i++) if (t.length() >= 3 && MON[i].equalsIgnoreCase(t.substring(0, 3))) return i + 1;
        throw new IllegalArgumentException("'" + t + "' is not a month (use 1-12 or Jan-Dec)");
    }

    /**
     * Parses "Name: months; Name: months; ..." where months are numbers or names, single (7), lists (6,7,8)
     * or ranges (6-9, and 12-2 across the new year). Two to four seasons; every month exactly once.
     */
    public static SeasonDef parseSeasons(String text) {
        if (text == null || text.trim().isEmpty()) throw new IllegalArgumentException("no seasons given");
        String[] parts = text.split(";");
        List<String> names = new ArrayList<>();
        List<List<Integer>> months = new ArrayList<>();
        int[] owner = new int[13];
        Arrays.fill(owner, -1);
        for (String part : parts) {
            if (part.trim().isEmpty()) continue;
            int c = part.indexOf(':');
            if (c <= 0) throw new IllegalArgumentException("'" + part.trim() + "' needs the form Name: months");
            String name = part.substring(0, c).trim();
            if (name.isEmpty()) throw new IllegalArgumentException("a season has no name");
            List<Integer> ms = new ArrayList<>();
            for (String tok : part.substring(c + 1).split(",")) {
                if (tok.trim().isEmpty()) continue;
                String[] r = tok.split("-");
                if (r.length > 2) throw new IllegalArgumentException("'" + tok.trim() + "' is not a month range");
                int a = monthNo(r[0]), b = r.length == 2 ? monthNo(r[1]) : a;
                for (int m = a; ; m = m % 12 + 1) { ms.add(m); if (m == b) break; }
            }
            if (ms.isEmpty()) throw new IllegalArgumentException(name + " has no months");
            for (int m : ms) {
                if (owner[m] >= 0) throw new IllegalArgumentException(MON[m - 1] + " is in two seasons");
                owner[m] = names.size();
            }
            names.add(name);
            months.add(ms);
        }
        if (names.size() < 2 || names.size() > 4) throw new IllegalArgumentException("give 2 to 4 seasons (now " + names.size() + ")");
        for (int m = 1; m <= 12; m++) if (owner[m] < 0) throw new IllegalArgumentException(MON[m - 1] + " is in no season");
        SeasonDef d = new SeasonDef();
        int n = names.size();
        d.names = names.toArray(new String[0]);
        d.codes = new String[n];
        d.months = new String[n];
        for (int k = 0; k < n; k++) {
            List<Integer> ms = months.get(k);
            StringBuilder code = new StringBuilder();
            for (int m : ms) code.append(MON[m - 1].charAt(0));
            d.codes[k] = code.toString();
            boolean run = true;
            for (int i = 1; i < ms.size(); i++) if (ms.get(i) != ms.get(i - 1) % 12 + 1) run = false;
            if (ms.size() == 1) d.months[k] = MON[ms.get(0) - 1];
            else if (run) d.months[k] = MON[ms.get(0) - 1] + "\u2013" + MON[ms.get(ms.size() - 1) - 1];
            else { StringBuilder b = new StringBuilder(); for (int m : ms) { if (b.length() > 0) b.append(", "); b.append(MON[m - 1]); } d.months[k] = b.toString(); }
        }
        // Mar and May (M, M): month names instead of letters, so that files of the two seasons keep different names
        List<String> letters = Arrays.asList(d.codes.clone());
        for (int k = 0; k < n; k++)
            if (Collections.frequency(letters, letters.get(k)) > 1) {
                StringBuilder code = new StringBuilder();
                for (int m : months.get(k)) code.append(MON[m - 1]);
                d.codes[k] = code.toString();
            }
        for (int m = 1; m <= 12; m++) d.ofMonth[m] = owner[m];
        return d;
    }

    private SeasonDef custom;
    private String customText;
    SeasonDef custom() {
        if (custom == null || !set.customSeasons.equals(customText)) { custom = parseSeasons(set.customSeasons); customText = set.customSeasons; }
        return custom;
    }
    /** Month label of each season, e.g. "Dec\u2013Feb". */
    public String[] seasonMonths() { return set.seasonScheme == CUSTOM ? custom().months : SCHEME_MONTHS[set.seasonScheme]; }

    public int season(int month) {
        if (set.seasonScheme == CUSTOM) return custom().ofMonth[month];
        if (set.seasonScheme == 1) return month == 11 || month == 12 || month <= 2 ? 0 : month <= 5 ? 1 : month <= 10 ? 2 : 0;
        if (set.seasonScheme >= 2) return month == 12 || month <= 2 ? 0 : month <= 5 ? 1 : month <= 8 ? 2 : 3;
        return month == 12 || month <= 2 ? 0 : month <= 5 ? 1 : month <= 9 ? 2 : 3;
    }
    public String[] seasons() { return set.seasonScheme == CUSTOM ? custom().codes : SCHEMES[set.seasonScheme]; }
    public String[] seasonNames() { return set.seasonScheme == CUSTOM ? custom().names : SCHEME_NAMES[set.seasonScheme]; }
    public int nSeasons() { return seasons().length; }
    /** Season pair contrasted in the dispersion maps (winter / dry and monsoon / wet). */
    public int[] contrastSeasons() { return new int[]{0, Math.min(2, nSeasons() - 1)}; }   // winter/dry vs monsoon/wet or summer (DJF vs JJA in schemes 2-3)

    // ------------------------------------------------------------------ AQI

    /** The quantity that is studied (AQI when it is computed from PM2.5 or PM10). */
    public Quantity quantity() { return quantity(set); }

    /** Decimals beyond the usual ones, so that small numbers (CO in ppm) keep their digits. None for AQI or a mean of 10 and more. */
    public int moreDigits() {
        double m = aqiTable == null || quantity().isAqi() ? 10 : aqiTable.get(0).mean;
        return m > 0 && m < 10 ? (int) Math.min(4, 1 - Math.floor(Math.log10(m))) : 0;
    }

    /** A value or difference of the quantity with the given decimals, and more for small quantities. */
    String fixed(double v, int decimals, boolean sign) { return String.format(Locale.ROOT, "%" + (sign ? "+" : "") + "." + (decimals + moreDigits()) + "f", v); }

    static Quantity quantity(Settings s) { return new Quantity(s.toUsAqi ? "AQI" : s.quantity); }

    public static final int MATCHED = 0, CONFLICT = 1, MISSING = 2;

    public static class Aqi {
        public LocalDate first;
        public int n;
        public double[] archive;     // value assigned to the archive date (NaN = none)
        public double[] value;       // date-matched (verified) value, NaN otherwise
        public int[] status;
        public double[] anomaly;     // verified value minus its year-month mean
        public String source;
        public LocalDate date(int i) { return first.plusDays(i); }
        public int index(LocalDate d) {
            long k = ChronoUnit.DAYS.between(first, d);
            return k < 0 || k >= n ? -1 : (int) k;
        }
    }

    public Aqi aqi;

    /**
     * Daily values from a text table with a header line; columns separated by commas, semicolons or tabs. The date and value
     * columns are found by name or set by the user. Optional: a reported date (reported_date / BulletinDate) or a status
     * (matched, concordant, conflict, missing). Several rows of one date (hourly data) become a daily mean.
     * What was averaged, skipped or assumed is written to notes.
     */
    public static Aqi readAqi(File f, Settings set, List<String> notes) throws IOException {
        // lenient reading: Excel may save the file in the Windows code page
        List<String> lines = Arrays.asList(readText(f).split("\\r?\\n"));
        if (lines.isEmpty() || lines.get(0).trim().isEmpty()) throw new IOException("The daily file is empty or has no header line.");
        char sep = separator(lines.get(0));
        String[] head = splitCsv(lines.get(0), sep);
        int[] col = dailyColumns(head, set);
        int cDate = col[0], cVal = col[1], cArch = col[2], cRep = col[3], cStat = col[4];
        if (sameName(head, cVal) != null) notes.add(sameName(head, cVal));
        List<String[]> table = new ArrayList<>();
        boolean words = false;
        for (String line : lines.subList(1, lines.size())) {
            String[] t = splitCsv(line, sep);
            if (String.join("", t).trim().isEmpty()) continue;
            table.add(t);
            words |= matched(get(t, cStat));
        }
        if (cStat >= 0 && !words) {
            notes.add("The column \"" + head[cStat].trim() + "\" has no entry \"matched\" and was not used.");
            cStat = -1;
        }
        String order = set.dateOrder;
        if (order.equals("AUTO")) {
            boolean dayFirst = false, monthFirst = false;
            String example = null;
            for (String[] t : table) {
                java.util.regex.Matcher m = YEAR_LAST.matcher(get(t, cDate).trim());
                if (!m.matches()) continue;
                if (example == null) example = m.group();
                if (Integer.parseInt(m.group(1)) > 12) dayFirst = true;
                else if (Integer.parseInt(m.group(2)) > 12) monthFirst = true;
            }
            order = monthFirst && !dayFirst ? "MDY" : "DMY";
            if (example != null && !dayFirst && !monthFirst)
                notes.add("Dates such as " + example + " were read as day/month/year. If they are month/day/year, set Date order to MDY in Inputs & Settings.");
        }
        TreeMap<LocalDate, double[]> days = new TreeMap<>();     // archive sum, count; matched sum, count; conflicts; rows
        int noDate = 0;
        String firstBad = null;
        int[] odd = new int[2];
        String[] oddText = new String[1];
        for (String[] t : table) {
            LocalDate d = parseDate(get(t, cDate), order);
            if (d == null) { noDate++; if (firstBad == null) firstBad = get(t, cDate).trim(); continue; }
            double arch = measured(get(t, cArch >= 0 ? cArch : cVal), sep, odd, oddText);
            double val = cArch >= 0 && cVal >= 0 ? measured(get(t, cVal), sep, odd, oddText) : arch;
            int st;
            String s = get(t, cStat).trim().toLowerCase(Locale.ROOT);
            if (!s.isEmpty()) st = matched(s) ? MATCHED : s.contains("confl") ? CONFLICT : MISSING;
            else if (cRep >= 0) {
                LocalDate rd = parseDate(get(t, cRep), order);
                st = Double.isNaN(arch) ? MISSING : rd != null && !rd.equals(d) ? CONFLICT : MATCHED;
            } else st = Double.isNaN(arch) ? MISSING : MATCHED;
            if (Double.isNaN(arch)) arch = val;
            double[] q = days.computeIfAbsent(d, k -> new double[6]);
            q[5]++;
            if (Double.isNaN(arch)) continue;
            q[0] += arch; q[1]++;
            if (st == MATCHED) { q[2] += Double.isNaN(val) ? arch : val; q[3]++; }
            if (st == CONFLICT) q[4]++;
        }
        if (days.isEmpty()) throw new IOException("No row of the daily file has a readable date (first: " + firstBad + "). Check Date column and Date order in Inputs & Settings. " + columns(head));
        if (noDate > 0) notes.add((noDate == 1 ? "1 row has" : noDate + " rows have") + " no readable date and " + (noDate == 1 ? "was" : "were") + " skipped (first: " + firstBad + ").");
        if (odd[0] > 0) notes.add((odd[0] == 1 ? "1 value is" : odd[0] + " values are") + " negative (such as -999) and " + (odd[0] == 1 ? "counts" : "count") + " as missing.");
        if (odd[1] > 0) notes.add((odd[1] == 1 ? "1 value is" : odd[1] + " values are") + " not a number and " + (odd[1] == 1 ? "counts" : "count") + " as missing (first: " + oddText[0] + ").");
        averageNote(days, notes);
        Aqi a = new Aqi();
        a.first = days.firstKey();
        a.n = (int) ChronoUnit.DAYS.between(a.first, days.lastKey()) + 1;
        a.archive = new double[a.n]; a.value = new double[a.n]; a.status = new int[a.n]; a.anomaly = new double[a.n];
        Arrays.fill(a.archive, Double.NaN); Arrays.fill(a.value, Double.NaN); Arrays.fill(a.status, MISSING);
        boolean any = false;
        for (Map.Entry<LocalDate, double[]> e : days.entrySet()) {
            int i = a.index(e.getKey());
            double[] q = e.getValue();
            a.archive[i] = dayMean(q[0], q[1]);
            a.value[i] = dayMean(q[2], q[3]);
            a.status[i] = q[3] > 0 ? MATCHED : q[4] > 0 ? CONFLICT : MISSING;
            any |= q[3] > 0;
        }
        if (!any) throw new IOException("The column \"" + head[cVal >= 0 ? cVal : cArch].trim() + "\" of the daily file has no usable value. " + columns(head));
        if (set.toUsAqi) {
            Quantity q = new Quantity(set.quantity);
            if (q.pm() == 0) throw new IOException("The US AQI can be computed only from PM2.5 or PM10 in \u00b5g/m\u00b3, not from " + q.label() + ".");
            for (int i = 0; i < a.n; i++) { a.archive[i] = Quantity.usAqi(a.archive[i], q.pm() == 25); a.value[i] = Quantity.usAqi(a.value[i], q.pm() == 25); }
            notes.add("The US AQI was computed from the daily mean " + q.label() + " (EPA breakpoints of 2024). All results refer to this AQI.");
            int beyond = 0;
            for (double v : a.value) if (v > 500) beyond++;
            if (beyond > 0) notes.add((beyond == 1 ? "1 day is" : beyond + " days are") + " above 500, the top of the US AQI table. The index was extended with the last step of the table; check these concentrations.");
        }
        // anomalies from year-month means of verified values
        Map<YearMonth, double[]> mm = new HashMap<>();
        for (int i = 0; i < a.n; i++) if (!Double.isNaN(a.value[i])) {
            double[] s = mm.computeIfAbsent(YearMonth.from(a.date(i)), k -> new double[2]);
            s[0] += a.value[i]; s[1]++;
        }
        for (int i = 0; i < a.n; i++) {
            double[] s = mm.get(YearMonth.from(a.date(i)));
            a.anomaly[i] = Double.isNaN(a.value[i]) || s == null ? Double.NaN : a.value[i] - s[0] / s[1];
        }
        a.source = f.getName();
        return a;
    }

    static String get(String[] t, int i) { return i >= 0 && i < t.length ? t[i] : ""; }

    static double num(String s) {
        s = s.trim();
        if (s.isEmpty() || s.equalsIgnoreCase("nan") || s.equalsIgnoreCase("na") || s.equals("-")) return Double.NaN;
        try { return Double.parseDouble(s); } catch (NumberFormatException e) { return Double.NaN; }
    }

    /** A measured value; empty, NA, NaN and negative entries (-999, -9999) are missing. n counts negative and unreadable entries. */
    private static double measured(String s, char sep, int[] n, String[] example) {
        s = s.trim();
        if (s.isEmpty() || s.matches("(?i)n/?a|nan|null|none|-+")) return Double.NaN;
        double v = number(s, sep);
        if (v >= 0 && !Double.isInfinite(v)) return v;
        if (v < 0) n[0]++;
        else { n[1]++; if (example[0] == null) example[0] = s; }
        return Double.NaN;
    }

    /** A number with a decimal or thousands comma, NaN if the text is no number: 35,5 and 1,234.5 and 1.234,5; sep = separator of the columns. */
    static double number(String s, char sep) {
        String t = s.trim();
        if (t.indexOf(',') >= 0)
            t = t.indexOf(',') > t.indexOf('.') && !(sep == ',' && t.matches("[-+]?\\d{1,3}(,\\d{3})+")) ? t.replace(".", "").replace(',', '.') : t.replace(",", "");
        try { return Double.parseDouble(t); } catch (NumberFormatException e) { return Double.NaN; }
    }

    /** The text of a file: UTF-8, or UTF-16 as Excel writes "Unicode text"; without the byte order mark. */
    static String readText(File f) throws IOException {
        byte[] b = Files.readAllBytes(f.toPath());
        boolean le = b.length > 1 && b[0] == (byte) 0xFF && b[1] == (byte) 0xFE, be = b.length > 1 && b[0] == (byte) 0xFE && b[1] == (byte) 0xFF;
        return new String(b, le ? StandardCharsets.UTF_16LE : be ? StandardCharsets.UTF_16BE : StandardCharsets.UTF_8).replace("\uFEFF", "");
    }

    private static boolean matched(String status) {
        String s = status.trim().toLowerCase(Locale.ROOT);
        return s.startsWith("match") || s.startsWith("concord") || s.equals("ok");
    }

    /** Mean of a day's rows; rounded to 6 decimals so that hourly values give exactly the value of a daily file. */
    private static double dayMean(double sum, double n) { return n == 0 ? Double.NaN : n == 1 ? sum : Math.round(sum / n * 1e6) / 1e6; }

    private static void averageNote(TreeMap<LocalDate, double[]> days, List<String> notes) {
        Map<Integer, Integer> freq = new HashMap<>();
        int usual = 0, several = 0, few = 0;
        LocalDate first = null;
        for (Map.Entry<LocalDate, double[]> e : days.entrySet()) {
            if (e.getValue()[5] > 1) { several++; if (first == null) first = e.getKey(); }
            int k = (int) e.getValue()[1], c = k == 0 ? 0 : freq.merge(k, 1, Integer::sum);
            if (c > freq.getOrDefault(usual, 0) || (c > 0 && c == freq.getOrDefault(usual, 0) && k > usual)) usual = k;
        }
        if (several == 0) return;
        if (usual <= 1) {
            notes.add((several == 1 ? "1 date has" : several + " dates have") + " more than one row; the daily mean is used (first: " + first + ").");
            return;
        }
        for (double[] q : days.values()) if (q[1] > 0 && q[1] < 0.75 * usual) few++;
        notes.add("The file has several values per day (usually " + usual + "); the daily mean is used." + (few == 0 ? "" : " " + (few == 1 ? "1 day has" : few + " days have")
                + " fewer than 75 % of these values and " + (few == 1 ? "is" : "are") + " still used."));
    }

    /** Positions of the date, value, archive value, reported date and status columns (-1 = none). */
    static int[] dailyColumns(String[] head, Settings set) throws IOException {
        int cDate = -1, cVal = -1, cArch = -1, cRep = -1, cStat = -1, like = -1, named = -1;
        Quantity q = new Quantity(set.quantity);
        for (int i = 0; i < head.length; i++) {
            String k = head[i].trim().toLowerCase(Locale.ROOT).replace(" ", "").replace("_", "");
            if (cDate < 0 && (k.equals("date") || k.equals("archivedate") || k.equals("day"))) cDate = i;
            else if (k.equals("archivevalue")) cArch = i;
            else if (cVal < 0 && (k.equals("value") || q.isAqi() && (k.equals("aqi") || k.equals("dhakaaqi") || k.equals("cityaqi")))) cVal = i;
            else if (named < 0 && Quantity.key(head[i]).equals(Quantity.key(q.name))) named = i;
            else if (k.equals("reporteddate") || k.equals("bulletindate")) cRep = i;
            else if (k.equals("status")) cStat = i;
            else if (like < 0 && (k.startsWith("date") || k.equals("timestamp"))) like = i;
        }
        if (cDate < 0) cDate = Math.max(like, 0);
        if (named >= 0) { cVal = named; cArch = -1; }
        if (!set.dateColumn.trim().isEmpty()) cDate = column(head, set.dateColumn.trim());
        if (!set.valueColumn.trim().isEmpty()) { cVal = column(head, set.valueColumn.trim()); cArch = -1; }
        if (cVal < 0 && cArch < 0) throw new IOException("The daily file has no " + q.name + " column. Write the name or number of the right column in Value column (Inputs & Settings). " + columns(head));
        return new int[]{cDate, cVal, cArch, cRep, cStat};
    }

    /** A note when the name of the value column stands above more than one column, else null. */
    static String sameName(String[] head, int cVal) {
        StringBuilder b = new StringBuilder();
        int n = 0;
        for (int i = 0; cVal >= 0 && i < head.length; i++)
            if (head[i].trim().equalsIgnoreCase(head[cVal].trim())) { b.append(n++ == 0 ? "" : ", ").append(i + 1); }
        return n < 2 ? null : "The columns " + b + " of the daily file have the same name \"" + head[cVal].trim() + "\". Column " + (cVal + 1)
                + " was used. For another one write its number in Value column (Inputs & Settings).";
    }

    /** Index of a column given by its header name or its number (1 = first). */
    private static int column(String[] head, String want) throws IOException {
        for (int i = 0; i < head.length; i++) if (head[i].trim().equalsIgnoreCase(want)) return i;
        if (want.matches("\\d{1,4}") && Integer.parseInt(want) >= 1 && Integer.parseInt(want) <= head.length) return Integer.parseInt(want) - 1;
        throw new IOException("The daily file has no column \"" + want + "\". " + columns(head));
    }

    private static String columns(String[] head) {
        List<String> l = new ArrayList<>();
        for (int i = 0; i < head.length; i++) l.add((i + 1) + " " + head[i].trim());
        return "Its columns are: " + String.join(", ", l) + ".";
    }

    private static final java.util.regex.Pattern YEAR_FIRST = java.util.regex.Pattern.compile("(\\d{4})[-/.](\\d{1,2})[-/.](\\d{1,2})(?:[T ].*)?"),
            COMPACT = java.util.regex.Pattern.compile("(\\d{4})(\\d{2})(\\d{2})(?:[T ].*|\\d{2,6})?"),
            YEAR_LAST = java.util.regex.Pattern.compile("(\\d{1,2})[-/.](\\d{1,2})[-/.](\\d{4})(?:[T ].*)?");

    /** A date with an optional time part; order (DMY, MDY or YMD) decides about dates that end with the year. Null = not a date. */
    static LocalDate parseDate(String s, String order) {
        s = s.trim();
        java.util.regex.Matcher m = YEAR_FIRST.matcher(s);
        int y = 1, mo = 2, d = 3;
        if (!m.matches()) m = COMPACT.matcher(s);
        if (!m.matches()) {
            m = YEAR_LAST.matcher(s);
            if (order.equals("YMD") || !m.matches()) return null;
            y = 3; mo = order.equals("MDY") ? 1 : 2; d = 3 - mo;
        }
        int year = Integer.parseInt(m.group(y));
        if (year < 1900 || year > 2100) return null;      // a typing error would give a study of many empty years
        try { return LocalDate.of(year, Integer.parseInt(m.group(mo)), Integer.parseInt(m.group(d))); }
        catch (java.time.DateTimeException e) { return null; }
    }

    /** The separator used most often in the header line: comma, semicolon or tab. */
    static char separator(String header) {
        char best = ',';
        for (char c : new char[]{';', '\t'}) if (splitCsv(header, c).length > splitCsv(header, best).length) best = c;
        return best;
    }

    static String[] splitCsv(String line) { return splitCsv(line, ','); }

    static String[] splitCsv(String line, char sep) {
        List<String> out = new ArrayList<>();
        StringBuilder b = new StringBuilder();
        boolean q = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') q = !q;
            else if (c == sep && !q) { out.add(b.toString()); b.setLength(0); }
            else b.append(c);
        }
        out.add(b.toString());
        return out.toArray(new String[0]);
    }

    /** Summary of verified values for a set of day indexes (Table 1 row). */
    public static class AqiStat {
        public String group;
        public int days, valid, missing, conflict, above, above2, allN, allHigh;
        public double mean, sd, median, p25, p75, min, max, allMean;
        public double pcAbove() { return valid == 0 ? Double.NaN : 100.0 * above / valid; }
        public double pcAbove2() { return valid == 0 ? Double.NaN : 100.0 * above2 / valid; }
    }

    public AqiStat aqiStat(String name, List<Integer> idx) {
        AqiStat s = new AqiStat();
        s.group = name;
        s.days = idx.size();
        List<Double> v = new ArrayList<>();
        double allSum = 0;
        for (int i : idx) {
            if (aqi.status[i] == MISSING) s.missing++;
            if (aqi.status[i] == CONFLICT) s.conflict++;
            if (!Double.isNaN(aqi.value[i])) v.add(aqi.value[i]);
            if (!Double.isNaN(aqi.archive[i])) { s.allN++; allSum += aqi.archive[i]; if (aqi.archive[i] > set.high) s.allHigh++; }
        }
        s.valid = v.size();
        s.allMean = s.allN == 0 ? Double.NaN : allSum / s.allN;
        if (v.isEmpty()) { s.mean = s.sd = s.median = s.p25 = s.p75 = s.min = s.max = Double.NaN; return s; }
        double[] a = v.stream().mapToDouble(Double::doubleValue).toArray();
        Arrays.sort(a);
        double sum = 0;
        for (double x : a) { sum += x; if (x > set.high) s.above++; if (x > set.veryHigh) s.above2++; }
        s.mean = sum / a.length;
        double ss = 0;
        for (double x : a) ss += (x - s.mean) * (x - s.mean);
        s.sd = a.length > 1 ? Math.sqrt(ss / (a.length - 1)) : Double.NaN;
        s.median = quantile(a, .5); s.p25 = quantile(a, .25); s.p75 = quantile(a, .75);
        s.min = a[0]; s.max = a[a.length - 1];
        return s;
    }

    /** Linear-interpolated quantile of sorted values (numpy / pandas default). */
    public static double quantile(double[] sorted, double q) {
        if (sorted.length == 0) return Double.NaN;
        double pos = q * (sorted.length - 1);
        int lo = (int) Math.floor(pos), hi = (int) Math.ceil(pos);
        return sorted[lo] + (sorted[hi] - sorted[lo]) * (pos - lo);
    }

    public List<AqiStat> aqiTable;          // all, years, seasons
    public List<AqiStat> aqiMonths;         // each year-month
    public List<YearMonth> months;

    void computeAqi() {
        aqiTable = new ArrayList<>();
        List<Integer> all = new ArrayList<>();
        for (int i = 0; i < aqi.n; i++) all.add(i);
        aqiTable.add(aqiStat("All days", all));
        TreeMap<Integer, List<Integer>> years = new TreeMap<>();
        TreeMap<YearMonth, List<Integer>> mon = new TreeMap<>();
        List<List<Integer>> sea = new ArrayList<>();
        for (int s = 0; s < nSeasons(); s++) sea.add(new ArrayList<>());
        for (int i = 0; i < aqi.n; i++) {
            LocalDate d = aqi.date(i);
            years.computeIfAbsent(d.getYear(), k -> new ArrayList<>()).add(i);
            mon.computeIfAbsent(YearMonth.from(d), k -> new ArrayList<>()).add(i);
            sea.get(season(d.getMonthValue())).add(i);
        }
        for (Map.Entry<Integer, List<Integer>> e : years.entrySet()) aqiTable.add(aqiStat(String.valueOf(e.getKey()), e.getValue()));
        for (int s = 0; s < nSeasons(); s++) aqiTable.add(aqiStat(seasonNames()[s], sea.get(s)));
        aqiMonths = new ArrayList<>();
        months = new ArrayList<>(mon.keySet());
        for (Map.Entry<YearMonth, List<Integer>> e : mon.entrySet()) aqiMonths.add(aqiStat(e.getKey().toString(), e.getValue()));
    }

    // ------------------------------------------------------------------ trajectories

    public static class Tracks {
        public String direction;          // backward / forward
        public LocalDateTime[] start;
        public float[][] lat, lon, hgt;   // [track][age 0..72]
        public int[] top;                 // model top (m), 0 = unknown
        public int n() { return start.length; }
        public int[] cluster;             // 1..k
        public int[] clusterCompare;      // 1..k from the comparison method (Table S3), or null
        public double[] d72;              // km from receptor at 72 h
        public int[] day;                 // local day index in the AQI calendar (-1 outside)
        public int[] utcDay;
        public int nHours;                // 72
        public List<String> skipped = new ArrayList<>();
        public int sameStart;            // trajectories not used because another one starts at the same time (other heights)
        public File[] src;                // tdump file of each track
        public int[] srcIdx;              // position of the track among that file's trajectories
    }

    public Tracks back, fwd;

    /** All tdump files under the folders (single-trajectory or multi-trajectory files). */
    public static Tracks readTracks(List<File> roots, boolean backward, Consumer<String> progress) throws IOException {
        return readTracks(roots, backward, null, progress);
    }

    /** folderFilter: only files directly inside folders with this name (e.g. "Backward"); null or empty = all. */
    static boolean underFolderNamed(File f, String name, List<File> roots) {
        for (File d = f.getParentFile(); d != null; d = d.getParentFile()) {
            if (d.getName().equalsIgnoreCase(name)) return true;
            for (File r : roots) if (d.getAbsoluteFile().equals(r.getAbsoluteFile())) return false;
        }
        return false;
    }

    public static Tracks readTracks(List<File> roots, boolean backward, String folderFilter, Consumer<String> progress) throws IOException {
        List<File> files = new ArrayList<>();
        for (File r : roots) collect(r, files);
        if (folderFilter != null && !folderFilter.trim().isEmpty()) {
            String ff = folderFilter.trim();
            // keep files that lie in a folder of that name at any level below (or at) the chosen folder
            files.removeIf(f -> !underFolderNamed(f, ff, roots));
        }
        files.sort(Comparator.comparing(File::getPath));
        Map<LocalDateTime, float[][]> byStart = new TreeMap<>();
        Map<LocalDateTime, Object[]> where = new HashMap<>();
        Map<LocalDateTime, Integer> tops = new HashMap<>();
        Map<String, Integer> topByName = provenanceTops(roots);
        Tracks t = new Tracks();
        t.direction = backward ? "backward" : "forward";
        List<Object> read = new ArrayList<>();       // what the files hold, or why they cannot be read
        for (int k = 0; k < files.size(); k++) {
            File f = files.get(k);
            if (k % 200 == 0) {                      // opening thousands of new files is slow (virus scanner): read 200 at a time in parallel
                if (progress != null && k > 0) progress.accept(t.direction + " trajectories " + k + " / " + files.size());
                read = files.subList(k, Math.min(files.size(), k + 200)).parallelStream().map(x -> {
                    try { return parseTdump(x); } catch (Exception e) { return e; }
                }).collect(java.util.stream.Collectors.toList());
            }
            try {
                if (read.get(k % 200) instanceof Exception) throw (Exception) read.get(k % 200);
                @SuppressWarnings("unchecked")
                List<Object[]> tr = (List<Object[]>) read.get(k % 200);
                if (tr.isEmpty()) t.skipped.add(f.getName() + " (no hourly positions; the study needs trajectories written every hour)");
                int pos = -1;
                for (Object[] o : tr) {
                    pos++;
                    boolean b = (Boolean) o[2];
                    if (b != backward) { t.skipped.add(f.getName() + " (" + (b ? "backward" : "forward") + ")"); continue; }
                    LocalDateTime s = (LocalDateTime) o[0];
                    if (byStart.containsKey(s)) { t.sameStart++; continue; }
                    byStart.put(s, (float[][]) o[1]);
                    where.put(s, new Object[]{f, pos});
                    Integer top = topByName.get(f.getName());
                    if (top != null) tops.put(s, top);
                }
            } catch (Exception e) {
                t.skipped.add(f.getName() + " (" + (e instanceof IOException ? e.getMessage() : "incomplete, or not a tdump file") + ")");
            }
        }
        // hours used: the most common track length; shorter tracks (runs that ended early) are left out, longer ones cut
        Map<Integer, Integer> freq = new HashMap<>();
        int hours = 0, most = 0;
        for (float[][] a : byStart.values()) {
            int h = a[0].length - 1, c = freq.merge(h, 1, Integer::sum);
            if (c > most || (c == most && h > hours)) { most = c; hours = h; }
        }
        for (Iterator<Map.Entry<LocalDateTime, float[][]>> it = byStart.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<LocalDateTime, float[][]> e = it.next();
            int h = e.getValue()[0].length - 1;
            if (h >= hours) continue;
            t.skipped.add(((File) where.get(e.getKey())[0]).getName() + " (only " + h + " h, the others have " + hours + " h)");
            it.remove();
        }
        int n = byStart.size();
        t.start = new LocalDateTime[n];
        t.lat = new float[n][]; t.lon = new float[n][]; t.hgt = new float[n][];
        t.top = new int[n];
        t.src = new File[n]; t.srcIdx = new int[n];
        int i = 0;
        for (Map.Entry<LocalDateTime, float[][]> e : byStart.entrySet()) {
            t.start[i] = e.getKey();
            t.lat[i] = e.getValue()[0]; t.lon[i] = e.getValue()[1]; t.hgt[i] = e.getValue()[2];
            t.top[i] = tops.getOrDefault(e.getKey(), 0);
            Object[] w = where.get(e.getKey());
            if (w != null) { t.src[i] = (File) w[0]; t.srcIdx[i] = (Integer) w[1]; }
            i++;
        }
        t.nHours = hours;
        return t;
    }

    /** Model tops from File-Provenance.csv (columns file, model_top_m_AGL) next to the forward runs. */
    static Map<String, Integer> provenanceTops(List<File> roots) {
        Map<String, Integer> m = new HashMap<>();
        for (File r : roots) {
            File p = new File(r, "File-Provenance.csv");
            if (!p.isFile()) continue;
            try {
                List<String> lines = Files.readAllLines(p.toPath(), StandardCharsets.UTF_8);
                String[] h = splitCsv(lines.get(0).replace("\uFEFF", ""));
                int cf = -1, ct = -1;
                for (int i = 0; i < h.length; i++) {
                    if (h[i].equalsIgnoreCase("file")) cf = i;
                    if (h[i].toLowerCase(Locale.ROOT).startsWith("model_top")) ct = i;
                }
                if (cf < 0 || ct < 0) continue;
                for (int i = 1; i < lines.size(); i++) {
                    String[] t = splitCsv(lines.get(i));
                    String name = get(t, cf).replace('\\', '/');
                    name = name.substring(name.lastIndexOf('/') + 1);
                    double v = num(get(t, ct));
                    if (!Double.isNaN(v)) m.put(name, (int) v);
                }
            } catch (Exception ignored) { }
        }
        return m;
    }

    static void collect(File r, List<File> out) throws IOException {
        if (r.isFile()) { out.add(r); return; }
        if (!r.isDirectory()) return;
        Files.walkFileTree(r.toPath(), EnumSet.noneOf(FileVisitOption.class), 9, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(Path p, BasicFileAttributes a) {
                File f = p.toFile();
                if (a.isRegularFile() && TrajectoryMapFrame.isTrajFile(f)) out.add(f);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    /** Hourly HYSPLIT tdump: per trajectory {start time, float[3][hours+1] lat/lon/height, backward}. */
    static List<Object[]> parseTdump(File f) throws IOException {
        List<String> lines = Files.readAllLines(f.toPath(), StandardCharsets.ISO_8859_1);
        int p = 0;
        int nGrid = Integer.parseInt(lines.get(p++).trim().split("\\s+")[0]);
        p += nGrid;
        String[] hd = lines.get(p++).trim().split("\\s+");
        int nTraj = Integer.parseInt(hd[0]);
        if (nTraj > lines.size()) throw new IOException("incomplete, or not a tdump file");
        boolean backward = hd.length > 1 && hd[1].toUpperCase(Locale.ROOT).startsWith("BACK");
        LocalDateTime[] st = new LocalDateTime[nTraj];
        for (int i = 0; i < nTraj; i++) {
            String[] s = lines.get(p++).trim().split("\\s+");
            int y = Integer.parseInt(s[0]);
            y = y < 100 ? (y < 50 ? 2000 + y : 1900 + y) : y;
            st[i] = LocalDateTime.of(y, Integer.parseInt(s[1]), Integer.parseInt(s[2]), Integer.parseInt(s[3]), 0);
        }
        p++;   // diagnostic variables line
        List<List<double[]>> pts = new ArrayList<>();
        for (int i = 0; i < nTraj; i++) pts.add(new ArrayList<>());
        for (; p < lines.size(); p++) {
            String l = lines.get(p).trim();
            if (l.isEmpty()) continue;
            String[] s = l.split("\\s+");
            if (s.length < 12) continue;
            int tr = Integer.parseInt(s[0]) - 1;
            if (tr < 0 || tr >= nTraj) continue;
            TdumpParser.checkPosition(Double.parseDouble(s[9]), Double.parseDouble(s[10]));
            pts.get(tr).add(new double[]{Math.abs(Double.parseDouble(s[8])), Double.parseDouble(s[9]),
                    Double.parseDouble(s[10]), Double.parseDouble(s[11])});
        }
        List<Object[]> out = new ArrayList<>();
        for (int i = 0; i < nTraj; i++) {
            List<double[]> q = pts.get(i);
            q.sort(Comparator.comparingDouble(a -> a[0]));
            // keep whole-hour ages 0, 1, 2, ... without gaps
            List<double[]> h = new ArrayList<>();
            for (double[] a : q) if (Math.abs(a[0] - h.size()) < 1e-6) h.add(a);
            if (h.size() < 2) continue;
            float[][] arr = new float[3][h.size()];
            double shift = 0;            // no jump in longitude where the track crosses the date line
            for (int k = 0; k < h.size(); k++) {
                if (k > 0) { double d = h.get(k)[2] - h.get(k - 1)[2]; if (d > 180) shift -= 360; else if (d < -180) shift += 360; }
                arr[0][k] = (float) h.get(k)[1]; arr[1][k] = (float) (h.get(k)[2] + shift); arr[2][k] = (float) h.get(k)[3];
            }
            out.add(new Object[]{st[i], arr, backward});
        }
        return out;
    }

    public double radiusKm(double y, double x) {
        double la = Math.toRadians(set.lat0), dy = Math.toRadians(y - set.lat0), dx = Math.toRadians(x - set.lon0);
        double a = Math.sin(dy / 2) * Math.sin(dy / 2) + Math.cos(Math.toRadians(y)) * Math.cos(la) * Math.sin(dx / 2) * Math.sin(dx / 2);
        return 12742 * Math.asin(Math.sqrt(a));
    }

    // ------------------------------------------------------------------ arrival sector

    public static final String[] SECTORS = {"NW", "NE", "SE", "SW", "N", "E", "S", "W"};
    public static final String[] SECTOR_WORDS = {"northwest", "northeast", "southeast", "southwest", "north", "east", "south", "west"};
    /** Sector actually used (AUTO resolved after the cell statistics). */
    public String dirUsed = "NW";
    /** Endpoint-weighted mean CWT of mapped cells in each quadrant (NW, NE, SE, SW), filled when AUTO is used. */
    public double[] quadrantCwt;

    static int sectorIndex(String d) {
        for (int i = 0; i < SECTORS.length; i++) if (SECTORS[i].equalsIgnoreCase(d)) return i;
        return 0;
    }
    public String dir() { return dirUsed; }
    public String dirWord() { return SECTOR_WORDS[sectorIndex(dirUsed)]; }
    public String dirTitle() { String w = dirWord(); return Character.toUpperCase(w.charAt(0)) + w.substring(1); }
    public String dirAdj() { return dirWord() + "ern"; }
    public String city() { return set.city == null || set.city.trim().isEmpty() ? "the receptor" : set.city.trim(); }
    /** Replaces {city}, {dir}, {dirword} and {Dirword} in user-editable text. */
    public String fill(String s) {
        if (s == null) return null;
        return s.replace("{city}", city()).replace("{dir}", dir()).replace("{dirword}", dirWord()).replace("{Dirword}", dirTitle());
    }

    /** Longitude difference from the receptor in (-180, 180], so sectors work across the date line. */
    double dLon(double lon) { double d = (lon - set.lon0) % 360; if (d > 180) d -= 360; if (d <= -180) d += 360; return d; }

    /** True if the track position at the lag lies in the sector: quadrants (NW, NE, SE, SW) or half planes (N, E, S, W). */
    public boolean inSector(double lat, double lon, String d) {
        boolean north = lat >= set.lat0, west = dLon(lon) < 0;
        switch (d.toUpperCase(Locale.ROOT)) {
            case "NE": return north && !west;
            case "SE": return !north && !west;
            case "SW": return !north && west;
            case "N": return north;
            case "S": return !north;
            case "E": return !west;
            case "W": return west;
            default: return north && west;     // NW
        }
    }
    /** Track i is in the chosen arrival sector at the lag (kept under its old name, nw, for the paper code). */
    public boolean nw(Tracks t, int i, int lag) { return inSector(t.lat[i][lag], t.lon[i][lag], dirUsed); }

    /** Resolves AUTO: the quadrant whose mapped cells (at least minDays dates) have the highest endpoint-weighted mean CWT. */
    void resolveDirection(List<Cell> all) {
        String d = set.direction == null ? "NW" : set.direction.trim().toUpperCase(Locale.ROOT);
        quadrantCwt = null;
        if (!d.equals("AUTO")) { dirUsed = SECTORS[sectorIndex(d)]; return; }
        String[] q = {"NW", "NE", "SE", "SW"};
        double[] sum = new double[4], n = new double[4];
        for (Cell c : all) {
            if (c.days < set.minDays) continue;
            for (int k = 0; k < 4; k++) if (inSector(c.y, c.x, q[k])) { sum[k] += c.cwt * c.n; n[k] += c.n; }
        }
        quadrantCwt = new double[4];
        int best = 0;
        for (int k = 0; k < 4; k++) {
            quadrantCwt[k] = n[k] == 0 ? Double.NaN : sum[k] / n[k];
            if (!Double.isNaN(quadrantCwt[k]) && (Double.isNaN(quadrantCwt[best]) || quadrantCwt[k] > quadrantCwt[best])) best = k;
        }
        dirUsed = q[best];
        notes.add(String.format(Locale.ROOT, "Arrival sector chosen automatically: %s (mean CWT of mapped cells NW %s, NE %s, SE %s, SW %s). "
                + "Choosing the sector from the same data makes the regression exploratory; fix the sector for a confirmatory test.",
                dirUsed, fixed(quadrantCwt[0], 1, false), fixed(quadrantCwt[1], 1, false), fixed(quadrantCwt[2], 1, false), fixed(quadrantCwt[3], 1, false)));
    }
    public boolean south(Tracks t, int i, int lag) { return t.lat[i][lag] < set.lat0; }

    void prepareTracks(Tracks t) {
        int n = t.n(), H = t.nHours;
        t.d72 = new double[n];
        t.day = new int[n];
        t.utcDay = new int[n];
        for (int i = 0; i < n; i++) {
            t.d72[i] = radiusKm(t.lat[i][H], t.lon[i][H]);
            LocalDate local = t.start[i].plusHours(set.utcOffset).toLocalDate();
            t.day[i] = aqi == null ? -1 : aqi.index(local);
            t.utcDay[i] = aqi == null ? -1 : aqi.index(t.start[i].toLocalDate());
        }
    }

    public double aqiOf(Tracks t, int i) { return t.day[i] < 0 ? Double.NaN : aqi.value[t.day[i]]; }

    // ------------------------------------------------------------------ Ward clustering

    /** Clustering keeps the distance of every pair of tracks in memory; stops with a plain message if that does not fit. */
    static void memoryCheck(String method, double need, int n) {
        Runtime rt = Runtime.getRuntime();
        if (need > 0.25 * rt.maxMemory()) System.gc();
        String little = memoryNote(method, need, n, rt.maxMemory() - rt.totalMemory() + rt.freeMemory());
        if (little != null) throw new IllegalStateException(little);
    }

    static String memoryNote(String method, double need, int n, long free) {
        if (need < 0.95 * free && n <= 65000) return null;      // a Java array holds the pairs of about 65,000 tracks
        return String.format(Locale.ROOT, method + " of %,d trajectories needs about %.1f GB of memory, but %.1f GB is free. "
                + "Use fewer trajectories (for example two start times per day instead of four, or fewer years), or give Java more memory (start option -Xmx, for example -Xmx6g).", n, need / (1 << 30), free / (double) (1 << 30));
    }

    /**
     * Ward's hierarchical clustering of the hourly positions (ages 1..H) centred on the receptor,
     * longitude scaled by cos(receptor latitude), cut into k groups (scipy linkage 'ward' + cut_tree).
     * Groups are numbered by the first track (in time order) that belongs to them.
     */
    public int[] ward(Tracks t, int k, Consumer<String> progress) {
        int n = t.n(), H = t.nHours, dim = 2 * H;
        double cs = Math.cos(Math.toRadians(set.lat0));
        float[][] v = new float[n][dim];
        for (int i = 0; i < n; i++)
            for (int a = 1; a <= H; a++) {
                v[i][2 * (a - 1)] = (float) (t.lat[i][a] - set.lat0);
                v[i][2 * (a - 1) + 1] = (float) ((t.lon[i][a] - set.lon0) * cs);
            }
        if (progress != null) progress.accept("Clustering " + t.direction + " tracks (Ward, " + n + " tracks)");
        memoryCheck("Ward clustering", 4.0 * n * n, n);
        // condensed squared distances
        double[] d = new double[(int) ((long) n * (n - 1) / 2)];
        java.util.stream.IntStream.range(0, n).parallel().forEach(i -> {
            float[] vi = v[i];
            for (int j = i + 1; j < n; j++) {
                float[] vj = v[j];
                double s = 0;
                for (int q = 0; q < dim; q++) { double e = vi[q] - vj[q]; s += e * e; }
                d[idx(n, i, j)] = s;
            }
        });
        // nearest-neighbour chain with the Lance-Williams update for Ward (on squared distances)
        int[] size = new int[n];
        Arrays.fill(size, 1);
        boolean[] alive = new boolean[n];
        Arrays.fill(alive, true);
        double[][] merges = new double[n - 1][];      // a, b, height
        int[] chain = new int[n];
        int cl = 0, m = 0;
        while (m < n - 1) {
            if (cl == 0) { int s = 0; while (!alive[s]) s++; chain[cl++] = s; }
            while (true) {
                int x = chain[cl - 1];
                int y = -1;
                double best = Double.MAX_VALUE;
                if (cl > 1) { y = chain[cl - 2]; best = d[idx(n, x, y)]; }
                for (int i = 0; i < n; i++) {
                    if (!alive[i] || i == x) continue;
                    double dd = d[idx(n, x, i)];
                    if (dd < best) { best = dd; y = i; }
                }
                if (cl > 1 && y == chain[cl - 2]) {
                    cl -= 2;
                    // merge x and y into y's slot (keep the lower index)
                    int a = Math.min(x, y), b = Math.max(x, y);
                    merges[m++] = new double[]{a, b, Math.sqrt(best)};
                    int na = size[a], nb = size[b];
                    for (int i = 0; i < n; i++) {
                        if (!alive[i] || i == a || i == b) continue;
                        int ni = size[i];
                        double dai = d[idx(n, a, i)], dbi = d[idx(n, b, i)];
                        d[idx(n, a, i)] = ((ni + na) * dai + (ni + nb) * dbi - ni * best) / (ni + na + nb);
                    }
                    size[a] = na + nb;
                    alive[b] = false;
                    break;
                }
                chain[cl++] = y;
            }
            if (progress != null && m % 500 == 0) progress.accept("Clustering " + t.direction + " tracks: " + m + " / " + (n - 1));
        }
        // apply the n-k lowest merges (scipy sorts merges by height before cutting)
        Integer[] order = new Integer[n - 1];
        for (int i = 0; i < n - 1; i++) order[i] = i;
        final double[][] mg = merges;
        Arrays.sort(order, Comparator.comparingDouble(i -> mg[i][2]));
        int[] parent = new int[n];
        for (int i = 0; i < n; i++) parent[i] = i;
        for (int q = 0; q < n - k; q++) {
            double[] e = merges[order[q]];
            int a = find(parent, (int) e[0]), b = find(parent, (int) e[1]);
            if (a != b) parent[Math.max(a, b)] = Math.min(a, b);
        }
        int[] label = new int[n];
        Map<Integer, Integer> num = new HashMap<>();
        for (int i = 0; i < n; i++) {
            int r = find(parent, i);
            Integer l = num.get(r);
            if (l == null) { l = num.size() + 1; num.put(r, l); }
            label[i] = l;
        }
        return label;
    }

    static int find(int[] p, int i) { while (p[i] != i) { p[i] = p[p[i]]; i = p[i]; } return i; }

    static int idx(int n, int i, int j) {
        if (i > j) { int t = i; i = j; j = t; }
        return (int) ((long) n * i - (long) i * (i + 1) / 2 + (j - i - 1));
    }

    // ------------------------------------------------------------------ cluster and path statistics

    public static class ClusterStat {
        public String direction;
        public int k, n, nAqi, days;
        public double pc, lat72, lon72, d72, mean, above, anom;
        public int[] seasonCounts;
        public double[][] path;     // [age][lat, lon, hgt]
    }

    public List<ClusterStat> clusterStats(Tracks t) {
        List<ClusterStat> out = new ArrayList<>();
        int H = t.nHours;
        for (int k = 1; k <= set.clusters; k++) {
            ClusterStat c = new ClusterStat();
            c.direction = t.direction; c.k = k;
            c.path = new double[H + 1][3];
            c.seasonCounts = new int[nSeasons()];
            List<Double> dist = new ArrayList<>();
            Set<Integer> days = new HashSet<>();
            double sum = 0, anom = 0;
            int nAnom = 0, above = 0;
            for (int i = 0; i < t.n(); i++) {
                if (t.cluster[i] != k) continue;
                c.n++;
                for (int a = 0; a <= H; a++) { c.path[a][0] += t.lat[i][a]; c.path[a][1] += t.lon[i][a]; c.path[a][2] += t.hgt[i][a]; }
                dist.add(t.d72[i]);
                c.seasonCounts[season(t.start[i].getMonthValue())]++;
                double v = aqiOf(t, i);
                if (!Double.isNaN(v)) {
                    c.nAqi++; sum += v; days.add(t.day[i]);
                    if (v > set.high) above++;
                    double an = aqi.anomaly[t.day[i]];
                    if (!Double.isNaN(an)) { anom += an; nAnom++; }
                }
            }
            if (c.n > 0) for (double[] p : c.path) { p[0] /= c.n; p[1] /= c.n; p[2] /= c.n; }
            c.pc = 100.0 * c.n / t.n();
            c.lat72 = c.path[H][0]; c.lon72 = TdumpParser.wrapLon(c.path[H][1]);
            double[] ds = dist.stream().mapToDouble(Double::doubleValue).sorted().toArray();
            c.d72 = quantile(ds, .5);
            c.days = days.size();
            c.mean = c.nAqi == 0 ? Double.NaN : sum / c.nAqi;
            c.above = c.nAqi == 0 ? Double.NaN : 100.0 * above / c.nAqi;
            c.anom = nAnom == 0 ? Double.NaN : anom / nAnom;
            out.add(c);
        }
        return out;
    }

    public static class PathStat {
        public String direction, season;
        public int n, top20, topKnown;
        public double r50, r25, r75, nw, south, west;
    }

    public List<PathStat> pathStats(Tracks t) {
        List<PathStat> out = new ArrayList<>();
        for (int s = -1; s < nSeasons(); s++) {
            PathStat p = new PathStat();
            p.direction = t.direction;
            p.season = s < 0 ? "All" : seasonNames()[s];
            List<Double> d = new ArrayList<>();
            int nw = 0, so = 0, we = 0;
            for (int i = 0; i < t.n(); i++) {
                if (s >= 0 && season(t.start[i].getMonthValue()) != s) continue;
                p.n++;
                if (t.top[i] > 10000) p.top20++;
                if (t.top[i] > 0) p.topKnown++;
                d.add(t.d72[i]);
                if (set.lag <= t.nHours) { if (nw(t, i, set.lag)) nw++; if (south(t, i, set.lag)) so++; }
                if (dLon(t.lon[i][t.nHours]) < 0) we++;
            }
            double[] a = d.stream().mapToDouble(Double::doubleValue).sorted().toArray();
            p.r50 = quantile(a, .5); p.r25 = quantile(a, .25); p.r75 = quantile(a, .75);
            p.nw = p.n == 0 ? Double.NaN : 100.0 * nw / p.n;
            p.south = p.n == 0 ? Double.NaN : 100.0 * so / p.n;
            p.west = p.n == 0 ? Double.NaN : 100.0 * we / p.n;
            out.add(p);
        }
        return out;
    }

    // ------------------------------------------------------------------ cell statistics (PSCF / CWT)

    public static class Cell {
        public double y, x;
        public int n, days, high;
        public double pscf, pscf2, cwt, residual, weight;
        public int weightClass;          // 0 = full weight ... 3 = few endpoints
        public double wpscf() { return pscf * weight; }
        public double wcwt() { return cwt * weight; }
        public double wpscf2() { return pscf2 * weight; }
    }

    /** Class of a cell with n endpoints: 0 above the top limit ... 3 = few endpoints. mean = endpoints per occupied cell of the same cell set. */
    int weightClass(int n, double mean, double top) {
        double u = set.relativeWeights ? mean : 1;
        double[] l = set.weightLimits;
        return n > top * u ? 0 : n > l[1] * u ? 1 : n > l[0] * u ? 2 : 3;
    }

    static double meanCount(List<Cell> cells) {
        double s = 0;
        for (Cell c : cells) s += c.n;
        return cells.isEmpty() ? 0 : s / cells.size();
    }

    /** The top limits compared in Table 7: 20 endpoints or 0.5 x mean below and above the limit in use. */
    double[] topLimits() {
        double t = set.weightLimits[2], d = set.relativeWeights ? .5 : 20;
        return new double[]{Math.max(0, t - d), t, t + d};
    }

    /** What is wrong with the weights, or null. */
    static String weightError(boolean relative, double[] limits, double[] values) {
        for (int i = 0; i < 3; i++) {
            if (!(limits[i] > 0) || Double.isInfinite(limits[i])) return "Every limit must be a number above 0.";
            if (i > 0 && limits[i] <= limits[i - 1]) return "The limits must increase: the largest limit belongs to the full weight, the smallest to the lowest group.";
            if (!relative && limits[i] != Math.rint(limits[i])) return "Endpoint counts must be whole numbers. For limits such as 1.5, choose \"Relative to the mean count\".";
        }
        for (int i = 0; i < 4; i++) {
            if (!(values[i] >= 0 && values[i] <= 1)) return "Every weight must be between 0 and 1.";
            if (i > 0 && values[i] > values[i - 1]) return "A cell with fewer endpoints must not get a higher weight.";
        }
        return null;
    }

    /** The weights in one line, for the README. */
    String weightRule() {
        String m = set.relativeWeights ? " x mean" : "";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 3; i++) b.append(StudyTables.w(set.weightValues[i])).append(" for n > ").append(StudyFigures.fmt0(set.weightLimits[2 - i])).append(m).append(", ");
        return b.append("otherwise ").append(StudyTables.w(set.weightValues[3])).append(set.relativeWeights
                ? " (n = hourly positions in the cell; mean = mean number of positions per occupied cell of the same season and grid)" : " (n = hourly positions in the cell)").toString();
    }

    /** Cell statistics from backward tracks with a verified AQI; season -1 = all days. */
    public List<Cell> cells(int season) { return cells(season, set.cell); }

    /** Cell statistics on a grid of the given cell size (degrees). */
    public List<Cell> cells(int season, double c) {
        Tracks t = back;
        int H = t.nHours;
        Map<Long, double[]> acc = new HashMap<>();      // n, high, very, sumAqi, sumAnom, nAnom
        Map<Long, Set<Integer>> days = new HashMap<>();
        for (int i = 0; i < t.n(); i++) {
            double v = aqiOf(t, i);
            if (Double.isNaN(v)) continue;
            int day = t.day[i];
            if (season >= 0 && season(aqi.date(day).getMonthValue()) != season) continue;
            double an = aqi.anomaly[day];
            for (int a = 1; a <= H; a++) {
                long iy = (long) Math.floor(t.lat[i][a] / c), ix = (long) Math.floor(t.lon[i][a] / c);
                long key = (iy + 100000) * 1000000L + (ix + 100000);
                double[] s = acc.computeIfAbsent(key, kk -> new double[6]);
                s[0]++;
                if (v > set.high) s[1]++;
                if (v > set.veryHigh) s[2]++;
                s[3] += v;
                if (!Double.isNaN(an)) { s[4] += an; s[5]++; }
                days.computeIfAbsent(key, kk -> new HashSet<>()).add(day);
            }
        }
        List<Cell> out = new ArrayList<>();
        for (Map.Entry<Long, double[]> e : acc.entrySet()) {
            long key = e.getKey();
            long iy = key / 1000000L - 100000, ix = key % 1000000L - 100000;
            double[] s = e.getValue();
            Cell q = new Cell();
            q.y = iy * c + c / 2; q.x = ix * c + c / 2;
            q.n = (int) s[0]; q.high = (int) s[1];
            q.days = days.get(key).size();
            q.pscf = s[1] / s[0]; q.pscf2 = s[2] / s[0]; q.cwt = s[3] / s[0];
            q.residual = s[5] == 0 ? Double.NaN : s[4] / s[5];
            out.add(q);
        }
        double mean = meanCount(out);
        for (Cell q : out) { q.weightClass = weightClass(q.n, mean, set.weightLimits[2]); q.weight = set.weightValues[q.weightClass]; }
        out.sort(Comparator.comparingDouble((Cell q) -> q.y).thenComparingDouble(q -> q.x));
        return out;
    }

    public static class CellSummary {
        public String season;
        public int positions, cells, mapped, full, full80;
        public double maxWcwt5, maxWcwt10, maxWpscf, maxCwt;
        public Cell maxCell;
        public int fullAbove80High2;     // mapped full-weight cells with weighted PSCF(>very high) >= 0.80
    }

    public CellSummary summarize(String name, List<Cell> cells) {
        CellSummary s = new CellSummary();
        s.season = name;
        s.maxWcwt5 = s.maxWcwt10 = s.maxWpscf = s.maxCwt = Double.NaN;
        for (Cell c : cells) {
            s.positions += c.n;
            s.cells++;
            if (c.days >= set.minDays) {
                s.mapped++;
                if (c.weightClass == 0) {
                    s.full++;
                    if (c.wpscf() >= .8) s.full80++;
                    if (c.wpscf2() >= .8) s.fullAbove80High2++;
                }
                if (Double.isNaN(s.maxWcwt5) || c.wcwt() > s.maxWcwt5) { s.maxWcwt5 = c.wcwt(); s.maxCell = c; }
                if (Double.isNaN(s.maxWpscf) || c.wpscf() > s.maxWpscf) s.maxWpscf = c.wpscf();
                if (Double.isNaN(s.maxCwt) || c.cwt > s.maxCwt) s.maxCwt = c.cwt;
            }
            if (c.days >= set.minDays2 && (Double.isNaN(s.maxWcwt10) || c.wcwt() > s.maxWcwt10)) s.maxWcwt10 = c.wcwt();
        }
        return s;
    }

    // ------------------------------------------------------------------ daily shares

    /** Daily share of backward arrivals NW of the receptor at the lag (local or UTC day); NaN = no tracks. */
    public double[] dailyShare(int lag, boolean utc) {
        double[] sum = new double[aqi.n], cnt = new double[aqi.n];
        for (int i = 0; i < back.n(); i++) {
            int d = utc ? back.utcDay[i] : back.day[i];
            if (d < 0 || lag > back.nHours) continue;
            cnt[d]++;
            if (nw(back, i, lag)) sum[d]++;
        }
        double[] out = new double[aqi.n];
        for (int d = 0; d < aqi.n; d++) out[d] = cnt[d] == 0 ? Double.NaN : sum[d] / cnt[d];
        return out;
    }

    public int[] dailyLinked() {
        int[] c = new int[aqi.n];
        for (int i = 0; i < back.n(); i++) if (back.day[i] >= 0 && !Double.isNaN(aqi.value[back.day[i]])) c[back.day[i]]++;
        return c;
    }

    // ------------------------------------------------------------------ within-month regression

    public static class Estimate {
        public String label;
        public int n;
        public double crude = Double.NaN, slope, lo, hi;
        public double slope2 = Double.NaN, lo2 = Double.NaN, hi2 = Double.NaN;     // second predictor
        public double r2one = Double.NaN, r2 = Double.NaN, sdWithin = Double.NaN, corr = Double.NaN, vif = Double.NaN;
        public double perQuarter(double v) { return v / 4; }
    }

    /**
     * AQI = a(year-month) + b1 x1 [+ b2 x2] on days where all values are finite, with a circular
     * moving-block bootstrap (blocks of set.block days, wrapping, trimmed to the month length)
     * within each year-month. Slopes are per unit share (divide by four for 25 percentage points).
     */
    public static boolean SEASON_SHARED_DRAWS = true;

    public Estimate withinMonth(String label, double[] y, double[] x1, double[] x2, int season) {
        Estimate e = new Estimate();
        e.label = label;
        // groups of day indexes per year-month (calendar positions, including missing days)
        TreeMap<YearMonth, List<Integer>> groups = new TreeMap<>();
        for (int d = 0; d < aqi.n; d++) {
            LocalDate dt = aqi.date(d);
            if (season >= 0 && season(dt.getMonthValue()) != season) continue;
            groups.computeIfAbsent(YearMonth.from(dt), k -> new ArrayList<>()).add(d);
        }
        boolean two = x2 != null;
        // point estimate
        double[] acc = new double[6];
        for (List<Integer> g : groups.values()) {
            int[] ix = g.stream().mapToInt(Integer::intValue).toArray();
            accumulate(ix, y, x1, x2, acc);
        }
        double[] b = solve(acc, two);
        e.slope = b[0]; e.slope2 = two ? b[1] : Double.NaN;
        for (int d = 0; d < aqi.n; d++) if (ok(d, y, x1, x2) && inSeason(d, season)) e.n++;
        // crude (no month terms) for the one-predictor case
        if (!two) e.crude = crude(y, x1, season);
        // within-month R2, SD and predictor correlation
        withinFit(groups, y, x1, x2, e);
        // bootstrap
        // NumPy default_rng(seed); per month draw R x nb block starts, nb covering a 31-day month,
        // exactly as the original analysis (rng.integers(0, n, (R, 5, 1)) for 7-day blocks)
        NumpyRng rng = new NumpyRng(set.seed);
        int R = set.reps;
        double[][] accR = new double[R][6];
        int nb = (31 + set.block - 1) / set.block;
        // the random draws run over every year-month, so a seasonal model uses the same
        // replicates as the all-days model, restricted to its own months
        TreeMap<YearMonth, List<Integer>> allGroups = new TreeMap<>();
        for (int d = 0; d < aqi.n; d++) allGroups.computeIfAbsent(YearMonth.from(aqi.date(d)), k -> new ArrayList<>()).add(d);
        for (Map.Entry<YearMonth, List<Integer>> en : (SEASON_SHARED_DRAWS ? allGroups : groups).entrySet()) {
            List<Integer> g = en.getValue();
            boolean use = groups.containsKey(en.getKey());
            int n = g.size();
            int[] pos = new int[n];
            for (int r = 0; r < R; r++) {
                int k = 0;
                for (int q = 0; q < nb; q++) {
                    int s = rng.integers(n);
                    for (int j = 0; j < set.block && k < n; j++) pos[k++] = g.get((s + j) % n);
                }
                if (use) accumulate(pos, y, x1, x2, accR[r]);
            }
        }
        double[] s1 = new double[R], s2 = new double[R];
        int m = 0;
        for (int r = 0; r < R; r++) {
            double[] bb = solve(accR[r], two);
            if (Double.isNaN(bb[0])) continue;
            s1[m] = bb[0]; s2[m] = two ? bb[1] : 0; m++;
        }
        s1 = Arrays.copyOf(s1, m); s2 = Arrays.copyOf(s2, m);
        Arrays.sort(s1); Arrays.sort(s2);
        e.lo = quantile(s1, .025); e.hi = quantile(s1, .975);
        if (two) { e.lo2 = quantile(s2, .025); e.hi2 = quantile(s2, .975); }
        return e;
    }

    boolean inSeason(int d, int season) { return season < 0 || season(aqi.date(d).getMonthValue()) == season; }

    static boolean ok(int d, double[] y, double[] x1, double[] x2) {
        return !Double.isNaN(y[d]) && !Double.isNaN(x1[d]) && (x2 == null || !Double.isNaN(x2[d]));
    }

    /** Month-demeaned cross products of one resampled month: Sx1x1, Sx1x2, Sx2x2, Sx1y, Sx2y. */
    static void accumulate(int[] ix, double[] y, double[] x1, double[] x2, double[] acc) {
        double m1 = 0, m2 = 0, my = 0;
        int c = 0;
        for (int d : ix) if (ok(d, y, x1, x2)) { m1 += x1[d]; if (x2 != null) m2 += x2[d]; my += y[d]; c++; }
        if (c == 0) return;
        m1 /= c; m2 /= c; my /= c;
        for (int d : ix) {
            if (!ok(d, y, x1, x2)) continue;
            double a = x1[d] - m1, b = x2 == null ? 0 : x2[d] - m2, v = y[d];
            acc[0] += a * a; acc[1] += a * b; acc[2] += b * b; acc[3] += a * v; acc[4] += b * v;
        }
    }

    static double[] solve(double[] a, boolean two) {
        if (!two) return new double[]{a[0] == 0 ? Double.NaN : a[3] / a[0], Double.NaN};
        double det = a[0] * a[2] - a[1] * a[1];
        if (Math.abs(det) < 1e-12) return new double[]{Double.NaN, Double.NaN};
        return new double[]{(a[2] * a[3] - a[1] * a[4]) / det, (a[0] * a[4] - a[1] * a[3]) / det};
    }

    double crude(double[] y, double[] x, int season) {
        // pandas: cov(x, y) on complete pairs / var(x) where y is present
        double sx = 0, sy = 0; int n = 0;
        for (int d = 0; d < aqi.n; d++) if (inSeason(d, season) && !Double.isNaN(x[d]) && !Double.isNaN(y[d])) { sx += x[d]; sy += y[d]; n++; }
        if (n < 2) return Double.NaN;
        double mx = sx / n, my = sy / n, cxy = 0;
        for (int d = 0; d < aqi.n; d++) if (inSeason(d, season) && !Double.isNaN(x[d]) && !Double.isNaN(y[d])) cxy += (x[d] - mx) * (y[d] - my);
        cxy /= n - 1;
        double s = 0; int m = 0;
        for (int d = 0; d < aqi.n; d++) if (inSeason(d, season) && !Double.isNaN(y[d]) && !Double.isNaN(x[d])) { s += x[d]; m++; }
        double mm = s / m, v = 0;
        for (int d = 0; d < aqi.n; d++) if (inSeason(d, season) && !Double.isNaN(y[d]) && !Double.isNaN(x[d])) v += (x[d] - mm) * (x[d] - mm);
        v /= m - 1;
        return cxy / v;
    }

    void withinFit(TreeMap<YearMonth, List<Integer>> groups, double[] y, double[] x1, double[] x2, Estimate e) {
        List<double[]> rows = new ArrayList<>();     // demeaned y, x1, x2
        for (List<Integer> g : groups.values()) {
            double m1 = 0, m2 = 0, my = 0; int c = 0;
            for (int d : g) if (ok(d, y, x1, x2)) { m1 += x1[d]; if (x2 != null) m2 += x2[d]; my += y[d]; c++; }
            if (c == 0) continue;
            m1 /= c; m2 /= c; my /= c;
            for (int d : g) if (ok(d, y, x1, x2)) rows.add(new double[]{y[d] - my, x1[d] - m1, x2 == null ? 0 : x2[d] - m2});
        }
        double syy = 0, s11 = 0, s12 = 0, s22 = 0, s1y = 0, s2y = 0;
        for (double[] r : rows) { syy += r[0] * r[0]; s11 += r[1] * r[1]; s12 += r[1] * r[2]; s22 += r[2] * r[2]; s1y += r[1] * r[0]; s2y += r[2] * r[0]; }
        int dof = rows.size() - groups.size();
        e.sdWithin = Math.sqrt(syy / Math.max(1, rows.size() - 1));
        double b1 = s1y / s11;
        e.r2one = 1 - (syy - b1 * s1y) / syy;
        if (x2 != null) {
            double[] b = solve(new double[]{s11, s12, s22, s1y, s2y}, true);
            e.r2 = 1 - (syy - b[0] * s1y - b[1] * s2y) / syy;
            e.corr = s12 / Math.sqrt(s11 * s22);
            e.vif = 1 / (1 - e.corr * e.corr);
        }
    }

    /** Raw Pearson correlation of two daily series over days where both and y are finite. */
    public double rawCorr(double[] y, double[] a, double[] b) {
        double sa = 0, sb = 0; int n = 0;
        for (int d = 0; d < aqi.n; d++) if (ok(d, y, a, b)) { sa += a[d]; sb += b[d]; n++; }
        double ma = sa / n, mb = sb / n, cab = 0, caa = 0, cbb = 0;
        for (int d = 0; d < aqi.n; d++) if (ok(d, y, a, b)) { cab += (a[d] - ma) * (b[d] - mb); caa += (a[d] - ma) * (a[d] - ma); cbb += (b[d] - mb) * (b[d] - mb); }
        return cab / Math.sqrt(caa * cbb);
    }

    // ------------------------------------------------------------------ dispersion (cdump)

    public static class Run {
        public String experiment, direction;    // daily / monthly
        public LocalDate anchor;               // start date (daily) or first day of the named month
        public int periods, season;
        public double r50, r90, within, beyond, north, south, west, east;
        public String file;
    }

    public static class Footprint {
        public String experiment, direction, season;
        public int runs, periods;
        public double[][] field, share;        // [lat][lon], share in % summing to 100
        public double r50, r90, within, beyond, north, south, west, east;
    }

    public List<Run> runs = new ArrayList<>();
    public Map<String, Footprint> footprints = new LinkedHashMap<>();   // "daily|backward|0" ... season -1 = all
    public double[] gridLat, gridLon, area;
    private double[] sortDist;
    private int[] sortIdx;
    private double[][] dist;
    private int iy0, ix0;

    public static String fpKey(String exp, String dir, int season) { return exp + "|" + dir + "|" + season; }

    /** Read all cdumps under the folders; daily (<= 4 days) and monthly (>= 25 days) runs are kept apart. */
    public void readDispersion(List<File> roots, Consumer<String> progress, List<String> problems) throws IOException {
        List<File> files = new ArrayList<>();
        for (File r : roots) {
            if (r.isFile()) { files.add(r); continue; }
            if (!r.isDirectory()) continue;
            Files.walkFileTree(r.toPath(), EnumSet.noneOf(FileVisitOption.class), 9, new SimpleFileVisitor<Path>() {
                @Override
                public FileVisitResult visitFile(Path p, BasicFileAttributes a) {
                    File f = p.toFile();
                    if (a.isRegularFile() && f.getName().toLowerCase(Locale.ROOT).startsWith("cdump") && f.length() > 200) files.add(f);
                    return FileVisitResult.CONTINUE;
                }
            });
        }
        files.sort(Comparator.comparing(File::getPath));
        Map<String, double[][]> sums = new HashMap<>();
        Map<String, int[]> counts = new HashMap<>();      // runs, periods
        int k = 0;
        for (File f : files) {
            if (progress != null && (++k % 50 == 0)) progress.accept("Concentration files " + k + " / " + files.size());
            CdumpReader.Cdump c;
            try { c = CdumpReader.read(f); } catch (Exception e) { problems.add(f.getName() + ": " + e.getMessage()); continue; }
            if (c.periods.isEmpty()) { problems.add(f.getName() + ": no sampling periods"); continue; }
            if (gridLat == null) setGrid(c);
            else if (c.nlat != gridLat.length || c.nlon != gridLon.length || Math.abs(c.lat1 - gridLat[0]) > 1e-4 || Math.abs(c.lon1 - gridLon[0]) > 1e-4) {
                problems.add(f.getName() + ": different grid, skipped"); continue;
            }
            double[][] g = new double[c.nlat][c.nlon];
            String key = c.pollutants[0] + "|0";
            for (CdumpReader.Period p : c.periods) {
                float[][] a = p.grids.get(key);
                if (a == null) continue;
                for (int j = 0; j < c.nlat; j++) for (int i = 0; i < c.nlon; i++) g[j][i] += a[j][i];
            }
            long hours = CdumpLoader.totalHours(c);
            String exp = hours >= 600 ? "monthly" : hours <= 96 ? "daily" : "other";
            Run r = new Run();
            r.experiment = exp;
            r.direction = c.backward() ? "backward" : "forward";
            int[] ym = CdumpLoader.runMonth(c);
            r.anchor = exp.equals("monthly") ? LocalDate.of(ym[0], ym[1], 1)
                    : LocalDate.of(c.runStart[0], c.runStart[1], c.runStart[2]);
            r.periods = c.periods.size();
            r.season = season(r.anchor.getMonthValue());
            r.file = f.getName();
            double[] m = metrics(g);
            r.r50 = m[0]; r.r90 = m[1]; r.within = m[2]; r.beyond = m[3]; r.north = m[4]; r.south = m[5]; r.west = m[6]; r.east = m[7];
            runs.add(r);
            for (int s : new int[]{r.season, -1}) {
                String fk = fpKey(exp, r.direction, s);
                double[][] acc = sums.computeIfAbsent(fk, x -> new double[gridLat.length][gridLon.length]);
                for (int j = 0; j < g.length; j++) for (int i = 0; i < g[0].length; i++) acc[j][i] += g[j][i];
                int[] cn = counts.computeIfAbsent(fk, x -> new int[2]);
                cn[0]++; cn[1] += r.periods;
            }
        }
        runs.sort(Comparator.comparing((Run r) -> r.experiment).thenComparing(r -> r.anchor).thenComparing(r -> r.direction));
        for (Map.Entry<String, double[][]> e : sums.entrySet()) {
            String[] p = e.getKey().split("\\|");
            Footprint fp = new Footprint();
            fp.experiment = p[0]; fp.direction = p[1];
            int s = Integer.parseInt(p[2]);
            fp.season = s < 0 ? "All" : seasonNames()[s];
            int[] cn = counts.get(e.getKey());
            fp.runs = cn[0]; fp.periods = cn[1];
            fp.field = e.getValue();
            for (double[] row : fp.field) for (int i = 0; i < row.length; i++) row[i] /= cn[1];
            fp.share = shares(fp.field);
            double[] m = metrics(fp.field);
            fp.r50 = m[0]; fp.r90 = m[1]; fp.within = m[2]; fp.beyond = m[3]; fp.north = m[4]; fp.south = m[5]; fp.west = m[6]; fp.east = m[7];
            footprints.put(e.getKey(), fp);
        }
    }

    void setGrid(CdumpReader.Cdump c) {
        int ny = c.nlat, nx = c.nlon;
        gridLat = new double[ny]; gridLon = new double[nx];
        for (int j = 0; j < ny; j++) gridLat[j] = c.lat1 + j * c.dlat;
        for (int i = 0; i < nx; i++) gridLon[i] = c.lon1 + i * c.dlon;
        double R = 6371.0088;
        area = new double[ny];
        for (int j = 0; j < ny; j++)
            area[j] = R * R * Math.toRadians(c.dlon) * (Math.sin(Math.toRadians(gridLat[j] + c.dlat / 2)) - Math.sin(Math.toRadians(gridLat[j] - c.dlat / 2)));
        double la0 = Math.toRadians(set.lat0);
        dist = new double[ny][nx];
        List<double[]> all = new ArrayList<>();
        for (int j = 0; j < ny; j++)
            for (int i = 0; i < nx; i++) {
                double rl = Math.toRadians(gridLat[j] - set.lat0), rn = Math.toRadians(gridLon[i] - set.lon0);
                double a = Math.sin(rl / 2) * Math.sin(rl / 2) + Math.cos(la0) * Math.cos(Math.toRadians(gridLat[j])) * Math.sin(rn / 2) * Math.sin(rn / 2);
                dist[j][i] = 2 * R * Math.asin(Math.sqrt(a));
                all.add(new double[]{dist[j][i], j * nx + i});
            }
        all.sort(Comparator.comparingDouble(a -> a[0]));     // stable, like numpy argsort on ties? (quicksort is not)
        sortDist = new double[all.size()]; sortIdx = new int[all.size()];
        for (int q = 0; q < all.size(); q++) { sortDist[q] = all.get(q)[0]; sortIdx[q] = (int) all.get(q)[1]; }
        // receptor row / column
        iy0 = 0; ix0 = 0;
        for (int j = 0; j < ny; j++) if (Math.abs(gridLat[j] - set.lat0) < Math.abs(gridLat[iy0] - set.lat0)) iy0 = j;
        for (int i = 0; i < nx; i++) if (Math.abs(gridLon[i] - set.lon0) < Math.abs(gridLon[ix0] - set.lon0)) ix0 = i;
    }

    public double[][] shares(double[][] g) {
        double tot = 0;
        for (int j = 0; j < g.length; j++) for (int i = 0; i < g[0].length; i++) tot += g[j][i] * area[j];
        double[][] s = new double[g.length][g[0].length];
        if (tot > 0) for (int j = 0; j < g.length; j++) for (int i = 0; i < g[0].length; i++) s[j][i] = 100 * g[j][i] * area[j] / tot;
        return s;
    }

    /** r50, r90 (km), % within localKm, % beyond farKm, % north, south, west, east (strict). */
    double[] metrics(double[][] g) {
        double[][] w = shares(g);
        int nx = g[0].length;
        double cum = 0, r50 = Double.NaN, r90 = Double.NaN;
        for (int q = 0; q < sortIdx.length; q++) {
            int j = sortIdx[q] / nx, i = sortIdx[q] % nx;
            cum += w[j][i] / 100;
            if (Double.isNaN(r50) && cum >= .5) r50 = sortDist[q];
            if (Double.isNaN(r90) && cum >= .9) { r90 = sortDist[q]; break; }
        }
        double within = 0, beyond = 0, no = 0, so = 0, we = 0, ea = 0;
        for (int j = 0; j < g.length; j++)
            for (int i = 0; i < nx; i++) {
                double v = w[j][i];
                if (dist[j][i] <= set.localKm) within += v;
                if (dist[j][i] > set.farKm) beyond += v;
                if (j > iy0) no += v;
                if (j < iy0) so += v;
                if (i < ix0) we += v;
                if (i > ix0) ea += v;
            }
        return new double[]{r50, r90, within, beyond, no, so, we, ea};
    }

    /** Daily local-retention index (share within localKm, 0-1) of the daily backward run anchored on each date. */
    public double[] dailyRetention() {
        double[] r = new double[aqi.n];
        Arrays.fill(r, Double.NaN);
        for (Run run : runs) {
            if (!run.experiment.equals("daily") || !run.direction.equals("backward")) continue;
            int d = aqi.index(run.anchor);
            if (d >= 0) r[d] = run.within / 100;
        }
        return r;
    }


    // ------------------------------------------------------------------ sensitivity (paper Section 11, Tables 6-9, S1, S2)


    public static class SensSeason {
        public String season;
        public double[] gridPeak = new double[3];      // 0.25, 0.5, 1 degree (main weights, >= minDays)
        public int[] gridMapped = new int[3];
        public double[] cutPeak = new double[3];       // top limits of topLimits()
        public Cell[] cutCell = new Cell[3];
        public double cwtOnly; public Cell cwtOnlyCell;
        public int mapped5, mapped10; public double peak5, peak10;
        public int[] yearDays; public double[] yearMean;   // per calendar year of the series
        public int[] weightCounts = new int[4];        // mapped cells in each weight class
        public int allHours, mappedHours, fullHours;
        public double gridRange() { double a = 1e9, b = -1e9; for (double v : gridPeak) { a = Math.min(a, v); b = Math.max(b, v); } return b - a; }
        public double change10() { return 100 * (peak10 - peak5) / peak5; }
    }

    /** Calendar years of the AQI series. */
    public int[] years() {
        int a = aqi.first.getYear(), b = aqi.date(aqi.n - 1).getYear();
        int[] y = new int[b - a + 1];
        for (int i = 0; i < y.length; i++) y[i] = a + i;
        return y;
    }
    /** "2024\u20132025", or one year. */
    public String yearSpan() { int[] y = years(); return y.length == 1 ? "" + y[0] : y[0] + "\u2013" + y[y.length - 1]; }

    public static final double[] SENS_GRIDS = {0.25, 0.5, 1.0};
    public List<SensSeason> sensitivity = new ArrayList<>();
    /** Days with every arrival NW at the lag and days with none: count and mean AQI. */
    public int daysAllNw, daysNoNw; public double meanAllNw = Double.NaN, meanNoNw = Double.NaN;
    /** Direction estimate with other retention measures: share within 500 km, R50. */
    public Estimate retention500, retentionR50;
    public int linkedArrivals;

    void computeSensitivity() {
        sensitivity.clear();
        for (int s = 0; s < nSeasons(); s++) {
            SensSeason r = new SensSeason();
            r.season = seasonNames()[s];
            for (int g = 0; g < 3; g++) {
                List<Cell> cl = Math.abs(SENS_GRIDS[g] - set.cell) < 1e-9 ? seasonCells.get(s) : cells(s, SENS_GRIDS[g]);
                double mx = Double.NaN; int m = 0;
                for (Cell c : cl) if (c.days >= set.minDays) { m++; if (Double.isNaN(mx) || c.wcwt() > mx) mx = c.wcwt(); }
                r.gridPeak[g] = mx; r.gridMapped[g] = m;
            }
            List<Cell> main = seasonCells.get(s);
            double mean = meanCount(main);
            double[] tops = topLimits();
            r.cwtOnly = Double.NaN; r.peak5 = r.peak10 = Double.NaN;
            for (int k = 0; k < 3; k++) r.cutPeak[k] = Double.NaN;
            for (Cell c : main) {
                r.allHours += c.n;
                if (c.days >= set.minDays) {
                    r.mapped5++; r.mappedHours += c.n;
                    r.weightCounts[c.weightClass]++;
                    if (c.weightClass == 0) r.fullHours += c.n;
                    if (Double.isNaN(r.peak5) || c.wcwt() > r.peak5) r.peak5 = c.wcwt();
                    for (int k = 0; k < 3; k++) {
                        double v = c.cwt * set.weightValues[weightClass(c.n, mean, tops[k])];
                        if (Double.isNaN(r.cutPeak[k]) || v > r.cutPeak[k]) { r.cutPeak[k] = v; r.cutCell[k] = c; }
                    }
                    if (Double.isNaN(r.cwtOnly) || c.cwt > r.cwtOnly) { r.cwtOnly = c.cwt; r.cwtOnlyCell = c; }
                }
                if (c.days >= set.minDays2) { r.mapped10++; if (Double.isNaN(r.peak10) || c.wcwt() > r.peak10) r.peak10 = c.wcwt(); }
            }
            int y0 = aqi.first.getYear(), ny = years().length;
            r.yearDays = new int[ny]; r.yearMean = new double[ny];
            for (int d = 0; d < aqi.n; d++) {
                if (Double.isNaN(aqi.value[d])) continue;
                LocalDate dt = aqi.date(d);
                if (season(dt.getMonthValue()) != s) continue;
                r.yearDays[dt.getYear() - y0]++; r.yearMean[dt.getYear() - y0] += aqi.value[d];
            }
            for (int q = 0; q < ny; q++) r.yearMean[q] = r.yearDays[q] == 0 ? Double.NaN : r.yearMean[q] / r.yearDays[q];
            sensitivity.add(r);
        }
        // all-NW and no-NW days
        daysAllNw = daysNoNw = 0; double a = 0, b = 0;
        if (nwShare != null) for (int d = 0; d < aqi.n; d++) {
            if (Double.isNaN(aqi.value[d]) || Double.isNaN(nwShare[d])) continue;
            if (nwShare[d] == 1) { daysAllNw++; a += aqi.value[d]; } else if (nwShare[d] == 0) { daysNoNw++; b += aqi.value[d]; }
        }
        meanAllNw = daysAllNw == 0 ? Double.NaN : a / daysAllNw;
        meanNoNw = daysNoNw == 0 ? Double.NaN : b / daysNoNw;
        linkedArrivals = 0;
        for (int i = 0; i < back.n(); i++) if (!Double.isNaN(aqiOf(back, i))) linkedArrivals++;
    }

    /** Daily backward-run measure: 0 = share within localKm, 1 = share within farKm, 2 = R50 (km). */
    public double[] dailyRunMeasure(int which) {
        double[] r = new double[aqi.n];
        Arrays.fill(r, Double.NaN);
        for (Run run : runs) {
            if (!run.experiment.equals("daily") || !run.direction.equals("backward")) continue;
            int d = aqi.index(run.anchor);
            if (d >= 0) r[d] = which == 0 ? run.within / 100 : which == 1 ? 1 - run.beyond / 100 : run.r50;
        }
        return r;
    }

    // ------------------------------------------------------------------ results

    public List<ClusterStat> backClusters, fwdClusters;
    public List<PathStat> backPaths, fwdPaths;
    public List<List<Cell>> seasonCells;          // index = season, last = all
    public List<CellSummary> cellSummaries;
    public List<Estimate> contrasts = new ArrayList<>();
    public List<Estimate> retention = new ArrayList<>();        // all days direction only, both, then per season
    public double[] nwShare, retentionIndex;
    public double retentionCorrRaw = Double.NaN;
    public List<String> log = new ArrayList<>();

    /** Notes about the run shown to the user (e.g. which clustering method was used). */
    public List<String> notes = new ArrayList<>();
    public String clusterMethodUsed = "";

    /** Cluster with HYSPLIT's cluster.exe (default) or Ward; falls back to Ward if HYSPLIT cannot be run. */
    int[] clusterTracks(Tracks t, Consumer<String> progress) {
        if (set.clusterMethod == 0) {
            int n = t.n(), H = t.nHours;
            double[][] la = new double[n][H], lo = new double[n][H];
            for (int i = 0; i < n; i++) for (int h = 0; h < H; h++) { la[i][h] = t.lat[i][h + 1]; lo[i][h] = t.lon[i][h + 1]; }
            HysplitMethod.Result r = HysplitMethod.run(la, lo, progress);
            if (t.direction.equals("backward")) backHysplit = r; else fwdHysplit = r;
            clusterMethodUsed = "the HYSPLIT clustering method";
            return r.labels(set.clusters);
        }
        if (set.clusterMethod == 2) {
            try {
                List<HysplitCluster.Item> items = new ArrayList<>();
                for (int i = 0; i < t.n(); i++) {
                    if (t.src == null || t.src[i] == null) throw new IOException("track files unknown");
                    LocalDateTime d = t.start[i];
                    items.add(new HysplitCluster.Item(t.src[i], t.srcIdx[i],
                            ((((long) d.getYear() * 13 + d.getMonthValue()) * 32 + d.getDayOfMonth()) * 25 + d.getHour())));
                }
                int[] c = HysplitCluster.run(items, set.clusters, t.nHours, progress);
                int left = 0;
                for (int v : c) if (v <= 0) left++;
                if (left > 0) notes.add("HYSPLIT left " + left + " " + t.direction + " tracks unclustered (cluster 0).");
                clusterMethodUsed = "HYSPLIT cluster.exe";
                return c;
            } catch (Exception ex) {
                notes.add("HYSPLIT cluster.exe could not run (" + ex.getMessage() + "); Ward clustering was used instead.");
            }
        }
        clusterMethodUsed = "Ward";
        return ward(t, set.clusters, progress);
    }

    /** Groups from the other method (HYSPLIT method when Ward is the main method, else Ward) for Table S6. */
    public List<ClusterStat> backCompare, fwdCompare;
    public String compareMethod = "";

    List<ClusterStat> compareClusters(Tracks t, Consumer<String> progress) {
        if (!set.hysplitCompare || set.clusterMethod == 2) return null;
        int[] main = t.cluster;
        int keep = set.clusterMethod;
        try {
            set.clusterMethod = keep == 1 ? 0 : 1;
            if (progress != null) progress.accept("Comparison clustering (" + (keep == 1 ? "HYSPLIT method" : "Ward") + "), " + t.direction);
            String used = clusterMethodUsed;
            HysplitMethod.Result hb = backHysplit, hf = fwdHysplit;
            t.cluster = clusterTracks(t, progress);
            compareMethod = clusterMethodUsed;
            clusterMethodUsed = used;
            if (keep == 1) { backHysplit = hb; fwdHysplit = hf; }
            t.clusterCompare = t.cluster;
            return clusterStats(t);
        } finally {
            set.clusterMethod = keep;
            t.cluster = main;
        }
    }

    /** Full HYSPLIT merge history (for the change-in-TSV plot), when the HYSPLIT method was used. */
    public HysplitMethod.Result backHysplit, fwdHysplit;

    /** Median start point of the trajectories {lat, lon}, or null without trajectories. */
    static double[] startPoint(Tracks t) {
        if (t == null || t.n() == 0) return null;
        double[] la = new double[t.n()], lo = new double[t.n()];
        for (int i = 0; i < la.length; i++) {
            la[i] = t.lat[i][0];
            lo[i] = TdumpParser.wrapLon(t.lon[i][0] - t.lon[0][0]);      // relative to the first, so the date line does not matter
        }
        Arrays.sort(la); Arrays.sort(lo);
        return new double[]{Math.round(quantile(la, .5) * 1e4) / 1e4, Math.round(TdumpParser.wrapLon(quantile(lo, .5) + t.lon[0][0]) * 1e4) / 1e4};
    }

    /** The median start point if it is more than 25 km from the receptor in the settings, else null. */
    static double[] wrongReceptor(Settings s, Tracks t) {
        double[] p = startPoint(t);
        return p != null && SeasonalReport.haversineKm(s.lat0, s.lon0, p[0], p[1]) > 25 ? p : null;
    }

    static String receptorNote(Settings s, Tracks t) {
        double[] p = wrongReceptor(s, t);
        if (p == null) return null;
        return String.format(Locale.ROOT, "CHECK THE RECEPTOR: the %s trajectories start at %.3f, %.3f, but the receptor in Inputs & Settings is %.3f, %.3f (%,.0f km away). "
                + "Distances, sectors and maps are wrong until you correct it.", t.direction, p[0], p[1], s.lat0, s.lon0, SeasonalReport.haversineKm(s.lat0, s.lon0, p[0], p[1]));
    }

    /** The UTC offset should be near longitude / 15; more than 2 h apart is reported. The longitude is that of the trajectories, if there are any. */
    static String utcNote(Settings s, Tracks t) {
        double[] p = startPoint(t);
        double lon = p == null ? s.lon0 : p[1];
        int sun = (int) Math.round(lon / 15), d = Math.abs(s.utcOffset - sun) % 24;
        if (Math.min(d, 24 - d) <= 2) return null;
        return String.format(Locale.ROOT, "CHECK THE LOCAL TIME: the settings use UTC%+d, but at longitude %.1f the local time is near UTC%+d. The arrivals may be linked to the wrong day.", s.utcOffset, lon, sun);
    }

    /** What was left out while reading, in plain words. */
    static void readNotes(Tracks t, List<String> notes) {
        if (t.sameStart > 0) notes.add(String.format(Locale.ROOT, "%,d %s trajectories start at the same time as another one (for example other heights). The study uses one per start time, the first in the file.", t.sameStart, t.direction));
        if (!t.skipped.isEmpty()) notes.add(String.format(Locale.ROOT, "%,d %s files were left out: %s%s", t.skipped.size(), t.direction, String.join("; ", t.skipped.subList(0, Math.min(3, t.skipped.size()))), t.skipped.size() > 3 ? "; ..." : ""));
    }

    /** PSCF counts days above the high limit; reported if fewer than 1 % of the days are above it. */
    static String limitNote(Settings s, Aqi a) {
        if (a == null) return null;
        double max = Double.NaN;
        int n = 0, above = 0;
        for (double v : a.value) if (!Double.isNaN(v)) { n++; if (v > s.high) above++; if (!(v <= max)) max = v; }
        if (n == 0 || above >= 0.01 * n) return null;
        Quantity q = quantity(s);
        String limit = q.with(StudyFigures.fmt0(s.high));
        if (above == 0) return "No day is above the high limit (" + limit + "); the highest value is " + q.value(max) + ". PSCF is therefore 0 everywhere. Lower the high limit in Inputs & Settings.";
        return String.format(Locale.ROOT, "Only %d of %,d days (%.1f %%) %s above the high limit (%s). The limits probably do not suit %s: PSCF needs more such days. Change them in Inputs & Settings.",
                above, n, 100.0 * above / n, above == 1 ? "is" : "are", limit, q.name);
    }

    /** Meteorological data named in a tdump file header, e.g. GDAS1. */
    static List<String> metModels(File f) {
        List<String> out = new ArrayList<>();
        try (BufferedReader r = Files.newBufferedReader(f.toPath(), StandardCharsets.ISO_8859_1)) {
            int k = Integer.parseInt(r.readLine().trim().split("\\s+")[0]);
            for (int i = 0; i < k; i++) { String m = r.readLine().trim().split("\\s+")[0]; if (!out.contains(m)) out.add(m); }
        } catch (Exception ignored) { }
        return out;
    }

    /** Run every analysis whose inputs are present. */
    public void compute(Consumer<String> progress) {
        { String d0 = set.direction == null ? "NW" : set.direction.trim().toUpperCase(Locale.ROOT);
          dirUsed = d0.equals("AUTO") ? "NW" : SECTORS[sectorIndex(d0)]; }
        if (aqi != null) computeAqi();
        if (back != null && back.n() > 0) {
            prepareTracks(back);
            if (progress != null) progress.accept("Clustering backward tracks");
            back.cluster = clusterTracks(back, progress);
            backClusters = clusterStats(back);
            backPaths = pathStats(back);
            backCompare = compareClusters(back, progress);
        }
        if (fwd != null && fwd.n() > 0) {
            prepareTracks(fwd);
            if (progress != null) progress.accept("Clustering forward tracks");
            fwd.cluster = clusterTracks(fwd, progress);
            fwdClusters = clusterStats(fwd);
            fwdPaths = pathStats(fwd);
            fwdCompare = compareClusters(fwd, progress);
        }
        if (aqi != null && back != null && back.n() > 0) {
            if (progress != null) progress.accept("Cell statistics (WPSCF, WCWT)");
            seasonCells = new ArrayList<>();
            cellSummaries = new ArrayList<>();
            for (int s = 0; s < nSeasons(); s++) {
                List<Cell> c = cells(s);
                seasonCells.add(c);
                cellSummaries.add(summarize(seasonNames()[s], c));
            }
            List<Cell> all = cells(-1);
            seasonCells.add(all);
            cellSummaries.add(summarize("All", all));
            resolveDirection(all);
            if (quadrantCwt != null) {                      // AUTO: path tables use the resolved sector
                if (backPaths != null) backPaths = pathStats(back);
                if (fwdPaths != null && fwd != null) fwdPaths = pathStats(fwd);
            }
            if (progress != null) progress.accept("Within-month regression and block bootstrap");
            nwShare = dailyShare(set.lag, false);
            contrasts.clear();
            int[] lags = {set.lag, 24, 72};
            String[] names = {set.lag + " h \u00b7 primary", "24 h", "72 h"};
            for (int q = 0; q < 3; q++) {
                if (lags[q] > back.nHours || (q > 0 && lags[q] == set.lag)) continue;
                contrasts.add(withinMonth(names[q], aqi.value, q == 0 ? nwShare : dailyShare(lags[q], false), null, -1));
            }
            contrasts.add(withinMonth(set.lag + " h \u00b7 UTC dates", aqi.value, dailyShare(set.lag, true), null, -1));
            contrasts.add(withinMonth(set.lag + " h \u00b7 all reports", aqi.archive, nwShare, null, -1));
            if (progress != null) progress.accept("Sensitivity analysis");
            computeSensitivity();
        }
        if (aqi != null && back != null && !runs.isEmpty()) {
            retentionIndex = dailyRetention();
            boolean any = false;
            for (double v : retentionIndex) if (!Double.isNaN(v)) { any = true; break; }
            if (any) {
                if (progress != null) progress.accept("Transport direction and local retention");
                retention.clear();
                // same days for both models: verified AQI with a share and a retention value
                double[] y = aqi.value.clone();
                for (int d = 0; d < aqi.n; d++) if (Double.isNaN(nwShare[d]) || Double.isNaN(retentionIndex[d])) y[d] = Double.NaN;
                retention.add(withinMonth("All days, direction only", y, nwShare, null, -1));
                retention.add(withinMonth("All days, both predictors", y, nwShare, retentionIndex, -1));
                for (int s = 0; s < nSeasons(); s++) retention.add(withinMonth(seasonNames()[s], y, nwShare, retentionIndex, s));
                retentionCorrRaw = rawCorr(y, nwShare, retentionIndex);
                // x.corr and x.vif stay the within-month (month-demeaned) values, as in the paper
                double[] y5 = y.clone(), w5 = dailyRunMeasure(1), rr = dailyRunMeasure(2);
                retention500 = withinMonth("Share within " + (int) set.farKm + " km", y5, nwShare, w5, -1);
                retentionR50 = withinMonth("R50", y5, nwShare, rr, -1);
            }
        }
    }
}
