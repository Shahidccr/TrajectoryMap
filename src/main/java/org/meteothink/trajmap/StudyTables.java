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

import java.awt.*;
import java.time.LocalDate;
import java.util.*;
import java.util.List;

/** Manuscript tables, supplementary tables and the key numbers quoted in the text. */
public class StudyTables {

    public static class Table {
        public String id, title, note;
        public String[] head;
        public List<String[]> rows = new ArrayList<>();
        Table(String id, String title, String... head) { this.id = id; this.title = title; this.head = head; }
        /** Text written for 72-h tracks, changed to the length really used. */
        Table hours(int h) {
            if (h == 72) return this;
            title = title.replace("72 h", h + " h");
            if (note != null) note = note.replace("72 h", h + " h");
            for (int i = 0; i < head.length; i++) head[i] = head[i].replace("72 h", h + " h");
            return this;
        }
        void add(Object... v) {
            String[] r = new String[v.length];
            for (int i = 0; i < v.length; i++) r[i] = v[i] == null ? "" : v[i].toString();
            rows.add(r);
        }

        public String csv() {
            StringBuilder b = new StringBuilder();
            b.append(join(head)).append("\r\n");
            for (String[] r : rows) b.append(join(r)).append("\r\n");
            return b.toString();
        }

        /** A text cell that Excel would run as a formula (a name such as =cmd|...) is marked as text; numbers with a sign stay as they are. */
        static String noFormula(String s) { return s.matches("(?s)[=@\t\r].*|[+-](?:[^0-9.\\s].*|.*[|!=].*)") ? "'" + s : s; }

        /** One cell of a CSV file. */
        static String cell(String s) {
            s = noFormula(s);
            return s.matches("(?s).*[,\"\r\n].*") ? "\"" + s.replace("\"", "\"\"") + "\"" : s;
        }

        static String join(String[] a) {
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < a.length; i++) {
                if (i > 0) b.append(',');
                b.append(cell(a[i]));
            }
            return b.toString();
        }

        /** Word / Excel friendly HTML in the current table style (copy and paste keeps the table). */
        public String html(boolean full) { return html(full, STYLE); }

        public String html(boolean full, Style st) {
            StringBuilder b = new StringBuilder();
            String ff = "font-family:'" + st.family + "','Times New Roman',serif;";
            String line = st.lineWidth + "px solid " + hex(st.line), rule = (st.lineWidth * 1.5) + "px solid " + hex(st.line);
            if (full) b.append("<html><head><meta charset='utf-8'></head><body style=\"").append(ff).append("\">");
            b.append("<p style=\"").append(ff).append("font-size:").append(st.size + 1.5).append("pt;color:").append(hex(st.titleColor)).append(";\">")
                    .append(st.titleBold ? "<b>" : "").append(esc(title)).append(st.titleBold ? "</b>" : "").append("</p>");
            b.append("<table style=\"border-collapse:collapse;").append(ff).append("font-size:").append(st.size).append("pt;color:").append(hex(st.text))
                    .append(";background:").append(hex(st.body)).append(st.rules == 2 ? ";border:" + line : "").append("\" cellpadding='").append(st.padding).append("'>");
            b.append("<tr>");
            for (String h : head) {
                b.append("<th style=\"text-align:left;background:").append(hex(st.headBg)).append(";color:").append(hex(st.headText)).append(";")
                        .append(st.headBold ? "font-weight:bold;" : "font-weight:normal;").append("border-top:").append(rule).append(";border-bottom:").append(line).append(";");
                if (st.rules == 2) b.append("border-left:").append(line).append(";border-right:").append(line).append(";");
                b.append("\">").append(esc(h)).append("</th>");
            }
            b.append("</tr>");
            for (int r = 0; r < rows.size(); r++) {
                boolean last = r == rows.size() - 1;
                Color bg = st.stripe && r % 2 == 1 ? st.stripeBg : st.body;
                b.append("<tr>");
                for (int c = 0; c < head.length; c++) {
                    String v = c < rows.get(r).length ? rows.get(r)[c] : "";
                    StringBuilder cs = new StringBuilder("background:" + hex(bg) + ";");
                    if (last) cs.append("border-bottom:").append(rule).append(";");
                    else if (st.rules >= 1) cs.append("border-bottom:").append(line).append(";");
                    if (st.rules == 2) cs.append("border-left:").append(line).append(";border-right:").append(line).append(";");
                    if (c == 0 && st.firstBold) cs.append("font-weight:bold;");
                    if (isNum(c, v)) cs.append("text-align:right;");
                    b.append("<td style=\"").append(cs).append("\">").append(esc(v)).append("</td>");
                }
                b.append("</tr>");
            }
            b.append("</table>");
            if (note != null) b.append("<p style=\"").append(ff).append("font-size:").append(Math.max(6, st.size - 0.5)).append("pt;color:").append(hex(st.noteColor)).append(";\">").append(esc(note)).append("</p>");
            if (full) b.append("</body></html>");
            return b.toString();
        }

        static boolean isNum(int c, String v) { return c > 0 && v.matches("[-+\u2212\u2014]?[0-9.,]+.*"); }

