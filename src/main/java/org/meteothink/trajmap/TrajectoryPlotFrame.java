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
import java.awt.event.*;
import java.awt.geom.*;
import java.io.File;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.*;
import java.util.List;

/**
 * HYSPLIT-style standard trajectory plot: map with trajectories (one colour and symbol
 * per trajectory, markers at 6-hourly synoptic times, star at each source) and a
 * height panel below with the time axis in UTC.
 */
public class TrajectoryPlotFrame extends JFrame {

    private final TdumpParser.TdumpData data;
    private final boolean[] shown;
    private final ClusterPlotFrame.Plot plot;
    private JCheckBox labelsBox, markersBox;

    public TrajectoryPlotFrame(Window owner, TdumpParser.TdumpData data, int[] select) {
        super("Trajectory Plot (HYSPLIT style)");
        this.data = data;
        this.shown = new boolean[data.trajectories.size()];
        if (select != null) for (int i : select) { if (i >= 0 && i < shown.length) shown[i] = true; }
        else Arrays.fill(shown, true);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setSize(1120, 840);
        setLocationRelativeTo(owner);

        plot = new ClusterPlotFrame.Plot() { void draw(Graphics2D g, int w, int h) { drawPlot(g, w, h); } };
        add(plot, BorderLayout.CENTER);
        add(side(), BorderLayout.EAST);
    }

