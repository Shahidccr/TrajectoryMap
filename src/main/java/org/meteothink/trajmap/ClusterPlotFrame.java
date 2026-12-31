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

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.*;
import java.util.List;

/**
 * HYSPLIT-style cluster output graphs:
 * (1) cluster-mean trajectories map with percentages and a height panel,
 * (2) individual cluster panels with member trajectories,
 * (3) change in total spatial variance (TSV) vs number of clusters.
 */
public class ClusterPlotFrame extends JFrame {

    /** HYSPLIT trajectory colour order. */
    static final Color[] COLORS = {
            new Color(220, 0, 0), new Color(0, 0, 220), new Color(0, 160, 0), new Color(0, 180, 200),
            new Color(200, 0, 200), new Color(230, 140, 0), new Color(120, 60, 20), new Color(90, 90, 90),
            new Color(150, 150, 0), new Color(0, 90, 90), new Color(130, 0, 60), new Color(60, 60, 160)};

    private final TdumpParser.TdumpData data;
    private final TrajectoryCluster.Result res;
    private final double[] receptor;
    private double[] tsv;            // index = number of clusters (1..maxK)
    final LayoutTab layoutTab;

    public ClusterPlotFrame(Window owner, TdumpParser.TdumpData data, TrajectoryCluster.Result res, double[] receptor) {
        super("Cluster Plots (HYSPLIT style) – " + res.k + " clusters");
        this.data = data;
        this.res = res;
        this.receptor = receptor;
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setSize(1000, 820);
        setLocationRelativeTo(owner);

        JTabbedPane tabs = new JTabbedPane();
        Plot means = new Plot() { void draw(Graphics2D g, int w, int h) { drawMeans(g, w, h); } };
        Plot indiv = new Plot() { void draw(Graphics2D g, int w, int h) { drawIndividual(g, w, h); } };
        Plot tsvP = new Plot() { void draw(Graphics2D g, int w, int h) { drawTsv(g, w, h); } };
        tabs.addTab("Cluster means", means);
        tabs.addTab("Individual clusters", indiv);
        tabs.addTab("Change in TSV", tsvP);
        // 3D view: the 3D trajectory viewer in cluster mode, embedded as a tab
        Trajectory3DFrame f3 = new Trajectory3DFrame(this, data, null, receptor, res);
        Container view3d = f3.getContentPane();
        f3.setContentPane(new JPanel());
        f3.dispose();
        tabs.addTab("3D view", view3d);
        layoutTab = buildLayoutTab();
        tabs.addTab("Layout", layoutTab);

        JButton save = new JButton("Save this plot as PNG...");
        save.addActionListener(e -> {
            Plot p = (Plot) tabs.getSelectedComponent();
            String[] names = {"cluster_means", "cluster_members", "cluster_tsv"};
            savePng(p, names[tabs.getSelectedIndex()]);
        });
        JPanel south = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        south.add(save);
        add(tabs, BorderLayout.CENTER);
        add(south, BorderLayout.SOUTH);
        tabs.addChangeListener(e -> {
            boolean lay = tabs.getSelectedComponent() == layoutTab;
            south.setVisible(tabs.getSelectedComponent() instanceof Plot);
            if (lay) layoutTab.shown();
        });

        // TSV for 1..20 clusters takes a few seconds: compute in the background
        int maxK = Math.min(20, Math.max(2, total() - 1));
        new SwingWorker<double[], Void>() {
            @Override protected double[] doInBackground() {
                return TrajectoryCluster.tsvCurve(data.trajectories, maxK, res.distance, 42);
            }
            @Override protected void done() {
                try { tsv = get(); } catch (Exception ex) { tsv = new double[0]; }
                tsvP.repaint();
                // TSV plots on the layout page: their axis titles can become text boxes only now
                LayoutPanel pg = layoutTab.page;
                for (LayoutElement e : new ArrayList<>(pg.els)) {
                    if (!(e instanceof LayoutElement.PlotFrame)) continue;
                    LayoutElement.PlotFrame f = (LayoutElement.PlotFrame) e;
                    boolean has = pg.els.stream().anyMatch(t -> t instanceof LayoutElement.Text && ((LayoutElement.Text) t).owner == f);
                    if (f.separateTexts && !has && f.key.startsWith("Change in TSV")) f.splitTexts(pg);
                }
                pg.repaint();
            }
        }.execute();
    }

    /** For tests and batch use: compute the TSV curve now. */
    void computeTsvNow() {
        tsv = TrajectoryCluster.tsvCurve(data.trajectories, Math.min(20, Math.max(2, total() - 1)), res.distance, 42);
    }

    // ================================================================== layout tab

    static final String P_MAP = "Cluster means - map", P_PROFILE = "Cluster means - height profile",
            P_ALL = "Individual clusters - all panels", P_PCT = "Change in TSV - % change", P_TSV = "Change in TSV - TSV";

    private LayoutTab buildLayoutTab() {
        LayoutTab lt = new LayoutTab(null, true);
        LayoutPanel pg = lt.page;
        pg.plots.put(P_MAP, (g, w, h) -> drawMeansMap(g, new Rectangle2D.Double(40, 4, w - 56, h - 22)));
        pg.plots.put(P_PROFILE, (g, w, h) -> drawMeansProfile(g, new Rectangle2D.Double(52, 6, w - 74, h - 40)));
        pg.plots.put(P_ALL, (g, w, h) -> drawIndividual(g, w, h, true));
        for (int k = 0; k < res.k; k++) {
            final int kk = k;
            pg.plots.put("Individual clusters - cluster " + (k + 1), (g, w, h) ->
                    drawOneCluster(g, new Rectangle2D.Double(40, 20, w - 58, h - 38), kk, extentAll(false)));
        }
        pg.plots.put(P_PCT, (g, w, h) -> drawTsvPanel(g, new Rectangle2D.Double(58, 6, w - 70, h - 40), 0));
        pg.plots.put(P_TSV, (g, w, h) -> drawTsvPanel(g, new Rectangle2D.Double(58, 6, w - 70, h - 40), 1));
        pg.titleSupplier = () -> "Cluster-mean trajectories (" + res.k + " clusters)";
        lt.legendEntries = this::legendEntries;
        lt.legendTitle = "Clusters";
        lt.legendSymbol = 1;
        pg.defaultBuilder = this::defaultLayout;
        return lt;
    }

