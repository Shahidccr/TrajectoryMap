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
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.*;
import java.util.List;

/**
 * 3D view of trajectories with their elevation (height above ground).
 * Pure Java2D: perspective projection, painter's-algorithm depth sorting,
 * base map on the floor, height axis and walls. Drag to rotate, wheel to zoom,
 * right-drag (or Shift-drag) to pan.
 */
public class Trajectory3DFrame extends JFrame {

    private final TdumpParser.TdumpData data;
    private final MapPanel map;
    private final double[] receptor;
    private final View3D view;
    private final boolean[] selected;

    private JComboBox<String> colorBox;
    private JSlider exagSlider;
    private JCheckBox dropBox, shadowBox, markerBox, baseBox, wallBox;
    private JCheckBox membersBox, meansBox, labelBox;     // cluster mode
    private JLabel exagLabel;
    /** Cluster mode: trajectories coloured by cluster, thick cluster-mean paths, clusters switched on/off. */
    private final TrajectoryCluster.Result cl;
    private final boolean[] showCluster;
    private final MapStyle style;

    public Trajectory3DFrame(Window owner, TdumpParser.TdumpData data, MapPanel map, double[] receptor) {
        this(owner, data, map, receptor, null);
    }

    public Trajectory3DFrame(Window owner, TdumpParser.TdumpData data, MapPanel map, double[] receptor, TrajectoryCluster.Result cl) {
        super(cl != null ? "3D Cluster View" : "3D Trajectory View");
        this.data = data;
        this.map = map;
        this.receptor = receptor;
        this.cl = cl;
        this.style = map != null ? map.getStyle() : new MapStyle();
        this.showCluster = new boolean[cl != null ? cl.k : 0];
        Arrays.fill(showCluster, true);
        this.selected = new boolean[data.trajectories.size()];
        Arrays.fill(selected, true);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setSize(1150, 760);
        setLocationRelativeTo(owner);

        view = new View3D();
        add(view, BorderLayout.CENTER);
        add(controls(), BorderLayout.EAST);
    }

    /** Show only the given trajectory indices (e.g. a selected event). */
    public void selectOnly(int[] idx) {
        Arrays.fill(selected, false);
        for (int i : idx) if (i >= 0 && i < selected.length) selected[i] = true;
        view.rebuildExtent();
        view.repaint();
    }

    // =================================================================== controls

