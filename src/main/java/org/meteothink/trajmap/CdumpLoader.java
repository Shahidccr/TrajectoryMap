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

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.List;

/** Combines one or many HYSPLIT cdump files into one map layer (mean / sum / maximum), with a settings dialog. */
public class CdumpLoader {

    public static class Options {
        public String pollutant;
        public int level;            // level index in the first file
        public int levelM = -1;      // that level in metres (-1 = use the index)
        public int period = -1;      // -1 = all periods
        public int season = -1;      // -1 = all files; else season of the 3-season Bangladesh scheme
        public int combine = 0;      // 0 mean, 1 sum, 2 maximum
        public boolean log = true;
    }

    public static final String[] COMBINE = {"Mean of all selected periods", "Sum (total exposure)", "Maximum"};

    /** Reads every file; unreadable files are reported in errors and left out. */
    public static List<CdumpReader.Cdump> readAll(List<File> files, List<String> errors) {
        List<CdumpReader.Cdump> out = new ArrayList<>();
        for (File f : files) {
            try {
                CdumpReader.Cdump c = CdumpReader.read(f);
                if (c.periods.isEmpty()) { errors.add(f.getName() + ": no output periods (empty run)"); continue; }
                out.add(c);
            } catch (Exception e) {
                errors.add(f.getName() + ": " + e.getMessage());
            }
        }
        out.sort(Comparator.comparingLong(c -> CdumpReader.Cdump.key(new int[]{c.runStart[0], c.runStart[1], c.runStart[2], c.runStart[3]})));
        return out;
    }

    private static LocalDateTime t(int[] a) { return LocalDateTime.of(a[0], a[1], a[2], a[3], Math.max(0, Math.min(59, a.length > 4 ? a[4] : 0))); }

    /** "Period 1: 0-24 h before arrival" etc., from the first file. */
    static String periodLabel(CdumpReader.Cdump c, int k) {
        CdumpReader.Period p = c.periods.get(k);
        LocalDateTime r = LocalDateTime.of(c.runStart[0], c.runStart[1], c.runStart[2], c.runStart[3], 0);
        long a = Math.abs(ChronoUnit.HOURS.between(r, t(p.start))), b = Math.abs(ChronoUnit.HOURS.between(r, t(p.stop)));
        return "Period " + (k + 1) + ": " + Math.min(a, b) + "-" + Math.max(a, b) + " h " + (c.backward() ? "before arrival" : "after release");
    }