    private String legendEntries() {
        StringBuilder b = new StringBuilder();
        int tot = total();
        for (int k = 0; k < res.k; k++)
            b.append(String.format(Locale.ROOT, "#%06x %d (%.0f%%) - %d traj.\n", COLORS[k % COLORS.length].getRGB() & 0xFFFFFF,
                    k + 1, 100.0 * res.count[k] / Math.max(1, tot), res.count[k]));
        return b.toString();
    }

    /** Standard page: (a) means map, (b) height profile, (c) all cluster panels, (d) % change in TSV. */
    private void defaultLayout(LayoutPanel pg) {
        double W = pg.pageW, H = pg.pageH, m = 24, gap = 14;
        boolean portrait = H > W;
        List<LayoutElement> els = pg.els;
        els.add(new LayoutElement.Text(W / 2 - 200, 10, 400, 24, pg.defaultTitle(), new Font(Fonts.FAMILY, Font.BOLD, 16), 1));
        String dir = data.direction != null && data.direction.toUpperCase(Locale.ROOT).startsWith("F") ? "forward" : "backward";
        String sub = String.format(Locale.ROOT, "%d %s trajectories, %d h, %s; %s at %s", total(), dir,
                res.nPoints - 1, methodText(), receptorText(), heights());
        String dr = dateRange();
        if (!dr.isEmpty()) sub += ";  start dates " + dr;
        LayoutElement.Text st = new LayoutElement.Text(W / 2 - 260, 34, 520, 14, sub, new Font(Fonts.FAMILY, Font.PLAIN, 9), 1);
        st.color = new Color(60, 60, 60);
        els.add(st);
        double top = 54, bottom = H - 26;
        double[][] r;   // x, y, w, h of (a) map, (b) profile, (c) clusters, (d) TSV
        if (portrait) {
            double cw = W - 2 * m, h1 = (bottom - top) * 0.40, h2 = (bottom - top) * 0.16, h3 = bottom - top - h1 - h2 - 2 * gap;
            r = new double[][]{{m, top, cw, h1}, {m, top + h1 + gap, cw, h2},
                    {m, top + h1 + h2 + 2 * gap, cw * 0.58, h3}, {m + cw * 0.58 + gap, top + h1 + h2 + 2 * gap, cw * 0.42 - gap, h3 * 0.6}};
        } else {
            double lw = (W - 2 * m - gap) * 0.62, rw = W - 2 * m - gap - lw, hh = bottom - top;
            double h1 = hh * 0.70, h2 = hh - h1 - gap, h3 = hh * 0.62, h4 = hh - h3 - gap;
            r = new double[][]{{m, top, lw, h1}, {m, top + h1 + gap, lw, h2},
                    {m + lw + gap, top, rw, h3}, {m + lw + gap, top + h3 + gap, rw, h4}};
        }
        String[] keys = {P_MAP, P_PROFILE, P_ALL, P_PCT};
        String[] tags = {"(a)", "(b)", "(c)", "(d)"};
        for (int i = 0; i < 4; i++) {
            LayoutElement.PlotFrame f = new LayoutElement.PlotFrame(r[i][0], r[i][1], r[i][2], r[i][3], keys[i]);
            els.add(f);
            f.splitTexts(pg);          // titles and labels as separate, editable text boxes
            els.add(new LayoutElement.Text(r[i][0] + 2, r[i][1] + 2, 24, 14, tags[i], new Font(Fonts.FAMILY, Font.BOLD, 11), 0));
        }
        // legend and north arrow go in the map corners with the fewest cluster-mean points
        Rectangle2D mr = new Rectangle2D.Double(r[0][0] + 40, r[0][1] + 4, r[0][2] - 56, r[0][3] - 22);
        double[] e = extentAll(true);
        MapBox mb = new MapBox(e[0], e[1], e[2], e[3], mr);
        double lw = 128, lh = 22 + 15 * res.k, in = 6;
        double[][] corner = {{mr.getMinX() + in, mr.getMinY() + in}, {mr.getMaxX() - lw - in, mr.getMinY() + in},
                {mr.getMinX() + in, mr.getMaxY() - lh - in}, {mr.getMaxX() - lw - in, mr.getMaxY() - lh - in}};
        int best = 0, bestN = Integer.MAX_VALUE;
        for (int c = 0; c < 4; c++) {
            Rectangle2D box = new Rectangle2D.Double(corner[c][0] - 30, corner[c][1] - 16, lw + 60, lh + 32);  // + room for labels
            int n = 0;
            for (int k = 0; k < res.k; k++)
                for (int j = 0; j < res.nPoints; j++) if (box.contains(mb.x(res.meanLon[k][j]), mb.y(res.meanLat[k][j]))) n++;
            if (receptor != null && box.contains(mb.x(receptor[1]), mb.y(receptor[0]))) n += 50;
            if (n < bestN) { bestN = n; best = c; }
        }
        LayoutElement.KeyLegend lg = new LayoutElement.KeyLegend(corner[best][0], corner[best][1], lw, lh, legendEntries());
        lg.title = "Clusters";
        lg.symbol = 1;
        els.add(lg);
        boolean arrowLeft = best == 1;
        els.add(new LayoutElement.NorthArrow(arrowLeft ? mr.getMinX() + 10 : mr.getMaxX() - 34, mr.getMinY() + 8, 24, 38));
        LayoutElement.Text note = new LayoutElement.Text(m, H - 20, 300, 12,
                "Created with TrajectoryMap (MeteoInfo plugin)", new Font(Fonts.FAMILY, Font.ITALIC, 8), 0);
        note.color = new Color(90, 90, 90);
        els.add(note);
    }