    private JPanel controls() {
        JPanel p = new JPanel(new GridBagLayout());
        p.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        p.setPreferredSize(new Dimension(260, 0));
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0; c.fill = GridBagConstraints.HORIZONTAL; c.weightx = 1; c.insets = new Insets(2, 0, 2, 0);
        int y = 0;

        colorBox = new JComboBox<>(new String[]{cl != null ? "Cluster" : "Trajectory (same as map)", "Height (m AGL)", "Pressure (hPa)"});
        colorBox.addActionListener(e -> view.repaint());
        c.gridy = y++; p.add(new JLabel("Colour by:"), c);
        c.gridy = y++; p.add(colorBox, c);

        exagLabel = new JLabel();
        exagSlider = new JSlider(10, 300, 100);
        exagSlider.addChangeListener(e -> { updateExagLabel(); view.repaint(); });
        updateExagLabel();
        c.gridy = y++; p.add(exagLabel, c);
        c.gridy = y++; p.add(exagSlider, c);

        dropBox = new JCheckBox("Drop lines to ground", true);
        shadowBox = new JCheckBox("Ground shadows", true);
        markerBox = new JCheckBox("Point markers", true);
        baseBox = new JCheckBox("Base map", true);
        wallBox = new JCheckBox("Walls and height grid", true);
        if (cl != null) {
            membersBox = new JCheckBox("Member trajectories (thin)", true);
            meansBox = new JCheckBox("Cluster mean paths (thick)", true);
            labelBox = new JCheckBox("Cluster labels  1 (64%)", true);
            markerBox.setText("HYSPLIT markers on means");
            dropBox.setText("Drop lines from means");
            shadowBox.setText("Ground shadows of means");
            for (JCheckBox b : new JCheckBox[]{membersBox, meansBox, labelBox}) {
                b.addActionListener(e -> { view.rebuildExtent(); view.repaint(); });
                c.gridy = y++; p.add(b, c);
            }
        }
        for (JCheckBox b : new JCheckBox[]{dropBox, shadowBox, markerBox, baseBox, wallBox}) {
            b.addActionListener(e -> view.repaint());
            c.gridy = y++; p.add(b, c);
        }

        JPanel views = new JPanel(new GridLayout(2, 2, 4, 4));
        JButton reset = new JButton("Reset"), top = new JButton("Top"), south = new JButton("From south"),
                west = new JButton("From west");
        reset.addActionListener(e -> view.setAngles(-25, 28));
        top.addActionListener(e -> view.setAngles(0, 90));
        south.addActionListener(e -> view.setAngles(0, 6));
        west.addActionListener(e -> view.setAngles(-90, 6));
        views.add(reset); views.add(top); views.add(south); views.add(west);
        c.gridy = y++; p.add(new JLabel("View:"), c);
        c.gridy = y++; p.add(views, c);

        // trajectory (or cluster) list with check boxes
        int nItems = cl != null ? cl.k : data.trajectories.size();
        DefaultListModel<Integer> model = new DefaultListModel<>();
        for (int i = 0; i < nItems; i++) model.addElement(i);
        JList<Integer> list = new JList<>(model);
        list.setCellRenderer(cl != null ? new ClusterRenderer() : new TrajRenderer());
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                int i = list.locationToIndex(e.getPoint());
                if (i < 0) return;
                if (cl != null) setCluster(i, !showCluster[i]); else selected[i] = !selected[i];
                list.repaint(); view.rebuildExtent(); view.repaint();
            }
        });
        JScrollPane sp = new JScrollPane(list);
        sp.setPreferredSize(new Dimension(240, cl != null ? 130 : 220));
        c.gridy = y++; p.add(new JLabel(cl != null ? "Clusters (click to show/hide):" : "Trajectories (click to show/hide):"), c);
        c.gridy = y++; c.weighty = 1; c.fill = GridBagConstraints.BOTH; p.add(sp, c);
        c.weighty = 0; c.fill = GridBagConstraints.HORIZONTAL;
        JPanel allNone = new JPanel(new GridLayout(1, 2, 4, 4));
        JButton all = new JButton("All"), none = new JButton("None");
        all.addActionListener(e -> {
            Arrays.fill(selected, true); Arrays.fill(showCluster, true);
            list.repaint(); view.rebuildExtent(); view.repaint();
        });
        none.addActionListener(e -> {
            Arrays.fill(selected, false); Arrays.fill(showCluster, false);
            list.repaint(); view.repaint();
        });
        allNone.add(all); allNone.add(none);
        c.gridy = y++; p.add(allNone, c);

        JButton save = new JButton("Save PNG...");
        save.addActionListener(e -> savePng());
        c.gridy = y++; c.insets = new Insets(8, 0, 2, 0); p.add(save, c);
        JLabel help = new JLabel("<html><small>Drag: rotate &nbsp;·&nbsp; Wheel: zoom<br>Right-drag or Shift-drag: move<br>Double-click: reset view</small></html>");
        c.gridy = y; p.add(help, c);
        return p;
    }

    private void updateExagLabel() {
        exagLabel.setText(String.format(Locale.ROOT, "Vertical exaggeration: %.1f×", exagSlider.getValue() / 100.0));
    }

    private class TrajRenderer extends DefaultListCellRenderer {
        @Override
        public Component getListCellRendererComponent(JList<?> l, Object v, int idx, boolean s, boolean f) {
            super.getListCellRendererComponent(l, v, idx, false, false);
            int i = (Integer) v;
            TdumpParser.Trajectory t = data.trajectories.get(i);
            Color col = trajColor(i);
            setText((selected[i] ? "☑ " : "☐ ") + t.label);
            setIcon(new Icon() {
                public void paintIcon(Component cmp, Graphics g, int x, int y) {
                    g.setColor(col); g.fillRect(x, y + 5, 16, 3);
                }
                public int getIconWidth() { return 18; }
                public int getIconHeight() { return 12; }
            });
            setForeground(selected[i] ? Color.BLACK : Color.GRAY);
            return this;
        }
    }

    /** Show or hide cluster k and its member trajectories. */
    private void setCluster(int k, boolean on) {
        showCluster[k] = on;
        for (int i = 0; i < cl.assign.length && i < selected.length; i++) if (cl.assign[i] == k) selected[i] = on;
    }

    private Color trajColor(int i) {
        if (cl == null) return map.getTrajectoryColor(i);
        int k = i < cl.assign.length ? cl.assign[i] : -1;
        return k < 0 ? Color.GRAY : ClusterPlotFrame.COLORS[k % ClusterPlotFrame.COLORS.length];
    }

    private static Color clusterColor(int k) { return ClusterPlotFrame.COLORS[k % ClusterPlotFrame.COLORS.length]; }

    private int clusterTotal() { int t = 0; for (int c : cl.count) t += c; return Math.max(1, t); }

    private boolean on(JCheckBox b) { return b == null || b.isSelected(); }

    private class ClusterRenderer extends DefaultListCellRenderer {
        @Override
        public Component getListCellRendererComponent(JList<?> l, Object v, int idx, boolean s, boolean f) {
            super.getListCellRendererComponent(l, v, idx, false, false);
            int k = (Integer) v;
            Color col = clusterColor(k);
            setText(String.format(Locale.ROOT, "%s Cluster %d (%.0f%%) - %d traj.", showCluster[k] ? "☑" : "☐", k + 1,
                    100.0 * cl.count[k] / clusterTotal(), cl.count[k]));
            setIcon(new Icon() {
                public void paintIcon(Component cmp, Graphics g, int x, int y) {
                    Graphics2D g2 = (Graphics2D) g;
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g2.setColor(col); g2.setStroke(new BasicStroke(2.2f));
                    g2.drawLine(x, y + 7, x + 20, y + 7);
                    ClusterPlotFrame.symbol(g2, k, x + 10, y + 7, 3.5);
                }
                public int getIconWidth() { return 22; }
                public int getIconHeight() { return 14; }
            });
            setForeground(showCluster[k] ? Color.BLACK : Color.GRAY);
            return this;
        }
    }

    private void savePng() {
        JFileChooser fc = new JFileChooser();
        fc.setFileFilter(new FileNameExtensionFilter("PNG Image", "png"));
        fc.setSelectedFile(new File(cl != null ? "cluster_3d.png" : "trajectory_3d.png"));
        File f = Dialogs.save(fc, view, "png");
        if (f == null) return;
        try {
            ImageIO.write(view.render(3.0), "png", f);
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(view, "Error: " + ex.getMessage(), "Save", JOptionPane.ERROR_MESSAGE);
        }
    }

    // =================================================================== 3D view

    private class View3D extends JPanel {
        double az = -25, el = 28;            // degrees
        double zoom = 1.0, panX = 0, panY = 0;
        double minLon, maxLon, minLat, maxLat, cLon, cLat, R, zTop;
        Point drag;
        int W, H;

        View3D() {
            setBackground(Color.WHITE);
            rebuildExtent();
            MouseAdapter m = new MouseAdapter() {
                @Override public void mousePressed(MouseEvent e) { drag = e.getPoint(); }
                @Override public void mouseDragged(MouseEvent e) {
                    if (drag == null) return;
                    int dx = e.getX() - drag.x, dy = e.getY() - drag.y;
                    if (SwingUtilities.isRightMouseButton(e) || e.isShiftDown()) { panX += dx; panY += dy; }
                    else { az += dx * 0.4; el = Math.max(2, Math.min(90, el + dy * 0.3)); }
                    drag = e.getPoint();
                    repaint();
                }
                @Override public void mouseWheelMoved(MouseWheelEvent e) {
                    zoom *= Math.pow(1.12, -e.getPreciseWheelRotation());
                    zoom = Math.max(0.3, Math.min(8, zoom));
                    repaint();
                }
                @Override public void mouseClicked(MouseEvent e) {
                    if (e.getClickCount() == 2) setAngles(-25, 28);
                }
            };
            addMouseListener(m);
            addMouseMotionListener(m);
            addMouseWheelListener(m);
        }

        void setAngles(double a, double e) { az = a; el = e; zoom = 1; panX = panY = 0; repaint(); }

        void rebuildExtent() {
            double a = 1e9, b = -1e9, c = 1e9, d = -1e9, hmax = 0;
            if (cl != null && on(meansBox))
                for (int k = 0; k < cl.k; k++) {
                    if (!showCluster[k]) continue;
                    for (int j = 0; j < cl.nPoints; j++) {
                        a = Math.min(a, cl.meanLon[k][j]); b = Math.max(b, cl.meanLon[k][j]);
                        c = Math.min(c, cl.meanLat[k][j]); d = Math.max(d, cl.meanLat[k][j]);
                        hmax = Math.max(hmax, cl.meanAlt[k][j]);
                    }
                }
            for (int i = 0; i < data.trajectories.size(); i++) {
                if (!selected[i] || (cl != null && !on(membersBox))) continue;
                for (TdumpParser.TrajectoryPoint p : data.trajectories.get(i).points) {
                    a = Math.min(a, p.lon); b = Math.max(b, p.lon);
                    c = Math.min(c, p.lat); d = Math.max(d, p.lat);
                    hmax = Math.max(hmax, p.alt);
                }
            }
            if (a > b) { a = 80; b = 100; c = 15; d = 30; }
            double step = niceStep(Math.max(b - a, d - c) / 6);
            minLon = Math.floor((a - 0.5) / step) * step; maxLon = Math.ceil((b + 0.5) / step) * step;
            minLat = Math.floor((c - 0.5) / step) * step; maxLat = Math.ceil((d + 0.5) / step) * step;
            cLon = (minLon + maxLon) / 2; cLat = (minLat + maxLat) / 2;
            R = Math.max(maxLon - minLon, maxLat - minLat) / 2;
            zTop = niceCeil(hmax <= 0 ? 1000 : hmax);
        }

        double exag() { return exagSlider == null ? 1 : exagSlider.getValue() / 100.0; }

        /** world (lon, lat, height m) -> {screenX, screenY, depth} */
        double[] proj(double lon, double lat, double hgt) {
            double x = (lon - cLon) / R, y = (lat - cLat) / R, z = hgt / zTop * 0.55 * exag();
            double ca = Math.cos(Math.toRadians(az)), sa = Math.sin(Math.toRadians(az));
            double x1 = x * ca - y * sa, y1 = x * sa + y * ca;
            double ce = Math.cos(Math.toRadians(el)), se = Math.sin(Math.toRadians(el));
            double up = z * ce + y1 * se;
            double depth = y1 * ce - z * se;
            double f = 4.5 / (4.5 + depth);
            return new double[]{fitOX + fitS * x1 * f, fitOY - fitS * up * f, depth};
        }

        double fitS = 100, fitOX = 0, fitOY = 0;

        /** Scale and centre so the whole 3D box (floor to top of height axis) fits the window. */
        void fit(int w, int h) {
            fitS = 1; fitOX = 0; fitOY = 0;
            double x0 = 1e9, x1 = -1e9, y0 = 1e9, y1 = -1e9;
            double[] lons = {minLon, maxLon}, lats = {minLat, maxLat}, zs = {0, zTop};
            for (double lo : lons) for (double la : lats) for (double z : zs) {
                double[] p = proj(lo, la, z);
                x0 = Math.min(x0, p[0]); x1 = Math.max(x1, p[0]);
                y0 = Math.min(y0, p[1]); y1 = Math.max(y1, p[1]);
            }
            double mx = 150, my = 80;   // room for axis labels and colour bar
            double s = zoom * Math.min((w - mx) / Math.max(1e-9, x1 - x0), (h - my) / Math.max(1e-9, y1 - y0));
            fitS = s;
            fitOX = w / 2.0 + panX - s * (x0 + x1) / 2 + 10;
            fitOY = h / 2.0 + panY - s * (y0 + y1) / 2 - 5;
        }

        @Override protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            draw((Graphics2D) g, getWidth(), getHeight());
        }

        BufferedImage render(double scale) {
            int w = getWidth(), h = getHeight();
            BufferedImage img = new BufferedImage((int) (w * scale), (int) (h * scale), BufferedImage.TYPE_INT_RGB);
            Graphics2D g = img.createGraphics();
            g.setColor(Color.WHITE); g.fillRect(0, 0, img.getWidth(), img.getHeight());
            g.scale(scale, scale);
            draw(g, w, h);
            g.dispose();
            return img;
        }

        void draw(Graphics2D g, int w, int h) {
            W = w; H = h;
            fit(w, h);
            g = (Graphics2D) g.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);

            double step = niceStep(Math.max(maxLon - minLon, maxLat - minLat) / 6);
            double hStep = niceStep(zTop / 5);
            double[][] corners = {{minLon, minLat}, {maxLon, minLat}, {maxLon, maxLat}, {minLon, maxLat}};

            // ---- back walls (edges whose midpoint is farther than the centre)
            double cDepth = proj(cLon, cLat, 0)[2];
            boolean steep = el > 80;   // looking almost straight down: walls/height axis add nothing
            if (wallBox.isSelected() && !steep) {
                for (int k = 0; k < 4; k++) {
                    double[] a = corners[k], b = corners[(k + 1) % 4];
                    double md = proj((a[0] + b[0]) / 2, (a[1] + b[1]) / 2, 0)[2];
                    if (md <= cDepth) continue;
                    Path2D wall = new Path2D.Double();
                    moveTo(wall, a[0], a[1], 0); lineTo(wall, b[0], b[1], 0);
                    lineTo(wall, b[0], b[1], zTop); lineTo(wall, a[0], a[1], zTop); wall.closePath();
                    g.setColor(new Color(246, 247, 250)); g.fill(wall);
                    g.setColor(new Color(215, 218, 225)); g.setStroke(new BasicStroke(0.7f));
                    for (double z = hStep; z <= zTop + 1e-6; z += hStep) line(g, a[0], a[1], z, b[0], b[1], z);
                    boolean alongLon = a[1] == b[1];
                    double from = alongLon ? Math.min(a[0], b[0]) : Math.min(a[1], b[1]);
                    double to = alongLon ? Math.max(a[0], b[0]) : Math.max(a[1], b[1]);
                    for (double v = Math.ceil(from / step) * step; v <= to + 1e-6; v += step) {
                        if (alongLon) line(g, v, a[1], 0, v, a[1], zTop); else line(g, a[0], v, 0, a[0], v, zTop);
                    }
                    g.setColor(new Color(170, 175, 185)); g.setStroke(new BasicStroke(0.9f));
                    g.draw(wall);
                }
            }

            // ---- floor
            Path2D floor = new Path2D.Double();
            moveTo(floor, minLon, minLat, 0); lineTo(floor, maxLon, minLat, 0);
            lineTo(floor, maxLon, maxLat, 0); lineTo(floor, minLon, maxLat, 0); floor.closePath();
            g.setColor(style.background); g.fill(floor);
            g.setColor(new Color(205, 210, 220)); g.setStroke(new BasicStroke(0.6f));
            for (double v = Math.ceil(minLon / step) * step; v <= maxLon + 1e-6; v += step) line(g, v, minLat, 0, v, maxLat, 0);
            for (double v = Math.ceil(minLat / step) * step; v <= maxLat + 1e-6; v += step) line(g, minLon, v, 0, maxLon, v, 0);
            if (baseBox.isSelected()) {
                g.setColor(style.border); g.setStroke(new BasicStroke(0.7f));
                for (CoastlineData.Segment s : CoastlineData.around(CoastlineData.getBoundaries(), minLon, maxLon)) drawClipped(g, s);
                g.setColor(style.coastline); g.setStroke(new BasicStroke(1.0f));
                for (CoastlineData.Segment s : CoastlineData.around(CoastlineData.getCoastlines(), minLon, maxLon)) drawClipped(g, s);
            }
            g.setColor(new Color(120, 125, 135)); g.setStroke(new BasicStroke(1f));
            g.draw(floor);

            // ---- ground shadows
            int mode = colorBox.getSelectedIndex();
            double[] pr = pressureRange();
            if (mode == 2 && pr == null) mode = 1;
            if (shadowBox.isSelected() && cl != null && on(meansBox)) {
                g.setColor(new Color(60, 60, 60, 70)); g.setStroke(new BasicStroke(2.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                for (int k = 0; k < cl.k; k++) {
                    if (!showCluster[k]) continue;
                    Path2D sh = new Path2D.Double(); boolean st = false;
                    for (int j = 0; j < cl.nPoints; j++) {
                        double lo = cl.meanLon[k][j], la = cl.meanLat[k][j];
                        if (!inside(lo, la)) { st = false; continue; }
                        if (!st) { moveTo(sh, lo, la, 0); st = true; } else lineTo(sh, lo, la, 0);
                    }
                    g.draw(sh);
                }
            }
            if (shadowBox.isSelected() && cl == null) {
                g.setColor(new Color(60, 60, 60, 55)); g.setStroke(new BasicStroke(1.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                for (int i = 0; i < data.trajectories.size(); i++) {
                    if (!selected[i]) continue;
                    Path2D sh = new Path2D.Double(); boolean st = false;
                    for (TdumpParser.TrajectoryPoint p : data.trajectories.get(i).points) {
                        if (!inside(p.lon, p.lat)) { st = false; continue; }
                        if (!st) { moveTo(sh, p.lon, p.lat, 0); st = true; } else lineTo(sh, p.lon, p.lat, 0);
                    }
                    g.draw(sh);
                }
            }

            // ---- trajectories, drop lines and markers, sorted far -> near
            List<Prim> prims = new ArrayList<>();
            for (int i = 0; i < data.trajectories.size(); i++) {
                if (!selected[i]) continue;
                List<TdumpParser.TrajectoryPoint> pts = data.trajectories.get(i).points;
                Color base = trajColor(i);
                if (cl != null) {
                    // cluster members: thin, semi-transparent, no markers or drop lines
                    if (!on(membersBox)) continue;
                    for (int k = 0; k + 1 < pts.size(); k++) {
                        TdumpParser.TrajectoryPoint p = pts.get(k), q = pts.get(k + 1);
                        double[] a = proj(p.lon, p.lat, p.alt), b = proj(q.lon, q.lat, q.alt);
                        Color col = colorFor(mode, base, (p.alt + q.alt) / 2, (pres(p) + pres(q)) / 2, pr);
                        prims.add(new Prim(5, a, b, (a[2] + b[2]) / 2, new Color(col.getRed(), col.getGreen(), col.getBlue(), 95)));
                    }
                    continue;
                }
                int mstep = Math.max(1, pts.size() / 12);
                for (int k = 0; k < pts.size(); k++) {
                    TdumpParser.TrajectoryPoint p = pts.get(k);
                    double[] a = proj(p.lon, p.lat, p.alt);
                    if (k + 1 < pts.size()) {
                        TdumpParser.TrajectoryPoint q = pts.get(k + 1);
                        double[] b = proj(q.lon, q.lat, q.alt);
                        Color col = colorFor(mode, base, (p.alt + q.alt) / 2, (pres(p) + pres(q)) / 2, pr);
                        prims.add(new Prim(0, a, b, (a[2] + b[2]) / 2, col));
                    }
                    if (k % mstep == 0) {
                        Color col = colorFor(mode, base, p.alt, pres(p), pr);
                        if (dropBox.isSelected() && p.alt > 0) {
                            double[] gnd = proj(p.lon, p.lat, 0);
                            prims.add(new Prim(1, a, gnd, (a[2] + gnd[2]) / 2 + 1e-4,
                                    new Color(col.getRed(), col.getGreen(), col.getBlue(), 90)));
                        }
                        if (markerBox.isSelected()) prims.add(new Prim(2, a, null, a[2] - 1e-4, col));
                    }
                }
            }
            if (cl != null && on(meansBox)) {
                for (int k = 0; k < cl.k; k++) {
                    if (!showCluster[k]) continue;
                    Color base = clusterColor(k);
                    for (int j = 0; j < cl.nPoints; j++) {
                        double lo = cl.meanLon[k][j], la = cl.meanLat[k][j], al = cl.meanAlt[k][j];
                        double[] a = proj(lo, la, al);
                        Color col = colorFor(mode, base, al, Double.NaN, pr);
                        if (j + 1 < cl.nPoints) {
                            double[] b = proj(cl.meanLon[k][j + 1], cl.meanLat[k][j + 1], cl.meanAlt[k][j + 1]);
                            Color c2 = colorFor(mode, base, (al + cl.meanAlt[k][j + 1]) / 2, Double.NaN, pr);
                            prims.add(new Prim(3, a, b, (a[2] + b[2]) / 2 - 2e-4, c2));
                        }
                        if (j > 0 && j % 6 == 0) {
                            if (dropBox.isSelected() && al > 0) {
                                double[] gnd = proj(lo, la, 0);
                                prims.add(new Prim(1, a, gnd, (a[2] + gnd[2]) / 2 + 1e-4,
                                        new Color(col.getRed(), col.getGreen(), col.getBlue(), 110)));
                            }
                            if (markerBox.isSelected()) prims.add(new Prim(4, a, null, a[2] - 3e-4, col, k));
                        }
                    }
                }
            }
            prims.sort((u, v) -> Double.compare(v.depth, u.depth));
            Stroke line = new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
            Stroke drop = new BasicStroke(0.8f);
            Stroke thick = new BasicStroke(3.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
            Stroke thin = new BasicStroke(0.9f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
            for (Prim p : prims) {
                g.setColor(p.color);
                if (p.kind == 0) { g.setStroke(line); g.draw(new Line2D.Double(p.a[0], p.a[1], p.b[0], p.b[1])); }
                else if (p.kind == 1) { g.setStroke(drop); g.draw(new Line2D.Double(p.a[0], p.a[1], p.b[0], p.b[1])); }
                else if (p.kind == 3) { g.setStroke(thick); g.draw(new Line2D.Double(p.a[0], p.a[1], p.b[0], p.b[1])); }
                else if (p.kind == 5) { g.setStroke(thin); g.draw(new Line2D.Double(p.a[0], p.a[1], p.b[0], p.b[1])); }
                else if (p.kind == 4) {
                    ClusterPlotFrame.symbol(g, p.sym, p.a[0], p.a[1], 4.6);
                }
                else {
                    double r = 2.8;
                    g.fill(new Ellipse2D.Double(p.a[0] - r, p.a[1] - r, 2 * r, 2 * r));
                    g.setColor(Color.WHITE); g.setStroke(new BasicStroke(0.6f));
                    g.draw(new Ellipse2D.Double(p.a[0] - r, p.a[1] - r, 2 * r, 2 * r));
                }
            }

            // ---- receptor: vertical pole and marker
            if (receptor != null && inside(receptor[1], receptor[0])) {
                double topH = 0;
                for (int i = 0; i < data.trajectories.size(); i++)
                    if (selected[i]) topH = Math.max(topH, data.trajectories.get(i).startAlt);
                if (cl != null) for (int k = 0; k < cl.k; k++) if (showCluster[k]) topH = Math.max(topH, cl.meanAlt[k][0]);
                g.setColor(Color.BLACK); g.setStroke(new BasicStroke(1.4f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10, new float[]{4, 3}, 0));
                line(g, receptor[1], receptor[0], 0, receptor[1], receptor[0], topH);
                double[] s = proj(receptor[1], receptor[0], 0);
                Path2D dia = new Path2D.Double();
                dia.moveTo(s[0], s[1] - 6); dia.lineTo(s[0] + 6, s[1]); dia.lineTo(s[0], s[1] + 6); dia.lineTo(s[0] - 6, s[1]); dia.closePath();
                g.setStroke(new BasicStroke(1.2f));
                g.setColor(new Color(20, 20, 20)); g.fill(dia);
                g.setColor(Color.WHITE); g.draw(dia);
            }

            // ---- cluster labels at the far end of each mean path
            if (cl != null && on(meansBox) && on(labelBox)) {
                g.setFont(new Font("SansSerif", Font.BOLD, 13));
                FontMetrics lfm = g.getFontMetrics();
                for (int k = 0; k < cl.k; k++) {
                    if (!showCluster[k]) continue;
                    int j = cl.nPoints - 1;
                    double[] s = proj(cl.meanLon[k][j], cl.meanLat[k][j], cl.meanAlt[k][j]);
                    String t = String.format(Locale.ROOT, "%d (%.0f%%)", k + 1, 100.0 * cl.count[k] / clusterTotal());
                    double tx = s[0] - lfm.stringWidth(t) / 2.0, ty = s[1] - 9;
                    g.setColor(new Color(255, 255, 255, 215));
                    g.fill(new RoundRectangle2D.Double(tx - 3, ty - lfm.getAscent(), lfm.stringWidth(t) + 6, lfm.getAscent() + 4, 5, 5));
                    g.setColor(clusterColor(k));
                    g.drawString(t, (float) tx, (float) ty);
                }
            }

            // ---- axes labels
            g.setFont(new Font("SansSerif", Font.PLAIN, 11));
            FontMetrics fm = g.getFontMetrics();
            g.setColor(new Color(60, 60, 60));
            // front edge along longitude (constant lat) and along latitude (constant lon)
            double latFront = proj(cLon, minLat, 0)[2] < proj(cLon, maxLat, 0)[2] ? minLat : maxLat;
            double lonFront = proj(minLon, cLat, 0)[2] < proj(maxLon, cLat, 0)[2] ? minLon : maxLon;
            double off = (maxLat - minLat) * 0.06;
            for (double v = Math.ceil(minLon / step) * step; v <= maxLon + 1e-6; v += step) {
                double[] s = proj(v, latFront + (latFront == minLat ? -off : off), 0);
                String t = lonLabel(v);
                g.drawString(t, (float) (s[0] - fm.stringWidth(t) / 2.0), (float) (s[1] + fm.getAscent() / 2.0));
            }
            for (double v = Math.ceil(minLat / step) * step; v <= maxLat + 1e-6; v += step) {
                double[] s = proj(lonFront + (lonFront == minLon ? -off : off), v, 0);
                String t = latLabel(v);
                g.drawString(t, (float) (s[0] - fm.stringWidth(t) / 2.0), (float) (s[1] + fm.getAscent() / 2.0));
            }
            // height axis at the left-most floor corner
            double[] best = null; double bx = 1e9;
            for (double[] cn : corners) { double[] s = proj(cn[0], cn[1], 0); if (s[0] < bx) { bx = s[0]; best = cn; } }
            if (best != null && !steep) {
                g.setColor(new Color(90, 90, 90)); g.setStroke(new BasicStroke(1f));
                line(g, best[0], best[1], 0, best[0], best[1], zTop);
                for (double z = 0; z <= zTop + 1e-6; z += hStep) {
                    double[] s = proj(best[0], best[1], z);
                    g.draw(new Line2D.Double(s[0] - 4, s[1], s[0], s[1]));
                    if (z == 0) continue;   // avoid clashing with the corner lon/lat label
                    String t = String.format(Locale.ROOT, "%.0f", z);
                    g.drawString(t, (float) (s[0] - 7 - fm.stringWidth(t)), (float) (s[1] + fm.getAscent() / 2.0 - 1));
                }
                double[] s = proj(best[0], best[1], zTop);
                g.setFont(new Font("SansSerif", Font.BOLD, 11));
                g.drawString("Height (m AGL)", (float) (s[0] - 40), (float) (s[1] - 12));
            }

            // ---- colour bar for height / pressure
            if (mode != 0) drawColorBar(g, w, h, mode, pr);

            g.setFont(new Font("SansSerif", Font.PLAIN, 11));
            g.setColor(new Color(110, 110, 110));
            int n = 0; for (boolean b : selected) if (b) n++;
            String what = n + " of " + selected.length + " trajectories";
            if (cl != null) { int nk = 0; for (boolean b : showCluster) if (b) nk++; what = nk + " of " + cl.k + " clusters, " + what; }
            g.drawString(what + "  ·  azimuth " + Math.round(((az % 360) + 360) % 360)
                    + "°, elevation " + Math.round(el) + "°", 10, h - 10);
            g.dispose();
        }

        void drawColorBar(Graphics2D g, int w, int h, int mode, double[] pr) {
            int x = w - 40, y0 = 40, bh = Math.min(260, h - 120);
            Color[] ramp = MapStyle.PALETTES.get("Rainbow (Jet)");
            for (int i = 0; i < bh; i++) {
                double t = 1 - i / (double) bh;
                g.setColor(MapStyle.rampColor(ramp, t, false, 0));
                g.fillRect(x, y0 + i, 14, 1);
            }
            g.setColor(Color.DARK_GRAY); g.setStroke(new BasicStroke(0.8f)); g.drawRect(x, y0, 14, bh);
            g.setFont(new Font("SansSerif", Font.PLAIN, 10));
            FontMetrics fm = g.getFontMetrics();
            double lo = mode == 1 ? 0 : pr[1], hi = mode == 1 ? zTop : pr[0];   // pressure: high at bottom
            for (int k = 0; k <= 4; k++) {
                double v = lo + (hi - lo) * k / 4.0;
                int yy = y0 + bh - (int) Math.round(bh * k / 4.0);
                String t = String.format(Locale.ROOT, "%.0f", v);
                g.drawLine(x - 3, yy, x, yy);
                g.drawString(t, x - 5 - fm.stringWidth(t), yy + 4);
            }
            g.setFont(new Font("SansSerif", Font.BOLD, 11));
            String title = mode == 1 ? "m AGL" : "hPa";
            g.drawString(title, x - 4, y0 - 8);
        }

        Color colorFor(int mode, Color base, double hgt, double p, double[] pr) {
            Color[] ramp = MapStyle.PALETTES.get("Rainbow (Jet)");
            if (mode == 1) return MapStyle.rampColor(ramp, hgt / zTop, false, 0);
            if (mode == 2 && pr != null && !Double.isNaN(p)) return MapStyle.rampColor(ramp, (pr[1] - p) / (pr[1] - pr[0]), false, 0);
            return base;
        }

        double pres(TdumpParser.TrajectoryPoint p) {
            Double v = p.diagnostics.get("PRESSURE");
            return v == null ? Double.NaN : v;
        }

        /** {min, max} pressure over shown trajectories, or null if not available. */
        double[] pressureRange() {
            double a = 1e9, b = -1e9;
            for (int i = 0; i < data.trajectories.size(); i++) {
                if (!selected[i]) continue;
                for (TdumpParser.TrajectoryPoint p : data.trajectories.get(i).points) {
                    double v = pres(p);
                    if (!Double.isNaN(v) && v > 0) { a = Math.min(a, v); b = Math.max(b, v); }
                }
            }
            if (a >= b) return null;
            return new double[]{Math.floor(a / 50) * 50, Math.ceil(b / 50) * 50};
        }

        boolean inside(double lon, double lat) {
            return lon >= minLon && lon <= maxLon && lat >= minLat && lat <= maxLat;
        }

        void drawClipped(Graphics2D g, CoastlineData.Segment s) {
            if (!s.intersects(minLon, maxLon, minLat, maxLat)) return;
            Path2D p = new Path2D.Double(); boolean st = false;
            for (int i = 0; i < s.lons.length; i++) {
                if (!inside(s.lons[i], s.lats[i]) || (i > 0 && Math.abs(s.lons[i] - s.lons[i - 1]) > 180)) {
                    st = false; continue;
                }
                if (!st) { moveTo(p, s.lons[i], s.lats[i], 0); st = true; } else lineTo(p, s.lons[i], s.lats[i], 0);
            }
            g.draw(p);
        }

        void moveTo(Path2D p, double lon, double lat, double z) { double[] s = proj(lon, lat, z); p.moveTo(s[0], s[1]); }
        void lineTo(Path2D p, double lon, double lat, double z) { double[] s = proj(lon, lat, z); p.lineTo(s[0], s[1]); }
        void line(Graphics2D g, double lo1, double la1, double z1, double lo2, double la2, double z2) {
            double[] a = proj(lo1, la1, z1), b = proj(lo2, la2, z2);
            g.draw(new Line2D.Double(a[0], a[1], b[0], b[1]));
        }
    }

    /** kind: 0 trajectory segment, 1 drop line, 2 point marker, 3 cluster-mean segment, 4 HYSPLIT marker, 5 member segment. */
    private static class Prim {
        final int kind; final double[] a, b; final double depth; final Color color; final int sym;
        Prim(int kind, double[] a, double[] b, double depth, Color color) { this(kind, a, b, depth, color, 0); }
        Prim(int kind, double[] a, double[] b, double depth, Color color, int sym) {
            this.kind = kind; this.a = a; this.b = b; this.depth = depth; this.color = color; this.sym = sym;
        }
    }

    // =================================================================== helpers

    static double niceStep(double raw) {
        if (raw <= 0) return 1;
        double e = Math.pow(10, Math.floor(Math.log10(raw)));
        double f = raw / e;
        return (f <= 1 ? 1 : f <= 2 ? 2 : f <= 2.5 ? 2.5 : f <= 5 ? 5 : 10) * e;
    }

    static double niceCeil(double v) {
        double s = niceStep(v / 5);
        return Math.ceil(v / s) * s;
    }

    static String lonLabel(double v) {
        v = TdumpParser.wrapLon(v);
        String n = v == Math.rint(v) ? String.valueOf((long) Math.abs(v)) : String.valueOf(Math.abs(v));
        if (Math.abs(v) < 1e-9 || Math.abs(Math.abs(v) - 180) < 1e-9) return n + "°";
        return n + "°" + (v >= 0 ? "E" : "W");
    }

    static String latLabel(double v) {
        String n = v == Math.rint(v) ? String.valueOf((long) Math.abs(v)) : String.valueOf(Math.abs(v));
        if (Math.abs(v) < 1e-9) return "0°";
        return n + "°" + (v >= 0 ? "N" : "S");
    }
}
