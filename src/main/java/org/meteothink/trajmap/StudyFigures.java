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
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.List;

/**
 * Manuscript-style figures for the AQI / transport study, drawn with Java2D in points on a
 * 512 pt wide page (same sizes, colours, class limits and map windows as the paper's figures).
 */
public class StudyFigures {

    public static final String[] TITLES = {
            "Figure 1. Regional paths of air reaching and leaving the city (hourly positions)",
            "Figure 2. Daily AQI and monthly means",
            "Figure 3. Mean paths of the clusters in each direction",
            "Figure 4. Weighted PSCF by season",
            "Figure 5. Weighted CWT of AQI by season",
            "Figure 6. Within-month estimates and days by arrival share",
            "Figure 7. Transport direction and local retention",
            "Figure 8. Seasonal shares of the pooled 72-hour fields",
            "Figure 9. Whole-month dispersion fields",
            "Figure S1. Seasonal mean paths, arrivals",
            "Figure S2. Seasonal mean paths, departures"};
    public static final String[] FILES = {"fig1_residence", "fig2_timeline", "fig3_paths", "fig4_wpscf", "fig5_wcwt",
            "fig6_association", "fig7_retention", "fig8_daily_dispersion", "fig9_monthly_dispersion",
            "figS1_seasonal_paths_backward", "figS2_seasonal_paths_forward"};

    static final Color INK = c("172D43"), SLATE = c("465F70"), BLUE = c("185C85"), TEAL = c("007B78"), RED = c("B33B1C"),
            SUB = c("496372"), GRID = c("D8E2E7"), WHITE = Color.WHITE;
    static final String[] RAMP = {"BBDDF0", "589CD2", "205CB1", "128A89", "8EBE53", "F5C244", "E6782F", "AE2F27"};
    static final String[] DENS = {"A7D9DE", "61B9C0", "20888E", "165C83", "1B355D"};
    static final String[] CLUS = {"126591", "B63724", "008776", "7D4992", "CE7710", "5B7F2B", "8C564B", "D4458B", "4D4D4D", "17BECF"};
    static final String[] SEASON_FILL = {"E3EBF3", "F9EEE2", "DBF0EF", "EEE7F2"};

    static Color c(String h) { return new Color(Integer.parseInt(h.startsWith("#") ? h.substring(1) : h, 16)); }
    static Color mix(Color a, Color b, double f) {
        return new Color((int) Math.round(a.getRed() * (1 - f) + b.getRed() * f), (int) Math.round(a.getGreen() * (1 - f) + b.getGreen() * f),
                (int) Math.round(a.getBlue() * (1 - f) + b.getBlue() * f));
    }
    static String hex(Color c) { return String.format(Locale.ROOT, "%02X%02X%02X", c.getRed(), c.getGreen(), c.getBlue()); }

    final StudyEngine e;
    Graphics2D g;
    static String family;

    public StudyFigures(StudyEngine e) { this.e = e; }

    /** Which figures have their data. */
    public boolean available(int fig) {
        switch (fig) {
            case 0: return e.back != null || e.fwd != null;
            case 1: return e.aqi != null;
            case 2: return e.backClusters != null || e.fwdClusters != null;
            case 3: case 4: return e.seasonCells != null;
            case 5: return !e.contrasts.isEmpty();
            case 6: return !e.retention.isEmpty();
            case 7: return e.footprints.containsKey(StudyEngine.fpKey("daily", "backward", 0)) || e.footprints.containsKey(StudyEngine.fpKey("daily", "forward", 0));
            case 8: return e.footprints.containsKey(StudyEngine.fpKey("monthly", "backward", -1)) || e.footprints.containsKey(StudyEngine.fpKey("monthly", "forward", -1));
            case 9: return e.backClusters != null;
            case 10: return e.fwdClusters != null;
        }
        return false;
    }

    public int height(int fig) {
        switch (fig) {
            case 0: return 190;
            case 1: return 221;
            case 2: return 165;
            case 3: case 4: case 7: return 388;
            case 5: return CHART.fig6Design == 1 ? 232 : 201;
            case 6: return CHART.fig7Design == 1 ? 236 : 210;
            case 8: return 211;
            default: return 485;
        }
    }

    public static final double WIDTH = 512;

    public void draw(Graphics2D g2, int fig) {
        g = g2;
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setColor(WHITE);
        g.fill(new Rectangle2D.Double(0, 0, WIDTH, height(fig)));
        if (!available(fig)) {
            label(20, 40, "No data for this figure: load the inputs it needs (see the Inputs dialog).", 9, SUB, false, 'l');
            return;
        }
        switch (fig) {
            case 0: twoMaps(true); break;
            case 1: timeline(); break;
            case 2: twoMaps(false); break;
            case 3: seasonCells(true); break;
            case 4: seasonCells(false); break;
            case 5: if (CHART.fig6Design == 1) barTable(); else association(); break;
            case 6: if (CHART.fig7Design == 1) retentionTable(); else retention(); break;
            case 7: dispersion("daily"); break;
            case 8: dispersion("monthly"); break;
            case 9: seasonalPaths(e.back, e.backClusters); break;
            case 10: seasonalPaths(e.fwd, e.fwdClusters); break;
        }
    }

    /** The figure's colour key: {title, colors[], words[], x, y, width} in figure points, or null. */
    public Object[] keySpec(int fig) {
        String[] dens = {"5\u20139", "10\u201329", "30\u201399", "100\u2013299", "300+"};
        String[] disp = {"0.00001", "0.0001", "0.001", "0.003", "0.01", "0.03", "0.1", "1+"};
        switch (fig) {
            case 0: return new Object[]{"Hourly positions per 0.5\u00b0 cell", MAP.dens, dens, 142.0, 167.0, 363.0};
            case 3: return new Object[]{"Weighted PSCF", MAP.ramp45, new String[]{"<0.05", "0.05\u20130.10", "0.10\u20130.20", "0.20\u20130.40", "0.40\u20130.60", "0.60\u20130.80", "0.80\u20130.95", "\u22650.95"}, 0.0, 364.0, 512.0};
            case 4: return new Object[]{"Weighted CWT of " + q().label(), MAP.ramp45, classWords(cwtClasses()), 0.0, 364.0, 512.0};
            case 7: return new Object[]{"Share of the full grid per cell (%)", MAP.ramp89, disp, 0.0, (double) (height(7) - 24), 512.0};
            case 8: return new Object[]{"Share of the full grid per cell (%)", MAP.ramp89, disp, 0.0, (double) (height(8) - 24), 512.0};
        }
        return null;
    }

    // ------------------------------------------------------------------ primitives (y = from top; text y = baseline)

    static Font font(double size, boolean bold) {
        if (family == null) family = Fonts.FAMILY;
        return new Font(family, bold ? Font.BOLD : Font.PLAIN, 10).deriveFont((float) size);
    }

    /** Figure-to-frame mapping used when a Layout page collects the texts (frame = offset + scale * figure). */
    public double ox = 0, oy = 0, os = 1;

    void label(double x, double y, String t, double size, Color col, boolean bold, char align) {
        g.setFont(font(size, bold));
        g.setColor(col);
        double w = g.getFontMetrics().getStringBounds(t, g).getWidth();
        if (align == 'm') x -= w / 2;
        else if (align == 'r') x -= w;
        if (LayoutElement.PlotStyle.collect != null) {
            LayoutElement.PlotStyle.collect.add(new LayoutElement.TextItem(t, ox + x * os, oy + y * os, font(size * os, bold), col, false, false, null));
            return;
        }
        if (LayoutElement.PlotStyle.hideTexts) return;
        g.drawString(t, (float) x, (float) y);
    }

    void box(double x, double y, double w, double h, Color fill, Color stroke, double lw) {
        Rectangle2D r = new Rectangle2D.Double(x, y, w, h);
        if (fill != null) { g.setColor(fill); g.fill(r); }
        if (stroke != null) { g.setColor(stroke); g.setStroke(new BasicStroke((float) lw)); g.draw(r); }
    }

    void box(double x, double y, double w, double h, Color fill) { box(x, y, w, h, fill, null, 0); }

    void dot(double x, double y, double r, Color fill, Color edge, double lw) {
        Ellipse2D el = new Ellipse2D.Double(x - r, y - r, 2 * r, 2 * r);
        g.setColor(fill);
        g.fill(el);
        if (edge != null) { g.setColor(edge); g.setStroke(new BasicStroke((float) lw)); g.draw(el); }
    }