    /** Settings dialog; null if cancelled. */
    public static Options dialog(Component parent, List<CdumpReader.Cdump> list, Options prev) {
        CdumpReader.Cdump c0 = list.get(0);
        Set<String> pols = new LinkedHashSet<>();
        int maxPer = 0;
        int back = 0;
        for (CdumpReader.Cdump c : list) {
            pols.addAll(Arrays.asList(c.pollutants));
            maxPer = Math.max(maxPer, c.periods.size());
            if (c.backward()) back++;
        }
        JComboBox<String> polBox = new JComboBox<>(pols.toArray(new String[0]));
        String[] lv = new String[c0.levels.length];
        for (int i = 0; i < lv.length; i++) lv[i] = c0.levels[i] == 0 ? "0 m (deposition)" : c0.levels[i] + " m AGL";
        JComboBox<String> levBox = new JComboBox<>(lv);
        String[] per = new String[maxPer + 1];
        per[0] = "All periods";
        CdumpReader.Cdump longest = c0;
        for (CdumpReader.Cdump c : list) if (c.periods.size() > longest.periods.size()) longest = c;
        for (int k = 0; k < maxPer; k++) per[k + 1] = periodLabel(longest, k);
        JComboBox<String> perBox = new JComboBox<>(per);
        String[] sn = SeasonalReport.seasonNames(0);
        String[] seas = new String[sn.length + 1];
        seas[0] = "All files";
        System.arraycopy(sn, 0, seas, 1, sn.length);
        JComboBox<String> seaBox = new JComboBox<>(seas);
        JComboBox<String> comBox = new JComboBox<>(COMBINE);
        JCheckBox logBox = new JCheckBox("Log scale colours (recommended: concentrations span many orders of magnitude)", true);
        if (prev != null) {
            polBox.setSelectedItem(prev.pollutant);
            levBox.setSelectedIndex(Math.min(prev.level, lv.length - 1));
            perBox.setSelectedIndex(Math.min(prev.period + 1, per.length - 1));
            seaBox.setSelectedIndex(prev.season + 1);
            comBox.setSelectedIndex(prev.combine);
            logBox.setSelected(prev.log);
        }
        JLabel count = new JLabel();
        Runnable upd = () -> {
            int s = seaBox.getSelectedIndex() - 1, n = 0;
            int[] mp = SeasonalReport.monthMap(0);
            for (CdumpReader.Cdump c : list) if (s < 0 || mp[runMonth(c)[1] - 1] == s) n++;
            count.setText(n + " of " + list.size() + " files will be used");
        };
        seaBox.addActionListener(e -> upd.run());
        upd.run();

        JPanel p = new JPanel(new GridBagLayout());
        GridBagConstraints g = new GridBagConstraints();
        g.anchor = GridBagConstraints.WEST; g.insets = new Insets(3, 4, 3, 4); g.fill = GridBagConstraints.HORIZONTAL;
        String first = String.format(Locale.ROOT, "%04d-%02d-%02d", list.get(0).runStart[0], list.get(0).runStart[1], list.get(0).runStart[2]);
        CdumpReader.Cdump last = list.get(list.size() - 1);
        String lastS = String.format(Locale.ROOT, "%04d-%02d-%02d", last.runStart[0], last.runStart[1], last.runStart[2]);
        g.gridx = 0; g.gridy = 0; g.gridwidth = 2;
        p.add(new JLabel(String.format(Locale.ROOT, "<html><b>%d cdump file(s)</b>, runs %s to %s; %s; grid %d x %d at %.3g&deg;; %s run(s).</html>",
                list.size(), first, lastS, back == list.size() ? "backward" : back == 0 ? "forward" : back + " backward / "
                        + (list.size() - back) + " forward", c0.nlon, c0.nlat, c0.dlon, TdumpParser.plain(c0.metModel))), g);
        g.gridwidth = 1;
        Object[][] rows = {{"Pollutant:", polBox}, {"Height level:", levBox}, {"Sampling period:", perBox},
                {"Season (by run start month):", seaBox}, {"Combine files and periods:", comBox}};
        int y = 1;
        for (Object[] r : rows) {
            g.gridx = 0; g.gridy = y; p.add(new JLabel((String) r[0]), g);
            g.gridx = 1; p.add((Component) r[1], g);
            y++;
        }
        g.gridx = 1; g.gridy = y++; p.add(count, g);
        g.gridx = 0; g.gridy = y++; g.gridwidth = 2; p.add(logBox, g);
        if (back > 0 && back < list.size())
            p.add(new JLabel("<html><font color='#b00000'>Backward and forward runs are mixed - usually choose one kind.</font></html>"), withY(g, y++));
        p.add(new JLabel("<html><small>Backward runs (receptor-oriented) show where air reaching the receptor came from "
                + "(source sensitivity); forward runs show where a release travels. The layer replaces the current "
                + "grid analysis on the map.</small></html>"), withY(g, y));
        if (JOptionPane.showConfirmDialog(parent, p, "HYSPLIT Concentration (cdump)", JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return null;
        Options o = new Options();
        o.pollutant = (String) polBox.getSelectedItem();
        o.level = levBox.getSelectedIndex();
        o.levelM = c0.levels[o.level];
        o.period = perBox.getSelectedIndex() - 1;
        o.season = seaBox.getSelectedIndex() - 1;
        o.combine = comBox.getSelectedIndex();
        o.log = logBox.isSelected();
        return o;
    }

    private static GridBagConstraints withY(GridBagConstraints g, int y) { g.gridy = y; return g; }

    /** Files that pass the season filter, in run order. */
    static List<CdumpReader.Cdump> select(List<CdumpReader.Cdump> list, Options o) {
        int[] mp = SeasonalReport.monthMap(0);
        List<CdumpReader.Cdump> use = new ArrayList<>();
        for (CdumpReader.Cdump c : list) if (o.season < 0 || mp[runMonth(c)[1] - 1] == o.season) use.add(c);
        return use;
    }

    /** Common output grid: same spacing, union of the extents. */
    static class Common {
        double d, dy, minLon, minLat, maxLat;
        int nCols, nRows;
        Common(List<CdumpReader.Cdump> use) {
            d = use.get(0).dlon; dy = use.get(0).dlat;
            double maxLon = -1e9; minLon = 1e9; minLat = 1e9; maxLat = -1e9;
            for (CdumpReader.Cdump c : use) {
                if (Math.abs(c.dlon - d) > 1e-4 || Math.abs(c.dlat - dy) > 1e-4)
                    throw new IllegalArgumentException(c.file.getName() + " has a different grid spacing (" + c.dlon + " deg) than "
                            + use.get(0).file.getName() + " (" + d + " deg); open them separately.");
                minLon = Math.min(minLon, c.lon1); maxLon = Math.max(maxLon, c.lon1 + (c.nlon - 1) * c.dlon);
                minLat = Math.min(minLat, c.lat1); maxLat = Math.max(maxLat, c.lat1 + (c.nlat - 1) * c.dlat);
            }
            nCols = (int) Math.round((maxLon - minLon) / d) + 1;
            nRows = (int) Math.round((maxLat - minLat) / dy) + 1;
        }
    }

    /** Key of the chosen pollutant and height in this file; files may list their levels in another order. */
    private static String key(CdumpReader.Cdump c, Options o) {
        int lev = o.level;
        if (o.levelM >= 0) { lev = -1; for (int i = 0; i < c.levels.length; i++) if (c.levels[i] == o.levelM) lev = i; }
        if (lev < 0 || lev >= c.levels.length || !Arrays.asList(c.pollutants).contains(o.pollutant))
            throw new IllegalArgumentException(c.file.getName() + " has no " + o.pollutant + (o.levelM >= 0 ? " at " + o.levelM + " m" : "") + "; open files with the same pollutant and height together.");
        return o.pollutant + "|" + lev;
    }

    /** Grid from the given fields {file index in use, period index}, combined by o.combine. */
    static GridAnalysis.GridResult build(List<CdumpReader.Cdump> use, Common g, List<int[]> fields, Options o) {
        double[][] sum = new double[g.nRows][g.nCols], max = new double[g.nRows][g.nCols];
        for (int[] f : fields) {
            CdumpReader.Cdump c = use.get(f[0]);
            int oc = (int) Math.round((c.lon1 - g.minLon) / g.d), orow = (int) Math.round((c.lat1 - g.minLat) / g.dy);
            float[][] gr = c.periods.get(f[1]).grids.get(key(c, o));
            if (gr == null) continue;          // all zero in this period
            for (int j = 0; j < c.nlat; j++)
                for (int i = 0; i < c.nlon; i++) {
                    float v = gr[j][i];
                    if (v == 0) continue;
                    int r = g.nRows - 1 - (orow + j), q = oc + i;   // row 0 = north
                    sum[r][q] += v;
                    if (v > max[r][q]) max[r][q] = v;
                }
        }
        int n = Math.max(1, fields.size());
        double[][] val = new double[g.nRows][g.nCols];
        for (int r = 0; r < g.nRows; r++)
            for (int q = 0; q < g.nCols; q++)
                val[r][q] = o.combine == 0 ? sum[r][q] / n : o.combine == 1 ? sum[r][q] : max[r][q];
        // cells are centred on the grid points
        GridAnalysis.GridConfig cfg = new GridAnalysis.GridConfig(g.minLon - g.d / 2, g.minLon - g.d / 2 + g.nCols * g.d,
                g.maxLat + g.dy / 2 - g.nRows * g.dy, g.maxLat + g.dy / 2, g.d);
        cfg.nCols = g.nCols;
        cfg.nRows = g.nRows;
        GridAnalysis.GridResult res = new GridAnalysis.GridResult(cfg, GridAnalysis.Method.CONCENTRATION, val);
        res.logScale = o.log;
        if (res.maxValue < res.minValue) { res.minValue = 0; res.maxValue = 0; }   // empty field
        // log colours: 5 decades below the maximum (lower values get the lowest colour)
        if (o.log && res.maxValue > 0) res.minValue = Math.max(res.minValue, res.maxValue * 1e-5);
        res.label = o.pollutant + " " + howWord(o);
        return res;
    }

    static String howWord(Options o) { return o.combine == 0 ? "mean" : o.combine == 1 ? "sum" : "max"; }

    /** Combined grid; info gets a one-line description. Returns null if no file matches. */
    public static GridAnalysis.GridResult combine(List<CdumpReader.Cdump> list, Options o, StringBuilder info) {
        List<CdumpReader.Cdump> use = select(list, o);
        if (use.isEmpty()) return null;
        Common g = new Common(use);
        List<int[]> fields = new ArrayList<>();
        for (int f = 0; f < use.size(); f++)
            for (int k = 0; k < use.get(f).periods.size(); k++)
                if (o.period < 0 || k == o.period) fields.add(new int[]{f, k});
        if (fields.isEmpty()) return null;
        GridAnalysis.GridResult res = build(use, g, fields, o);
        String how = howWord(o);
        CdumpReader.Cdump c0 = use.get(0);
        String season = o.season < 0 ? "all files" : SeasonalReport.seasonNames(0)[o.season];
        info.append(String.format(Locale.ROOT, "%s %s at %d m: %s of %d field(s) from %d file(s) (%s)%s", o.pollutant, how,
                c0.levels[o.level], how, fields.size(), use.size(), season, o.period >= 0 ? ", period " + (o.period + 1) : ""));
        return res;
    }

    // ------------------------------------------------------------------ animation frames

    /** One animation frame: the grid and the caption drawn on the map. */
    public static class Frame {
        public final String caption;
        /** Values for layout text placeholders ({period}, {run}, ...). */
        public final Map<String, String> tokens = new LinkedHashMap<>();
        private final List<CdumpReader.Cdump> use;
        private final Common g;
        private final List<int[]> fields;
        private final Options o;
        double scaleMin = Double.NaN, scaleMax = Double.NaN;      // shared colour range, if set
        private java.lang.ref.SoftReference<GridAnalysis.GridResult> cache;

        Frame(String caption, List<CdumpReader.Cdump> use, Common g, List<int[]> fields, Options o) {
            this.caption = caption; this.use = use; this.g = g; this.fields = fields; this.o = o;
        }

        /** The grid of this frame, built when first needed (a few MB each, so not all kept). */
        public synchronized GridAnalysis.GridResult res() {
            GridAnalysis.GridResult r = cache == null ? null : cache.get();
            if (r == null) {
                r = build(use, g, fields, o);
                tokens.put("max", r.maxValue > 0 ? String.format(Locale.ROOT, "%.2E", maxOf(r)) : "0");
                tokens.put("min", String.format(Locale.ROOT, "%.2E", minOf(r)));
                if (!Double.isNaN(scaleMax)) { r.minValue = scaleMin; r.maxValue = scaleMax; }
                cache = new java.lang.ref.SoftReference<>(r);
            }
            return r;
        }
    }

    /** Placeholder values shared by all frames of these files. */
    static Map<String, String> baseTokens(List<CdumpReader.Cdump> use, Options o) {
        Map<String, String> t = new LinkedHashMap<>();
        CdumpReader.Cdump c = use.get(0);
        t.put("pollutant", o.pollutant);
        t.put("level", c.levels[o.level] + " m");
        t.put("direction", c.backward() ? "backward" : "forward");
        t.put("combine", howWord(o));
        t.put("season", o.season < 0 ? "all files" : SeasonalReport.seasonNames(0)[o.season]);
        t.put("met", c.metModel == null ? "" : c.metModel.trim());
        t.put("files", String.valueOf(use.size()));
        if (!c.sources.isEmpty()) {
            double[] s = c.sources.get(0);
            t.put("receptor", String.format(Locale.ROOT, "%.3f %s, %.3f %s", Math.abs(s[0]), s[0] >= 0 ? "N" : "S",
                    Math.abs(s[1]), s[1] >= 0 ? "E" : "W"));
            t.put("height", String.format(Locale.ROOT, "%.0f m", s[2]));
        }
        return t;
    }

    private static Frame frame(String cap, List<CdumpReader.Cdump> use, Common g, List<int[]> fields, Options o,
                               Map<String, String> base, String run, String period, String file) {
        Frame f = new Frame(cap, use, g, fields, o);
        f.tokens.putAll(base);
        f.tokens.put("time", cap);
        f.tokens.put("caption", cap);
        f.tokens.put("run", run);
        f.tokens.put("period", period);
        f.tokens.put("file", file);
        return f;
    }

    private static double maxOf(GridAnalysis.GridResult r) {
        double m = 0;
        for (double[] row : r.values) for (double v : row) if (v > m) m = v;
        return m;
    }

    private static double minOf(GridAnalysis.GridResult r) {
        double m = Double.MAX_VALUE;
        for (double[] row : r.values) for (double v : row) if (v > 0 && v < m) m = v;
        return m == Double.MAX_VALUE ? 0 : m;
    }

    private static final java.util.regex.Pattern YM = java.util.regex.Pattern.compile("(?<!\\d)(20\\d\\d)(0[1-9]|1[0-2])(?!\\d)");

    /** Length of the run in hours (end of its last sampling period). */
    static long totalHours(CdumpReader.Cdump c) {
        long h = 0;
        for (int k = 0; k < c.periods.size(); k++) h = Math.max(h, periodHours(c, k)[1]);
        return h;
    }

    /** A run of 25 days or more (Method 1: one run for the whole month). */
    static boolean fullMonth(CdumpReader.Cdump c) { return totalHours(c) >= 600; }

    /**
     * The month a run stands for, {year, month}: from a YYYYMM in the file name (cdump_back_202401,
     * cdump_m1b_202401); else the middle of a full-month run (a backward January run starts on
     * 1 February); else the run's start date (arrival / release day of a 72-h run).
     */
    public static int[] runMonth(CdumpReader.Cdump c) {
        java.util.regex.Matcher m = YM.matcher(c.file.getName());
        if (m.find()) return new int[]{Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2))};
        if (fullMonth(c)) {
            LocalDateTime r = LocalDateTime.of(c.runStart[0], c.runStart[1], c.runStart[2], c.runStart[3], 0);
            long half = totalHours(c) / 2;
            LocalDateTime mid = c.backward() ? r.minusHours(half) : r.plusHours(half);
            return new int[]{mid.getYear(), mid.getMonthValue()};
        }
        return new int[]{c.runStart[0], c.runStart[1]};
    }