    // ================================================================== plot container

    abstract static class Plot extends JPanel {
        Plot() { setBackground(Color.WHITE); }
        abstract void draw(Graphics2D g, int w, int h);
        @Override protected void paintComponent(Graphics g0) {
            super.paintComponent(g0);
            Graphics2D g = (Graphics2D) g0.create();
            hints(g);
            draw(g, getWidth(), getHeight());
            g.dispose();
        }
        BufferedImage render(double scale) {
            int w = getWidth(), h = getHeight();
            BufferedImage img = new BufferedImage((int) (w * scale), (int) (h * scale), BufferedImage.TYPE_INT_RGB);
            Graphics2D g = img.createGraphics();
            g.setColor(Color.WHITE); g.fillRect(0, 0, img.getWidth(), img.getHeight());
            hints(g);
            g.scale(scale, scale);
            draw(g, w, h);
            g.dispose();
            return img;
        }
    }

    static void hints(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
    }

    private void savePng(Plot p, String name) {
        JFileChooser fc = new JFileChooser();
        fc.setFileFilter(new FileNameExtensionFilter("PNG Image", "png"));
        fc.setSelectedFile(new File(name + ".png"));
        File f = Dialogs.save(fc, this, "png");
        if (f == null) return;
        try {
            ImageIO.write(p.render(3.0), "png", f);
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Error: " + ex.getMessage());
        }
    }

    // ================================================================== map helper

    /** Equal-scale lon/lat box fitted into a screen rectangle. */
    static class MapBox {
        double minLon, maxLon, minLat, maxLat;
        final Rectangle2D r;
        MapBox(double a, double b, double c, double d, Rectangle2D r) {
            this.r = r;
            double pad = Math.max(b - a, d - c) * 0.08 + 0.5;
            a -= pad; b += pad; c -= pad; d += pad;
            double cx = (a + b) / 2, cy = (c + d) / 2, lonR = b - a, latR = d - c;
            double degPerPx = Math.max(lonR / r.getWidth(), latR / r.getHeight());
            // zoom / pan set for a plot on the Layout page (1 and 0 elsewhere)
            cx += LayoutElement.PlotStyle.panLon; cy += LayoutElement.PlotStyle.panLat;
            degPerPx /= LayoutElement.PlotStyle.zoom;
            lonR = degPerPx * r.getWidth(); latR = degPerPx * r.getHeight();
            minLon = cx - lonR / 2; maxLon = cx + lonR / 2; minLat = cy - latR / 2; maxLat = cy + latR / 2;
            if (LayoutElement.PlotStyle.maps != null)
                LayoutElement.PlotStyle.maps.add(new double[]{minLon, maxLon, minLat, maxLat, r.getX(), r.getY(), r.getWidth(), r.getHeight()});
        }
        double x(double lon) { return r.getX() + (lon - minLon) / (maxLon - minLon) * r.getWidth(); }
        double y(double lat) { return r.getY() + (maxLat - lat) / (maxLat - minLat) * r.getHeight(); }
    }

    /** Coastlines, borders, dashed lat/lon lines with labels, frame. */
    static void drawBaseMap(Graphics2D g, MapBox m, boolean labels) {
        drawBaseMap(g, m, labels, null);
    }

    /** Base map; {@code underlay} (e.g. a shaded weather field) is painted on the white background first. */
    static void drawBaseMap(Graphics2D g, MapBox m, boolean labels, java.util.function.Consumer<Graphics2D> underlay) {
        Shape oldClip = g.getClip();
        g.setColor(Color.WHITE);
        g.fill(m.r);
        LayoutElement.clipTo(g, m.r);
        if (underlay != null) underlay.accept(g);
        double span = Math.max(m.maxLon - m.minLon, m.maxLat - m.minLat);
        double step = Trajectory3DFrame.niceStep(span / 6);
        // small panels: keep labels at least ~42 px apart
        for (int i = 0; i < 6 && step / (m.maxLon - m.minLon) * m.r.getWidth() < 42; i++)
            step = Trajectory3DFrame.niceStep(step * 2.2);
        g.setColor(new Color(150, 150, 150));
        g.setStroke(new BasicStroke(P(0.6), BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10, new float[]{2, 3}, 0));
        for (double v = Math.ceil(m.minLon / step) * step; v <= m.maxLon; v += step)
            g.draw(new Line2D.Double(m.x(v), m.r.getMinY(), m.x(v), m.r.getMaxY()));
        for (double v = Math.ceil(m.minLat / step) * step; v <= m.maxLat; v += step)
            g.draw(new Line2D.Double(m.r.getMinX(), m.y(v), m.r.getMaxX(), m.y(v)));
        g.setColor(new Color(140, 140, 140));
        g.setStroke(new BasicStroke(P(0.6)));
        for (CoastlineData.Segment s : CoastlineData.around(CoastlineData.getBoundaries(), m.minLon, m.maxLon)) seg(g, m, s);
        g.setColor(Color.BLACK);
        g.setStroke(new BasicStroke(P(0.9)));
        for (CoastlineData.Segment s : CoastlineData.around(CoastlineData.getCoastlines(), m.minLon, m.maxLon)) seg(g, m, s);
        g.setClip(oldClip);
        LayoutElement.resync(g);
        g.setColor(Color.BLACK);
        g.setStroke(new BasicStroke(P(1.2)));
        g.draw(m.r);
        if (!labels) return;
        g.setFont(new Font(Fonts.FAMILY, Font.PLAIN, 10));
        FontMetrics fm = g.getFontMetrics();
        for (double v = Math.ceil(m.minLon / step) * step; v <= m.maxLon; v += step) {
            String t = Trajectory3DFrame.lonLabel(v);
            g.drawString(t, (float) (m.x(v) - fm.stringWidth(t) / 2.0), (float) (m.r.getMaxY() + 12));
        }
        for (double v = Math.ceil(m.minLat / step) * step; v <= m.maxLat; v += step) {
            if (Math.abs(v) > 90) continue;
            String t = Trajectory3DFrame.latLabel(v);
            g.drawString(t, (float) (m.r.getMinX() - fm.stringWidth(t) - 4), (float) (m.y(v) + 4));
        }
    }