    void line(double x, double y, double x2, double y2, Color col, double lw) {
        g.setColor(col);
        g.setStroke(new BasicStroke((float) lw, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new Line2D.Double(x, y, x2, y2));
    }

    void dashed(double x, double y, double x2, double y2, Color col, double lw) {
        g.setColor(col);
        g.setStroke(new BasicStroke((float) lw, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 1f, new float[]{3, 2}, 0));
        g.draw(new Line2D.Double(x, y, x2, y2));
    }

    void trace(double[] xs, double[] ys, Color col, double lw) {
        Path2D p = new Path2D.Double();
        for (int i = 0; i < xs.length; i++) { if (i == 0) p.moveTo(xs[i], ys[i]); else p.lineTo(xs[i], ys[i]); }
        g.setColor(col);
        g.setStroke(new BasicStroke((float) lw, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(p);
    }

    void panel(double x, double y, String t) { label(x, y, t, 9.2, INK, true, 'l'); }

    void key(double x, double y, double width, String[] colors, String[] words, String title) {
        if (LayoutElement.PlotStyle.hideLegend) return;
        layer("Legend");
        if (title != null && !title.isEmpty()) label(0, y + 7, title, 8, INK, true, 'l');
        double dx = width / colors.length;
        for (int i = 0; i < colors.length; i++) {
            box(x + i * dx, y, dx - .5, 7, c(colors[i]));
            label(x + (i + .5) * dx, y + 17, words[i], 7.55, INK, false, 'm');
        }
    }

    void layer(String name) { SvgGraphics2D.layer(g, name); }

    // ------------------------------------------------------------------ map frame

    static List<double[][]> borders;

    /** MeteoInfo country boundaries (map/country.shp), else the plugin's Natural Earth lines. */
    static synchronized List<double[][]> borders() {
        if (borders != null) return borders;
        borders = new ArrayList<>();
        File shp = findCountryShp();
        if (shp != null) {
            try { readShp(shp, borders); } catch (Exception ex) { borders.clear(); }
        }
        if (borders.isEmpty()) {
            for (List<CoastlineData.Segment> l : Arrays.asList(CoastlineData.getCoastlines(), CoastlineData.getBoundaries()))
                for (CoastlineData.Segment s : l) borders.add(new double[][]{s.lons, s.lats});
        }
        return borders;
    }

    static File findCountryShp() {
        List<File> c = new ArrayList<>();
        String ud = System.getProperty("user.dir");
        if (ud != null) { c.add(new File(ud, "map/country.shp")); c.add(new File(new File(ud).getParentFile(), "map/country.shp")); }
        try {
            File jar = new File(StudyFigures.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            File p = jar.getParentFile();
            for (int i = 0; i < 4 && p != null; i++, p = p.getParentFile()) c.add(new File(p, "map/country.shp"));
        } catch (Exception ignored) { }
        for (File f : c) if (f.isFile()) return f;
        return null;
    }

    static void readShp(File f, List<double[][]> out) throws IOException {
        byte[] b = Files.readAllBytes(f.toPath());
        ByteBuffer bb = ByteBuffer.wrap(b);
        int pos = 100;
        while (pos + 8 <= b.length) {
            bb.order(ByteOrder.BIG_ENDIAN);
            int n = bb.getInt(pos + 4) * 2;
            pos += 8;
            if (pos + n > b.length) break;
            if (n >= 44) {
                bb.order(ByteOrder.LITTLE_ENDIAN);
                int type = bb.getInt(pos);
                if (type == 5 || type == 3) {
                    double x0 = bb.getDouble(pos + 4), y0 = bb.getDouble(pos + 12), x1 = bb.getDouble(pos + 20), y1 = bb.getDouble(pos + 28);
                    int np = bb.getInt(pos + 36), num = bb.getInt(pos + 40);
                    {                                                    // whole world: maps clip to their own extent
                        int[] idx = new int[np + 1];
                        for (int i = 0; i < np; i++) idx[i] = bb.getInt(pos + 44 + 4 * i);
                        idx[np] = num;
                        int base = pos + 44 + 4 * np;
                        for (int q = 0; q < np; q++) {
                            int a = idx[q], s = idx[q + 1];
                            double[] xs = new double[s - a], ys = new double[s - a];
                            double mnx = 1e9, mxx = -1e9, mny = 1e9, mxy = -1e9;
                            for (int k = a; k < s; k++) {
                                xs[k - a] = bb.getDouble(base + 16 * k); ys[k - a] = bb.getDouble(base + 16 * k + 8);
                                mnx = Math.min(mnx, xs[k - a]); mxx = Math.max(mxx, xs[k - a]); mny = Math.min(mny, ys[k - a]); mxy = Math.max(mxy, ys[k - a]);
                            }
                            if (Math.max(mxx - mnx, mxy - mny) < .10) continue;
                            out.add(new double[][]{xs, ys});
                        }
                    }
                }
            }
            pos += n;
        }
    }

    class MapFrame {
        final double x, y, w, h, L, R, D, U;
        final int[] xt, yt;
        Shape oldClip;

        MapFrame(double x, double y, double w, double h, double[] ext) {
            this.x = x; this.y = y; this.w = w; this.h = h;
            L = ext[0]; R = ext[1]; D = ext[2]; U = ext[3];
            List<Integer> a = new ArrayList<>(), b = new ArrayList<>();
            int sx = R - L > 120 ? 30 : R - L > 60 ? 20 : R - L < 20 ? 5 : 10, sy = U - D > 90 ? 30 : U - D > 50 ? 20 : U - D < 20 ? 5 : 10;
            for (int v = (int) (sx * Math.ceil((L + 2) / sx)); v <= R - 2; v += sx) a.add(v);
            for (int v = (int) (sy * Math.ceil((D + 1) / sy)); v <= U - 1; v += sy) b.add(v);
            xt = a.stream().mapToInt(Integer::intValue).toArray();
            yt = b.stream().mapToInt(Integer::intValue).toArray();
            layer("Map frame");
            box(x, y, w, h, c(MAP.bg));
            oldClip = g.getClip();
            g.clip(new Rectangle2D.Double(x, y, w, h));
            LayoutElement.resync(g);
            if (MAP.showGrid) {
                for (int t : xt) line(px(t), y, px(t), y + h, c(MAP.grid), .38);
                for (int t : yt) line(x, py(t), x + w, py(t), c(MAP.grid), .38);
            }
        }

        double px(double lon) { return x + (lon - L) * w / (R - L); }
        double py(double lat) { return y + (U - lat) * h / (U - D); }

        void cell(double cx, double cy, double r, Color col) {
            double dx = w / (R - L), dy = h / (U - D);
            box(px(cx - r / 2), py(cy + r / 2), dx * r + .065, dy * r + .065, col);
        }

        void context(boolean light) {
            layer("Boundaries");
            g.setColor(light ? mix(c(MAP.border), Color.WHITE, .35) : c(MAP.border));
            g.setStroke(new BasicStroke((float) (light ? .36 : .44), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            Path2D p = new Path2D.Double();
            for (int turn = -360; turn <= 360; turn += 360) {          // a full turn is added for windows that pass the date line
                if (turn < 0 && L - 1 >= -180 || turn > 0 && R + 1 <= 180) continue;
                for (double[][] t : borders()) {
                    double[] xs = t[0], ys = t[1];
                    boolean pen = false;
                    for (int j = 0; j < xs.length; j++) {
                        double lo = xs[j] + turn;
                        boolean in = lo > L - 1 && lo < R + 1 && ys[j] > D - 1 && ys[j] < U + 1;
                        if (!in) { pen = false; continue; }
                        if (!pen) p.moveTo(px(lo), py(ys[j])); else p.lineTo(px(lo), py(ys[j]));
                        pen = true;
                    }
                }
            }
            g.draw(p);
        }

        void finish(boolean city) {
            layer("Receptor");
            double dx = px(e.set.lon0), dy = py(e.set.lat0);
            dot(dx, dy, 2.9, INK, WHITE, .9);
            dot(dx, dy, .93, WHITE, null, 0);
            if (city) { box(dx + 4, dy - 8, 26, 10, WHITE); label(dx + 6, dy - .4, e.city(), 7.4, INK, true, 'l'); }
            g.setClip(oldClip);
            LayoutElement.resync(g);
            layer("Map frame");
            box(x, y, w, h, null, c(MAP.frame), .48);
            layer("Axis labels");
            for (int t : xt) label(px(t), y + h + 10, Trajectory3DFrame.lonLabel(t), 7.3, SUB, false, 'm');
            for (int t : yt) label(x - 3, py(t) + 2.3, Trajectory3DFrame.latLabel(t), 7.3, SUB, false, 'r');
        }
    }

    /** Map window relative to the receptor (offsets taken from the Dhaka paper). */
    double[] ext(double l, double r, double d, double u, StudyEngine.Tracks t, List<StudyEngine.ClusterStat> paths) {
        double la0 = e.set.lat0, lo0 = e.set.lon0;
        double[] paper = {lo0 + l - 90.4248, lo0 + r - 90.4248, la0 + d - 23.796, la0 + u - 23.796};
        if (t == null || t.n() == 0 || SeasonalReport.haversineKm(23.796, 90.4248, la0, lo0) < 50) return paper;
        // other sites: the window that holds 96 % of the hourly positions and the mean paths, in the shape of the panel
        int H = t.nHours, n = t.n() * H, k = 0;
        double[] x = new double[n], y = new double[n];
        for (int i = 0; i < t.n(); i++) for (int a = 1; a <= H; a++, k++) { x[k] = t.lon[i][a]; y[k] = t.lat[i][a]; }
        Arrays.sort(x); Arrays.sort(y);
        double L = Math.min(lo0, StudyEngine.quantile(x, .02)), R = Math.max(lo0, StudyEngine.quantile(x, .98));
        double D = Math.min(la0, StudyEngine.quantile(y, .02)), U = Math.max(la0, StudyEngine.quantile(y, .98));
        if (paths != null) for (StudyEngine.ClusterStat c : paths) for (double[] p : c.path) {
            L = Math.min(L, p[1]); R = Math.max(R, p[1]); D = Math.min(D, p[0]); U = Math.max(U, p[0]);
        }
        double w = Math.max(10, (R - L) * 1.12), h = (U - D) * 1.12;
        double shape = (r - l) / (u - d) * Math.cos(Math.toRadians(23.796)) / Math.max(.35, Math.cos(Math.toRadians(la0)));
        if (w < h * shape) w = h * shape; else h = w / shape;
        double cx = (L + R) / 2, cy = (D + U) / 2;
        if (h < 180) cy = Math.max(-90 + h / 2, Math.min(90 - h / 2, cy));
        return new double[]{cx - w / 2, cx + w / 2, cy - h / 2, cy + h / 2};
    }

    static int classOf(double[] cuts, double v) {   // numpy searchsorted(side='right')
        int i = 0;
        while (i < cuts.length && v >= cuts[i]) i++;
        return i;
    }

    // ------------------------------------------------------------------ Figures 1 and 3

    void twoMaps(boolean residence) {
        double[] cutsD = {10, 30, 100, 300};
        for (int j = 0; j < 2; j++) {
            StudyEngine.Tracks t = j == 0 ? e.back : e.fwd;
            List<StudyEngine.ClusterStat> cs = j == 0 ? e.backClusters : e.fwdClusters;
            double x = 23 + j * 260;
            layer("Titles");
            panel(x, 10, j == 0 ? "a   Arrivals in " + e.city() : "b   Departures from " + e.city() + (t == null ? " (no forward trajectories)" : ""));
            MapFrame mp = new MapFrame(x, 17, 227, 129, j == 0 ? ext(60, 103, 6, 34, t, cs) : ext(76, 121, 8, 36, t, cs));
            if (t == null) { mp.context(!residence); mp.finish(residence); continue; }
            if (residence) {
                layer("Hourly positions");
                Map<Long, Integer> cnt = new HashMap<>();
                for (int i = 0; i < t.n(); i++)
                    for (int a = 1; a <= t.nHours; a++) {
                        long k = (long) Math.floor(t.lat[i][a] * 2) * 100000L + (long) Math.floor(t.lon[i][a] * 2) + 50000;
                        cnt.merge(k, 1, Integer::sum);
                    }
                Field fl = new Field(mp, 0, .5, cutsD, MAP.dens, true);
                for (Map.Entry<Long, Integer> en : cnt.entrySet()) {
                    if (en.getValue() < 5) continue;
                    long k = en.getKey();
                    long yy = Math.floorDiv(k, 100000L), xx = k - yy * 100000L - 50000;
                    if (xx > 50000) { yy++; xx -= 100000; }
                    fl.add(xx / 2.0 + .25, yy / 2.0 + .25, en.getValue());
                }
                fl.draw();
                mp.context(false);
                mp.finish(true);
            } else {
                mp.context(true);
                if (cs != null) {
                    layer("Cluster mean paths");
                    int[][] off = j == 0 ? new int[][]{{-3, -9}, {-8, 0}, {-6, 7}, {-9, 1}, {0, 8}} : new int[][]{{0, 9}, {8, 4}, {9, 0}, {-7, 7}, {1, -9}};
                    for (StudyEngine.ClusterStat cl : cs) {
                        if (cl.n == 0) continue;
                        Color col = c(CLUS[(cl.k - 1) % CLUS.length]);
                        double[] xs = new double[cl.path.length], ys = new double[cl.path.length];
                        for (int a = 0; a < xs.length; a++) { xs[a] = mp.px(cl.path[a][1]); ys[a] = mp.py(cl.path[a][0]); }
                        trace(xs, ys, WHITE, 2.65);
                        trace(xs, ys, col, 1.75);
                        for (int u : new int[]{24, 48}) if (u < xs.length) dot(xs[u], ys[u], 1.75, WHITE, col, .9);
                        double xx = xs[xs.length - 1], yy = ys[ys.length - 1];
                        double ddx, ddy;
                        if (cl.k <= 5) { ddx = off[cl.k - 1][0]; ddy = off[cl.k - 1][1]; }
                        else {   // outward from the receptor
                            double vx = xx - mp.px(e.set.lon0), vy = yy - mp.py(e.set.lat0), n = Math.max(1e-6, Math.hypot(vx, vy));
                            ddx = 9 * vx / n; ddy = 9 * vy / n;
                        }
                        dot(xx, yy, 2.1, col, null, 0);
                        dot(xx + ddx, yy + ddy, 5.8, col, WHITE, .6);
                        label(xx + ddx, yy + ddy + 2.5, String.valueOf(cl.k), 7.4, WHITE, true, 'm');
                    }
                }
                mp.finish(false);
            }
        }
        if (residence) key(142, 167, 363, MAP.dens, new String[]{"5\u20139", "10\u201329", "30\u201399", "100\u2013299", "300+"}, "Hourly positions per 0.5\u00b0 cell");
    }

    // ------------------------------------------------------------------ Figure 2

    /** Look and content of Figure 2 (daily AQI and monthly means). */
    public static class Fig2Style {
        public String family = "";                       // "" = figure font
        public double fontScale = 1;
        public int band = 0;                              // 0 seasons, 1 AQI categories, 2 none
        public int colorBy = 0;                           // 0 threshold, 1 AQI category, 2 season
        public int points = 0;                            // 0 dots, 1 line, 2 dots + line, 3 none
        public int summary = 0;                           // 0 mean bars, 1 box plots, 2 mean +/- SD, 3 none
        public Color[] seasonFill = {c("E3EBF3"), c("F9EEE2"), c("DBF0EF"), c("EEE7F2")};
        public Color[] seasonDot = {c("3B6EA5"), c("C9852F"), c("2A9D8F"), c("8E5BA8")};
        public Color low = c("40779B"), high = c("C36949"), mean = INK, threshold = RED, line = c("7C8995"),
                excluded = c("673C69"), conflict = c("8A8A8A"), background = WHITE, grid = WHITE;
        public double dotSize = 1.05, meanWidth = 2.1, thresholdWidth = .7, lineWidth = .6;
        public boolean dashed = true, showThreshold = true, showGrid = true, showExcluded = true, showConflicts = false,
                showLegend = true, showMonths = true, showYears = true, showNote = true;
        public double thresholdValue = Double.NaN;        // NaN = study threshold
        public double yMin = 25, yMax = 380, yStep = 50;
        public String axisTitle = "AQI", meanLabel = "Mean", note = "";   // "" = automatic note
        public String[] legendNames = new String[0];      // custom season / category names (empty = automatic)

        public static final String[] CATS = {"Good", "Moderate", "Caution", "Unhealthy", "Very unhealthy", "Extremely unhealthy"};
        public static final double[] CAT_TOP = {50, 100, 150, 200, 300, 500};
        public Color[] catColor = {c("3FA34D"), c("D9C400"), c("F08C1E"), c("D93B2B"), c("8E3B9E"), c("7A1F2B")};

        public int category(double v) { for (int i = 0; i < CAT_TOP.length; i++) if (v <= CAT_TOP[i]) return i; return CAT_TOP.length - 1; }

        public Fig2Style copy() {
            Fig2Style f = new Fig2Style();
            f.family = family; f.fontScale = fontScale; f.band = band; f.colorBy = colorBy; f.points = points; f.summary = summary;
            f.seasonFill = seasonFill.clone(); f.seasonDot = seasonDot.clone(); f.catColor = catColor.clone();
            f.low = low; f.high = high; f.mean = mean; f.threshold = threshold; f.line = line; f.excluded = excluded; f.conflict = conflict;
            f.background = background; f.grid = grid;
            f.dotSize = dotSize; f.meanWidth = meanWidth; f.thresholdWidth = thresholdWidth; f.lineWidth = lineWidth;
            f.dashed = dashed; f.showThreshold = showThreshold; f.showGrid = showGrid; f.showExcluded = showExcluded; f.showConflicts = showConflicts;
            f.showLegend = showLegend; f.showMonths = showMonths; f.showYears = showYears; f.showNote = showNote;
            f.thresholdValue = thresholdValue; f.yMin = yMin; f.yMax = yMax; f.yStep = yStep;
            f.axisTitle = axisTitle; f.meanLabel = meanLabel; f.note = note; f.legendNames = legendNames.clone();
            return f;
        }

        public void save(java.util.prefs.Preferences p) {
            p.put("f2.family", family); p.putDouble("f2.fs", fontScale); p.putInt("f2.band", band); p.putInt("f2.colorBy", colorBy);
            p.putInt("f2.points", points); p.putInt("f2.summary", summary);
            for (int i = 0; i < 4; i++) { p.putInt("f2.sf" + i, seasonFill[i].getRGB()); p.putInt("f2.sd" + i, seasonDot[i].getRGB()); }
            for (int i = 0; i < 6; i++) p.putInt("f2.cat" + i, catColor[i].getRGB());
            p.putInt("f2.low", low.getRGB()); p.putInt("f2.high", high.getRGB()); p.putInt("f2.mean", mean.getRGB()); p.putInt("f2.thr", threshold.getRGB());
            p.putInt("f2.line", line.getRGB()); p.putInt("f2.exc", excluded.getRGB()); p.putInt("f2.con", conflict.getRGB());
            p.putInt("f2.bg", background.getRGB()); p.putInt("f2.grid", grid.getRGB());
            p.putDouble("f2.dot", dotSize); p.putDouble("f2.mw", meanWidth); p.putDouble("f2.tw", thresholdWidth); p.putDouble("f2.lw", lineWidth);
            p.putBoolean("f2.dashed", dashed); p.putBoolean("f2.sthr", showThreshold); p.putBoolean("f2.sgrid", showGrid); p.putBoolean("f2.sexc", showExcluded);
            p.putBoolean("f2.scon", showConflicts); p.putBoolean("f2.sleg", showLegend); p.putBoolean("f2.smon", showMonths); p.putBoolean("f2.syear", showYears);
            p.putBoolean("f2.snote", showNote); p.putDouble("f2.tv", thresholdValue); p.putDouble("f2.ymin", yMin); p.putDouble("f2.ymax", yMax); p.putDouble("f2.ystep", yStep);
            p.put("f2.axis", axisTitle); p.put("f2.meanl", meanLabel); p.put("f2.note", note); p.put("f2.names", String.join("|", legendNames));
        }

        public static Fig2Style load(java.util.prefs.Preferences p) {
            Fig2Style f = new Fig2Style();
            f.family = p.get("f2.family", f.family); f.fontScale = p.getDouble("f2.fs", 1); f.band = p.getInt("f2.band", 0); f.colorBy = p.getInt("f2.colorBy", 0);
            f.points = p.getInt("f2.points", 0); f.summary = p.getInt("f2.summary", 0);
            for (int i = 0; i < 4; i++) { f.seasonFill[i] = new Color(p.getInt("f2.sf" + i, f.seasonFill[i].getRGB())); f.seasonDot[i] = new Color(p.getInt("f2.sd" + i, f.seasonDot[i].getRGB())); }
            for (int i = 0; i < 6; i++) f.catColor[i] = new Color(p.getInt("f2.cat" + i, f.catColor[i].getRGB()));
            f.low = new Color(p.getInt("f2.low", f.low.getRGB())); f.high = new Color(p.getInt("f2.high", f.high.getRGB()));
            f.mean = new Color(p.getInt("f2.mean", f.mean.getRGB())); f.threshold = new Color(p.getInt("f2.thr", f.threshold.getRGB()));
            f.line = new Color(p.getInt("f2.line", f.line.getRGB())); f.excluded = new Color(p.getInt("f2.exc", f.excluded.getRGB()));
            f.conflict = new Color(p.getInt("f2.con", f.conflict.getRGB())); f.background = new Color(p.getInt("f2.bg", f.background.getRGB()));
            f.grid = new Color(p.getInt("f2.grid", f.grid.getRGB()));
            f.dotSize = p.getDouble("f2.dot", f.dotSize); f.meanWidth = p.getDouble("f2.mw", f.meanWidth); f.thresholdWidth = p.getDouble("f2.tw", f.thresholdWidth);
            f.lineWidth = p.getDouble("f2.lw", f.lineWidth);
            f.dashed = p.getBoolean("f2.dashed", true); f.showThreshold = p.getBoolean("f2.sthr", true); f.showGrid = p.getBoolean("f2.sgrid", true);
            f.showExcluded = p.getBoolean("f2.sexc", true); f.showConflicts = p.getBoolean("f2.scon", false); f.showLegend = p.getBoolean("f2.sleg", true);
            f.showMonths = p.getBoolean("f2.smon", true); f.showYears = p.getBoolean("f2.syear", true); f.showNote = p.getBoolean("f2.snote", true);
            f.thresholdValue = p.getDouble("f2.tv", Double.NaN); f.yMin = p.getDouble("f2.ymin", 25); f.yMax = p.getDouble("f2.ymax", 380); f.yStep = p.getDouble("f2.ystep", 50);
            f.axisTitle = p.get("f2.axis", "AQI"); f.meanLabel = p.get("f2.meanl", "Mean"); f.note = p.get("f2.note", "");
            String n = p.get("f2.names", "");
            f.legendNames = n.isEmpty() ? new String[0] : n.split("\\|", -1);
            return f;
        }
    }

    public static Fig2Style FIG2 = new Fig2Style();

    // ------------------------------------------------------------------ colours of Figures 6 and 7

    public static class ChartStyle {
        public Color primary = TEAL, other = BLUE, bars = TEAL, zeroBar = c("7D97A7");
        public Color nw = c("2166AC"), ret = c("C1502E");
        public Color text = INK, sub = SUB, grid = GRID, zero = c("9AA5AC");
        public double lineWidth = 1.0, dotSize = 1.0;     // multipliers
        public boolean showGrid = true, showValues = true, valuesInText = false;
        // Figure 6 "bar table" design
        public int fig6Design = 1;        // 0 forest plot (paper), 1 bar table
        public Color otherBar = c("5B8A94"), nwBars = c("3B6A94"), highlight = c("E3F4F1");
        public boolean showCI = true, showHighlight = true, showPercent = true, showRules = true;
        public double fontScale = 1.0;
        public String titleA = "A   How much higher was AQI?";
        public String subA = "For a 25 percentage point rise in the share of paths {dirword} of {city},|comparing days in the same month and year.";
        public String colAnalysis = "Analysis", colAqi = "AQI points", colCi = "95% interval";
        public String rowNames = "48 hours earlier (main)|24 hours earlier|72 hours earlier|48 hours, UTC dates|48 hours, all reports";
        public String noteA = "";         // empty = automatic
        public String titleB = "B   How often was air {dirword}?";
        public String subB = "";          // empty = automatic
        public String colPaths = "Paths from {dir}", colDays = "Number of days";
        public String noteB = "";         // empty = automatic
        // Figure 7 "bar table" design
        public int fig7Design = 1;        // 0 dot-and-interval panels, 1 bar table
        public boolean star = true;
        public String title7 = "How did air movement relate to AQI in {city}?";
        public String sub7 = "Bars show the estimated AQI difference when one share rose by 25 percentage points and the other stayed fixed.";
        public String grpA = "Air paths {dirword} of {city}", grpAsub = "";   // empty = automatic
        public String grpB = "Local retention near {city}", grpBsub = "";     // empty = automatic
        public String colPeriod = "Period", colAqi7 = "AQI points", colCi7 = "95% interval";
        public String allRow = "All {n} days", seasonRows = "";             // empty = season names
        public String note7 = "", foot7 = "";                               // empty = automatic

        public static final String[] PAIRS = {"Paper", "Blue and orange (colour-blind safe)", "Teal and purple", "Green and red",
                "Navy and gold", "Black and grey (print)"};
        static final String[][] PAIR = {{"007B78", "185C85", "2166AC", "C1502E"}, {"0072B2", "56B4E9", "0072B2", "E69F00"},
                {"00897B", "5E35B1", "00897B", "8E24AA"}, {"1B7837", "4D9221", "1B7837", "C51B7D"},
                {"1F3A68", "3A6EA5", "1F3A68", "D4A017"}, {"111111", "555555", "222222", "8C8C8C"}};

        public void pair(int i) {
            String[] q = PAIR[i];
            primary = c(q[0]); other = c(q[1]); bars = c(q[0]); nw = c(q[2]); ret = c(q[3]);
            otherBar = i == 0 ? c("5B8A94") : mix(c(q[0]), c("9AA5AC"), .45);
            nwBars = i == 0 ? c("3B6A94") : c(q[1]);
            highlight = mix(c(q[0]), Color.WHITE, .88);
        }

        public ChartStyle copy() {
            ChartStyle o = new ChartStyle();
            o.primary = primary; o.other = other; o.bars = bars; o.zeroBar = zeroBar; o.nw = nw; o.ret = ret;
            o.text = text; o.sub = sub; o.grid = grid; o.zero = zero; o.lineWidth = lineWidth; o.dotSize = dotSize;
            o.showGrid = showGrid; o.showValues = showValues; o.valuesInText = valuesInText;
            o.fig6Design = fig6Design; o.otherBar = otherBar; o.nwBars = nwBars; o.highlight = highlight;
            o.showCI = showCI; o.showHighlight = showHighlight; o.showPercent = showPercent; o.showRules = showRules; o.fontScale = fontScale;
            o.titleA = titleA; o.subA = subA; o.colAnalysis = colAnalysis; o.colAqi = colAqi; o.colCi = colCi; o.rowNames = rowNames; o.noteA = noteA;
            o.titleB = titleB; o.subB = subB; o.colPaths = colPaths; o.colDays = colDays; o.noteB = noteB;
            o.fig7Design = fig7Design; o.star = star; o.title7 = title7; o.sub7 = sub7; o.grpA = grpA; o.grpAsub = grpAsub; o.grpB = grpB; o.grpBsub = grpBsub;
            o.colPeriod = colPeriod; o.colAqi7 = colAqi7; o.colCi7 = colCi7; o.allRow = allRow; o.seasonRows = seasonRows; o.note7 = note7; o.foot7 = foot7;
            return o;
        }

        public void save(java.util.prefs.Preferences p) {
            p.putInt("c.primary", primary.getRGB()); p.putInt("c.other", other.getRGB()); p.putInt("c.bars", bars.getRGB());
            p.putInt("c.zeroBar", zeroBar.getRGB()); p.putInt("c.nw", nw.getRGB()); p.putInt("c.ret", ret.getRGB());
            p.putInt("c.text", text.getRGB()); p.putInt("c.sub", sub.getRGB()); p.putInt("c.grid", grid.getRGB()); p.putInt("c.zero", zero.getRGB());
            p.putDouble("c.lw", lineWidth); p.putDouble("c.ds", dotSize);
            p.putBoolean("c.sgrid", showGrid); p.putBoolean("c.sval", showValues); p.putBoolean("c.vtext", valuesInText);
            p.putInt("c.f6", fig6Design); p.putInt("c.obar", otherBar.getRGB()); p.putInt("c.nwbar", nwBars.getRGB()); p.putInt("c.hl", highlight.getRGB());
            p.putBoolean("c.sci", showCI); p.putBoolean("c.shl", showHighlight); p.putBoolean("c.spct", showPercent); p.putBoolean("c.srule", showRules);
            p.putDouble("c.fs", fontScale);
            p.put("c.tA", titleA); p.put("c.sA", subA); p.put("c.cAn", colAnalysis); p.put("c.cAq", colAqi); p.put("c.cCi", colCi); p.put("c.rows", rowNames);
            p.put("c.nA", noteA); p.put("c.tB", titleB); p.put("c.sB", subB); p.put("c.cP", colPaths); p.put("c.cD", colDays); p.put("c.nB", noteB);
            p.putInt("c.f7", fig7Design); p.putBoolean("c.star", star); p.put("c.t7", title7); p.put("c.s7", sub7); p.put("c.gA", grpA); p.put("c.gAs", grpAsub);
            p.put("c.gB", grpB); p.put("c.gBs", grpBsub); p.put("c.cPe", colPeriod); p.put("c.cAq7", colAqi7); p.put("c.cCi7", colCi7);
            p.put("c.all", allRow); p.put("c.srows", seasonRows); p.put("c.n7", note7); p.put("c.f7t", foot7);
        }

        public static ChartStyle load(java.util.prefs.Preferences p) {
            ChartStyle o = new ChartStyle();
            o.primary = new Color(p.getInt("c.primary", o.primary.getRGB())); o.other = new Color(p.getInt("c.other", o.other.getRGB()));
            o.bars = new Color(p.getInt("c.bars", o.bars.getRGB())); o.zeroBar = new Color(p.getInt("c.zeroBar", o.zeroBar.getRGB()));
            o.nw = new Color(p.getInt("c.nw", o.nw.getRGB())); o.ret = new Color(p.getInt("c.ret", o.ret.getRGB()));
            o.text = new Color(p.getInt("c.text", o.text.getRGB())); o.sub = new Color(p.getInt("c.sub", o.sub.getRGB()));
            o.grid = new Color(p.getInt("c.grid", o.grid.getRGB())); o.zero = new Color(p.getInt("c.zero", o.zero.getRGB()));
            o.lineWidth = p.getDouble("c.lw", 1); o.dotSize = p.getDouble("c.ds", 1);
            o.showGrid = p.getBoolean("c.sgrid", true); o.showValues = p.getBoolean("c.sval", true); o.valuesInText = p.getBoolean("c.vtext", false);
            o.fig6Design = p.getInt("c.f6", 1); o.otherBar = new Color(p.getInt("c.obar", o.otherBar.getRGB()));
            o.nwBars = new Color(p.getInt("c.nwbar", o.nwBars.getRGB())); o.highlight = new Color(p.getInt("c.hl", o.highlight.getRGB()));
            o.showCI = p.getBoolean("c.sci", true); o.showHighlight = p.getBoolean("c.shl", true); o.showPercent = p.getBoolean("c.spct", true);
            o.showRules = p.getBoolean("c.srule", true); o.fontScale = p.getDouble("c.fs", 1);
            o.titleA = p.get("c.tA", o.titleA); o.subA = p.get("c.sA", o.subA); o.colAnalysis = p.get("c.cAn", o.colAnalysis); o.colAqi = p.get("c.cAq", o.colAqi);
            o.colCi = p.get("c.cCi", o.colCi); o.rowNames = p.get("c.rows", o.rowNames); o.noteA = p.get("c.nA", "");
            o.titleB = p.get("c.tB", o.titleB); o.subB = p.get("c.sB", ""); o.colPaths = p.get("c.cP", o.colPaths); o.colDays = p.get("c.cD", o.colDays);
            o.noteB = p.get("c.nB", "");
            o.fig7Design = p.getInt("c.f7", 1); o.star = p.getBoolean("c.star", true);
            o.title7 = p.get("c.t7", o.title7); o.sub7 = p.get("c.s7", o.sub7); o.grpA = p.get("c.gA", o.grpA); o.grpAsub = p.get("c.gAs", "");
            o.grpB = p.get("c.gB", o.grpB); o.grpBsub = p.get("c.gBs", ""); o.colPeriod = p.get("c.cPe", o.colPeriod); o.colAqi7 = p.get("c.cAq7", o.colAqi7);
            o.colCi7 = p.get("c.cCi7", o.colCi7); o.allRow = p.get("c.all", o.allRow); o.seasonRows = p.get("c.srows", ""); o.note7 = p.get("c.n7", "");
            o.foot7 = p.get("c.f7t", "");
            return o;
        }
    }

    public static ChartStyle CHART = new ChartStyle();
    private static final ChartStyle CHART0 = new ChartStyle();

    private Quantity q() { return e.quantity(); }

    /** Title of a figure in the words of the quantity. */
    public String title(int fig) { return q().text(TITLES[fig]); }

    /** A text of the style: the preset one follows the quantity, the user's own text stays. */
    private String word(String s, String preset) { return s.equals(preset) ? q().text(s) : s; }

    /** The font size, smaller if the name of the quantity makes the text wider than w. */
    private double fit(String t, double size, boolean bold, double w) {
        if (q().isAqi()) return size;
        double tw = g.getFontMetrics(font(size, bold)).getStringBounds(t, g).getWidth();
        return tw > w ? size * w / tw : size;
    }

    /** Value axis of Figure 2 {from, to, step}. The preset 25-380 is for AQI; other quantities get a scale from the data until the user sets one. */
    double[] axis2() {
        Fig2Style st = FIG2;
        double lo = Double.NaN, hi = Double.NaN;
        for (double v : e.aqi.value) if (!Double.isNaN(v)) { if (!(v >= lo)) lo = v; if (!(v <= hi)) hi = v; }
        if (q().isAqi() || st.yMin != 25 || st.yMax != 380 || !(hi > 0)) return new double[]{st.yMin, st.yMax > st.yMin ? st.yMax : st.yMin + 1, st.yStep > 0 ? st.yStep : 50};
        double from = lo > hi / 2 && hi > lo ? lo : 0, step = nice((hi - from) / 6);
        return new double[]{Math.floor(from / step) * step, (Math.floor(hi / step) + 1.5) * step, step};      // no label at the top edge, where the name stands
    }

    /** Days that Figure 2 cannot show with its present axis, or null. */
    public String axisNote() {
        double[] a = axis2();
        int n = 0;
        for (double v : e.aqi.value) if (v < a[0] || v > a[1]) n++;
        return n == 0 ? null : (n == 1 ? "1 day is" : n + " days are") + " outside the scale of Figure 2 (" + fmt0(a[0]) + " to " + fmt0(a[1]) + "). Change the scale in the Figure 2 editor, tab Axes and scale.";
    }

    /** The smallest 1, 2, 2.5, 5 or 10 times a power of ten that is not below x. */
    static double nice(double x) {
        if (!(x > 0) || Double.isInfinite(x)) return 1;
        double p = Math.pow(10, Math.floor(Math.log10(x)));
        for (double m : new double[]{1, 2, 2.5, 5}) if (x <= m * p * (1 + 1e-9)) return round(m * p);
        return round(10 * p);
    }

    private static double round(double v) { return new java.math.BigDecimal(v).round(new java.math.MathContext(10)).doubleValue(); }

    /** Seven rounded class limits for values up to max. */
    static double[] classes(double max) {
        double[] c = new double[7];
        for (int i = 0; i < 7; i++) c[i] = round(nice(max / 8) * (i + 1));
        return c;
    }

    /** Class limits of Figure 5: 25 to 200, or rounded limits from the highest mapped cell. */
    double[] cwtClasses() {
        if (!e.set.autoClasses || e.seasonCells == null) return new double[]{25, 50, 75, 100, 125, 150, 200};
        double max = 0;
        for (List<StudyEngine.Cell> l : e.seasonCells) for (StudyEngine.Cell c : l) if (c.days >= e.set.minDays && c.wcwt() > max) max = c.wcwt();
        return classes(max);
    }

    static String[] classWords(double[] c) {
        String[] w = new String[c.length + 1];
        w[0] = "<" + fmt0(c[0]);
        for (int i = 1; i < c.length; i++) w[i] = fmt0(c[i - 1]) + "\u2013" + fmt0(c[i]);
        w[c.length] = "\u2265" + fmt0(c[c.length - 1]);
        return w;
    }

    // ------------------------------------------------------------------ smooth raster maps (Figures 1, 4, 5, 8, 9)

    /** How the gridded maps are drawn: the paper's cells, or a smooth image built from the same cell values. */
    public static class MapStyle {
        public static final int[] FIGS = {0, 3, 4, 7, 8};
        public static final String[] FIG_NAMES = {"Figure 1 (residence)", "Figure 4 (WPSCF)", "Figure 5 (WCWT)", "Figure 8 (daily dispersion)", "Figure 9 (monthly dispersion)"};
        public boolean[] apply = {false, true, true, false, false};
        public int mode = 0;            // 0 cells (paper), 1 smooth image
        public int method = 1;          // 0 bilinear, 1 bicubic, 2 Gaussian then bicubic, 3 nearest (pixelated)
        public double sigma = 1.0;      // Gaussian width, in cells
        public double pixel = 0.025;    // image pixel size, degrees
        public int colour = 0;          // 0 classed (same classes as the legend), 1 continuous blend between class colours
        public int edge = 1;            // 0 follow the cells, 1 smooth outline
        public int fillGaps = 0;        // fill empty cells up to N cells from data
        public boolean feather = true;  // soft edge
        public double opacity = 1.0;
        public boolean bilinearDraw = true;   // let the renderer smooth the image again when scaling
        public String[] ramp45 = RAMP.clone(), ramp89 = RAMP.clone(), dens = DENS.clone();
        public String bg = "F7F9FA", grid = "D9E2E6", border = "566675", frame = "91A5AE";
        public boolean showGrid = true;

        public static final String[] PRESETS = {"Paper", "Viridis", "Magma", "Inferno", "Spectral (blue to red)", "Yellow-orange-red",
                "Blue-green-yellow", "Blues", "Reds", "Greys", "Turbo"};
        static final String[][] ANCHORS = {
                RAMP,
                {"440154", "46327E", "365C8D", "277F8E", "1FA187", "4AC16D", "A0DA39", "FDE725"},
                {"000004", "2C115F", "721F81", "B73779", "F1605D", "FEB078", "FCFDBF"},
                {"000004", "320A5E", "781B6C", "BB3654", "EC6824", "FBB41A", "FCFFA4"},
                {"3288BD", "66C2A5", "ABDDA4", "E6F598", "FEE08B", "FDAE61", "F46D43", "D53E4F"},
                {"FFFFCC", "FFEDA0", "FED976", "FEB24C", "FD8D3C", "FC4E2A", "E31A1C", "B10026"},
                {"081D58", "253494", "225EA8", "1D91C0", "41B6C4", "7FCDBB", "C7E9B4", "FFFFD9"},
                {"F7FBFF", "DEEBF7", "C6DBEF", "9ECAE1", "6BAED6", "4292C6", "2171B5", "084594"},
                {"FFF5F0", "FEE0D2", "FCBBA1", "FC9272", "FB6A4A", "EF3B2C", "CB181D", "99000D"},
                {"F7F7F7", "D9D9D9", "BDBDBD", "969696", "737373", "525252", "353535", "111111"},
                {"30123B", "4662D8", "35ABF8", "1BE5B5", "74FE5D", "C9EF34", "FBB938", "F56918", "C92A04", "7A0403"}};

        /** n colours from a preset, interpolated along its anchors. */
        public static String[] palette(int preset, int n) {
            if (preset == 0) return n == DENS.length ? DENS.clone() : n == RAMP.length ? RAMP.clone() : interp(RAMP, n);
            return interp(ANCHORS[preset], n);
        }

        static String[] interp(String[] a, int n) {
            String[] o = new String[n];
            for (int i = 0; i < n; i++) {
                double t = n == 1 ? 0 : i * (a.length - 1.0) / (n - 1);
                int k = Math.min(a.length - 2, (int) Math.floor(t));
                double f = t - k;
                Color p = c(a[k]), q = c(a[k + 1]);
                o[i] = String.format(Locale.ROOT, "%02X%02X%02X", (int) Math.round(p.getRed() * (1 - f) + q.getRed() * f),
                        (int) Math.round(p.getGreen() * (1 - f) + q.getGreen() * f), (int) Math.round(p.getBlue() * (1 - f) + q.getBlue() * f));
            }
            return o;
        }

        public boolean on(int fig) {
            if (mode == 0) return false;
            for (int i = 0; i < FIGS.length; i++) if (FIGS[i] == fig) return apply[i];
            return false;
        }

        public MapStyle copy() {
            MapStyle m = new MapStyle();
            m.apply = apply.clone(); m.mode = mode; m.method = method; m.sigma = sigma; m.pixel = pixel; m.colour = colour;
            m.edge = edge; m.fillGaps = fillGaps; m.feather = feather; m.opacity = opacity; m.bilinearDraw = bilinearDraw;
            m.ramp45 = ramp45.clone(); m.ramp89 = ramp89.clone(); m.dens = dens.clone();
            m.bg = bg; m.grid = grid; m.border = border; m.frame = frame; m.showGrid = showGrid;
            return m;
        }

        public void save(java.util.prefs.Preferences p) {
            for (int i = 0; i < apply.length; i++) p.putBoolean("m.apply" + i, apply[i]);
            p.putInt("m.mode", mode); p.putInt("m.method", method); p.putDouble("m.sigma", sigma); p.putDouble("m.pixel", pixel);
            p.putInt("m.colour", colour); p.putInt("m.edge", edge); p.putInt("m.fill", fillGaps); p.putBoolean("m.feather", feather);
            p.putDouble("m.opacity", opacity); p.putBoolean("m.bil", bilinearDraw);
            p.put("m.r45", String.join(",", ramp45)); p.put("m.r89", String.join(",", ramp89)); p.put("m.dens", String.join(",", dens));
            p.put("m.bg", bg); p.put("m.grid", grid); p.put("m.border", border); p.put("m.frame", frame); p.putBoolean("m.sgrid", showGrid);
        }

        public static MapStyle load(java.util.prefs.Preferences p) {
            MapStyle m = new MapStyle();
            for (int i = 0; i < m.apply.length; i++) m.apply[i] = p.getBoolean("m.apply" + i, m.apply[i]);
            m.mode = p.getInt("m.mode", m.mode); m.method = p.getInt("m.method", m.method); m.sigma = p.getDouble("m.sigma", m.sigma);
            m.pixel = p.getDouble("m.pixel", m.pixel); m.colour = p.getInt("m.colour", m.colour); m.edge = p.getInt("m.edge", m.edge);
            m.fillGaps = p.getInt("m.fill", m.fillGaps); m.feather = p.getBoolean("m.feather", m.feather);
            m.opacity = p.getDouble("m.opacity", m.opacity); m.bilinearDraw = p.getBoolean("m.bil", m.bilinearDraw);
            m.ramp45 = list(p.get("m.r45", ""), m.ramp45); m.ramp89 = list(p.get("m.r89", ""), m.ramp89); m.dens = list(p.get("m.dens", ""), m.dens);
            m.bg = p.get("m.bg", m.bg); m.grid = p.get("m.grid", m.grid); m.border = p.get("m.border", m.border); m.frame = p.get("m.frame", m.frame);
            m.showGrid = p.getBoolean("m.sgrid", m.showGrid);
            return m;
        }

        static String[] list(String s, String[] def) {
            String[] a = s.isEmpty() ? new String[0] : s.split(",");
            return a.length == def.length ? a : def;
        }
    }

    public static MapStyle MAP = new MapStyle();

    /** Collects the cells of one map panel, then draws them as cells or as a smooth image. */
    class Field {
        final MapFrame mp; final int fig; final double r; final double[] cuts; final String[] cols; final boolean log;
        final List<double[]> pts = new ArrayList<>();
        Field(MapFrame mp, int fig, double r, double[] cuts, String[] cols, boolean log) {
            this.mp = mp; this.fig = fig; this.r = r; this.cuts = cuts; this.cols = cols; this.log = log;
        }
        void add(double cx, double cy, double v) { pts.add(new double[]{cx, cy, v}); }

        void draw() {
            if (!MAP.on(fig) || pts.isEmpty()) {
                for (double[] q : pts) mp.cell(q[0], q[1], r, c(cols[classOf(cuts, q[2])]));
                return;
            }
            BufferedImage img = raster(MAP);
            if (img == null) return;
            double p = MAP.pixel;
            AffineTransform at = new AffineTransform(p * mp.w / (mp.R - mp.L), 0, 0, p * mp.h / (mp.U - mp.D), mp.x, mp.y);
            Object old = g.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, MAP.bilinearDraw && MAP.method != 3
                    ? RenderingHints.VALUE_INTERPOLATION_BILINEAR : RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            g.drawImage(img, at, null);
            if (old != null) g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, old);
        }

        double tf(double v) { return log ? Math.log10(Math.max(v, 1e-12)) : v; }
        double itf(double v) { return log ? Math.pow(10, v) : v; }

        BufferedImage raster(MapStyle st) {
            double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
            for (double[] q : pts) { minX = Math.min(minX, q[0]); maxX = Math.max(maxX, q[0]); minY = Math.min(minY, q[1]); maxY = Math.max(maxY, q[1]); }
            int P = st.fillGaps + 4;
            int nx = (int) Math.round((maxX - minX) / r) + 1 + 2 * P, ny = (int) Math.round((maxY - minY) / r) + 1 + 2 * P;
            if ((long) nx * ny > 25_000_000L) return null;
            double[][] V = new double[ny][nx];
            for (double[] row : V) Arrays.fill(row, Double.NaN);
            for (double[] q : pts) {
                int ix = (int) Math.round((q[0] - minX) / r) + P, iy = (int) Math.round((q[1] - minY) / r) + P;
                V[iy][ix] = tf(q[2]);
            }
            if (st.method == 2 && st.sigma > 0) V = gauss(V, st.sigma, true);
            for (int k = 0; k < st.fillGaps; k++) V = grow(V);
            double[][] M = new double[ny][nx];
            for (int j = 0; j < ny; j++) for (int i = 0; i < nx; i++) M[j][i] = Double.isNaN(V[j][i]) ? 0 : 1;
            double[][] Ms = st.edge == 1 ? gauss(M, .55, false) : M;
            double[][] F = V;
            for (int k = 0; k < 3; k++) F = grow(F);
            int W = (int) Math.ceil((mp.R - mp.L) / st.pixel), H = (int) Math.ceil((mp.U - mp.D) / st.pixel);
            if (W < 1 || H < 1 || (long) W * H > 30_000_000L) return null;
            BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
            int[] rgb = new int[cols.length];
            for (int i = 0; i < cols.length; i++) rgb[i] = c(cols[i]).getRGB() & 0xFFFFFF;
            for (int py = 0; py < H; py++) {
                double lat = mp.U - (py + .5) * st.pixel;
                double gy = (lat - minY) / r + P;
                for (int px = 0; px < W; px++) {
                    double lon = mp.L + (px + .5) * st.pixel;
                    double gx = (lon - minX) / r + P;
                    if (gx < 1 || gy < 1 || gx > nx - 2 || gy > ny - 2) continue;
                    double m;
                    if (st.edge == 0 || st.method == 3) m = M[(int) Math.floor(gy + .5)][(int) Math.floor(gx + .5)];
                    else m = bil(Ms, gx, gy);
                    if (m < (st.feather && st.edge == 1 ? .3 : .5)) continue;
                    double v;
                    if (st.method == 3) v = F[(int) Math.floor(gy + .5)][(int) Math.floor(gx + .5)];
                    else if (st.method == 0) v = bil(F, gx, gy);
                    else v = cubic(F, gx, gy);
                    if (Double.isNaN(v)) v = F[(int) Math.floor(gy + .5)][(int) Math.floor(gx + .5)];
                    if (Double.isNaN(v)) continue;
                    int col = st.colour == 1 ? blend(v, rgb) : rgb[classOf(cuts, itf(v))];
                    double a = st.opacity;
                    if (st.feather && st.edge == 1) a *= Math.min(1, (m - .3) / .4);
                    img.setRGB(px, py, ((int) Math.round(255 * Math.max(0, Math.min(1, a))) << 24) | col);
                }
            }
            return img;
        }

        /** Continuous colour: class index plus the position inside the class, blended between neighbouring colours. */
        int blend(double tv, int[] rgb) {
            int n = cuts.length;
            double[] tc = new double[n];
            for (int i = 0; i < n; i++) tc[i] = tf(cuts[i]);
            int k = 0;
            while (k < n && tv >= tc[k]) k++;
            double lo = k == 0 ? tc[0] - (n > 1 ? tc[1] - tc[0] : 1) : tc[k - 1];
            double hi = k == n ? tc[n - 1] + (n > 1 ? tc[n - 1] - tc[n - 2] : 1) : tc[k];
            double t = k + Math.max(0, Math.min(1, (tv - lo) / (hi - lo))) - .5;
            t = Math.max(0, Math.min(rgb.length - 1, t));
            int a = (int) Math.floor(t), b = Math.min(rgb.length - 1, a + 1);
            double f = t - a;
            int ca = rgb[a], cb = rgb[b];
            int rr = (int) Math.round(((ca >> 16) & 255) * (1 - f) + ((cb >> 16) & 255) * f);
            int gg = (int) Math.round(((ca >> 8) & 255) * (1 - f) + ((cb >> 8) & 255) * f);
            int bb = (int) Math.round((ca & 255) * (1 - f) + (cb & 255) * f);
            return (rr << 16) | (gg << 8) | bb;
        }
    }

    /** Fill empty cells that touch data with the mean of their filled neighbours (one ring). */
    static double[][] grow(double[][] V) {
        int ny = V.length, nx = V[0].length;
        double[][] O = new double[ny][];
        for (int j = 0; j < ny; j++) O[j] = V[j].clone();
        for (int j = 0; j < ny; j++) for (int i = 0; i < nx; i++) {
            if (!Double.isNaN(V[j][i])) continue;
            double s = 0; int n = 0;
            for (int b = -1; b <= 1; b++) for (int a = -1; a <= 1; a++) {
                int y = j + b, x = i + a;
                if (y < 0 || x < 0 || y >= ny || x >= nx || Double.isNaN(V[y][x])) continue;
                s += V[y][x]; n++;
            }
            if (n > 0) O[j][i] = s / n;
        }
        return O;
    }

    /** Gaussian smoothing; with keepMask, empty cells stay empty and only filled cells are averaged (normalised convolution). */
    static double[][] gauss(double[][] V, double sigma, boolean keepMask) {
        int ny = V.length, nx = V[0].length, R = Math.max(1, (int) Math.ceil(3 * sigma));
        double[] k = new double[2 * R + 1];
        for (int i = -R; i <= R; i++) k[i + R] = Math.exp(-i * i / (2 * sigma * sigma));
        double[][] s = new double[ny][nx], w = new double[ny][nx];
        for (int j = 0; j < ny; j++) for (int i = 0; i < nx; i++) {
            double a = 0, b = 0;
            for (int d = -R; d <= R; d++) {
                int x = i + d;
                if (x < 0 || x >= nx) continue;
                double v = V[j][x];
                if (Double.isNaN(v)) continue;
                a += k[d + R] * v; b += k[d + R];
            }
            s[j][i] = a; w[j][i] = b;
        }
        double[][] O = new double[ny][nx];
        for (int j = 0; j < ny; j++) for (int i = 0; i < nx; i++) {
            double a = 0, b = 0;
            for (int d = -R; d <= R; d++) {
                int y = j + d;
                if (y < 0 || y >= ny) continue;
                a += k[d + R] * s[y][i]; b += k[d + R] * w[y][i];
            }
            if (keepMask) O[j][i] = Double.isNaN(V[j][i]) || b <= 0 ? Double.NaN : a / b;
            else { double tot = 0; for (double kk : k) tot += kk; O[j][i] = a / (tot * tot); }
        }
        return O;
    }

    static double bil(double[][] A, double gx, double gy) {
        int x0 = (int) Math.floor(gx), y0 = (int) Math.floor(gy);
        double fx = gx - x0, fy = gy - y0, s = 0, w = 0;
        for (int b = 0; b <= 1; b++) for (int a = 0; a <= 1; a++) {
            double v = A[y0 + b][x0 + a];
            if (Double.isNaN(v)) continue;
            double ww = (a == 0 ? 1 - fx : fx) * (b == 0 ? 1 - fy : fy);
            s += ww * v; w += ww;
        }
        return w > 1e-9 ? s / w : Double.NaN;
    }

    /** Catmull-Rom bicubic, clamped to the 2x2 neighbours so colours never overshoot into another class. */
    static double cubic(double[][] A, double gx, double gy) {
        int x0 = (int) Math.floor(gx), y0 = (int) Math.floor(gy);
        if (x0 < 1 || y0 < 1 || x0 + 2 >= A[0].length || y0 + 2 >= A.length) return bil(A, gx, gy);
        double fx = gx - x0, fy = gy - y0;
        double lo = Double.MAX_VALUE, hi = -Double.MAX_VALUE;
        double[] col = new double[4];
        for (int b = -1; b <= 2; b++) {
            double[] row = new double[4];
            for (int a = -1; a <= 2; a++) {
                double v = A[y0 + b][x0 + a];
                if (Double.isNaN(v)) return bil(A, gx, gy);
                row[a + 1] = v;
                if (a >= 0 && a <= 1 && b >= 0 && b <= 1) { lo = Math.min(lo, v); hi = Math.max(hi, v); }
            }
            col[b + 1] = cr(row, fx);
        }
        return Math.max(lo, Math.min(hi, cr(col, fy)));
    }

    static double cr(double[] p, double t) {
        return .5 * (2 * p[1] + (-p[0] + p[2]) * t + (2 * p[0] - 5 * p[1] + 4 * p[2] - p[3]) * t * t + (-p[0] + 3 * p[1] - 3 * p[2] + p[3]) * t * t * t);
    }

    static Color tint(Color c, double a) {
        return new Color((int) Math.round(255 - (255 - c.getRed()) * a), (int) Math.round(255 - (255 - c.getGreen()) * a), (int) Math.round(255 - (255 - c.getBlue()) * a));
    }

    void timeline() {
        Fig2Style st = FIG2;
        StudyEngine.Aqi a = e.aqi;
        int N = a.n;
        String fam0 = family;
        if (!st.family.isEmpty()) family = st.family;
        try { timeline(st, a, N); } finally { family = fam0; }
    }

    private void timeline(Fig2Style st, StudyEngine.Aqi a, int N) {
        double fs = st.fontScale;
        double top = 21, bot = 168, lo = axis2()[0], hi = axis2()[1];
        java.util.function.DoubleUnaryOperator xs = i -> 37 + i / N * 468;
        java.util.function.DoubleUnaryOperator ys = v -> bot - (v - lo) / (hi - lo) * (bot - top);
        double thr = Double.isNaN(st.thresholdValue) ? e.set.high : st.thresholdValue;
        int band = st.band == 1 && !q().isAqi() ? 0 : st.band, colorBy = st.colorBy == 1 && !q().isAqi() ? 0 : st.colorBy;     // the categories exist only for AQI
        box(0, 0, WIDTH, height(1), st.background);
        String[] names = e.seasonNames();
        // legend
        if (st.showLegend) {
            layer("Legend");
            List<String> words = new ArrayList<>();
            List<Color> cols = new ArrayList<>();
            if (band == 1) { for (int i = 0; i < Fig2Style.CATS.length; i++) { words.add(Fig2Style.CATS[i]); cols.add(tint(st.catColor[i], .28)); } }
            else if (band == 0 || colorBy == 2) for (int i = 0; i < names.length; i++) { words.add(names[i]); cols.add(band == 0 ? st.seasonFill[i] : st.seasonDot[i]); }
            for (int i = 0; i < words.size() && i < st.legendNames.length; i++) if (!st.legendNames[i].trim().isEmpty()) words.set(i, st.legendNames[i].trim());
            double[] paper = {37, 121, 235, 325};
            g.setFont(font(8 * fs, false));
            double total = 0;
            for (String w : words) total += 15 + g.getFontMetrics().getStringBounds(w, g).getWidth();
            double avail = (st.summary != 3 ? 445 : 505) - 37, gap = words.size() > 1 ? Math.max(4, (avail - total) / (words.size() - 1)) : 0;
            boolean usePaper = words.size() == 4 && fs == 1 && total + 3 * 20 < 410;
            double lx = 37;
            for (int i = 0; i < words.size(); i++) {
                if (usePaper) lx = paper[i];
                box(lx, 1, 11, 9, cols.get(i));
                label(lx + 15, 9, words.get(i), 8 * fs, INK, false, 'l');
                lx += 15 + g.getFontMetrics(font(8 * fs, false)).getStringBounds(words.get(i), g).getWidth() + Math.min(gap, 40);
            }
            if (st.summary != 3) { line(451, 6, 465, 6, st.mean, 2.3); label(469, 9, st.meanLabel, 8 * fs, INK, false, 'l'); }
        }
        // background bands
        layer("Background");
        String abc = "JFMAMJJASOND";
        if (band == 0) {
            for (StudyEngine.AqiStat m : e.aqiMonths) {
                YearMonth ym = YearMonth.parse(m.group);
                int sd = Math.max(0, a.index(ym.atDay(1)));
                double x = xs.applyAsDouble(sd), w = xs.applyAsDouble(m.days) - 37;
                box(x, top, w, bot - top, st.seasonFill[e.season(ym.getMonthValue()) % 4]);
            }
        } else if (band == 1) {
            double prev = 0;
            for (int i = 0; i < Fig2Style.CAT_TOP.length; i++) {
                double y1 = Math.max(lo, prev), y2 = Math.min(hi, Fig2Style.CAT_TOP[i]);
                if (y2 > y1) box(37, ys.applyAsDouble(y2), 468, ys.applyAsDouble(y1) - ys.applyAsDouble(y2), tint(st.catColor[i], .28));
                prev = Fig2Style.CAT_TOP[i];
            }
        }
        if (st.showMonths && e.aqiMonths.size() <= 36)       // the letters overlap in longer series
            for (StudyEngine.AqiStat m : e.aqiMonths) {
                YearMonth ym = YearMonth.parse(m.group);
                int sd = Math.max(0, a.index(ym.atDay(1)));
                double x = xs.applyAsDouble(sd), w = xs.applyAsDouble(m.days) - 37;
                label(x + w / 2, 181, String.valueOf(abc.charAt(ym.getMonthValue() - 1)), 7.7 * fs, SUB, false, 'm');
            }
        // axes
        layer("Axes");
        double step = axis2()[2];
        for (double v = Math.ceil(lo / step) * step; v <= hi + 1e-9; v += step) {
            if (st.showGrid) line(37, ys.applyAsDouble(v), 505, ys.applyAsDouble(v), st.grid, .85);
            label(31, ys.applyAsDouble(v) + 3, fmt0(v), 8 * fs, SUB, false, 'r');
        }
        label(5, 17, word(st.axisTitle, "AQI"), 8 * fs, INK, true, 'l');
        Shape clip0 = g.getClip();
        g.clip(new java.awt.geom.Rectangle2D.Double(37, top, 468, bot - top));
        LayoutElement.resync(g);
        if (st.showThreshold && thr > lo && thr < hi) {
            if (st.dashed) dashed(37, ys.applyAsDouble(thr), 505, ys.applyAsDouble(thr), st.threshold, st.thresholdWidth);
            else line(37, ys.applyAsDouble(thr), 505, ys.applyAsDouble(thr), st.threshold, st.thresholdWidth);
        }
        // daily values
        layer(q().text("Daily AQI"));
        if (st.points == 1 || st.points == 2) {
            Path2D p = new Path2D.Double();
            boolean pen = false;
            for (int i = 0; i < N; i++) {
                if (Double.isNaN(a.value[i])) { pen = false; continue; }
                double x = xs.applyAsDouble(i + .5), y = ys.applyAsDouble(a.value[i]);
                if (pen) p.lineTo(x, y); else p.moveTo(x, y);
                pen = true;
            }
            g.setColor(st.line);
            g.setStroke(new BasicStroke((float) st.lineWidth, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(p);
        }
        for (int i = 0; i < N; i++) {
            double v = a.value[i];
            if (a.status[i] == StudyEngine.MATCHED && !Double.isNaN(v)) {
                if (st.points == 0 || st.points == 2) {
                    Color col = colorBy == 1 ? st.catColor[st.category(v)] : colorBy == 2 ? st.seasonDot[e.season(a.date(i).getMonthValue()) % 4] : v <= thr ? st.low : st.high;
                    dot(xs.applyAsDouble(i + .5), ys.applyAsDouble(v), st.dotSize, col, null, 0);
                }
            } else if (st.showConflicts && a.status[i] == StudyEngine.CONFLICT && !Double.isNaN(a.archive[i])) {
                dot(xs.applyAsDouble(i + .5), ys.applyAsDouble(a.archive[i]), st.dotSize * 1.1, st.background, st.conflict, .5);
            }
        }
        // monthly summaries
        layer("Monthly summary");
        for (StudyEngine.AqiStat m : e.aqiMonths) {
            if (Double.isNaN(m.mean) || st.summary == 3) continue;
            YearMonth ym = YearMonth.parse(m.group);
            int sd = Math.max(0, a.index(ym.atDay(1)));
            double x = xs.applyAsDouble(sd), w = xs.applyAsDouble(m.days) - 37;
            if (st.summary == 0) line(x + 1, ys.applyAsDouble(m.mean), x + w - 1, ys.applyAsDouble(m.mean), st.mean, st.meanWidth);
            else if (st.summary == 2) {
                double cx = x + w / 2;
                line(cx, ys.applyAsDouble(m.mean - m.sd), cx, ys.applyAsDouble(m.mean + m.sd), st.mean, Math.max(.5, st.meanWidth * .45));
                line(cx - 3, ys.applyAsDouble(m.mean + m.sd), cx + 3, ys.applyAsDouble(m.mean + m.sd), st.mean, Math.max(.5, st.meanWidth * .45));
                line(cx - 3, ys.applyAsDouble(m.mean - m.sd), cx + 3, ys.applyAsDouble(m.mean - m.sd), st.mean, Math.max(.5, st.meanWidth * .45));
                dot(cx, ys.applyAsDouble(m.mean), 1.6 + st.meanWidth * .4, st.mean, WHITE, .5);
            } else {
                double bw = Math.max(4, w * .55), bx = x + (w - bw) / 2;
                double y25 = ys.applyAsDouble(m.p25), y75 = ys.applyAsDouble(m.p75);
                double iqr = m.p75 - m.p25, wlo = m.p25 - 1.5 * iqr, whi = m.p75 + 1.5 * iqr;
                double mn = Double.NaN, mx = Double.NaN;
                for (int i = 0; i < N; i++) {
                    if (Double.isNaN(a.value[i]) || !YearMonth.from(a.date(i)).equals(ym)) continue;
                    double v = a.value[i];
                    if (v >= wlo && (Double.isNaN(mn) || v < mn)) mn = v;
                    if (v <= whi && (Double.isNaN(mx) || v > mx)) mx = v;
                }
                float sw = (float) Math.max(.5, st.meanWidth * .35);
                line(bx + bw / 2, ys.applyAsDouble(mx), bx + bw / 2, y75, st.mean, sw);
                line(bx + bw / 2, y25, bx + bw / 2, ys.applyAsDouble(mn), st.mean, sw);
                box(bx, y75, bw, y25 - y75, new Color(255, 255, 255, 170), st.mean, sw);
                line(bx, ys.applyAsDouble(m.median), bx + bw, ys.applyAsDouble(m.median), st.mean, Math.max(1, st.meanWidth * .7));
                dot(bx + bw / 2, ys.applyAsDouble(m.mean), 1.1, st.mean, null, 0);
            }
        }
        g.setClip(clip0);
        LayoutElement.resync(g);
        if (st.showExcluded) {
            layer("Excluded dates");
            for (int i = 0; i < N; i++)
                if (!(a.status[i] == StudyEngine.MATCHED && !Double.isNaN(a.value[i])))
                    line(xs.applyAsDouble(i + .5), bot + 1, xs.applyAsDouble(i + .5), bot + 4, st.excluded, .72);
        }
        layer("Axes");
        int y0 = a.first.getYear(), y1 = a.date(N - 1).getYear();
        for (int y = y0; y <= y1; y++) {
            int s0 = Math.max(0, a.index(LocalDate.of(y, 1, 1))), en = a.index(LocalDate.of(y, 12, 31));
            if (en < 0) en = N - 1;
            if (y > y0) line(xs.applyAsDouble(s0), top, xs.applyAsDouble(s0), bot + 1, st.line, .75);
            if (st.showYears) label((xs.applyAsDouble(s0) + xs.applyAsDouble(en + 1)) / 2, 196, String.valueOf(y), 9 * fs, INK, true, 'm');
        }
        if (st.showNote) {
            layer("Note");
            String note = st.note.trim();
            if (note.isEmpty()) {
                String sum = st.summary == 0 ? "" : st.summary == 1 ? " Boxes show monthly quartiles and medians; whiskers 1.5 IQR." : st.summary == 2 ? " Monthly mean \u00b1 SD." : "";
                note = (st.points == 1 ? "The line joins verified days." : "Each dot represents one verified day.") + sum
                        + (st.showThreshold && thr > lo && thr < hi ? (st.dashed ? " The dashed line" : " The red line") + q().text(" marks AQI ") + fmt0(thr) + "." : "")
                        + (st.showExcluded ? " Ticks below mark excluded dates." : "")
                        + (st.showConflicts ? " Open circles: date conflicts." : "");
            }
            double ns = 8 * fs;
            g.setFont(font(ns, false));
            double nw = g.getFontMetrics().getStringBounds(note, g).getWidth();
            if (nw > 470) ns *= 470 / nw;
            label(37, 215, note, ns, SUB, false, 'l');
        }
    }

    // ------------------------------------------------------------------ Figures 4 and 5

    void seasonCells(boolean pscf) {
        String[] names = e.seasonNames(), months = e.seasonMonths();
        int n = e.nSeasons();
        int panels = Math.min(4, n + 1);
        double[] cuts = pscf ? new double[]{.05, .1, .2, .4, .6, .8, .95} : cwtClasses();
        for (int j = 0; j < panels; j++) {
            boolean all = j >= n;
            List<StudyEngine.Cell> cells = e.seasonCells.get(all ? n : j);
            double x = 23 + (j % 2) * 260, y = 17 + (j / 2) * 179;
            layer("Titles");
            panel(x, y - 7, "abcd".charAt(j) + "   " + (all ? "All days" : names[j] + "  \u00b7  " + months[j]));
            MapFrame mp = new MapFrame(x, y, 227, 143, ext(62, 99, 7, 32, e.back, null));
            layer(pscf ? "WPSCF cells" : "WCWT cells");
            Field fl = new Field(mp, pscf ? 3 : 4, e.set.cell, cuts, MAP.ramp45, false);
            for (StudyEngine.Cell q : cells) {
                if (q.days < e.set.minDays) continue;
                fl.add(q.x, q.y, pscf ? q.wpscf() : q.wcwt());
            }
            fl.draw();
            mp.context(false);
            mp.finish(false);
        }
        key(0, 364, 512, MAP.ramp45, pscf ? new String[]{"<0.05", "0.05\u20130.10", "0.10\u20130.20", "0.20\u20130.40", "0.40\u20130.60", "0.60\u20130.80", "0.80\u20130.95", "\u22650.95"}
                : classWords(cuts), null);
    }

    // ------------------------------------------------------------------ Figure 6

    void association() {
        ChartStyle cs = CHART;
        double LW = cs.lineWidth, DS = cs.dotSize;
        layer("Panel a");
        panel(0, 10, "a   Within-month estimates");
        java.util.function.DoubleUnaryOperator xx = t -> 100 + t * 13.3;
        double lo = 0, hi = 10;
        double st6 = 2;
        if (!q().isAqi()) {
            hi = 0;
            for (StudyEngine.Estimate r : e.contrasts) { lo = Math.min(lo, r.lo / 4); hi = Math.max(hi, r.hi / 4); }
            st6 = nice((hi - lo) / 4);
        }
        for (StudyEngine.Estimate r : e.contrasts) { lo = Math.min(lo, Math.floor(r.lo / 4 / st6) * st6); hi = Math.max(hi, Math.ceil(r.hi / 4 / st6) * st6); }
        double span = hi - lo;
        final double lo0 = lo;
        java.util.function.DoubleUnaryOperator X = t -> 100 + (t - lo0) / span * 133;
        for (double k = lo; k <= hi + 1e-9; k += st6) { if (cs.showGrid) line(X.applyAsDouble(k), 23, X.applyAsDouble(k), 163, Math.abs(k) < 1e-9 ? cs.zero : cs.grid, .65); label(X.applyAsDouble(k), 176, fmt0(k), 8, cs.sub, false, 'm'); }
        int i = 0;
        for (StudyEngine.Estimate r : e.contrasts) {
            double y = 34 + i * 29;
            label(0, y + 2.5, r.label, 8.6, cs.text, i == 0, 'l');
            Color col = i == 0 ? cs.primary : cs.other;
            line(X.applyAsDouble(r.lo / 4), y, X.applyAsDouble(r.hi / 4), y, col, 1.85 * LW);
            dot(X.applyAsDouble(r.slope / 4), y, 3.6 * DS, col, WHITE, .65);
            if (cs.showValues) label(241, y + 2.8, e.fixed(r.slope / 4, 2, true), 8.6, cs.valuesInText ? cs.text : col, true, 'l');
            i++;
        }
        label(134, 196, q().text("AQI points per 25 percentage points"), 8.5, cs.text, true, 'm');
        layer("Panel b");
        panel(306, 10, "b   Days by arrival share");
        TreeMap<Long, Integer> groups = new TreeMap<>();
        for (int d = 0; d < e.aqi.n; d++)
            if (!Double.isNaN(e.aqi.value[d]) && !Double.isNaN(e.nwShare[d])) groups.merge(Math.round(e.nwShare[d] * 100), 1, Integer::sum);
        int maxN = groups.values().stream().mapToInt(Integer::intValue).max().orElse(1);
        double scale = Math.min(.32, 150.0 / maxN);
        int k = 0;
        double step = Math.min(23, 140.0 / Math.max(1, groups.size()));
        for (Map.Entry<Long, Integer> en : groups.entrySet()) {
            double y = 30 + k * step;
            label(340, y + 3, en.getKey() + "%", 8.6, cs.sub, false, 'r');
            box(348, y - 5, Math.max(.8, en.getValue() * scale), 10, en.getKey() > 0 ? cs.bars : cs.zeroBar);
            if (cs.showValues) label(353 + en.getValue() * scale, y + 3, String.valueOf(en.getValue()), 8.7, cs.text, true, 'l');
            k++;
        }
        label(306, 175, "Share of a day's arrivals " + e.dirWord() + " of " + e.city(), 8, cs.sub, false, 'l');
        label(306, 187, e.set.lag + " hours before arrival (verified days).", 8, cs.sub, false, 'l');
    }


    // ------------------------------------------------------------------ Figure 6, bar-table design

    void barTable() {
        ChartStyle cs = CHART;
        double fs = cs.fontScale;
        String[] rows = cs.rowNames.split("\\|", -1);
        // ---- panel A
        layer("Panel a");
        double ax = 0, aw = 262;
        if (cs.showRules) box(ax, 0, aw, 1.6, cs.primary);
        label(ax, 20, word(cs.titleA, CHART0.titleA), fit(word(cs.titleA, CHART0.titleA), 11.2 * fs, true, aw), cs.text, true, 'l');
        String[] sa = e.fill(cs.subA).split("\\|", -1);
        for (int i = 0; i < sa.length; i++) label(ax, 37 + i * 11, sa[i], 7.6 * fs, cs.sub, false, 'l');
        double hy = 37 + sa.length * 11 + 8;
        double wider = 4.5 * e.moreDigits(), cBar = 120, cCi = cs.showCI ? 222 - wider : aw;
        label(ax, hy, cs.colAnalysis, 7.2 * fs, cs.text, true, 'l');
        label(cBar, hy, word(cs.colAqi, CHART0.colAqi), 7.2 * fs, cs.text, true, 'l');
        if (cs.showCI) label(cCi, hy, cs.colCi, 7.2 * fs, cs.text, true, 'l');
        double maxS = 1e-9;
        for (StudyEngine.Estimate r : e.contrasts) maxS = Math.max(maxS, Math.abs(r.slope / 4));
        double barMax = (cCi - cBar) - 34 - wider;
        double step = 21.5, y0 = hy + 18;
        int i = 0;
        for (StudyEngine.Estimate r : e.contrasts) {
            double y = y0 + i * step;
            if (i == 0 && cs.showHighlight) box(ax, y - 10.5, aw, 21, cs.highlight);
            String name = i < rows.length && !rows[i].trim().isEmpty() ? rows[i] : r.label;
            label(ax + 3, y + 3, name, 8.2 * fs, cs.text, i == 0, 'l');
            double v = r.slope / 4, bw = Math.abs(v) / maxS * barMax;
            box(cBar, y - 4.5, Math.max(.8, bw), 9, i == 0 ? cs.primary : cs.otherBar);
            if (cs.showValues) label(cBar + bw + 4, y + 3.2, e.fixed(v, 2, true), 8.6 * fs, cs.text, true, 'l');
            if (cs.showCI) label(cCi, y + 3, e.fixed(r.lo / 4, 2, false) + "\u2013" + e.fixed(r.hi / 4, 2, false), 7.2 * fs, cs.sub, false, 'l');
            i++;
        }
        double ry = y0 + (i - 1) * step + 15;
        if (cs.showRules) line(ax, ry, ax + aw, ry, cs.grid, .7);
        String na = cs.noteA.trim();
        if (na.isEmpty() && !e.contrasts.isEmpty())
            na = "A rise from 1 to 2 of 4 paths is a change from 25% to 50%.|The main estimate was " + e.fixed(e.contrasts.get(0).slope / 4, 2, true) + q().text(" AQI points.");
        String[] nl = na.split("\\|", -1);
        for (int k = 0; k < nl.length; k++) label(ax, ry + 15 + k * 11, nl[k], 7.6 * fs, cs.primary, true, 'l');

        // ---- panel B
        layer("Panel b");
        double bx = 280, bwid = WIDTH - bx;
        if (cs.showRules) box(bx, 0, bwid, 1.6, cs.nwBars);
        label(bx, 20, e.fill(cs.titleB), 11.2 * fs, cs.text, true, 'l');
        TreeMap<Long, Integer> groups = new TreeMap<>();
        List<Integer> odd = new ArrayList<>();
        int total = 0;
        for (int d = 0; d < e.aqi.n; d++) {
            if (Double.isNaN(e.aqi.value[d]) || Double.isNaN(e.nwShare[d])) continue;
            total++;
            double q4 = e.nwShare[d] * 4;
            if (Math.abs(q4 - Math.round(q4)) > 1e-6) { odd.add(d); continue; }
            groups.merge(Math.round(q4), 1, Integer::sum);
        }
        String sb = e.fill(cs.subB).trim();
        if (sb.isEmpty()) sb = "We checked where each air path was " + e.set.lag + " hours before reaching|" + e.city() + " on " + total + " days.";
        String[] sbl = sb.split("\\|", -1);
        for (int k = 0; k < sbl.length; k++) label(bx, 37 + k * 11, sbl[k], 7.6 * fs, cs.sub, false, 'l');
        double hyb = Math.max(hy, 37 + sbl.length * 11 + 8);
        double cPct = bx + 48, cB = bx + (cs.showPercent ? 80 : 56);
        label(bx, hyb, e.fill(cs.colPaths), 7.2 * fs, cs.text, true, 'l');
        label(cB, hyb, cs.colDays, 7.2 * fs, cs.text, true, 'l');
        int maxN = 1;
        for (int k = 0; k <= 4; k++) maxN = Math.max(maxN, groups.getOrDefault((long) k, 0));
        double barB = WIDTH - cB - 22;
        int covered = 0;
        for (int k = 0; k <= 4; k++) {
            int n = groups.getOrDefault((long) k, 0);
            covered += n;
            double y = hyb + 18 + k * step;
            label(bx, y + 3, k + " of 4", 8.2 * fs, cs.text, true, 'l');
            if (cs.showPercent) label(cPct, y + 3, (k * 25) + "%", 7.6 * fs, cs.sub, false, 'l');
            double w = n * barB / maxN;
            box(cB, y - 4.5, Math.max(.8, w), 9, cs.nwBars);
            if (cs.showValues) label(cB + w + 4, y + 3.2, String.valueOf(n), 8.6 * fs, cs.text, true, 'l');
        }
        double ryb = Math.max(ry, hyb + 18 + 4 * step + 15);
        if (cs.showRules) line(bx, ryb, WIDTH, ryb, cs.grid, .7);
        String nb = cs.noteB.trim();
        if (nb.isEmpty()) {
            if (odd.isEmpty()) nb = "Every day had four paths (00, 06, 12 and 18 UTC).";
            else if (odd.size() == 1) {
                int d = odd.get(0);
                double sh = e.nwShare[d];
                int paths = 3, nwp = (int) Math.round(sh * 3);
                for (int m = 1; m <= 4; m++) if (Math.abs(sh * m - Math.round(sh * m)) < 1e-6) { paths = m; nwp = (int) Math.round(sh * m); break; }
                nb = "These bars cover " + covered + " days. On " + e.aqi.date(d).format(java.time.format.DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH))
                        + ", only " + paths + " paths were|available. Of those, " + nwp + " were " + e.dirWord() + " (" + Math.round(sh * 100) + "%).";
            } else nb = "These bars cover " + covered + " days. " + odd.size() + " days had fewer than four paths|and are not shown.";
        }
        String[] nbl = nb.split("\\|", -1);
        for (int k = 0; k < nbl.length; k++) label(bx, ryb + 15 + k * 11, nbl[k], 7.6 * fs, cs.sub, false, 'l');
    }

    // ------------------------------------------------------------------ Figure 7

    void retention() {
        ChartStyle cs = CHART;
        Color nwc = cs.nw, rc = cs.ret;
        double LW = cs.lineWidth, DS = cs.dotSize;
        List<StudyEngine.Estimate> r = e.retention;
        // panel a
        layer("Panel a");
        StudyEngine.Estimate one = r.get(0), both = r.get(1);
        panel(0, 10, "a   Whole period (" + both.n + " days)");
        double[][] rows = {{one.slope, one.lo, one.hi}, {both.slope, both.lo, both.hi}, {both.slope2, both.lo2, both.hi2}};
        String[][] names = {{"Transport only", "(" + e.dir() + " share)"}, {e.dir() + " share", "adjusted for retention"}, {"Local retention", "adjusted for " + e.dir() + " share"}};
        double lo = 0, hi = 0;
        for (double[] q : rows) { lo = Math.min(lo, q[1] / 4); hi = Math.max(hi, q[2] / 4); }
        final double[] ax0 = niceAxis(lo, hi);
        double x0 = 112, x1 = 226;
        java.util.function.DoubleUnaryOperator X = v -> x0 + (v - ax0[0]) / (ax0[1] - ax0[0]) * (x1 - x0);
        double[] ax = ax0;
        axisGrid(X, ax, 28, 168);
        for (int i = 0; i < 3; i++) {
            double y = 46 + i * 44;
            label(x0 - 6, y - 1, names[i][0], 7.6, cs.text, false, 'r');
            label(x0 - 6, y + 8, names[i][1], 7.6, cs.text, false, 'r');
            Color col = i < 2 ? nwc : rc;
            line(X.applyAsDouble(rows[i][1] / 4), y + 2, X.applyAsDouble(rows[i][2] / 4), y + 2, col, 1.7 * LW);
            dot(X.applyAsDouble(rows[i][0] / 4), y + 2, 3.1 * DS, col, WHITE, .6);
            if (cs.showValues) label(Math.max(X.applyAsDouble(rows[i][2] / 4), X.applyAsDouble(rows[i][0] / 4)) + 5, y + 5, e.fixed(rows[i][0] / 4, 2, true), 8, cs.valuesInText ? cs.text : col, true, 'l');
        }
        label((x0 + x1) / 2, 192, q().text("AQI points per 25 percentage points"), 7.6, cs.text, false, 'm');
        // panel b
        layer("Panel b");
        panel(272, 10, "b   By season");
        line(272, 19, 286, 19, nwc, 1.8 * LW); label(290, 22, e.dirTitle() + " arrival share", 7.2, cs.text, false, 'l');
        line(392, 19, 406, 19, rc, 1.8 * LW); label(410, 22, "Local retention (<" + fmt0(e.set.localKm) + " km)", 7.2, cs.text, false, 'l');
        int ns = r.size() - 2;
        lo = 0; hi = 0;
        for (int s = 0; s < ns; s++) { StudyEngine.Estimate q = r.get(2 + s); lo = Math.min(lo, Math.min(q.lo, q.lo2) / 4); hi = Math.max(hi, Math.max(q.hi, q.hi2) / 4); }
        ax = niceAxis(lo, hi);
        double bx0 = 340, bx1 = 505;
        final double[] axb = ax;
        java.util.function.DoubleUnaryOperator XB = v -> bx0 + (v - axb[0]) / (axb[1] - axb[0]) * (bx1 - bx0);
        axisGrid(XB, ax, 28, 168);
        double rowH = 140.0 / Math.max(1, ns);
        for (int s = 0; s < ns; s++) {
            StudyEngine.Estimate q = r.get(2 + s);
            double y = 36 + s * rowH;
            label(bx0 - 6, y + rowH / 2 - 2, q.label + " (" + q.n + ")", 7.6, cs.text, false, 'r');
            double ya = y + rowH * .3, yb = y + rowH * .6;
            line(XB.applyAsDouble(q.lo / 4), ya, XB.applyAsDouble(q.hi / 4), ya, nwc, 1.6 * LW);
            dot(XB.applyAsDouble(q.slope / 4), ya, 2.6 * DS, nwc, WHITE, .5);
            line(XB.applyAsDouble(q.lo2 / 4), yb, XB.applyAsDouble(q.hi2 / 4), yb, rc, 1.6 * LW);
            dot(XB.applyAsDouble(q.slope2 / 4), yb, 2.6 * DS, rc, WHITE, .5);
        }
        label((bx0 + bx1) / 2, 192, q().text("AQI points per 25 percentage points"), 7.6, cs.text, false, 'm');
        layer("Note");
        label(256, 206, "Within year\u2013month estimates. Bars are 95% block bootstrap intervals (" + e.set.block + "-day blocks, "
                + String.format(Locale.ROOT, "%,d", e.set.reps) + " replicates).", 6.8, cs.sub, false, 'm');
    }


    // ------------------------------------------------------------------ Figure 7, bar-table design

    void retentionTable() {
        ChartStyle cs = CHART;
        double fs = cs.fontScale;
        List<StudyEngine.Estimate> r = e.retention;
        StudyEngine.Estimate one = r.get(0), both = r.get(1);
        layer("Title");
        label(0, 13, e.fill(word(cs.title7, CHART0.title7)), fit(e.fill(word(cs.title7, CHART0.title7)), 10.4 * fs, true, WIDTH), cs.text, true, 'l');
        label(0, 26, word(cs.sub7, CHART0.sub7), fit(word(cs.sub7, CHART0.sub7), 6.8 * fs, false, WIDTH), cs.sub, false, 'l');
        // rows: all days (both predictors) + seasons
        List<StudyEngine.Estimate> rows = new ArrayList<>();
        rows.add(both);
        for (int k = 2; k < r.size(); k++) rows.add(r.get(k));
        String[] sn = cs.seasonRows.trim().isEmpty() ? new String[0] : cs.seasonRows.split("\\|", -1);
        double gA = 100, gB = 305, wA = 185, wB = WIDTH - gB;
        double step = 19, y0 = 106;
        layer("Rows");
        if (cs.showHighlight) box(0, y0 - 9.5, WIDTH, 19, cs.highlight);
        label(0, 88, cs.colPeriod, 6.6 * fs, cs.text, true, 'l');
        for (int i = 0; i < rows.size(); i++) {
            String name = i == 0 ? cs.allRow.replace("{n}", String.valueOf(both.n))
                    : (i - 1 < sn.length && !sn[i - 1].trim().isEmpty() ? sn[i - 1] : rows.get(i).label);
            label(0, y0 + i * step + 3, name, 7.8 * fs, cs.text, true, 'l');
        }
        String hrs = e.set.lag + "";
        List<String> uncertain = new ArrayList<>();
        for (int grp = 0; grp < 2; grp++) {
            boolean a = grp == 0;
            double gx = a ? gA : gB, gw = a ? wA : wB;
            Color col = a ? cs.nw : cs.ret;
            layer(a ? e.dir() + " arrival share" : "Local retention");
            if (cs.showRules) box(gx, 38, gw - 8, 1.2, col);
            label(gx, 53, e.fill(a ? cs.grpA : cs.grpB), 8.6 * fs, col, true, 'l');
            String gs = e.fill(a ? cs.grpAsub : cs.grpBsub).trim();
            if (gs.isEmpty()) gs = a ? "Share of paths " + e.dirWord() + " of the city " + hrs + " hours before arrival"
                    : "Share of modelled sensitivity within " + fmt0(e.set.localKm) + " km of the city";
            label(gx, 65, gs, 6.2 * fs, cs.sub, false, 'l');
            double ciX = gx + gw - 62;
            label(gx, 88, word(cs.colAqi7, CHART0.colAqi7), 6.6 * fs, cs.text, true, 'l');
            if (cs.showCI) label(ciX, 88, cs.colCi7, 6.6 * fs, cs.text, true, 'l');
            double maxV = 1e-9;
            for (StudyEngine.Estimate q : rows) maxV = Math.max(maxV, Math.abs((a ? q.slope : q.slope2) / 4));
            double barMax = (cs.showCI ? ciX : gx + gw) - gx - 44;
            for (int i = 0; i < rows.size(); i++) {
                StudyEngine.Estimate q = rows.get(i);
                double v = (a ? q.slope : q.slope2) / 4, lo = (a ? q.lo : q.lo2) / 4, hi = (a ? q.hi : q.hi2) / 4;
                double y = y0 + i * step, bw = Math.abs(v) / maxV * barMax;
                box(gx, y - 4.3, Math.max(.8, bw), 8.6, col);
                boolean zero = lo <= 0 && hi >= 0;
                if (zero && i > 0) uncertain.add((a ? "D:" : "R:") + rows.get(i).label);
                if (cs.showValues) label(gx + bw + 3.5, y + 3, e.fixed(v, 2, true) + (zero && cs.star ? "*" : ""), 7.8 * fs, cs.text, true, 'l');
                if (cs.showCI) label(ciX, y + 2.8, e.fixed(lo, 2, false) + " to " + e.fixed(hi, 2, false), 6.4 * fs, cs.sub, false, 'l');
            }
        }
        layer("Notes");
        double ry = y0 + (rows.size() - 1) * step + 13;
        if (cs.showRules) line(0, ry, WIDTH, ry, cs.grid, .7);
        String n7 = cs.note7.trim();
        if (n7.isEmpty()) n7 = "Considering direction alone, the estimate was " + e.fixed(one.slope / 4, 2, true)
                + " " + q().points() + ". Including local retention changed it to " + e.fixed(both.slope / 4, 2, true) + ".";
        String[] nl = n7.split("\\|", -1);
        for (int k = 0; k < nl.length; k++) label(0, ry + 14 + k * 10, nl[k], 7.2 * fs, cs.text, true, 'l');
        String f7 = cs.foot7.trim();
        if (f7.isEmpty() && cs.star && !uncertain.isEmpty()) {
            List<String> rr = new ArrayList<>(), nn = new ArrayList<>();
            for (String u : uncertain) (u.startsWith("R:") ? rr : nn).add(u.substring(u.indexOf(':') + 1).toLowerCase(Locale.ROOT));
            StringBuilder b = new StringBuilder("* The interval includes zero.");
            if (!rr.isEmpty()) b.append(" For ").append(join(rr)).append(", the direction of the local retention association is uncertain.");
            if (!nn.isEmpty()) b.append(rr.isEmpty() ? " " : "|").append("For ").append(join(nn)).append(", the direction of the " + e.dirWord() + " association is uncertain.");
            f7 = b.toString();
        }
        if (!f7.isEmpty()) {
            String[] fl = f7.split("\\|", -1);
            double fy = ry + 14 + nl.length * 10 + 7;
            for (int k = 0; k < fl.length; k++) label(0, fy + k * 9, fl[k], 6.2 * fs, cs.sub, false, 'l');
        }
    }

    static String join(List<String> a) {
        if (a.size() == 1) return a.get(0);
        return String.join(", ", a.subList(0, a.size() - 1)) + " and " + a.get(a.size() - 1);
    }

    double[] niceAxis(double lo, double hi) {
        double span = Math.max(1e-6, hi - lo);
        double step = !q().isAqi() ? nice(span / 4) : span <= 6 ? 1 : span <= 12 ? 2 : span <= 30 ? 5 : 10;
        return new double[]{Math.floor(lo / step) * step, Math.ceil(hi / step) * step, step};
    }

    void axisGrid(java.util.function.DoubleUnaryOperator X, double[] ax, double top, double bottom) {
        for (double v = ax[0]; v <= ax[1] + 1e-9; v += ax[2]) {
            boolean z = Math.abs(v) < 1e-9;
            if (CHART.showGrid || z) line(X.applyAsDouble(v), top, X.applyAsDouble(v), bottom, z ? CHART.zero : CHART.grid, z ? .8 : .55);
            label(X.applyAsDouble(v), bottom + 10, fmt0(v), 7.4, CHART.sub, false, 'm');
        }
    }

    // ------------------------------------------------------------------ Figures 8 and 9

    void dispersion(String mode) {
        boolean daily = mode.equals("daily");
        int[] cs = e.contrastSeasons();
        String[] names = e.seasonNames();
        double[] cuts = {.0001, .001, .003, .01, .03, .1, 1};
        int panels = daily ? 4 : 2;
        for (int j = 0; j < panels; j++) {
            double x = 23 + (j % 2) * 260, y = 17 + (j / 2) * 179;
            String d = j % 2 == 0 ? "backward" : "forward";
            int s = daily ? (j < 2 ? cs[0] : cs[1]) : -1;
            layer("Titles");
            panel(x, y - 7, "abcd".charAt(j) + "   " + (daily ? names[s] : "Whole months") + "  \u00b7  " + (j % 2 == 0 ? "Backward sensitivity" : "Forward dispersion"));
            MapFrame mp = new MapFrame(x, y, 227, 143, ext(71, 109, 7, 33, j % 2 == 0 ? e.back : e.fwd, null));
            StudyEngine.Footprint fp = e.footprints.get(StudyEngine.fpKey(mode, d, s));
            if (fp != null) {
                layer("Shares");
                double dl = e.gridLat.length > 1 ? e.gridLat[1] - e.gridLat[0] : .25;
                Field fl = new Field(mp, daily ? 7 : 8, dl, cuts, MAP.ramp89, true);
                for (int v = 0; v < fp.share.length; v++)
                    for (int u = 0; u < fp.share[0].length; u++) {
                        double val = fp.share[v][u];
                        if (val < 1e-5) continue;
                        double X = e.gridLon[u], Y = e.gridLat[v];
                        if (X < mp.L - 1 && X + 360 < mp.R + 1) X += 360; else if (X > mp.R + 1 && X - 360 > mp.L - 1) X -= 360;
                        if (X > mp.L - 1 && X < mp.R + 1 && Y > mp.D - 1 && Y < mp.U + 1) fl.add(X, Y, val);
                    }
                fl.draw();
            }
            mp.context(false);
            mp.finish(false);
        }
        key(0, height(daily ? 7 : 8) - 24, 512, MAP.ramp89, new String[]{"0.00001", "0.0001", "0.001", "0.003", "0.01", "0.03", "0.1", "1+"}, null);
    }

    // ------------------------------------------------------------------ seasonal mean paths (extra plates)

    void seasonalPaths(StudyEngine.Tracks t, List<StudyEngine.ClusterStat> cls) {
        boolean back = t == e.back;
        String[] names = e.seasonNames(), months = e.seasonMonths();
        layer("Titles");
        panel(0, 11, "Seasonal mean paths   /   " + (back ? "Arrivals" : "Departures") + " at " + e.city());
        int n = e.nSeasons();
        for (int j = 0; j < Math.min(4, n); j++) {
            double x = 23 + (j % 2) * 260, y = 47 + (j / 2) * 205;
            List<Integer> idx = new ArrayList<>();
            for (int i = 0; i < t.n(); i++) if (e.season(t.start[i].getMonthValue()) == j) idx.add(i);
            layer("Titles");
            panel(x, y - 7, "abcd".charAt(j) + "   " + names[j] + "  \u00b7  " + months[j] + "   \u00b7   " + idx.size() + " paths");
            MapFrame mp = new MapFrame(x, y, 227, 145, back ? ext(49, 99, 4, 36, t, cls) : ext(72, 122, 6, 38, t, cls));
            mp.context(true);
            layer("Mean paths");
            double[] share = new double[e.set.clusters];
            for (int k = 1; k <= e.set.clusters; k++) {
                double[][] p = new double[t.nHours + 1][2];
                int m = 0;
                for (int i : idx) if (t.cluster[i] == k) { m++; for (int a = 0; a <= t.nHours; a++) { p[a][0] += t.lat[i][a]; p[a][1] += t.lon[i][a]; } }
                share[k - 1] = idx.isEmpty() ? 0 : 100.0 * m / idx.size();
                if (m == 0) continue;
                Color col = c(CLUS[(k - 1) % CLUS.length]);
                double[] xs = new double[p.length], ys = new double[p.length];
                for (int a = 0; a < p.length; a++) { xs[a] = mp.px(p[a][1] / m); ys[a] = mp.py(p[a][0] / m); }
                trace(xs, ys, col, 1.75);
                for (int u : new int[]{24, 48}) if (u < xs.length) dot(xs[u], ys[u], 1.4, WHITE, col, .65);
                dot(xs[xs.length - 1], ys[ys.length - 1], 2.3, col, WHITE, .5);
            }
            mp.finish(false);
            layer("Legend");
            for (int k = 0; k < e.set.clusters; k++) {
                double px = x + 45.3 * (k % 5), py = y + 169 + 11 * (k / 5);
                label(px, py, (back ? "B" : "F") + (k + 1), 8, c(CLUS[k % CLUS.length]), true, 'l');
                label(px + 12, py, String.format(Locale.ROOT, "%.1f%%", share[k]), 7.25, INK, false, 'l');
            }
        }
        layer("Note");
        label(2, 452, "Cluster IDs follow Table 2. Percentages use all UTC starts in the season. A 0% group has no mean path.", 8.2, INK, false, 'l');
        label(2, 465, "The black ring marks " + e.city() + ". Open circles show 24 and 48 hours. A solid circle marks the " + t.nHours + "-hour mean.", 8.2, SLATE, false, 'l');
        label(2, 478, "HYSPLIT  /  hourly positions  /  Geographic coordinates  /  MeteoInfo boundaries", 7.5, SUB, false, 'l');
    }

    static String fmt0(double v) { return v == Math.rint(v) ? String.valueOf((long) v) : Math.abs(v) < 1e-12 ? "0" : String.valueOf(round(v)); }
}