        /**
         * Draws the table (title, header, rows, note) at the top-left in points; returns {width, height}.
         * maxW > 0 wraps the note to that width (else to the table width).
         */
        public double[] draw(Graphics2D g, Style st) {
            Font fb = new Font(st.family, Font.PLAIN, 10).deriveFont((float) st.size);
            Font fbold = fb.deriveFont(Font.BOLD), ft = fb.deriveFont(st.titleBold ? Font.BOLD : Font.PLAIN, (float) (st.size + 1.5));
            Font fh = st.headBold ? fbold : fb, fn = fb.deriveFont((float) Math.max(6, st.size - 0.5));
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
            double pad = st.padding;
            int nc = head.length;
            double[] cw = new double[nc];
            for (int c = 0; c < nc; c++) {
                cw[c] = width(g, fh, head[c]);
                for (String[] r : rows) if (c < r.length) cw[c] = Math.max(cw[c], width(g, c == 0 && st.firstBold ? fbold : fb, r[c]));
                cw[c] += 2 * pad;
            }
            double tw = 0;
            for (double w : cw) tw += w;
            FontMetrics mt = g.getFontMetrics(ft), mb = g.getFontMetrics(fb);
            double rh = mb.getHeight() + 2 * pad * 0.6;
            double y = 0;
            g.setFont(ft);
            g.setColor(st.titleColor);
            g.drawString(title, 0f, (float) mt.getAscent());
            y += mt.getHeight() + 4;
            double top = y;
            // backgrounds
            g.setColor(st.headBg);
            g.fill(new java.awt.geom.Rectangle2D.Double(0, y, tw, rh));
            for (int r = 0; r < rows.size(); r++) {
                g.setColor(st.stripe && r % 2 == 1 ? st.stripeBg : st.body);
                g.fill(new java.awt.geom.Rectangle2D.Double(0, y + rh * (r + 1), tw, rh));
            }
            // text
            double x = 0;
            for (int c = 0; c < nc; c++) {
                g.setFont(fh);
                g.setColor(st.headText);
                g.drawString(head[c], (float) (x + pad), (float) (y + pad * 0.6 + mb.getAscent()));
                for (int r = 0; r < rows.size(); r++) {
                    String v = c < rows.get(r).length ? rows.get(r)[c] : "";
                    Font f = c == 0 && st.firstBold ? fbold : fb;
                    g.setFont(f);
                    g.setColor(st.text);
                    double vx = isNum(c, v) ? x + cw[c] - pad - width(g, f, v) : x + pad;
                    g.drawString(v, (float) vx, (float) (y + rh * (r + 1) + pad * 0.6 + mb.getAscent()));
                }
                x += cw[c];
            }
            // lines
            double bottom = y + rh * (rows.size() + 1);
            g.setColor(st.line);
            BasicStroke thin = new BasicStroke((float) st.lineWidth), thick = new BasicStroke((float) (st.lineWidth * 1.5));
            g.setStroke(thick);
            g.draw(new java.awt.geom.Line2D.Double(0, top, tw, top));
            g.draw(new java.awt.geom.Line2D.Double(0, bottom, tw, bottom));
            g.setStroke(thin);
            g.draw(new java.awt.geom.Line2D.Double(0, top + rh, tw, top + rh));
            if (st.rules >= 1)
                for (int r = 1; r < rows.size(); r++) g.draw(new java.awt.geom.Line2D.Double(0, top + rh * (r + 1), tw, top + rh * (r + 1)));
            if (st.rules == 2) {
                double xx = 0;
                for (int c = 0; c <= nc; c++) { g.draw(new java.awt.geom.Line2D.Double(xx, top, xx, bottom)); if (c < nc) xx += cw[c]; }
            }
            y = bottom + 4;
            if (note != null) {
                g.setFont(fn);
                g.setColor(st.noteColor);
                FontMetrics mn = g.getFontMetrics(fn);
                StringBuilder lineB = new StringBuilder();
                for (String w : note.split(" ")) {
                    String t = lineB.length() == 0 ? w : lineB + " " + w;
                    if (mn.getStringBounds(t, g).getWidth() > Math.max(tw, 260) && lineB.length() > 0) {
                        g.drawString(lineB.toString(), 0f, (float) (y + mn.getAscent()));
                        y += mn.getHeight();
                        lineB.setLength(0);
                        lineB.append(w);
                    } else { lineB.setLength(0); lineB.append(t); }
                }
                if (lineB.length() > 0) { g.drawString(lineB.toString(), 0f, (float) (y + mn.getAscent())); y += mn.getHeight(); }
            }
            return new double[]{Math.max(tw, mt.getStringBounds(title, g).getWidth()), y + 2};
        }