    private JPanel side() {
        JPanel p = new JPanel(new BorderLayout(4, 4));
        p.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        p.setPreferredSize(new Dimension(230, 0));
        DefaultListModel<Integer> m = new DefaultListModel<>();
        for (int i = 0; i < data.trajectories.size(); i++) m.addElement(i);
        JList<Integer> list = new JList<>(m);
        list.setCellRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> l, Object v, int idx, boolean s, boolean f) {
                super.getListCellRendererComponent(l, v, idx, false, false);
                int i = (Integer) v;
                setText((shown[i] ? "☑ " : "☐ ") + data.trajectories.get(i).label);
                setForeground(shown[i] ? ClusterPlotFrame.COLORS[rank(i) % ClusterPlotFrame.COLORS.length] : Color.GRAY);
                return this;
            }
        });
        list.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                int i = list.locationToIndex(e.getPoint());
                if (i >= 0) { shown[i] = !shown[i]; list.repaint(); plot.repaint(); }
            }
        });
        p.add(new JLabel("Trajectories (click to show/hide):"), BorderLayout.NORTH);
        p.add(new JScrollPane(list), BorderLayout.CENTER);

        JPanel south = new JPanel(new GridLayout(0, 1, 3, 3));
        JPanel an = new JPanel(new GridLayout(1, 2, 3, 3));
        JButton all = new JButton("All"), none = new JButton("None");
        all.addActionListener(e -> { Arrays.fill(shown, true); list.repaint(); plot.repaint(); });
        none.addActionListener(e -> { Arrays.fill(shown, false); list.repaint(); plot.repaint(); });
        an.add(all); an.add(none);
        south.add(an);
        labelsBox = new JCheckBox("Start-height labels", true);
        markersBox = new JCheckBox("6-hourly markers", true);
        labelsBox.addActionListener(e -> plot.repaint());
        markersBox.addActionListener(e -> plot.repaint());
        south.add(labelsBox);
        south.add(markersBox);
        JButton save = new JButton("Save PNG...");
        save.addActionListener(e -> save());
        south.add(save);
        p.add(south, BorderLayout.SOUTH);
        return p;
    }

    /** Colour index of trajectory i = its position among shown trajectories (HYSPLIT colours 1, 2, 3...). */
    private int rank(int i) {
        int r = 0;
        for (int k = 0; k < i; k++) if (shown[k]) r++;
        return r;
    }

    private void save() {
        JFileChooser fc = new JFileChooser();
        fc.setFileFilter(new FileNameExtensionFilter("PNG Image", "png"));
        fc.setSelectedFile(new File("trajectory_plot.png"));
        File f = Dialogs.save(fc, this, "png");
        if (f == null) return;
        try {
            ImageIO.write(plot.render(3.0), "png", f);
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Error: " + ex.getMessage());
        }
    }

    // ================================================================== drawing

    static double t(TdumpParser.TrajectoryPoint p) {
        return TdumpParser.epochHours(p.year, p.month, p.day, p.hour, p.minute);
    }

    static String fmtTime(double eh, String pattern) {
        LocalDateTime d = LocalDateTime.ofEpochSecond(Math.round(eh * 3600), 0, ZoneOffset.UTC);
        return d.format(java.time.format.DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH));
    }

    void drawPlot(Graphics2D g, int w, int h) {
        List<Integer> idx = new ArrayList<>();
        for (int i = 0; i < shown.length; i++) if (shown[i]) idx.add(i);
        if (idx.isEmpty()) {
            g.setColor(Color.GRAY);
            g.drawString("No trajectories selected.", 40, 40);
            return;
        }
        boolean backward = data.direction == null || !data.direction.toUpperCase(Locale.ROOT).startsWith("F");

        // start time(s), sources, heights
        TreeSet<Double> starts = new TreeSet<>();
        LinkedHashMap<String, double[]> sources = new LinkedHashMap<>();
        double a = 1e9, b = -1e9, c = 1e9, d = -1e9, hmax = 0;
        boolean timesKnown = true;
        for (int i : idx) {
            TdumpParser.Trajectory tr = data.trajectories.get(i);
            starts.add(TdumpParser.epochHours(tr.startYear, tr.startMonth, tr.startDay, tr.startHour, 0));
            sources.putIfAbsent(String.format(Locale.ROOT, "%.3f,%.3f", tr.startLat, tr.startLon), new double[]{tr.startLat, tr.startLon});
            for (TdumpParser.TrajectoryPoint p : tr.points) {
                a = Math.min(a, p.lon); b = Math.max(b, p.lon); c = Math.min(c, p.lat); d = Math.max(d, p.lat);
                hmax = Math.max(hmax, p.alt);
                if (Double.isNaN(t(p))) timesKnown = false;
            }
        }
        boolean oneStart = starts.size() == 1 && !starts.contains(Double.NaN);
        boolean absoluteTime = oneStart && timesKnown;

        // ---- header (HYSPLIT style, centred)
        g.setColor(Color.BLACK);
        g.setFont(new Font("SansSerif", Font.BOLD, 14));
        String l1 = (backward ? "Backward" : "Forward") + " trajectories " + (backward ? "ending" : "starting") + " at "
                + (oneStart ? fmtTime(starts.first(), "HHmm 'UTC' dd MMM yy")
                : starts.size() > 1 && !starts.contains(Double.NaN)
                ? "multiple times (" + fmtTime(starts.first(), "dd MMM yy") + " – " + fmtTime(starts.last(), "dd MMM yy") + ")"
                : "the receptor");
        centre(g, l1, w / 2, 22);
        g.setFont(new Font("SansSerif", Font.PLAIN, 12));
        String l2 = data.metModels.isEmpty() ? idx.size() + " trajectories"
                : String.join(", ", data.metModels) + " Meteorological Data   ·   " + idx.size() + " trajectories";
        centre(g, l2, w / 2, 40);

        int left = 70, right = 70, top = 56;
        int profH = Math.max(120, (int) (h * 0.22));
        Rectangle2D mapR = new Rectangle2D.Double(left, top, w - left - right, h - top - profH - 72);
        ClusterPlotFrame.MapBox m = new ClusterPlotFrame.MapBox(a, b, c, d, mapR);
        ClusterPlotFrame.drawBaseMap(g, m, true);

        // ---- source label on the left (vertical), as in HYSPLIT
        Graphics2D gr = (Graphics2D) g.create();
        gr.rotate(-Math.PI / 2);
        gr.setFont(new Font("SansSerif", Font.PLAIN, 12));
        double[] s0 = sources.values().iterator().next();
        String src = sources.size() == 1
                ? String.format(Locale.ROOT, "Source ★ at %.2f %s  %.2f %s", Math.abs(s0[0]), s0[0] >= 0 ? "N" : "S",
                Math.abs(s0[1]), s0[1] >= 0 ? "E" : "W")
                : "Source ★ at multiple locations";
        int sw = gr.getFontMetrics().stringWidth(src);
        gr.setColor(Color.BLACK);
        gr.drawString(src, (float) (-mapR.getCenterY() - sw / 2.0), 16f);
        gr.dispose();

        // ---- trajectories on the map
        Shape clip = g.getClip();
        g.clip(mapR);
        for (int r = 0; r < idx.size(); r++) {
            TdumpParser.Trajectory tr = data.trajectories.get(idx.get(r));
            Color col = ClusterPlotFrame.COLORS[r % ClusterPlotFrame.COLORS.length];
            Path2D.Double p = new Path2D.Double();
            for (int j = 0; j < tr.points.size(); j++) {
                TdumpParser.TrajectoryPoint q = tr.points.get(j);
                double x = m.x(q.lon), y = m.y(q.lat);
                if (j == 0 || Math.abs(q.lon - tr.points.get(j - 1).lon) > 180) p.moveTo(x, y); else p.lineTo(x, y);
            }
            g.setColor(col);
            g.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(p);
            if (markersBox.isSelected()) {
                for (int j = 1; j < tr.points.size(); j++) {
                    TdumpParser.TrajectoryPoint q = tr.points.get(j);
                    if (isMarker(q, j)) ClusterPlotFrame.symbol(g, r, m.x(q.lon), m.y(q.lat), 3.6);
                }
            }
        }
        for (double[] s : sources.values()) ClusterPlotFrame.sourceStar(g, m.x(s[1]), m.y(s[0]));
        g.setClip(clip);

        // ---- height panel
        Rectangle2D pr = new Rectangle2D.Double(left, mapR.getMaxY() + 22, mapR.getWidth(), profH);
        hmax = Trajectory3DFrame.niceCeil(Math.max(100, hmax));
        g.setColor(Color.BLACK);
        g.setStroke(new BasicStroke(1.2f));
        g.draw(pr);
        g.setFont(new Font("SansSerif", Font.PLAIN, 10));
        FontMetrics fm = g.getFontMetrics();
        double hs = Trajectory3DFrame.niceStep(hmax / 5);
        for (double v = 0; v <= hmax + 1e-6; v += hs) {
            double y = pr.getMaxY() - v / hmax * pr.getHeight();
            g.setColor(new Color(170, 170, 170));
            g.setStroke(new BasicStroke(0.5f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10, new float[]{2, 3}, 0));
            if (v > 0 && v < hmax) g.draw(new Line2D.Double(pr.getMinX(), y, pr.getMaxX(), y));
            g.setColor(Color.BLACK);
            String tl = String.format(Locale.ROOT, "%.0f", v);
            g.drawString(tl, (float) (pr.getMaxX() + 5), (float) (y + 4));          // right axis like HYSPLIT
        }
        Graphics2D g2 = (Graphics2D) g.create();
        g2.rotate(-Math.PI / 2);
        g2.setFont(new Font("SansSerif", Font.PLAIN, 11));
        g2.drawString("Meters AGL", (float) (-pr.getCenterY() - 28), (float) (pr.getMinX() - 52));
        g2.dispose();

        // time range for x axis
        double t0, t1;
        if (absoluteTime) {
            t0 = Double.MAX_VALUE; t1 = -Double.MAX_VALUE;
            for (int i : idx) for (TdumpParser.TrajectoryPoint p : data.trajectories.get(i).points) {
                t0 = Math.min(t0, t(p)); t1 = Math.max(t1, t(p));
            }
        } else {
            double amax = 0;
            for (int i : idx) for (TdumpParser.TrajectoryPoint p : data.trajectories.get(i).points) amax = Math.max(amax, Math.abs(p.age));
            t0 = backward ? -amax : 0; t1 = backward ? 0 : amax;
        }
        if (t1 <= t0) t1 = t0 + 1;
        final double T0 = t0, T1 = t1;
        // HYSPLIT: backward trajectories have the arrival time on the left, time running back to the right
        java.util.function.DoubleUnaryOperator X = backward
                ? tt -> pr.getMaxX() - (tt - T0) / (T1 - T0) * pr.getWidth()
                : tt -> pr.getMinX() + (tt - T0) / (T1 - T0) * pr.getWidth();

        // ticks
        g.setColor(Color.BLACK);
        g.setStroke(new BasicStroke(1f));
        if (absoluteTime) {
            double span = t1 - t0;
            int step = span > 24 * 8 ? 24 : span > 24 * 3 ? 12 : 6;
            for (double tt = Math.ceil(t0 / step) * step; tt <= t1 + 1e-6; tt += step) {
                double x = X.applyAsDouble(tt);
                g.draw(new Line2D.Double(x, pr.getMaxY(), x, pr.getMaxY() + 4));
                String hh = fmtTime(tt, "HH");
                g.drawString(hh, (float) (x - fm.stringWidth(hh) / 2.0), (float) (pr.getMaxY() + 14));
                if (hh.equals("00")) {
                    String dd = fmtTime(tt, "MM/dd");
                    g.drawString(dd, (float) (x - fm.stringWidth(dd) / 2.0), (float) (pr.getMaxY() + 26));
                }
            }
            g.drawString("Time (UTC)", (float) (pr.getMaxX() - fm.stringWidth("Time (UTC)")), (float) (pr.getMaxY() + 38));
        } else {
            double span = t1 - t0;
            int step = span > 96 ? 24 : span > 48 ? 12 : 6;
            for (double tt = Math.ceil(t0 / step) * step; tt <= t1 + 1e-6; tt += step) {
                double x = X.applyAsDouble(tt);
                g.draw(new Line2D.Double(x, pr.getMaxY(), x, pr.getMaxY() + 4));
                String tl = String.format(Locale.ROOT, "%.0f", tt);
                g.drawString(tl, (float) (x - fm.stringWidth(tl) / 2.0), (float) (pr.getMaxY() + 14));
            }
            g.drawString(backward ? "Hours before arrival" : "Hours after start", (float) (pr.getCenterX() - 45), (float) (pr.getMaxY() + 27));
        }

        // height lines
        Shape c2 = g.getClip();
        g.clip(new Rectangle2D.Double(pr.getX() - 6, pr.getY() - 6, pr.getWidth() + 12, pr.getHeight() + 12));
        TreeMap<Long, Integer> labelled = new TreeMap<>();
        for (int r = 0; r < idx.size(); r++) {
            TdumpParser.Trajectory tr = data.trajectories.get(idx.get(r));
            Color col = ClusterPlotFrame.COLORS[r % ClusterPlotFrame.COLORS.length];
            Path2D.Double p = new Path2D.Double();
            for (int j = 0; j < tr.points.size(); j++) {
                TdumpParser.TrajectoryPoint q = tr.points.get(j);
                double tt = absoluteTime ? t(q) : q.age;
                double x = X.applyAsDouble(tt), y = pr.getMaxY() - q.alt / hmax * pr.getHeight();
                if (j == 0) p.moveTo(x, y); else p.lineTo(x, y);
            }
            g.setColor(col);
            g.setStroke(new BasicStroke(1.6f));
            g.draw(p);
            if (markersBox.isSelected()) {
                for (int j = 1; j < tr.points.size(); j++) {
                    TdumpParser.TrajectoryPoint q = tr.points.get(j);
                    if (!isMarker(q, j)) continue;
                    double tt = absoluteTime ? t(q) : q.age;
                    ClusterPlotFrame.symbol(g, r, X.applyAsDouble(tt), pr.getMaxY() - q.alt / hmax * pr.getHeight(), 3);
                }
            }
            labelled.merge(Math.round(tr.startAlt), r, (o, n) -> o);
        }
        g.setClip(c2);
        // start-height labels with a star at the arrival/start end (left edge in HYSPLIT for backward)
        if (labelsBox.isSelected() && labelled.size() <= 12) {
            g.setFont(new Font("SansSerif", Font.BOLD, 10));
            for (Map.Entry<Long, Integer> e : labelled.entrySet()) {
                double y = pr.getMaxY() - e.getKey() / hmax * pr.getHeight();
                double xs = pr.getMinX();   // arrival (backward) or start (forward) is on the left
                g.setColor(Color.BLACK);
                g.fill(ClusterPlotFrame.star(xs, y, 5));
                String tl = String.valueOf(e.getKey());
                g.drawString(tl, (float) (pr.getMinX() - fm.stringWidth(tl) - 9), (float) (y + 4));
            }
        }
    }

    /** Marker at 6-hourly synoptic times (00, 06, 12, 18 UTC); every 6th point if times are unknown. */
    private static boolean isMarker(TdumpParser.TrajectoryPoint q, int j) {
        if (q.year > 0 && q.month > 0) return q.hour % 6 == 0 && q.minute == 0;
        return j % 6 == 0;
    }

    private static void centre(Graphics2D g, String s, int cx, int y) {
        g.drawString(s, cx - g.getFontMetrics().stringWidth(s) / 2f, y);
    }
}