    private static void seg(Graphics2D g, MapBox m, CoastlineData.Segment s) {
        if (!s.intersects(m.minLon, m.maxLon, m.minLat, m.maxLat)) return;
        Path2D.Double p = new Path2D.Double();
        for (int i = 0; i < s.lons.length; i++) {
            double x = m.x(s.lons[i]), y = m.y(s.lats[i]);
            if (i == 0 || Math.abs(s.lons[i] - s.lons[i - 1]) > 180) p.moveTo(x, y); else p.lineTo(x, y);
        }
        g.draw(p);
    }

    /** HYSPLIT-like marker symbols: triangle, square, circle, diamond, star, inverted triangle ... */
    static void symbol(Graphics2D g, int k, double x, double y, double s) {
        Shape sh;
        switch (k % 6) {
            case 0: { Path2D p = new Path2D.Double(); p.moveTo(x, y - s); p.lineTo(x + s, y + s * 0.8); p.lineTo(x - s, y + s * 0.8); p.closePath(); sh = p; break; }
            case 1: sh = new Rectangle2D.Double(x - s * 0.85, y - s * 0.85, s * 1.7, s * 1.7); break;
            case 2: sh = new Ellipse2D.Double(x - s, y - s, 2 * s, 2 * s); break;
            case 3: { Path2D p = new Path2D.Double(); p.moveTo(x, y - s * 1.2); p.lineTo(x + s, y); p.lineTo(x, y + s * 1.2); p.lineTo(x - s, y); p.closePath(); sh = p; break; }
            case 4: sh = star(x, y, s * 1.3); break;
            default: { Path2D p = new Path2D.Double(); p.moveTo(x, y + s); p.lineTo(x + s, y - s * 0.8); p.lineTo(x - s, y - s * 0.8); p.closePath(); sh = p; }
        }
        g.fill(sh);
    }

    static Shape star(double x, double y, double r) {
        Path2D p = new Path2D.Double();
        for (int i = 0; i < 10; i++) {
            double a = -Math.PI / 2 + i * Math.PI / 5, rr = i % 2 == 0 ? r : r * 0.45;
            double px = x + rr * Math.cos(a), py = y + rr * Math.sin(a);
            if (i == 0) p.moveTo(px, py); else p.lineTo(px, py);
        }
        p.closePath();
        return p;
    }

    /** Width multipliers from the Layout plot item's Properties (1 on screen). */
    static float L(double w) { return (float) (w * LayoutElement.PlotStyle.line); }
    static float P(double w) { return (float) (w * LayoutElement.PlotStyle.map); }
    static double M() { return LayoutElement.PlotStyle.marker; }

    static void sourceStar(Graphics2D g, double x, double y) {
        Shape s = star(x, y, 7 * LayoutElement.PlotStyle.marker);
        g.setColor(Color.BLACK); g.fill(s);
    }

    // ================================================================== info text

    private int total() { int t = 0; for (int c : res.count) t += c; return t; }

    private String dateRange() {
        int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
        for (int i = 0; i < res.assign.length; i++) {
            if (res.assign[i] < 0) continue;
            TdumpParser.Trajectory t = data.trajectories.get(i);
            int y = t.startYear < 100 ? t.startYear + 2000 : t.startYear;
            int d = y * 10000 + t.startMonth * 100 + t.startDay;
            lo = Math.min(lo, d); hi = Math.max(hi, d);
        }
        if (lo == Integer.MAX_VALUE || lo < 19000101) return "";
        return String.format(Locale.ROOT, "%04d-%02d-%02d to %04d-%02d-%02d", lo / 10000, lo / 100 % 100, lo % 100, hi / 10000, hi / 100 % 100, hi % 100);
    }

    private String heights() {
        TreeSet<Long> hs = new TreeSet<>();
        for (int i = 0; i < res.assign.length; i++) if (res.assign[i] >= 0) hs.add(Math.round(data.trajectories.get(i).startAlt));
        if (hs.size() > 3) return hs.first() + "–" + hs.last() + " m AGL";
        StringBuilder sb = new StringBuilder();
        for (long h : hs) { if (sb.length() > 0) sb.append(", "); sb.append(h); }
        return sb + " m AGL";
    }

    private String receptorText() {
        if (receptor == null) return "";
        return String.format(Locale.ROOT, "%.2f %s %.2f %s", Math.abs(receptor[0]), receptor[0] >= 0 ? "N" : "S",
                Math.abs(receptor[1]), receptor[1] >= 0 ? "E" : "W");
    }