        static double width(Graphics2D g, Font f, String s) { return g.getFontMetrics(f).getStringBounds(s, g).getWidth(); }
    }

    // ------------------------------------------------------------------ table style

    /** Look of all tables (preview, Word / HTML export, copy and paste, Layout pages). */
    public static class Style {
        public String family = Fonts.FAMILY;
        public double size = 9.5, lineWidth = 1;
        public int padding = 4, rules = 0;            // 0 top / header / bottom rules, 1 line under every row, 2 full grid
        public boolean titleBold = true, headBold = true, firstBold = true, stripe = false;
        public Color text = Color.BLACK, titleColor = Color.BLACK, noteColor = new Color(0x33, 0x33, 0x33),
                headBg = Color.WHITE, headText = Color.BLACK, body = Color.WHITE, stripeBg = new Color(0xF2, 0xF5, 0xF8), line = Color.BLACK;

        public Style copy() {
            Style s = new Style();
            s.family = family; s.size = size; s.lineWidth = lineWidth; s.padding = padding; s.rules = rules;
            s.titleBold = titleBold; s.headBold = headBold; s.firstBold = firstBold; s.stripe = stripe;
            s.text = text; s.titleColor = titleColor; s.noteColor = noteColor; s.headBg = headBg; s.headText = headText;
            s.body = body; s.stripeBg = stripeBg; s.line = line;
            return s;
        }

        public void save(java.util.prefs.Preferences p) {
            p.put("t.family", family); p.putDouble("t.size", size); p.putDouble("t.lw", lineWidth); p.putInt("t.pad", padding); p.putInt("t.rules", rules);
            p.putBoolean("t.tb", titleBold); p.putBoolean("t.hb", headBold); p.putBoolean("t.fb", firstBold); p.putBoolean("t.stripe", stripe);
            p.putInt("t.text", text.getRGB()); p.putInt("t.title", titleColor.getRGB()); p.putInt("t.note", noteColor.getRGB());
            p.putInt("t.headBg", headBg.getRGB()); p.putInt("t.headText", headText.getRGB()); p.putInt("t.body", body.getRGB());
            p.putInt("t.stripeBg", stripeBg.getRGB()); p.putInt("t.line", line.getRGB());
        }

        public static Style load(java.util.prefs.Preferences p) {
            Style s = new Style();
            s.family = p.get("t.family", s.family); s.size = p.getDouble("t.size", s.size); s.lineWidth = p.getDouble("t.lw", s.lineWidth);
            s.padding = p.getInt("t.pad", s.padding); s.rules = p.getInt("t.rules", s.rules);
            s.titleBold = p.getBoolean("t.tb", s.titleBold); s.headBold = p.getBoolean("t.hb", s.headBold); s.firstBold = p.getBoolean("t.fb", s.firstBold);
            s.stripe = p.getBoolean("t.stripe", s.stripe);
            s.text = new Color(p.getInt("t.text", s.text.getRGB())); s.titleColor = new Color(p.getInt("t.title", s.titleColor.getRGB()));
            s.noteColor = new Color(p.getInt("t.note", s.noteColor.getRGB())); s.headBg = new Color(p.getInt("t.headBg", s.headBg.getRGB()));
            s.headText = new Color(p.getInt("t.headText", s.headText.getRGB())); s.body = new Color(p.getInt("t.body", s.body.getRGB()));
            s.stripeBg = new Color(p.getInt("t.stripeBg", s.stripeBg.getRGB())); s.line = new Color(p.getInt("t.line", s.line.getRGB()));
            return s;
        }
    }

    public static Style STYLE = new Style();

    static String hex(Color c) { return String.format(Locale.ROOT, "#%02X%02X%02X", c.getRed(), c.getGreen(), c.getBlue()); }

    static String esc(String s) { return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"); }
    static String f1(double v) { return Double.isNaN(v) ? "\u2014" : String.format(Locale.ROOT, "%.1f", v); }
    static String f2(double v) { return Double.isNaN(v) ? "\u2014" : String.format(Locale.ROOT, "%.2f", v); }
    static String f0(double v) { return Double.isNaN(v) ? "\u2014" : String.format(Locale.ROOT, "%,.0f", v); }
    /** A weight: two decimals, or more if the user gave more. */
    static String w(double v) { return Math.abs(v * 100 - Math.rint(v * 100)) < 1e-9 ? f2(v) : StudyFigures.fmt0(v); }

    /** The smallest whole count above limit i. */
    private String from(int i) { return String.valueOf((long) e.set.weightLimits[i] + 1); }

    /** "n >= 81" or "n > 3 x mean" for a top limit; short = the heading of Table 7. */
    private String top(double limit, boolean s) {
        return e.set.relativeWeights ? (s ? "" : "n > ") + StudyFigures.fmt0(limit) + " \u00d7 mean" : (s ? "T = " : "n \u2265 ") + ((long) limit + 1);
    }

    private String cut(int k) { return top(e.topLimits()[k], true); }

    private String means() {
        StringBuilder b = new StringBuilder("The mean number of positions per occupied cell was ");
        for (int s = 0; s < e.nSeasons(); s++) b.append(s == 0 ? "" : ", ").append(f1(StudyEngine.meanCount(e.seasonCells.get(s)))).append(" (").append(e.seasonNames()[s]).append(")");
        return b.append(".").toString();
    }

    /** Whole numbers as they are, others with one decimal. */
    String whole(double v) { return v == Math.rint(v) ? f0(v) : m1(v); }
    /** A mean of the quantity. */
    String m1(double v) { return Double.isNaN(v) ? "\u2014" : e.fixed(v, 1, false); }
    /** A difference of the quantity, and its interval. */
    String sgn(double v) { return Double.isNaN(v) ? "\u2014" : e.fixed(v, 2, true).replace("-", "\u2212"); }
    String ci(double lo, double hi) { return "(" + limit(lo) + " to " + limit(hi) + ")"; }
    private String limit(double v) { return Double.isNaN(v) ? "\u2014" : e.fixed(v, 2, false).replace("-", "\u2212"); }

    final StudyEngine e;
    public StudyTables(StudyEngine e) { this.e = e; }

    private Quantity q() { return e.quantity(); }

    public List<Table> all() {
        List<Table> t = new ArrayList<>();
        if (e.aqiTable != null) t.add(table1());
        if (e.backClusters != null || e.fwdClusters != null) t.add(table2());
        if (e.cellSummaries != null) t.add(table3());
        if (!e.retention.isEmpty()) t.add(table4());
        if (!e.footprints.isEmpty()) t.add(table5());
        if (!e.sensitivity.isEmpty()) { t.add(table6()); t.add(table7()); t.add(table8()); t.add(table9()); t.add(tableS1()); t.add(tableS2()); }
        if (!e.contrasts.isEmpty()) t.add(tableS3());
        if (e.backPaths != null || e.fwdPaths != null) t.add(tableS4());
        if (!e.footprints.isEmpty()) t.add(tableS5());
        if (e.aqiMonths != null) t.add(tableS7());
        if (e.backClusters != null || e.fwdClusters != null) t.add(tableS8());
        return t;
    }

    Table table1() {
        Table t = new Table("table1_" + (q().isAqi() ? "aqi" : q().fileName()), q().text("Table 1. City AQI by season and calendar year"), "Period", "Coverage", "Mean", "SD", "Median",
                ">" + StudyFigures.fmt0(e.set.high) + " (%)", ">" + StudyFigures.fmt0(e.set.veryHigh) + " (%)");
        for (StudyEngine.AqiStat s : e.aqiTable)
            t.add(s.group, s.valid + "/" + s.days, m1(s.mean), m1(s.sd), m1(s.median), s.above + " (" + f1(s.pcAbove()) + ")", s.above2 + " (" + f1(s.pcAbove2()) + ")");
        t.note = "Coverage gives verified days over calendar days. SD is the sample standard deviation. The last two columns count days. Percentages use verified days in each row.";
        return t;
    }

    /** Short description of a mean path: direction of the 72-h end and where it lies. */
    String describe(StudyEngine.ClusterStat c) {
        double la = c.lat72, lo = c.lon72;
        double dy = la - e.set.lat0, dx = (lo - e.set.lon0) * Math.cos(Math.toRadians(e.set.lat0));
        String[] dirs = {"North", "Northeast", "East", "Southeast", "South", "Southwest", "West", "Northwest"};
        double b = (Math.toDegrees(Math.atan2(dx, dy)) + 360) % 360;
        String d = dirs[(int) Math.round(b / 45) % 8];
        String place;
        String st = AdminRegions.state(la, lo);
        if (st != null) place = st;
        else { String co = AdminRegions.country(la, lo); place = co != null ? co : AdminRegions.sea(la, lo); }
        String len = c.d72 < 400 ? "near " + "the receptor" : c.d72 < 1200 ? "medium" : "long";
        return d + ", " + len + " (" + place + ")";
    }

    /** Hours of the tracks (72 in the paper). */
    int hours() { return e.back != null && e.back.n() > 0 ? e.back.nHours : e.fwd != null && e.fwd.n() > 0 ? e.fwd.nHours : 72; }

    Table table2() {
        Table t = new Table("table2_clusters", "Table 2. Cluster membership and 72 hour displacement", "ID", "Mean path", "Tracks", "Share",
                "Dist. km", "Matched", q().text("AQI"));
        for (List<StudyEngine.ClusterStat> L : Arrays.asList(e.backClusters, e.fwdClusters)) {
            if (L == null) continue;
            for (StudyEngine.ClusterStat c : L) {
                boolean b = c.direction.equals("backward");
                t.add((b ? "B" : "F") + c.k, describe(c), String.format(Locale.ROOT, "%,d", c.n), f1(c.pc) + "%", f0(c.d72),
                        b ? String.valueOf(c.nAqi) : "\u2014", b ? m1(c.mean) : "\u2014");
            }
        }
        t.note = "B and F indicate backward and forward. Clusters from " + (e.clusterMethodUsed.isEmpty() ? "Ward" : e.clusterMethodUsed) + ". Distance is the median great-circle separation of individual 72 h endpoints from the receptor. "
                + q().text("The mean AQI column uses only matched arrivals, with one vote per track. Forward paths have no measured downwind AQI. ")
                + "Mean path names are generated from the 72 h end of the mean path; edit them as you wish.";
        return t.hours(hours());
    }

    Table table3() {
        Table t = new Table("table3_support", "Table 3. Sampling support and seasonal WCWT maxima", "Season", "Positions", "Mapped", top(e.set.weightLimits[2], false),
                "Max " + e.set.minDays + " d", "Max " + e.set.minDays2 + " d");
        for (StudyEngine.CellSummary s : e.cellSummaries) {
            if (s.season.equals("All")) continue;
            t.add(s.season, String.format(Locale.ROOT, "%,d", s.positions), String.format(Locale.ROOT, "%,d", s.mapped), s.full, m1(s.maxWcwt5), m1(s.maxWcwt10));
        }
        t.note = "Position counts include all linked hours. Mapped cells have at least " + e.set.minDays + " arrival dates. The " + top(e.set.weightLimits[2], false) + " column counts mapped cells with full weight. "
                + "Maxima require " + e.set.minDays + " or " + e.set.minDays2 + " distinct dates, respectively." + (e.set.relativeWeights ? " " + means() : "");
        return t;
    }

    String rr(String exp, String dir, int s) {
        StudyEngine.Footprint f = e.footprints.get(StudyEngine.fpKey(exp, dir, s));
        return f == null ? "\u2014" : f0(f.r50) + " / " + f0(f.r90);
    }

    Table table5() {
        Table t = new Table("table5_radii", "Table 5. Radii containing 50% and 90% of the modeled weight near the surface", "Season", "72 h back",
                "72 h forward", "Month back", "Month forward");
        for (int s = 0; s < e.nSeasons(); s++)
            t.add(e.seasonNames()[s], rr("daily", "backward", s), rr("daily", "forward", s), rr("monthly", "backward", s), rr("monthly", "forward", s));
        t.add("All months", rr("daily", "backward", -1), rr("daily", "forward", -1), rr("monthly", "backward", -1), rr("monthly", "forward", -1));
        t.note = "Each pair gives R50 / R90 in kilometers. The 72 h columns pool three daily means per start. The month columns pool all daily means within each named month. Back denotes receptor sensitivity.";
        return t;
    }

    Table table4() {
        Table t = new Table("table4_retention", q().text("Table 4. Differences in daily AQI by arrival direction and local retention, ") + e.yearSpan(), "Model or season",
                e.dir() + " arrival share", "Local retention (" + StudyFigures.fmt0(e.set.localKm) + " km)", "Days");
        for (StudyEngine.Estimate x : e.retention)
            t.add(x.label, sgn(x.slope / 4) + " " + ci(x.lo / 4, x.hi / 4), Double.isNaN(x.slope2) ? "\u2014" : sgn(x.slope2 / 4) + " " + ci(x.lo2 / 4, x.hi2 / 4), x.n);
        t.note = q().text("Values show AQI points per 25 percentage point increase in each share (95% block bootstrap interval; ") + e.set.block + "-day blocks, "
                + String.format(Locale.ROOT, "%,d", e.set.reps) + " replicates). " + e.dir() + " means " + e.dirWord() + ". All models include year\u2013month intercepts. "
                + "Seasonal models include both predictors. The dash marks an omitted predictor.";
        return t;
    }

    static String pct2(double v) { return (v < 0 ? "\u2212" : "") + String.format(Locale.ROOT, "%.2f%%", Math.abs(v) < 0.005 ? 0.0 : Math.abs(v)); }
    static String deg(double v, String plus, String minus) { return String.format(Locale.ROOT, "%.2f\u00b0 %s", Math.abs(v), v < 0 ? minus : plus); }
    static String grid(double g) { return g == 0.25 ? "0.25\u00b0" : g == 0.5 ? "0.5\u00b0" : g == 1 ? "1\u00b0" : g + "\u00b0"; }

    Table table6() {
        String[] h = new String[5];
        h[0] = "Season";
        for (int g = 0; g < 3; g++) h[g + 1] = grid(StudyEngine.SENS_GRIDS[g]) + (Math.abs(StudyEngine.SENS_GRIDS[g] - e.set.cell) < 1e-9 ? " (main)" : "");
        h[4] = "Range";
        Table t = new Table("table6_grid", "Table 6. Highest seasonal WCWT at three grid resolutions", h);
        for (StudyEngine.SensSeason r : e.sensitivity) t.add(r.season, m1(r.gridPeak[0]), m1(r.gridPeak[1]), m1(r.gridPeak[2]), m1(r.gridRange()));
        StringBuilder m = new StringBuilder();
        for (StudyEngine.SensSeason r : e.sensitivity) m.append(m.length() == 0 ? "" : "; ").append(r.season).append(" ").append(r.gridMapped[0]).append(" / ").append(r.gridMapped[1]).append(" / ").append(r.gridMapped[2]);
        t.note = q().text("Each heading gives the width and height of a cell in degrees. Range is the largest peak minus the smallest peak within a row, in AQI index points. ")
                + "All differences use unrounded values. Mapped cells (\u2265" + e.set.minDays + " dates) at the three grids: " + m + ".";
        return t;
    }

    Table table7() {
        Table t = new Table("table7_cutoff", "Table 7. Seasonal peaks under three full-weight cutoffs and without an endpoint penalty", "Season",
                cut(0), cut(1) + " (main)", cut(2), "CWT only");
        for (StudyEngine.SensSeason r : e.sensitivity) t.add(r.season, m1(r.cutPeak[0]), m1(r.cutPeak[1]), m1(r.cutPeak[2]), m1(r.cwtOnly));
        t.note = q().text("The first three numeric columns report maximum WCWT. The final column reports the highest residence-time-weighted AQI before applying the endpoint weight. ")
                + "Each column can select a different cell. " + (e.set.relativeWeights
                ? "The mean is the mean number of positions per occupied cell of the season. Cells with more than " + StudyFigures.fmt0(e.set.weightLimits[1]) + " \u00d7 mean positions up to the cutoff receive " + w(e.set.weightValues[1]) + " and cells above the cutoff receive " + w(e.set.weightValues[0]) + "."
                : "For a cutoff of T, cells with " + from(1) + " to T \u2212 1 positions receive " + w(e.set.weightValues[1]) + " and cells with at least T receive " + w(e.set.weightValues[0]) + ".");
        return t;
    }

    Table table8() {
        Table t = new Table("table8_dates", "Table 8. Mapped cells and peak WCWT under two minimum arrival-date requirements", "Season",
                "Cells \u2265" + e.set.minDays + " d", "Cells \u2265" + e.set.minDays2 + " d", "Peak \u2265" + e.set.minDays + " d", "Peak \u2265" + e.set.minDays2 + " d", "Change");
        for (StudyEngine.SensSeason r : e.sensitivity)
            t.add(r.season, String.format(Locale.ROOT, "%,d", r.mapped5), String.format(Locale.ROOT, "%,d", r.mapped10), m1(r.peak5), m1(r.peak10), pct2(r.change10()));
        t.note = "The two cell columns count eligible grid cells. The two peak columns give the highest WCWT among eligible cells. Change is the percentage difference relative to the "
                + e.set.minDays + "-date peak.";
        return t;
    }

    Table table9() {
        int[] y = e.years();
        int n = y.length;
        List<String> h = new ArrayList<>();
        h.add("Season");
        for (int v : y) h.add("Days " + v);
        for (int v : y) h.add(q().text("AQI ") + v);
        if (n > 1) h.add("Difference");
        Table t = new Table("table9_years", q().text("Table 9. Verified days and mean daily AQI by season and calendar year"), h.toArray(new String[0]));
        for (StudyEngine.SensSeason r : e.sensitivity) {
            List<Object> c = new ArrayList<>();
            c.add(r.season);
            for (int v : r.yearDays) c.add(v);
            for (double v : r.yearMean) c.add(m1(v));
            if (n > 1) c.add(sgn(r.yearMean[n - 1] - r.yearMean[0]));
            t.add(c.toArray());
        }
        t.note = n > 1 ? "Difference is the " + y[n - 1] + " mean minus the " + y[0] + q().text(" mean in AQI points. ") : "";
        if (e.season(12) == e.season(1)) {
            StringBuilder m = new StringBuilder();
            List<String> ms = new ArrayList<>();
            for (int k = 1; k <= 12; k++) if (e.season(k) == e.season(1)) ms.add(java.time.Month.of(k).getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH));
            for (int k = 0; k < ms.size(); k++) m.append(k == 0 ? "" : k == ms.size() - 1 ? " and " : ", ").append(ms.get(k));
            String s = e.seasonNames()[e.season(1)];
            t.note += s + " groups " + m + " of each named calendar year. These months do not form a continuous " + s.toLowerCase(Locale.ROOT) + ".";
        }
        return t;
    }

    Table tableS1() {
        Table t = new Table("tableS1_weights", "Table S1. Number of mapped cells in each weight category by season", "Season",
                "W = " + w(e.set.weightValues[0]), "W = " + w(e.set.weightValues[1]), "W = " + w(e.set.weightValues[2]), "W = " + w(e.set.weightValues[3]), "Mapped");
        for (StudyEngine.SensSeason r : e.sensitivity)
            t.add(r.season, r.weightCounts[0], r.weightCounts[1], r.weightCounts[2], r.weightCounts[3], String.format(Locale.ROOT, "%,d", r.mapped5));
        double[] l = e.set.weightLimits;
        String lim2 = StudyFigures.fmt0(l[2]), lim1 = StudyFigures.fmt0(l[1]), lim0 = StudyFigures.fmt0(l[0]);
        t.note = "The four weight columns sum to the mapped cell count in each row. " + (e.set.relativeWeights
                ? "Full weight applies to more than " + lim2 + " times the mean number of positions per occupied cell of the season. The remaining categories cover more than " + lim1 + " times, more than " + lim0 + " times and at most " + lim0 + " times this mean, respectively."
                : "Full weight applies to " + from(2) + " or more positions. The remaining categories cover " + from(1) + "\u2013" + lim2 + ", " + from(0) + "\u2013" + lim1 + " and 1\u2013" + lim0 + " positions, respectively.") + " A cell may appear in more than one season.";
        return t;
    }

    Table tableS2() {
        Table t = new Table("tableS2_hours", "Table S2. Seasonal distribution of hourly positions and full-weight cells", "Season", "All hours", "Mapped h", "Full h", "Cell share", "Hour share");
        for (StudyEngine.SensSeason r : e.sensitivity)
            t.add(r.season, String.format(Locale.ROOT, "%,d", r.allHours), String.format(Locale.ROOT, "%,d", r.mappedHours), String.format(Locale.ROOT, "%,d", r.fullHours),
                    f1(100.0 * r.weightCounts[0] / r.mapped5) + "%", f1(100.0 * r.fullHours / r.allHours) + "%");
        t.note = q().text("All hours counts every AQI-linked hourly position. Mapped h counts positions in mapped cells. Full h counts positions in mapped cells with W = " + w(e.set.weightValues[0]) + ". ")
                + "Cell share is the percentage of mapped cells with full weight. Hour share is the percentage of all linked hours in those full-weight cells.";
        return t;
    }

    static final String[] WORDS = {"zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten"};

    Table tableS6() {
        boolean hy = e.compareMethod.toLowerCase(Locale.ROOT).contains("hysplit");
        Table t = new Table("tableS3_compare", "Table S3. Cluster membership with " + (hy ? "the HYSPLIT clustering method" : "Ward's method") + " (comparison)",
                "ID", "Mean path", "Tracks", "Share", "Dist. km", "Matched", q().text("AQI"), "Anomaly");
        for (List<StudyEngine.ClusterStat> L : Arrays.asList(e.backCompare, e.fwdCompare)) {
            if (L == null) continue;
            for (StudyEngine.ClusterStat c : L) {
                boolean b = c.direction.equals("backward");
                t.add((b ? "B" : "F") + c.k, describe(c), String.format(Locale.ROOT, "%,d", c.n), f1(c.pc) + "%", f0(c.d72),
                        b ? String.valueOf(c.nAqi) : "\u2014", b ? m1(c.mean) : "\u2014", b ? sgn(c.anom) : "\u2014");
            }
        }
        t.note = "Same trajectories and " + WORDS[Math.min(e.set.clusters, 10)] + " clusters per direction as Table 2, grouped with " + (hy ? "the HYSPLIT clustering method (great-circle spatial variance, as in HYSPLIT's cluster program)" : "Ward's method")
                + q().text(". Clusters are numbered by the first trajectory in time order. Anomaly is the mean departure of matched arrivals from their verified month's mean AQI.");
        return t;
    }

    Table tableS3() {
        Table t = new Table("tableS3_within_month", "Table S3. Within-month estimates for the " + e.dirAdj() + " arrival share", "Indicator", "Unadjusted",
                "Within month", "95% interval", "Days");
        for (StudyEngine.Estimate x : e.contrasts) t.add(x.label, sgn(x.crude / 4), sgn(x.slope / 4), ci(x.lo / 4, x.hi / 4), x.n);
        t.note = q().text("AQI points per 25 percentage points of a day's arrivals ") + e.dirWord() + " of the receptor. Within-month estimates include a separate intercept for each year\u2013month.";
        return t;
    }

    Table tableS4() {
        Table t = new Table("tableS4_paths", "Table S4. Trajectory endpoints by season", "Direction", "Season", "Tracks", "Median 72 h km", "IQR km",
                e.dir() + " at " + e.set.lag + " h (%)", "South at " + e.set.lag + " h (%)", "20 km top");
        for (List<StudyEngine.PathStat> L : Arrays.asList(e.backPaths, e.fwdPaths)) {
            if (L == null) continue;
            for (StudyEngine.PathStat p : L)
                t.add(p.direction, p.season, p.n, f0(p.r50), f0(p.r25) + "\u2013" + f0(p.r75), f1(p.nw), f1(p.south), p.topKnown == 0 ? "\u2014" : p.top20);
        }
        t.note = "All UTC starts. Positions are counted at the given number of hours from the receptor (before arrival or after release).";
        return t.hours(hours());
    }

    Table tableS5() {
        Table t = new Table("tableS5_dispersion", "Table S5. Directional summaries of the pooled dispersion fields", "Experiment", "Direction", "Season",
                "Runs", "R50 km", "R90 km", "\u2264" + StudyFigures.fmt0(e.set.localKm) + " km (%)", ">" + StudyFigures.fmt0(e.set.farKm) + " km (%)",
                "North (%)", "South (%)", "West (%)", "East (%)");
        for (String exp : new String[]{"daily", "monthly"})
            for (String dir : new String[]{"backward", "forward"})
                for (int s = 0; s <= e.nSeasons(); s++) {
                    int ss = s == e.nSeasons() ? -1 : s;
                    StudyEngine.Footprint f = e.footprints.get(StudyEngine.fpKey(exp, dir, ss));
                    if (f == null) continue;
                    t.add(exp, dir, f.season, f.runs, f0(f.r50), f0(f.r90), f1(f.within), f1(f.beyond), f1(f.north), f1(f.south), f1(f.west), f1(f.east));
                }
        t.note = "Area-weighted shares of the in-grid response, pooled before normalisation. North/south and west/east exclude the receptor row or column.";
        return t;
    }

    Table tableS7() {
        Table t = new Table("tableS6_months", q().text("Table S6. Monthly AQI"), "Month", "Coverage", "Mean", "SD", "Median", "Min", "Max",
                ">" + StudyFigures.fmt0(e.set.high), "Mean incl. conflicts");
        for (StudyEngine.AqiStat s : e.aqiMonths)
            t.add(s.group, s.valid + "/" + s.days, m1(s.mean), m1(s.sd), m1(s.median), whole(s.min), whole(s.max), s.above, m1(s.allMean));
        return t;
    }

    Table tableS8() {
        List<String> h = new ArrayList<>(Arrays.asList("ID", "Tracks", "Days", q().text("Mean AQI"), ">" + StudyFigures.fmt0(e.set.high) + " (%)", "Anomaly"));
        h.addAll(Arrays.asList(e.seasonNames()));
        h.add("72 h end (lat, lon)");
        Table t = new Table("tableS7_cluster_seasons", "Table S7. Cluster detail by season and within-month anomaly", h.toArray(new String[0]));
        for (List<StudyEngine.ClusterStat> L : Arrays.asList(e.backClusters, e.fwdClusters)) {
            if (L == null) continue;
            for (StudyEngine.ClusterStat c : L) {
                List<Object> r = new ArrayList<>(Arrays.asList((c.direction.equals("backward") ? "B" : "F") + c.k, c.n, c.days, m1(c.mean), f1(c.above), sgn(c.anom)));
                for (int v : c.seasonCounts) r.add(v);
                r.add(String.format(Locale.ROOT, "%.2f, %.2f", c.lat72, c.lon72));
                t.add(r.toArray());
            }
        }
        t.note = q().text("Season counts use UTC start dates. Anomaly is the mean departure of matched arrivals from their verified month's mean AQI.");
        return t.hours(hours());
    }

    // ------------------------------------------------------------------ key numbers for the text

    public String summaryHtml() {
        StringBuilder b = new StringBuilder("<html><body style='font-family:Arial,sans-serif;font-size:10pt'>");
        b.append("<h3>Key numbers for the text</h3>");
        b.append("<p style='color:#555'>Every value is computed from the loaded inputs with the current settings.</p>");
        List<String[]> sec = sections();
        for (String[] s : sec) {
            b.append("<p><b>").append(esc(s[0])).append("</b></p><ul>");
            for (int i = 1; i < s.length; i++) b.append("<li>").append(esc(s[i])).append("</li>");
            b.append("</ul>");
        }
        return b.append("</body></html>").toString();
    }

    public String summaryText() {
        StringBuilder b = new StringBuilder("Key numbers for the text\r\n\r\n");
        for (String[] s : sections()) {
            b.append(s[0]).append("\r\n");
            for (int i = 1; i < s.length; i++) b.append("  - ").append(s[i]).append("\r\n");
            b.append("\r\n");
        }
        return b.toString();
    }

    /** A mean or difference, and a single value, as written in the key numbers. */
    private String k1(double v) { return e.fixed(v, 1, false); }
    private String num(double v) { return v == Math.rint(v) ? Quantity.number(v) : k1(v); }

    List<String[]> sections() {
        List<String[]> out = new ArrayList<>();
        String[] sn = e.seasonNames();
        if (e.aqiTable != null) {
            List<String> L = new ArrayList<>();
            L.add(q().text("AQI and seasons"));
            StudyEngine.Aqi a = e.aqi;
            StudyEngine.AqiStat all = e.aqiTable.get(0);
            int conflicts = 0, missing = 0;
            for (int s : a.status) { if (s == StudyEngine.CONFLICT) conflicts++; if (s == StudyEngine.MISSING) missing++; }
            L.add(String.format(Locale.ROOT, "%d verified days of %d calendar days (%.1f%%); %d date conflicts and %d days without a value.",
                    all.valid, all.days, 100.0 * all.valid / all.days, conflicts, missing));
            int imax = -1, imin = -1;
            for (int i = 0; i < a.n; i++) if (!Double.isNaN(a.value[i])) {
                if (imax < 0 || a.value[i] > a.value[imax]) imax = i;
                if (imin < 0 || a.value[i] < a.value[imin]) imin = i;
            }
            L.add(String.format(Locale.ROOT, "Daily %s averaged %s; it reached %s on %s and fell to %s on %s.", q().name, q().with(m1(all.mean)), q().with(num(a.value[imax])), a.date(imax), q().with(num(a.value[imin])), a.date(imin)));
            StudyEngine.AqiStat hi = null, lo = null;
            for (StudyEngine.AqiStat m : e.aqiMonths) if (!Double.isNaN(m.mean)) {
                if (hi == null || m.mean > hi.mean) hi = m;
                if (lo == null || m.mean < lo.mean) lo = m;
            }
            if (hi != null) L.add(String.format(Locale.ROOT, "Highest monthly mean %s (%s); lowest %s (%s).", m1(hi.mean), hi.group, m1(lo.mean), lo.group));
            int off = e.aqiTable.size() - e.nSeasons();
            StudyEngine.AqiStat w = e.aqiTable.get(off), m = e.aqiTable.get(off + e.contrastSeasons()[1]);
            L.add(String.format(Locale.ROOT, "%s mean %s vs %s mean %s: difference %s %s (%s when date conflicts are kept).",
                    w.group, k1(w.mean), m.group, k1(m.mean), k1(w.mean - m.mean), q().points(), k1(w.allMean - m.allMean)));
            L.add(String.format(Locale.ROOT, "%s had %d of the %d days above %s; %s had %d.", w.group, w.above2, all.above2, StudyFigures.fmt0(e.set.veryHigh), m.group, m.above2));
            if (e.aqiTable.size() >= 3 + e.nSeasons()) {
                StudyEngine.AqiStat y1 = e.aqiTable.get(1), y2 = e.aqiTable.get(off - 1);     // first and last year
                L.add(String.format(Locale.ROOT, "%s mean %s vs %s mean %s (difference %s); days above %s: %d vs %d.",
                        y2.group, k1(y2.mean), y1.group, k1(y1.mean), k1(y2.mean - y1.mean), StudyFigures.fmt0(e.set.veryHigh), y1.above2, y2.above2));
            }
            for (StudyEngine.AqiStat q : e.aqiMonths) if (q.valid < 20) L.add(q.group + " has only " + q.valid + " verified days.");
            out.add(L.toArray(new String[0]));
        }
        if (e.backClusters != null) {
            List<String> L = new ArrayList<>();
            L.add("Clusters");
            StudyEngine.ClusterStat big = null, top = null;
            for (StudyEngine.ClusterStat c : e.backClusters) {
                if (big == null || c.n > big.n) big = c;
                if (!Double.isNaN(c.mean) && (top == null || c.mean > top.mean)) top = c;
            }
            L.add(String.format(Locale.ROOT, "Most frequent incoming group B%d (%.1f%%); highest linked mean %s B%d (%.1f%%, mean %s).", big.k, big.pc, q().name, top.k, top.pc, k1(top.mean)));
            for (StudyEngine.ClusterStat c : e.backClusters)
                L.add(String.format(Locale.ROOT, "B%d: %d tracks, by season %s; within-month anomaly %s.", c.k, c.n, counts(c.seasonCounts), sgn(c.anom)));
            if (e.fwdClusters != null) {
                StudyEngine.ClusterStat fb = null, far = null;
                for (StudyEngine.ClusterStat c : e.fwdClusters) { if (fb == null || c.n > fb.n) fb = c; if (far == null || c.d72 > far.d72) far = c; }
                L.add(String.format(Locale.ROOT, "Largest forward group F%d (%.1f%%); farthest F%d (median %,.0f km).", fb.k, fb.pc, far.k, far.d72));
                int winter = 0;
                for (StudyEngine.ClusterStat c : e.fwdClusters) winter += c.seasonCounts[0];
                for (StudyEngine.ClusterStat c : e.fwdClusters) if (c.seasonCounts[0] * 2 > winter)
                    L.add(String.format(Locale.ROOT, "F%d included %d of %d %s departures.", c.k, c.seasonCounts[0], winter, sn[0].toLowerCase(Locale.ROOT)));
            }
            out.add(L.toArray(new String[0]));
        }
        if (e.fwdPaths != null) {
            List<String> L = new ArrayList<>();
            L.add("Forward model top");
            int n20 = 0, known = 0;
            for (int top : e.fwd.top) if (top > 0) known++;
            List<Double> all = new ArrayList<>(), ok = new ArrayList<>();
            for (int i = 0; i < e.fwd.n(); i++) { all.add(e.fwd.d72[i]); if (e.fwd.top[i] <= 10000) ok.add(e.fwd.d72[i]); if (e.fwd.top[i] > 10000) n20++; }
            if (known == 0) L.add(String.format(Locale.ROOT, "The model top of the %d forward paths is not known (File-Provenance.csv is not in the trajectory folder); median displacement %.0f km.",
                    e.fwd.n(), StudyEngine.quantile(all.stream().mapToDouble(Double::doubleValue).sorted().toArray(), .5)));
            else L.add((known < e.fwd.n() ? "The model top is known for " + known + " paths only. " : "") + String.format(Locale.ROOT, "%d of %d forward paths use a model top above 10 km; median displacement %.0f km overall, %.0f km for the others.",
                    n20, e.fwd.n(), StudyEngine.quantile(all.stream().mapToDouble(Double::doubleValue).sorted().toArray(), .5),
                    StudyEngine.quantile(ok.stream().mapToDouble(Double::doubleValue).sorted().toArray(), .5)));
            out.add(L.toArray(new String[0]));
        }
        if (e.cellSummaries != null) {
            List<String> L = new ArrayList<>();
            L.add("PSCF and CWT cells");
            StudyEngine.CellSummary all = e.cellSummaries.get(e.cellSummaries.size() - 1);
            L.add(String.format(Locale.ROOT, "Verified arrivals contributed %,d hourly positions to %,d occupied cells.", all.positions, all.cells));
            for (StudyEngine.CellSummary s : e.cellSummaries) {
                if (s.season.equals("All")) continue;
                L.add(String.format(Locale.ROOT, "%s: %d mapped full-weight cells (%s, \u2265 %d dates), %d with WPSCF \u2265 0.80 at %s > %s and %d at %s > %s; max WCWT %s%s.",
                        s.season, s.full, top(e.set.weightLimits[2], false), e.set.minDays, s.full80, q().name, StudyFigures.fmt0(e.set.high), s.fullAbove80High2, q().name, StudyFigures.fmt0(e.set.veryHigh), q().with(k1(s.maxWcwt5)),
                        s.maxCell == null ? "" : String.format(Locale.ROOT, " at %s, %s (%d positions, %d days)", deg(s.maxCell.y, "N", "S"), deg(TdumpParser.wrapLon(s.maxCell.x), "E", "W"), s.maxCell.n, s.maxCell.days)));
            }
            out.add(L.toArray(new String[0]));
        }
        if (e.backPaths != null) {
            List<String> L = new ArrayList<>();
            L.add("Direction at " + e.set.lag + " hours before arrival");
            for (StudyEngine.PathStat p : e.backPaths)
                L.add(String.format(Locale.ROOT, "%s: %.1f%% " + e.dirWord() + ", %.1f%% south of the receptor; median " + hours() + " h distance %.0f km.", p.season, p.nw, p.south, p.r50));
            if (e.nwShare != null) {
                double sAll = 0, sNone = 0; int nAll = 0, nNone = 0;
                for (int d = 0; d < e.aqi.n; d++) {
                    if (Double.isNaN(e.aqi.value[d]) || Double.isNaN(e.nwShare[d])) continue;
                    if (e.nwShare[d] == 1) { sAll += e.aqi.value[d]; nAll++; }
                    if (e.nwShare[d] == 0) { sNone += e.aqi.value[d]; nNone++; }
                }
                L.add(String.format(Locale.ROOT, "%d days with all arrivals " + e.dir() + " averaged %s %s; %d with none averaged %s.", nAll, k1(sAll / nAll), q().unit.isEmpty() ? q().name : q().unit, nNone, k1(sNone / nNone)));
            }
            for (StudyEngine.Estimate x : e.contrasts)
                L.add(String.format(Locale.ROOT, "%s: unadjusted %s, within month %s %s per 25 percentage points (%d days).", x.label, sgn(x.crude / 4), sgn(x.slope / 4), ci(x.lo / 4, x.hi / 4), x.n));
            out.add(L.toArray(new String[0]));
        }
        if (!e.retention.isEmpty()) {
            List<String> L = new ArrayList<>();
            L.add("Transport direction and local retention");
            StudyEngine.Estimate one = e.retention.get(0), both = e.retention.get(1);
            L.add(String.format(Locale.ROOT, "Correlation r = %.2f, variance inflation %.2f.", both.corr, both.vif));
            L.add(String.format(Locale.ROOT, "Direction only %s; with retention %s %s; retention %s %s (n = %d).", sgn(one.slope / 4), sgn(both.slope / 4),
                    ci(both.lo / 4, both.hi / 4), sgn(both.slope2 / 4), ci(both.lo2 / 4, both.hi2 / 4), both.n));
            L.add(String.format(Locale.ROOT, "Within-month R\u00b2 %.3f \u2192 %.3f; within-month SD %s %s.", both.r2one, both.r2, k1(both.sdWithin), q().points()));
            for (int s = 2; s < e.retention.size(); s++) {
                StudyEngine.Estimate x = e.retention.get(s);
                L.add(String.format(Locale.ROOT, "%s: direction %s %s, retention %s %s (n = %d).", x.label, sgn(x.slope / 4), ci(x.lo / 4, x.hi / 4), sgn(x.slope2 / 4), ci(x.lo2 / 4, x.hi2 / 4), x.n));
            }
            out.add(L.toArray(new String[0]));
        }
        if (!e.footprints.isEmpty()) {
            List<String> L = new ArrayList<>();
            L.add("Dispersion");
            int[] cs = e.contrastSeasons();
            for (int s : cs) {
                StudyEngine.Footprint b = e.footprints.get(StudyEngine.fpKey("daily", "backward", s)), f = e.footprints.get(StudyEngine.fpKey("daily", "forward", s));
                if (b != null && f != null)
                    L.add(String.format(Locale.ROOT, "%s: %.1f%% of backward weight north and %.1f%% south; forward %.1f%% north and %.1f%% south.", sn[s], b.north, b.south, f.north, f.south));
            }
            StudyEngine.Footprint b0 = e.footprints.get(StudyEngine.fpKey("daily", "backward", cs[0])), b1 = e.footprints.get(StudyEngine.fpKey("daily", "backward", cs[1]));
            if (b0 != null && b1 != null)
                L.add(String.format(Locale.ROOT, "Daily backward share beyond %s km: %.1f%% (%s) to %.1f%% (%s).", StudyFigures.fmt0(e.set.farKm), b0.beyond, sn[cs[0]], b1.beyond, sn[cs[1]]));
            StudyEngine.Footprint da = e.footprints.get(StudyEngine.fpKey("daily", "backward", -1)), ma = e.footprints.get(StudyEngine.fpKey("monthly", "backward", -1));
            StudyEngine.Footprint df = e.footprints.get(StudyEngine.fpKey("daily", "forward", -1)), mf = e.footprints.get(StudyEngine.fpKey("monthly", "forward", -1));
            if (da != null && ma != null) L.add(String.format(Locale.ROOT, "Beyond %s km, backward: whole months %.1f%% vs daily runs %.1f%%.", StudyFigures.fmt0(e.set.farKm), ma.beyond, da.beyond));
            if (df != null && mf != null) L.add(String.format(Locale.ROOT, "Beyond %s km, forward: %.1f%% (daily) to %.1f%% (whole months).", StudyFigures.fmt0(e.set.farKm), df.beyond, mf.beyond));
            if (e.backPaths != null && b0 != null && b1 != null)
                L.add(String.format(Locale.ROOT, "Median " + hours() + " h distance of incoming endpoints vs backward R50: %s %.0f km vs %.0f km; %s %.0f km vs %.0f km.",
                        sn[cs[0]], e.backPaths.get(1 + cs[0]).r50, b0.r50, sn[cs[1]], e.backPaths.get(1 + cs[1]).r50, b1.r50));
            long nd = e.runs.stream().filter(r -> r.experiment.equals("daily")).count(), nm = e.runs.stream().filter(r -> r.experiment.equals("monthly")).count();
            L.add(nd + " daily and " + nm + " whole-month concentration files were read.");
            out.add(L.toArray(new String[0]));
        }
        return out;
    }

    String counts(int[] c) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < c.length; i++) { if (i > 0) b.append(", "); b.append(e.seasonNames()[i]).append(' ').append(c[i]); }
        return b.toString();
    }
}