    /** Short name of a run for menus and file names: "2024-01" for monthly runs, else "2024-01-15_06". */
    public static String runName(CdumpReader.Cdump c) {
        int[] r = c.runStart, ym = runMonth(c);
        boolean monthly = fullMonth(c) || (r[2] == 1 && r[3] == 0 && YM.matcher(c.file.getName()).find());
        return monthly ? String.format(Locale.ROOT, "%04d-%02d", ym[0], ym[1])
                : String.format(Locale.ROOT, "%04d-%02d-%02d_%02d", r[0], r[1], r[2], r[3]);
    }

    public static final String[] FRAME_MODES = {
            "Each 24-h period of each run (plume moving, in time order)",
            "Each run (one frame per file / month), periods combined",
            "Each sampling period, all runs combined (e.g. 0-24, 24-48, 48-72 h)"};

    /** Hours of period k from the release: {from, to}. */
    static long[] periodHours(CdumpReader.Cdump c, int k) {
        CdumpReader.Period p = c.periods.get(k);
        LocalDateTime r = LocalDateTime.of(c.runStart[0], c.runStart[1], c.runStart[2], c.runStart[3], 0);
        long a = Math.abs(ChronoUnit.HOURS.between(r, t(p.start))), b = Math.abs(ChronoUnit.HOURS.between(r, t(p.stop)));
        return new long[]{Math.min(a, b), Math.max(a, b)};
    }