    private void header(Graphics2D g, int x, int y, String title) {
        g.setColor(Color.BLACK);
        g.setFont(new Font(Fonts.FAMILY, Font.BOLD, 13));
        g.drawString(title, x, y);
        g.setFont(new Font(Fonts.FAMILY, Font.PLAIN, 11));
        String dir = data.direction != null && data.direction.toUpperCase(Locale.ROOT).startsWith("F") ? "forward" : "backward";
        g.drawString(String.format(Locale.ROOT, "%d %s trajectories, %d h, %s; %s at %s", total(), dir,
                res.nPoints - 1, methodText(), receptorText(), heights()), x, y + 16);
        String dr = dateRange();
        if (!dr.isEmpty()) g.drawString("Start dates: " + dr, x, y + 31);
    }

    private String methodText() {
        String l = res.distance.label;
        return l.startsWith("HYSPLIT") ? (l.contains("exe") ? "HYSPLIT cluster.exe" : "HYSPLIT clustering method") : l + " distance";
    }

    private double[] extentAll(boolean meansOnly) {
        double a = 1e9, b = -1e9, c = 1e9, d = -1e9;
        if (meansOnly) {
            for (int k = 0; k < res.k; k++)
                for (int j = 0; j < res.nPoints; j++) {
                    a = Math.min(a, res.meanLon[k][j]); b = Math.max(b, res.meanLon[k][j]);
                    c = Math.min(c, res.meanLat[k][j]); d = Math.max(d, res.meanLat[k][j]);
                }
        } else {
            for (int i = 0; i < res.assign.length; i++) {
                if (res.assign[i] < 0) continue;
                for (TdumpParser.TrajectoryPoint p : data.trajectories.get(i).points) {
                    a = Math.min(a, p.lon); b = Math.max(b, p.lon); c = Math.min(c, p.lat); d = Math.max(d, p.lat);
                }
            }
        }
        return new double[]{a, b, c, d};
    }

    // ================================================================== (1) cluster means

    void drawMeans(Graphics2D g, int w, int h) {
        header(g, 60, 24, "Cluster-mean trajectories (" + res.k + " clusters)");
        int top = 70, left = 60, right = 30;
        int profH = Math.max(110, (int) (h * 0.2));
        Rectangle2D mapR = new Rectangle2D.Double(left, top, w - left - right, h - top - profH - 70);
        drawMeansMap(g, mapR);
        drawMeansProfile(g, new Rectangle2D.Double(left, mapR.getMaxY() + 30, mapR.getWidth(), profH));
    }

