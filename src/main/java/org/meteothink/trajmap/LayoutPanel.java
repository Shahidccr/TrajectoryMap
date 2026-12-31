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
import java.awt.print.*;
import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.List;

/**
 * Page layout editor: a printable page holding map frames, legends, north arrows,
 * scale bars, text and pictures that can be moved, resized and edited.
 * Coordinates are page points (1/72 inch).
 */
public class LayoutPanel extends JPanel {

    public final MapPanel map;
    /** Plot parts that PlotFrame items can show (plot windows such as Cluster Plots). */
    public final Map<String, LayoutElement.PlotSource> plots = new LinkedHashMap<>();
    /** Builds the standard layout instead of the map layout (plot windows). */
    public java.util.function.Consumer<LayoutPanel> defaultBuilder;
    /** Title for the Title button. */
    public java.util.function.Supplier<String> titleSupplier;
    final List<LayoutElement> els = new ArrayList<>();
    LayoutElement sel;
    double pageW = 842, pageH = 595;          // A4 landscape
    double zoom = 1.0;
    boolean snap = true;
    double snapStep = 5;
    private final Deque<List<LayoutElement>> undo = new ArrayDeque<>();
    Runnable onChange = () -> { };

    private static final int OX = 24, OY = 24, HS = 7;     // page offset and handle size (screen px)
    private int mode = 0;                                   // 0 none, 1 move, 2 resize
    private int handle = -1;
    private Point2D.Double press;
    private Rectangle2D.Double startB;