    private static final java.time.format.DateTimeFormatter DT = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT);

    static String runText(CdumpReader.Cdump c) {
        LocalDateTime r = LocalDateTime.of(c.runStart[0], c.runStart[1], c.runStart[2], c.runStart[3], 0);
        if (fullMonth(c))
            return String.format(Locale.ROOT, "%s full-month %s run (%d h from %s UTC)", runName(c),
                    c.backward() ? "backward" : "forward", totalHours(c), DT.format(r));
        return (c.backward() ? "Arrival " : "Release ") + DT.format(r) + " UTC";
    }

    /** Period indexes of file c ordered from the release time outwards. */
    private static List<Integer> periodOrder(CdumpReader.Cdump c, boolean calendar) {
        List<Integer> ks = new ArrayList<>();
        for (int k = 0; k < c.periods.size(); k++) ks.add(k);
        if (calendar) ks.sort((x, y) -> {
            LocalDateTime a = t(c.periods.get(x).start), b = t(c.periods.get(x).stop);
            LocalDateTime d = t(c.periods.get(y).start), e = t(c.periods.get(y).stop);
            return (a.isBefore(b) ? a : b).compareTo(d.isBefore(e) ? d : e);
        });
        else ks.sort((x, y) -> Long.compare(periodHours(c, x)[0], periodHours(c, y)[0]));
        return ks;
    }

    /**
     * Frames for an animation. mode = index in FRAME_MODES. With sameScale every frame
     * gets the colour range of the whole set (so colours can be compared between frames).
     */
    public static List<Frame> frames(List<CdumpReader.Cdump> list, Options o, int mode, boolean sameScale) {
        return frames(list, o, mode, sameScale, null, false);
    }

    private static Options copy(Options a) {
        Options b = new Options();
        b.pollutant = a.pollutant; b.level = a.level; b.levelM = a.levelM; b.period = a.period; b.season = a.season; b.combine = a.combine; b.log = a.log;
        return b;
    }

    private static String span(CdumpReader.Period p) {
        LocalDateTime a = t(p.start), b = t(p.stop);
        if (a.isAfter(b)) { LocalDateTime x = a; a = b; b = x; }
        return DT.format(a) + " - " + DT.format(b) + " UTC";
    }

    /**
     * Frames for an animation. mode = index in FRAME_MODES; only != null limits them to that run;
     * calendar = periods of a run in date order (oldest first) instead of outwards from the
     * release time. With sameScale every frame gets the colour range of the whole set.
     */
    public static List<Frame> frames(List<CdumpReader.Cdump> list, Options o0, int mode, boolean sameScale,
                                     CdumpReader.Cdump only, boolean calendar) {
        Options o = copy(o0);
        List<CdumpReader.Cdump> use = select(list, o);
        if (only != null) { use = new ArrayList<>(); use.add(only); }
        List<Frame> out = new ArrayList<>();
        if (use.isEmpty()) return out;
        Common g = new Common(use);
        Map<String, String> base = baseTokens(use, o);
        if (mode == 0) {
            for (int f = 0; f < use.size(); f++) {
                CdumpReader.Cdump c = use.get(f);
                String dir = fullMonth(c) ? "of the run" : c.backward() ? "before arrival" : "after release";
                for (int k : periodOrder(c, calendar)) {
                    if (o.period >= 0 && k != o.period) continue;
                    long[] h = periodHours(c, k);
                    String per = fullMonth(c)
                            ? String.format(Locale.ROOT, "%s (hour %d-%d %s)", span(c.periods.get(k)), h[0], h[1], dir)
                            : String.format(Locale.ROOT, "%d-%d h %s (%s)", h[0], h[1], dir, span(c.periods.get(k)));
                    String cap = runText(c) + "  |  " + per;
                    out.add(frame(cap, use, g, java.util.Collections.singletonList(new int[]{f, k}), o, base, runText(c), per,
                            c.file.getName()));
                }
            }
        } else if (mode == 1) {
            for (int f = 0; f < use.size(); f++) {
                CdumpReader.Cdump c = use.get(f);
                List<int[]> fl = new ArrayList<>();
                for (int k = 0; k < c.periods.size(); k++) if (o.period < 0 || k == o.period) fl.add(new int[]{f, k});
                if (fl.isEmpty()) continue;
                String per = o.period >= 0 ? periodLabel(c, o.period)
                        : howWord(o) + " of " + fl.size() + " periods (0-" + totalHours(c) + " h"
                        + (fullMonth(c) ? ")" : " " + (c.backward() ? "before arrival" : "after release") + ")");
                String cap = runText(c) + "  |  " + per;
                out.add(frame(cap, use, g, fl, o, base, runText(c), per, c.file.getName()));
            }
        } else {
            // reference = the run with the most periods (full-month runs differ: 28-31 days)
            CdumpReader.Cdump ref = use.get(0);
            for (CdumpReader.Cdump c : use) if (c.periods.size() > ref.periods.size()) ref = c;
            String dir = fullMonth(ref) ? "of each run" : ref.backward() ? "before arrival" : "after release";
            for (int k : periodOrder(ref, false)) {
                if (o.period >= 0 && k != o.period) continue;
                List<int[]> fl = new ArrayList<>();
                for (int f = 0; f < use.size(); f++) if (k < use.get(f).periods.size()) fl.add(new int[]{f, k});
                long[] h = periodHours(ref, k);
                String per = String.format(Locale.ROOT, "%d-%d h %s", h[0], h[1], dir);
                String cap = String.format(Locale.ROOT, "%s  |  %s of %d runs (%s)", per, howWord(o), fl.size(),
                        o.season < 0 ? "all files" : SeasonalReport.seasonNames(0)[o.season]);
                out.add(frame(cap, use, g, fl, o, base, howWord(o) + " of " + fl.size() + " runs", per, fl.size() + " files"));
            }
        }
        if (sameScale && !out.isEmpty()) {
            double mx = 0, mn = Double.MAX_VALUE;
            for (Frame f : out) {
                GridAnalysis.GridResult r = f.res();
                if (r.maxValue > 0) { mx = Math.max(mx, r.maxValue); mn = Math.min(mn, r.minValue); }
            }
            if (mx > 0) {
                if (o.log) mn = Math.max(mn, mx * 1e-5);
                for (Frame f : out) {
                    f.scaleMin = mn; f.scaleMax = mx;
                    GridAnalysis.GridResult r = f.cache == null ? null : f.cache.get();
                    if (r != null) { r.minValue = mn; r.maxValue = mx; }
                }
            }
        }
        return out;
    }

    /** cdump files: HYSPLIT names (cdump...) or no extension, checked by their first record. */
    public static boolean isCdumpFile(File f) {
        String n = f.getName().toLowerCase(Locale.ROOT);
        boolean cand = n.startsWith("cdump") || n.indexOf('.') < 0 || n.endsWith(".bin") || n.endsWith(".cdump");
        return cand && !n.startsWith("tdump") && CdumpReader.looksLikeCdump(f);
    }
}