    /** Map of the cluster means in rectangle mapR (lat/lon labels are drawn outside it). */
    void drawMeansMap(Graphics2D g, Rectangle2D mapR) {
        double[] e = extentAll(true);
        MapBox m = new MapBox(e[0], e[1], e[2], e[3], mapR);
        SvgGraphics2D.layer(g, "Base map");
        drawBaseMap(g, m, true);

        SvgGraphics2D.layer(g, "Cluster mean paths");
        Shape oldClip = g.getClip();
        LayoutElement.clipTo(g, mapR);
        int tot = total();
        int mstep = 6;
        for (int k = 0; k < res.k; k++) {
            Color col = COLORS[k % COLORS.length];
            Path2D.Double p = new Path2D.Double();
            for (int j = 0; j < res.nPoints; j++) {
                double x = m.x(res.meanLon[k][j]), y = m.y(res.meanLat[k][j]);
                if (j == 0) p.moveTo(x, y); else p.lineTo(x, y);
            }
            g.setColor(col);
            g.setStroke(new BasicStroke(L(2.2), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(p);
            for (int j = mstep; j < res.nPoints; j += mstep) symbol(g, k, m.x(res.meanLon[k][j]), m.y(res.meanLat[k][j]), 4 * M());
        }
        SvgGraphics2D.layer(g, "Cluster labels");
        // labels "1 (37.7%)" at the far end of each mean, nudged apart
        g.setFont(new Font(Fonts.FAMILY, Font.BOLD, 13));
        FontMetrics fm = g.getFontMetrics();
        List<Rectangle2D> placed = new ArrayList<>();
        for (int k = 0; k < res.k; k++) {
            int j = res.nPoints - 1;
            double x = m.x(res.meanLon[k][j]), y = m.y(res.meanLat[k][j]);
            if (!mapR.contains(x, y)) continue;      // end point outside the (zoomed) map
            String t = String.format(Locale.ROOT, "%d (%.0f%%)", k + 1, 100.0 * res.count[k] / Math.max(1, tot));
            double tw = fm.stringWidth(t), th = fm.getAscent();
            double lx = x + 6, ly = y - 6;
            if (lx + tw > mapR.getMaxX() - 2) lx = x - tw - 6;
            if (ly - th < mapR.getMinY() + 2) ly = y + th + 6;
            Rectangle2D box = new Rectangle2D.Double(lx - 2, ly - th - 1, tw + 4, th + 4);
            for (int tries = 0; tries < 8 && intersectsAny(box, placed); tries++) {
                ly += th + 3;
                box = new Rectangle2D.Double(lx - 2, ly - th - 1, tw + 4, th + 4);
            }
            placed.add(box);
            g.setColor(COLORS[k % COLORS.length]);
            label(g, t, lx, ly, false, false, new Color(255, 255, 255, 220));
        }
        SvgGraphics2D.layer(g, "Receptor");
        if (receptor != null) sourceStar(g, m.x(receptor[1]), m.y(receptor[0]));
        g.setClip(oldClip);
        LayoutElement.resync(g);
    }

    /** HYSPLIT-style height panel: height vs hours along the trajectory, plot area pr (axis labels outside). */
    void drawMeansProfile(Graphics2D g, Rectangle2D pr) {
        SvgGraphics2D.layer(g, "Height axes");
        int mstep = 6;
        double hmax = 0;
        for (int k = 0; k < res.k; k++) for (int j = 0; j < res.nPoints; j++) hmax = Math.max(hmax, res.meanAlt[k][j]);
        hmax = Trajectory3DFrame.niceCeil(Math.max(100, hmax));
        g.setColor(Color.BLACK);
        g.setStroke(new BasicStroke(P(1.2)));
        g.draw(pr);
        g.setFont(new Font(Fonts.FAMILY, Font.PLAIN, 10));
        FontMetrics fm = g.getFontMetrics();
        double hs = Trajectory3DFrame.niceStep(hmax / 4);
        g.setStroke(new BasicStroke(0.5f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10, new float[]{2, 3}, 0));
        for (double v = 0; v <= hmax + 1e-6; v += hs) {
            double y = pr.getMaxY() - v / hmax * pr.getHeight();
            g.setColor(new Color(170, 170, 170));
            if (v > 0 && v < hmax) g.draw(new Line2D.Double(pr.getMinX(), y, pr.getMaxX(), y));
            g.setColor(Color.BLACK);
            String t = String.format(Locale.ROOT, "%.0f", v);
            g.drawString(t, (float) (pr.getMinX() - fm.stringWidth(t) - 4), (float) (y + 4));
        }
        boolean backward = data.direction == null || !data.direction.toUpperCase(Locale.ROOT).startsWith("F");
        int n = res.nPoints - 1;
        int ts = n > 96 ? 24 : n > 48 ? 12 : 6;
        g.setStroke(new BasicStroke(1f));
        for (int j = 0; j <= n; j += ts) {
            // HYSPLIT layout: arrival (backward) or start (forward) on the left
            double x = pr.getMinX() + j / (double) n * pr.getWidth();
            String t = backward ? (j == 0 ? "0" : "-" + j) : String.valueOf(j);
            g.setColor(Color.BLACK);
            g.draw(new Line2D.Double(x, pr.getMaxY(), x, pr.getMaxY() + 4));
            g.drawString(t, (float) (x - fm.stringWidth(t) / 2.0), (float) (pr.getMaxY() + 15));
        }
        String xt = "Hours " + (backward ? "before arrival" : "after start");
        label(g, xt, pr.getCenterX() - fm.stringWidth(xt) / 2.0, pr.getMaxY() + 28, false, true, null);
        label(g, "Meters AGL", pr.getMinX() - 40, pr.getCenterY() + fm.stringWidth("Meters AGL") / 2.0, true, true, null);
        SvgGraphics2D.layer(g, "Height profiles");
        Shape c2 = g.getClip();
        LayoutElement.clipTo(g, pr);
        for (int k = 0; k < res.k; k++) {
            Color col = COLORS[k % COLORS.length];
            Path2D.Double p = new Path2D.Double();
            for (int j = 0; j <= n; j++) {
                double x = pr.getMinX() + j / (double) n * pr.getWidth();
                double y = pr.getMaxY() - res.meanAlt[k][j] / hmax * pr.getHeight();
                if (j == 0) p.moveTo(x, y); else p.lineTo(x, y);
            }
            g.setColor(col);
            g.setStroke(new BasicStroke(L(1.8)));
            g.draw(p);
            for (int j = mstep; j <= n; j += mstep) {
                double x = pr.getMinX() + j / (double) n * pr.getWidth();
                symbol(g, k, x, pr.getMaxY() - res.meanAlt[k][j] / hmax * pr.getHeight(), 3.2 * M());
            }
        }
        g.setClip(c2);
        LayoutElement.resync(g);
    }

    /**
     * Text rotated 90 degrees anticlockwise with its baseline at x, starting at y (reading upwards).
     * Rotates and un-rotates the same Graphics (no create()), which FreeHEP PDF/EPS export needs.
     */
    /**
     * A plot title or label in the current font and colour. In the Layout it can instead become a
     * separate, editable text box (recorded, not drawn) or be left out (already a text box).
     * x, y = start of the baseline (vertical text: bottom end). bg = optional background box.
     */
    static void label(Graphics2D g, String t, double x, double y, boolean vertical, boolean centred, Color bg) {
        if (LayoutElement.PlotStyle.collect != null) {
            LayoutElement.PlotStyle.collect.add(new LayoutElement.TextItem(t, x, y, g.getFont(), g.getColor(), vertical, centred, bg));
            return;
        }
        if (LayoutElement.PlotStyle.hideTexts) return;
        if (bg != null && !vertical) {
            FontMetrics fm = g.getFontMetrics();
            Color c = g.getColor();
            g.setColor(bg);
            g.fill(new Rectangle2D.Double(x - 2, y - fm.getAscent() - 1, fm.stringWidth(t) + 4, fm.getAscent() + 4));
            g.setColor(c);
        }
        if (vertical) verticalText(g, t, x, y);
        else g.drawString(t, (float) x, (float) y);
    }

    static void verticalText(Graphics2D g, String t, double x, double y) {
        g.translate(x, y);
        g.rotate(-Math.PI / 2);
        g.drawString(t, 0f, 0f);
        g.rotate(Math.PI / 2);
        g.translate(-x, -y);
    }

    private static boolean intersectsAny(Rectangle2D r, List<Rectangle2D> list) {
        for (Rectangle2D o : list) if (o.intersects(r)) return true;
        return false;
    }

    // ================================================================== (2) individual clusters

    void drawIndividual(Graphics2D g, int w, int h) { drawIndividual(g, w, h, false); }

    /** All cluster panels; {@code lay} = for the Layout page (no header or footnote). */
    void drawIndividual(Graphics2D g, int w, int h, boolean lay) {
        if (!lay) header(g, 20, 22, "Trajectories in each cluster");
        int cols = (int) Math.ceil(Math.sqrt(res.k)), rows = (int) Math.ceil(res.k / (double) cols);
        int top = lay ? 14 : 62, gap = 34, left = 46, right = lay ? 20 : 14, bottom = lay ? 16 : 26;
        double cw = (w - left - right - (cols - 1) * gap) / (double) cols;
        double ch = (h - top - bottom - (rows - 1) * (gap + 6)) / (double) rows;
        double[] e = extentAll(false);   // same extent in every panel, so they can be compared
        for (int k = 0; k < res.k; k++) {
            int r = k / cols, c = k % cols;
            Rectangle2D box = new Rectangle2D.Double(left + c * (cw + gap), top + 16 + r * (ch + gap + 6), cw, ch - 16);
            SvgGraphics2D.layer(g, "Cluster " + (k + 1));
            drawOneCluster(g, box, k, e);
        }
        if (lay) return;
        g.setFont(new Font(Fonts.FAMILY, Font.PLAIN, 10));
        g.setColor(Color.DARK_GRAY);
        g.drawString("Thin lines: member trajectories.  Black line: cluster mean.  Star: source.", 20, h - 8);
    }

    /** One cluster's members and mean in box, with its "Cluster k of n" label above the box. */
    void drawOneCluster(Graphics2D g, Rectangle2D box, int k, double[] e) {
        int tot = total();
        double a = Math.max(0.4, Math.min(1, box.getWidth() / 320.0));   // thinner lines in small panels
        double mapW = LayoutElement.PlotStyle.map, mk = LayoutElement.PlotStyle.marker;
        LayoutElement.PlotStyle.map = mapW * Math.max(0.55, a);
        LayoutElement.PlotStyle.marker = mk * Math.max(0.55, a);
        try { drawOneClusterBody(g, box, k, e, a, tot); }
        finally { LayoutElement.PlotStyle.map = mapW; LayoutElement.PlotStyle.marker = mk; }
    }

    private void drawOneClusterBody(Graphics2D g, Rectangle2D box, int k, double[] e, double a, int tot) {
        MapBox m = new MapBox(e[0], e[1], e[2], e[3], box);
        drawBaseMap(g, m, true);
        Color col = COLORS[k % COLORS.length];
        Shape old = g.getClip();
        LayoutElement.clipTo(g, box);
        g.setColor(new Color(col.getRed(), col.getGreen(), col.getBlue(), 120));
        g.setStroke(new BasicStroke((float) (L(0.9) * a)));
        for (int i = 0; i < res.assign.length; i++) {
            if (res.assign[i] != k) continue;
            Path2D.Double p = new Path2D.Double();
            List<TdumpParser.TrajectoryPoint> pts = data.trajectories.get(i).points;
            for (int j = 0; j < pts.size(); j++) {
                double x = m.x(pts.get(j).lon), y = m.y(pts.get(j).lat);
                if (j == 0) p.moveTo(x, y); else p.lineTo(x, y);
            }
            g.draw(p);
        }
        Path2D.Double mp = new Path2D.Double();
        for (int j = 0; j < res.nPoints; j++) {
            double x = m.x(res.meanLon[k][j]), y = m.y(res.meanLat[k][j]);
            if (j == 0) mp.moveTo(x, y); else mp.lineTo(x, y);
        }
        g.setColor(Color.WHITE);
        g.setStroke(new BasicStroke((float) (L(4.5) * a), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(mp);
        g.setColor(Color.BLACK);
        g.setStroke(new BasicStroke((float) (L(2.2) * a), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(mp);
        if (receptor != null) sourceStar(g, m.x(receptor[1]), m.y(receptor[0]));
        g.setClip(old);
        LayoutElement.resync(g);
        g.setColor(col);
        String lab;
        if (box.getWidth() >= 230) {
            g.setFont(new Font(Fonts.FAMILY, Font.BOLD, 12));
            lab = String.format(Locale.ROOT, "Cluster %d of %d:  %d trajectories (%.1f%%)", k + 1, res.k, res.count[k], 100.0 * res.count[k] / Math.max(1, tot));
        } else {
            g.setFont(new Font(Fonts.FAMILY, Font.BOLD, 9));
            lab = String.format(Locale.ROOT, "C%d: %d traj. (%.0f%%)", k + 1, res.count[k], 100.0 * res.count[k] / Math.max(1, tot));
        }
        label(g, lab, box.getX(), box.getY() - 4, false, false, null);
    }

    // ================================================================== (3) change in TSV

    private boolean tsvMissing(Graphics2D g, double x, double y) {
        if (tsv != null && tsv.length >= 3) return false;
        g.setColor(Color.DARK_GRAY);
        g.setFont(new Font(Fonts.FAMILY, Font.PLAIN, 13));
        g.drawString(tsv == null ? "Computing total spatial variance for 1–20 clusters…"
                : "Not enough trajectories for this chart.", (float) x, (float) y);
        return true;
    }

    void drawTsv(Graphics2D g, int w, int h) {
        if (tsvMissing(g, 60, 60)) return;
        header(g, 60, 24, "Change in total spatial variance (TSV)");
        double ph = (h - 140) / 2.0;
        drawTsvPanel(g, new Rectangle2D.Double(80, 70, w - 120, ph - 30), 0);
        drawTsvPanel(g, new Rectangle2D.Double(80, 70 + ph + 20, w - 120, ph - 30), 1);
        g.setFont(new Font(Fonts.FAMILY, Font.PLAIN, 11));
        g.setColor(Color.DARK_GRAY);
        g.drawString("Read from left to right: clusters are merged one at a time. A large jump in % change means two "
                + "different pathways were merged,", 80, h - 34);
        g.drawString("so use the number of clusters just before the jump.  Red dashed line: the "
                + res.k + " clusters currently shown.", 80, h - 18);
    }

    /** which = 0: % change in TSV when merging k+1 to k clusters; 1: TSV as % of the 1-cluster TSV. */
    void drawTsvPanel(Graphics2D g, Rectangle2D r, int which) {
        if (tsvMissing(g, r.getMinX(), r.getMinY() + 20)) return;
        int maxK = tsv.length - 1;
        // x axis: number of clusters decreasing to the right, as in HYSPLIT
        java.util.function.IntToDoubleFunction X = k -> r.getMinX() + (maxK - k) / (double) (maxK - 1) * r.getWidth();
        Path2D.Double p = new Path2D.Double();
        boolean st = false;
        double[] y = new double[maxK + 1];
        int kHi;
        if (which == 0) {
            double[] pct = new double[maxK + 1];
            double pmax = 1;
            for (int k = 1; k < maxK; k++) {
                pct[k] = tsv[k + 1] > 0 ? 100.0 * (tsv[k] - tsv[k + 1]) / tsv[k + 1] : 0;
                pmax = Math.max(pmax, pct[k]);
            }
            pmax = Trajectory3DFrame.niceCeil(pmax);
            SvgGraphics2D.layer(g, "% change axes");
            axes(g, r, r.getHeight() < 220 ? "% change in TSV" : "% change in TSV (merging k+1 → k)", 0, pmax, maxK, X);
            for (int k = 1; k < maxK; k++) y[k] = r.getMaxY() - pct[k] / pmax * r.getHeight();
            kHi = maxK - 1;
            SvgGraphics2D.layer(g, "% change curve");
            g.setColor(new Color(0, 0, 200));
        } else {
            double tmax = tsv[1];
            SvgGraphics2D.layer(g, "TSV axes");
            axes(g, r, r.getHeight() < 220 ? "TSV (%)" : "TSV (% of 1-cluster TSV)", 0, 100, maxK, X);
            for (int k = 1; k <= maxK; k++) y[k] = r.getMaxY() - (100 * tsv[k] / tmax) / 100 * r.getHeight();
            kHi = maxK;
            SvgGraphics2D.layer(g, "TSV curve");
            g.setColor(new Color(200, 0, 0));
        }
        for (int k = kHi; k >= 1; k--) {
            double x = X.applyAsDouble(k);
            if (!st) { p.moveTo(x, y[k]); st = true; } else p.lineTo(x, y[k]);
        }
        g.setStroke(new BasicStroke(L(2)));
        g.draw(p);
        for (int k = kHi; k >= 1; k--) g.fill(new Ellipse2D.Double(X.applyAsDouble(k) - 3 * M(), y[k] - 3 * M(), 6 * M(), 6 * M()));
        markK(g, r, X.applyAsDouble(res.k));
    }

    private void axes(Graphics2D g, Rectangle2D r, String ylabel, double ymin, double ymax, int maxK,
                      java.util.function.IntToDoubleFunction X) {
        g.setColor(Color.BLACK);
        g.setStroke(new BasicStroke(P(1.2)));
        g.draw(r);
        g.setFont(new Font(Fonts.FAMILY, Font.PLAIN, 10));
        FontMetrics fm = g.getFontMetrics();
        double st = Trajectory3DFrame.niceStep((ymax - ymin) / 5);
        for (double v = ymin; v <= ymax + 1e-9; v += st) {
            double y = r.getMaxY() - (v - ymin) / (ymax - ymin) * r.getHeight();
            g.setColor(new Color(200, 200, 200));
            g.setStroke(new BasicStroke(0.5f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10, new float[]{2, 3}, 0));
            if (v > ymin && v < ymax) g.draw(new Line2D.Double(r.getMinX(), y, r.getMaxX(), y));
            g.setColor(Color.BLACK);
            String t = String.format(Locale.ROOT, "%.0f", v);
            g.drawString(t, (float) (r.getMinX() - fm.stringWidth(t) - 5), (float) (y + 4));
        }
        int kstep = maxK > 12 ? 2 : 1;
        for (int k = maxK; k >= 1; k--) {
            if ((maxK - k) % kstep != 0 && k != 1) continue;
            double x = X.applyAsDouble(k);
            String t = String.valueOf(k);
            g.setStroke(new BasicStroke(1f));
            g.draw(new Line2D.Double(x, r.getMaxY(), x, r.getMaxY() + 4));
            g.drawString(t, (float) (x - fm.stringWidth(t) / 2.0), (float) (r.getMaxY() + 15));
        }
        label(g, "Number of clusters", r.getCenterX() - fm.stringWidth("Number of clusters") / 2.0, r.getMaxY() + 28, false, true, null);
        label(g, ylabel, r.getMinX() - 42, r.getCenterY() + fm.stringWidth(ylabel) / 2.0, true, true, null);
    }

    private void markK(Graphics2D g, Rectangle2D r, double x) {
        g.setColor(new Color(220, 0, 0));
        g.setStroke(new BasicStroke(L(1.3), BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10, new float[]{5, 4}, 0));
        g.draw(new Line2D.Double(x, r.getMinY(), x, r.getMaxY()));
    }
}