    public LayoutPanel(MapPanel map) {
        this.map = map;
        setBackground(new Color(150, 154, 160));
        setFocusable(true);
        MouseAdapter m = new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) { pressed(e); }
            @Override public void mouseDragged(MouseEvent e) { dragged(e); }
            @Override public void mouseReleased(MouseEvent e) { mode = 0; handle = -1; repaint(); }
            @Override public void mouseMoved(MouseEvent e) { cursorFor(e.getPoint()); }
            @Override public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e) && sel != null) editSelected();
            }
        };
        addMouseListener(m);
        addMouseMotionListener(m);
        addMouseWheelListener(this::wheel);
        bindKeys();
    }

    // ================================================================== coordinates

    Point2D.Double toPage(Point p) { return new Point2D.Double((p.x - OX) / zoom, (p.y - OY) / zoom); }

    Rectangle2D.Double toScreen(Rectangle2D r) {
        return new Rectangle2D.Double(OX + r.getX() * zoom, OY + r.getY() * zoom, r.getWidth() * zoom, r.getHeight() * zoom);
    }

    @Override public Dimension getPreferredSize() {
        return new Dimension((int) (pageW * zoom) + 2 * OX, (int) (pageH * zoom) + 2 * OY);
    }

    public void fitZoom(Dimension viewport) {
        zoom = Math.max(0.2, Math.min((viewport.width - 2.0 * OX) / pageW, (viewport.height - 2.0 * OY) / pageH));
        revalidate();
        repaint();
    }

    // ================================================================== painting

    @Override protected void paintComponent(Graphics g0) {
        super.paintComponent(g0);
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(new Color(0, 0, 0, 60));
        g.fill(new Rectangle2D.Double(OX + 4, OY + 4, pageW * zoom, pageH * zoom));
        Graphics2D pg = (Graphics2D) g.create();
        pg.translate(OX, OY);
        pg.scale(zoom, zoom);
        paintPage(pg);
        pg.dispose();
        if (sel != null) drawHandles(g, toScreen(sel.b));
        zoomButtons = zoomable() != null ? zoomButtonRects(toScreen(sel.b)) : null;
        if (zoomButtons != null) drawZoomButtons(g);
        g.dispose();
    }

    /** Draw the page (no selection handles): used for screen, PNG, PDF, EPS, EMF and printing. */
    public void paintPage(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        g.setColor(Color.WHITE);
        g.fill(new Rectangle2D.Double(0, 0, pageW, pageH));
        for (LayoutElement e : els) {
            Shape clip = g.getClip();
            LayoutElement.clipTo(g, new Rectangle2D.Double(0, 0, pageW, pageH));
            e.draw(g, this);
            g.setClip(clip);
            LayoutElement.resync(g);
        }
    }

    // ================================================================== zoom inside a selected map

    private Rectangle2D.Double[] zoomButtons;      // screen rects of +, -, reset (null = not shown)
    private int hoverButton = -1;
    private long lastZoomUndo = 0;
    private static final String[] ZOOM_TIPS = {"Zoom in (or mouse wheel)", "Zoom out (or mouse wheel)",
            "Reset zoom (full extent)", "Pan: drag here, or Ctrl+drag anywhere in the map"};

    /** The selected item if its map can be zoomed. */
    LayoutElement.Zoomable zoomable() {
        if (sel instanceof LayoutElement.Zoomable && ((LayoutElement.Zoomable) sel).canZoom()) return (LayoutElement.Zoomable) sel;
        return null;
    }

    private Rectangle2D.Double[] zoomButtonRects(Rectangle2D.Double r) {
        double s = 22, gap = 3, x = r.getMaxX() - 4 - s, y = r.y + 4;
        if (r.width < 4 * s + 20 || r.height < s + 20) return null;
        Rectangle2D.Double[] b = new Rectangle2D.Double[4];
        for (int i = 0; i < 4; i++) b[i] = new Rectangle2D.Double(x - (3 - i) * (s + gap), y, s, s);
        return b;
    }

    private void drawZoomButtons(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        for (int i = 0; i < zoomButtons.length; i++) {
            Rectangle2D.Double r = zoomButtons[i];
            RoundRectangle2D.Double rr = new RoundRectangle2D.Double(r.x, r.y, r.width, r.height, 6, 6);
            g.setColor(i == hoverButton ? new Color(220, 240, 255) : new Color(255, 255, 255, 235));
            g.fill(rr);
            g.setColor(new Color(0, 110, 160));
            g.setStroke(new BasicStroke(1f));
            g.draw(rr);
            double cx = r.getCenterX(), cy = r.getCenterY();
            g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            if (i == 0 || i == 1) g.draw(new Line2D.Double(cx - 5, cy, cx + 5, cy));
            if (i == 0) g.draw(new Line2D.Double(cx, cy - 5, cx, cy + 5));
            if (i == 2) {   // fit-extent symbol: four corners
                g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                double d = 6, k = 3;
                for (int sx = -1; sx <= 1; sx += 2)
                    for (int sy = -1; sy <= 1; sy += 2) {
                        Path2D.Double c = new Path2D.Double();
                        c.moveTo(cx + sx * d, cy + sy * (d - k)); c.lineTo(cx + sx * d, cy + sy * d); c.lineTo(cx + sx * (d - k), cy + sy * d);
                        g.draw(c);
                    }
            }
            if (i == 3) {   // pan symbol: four-way arrow
                g.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(new Line2D.Double(cx - 6, cy, cx + 6, cy));
                g.draw(new Line2D.Double(cx, cy - 6, cx, cy + 6));
                double a = 2.5;
                for (int[] dir : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                    double tx = cx + dir[0] * 6, ty = cy + dir[1] * 6;
                    Path2D.Double h = new Path2D.Double();
                    h.moveTo(tx - dir[0] * a + dir[1] * a, ty - dir[1] * a + dir[0] * a);
                    h.lineTo(tx, ty);
                    h.lineTo(tx - dir[0] * a - dir[1] * a, ty - dir[1] * a - dir[0] * a);
                    g.draw(h);
                }
            }
        }
    }

    private int zoomButtonAt(Point p) {
        if (zoomButtons == null) return -1;
        for (int i = 0; i < zoomButtons.length; i++) if (zoomButtons[i].contains(p)) return i;
        return -1;
    }

    /** Undo point for zoom steps, at most one per second (wheel zoom sends many events). */
    private void zoomUndo() {
        long now = System.currentTimeMillis();
        if (now - lastZoomUndo > 1000) pushUndo();
        lastZoomUndo = now;
    }

    void zoomSelected(double f, Point2D pagePoint) {
        LayoutElement.Zoomable z = zoomable();
        if (z == null) return;
        zoomUndo();
        z.zoom(f, pagePoint, this);
        onChange.run();
        repaint();
    }

    void resetZoomSelected() {
        LayoutElement.Zoomable z = zoomable();
        if (z == null) return;
        pushUndo();
        z.resetZoom(this);
        onChange.run();
        repaint();
    }

    private void wheel(MouseWheelEvent e) {
        Point2D.Double p = toPage(e.getPoint());
        if (zoomable() != null && sel.b.contains(p)) {
            zoomSelected(Math.pow(1.15, -e.getPreciseWheelRotation()), p);
            return;
        }
        JScrollPane sp = (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, this);
        if (sp != null) sp.dispatchEvent(SwingUtilities.convertMouseEvent(this, e, sp));
    }

    private void drawHandles(Graphics2D g, Rectangle2D.Double r) {
        g.setColor(new Color(0, 150, 200));
        g.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10, new float[]{4, 3}, 0));
        g.draw(r);
        g.setStroke(new BasicStroke(1f));
        for (Point2D.Double p : handlePoints(r)) {
            Rectangle2D.Double h = new Rectangle2D.Double(p.x - HS / 2.0, p.y - HS / 2.0, HS, HS);
            g.setColor(Color.CYAN); g.fill(h);
            g.setColor(new Color(0, 80, 120)); g.draw(h);
        }
    }

    /** 8 handles: 0 NW, 1 N, 2 NE, 3 E, 4 SE, 5 S, 6 SW, 7 W. */
    private static Point2D.Double[] handlePoints(Rectangle2D.Double r) {
        double x0 = r.x, x1 = r.getCenterX(), x2 = r.getMaxX(), y0 = r.y, y1 = r.getCenterY(), y2 = r.getMaxY();
        return new Point2D.Double[]{new Point2D.Double(x0, y0), new Point2D.Double(x1, y0), new Point2D.Double(x2, y0),
                new Point2D.Double(x2, y1), new Point2D.Double(x2, y2), new Point2D.Double(x1, y2),
                new Point2D.Double(x0, y2), new Point2D.Double(x0, y1)};
    }

    private int handleAt(Point p) {
        if (sel == null) return -1;
        Point2D.Double[] hp = handlePoints(toScreen(sel.b));
        for (int i = 0; i < hp.length; i++) if (Math.abs(p.x - hp[i].x) <= HS && Math.abs(p.y - hp[i].y) <= HS) return i;
        return -1;
    }

    private LayoutElement elementAt(Point2D.Double p) {
        for (int i = els.size() - 1; i >= 0; i--) if (!els.get(i).hidden && els.get(i).b.contains(p)) return els.get(i);
        return null;
    }

    private void cursorFor(Point p) {
        int zb = zoomButtonAt(p);
        if (zb != hoverButton) { hoverButton = zb; repaint(); }
        if (zb >= 0) {
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setToolTipText(ZOOM_TIPS[zb]);
            return;
        }
        setToolTipText(null);
        int h = handleAt(p);
        int[] cur = {Cursor.NW_RESIZE_CURSOR, Cursor.N_RESIZE_CURSOR, Cursor.NE_RESIZE_CURSOR, Cursor.E_RESIZE_CURSOR,
                Cursor.SE_RESIZE_CURSOR, Cursor.S_RESIZE_CURSOR, Cursor.SW_RESIZE_CURSOR, Cursor.W_RESIZE_CURSOR};
        if (h >= 0) setCursor(Cursor.getPredefinedCursor(cur[h]));
        else if (elementAt(toPage(p)) != null) setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
        else setCursor(Cursor.getDefaultCursor());
    }

    // ================================================================== mouse editing

    private void pressed(MouseEvent e) {
        requestFocusInWindow();
        Point2D.Double p = toPage(e.getPoint());
        int zb = SwingUtilities.isLeftMouseButton(e) ? zoomButtonAt(e.getPoint()) : -1;
        if (zb == 0) { zoomSelected(1.5, null); return; }
        if (zb == 1) { zoomSelected(1 / 1.5, null); return; }
        if (zb == 2) { resetZoomSelected(); return; }
        if (zb == 3 || (e.isControlDown() && SwingUtilities.isLeftMouseButton(e) && zoomable() != null && sel.b.contains(p))) {
            pushUndo();
            mode = 3; press = p;
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            return;
        }
        int h = handleAt(e.getPoint());
        if (h >= 0 && SwingUtilities.isLeftMouseButton(e)) {
            pushUndo();
            mode = 2; handle = h; press = p; startB = (Rectangle2D.Double) sel.b.clone();
            return;
        }
        LayoutElement hit = elementAt(p);
        sel = hit;
        if (hit != null && SwingUtilities.isLeftMouseButton(e)) {
            pushUndo();
            mode = 1; press = p; startB = (Rectangle2D.Double) hit.b.clone();
        }
        if (SwingUtilities.isRightMouseButton(e)) popup(e);
        onChange.run();
        repaint();
    }

    private double sn(double v) { return snap ? Math.round(v / snapStep) * snapStep : v; }

    private void dragged(MouseEvent e) {
        if (sel == null || mode == 0) return;
        Point2D.Double p = toPage(e.getPoint());
        double dx = p.x - press.x, dy = p.y - press.y;
        if (mode == 3) {
            LayoutElement.Zoomable z = zoomable();
            if (z != null) z.pan(dx, dy, this);
            press = p;
            onChange.run();
            repaint();
            return;
        }
        if (mode == 1) {
            double ox = sel.b.x, oy = sel.b.y;
            sel.b.x = sn(startB.x + dx);
            sel.b.y = sn(startB.y + dy);
            moveOwned(sel, sel.b.x - ox, sel.b.y - oy);
        } else {
            double x0 = startB.x, y0 = startB.y, x1 = startB.getMaxX(), y1 = startB.getMaxY();
            if (handle == 0 || handle == 6 || handle == 7) x0 = sn(startB.x + dx);
            if (handle == 2 || handle == 3 || handle == 4) x1 = sn(startB.getMaxX() + dx);
            if (handle == 0 || handle == 1 || handle == 2) y0 = sn(startB.y + dy);
            if (handle == 4 || handle == 5 || handle == 6) y1 = sn(startB.getMaxY() + dy);
            double w = Math.max(8, x1 - x0), hh = Math.max(8, y1 - y0);
            boolean corner = handle % 2 == 0;
            if (sel.keepAspect && corner && startB.width > 0) {
                double ratio = startB.height / startB.width;
                hh = w * ratio;
                if (handle == 0 || handle == 2) y0 = y1 - hh;
            }
            if (handle == 0 || handle == 6 || handle == 7) x0 = x1 - w;
            if (handle == 0 || handle == 1 || handle == 2) y0 = y1 - hh;
            sel.b.setRect(x0, y0, w, hh);
            if (sel instanceof LayoutElement.Text) ((LayoutElement.Text) sel).autoSize = false;
        }
        onChange.run();
        repaint();
    }

    private void popup(MouseEvent e) {
        JPopupMenu m = new JPopupMenu();
        if (sel != null) {
            add(m, "Properties...", this::editSelected);
            m.addSeparator();
            add(m, "Bring to Front", this::toFront);
            add(m, "Send to Back", this::toBack);
            add(m, "Centre on Page (horizontal)", () -> { pushUndo(); sel.b.x = (pageW - sel.b.width) / 2; repaint(); });
            add(m, "Centre on Page (vertical)", () -> { pushUndo(); sel.b.y = (pageH - sel.b.height) / 2; repaint(); });
            add(m, "Duplicate", this::duplicate);
            if (zoomable() != null) {
                m.addSeparator();
                add(m, "Zoom In", () -> zoomSelected(1.5, null));
                add(m, "Zoom Out", () -> zoomSelected(1 / 1.5, null));
                add(m, "Reset Zoom", this::resetZoomSelected);
            }
            m.addSeparator();
            add(m, "Delete", this::deleteSelected);
        } else {
            add(m, "Add Title", () -> addTitle());
            add(m, "Add Text", () -> addText(toPage(e.getPoint())));
        }
        m.show(this, e.getX(), e.getY());
    }

    private static void add(JPopupMenu m, String t, Runnable r) {
        JMenuItem i = new JMenuItem(t);
        i.addActionListener(e -> r.run());
        m.add(i);
    }

    private void bindKeys() {
        InputMap im = getInputMap(WHEN_FOCUSED);
        ActionMap am = getActionMap();
        bind(im, am, "DELETE", "del", this::deleteSelected);
        bind(im, am, "BACK_SPACE", "del2", this::deleteSelected);
        bind(im, am, "control Z", "undo", this::undo);
        bind(im, am, "control D", "dup", this::duplicate);
        bind(im, am, "ENTER", "edit", this::editSelected);
        int[][] dirs = {{KeyEvent.VK_LEFT, -1, 0}, {KeyEvent.VK_RIGHT, 1, 0}, {KeyEvent.VK_UP, 0, -1}, {KeyEvent.VK_DOWN, 0, 1}};
        for (int[] d : dirs) {
            for (int big = 0; big < 2; big++) {
                final double step = big == 1 ? 10 : 1;
                KeyStroke ks = KeyStroke.getKeyStroke(d[0], big == 1 ? InputEvent.SHIFT_DOWN_MASK : 0);
                String name = "nudge" + d[0] + big;
                im.put(ks, name);
                am.put(name, new AbstractAction() {
                    public void actionPerformed(ActionEvent e) {
                        if (sel == null) return;
                        pushUndo();
                        sel.b.x += d[1] * step; sel.b.y += d[2] * step;
                        moveOwned(sel, d[1] * step, d[2] * step);
                        onChange.run(); repaint();
                    }
                });
            }
        }
    }

    private static void bind(InputMap im, ActionMap am, String key, String name, Runnable r) {
        im.put(KeyStroke.getKeyStroke(key), name);
        am.put(name, new AbstractAction() { public void actionPerformed(ActionEvent e) { r.run(); } });
    }

    // ================================================================== commands

    void pushUndo() {
        List<LayoutElement> snapshot = new ArrayList<>();
        Map<LayoutElement, LayoutElement> map = new IdentityHashMap<>();
        for (LayoutElement e : els) { LayoutElement c = e.copy(); map.put(e, c); snapshot.add(c); }
        // keep plot <-> text-box links (labels taken out of a plot)
        for (LayoutElement e : els) {
            LayoutElement c = map.get(e);
            if (e instanceof LayoutElement.PlotFrame)
                ((LayoutElement.PlotFrame) c).separateTexts = ((LayoutElement.PlotFrame) e).separateTexts;
            if (e instanceof LayoutElement.Text && ((LayoutElement.Text) e).owner != null)
                ((LayoutElement.Text) c).owner = (LayoutElement.PlotFrame) map.get(((LayoutElement.Text) e).owner);
        }
        undo.push(snapshot);
        while (undo.size() > 40) undo.removeLast();
    }

    public void undo() {
        if (undo.isEmpty()) return;
        els.clear();
        els.addAll(undo.pop());
        sel = null;
        onChange.run();
        repaint();
    }

    public void editSelected() {
        if (sel == null) return;
        pushUndo();
        if (!sel.edit(this, this)) undo.pop();
        onChange.run();
        repaint();
    }

    /** Text boxes taken from a plot move with it. */
    void moveOwned(LayoutElement e, double dx, double dy) {
        if (!(e instanceof LayoutElement.PlotFrame) || (dx == 0 && dy == 0)) return;
        for (LayoutElement t : els)
            if (t instanceof LayoutElement.Text && ((LayoutElement.Text) t).owner == e) { t.b.x += dx; t.b.y += dy; }
    }

    public void deleteSelected() {
        if (sel == null) return;
        pushUndo();
        if (sel instanceof LayoutElement.PlotFrame) {
            LayoutElement f = sel;
            els.removeIf(t -> t instanceof LayoutElement.Text && ((LayoutElement.Text) t).owner == f);
        }
        els.remove(sel);
        sel = null;
        onChange.run();
        repaint();
    }

    public void duplicate() {
        if (sel == null) return;
        pushUndo();
        LayoutElement c = sel.copy();
        c.b.x += 10; c.b.y += 10;
        els.add(c);
        sel = c;
        onChange.run();
        repaint();
    }

    public void toFront() { if (sel == null) return; pushUndo(); els.remove(sel); els.add(sel); repaint(); }
    public void toBack() { if (sel == null) return; pushUndo(); els.remove(sel); els.add(0, sel); repaint(); }

    void addElement(LayoutElement e) {
        pushUndo();
        els.add(e);
        sel = e;
        onChange.run();
        repaint();
        requestFocusInWindow();
    }

    LayoutElement.MapFrame firstMapFrame() {
        for (LayoutElement e : els) if (e instanceof LayoutElement.MapFrame) return (LayoutElement.MapFrame) e;
        return null;
    }

    public void addTitle() {
        String t = JOptionPane.showInputDialog(this, "Title text:", defaultTitle());
        if (t == null) return;
        addElement(new LayoutElement.Text(pageW / 2 - 100, 14, 200, 26, t, new Font(Fonts.FAMILY, Font.BOLD, 18), 1));
    }

    public void addText(Point2D.Double at) {
        String t = JOptionPane.showInputDialog(this, "Text (edit later by double-clicking; multi-line in Properties):", "Text");
        if (t == null) return;
        double x = at != null ? at.x : 60, y = at != null ? at.y : 60;
        addElement(new LayoutElement.Text(x, y, 80, 18, t, new Font(Fonts.FAMILY, Font.PLAIN, 11), 0));
    }

    String defaultTitle() {
        if (titleSupplier != null) return titleSupplier.get();
        if (map == null) return "Title";
        GridAnalysis.GridResult g = map.getGridResult();
        TdumpParser.TdumpData d = map.getTrajectoryData();
        String base = g != null ? g.label + " analysis" : map.getClusters() != null ? "Trajectory clusters" : "Back trajectories";
        if (d != null && !d.trajectories.isEmpty()) {
            TdumpParser.Trajectory t = d.trajectories.get(0);
            String st = map.getStationName() != null && !map.getStationName().isEmpty() ? map.getStationName()
                    : String.format(Locale.ROOT, "%.2f°N %.2f°E", t.startLat, t.startLon);
            base += " – " + st;
        }
        return base;
    }

    /** Standard layout: title, map, legend, north arrow, scale bar, source note. */
    public void buildDefault() {
        if (!els.isEmpty()) pushUndo();
        els.clear();
        sel = null;
        if (defaultBuilder != null) {
            defaultBuilder.accept(this);
            onChange.run();
            repaint();
            return;
        }
        double m = 28, legendW = 120;
        boolean portrait = pageH > pageW;
        els.add(new LayoutElement.Text(pageW / 2 - 150, 12, 300, 26, defaultTitle(), new Font(Fonts.FAMILY, Font.BOLD, 18), 1));
        double mapX = m, mapY = 48;
        double mapW = portrait ? pageW - 2 * m : pageW - 2 * m - legendW - 12;
        double mapH = portrait ? pageH * 0.62 : pageH - mapY - 44;
        LayoutElement.MapFrame mf = new LayoutElement.MapFrame(mapX, mapY, mapW, mapH);
        els.add(mf);
        LayoutElement.Legend lg = portrait
                ? new LayoutElement.Legend(m, mapY + mapH + 12, pageW - 2 * m, 120)
                : new LayoutElement.Legend(mapX + mapW + 12, mapY, legendW, Math.min(mapH, 330));
        lg.border = true;
        if (portrait) lg.horizontal = true;
        els.add(lg);
        els.add(new LayoutElement.NorthArrow(mapX + mapW - 46, mapY + 12, 28, 44));
        els.add(new LayoutElement.ScaleBar(mapX + 48, mapY + mapH - 58, 190, 30));
        LayoutElement.Text note = new LayoutElement.Text(m, pageH - 22, 300, 14,
                "Created with TrajectoryMap (MeteoInfo plugin)", new Font(Fonts.FAMILY, Font.ITALIC, 8), 0);
        note.color = new Color(90, 90, 90);
        els.add(note);
        onChange.run();
        repaint();
    }

    /** Change page size; items are scaled to keep their arrangement. */
    /** If set and it returns true, it has dealt with a page-size change itself (e.g. rebuilt the page). */
    public java.util.function.BiPredicate<Double, Double> pageChangeHandler;

    /** Change the page size and scale every item by one factor, centred, so nothing is distorted. */
    /** Called after "All fonts" when the user also wants the font inside figures and as the default (set by the host window). */
    public java.util.function.Consumer<String> figureFontSetter;

    /** Change the font of every text item (or only the selected one) in one step. */
    public void allFonts() {
        String[] fams = GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames();
        JComboBox<String> fam = new JComboBox<>(fams);
        fam.setSelectedItem(Fonts.FAMILY);
        JCheckBox keepFam = new JCheckBox("Keep each item's font family");
        JComboBox<String> sizeMode = new JComboBox<>(new String[]{"Keep sizes", "Scale all sizes by %", "Set every size to (pt)"});
        JSpinner size = new JSpinner(new SpinnerNumberModel(100.0, 1.0, 400.0, 5.0));
        sizeMode.addActionListener(e -> size.setValue(sizeMode.getSelectedIndex() == 2 ? 10.0 : 100.0));
        JComboBox<String> style = new JComboBox<>(new String[]{"Keep bold and italic", "Plain", "Bold", "Italic", "Bold italic"});
        JCheckBox setCol = new JCheckBox("Set one text colour:");
        LayoutElement.ColorButton col = new LayoutElement.ColorButton(Color.BLACK);
        JComboBox<String> scope = new JComboBox<>(new String[]{"All items on the page", "Selected item only"});
        if (sel == null) scope.setEnabled(false);
        JCheckBox fig = new JCheckBox("Also use this font inside figures, tables and new pages (make it the default)", figureFontSetter != null);
        fig.setEnabled(figureFontSetter != null || true);
        JPanel p = new JPanel(new GridBagLayout());
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(3, 4, 3, 4); g.anchor = GridBagConstraints.WEST; g.fill = GridBagConstraints.HORIZONTAL;
        Object[][] rows = {{"Apply to", scope}, {"Font family", fam}, {"", keepFam}, {"Size", sizeMode}, {"", size}, {"Style", style}, {"", row2(setCol, col)}, {"", fig}};
        for (int i = 0; i < rows.length; i++) {
            g.gridy = i; g.gridx = 0; g.weightx = 0; p.add(new JLabel((String) rows[i][0]), g);
            g.gridx = 1; g.weightx = 1; p.add((Component) rows[i][1], g);
        }
        if (JOptionPane.showConfirmDialog(this, p, "All fonts", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
        String family = keepFam.isSelected() ? null : (String) fam.getSelectedItem();
        int sm = sizeMode.getSelectedIndex();
        double sv = ((Number) size.getValue()).doubleValue();
        int st = style.getSelectedIndex();
        Color c = setCol.isSelected() ? col.color : null;
        java.util.function.UnaryOperator<Font> f = old -> {
            if (old == null) old = new Font(Fonts.FAMILY, Font.PLAIN, 10);
            int s0 = st == 0 ? old.getStyle() : st == 1 ? Font.PLAIN : st == 2 ? Font.BOLD : st == 3 ? Font.ITALIC : Font.BOLD | Font.ITALIC;
            float sz = sm == 0 ? old.getSize2D() : sm == 1 ? (float) (old.getSize2D() * sv / 100) : (float) sv;
            return new Font(family != null ? family : old.getFamily(), s0, 1).deriveFont(sz);
        };
        pushUndo();
        java.util.List<LayoutElement> targets = scope.getSelectedIndex() == 1 && sel != null ? java.util.Collections.singletonList(sel) : els;
        for (LayoutElement e : targets) {
            if (e instanceof LayoutElement.Text) { LayoutElement.Text t = (LayoutElement.Text) e; t.font = f.apply(t.font); if (c != null) t.color = c; }
            else if (e instanceof LayoutElement.Legend) { LayoutElement.Legend l = (LayoutElement.Legend) e; l.titleFont = f.apply(l.titleFont); l.font = f.apply(l.font); if (c != null) l.textColor = c; }
            else if (e instanceof LayoutElement.KeyLegend) { LayoutElement.KeyLegend k = (LayoutElement.KeyLegend) e; k.titleFont = f.apply(k.titleFont); k.font = f.apply(k.font); if (c != null) k.textColor = c; }
            else if (e instanceof LayoutElement.NorthArrow) { LayoutElement.NorthArrow n = (LayoutElement.NorthArrow) e; n.font = f.apply(n.font); if (c != null) n.color = c; }
            else if (e instanceof LayoutElement.ScaleBar) { LayoutElement.ScaleBar b = (LayoutElement.ScaleBar) e; b.font = f.apply(b.font); if (c != null) b.color = c; }
        }
        if (fig.isSelected() && family != null) {
            Fonts.setDefault(family);
            if (figureFontSetter != null) figureFontSetter.accept(family);
        }
        repaint();
    }

    static JPanel row2(JComponent a, JComponent b) {
        JPanel q = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        q.add(a); q.add(b);
        return q;
    }

    public void setPageUniform(double w, double h) {
        if (w <= 0 || h <= 0) return;
        pushUndo();
        double s = Math.min(w / pageW, h / pageH), ox = (w - pageW * s) / 2, oy = (h - pageH * s) / 2;
        for (LayoutElement e : els) {
            e.b.x = e.b.x * s + ox; e.b.y = e.b.y * s + oy;
            e.b.width *= s; e.b.height *= s;
        }
        pageW = w; pageH = h;
        revalidate();
        repaint();
    }

    public void setPage(double w, double h) {
        if (w <= 0 || h <= 0) return;
        if (pageChangeHandler != null && pageChangeHandler.test(w, h)) { revalidate(); repaint(); return; }
        pushUndo();
        double sx = w / pageW, sy = h / pageH;
        for (LayoutElement e : els) {
            e.b.x *= sx; e.b.y *= sy;
            if (!(e.keepAspect)) { e.b.width *= sx; e.b.height *= sy; }
            else { double s = Math.min(sx, sy); e.b.width *= s; e.b.height *= s; }
        }
        pageW = w; pageH = h;
        revalidate();
        repaint();
    }

    // ================================================================== export

    public BufferedImage renderImage(double dpi) {
        double s = dpi / 72.0;
        BufferedImage img = new BufferedImage((int) Math.round(pageW * s), (int) Math.round(pageH * s), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.scale(s, s);
        paintPage(g);
        g.dispose();
        return img;
    }

    /** Vector export through the bundled FreeHEP library (PDF, EPS, EMF). */
    public void exportVector(String fmt, File f) throws Exception {
        String cls = fmt.equals("pdf") ? "org.freehep.graphicsio.pdf.PDFGraphics2D"
                : fmt.equals("eps") ? "org.freehep.graphicsio.ps.EPSGraphics2D" : "org.freehep.graphicsio.emf.EMFGraphics2D";
        String pre = fmt.equals("eps") ? "org.freehep.graphicsio.ps.PSGraphics2D." : cls + ".";
        Class<?> c = loadClass(cls);
        if (c == null) throw new Exception("The FreeHEP export library was not found (needed for " + fmt.toUpperCase(Locale.ROOT) + ").");
        Dimension d = new Dimension((int) Math.round(pageW), (int) Math.round(pageH));
        Object vg = c.getConstructor(File.class, Dimension.class).newInstance(f, d);
        Class<?> up = loadClass("org.freehep.graphicsbase.util.UserProperties");
        Object p = up.getConstructor().newInstance();
        if (!fmt.equals("emf")) {
            up.getMethod("setProperty", String.class, String.class).invoke(p, pre + "PageSize", pre + "Custom PageSize");
            up.getMethod("setProperty", String.class, Dimension.class).invoke(p, pre + "Custom PageSize", d);
            up.getMethod("setProperty", String.class, Insets.class).invoke(p, pre + "PageMargins", new Insets(0, 0, 0, 0));
            up.getMethod("setProperty", String.class, boolean.class).invoke(p, pre + "FitToPage", false);
        }
        if (fmt.equals("pdf")) up.getMethod("setProperty", String.class, boolean.class).invoke(p, pre + "EmbedFonts", true);
        c.getMethod("setProperties", Properties.class).invoke(vg, p);
        c.getMethod("startExport").invoke(vg);
        paintPage((Graphics2D) vg);
        c.getMethod("endExport").invoke(vg);
    }

    /**
     * Layered SVG for Adobe Illustrator / Inkscape / Affinity: one layer per layout item and per map
     * layer, editable text. Also writes the Illustrator script that turns the groups into real layers.
     * Returns the script file.
     */
    public File exportLayeredSvg(File f) throws IOException {
        SvgGraphics2D g = new SvgGraphics2D(pageW, pageH, "TrajectoryMap layout");
        paintPage(g);
        g.write(f);
        return SvgGraphics2D.writeIllustratorScript(f);
    }

    static Class<?> loadClass(String n) {
        for (ClassLoader cl : new ClassLoader[]{LayoutPanel.class.getClassLoader(), Thread.currentThread().getContextClassLoader(),
                ClassLoader.getSystemClassLoader()}) {
            if (cl == null) continue;
            try { return Class.forName(n, true, cl); } catch (Throwable ignored) { }
        }
        return null;
    }

    static String illustratorHelp(File svg, File js) {
        return "<html>Saved <b>" + svg.getName() + "</b> (each item and map layer is a separate named layer)<br>"
                + "and the Illustrator script <b>" + js.getName() + "</b> in the same folder.<br><br>"
                + "<b>Adobe Illustrator:</b> File &gt; Scripts &gt; Other Script... &gt; pick the .jsx file.<br>"
                + "It opens the SVG, makes real named layers and saves an editable .ai file next to it.<br>"
                + "(Opening the SVG directly also works, but then the layers are groups inside \"Layer 1\".)<br><br>"
                + "<b>Inkscape / Affinity Designer:</b> open the SVG; the layers are read directly.</html>";
    }

    public void print() {
        PrinterJob job = PrinterJob.getPrinterJob();
        PageFormat pf = job.defaultPage();
        pf.setOrientation(pageW > pageH ? PageFormat.LANDSCAPE : PageFormat.PORTRAIT);
        job.setPrintable((g, f, page) -> {
            if (page > 0) return Printable.NO_SUCH_PAGE;
            Graphics2D g2 = (Graphics2D) g;
            g2.translate(f.getImageableX(), f.getImageableY());
            double s = Math.min(f.getImageableWidth() / pageW, f.getImageableHeight() / pageH);
            g2.scale(s, s);
            paintPage(g2);
            return Printable.PAGE_EXISTS;
        }, pf);
        if (job.printDialog()) {
            try { job.print(); } catch (PrinterException ex) {
                JOptionPane.showMessageDialog(this, "Printing failed: " + ex.getMessage());
            }
        }
    }

    public void exportDialog() {
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle("Export layout");
        FileNameExtensionFilter png = new FileNameExtensionFilter("PNG image (*.png)", "png");
        FileNameExtensionFilter pdf = new FileNameExtensionFilter("PDF vector (*.pdf) - journals", "pdf");
        FileNameExtensionFilter eps = new FileNameExtensionFilter("EPS vector (*.eps) - journals", "eps");
        FileNameExtensionFilter emf = new FileNameExtensionFilter("EMF vector (*.emf) - Word / PowerPoint", "emf");
        FileNameExtensionFilter svg = new FileNameExtensionFilter("Layered SVG (*.svg) - Adobe Illustrator / Inkscape, one layer per item", "svg");
        for (FileNameExtensionFilter f : new FileNameExtensionFilter[]{png, pdf, eps, emf, svg}) fc.addChoosableFileFilter(f);
        fc.setAcceptAllFileFilterUsed(false);
        fc.setFileFilter(png);
        fc.setSelectedFile(new File("layout"));
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        File f = fc.getSelectedFile();
        String n = f.getName().toLowerCase(Locale.ROOT);
        javax.swing.filechooser.FileFilter ff = fc.getFileFilter();
        String fmt = n.endsWith(".pdf") ? "pdf" : n.endsWith(".eps") ? "eps" : n.endsWith(".emf") ? "emf" : n.endsWith(".png") ? "png"
                : n.endsWith(".svg") ? "svg" : ff == pdf ? "pdf" : ff == eps ? "eps" : ff == emf ? "emf" : ff == svg ? "svg" : "png";
        if (!n.endsWith("." + fmt)) f = new File(f.getPath() + "." + fmt);
        if (!Dialogs.replace(this, Dialogs.files(f, fmt.equals("svg") ? new String[]{SvgGraphics2D.SCRIPT} : new String[0]))) return;
        LayoutElement keep = sel;
        sel = null;
        try {
            if (fmt.equals("png")) {
                Object dpi = JOptionPane.showInputDialog(this, "Resolution:", "PNG export", JOptionPane.QUESTION_MESSAGE, null,
                        new Object[]{"150 dpi", "300 dpi (publication)", "600 dpi"}, "300 dpi (publication)");
                if (dpi == null) return;
                double d = Double.parseDouble(dpi.toString().split(" ")[0]);
                ImageIO.write(renderImage(d), "png", f);
            } else if (fmt.equals("svg")) {
                File js = exportLayeredSvg(f);
                JOptionPane.showMessageDialog(this, illustratorHelp(f, js), "Export", JOptionPane.INFORMATION_MESSAGE);
                return;
            } else {
                exportVector(fmt, f);
            }
            JOptionPane.showMessageDialog(this, "Saved " + f.getName(), "Export", JOptionPane.INFORMATION_MESSAGE);
        } catch (Throwable ex) {
            JOptionPane.showMessageDialog(this, "Export failed: " + ex, "Export", JOptionPane.ERROR_MESSAGE);
        } finally {
            sel = keep;
            repaint();
        }
    }
}
