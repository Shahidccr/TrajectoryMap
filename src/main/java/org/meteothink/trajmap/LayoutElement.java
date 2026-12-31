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
import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.*;
import java.util.List;

/**
 * An item on the layout page (map frame, legend, north arrow, scale bar, text, picture).
 * Bounds are in page points (1/72 inch).
 */
public abstract class LayoutElement {

    public Rectangle2D.Double b;
    public boolean border = false;
    public Color borderColor = Color.BLACK;
    public float borderWidth = 0.8f;
    public Color fill = null;                 // null = transparent
    public boolean keepAspect = false;

    LayoutElement(double x, double y, double w, double h) { b = new Rectangle2D.Double(x, y, w, h); }

    public abstract String kind();
    /** Layer name in the layered SVG export (Illustrator). */
    public String layerName() { return kind(); }
    abstract void drawContent(Graphics2D g, LayoutPanel lp);
    /** Element-specific settings; return null when there are none. */
    abstract JPanel settingsPanel(LayoutPanel lp);
    /** Apply the values of the panel returned by {@link #settingsPanel}. */
    abstract void applySettings(JPanel p);
    abstract LayoutElement copyContent();

    public final LayoutElement copy() {
        LayoutElement e = copyContent();
        e.b = (Rectangle2D.Double) b.clone();
        e.border = border; e.borderColor = borderColor; e.borderWidth = borderWidth;
        e.fill = fill; e.keepAspect = keepAspect; e.hidden = hidden;
        return e;
    }

    /** Not drawn and not selectable (e.g. a map label whose point is zoomed out of view). */
    public transient boolean hidden = false;

    public void draw(Graphics2D g, LayoutPanel lp) {
        if (hidden) return;
        SvgGraphics2D.setLayerPrefix(g, "");
        SvgGraphics2D.layer(g, layerName());
        resync(g);
        if (fill != null) { g.setColor(fill); g.fill(b); }
        // Save/restore state by hand: FreeHEP (PDF/EPS/EMF export) applies transforms twice
        // to fills and images inside graphics made with create().
        GState st = GState.save(g);
        drawContent(g, lp);
        st.restore(g);
        SvgGraphics2D.setLayerPrefix(g, "");
        if (border) {
            if (!layerName().equals(SvgGraphics2D.currentLayer(g))) SvgGraphics2D.layer(g, layerName() + " border");
            g.setColor(borderColor);
            g.setStroke(new BasicStroke(borderWidth));
            g.draw(b);
        }
    }

    /** Properties dialog: element settings plus frame/background. Returns true if changed. */
    public boolean edit(Component parent, LayoutPanel lp) {
        JPanel own = settingsPanel(lp);
        JPanel box = new JPanel(new GridLayout(0, 2, 6, 4));
        box.setBorder(BorderFactory.createTitledBorder("Frame and background"));
        JCheckBox bd = new JCheckBox("Border", border);
        ColorButton bc = new ColorButton(borderColor);
        JSpinner bw = new JSpinner(new SpinnerNumberModel((double) borderWidth, 0.2, 6.0, 0.2));
        JCheckBox fl = new JCheckBox("Background", fill != null);
        ColorButton fc = new ColorButton(fill != null ? fill : Color.WHITE);
        box.add(bd); box.add(bc);
        box.add(new JLabel("Border width (pt):")); box.add(bw);
        box.add(fl); box.add(fc);
        JPanel pos = new JPanel(new GridLayout(2, 4, 4, 4));
        pos.setBorder(BorderFactory.createTitledBorder("Position and size (mm)"));
        JTextField fx = mm(b.x), fy = mm(b.y), fw = mm(b.width), fh = mm(b.height);
        pos.add(new JLabel("X")); pos.add(fx); pos.add(new JLabel("Y")); pos.add(fy);
        pos.add(new JLabel("Width")); pos.add(fw); pos.add(new JLabel("Height")); pos.add(fh);

        JPanel all = new JPanel();
        all.setLayout(new BoxLayout(all, BoxLayout.Y_AXIS));
        if (own != null) { own.setAlignmentX(0); all.add(own); }
        box.setAlignmentX(0); pos.setAlignmentX(0);
        all.add(box);
        all.add(pos);
        int r = JOptionPane.showConfirmDialog(parent, all, kind() + " Properties", JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE);
        if (r != JOptionPane.OK_OPTION) return false;
        if (own != null) applySettings(own);
        border = bd.isSelected(); borderColor = bc.color; borderWidth = ((Double) bw.getValue()).floatValue();
        fill = fl.isSelected() ? fc.color : null;
        try {
            double x = pt(fx), y = pt(fy), w = pt(fw), h = pt(fh);
            if (w > 2 && h > 2) b.setRect(x, y, w, h);
        } catch (NumberFormatException ignored) { }
        return true;
    }

    /** Snapshot of a Graphics2D's state (used instead of create()/dispose()). */
    static final class GState {
        final java.awt.geom.AffineTransform at; final Shape clip; final Paint paint; final Stroke stroke;
        final Font font; final Composite comp; final RenderingHints hints;
        private GState(Graphics2D g) {
            at = g.getTransform(); clip = g.getClip(); paint = g.getPaint(); stroke = g.getStroke();
            font = g.getFont(); comp = g.getComposite(); hints = (RenderingHints) g.getRenderingHints().clone();
        }
        static GState save(Graphics2D g) { return new GState(g); }
        void restore(Graphics2D g) {
            g.setTransform(at); g.setClip(clip); g.setPaint(paint); g.setStroke(stroke);
            g.setFont(font); g.setComposite(comp); g.setRenderingHints(hints);
            resync(g);
        }
    }

    /**
     * FreeHEP resets the PDF/EPS drawing state when the clip changes but keeps its own cached
     * colour and stroke, so setting the "same" colour afterwards is silently skipped (white fills
     * came out black). Setting a different value first forces the real one to be written.
     */
    static void resync(Graphics2D g) {
        Color c = g.getColor();
        g.setColor(c != null && c.getRGB() == 0xFF000001 ? Color.WHITE : new Color(0, 0, 1));
        g.setColor(c);
        Stroke s = g.getStroke();
        g.setStroke(new BasicStroke(0.123f));
        g.setStroke(s);
    }

    /** Clip and re-sync state (see {@link #resync}). */
    static void clipTo(Graphics2D g, Shape sh) {
        g.clip(sh);
        resync(g);
    }

    static JTextField mm(double pt) { return new JTextField(String.format(Locale.ROOT, "%.1f", pt * 25.4 / 72), 5); }
    static double pt(JTextField f) { return Double.parseDouble(f.getText().trim()) * 72 / 25.4; }

    // ================================================================== shared UI helpers

    /** Button that shows and picks a colour. */
    static class ColorButton extends JButton {
        Color color;
        ColorButton(Color c) {
            super("      ");
            color = c;
            setBackground(c);
            setOpaque(true);
            setFocusPainted(false);
            addActionListener(e -> {
                Color n = JColorChooser.showDialog(this, "Choose colour", color);
                if (n != null) { color = n; setBackground(n); }
            });
        }
    }

    /** Font family / size / bold / italic / colour editor. */
    static class FontPanel extends JPanel {
        final JComboBox<String> family;
        final JSpinner size;
        final JCheckBox bold, italic;
        final ColorButton color;
        FontPanel(Font f, Color c) {
            super(new FlowLayout(FlowLayout.LEFT, 4, 2));
            family = new JComboBox<>(GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames());
            family.setSelectedItem(f.getFamily());
            family.setPreferredSize(new Dimension(170, family.getPreferredSize().height));
            size = new JSpinner(new SpinnerNumberModel(f.getSize2D(), 4.0, 120.0, 1.0));
            bold = new JCheckBox("Bold", f.isBold());
            italic = new JCheckBox("Italic", f.isItalic());
            color = new ColorButton(c);
            add(family); add(size); add(bold); add(italic); add(color);
        }
        Font font() {
            int st = (bold.isSelected() ? Font.BOLD : 0) | (italic.isSelected() ? Font.ITALIC : 0);
            return new Font((String) family.getSelectedItem(), st, 1).deriveFont(((Double) size.getValue()).floatValue());
        }
    }

    static JPanel titled(String t) {
        JPanel p = new JPanel(new GridBagLayout());
        p.setBorder(BorderFactory.createTitledBorder(t));
        return p;
    }

    static void row(JPanel p, String label, JComponent c) {
        GridBagConstraints g = new GridBagConstraints();
        g.gridy = p.getComponentCount() / 2; g.insets = new Insets(2, 3, 2, 3); g.anchor = GridBagConstraints.WEST;
        g.gridx = 0; p.add(new JLabel(label), g);
        g.gridx = 1; g.weightx = 1; g.fill = GridBagConstraints.HORIZONTAL; p.add(c, g);
    }

    static void drawStringCentered(Graphics2D g, String s, double cx, double baseline) {
        g.drawString(s, (float) (cx - g.getFontMetrics().getStringBounds(s, g).getWidth() / 2), (float) baseline);
    }

    // ================================================================== Map frame

    public static class MapFrame extends LayoutElement implements Zoomable {
        public boolean axisLabels = true;
        /** Own lon/lat extent {minLon, maxLon, minLat, maxLat}; null = same view as the Map tab. */
        public double[] ext;
        double[] info;                    // {minLon, maxLon, minLat, maxLat, plotX, plotY, plotW, plotH} from last draw

        public MapFrame(double x, double y, double w, double h) { super(x, y, w, h); }
        public String kind() { return "Map Frame"; }

        public String layerName() { return "Map"; }

        void drawContent(Graphics2D g, LayoutPanel lp) {
            int idx = 0, nMaps = 0;
            for (LayoutElement e : lp.els) if (e instanceof MapFrame) { nMaps++; if (e == this) idx = nMaps; }
            SvgGraphics2D.setLayerPrefix(g, nMaps > 1 ? "Map " + idx + " - " : "Map - ");
            clipTo(g, b);
            g.translate(b.x, b.y);
            info = lp.map.renderForLayout(g, (int) Math.round(b.width), (int) Math.round(b.height), axisLabels, ext);
        }

        public boolean canZoom() { return info != null; }

        public void zoom(double f, Point2D p, LayoutPanel lp) {
            if (info == null) return;
            double[] m = {info[0], info[1], info[2], info[3], info[4], info[5], info[6], info[7]};
            double cx = (m[0] + m[1]) / 2, cy = (m[2] + m[3]) / 2, hw = (m[1] - m[0]) / 2 / f, hh = (m[3] - m[2]) / 2 / f;
            if (hw > 180 || hh > 90) { hw = Math.min(hw, 180); hh = Math.min(hh, 90); }
            if (p != null && new Rectangle2D.Double(b.x + m[4], b.y + m[5], m[6], m[7]).contains(p)) {
                double[] ll = lonLatAt(m, p.getX() - b.x, p.getY() - b.y);
                cx = ll[0] - (ll[0] - cx) / f;
                cy = ll[1] - (ll[1] - cy) / f;
            }
            ext = new double[]{cx - hw, cx + hw, cy - hh, cy + hh};
            info[0] = ext[0]; info[1] = ext[1]; info[2] = ext[2]; info[3] = ext[3];
        }

        public void pan(double dx, double dy, LayoutPanel lp) {
            if (info == null) return;
            if (ext == null) ext = new double[]{info[0], info[1], info[2], info[3]};
            double dpx = (info[1] - info[0]) / info[6], dpy = (info[3] - info[2]) / info[7];
            ext[0] -= dx * dpx; ext[1] -= dx * dpx; ext[2] += dy * dpy; ext[3] += dy * dpy;
            info[0] = ext[0]; info[1] = ext[1]; info[2] = ext[2]; info[3] = ext[3];
        }

        public void resetZoom(LayoutPanel lp) { ext = null; }

        /** Page coordinates of the map's plotting area (for the scale bar). */
        Rectangle2D.Double plotRect() {
            if (info == null) return null;
            return new Rectangle2D.Double(b.x + info[4], b.y + info[5], info[6], info[7]);
        }

        JPanel settingsPanel(LayoutPanel lp) {
            JPanel p = titled("Map");
            JCheckBox ax = new JCheckBox("Latitude / longitude labels", axisLabels);
            ax.setName("axis");
            row(p, "", ax);
            row(p, "", new JLabel("<html><small>Layers and colours follow the Map tab. Zoom inside the frame: select it, then use "
                    + "the + / - buttons or the mouse wheel; Ctrl+drag pans.</small></html>"));
            return p;
        }
        void applySettings(JPanel p) {
            for (Component c : p.getComponents()) if ("axis".equals(c.getName())) axisLabels = ((JCheckBox) c).isSelected();
        }
        LayoutElement copyContent() {
            MapFrame m = new MapFrame(0, 0, 1, 1); m.axisLabels = axisLabels;
            m.ext = ext == null ? null : ext.clone();
            return m;
        }
    }

    // ================================================================== Legend

    public static class Legend extends LayoutElement {
        public static final String[] TYPES = {"Automatic", "Colour bar (grid analysis)", "Trajectories", "Clusters", "Emission sources"};
        public int type = 0;
        public boolean horizontal = false;
        public String title = "";
        public String units = "";
        public Font titleFont = new Font(Fonts.FAMILY, Font.BOLD, 11);
        public Font font = new Font(Fonts.FAMILY, Font.PLAIN, 9);
        public Color textColor = Color.BLACK;
        public int maxItems = 30;

        public Legend(double x, double y, double w, double h) { super(x, y, w, h); fill = Color.WHITE; }
        public String kind() { return "Legend"; }

        int effectiveType(LayoutPanel lp) {
            if (type != 0) return type;
            if (lp.map.getGridResult() != null && lp.map.isShowGrid()) return 1;
            if (lp.map.getClusters() != null && lp.map.isShowClusters()) return 3;
            if (lp.map.getTrajectoryData() != null) return 2;
            return 1;
        }

        String autoTitle(LayoutPanel lp, int t) {
            if (!title.isEmpty()) return expand(title);
            if (t == 1) return lp.map.getGridResult() != null ? lp.map.getGridResult().label : "Value";
            if (t == 3) return "Clusters";
            if (t == 4) return "Emission";
            return "Trajectories";
        }

        void drawContent(Graphics2D g, LayoutPanel lp) {
            clipTo(g, b);
            int t = effectiveType(lp);
            double pad = 5;
            double x = b.x + pad, y = b.y + pad;
            g.setColor(textColor);
            g.setFont(titleFont);
            String tt = autoTitle(lp, t);
            FontMetrics tfm = g.getFontMetrics();
            g.drawString(tt, (float) x, (float) (y + tfm.getAscent()));
            y += tfm.getHeight() + 3;
            g.setFont(font);
            FontMetrics fm = g.getFontMetrics();
            if (t == 1) drawColorBar(g, lp, x, y, b.getMaxX() - pad, b.getMaxY() - pad);
            else if (t == 3) {
                TrajectoryCluster.Result c = lp.map.getClusters();
                if (c == null) { g.drawString("(no clusters)", (float) x, (float) (y + fm.getAscent())); return; }
                int tot = 0; for (int n : c.count) tot += n;
                for (int k = 0; k < c.k; k++) {
                    lineItem(g, x, y, MapPanel.CLUSTER_COLORS[k % MapPanel.CLUSTER_COLORS.length], 3f,
                            String.format(Locale.ROOT, "C%d  (%.1f%%)", k + 1, 100.0 * c.count[k] / Math.max(1, tot)));
                    y += Math.max(fm.getHeight(), 10) + 2;
                }
            } else if (t == 4) {
                List<MapPanel.EmissionData> em = lp.map.getEmissionList();
                if (em == null || em.isEmpty()) { g.drawString("(no emission data)", (float) x, (float) (y + fm.getAscent())); return; }
                double mx = 0; for (MapPanel.EmissionData e : em) mx = Math.max(mx, e.amount);
                double[] vals = {mx, mx / 2, mx / 4};
                for (double v : vals) {
                    double r = 3 + 9 * Math.sqrt(v / mx);
                    g.setColor(lp.map.getStyle().emissionColor(v / mx));
                    g.fill(new Ellipse2D.Double(x + 12 - r, y + 10 - r, 2 * r, 2 * r));
                    g.setColor(textColor);
                    g.drawString(String.format(Locale.ROOT, "%.4g", v), (float) (x + 28), (float) (y + 10 + fm.getAscent() / 2.0 - 1));
                    y += 24;
                }
            } else {
                TdumpParser.TdumpData d = lp.map.getTrajectoryData();
                if (d == null) { g.drawString("(no trajectories)", (float) x, (float) (y + fm.getAscent())); return; }
                int n = 0, total = 0;
                for (TdumpParser.Trajectory tr : d.trajectories) if (lp.map.isTrajectoryShown(tr)) total++;
                for (int i = 0; i < d.trajectories.size() && n < maxItems; i++) {
                    if (!lp.map.isTrajectoryShown(d.trajectories.get(i))) continue;
                    n++;
                    if (y + fm.getHeight() > b.getMaxY() - pad) { g.drawString("…", (float) x, (float) (y + fm.getAscent())); break; }
                    lineItem(g, x, y, lp.map.getTrajectoryColor(i), 1.8f, d.trajectories.get(i).label);
                    y += fm.getHeight() + 1;
                }
                if (total > n && y + fm.getHeight() <= b.getMaxY() - pad)
                    g.drawString("+ " + (d.trajectories.size() - n) + " more", (float) x, (float) (y + fm.getAscent()));
            }
        }

        private void lineItem(Graphics2D g, double x, double y, Color c, float w, String label) {
            FontMetrics fm = g.getFontMetrics();
            double mid = y + fm.getHeight() / 2.0;
            g.setColor(c);
            g.setStroke(new BasicStroke(w, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(new Line2D.Double(x, mid, x + 18, mid));
            g.setColor(textColor);
            g.drawString(label, (float) (x + 24), (float) (y + fm.getAscent()));
        }

        private void drawColorBar(Graphics2D g, LayoutPanel lp, double x0, double y0, double x1, double y1) {
            GridAnalysis.GridResult gr = lp.map.getGridResult();
            FontMetrics fm = g.getFontMetrics();
            if (gr == null) { g.drawString("(run an analysis)", (float) x0, (float) (y0 + fm.getAscent())); return; }
            MapStyle st = lp.map.getStyle();
            double lo = Double.isNaN(st.minValue) ? gr.minValue : st.minValue, hi = Double.isNaN(st.maxValue) ? gr.maxValue : st.maxValue;
            int nt = st.classes > 1 && st.classes <= 12 ? st.classes : 5;
            if (!units.isEmpty()) { g.drawString(units, (float) x0, (float) (y0 + fm.getAscent())); y0 += fm.getHeight() + 2; }
            if (!horizontal) {
                double bw = 12, bh = y1 - y0 - fm.getAscent() / 2.0;
                double by = y0 + fm.getAscent() / 2.0;
                for (int i = 0; i < (int) Math.ceil(bh); i++) {
                    g.setColor(st.gridColor(1 - i / bh));
                    g.fill(new Rectangle2D.Double(x0, by + i, bw, 1.2));
                }
                g.setColor(textColor);
                g.setStroke(new BasicStroke(0.6f));
                g.draw(new Rectangle2D.Double(x0, by, bw, bh));
                for (int k = 0; k <= nt; k++) {
                    double f = k / (double) nt, yy = by + bh - f * bh;
                    g.draw(new Line2D.Double(x0 + bw, yy, x0 + bw + 3, yy));
                    g.drawString(num(lp.map.valueAtFrac(f)), (float) (x0 + bw + 5), (float) (yy + fm.getAscent() / 2.0 - 1));
                }
            } else {
                // keep the end labels inside the box
                double l0 = fm.stringWidth(num(lp.map.valueAtFrac(0))) / 2.0 + 2, l1 = fm.stringWidth(num(lp.map.valueAtFrac(1))) / 2.0 + 2;
                double bh = 10;
                double bx = x0 + Math.max(5, l0), bw = x1 - Math.max(5, l1) - bx;
                for (int i = 0; i < (int) Math.ceil(bw); i++) {
                    g.setColor(st.gridColor(i / bw));
                    g.fill(new Rectangle2D.Double(bx + i, y0, 1.2, bh));
                }
                g.setColor(textColor);
                g.setStroke(new BasicStroke(0.6f));
                g.draw(new Rectangle2D.Double(bx, y0, bw, bh));
                for (int k = 0; k <= nt; k++) {
                    double f = k / (double) nt, xx = bx + f * bw;
                    g.draw(new Line2D.Double(xx, y0 + bh, xx, y0 + bh + 3));
                    drawStringCentered(g, num(lp.map.valueAtFrac(f)), xx, y0 + bh + 4 + fm.getAscent());
                }
            }
        }

        static String num(double v) {
            double a = Math.abs(v);
            if (a == 0) return "0";
            if (a >= 100) return String.format(Locale.ROOT, "%.0f", v);
            if (a >= 10) return String.format(Locale.ROOT, "%.1f", v);
            if (a >= 1) return String.format(Locale.ROOT, "%.2f", v);
            if (a >= 0.01) return String.format(Locale.ROOT, "%.3f", v);
            return String.format(Locale.ROOT, "%.1E", v);
        }

        JPanel settingsPanel(LayoutPanel lp) {
            JPanel p = titled("Legend");
            JComboBox<String> ty = new JComboBox<>(TYPES); ty.setSelectedIndex(type); ty.setName("type");
            JCheckBox hz = new JCheckBox("Horizontal colour bar", horizontal); hz.setName("hz");
            JTextField ti = new JTextField(title, 18); ti.setName("title");
            JTextField un = new JTextField(units, 18); un.setName("units");
            FontPanel tf = new FontPanel(titleFont, textColor); tf.setName("tfont");
            FontPanel lf = new FontPanel(font, textColor); lf.setName("lfont");
            JSpinner mi = new JSpinner(new SpinnerNumberModel(maxItems, 1, 500, 1)); mi.setName("max");
            row(p, "Shows:", ty);
            row(p, "", hz);
            row(p, "Title (empty = automatic):", ti);
            row(p, "Units (e.g. µg/m³):", un);
            row(p, "Title font:", tf);
            row(p, "Label font:", lf);
            row(p, "Max. trajectory entries:", mi);
            return p;
        }
        void applySettings(JPanel p) {
            for (Component c : p.getComponents()) {
                String n = c.getName();
                if (n == null) continue;
                switch (n) {
                    case "type": type = ((JComboBox<?>) c).getSelectedIndex(); break;
                    case "hz": horizontal = ((JCheckBox) c).isSelected(); break;
                    case "title": title = ((JTextField) c).getText(); break;
                    case "units": units = ((JTextField) c).getText(); break;
                    case "tfont": titleFont = ((FontPanel) c).font(); textColor = ((FontPanel) c).color.color; break;
                    case "lfont": font = ((FontPanel) c).font(); break;
                    case "max": maxItems = (Integer) ((JSpinner) c).getValue(); break;
                }
            }
        }
        LayoutElement copyContent() {
            Legend l = new Legend(0, 0, 1, 1);
            l.type = type; l.horizontal = horizontal; l.title = title; l.units = units;
            l.titleFont = titleFont; l.font = font; l.textColor = textColor; l.maxItems = maxItems;
            return l;
        }
    }

    // ================================================================== North arrow

    public static class NorthArrow extends LayoutElement {
        public static final String[] STYLES = {"Arrow", "Compass rose", "Simple N"};
        public int style = 0;
        public Color color = Color.BLACK;
        public Font font = new Font(Fonts.FAMILY, Font.BOLD, 12);

        public NorthArrow(double x, double y, double w, double h) { super(x, y, w, h); keepAspect = true; }
        public String kind() { return "North Arrow"; }

        void drawContent(Graphics2D g, LayoutPanel lp) {
            g.setFont(font);
            FontMetrics fm = g.getFontMetrics();
            double cx = b.getCenterX();
            double top = b.y + fm.getAscent() + 2, bottom = b.getMaxY() - 2;
            g.setColor(color);
            drawStringCentered(g, "N", cx, b.y + fm.getAscent());
            double h = bottom - top, w = Math.min(b.width, h * 0.6);
            if (style == 0) {
                Path2D left = new Path2D.Double(), right = new Path2D.Double();
                left.moveTo(cx, top); left.lineTo(cx - w / 2, bottom); left.lineTo(cx, bottom - h * 0.25); left.closePath();
                right.moveTo(cx, top); right.lineTo(cx + w / 2, bottom); right.lineTo(cx, bottom - h * 0.25); right.closePath();
                g.fill(left);
                g.setColor(Color.WHITE); g.fill(right);
                g.setColor(color); g.setStroke(new BasicStroke(0.8f)); g.draw(left); g.draw(right);
            } else if (style == 1) {
                double cy = top + h / 2, r = Math.min(w, h) / 2;
                for (int k = 0; k < 4; k++) {
                    double a = -Math.PI / 2 + k * Math.PI / 2;
                    double ax = cx + r * Math.cos(a), ay = cy + r * Math.sin(a);
                    double l1x = cx + r * 0.22 * Math.cos(a - Math.PI / 2), l1y = cy + r * 0.22 * Math.sin(a - Math.PI / 2);
                    double l2x = cx + r * 0.22 * Math.cos(a + Math.PI / 2), l2y = cy + r * 0.22 * Math.sin(a + Math.PI / 2);
                    Path2D p1 = new Path2D.Double(); p1.moveTo(cx, cy); p1.lineTo(ax, ay); p1.lineTo(l1x, l1y); p1.closePath();
                    Path2D p2 = new Path2D.Double(); p2.moveTo(cx, cy); p2.lineTo(ax, ay); p2.lineTo(l2x, l2y); p2.closePath();
                    g.setColor(color); g.fill(p1);
                    g.setColor(Color.WHITE); g.fill(p2);
                    g.setColor(color); g.setStroke(new BasicStroke(0.7f)); g.draw(p1); g.draw(p2);
                }
                g.draw(new Ellipse2D.Double(cx - r * 0.55, cy - r * 0.55, r * 1.1, r * 1.1));
            } else {
                g.setStroke(new BasicStroke(1.6f));
                g.draw(new Line2D.Double(cx, top + 4, cx, bottom));
                Path2D head = new Path2D.Double();
                head.moveTo(cx, top); head.lineTo(cx - w * 0.25, top + h * 0.3); head.lineTo(cx + w * 0.25, top + h * 0.3); head.closePath();
                g.fill(head);
            }
        }
        JPanel settingsPanel(LayoutPanel lp) {
            JPanel p = titled("North arrow");
            JComboBox<String> s = new JComboBox<>(STYLES); s.setSelectedIndex(style); s.setName("style");
            FontPanel f = new FontPanel(font, color); f.setName("font");
            row(p, "Style:", s);
            row(p, "\"N\" font and colour:", f);
            return p;
        }
        void applySettings(JPanel p) {
            for (Component c : p.getComponents()) {
                if ("style".equals(c.getName())) style = ((JComboBox<?>) c).getSelectedIndex();
                if ("font".equals(c.getName())) { font = ((FontPanel) c).font(); color = ((FontPanel) c).color.color; }
            }
        }
        LayoutElement copyContent() { NorthArrow n = new NorthArrow(0, 0, 1, 1); n.style = style; n.color = color; n.font = font; return n; }
    }

    // ================================================================== Scale bar

    public static class ScaleBar extends LayoutElement {
        public int segments = 4;
        public Font font = new Font(Fonts.FAMILY, Font.PLAIN, 9);
        public Color color = Color.BLACK;
        public boolean latNote = true;

        public ScaleBar(double x, double y, double w, double h) { super(x, y, w, h); }
        public String kind() { return "Scale Bar"; }

        void drawContent(Graphics2D g, LayoutPanel lp) {
            g.setFont(font);
            FontMetrics fm = g.getFontMetrics();
            MapFrame mf = lp.firstMapFrame();
            if (mf == null || mf.info == null) {
                g.setColor(Color.GRAY);
                g.drawString("(add a map frame)", (float) b.x, (float) (b.y + fm.getAscent()));
                return;
            }
            double[] in = mf.info;
            double latC = (in[2] + in[3]) / 2;
            double degPerPt = (in[1] - in[0]) / in[6];
            double kmPerPt = degPerPt * 111.32 * Math.cos(Math.toRadians(latC));
            if (kmPerPt <= 0) return;
            double avail = (b.width - 30) * kmPerPt;          // leave room for the unit label
            double total = niceFloor(avail);
            int n = Math.max(1, segments);
            double lenPt = total / kmPerPt, segPt = lenPt / n;
            double x0 = b.x + 4, barY = b.y + fm.getAscent() + 3, bh = 5;
            g.setStroke(new BasicStroke(0.6f));
            for (int i = 0; i < n; i++) {
                Rectangle2D.Double r = new Rectangle2D.Double(x0 + i * segPt, barY, segPt, bh);
                g.setColor(i % 2 == 0 ? color : Color.WHITE); g.fill(r);
                g.setColor(color); g.draw(r);
            }
            g.setColor(color);
            for (int i = 0; i <= n; i += (n > 4 ? 2 : 1)) {
                String t = num(total * i / n);
                drawStringCentered(g, t, x0 + i * segPt, barY - 2);
            }
            if (n % 2 == 1 && n > 4) drawStringCentered(g, num(total), x0 + lenPt, barY - 2);
            g.drawString("km", (float) (x0 + lenPt + 5), (float) (barY + bh));
            if (latNote) {
                g.setFont(font.deriveFont(font.getSize2D() * 0.85f));
                g.drawString(String.format(Locale.ROOT, "Scale at %.1f°%s", Math.abs(latC), latC >= 0 ? "N" : "S"),
                        (float) x0, (float) (barY + bh + g.getFontMetrics().getAscent() + 2));
            }
        }
        static String num(double v) { return v == Math.rint(v) ? String.valueOf((long) v) : String.format(Locale.ROOT, "%.1f", v); }
        static double niceFloor(double v) {
            if (v <= 0) return 1;
            double e = Math.pow(10, Math.floor(Math.log10(v)));
            double f = v / e;
            return (f >= 5 ? 5 : f >= 2.5 ? 2.5 : f >= 2 ? 2 : 1) * e;
        }
        JPanel settingsPanel(LayoutPanel lp) {
            JPanel p = titled("Scale bar");
            JSpinner s = new JSpinner(new SpinnerNumberModel(segments, 1, 10, 1)); s.setName("seg");
            FontPanel f = new FontPanel(font, color); f.setName("font");
            JCheckBox ln = new JCheckBox("Show \"Scale at latitude\" note", latNote); ln.setName("note");
            row(p, "Segments:", s);
            row(p, "Font and colour:", f);
            row(p, "", ln);
            row(p, "", new JLabel("<html><small>On a latitude-longitude map the scale changes with latitude;<br>"
                    + "it is calculated for the middle of the map frame.</small></html>"));
            return p;
        }
        void applySettings(JPanel p) {
            for (Component c : p.getComponents()) {
                if ("seg".equals(c.getName())) segments = (Integer) ((JSpinner) c).getValue();
                if ("font".equals(c.getName())) { font = ((FontPanel) c).font(); color = ((FontPanel) c).color.color; }
                if ("note".equals(c.getName())) latNote = ((JCheckBox) c).isSelected();
            }
        }
        LayoutElement copyContent() {
            ScaleBar s = new ScaleBar(0, 0, 1, 1); s.segments = segments; s.font = font; s.color = color; s.latNote = latNote; return s;
        }
    }

    // ================================================================== Text / title

    /**
     * Placeholders that text boxes fill in, e.g. {period}, {run}, {time}, {frame}, {frames},
     * {pollutant}, {level}, {max}, {min}, {receptor}, {met}. Set by the concentration (cdump)
     * display and its animation; unknown placeholders are shown as typed.
     */
    public static final java.util.Map<String, String> TOKENS = new java.util.concurrent.ConcurrentHashMap<>();

    static String expand(String t) {
        if (t == null || t.indexOf('{') < 0 || TOKENS.isEmpty()) return t == null ? "" : t;
        StringBuilder sb = new StringBuilder();
        int i = 0;
        while (i < t.length()) {
            int a = t.indexOf('{', i);
            if (a < 0) { sb.append(t, i, t.length()); break; }
            int b = t.indexOf('}', a);
            if (b < 0) { sb.append(t, i, t.length()); break; }
            String v = TOKENS.get(t.substring(a + 1, b).toLowerCase(java.util.Locale.ROOT));
            sb.append(t, i, a).append(v != null ? v : t.substring(a, b + 1));
            i = b + 1;
        }
        return sb.toString();
    }

    public static class Text extends LayoutElement {
        public String text;
        public Font font;
        public Color color = Color.BLACK;
        public int align = 0;          // 0 left, 1 centre, 2 right (for vertical text: bottom, centre, top)
        public boolean autoSize = true;
        public boolean vertical = false;   // rotated 90 degrees, reading upwards (y-axis titles)
        /** Plot this label was taken from: it moves with that plot (not saved in copies). */
        public transient PlotFrame owner;

        public Text(double x, double y, double w, double h, String text, Font font, int align) {
            super(x, y, w, h);
            this.text = text; this.font = font; this.align = align;
        }
        public String kind() { return "Text"; }
        public String layerName() {
            String t = text == null ? "" : text.replace('\n', ' ').trim();
            return "Text - " + (t.length() > 40 ? t.substring(0, 40) + "..." : t);
        }

        void drawContent(Graphics2D g, LayoutPanel lp) {
            g.setFont(font);
            g.setColor(color);
            FontMetrics fm = g.getFontMetrics();
            String[] lines = expand(text).split("\n", -1);
            double pad = 3;
            double len = 0;
            for (String l : lines) len = Math.max(len, fm.getStringBounds(l, g).getWidth());
            double thick = lines.length * fm.getHeight();
            if (!vertical) {
                if (autoSize) {
                    double nw = len + 2 * pad, nh = thick + 2 * pad;
                    if (align == 1) b.x = b.getCenterX() - nw / 2; else if (align == 2) b.x = b.getMaxX() - nw;
                    b.width = nw; b.height = nh;
                }
                double y = b.y + pad + fm.getAscent();
                for (String l : lines) {
                    double tw = fm.getStringBounds(l, g).getWidth();
                    double x = align == 1 ? b.getCenterX() - tw / 2 : align == 2 ? b.getMaxX() - pad - tw : b.x + pad;
                    g.drawString(l, (float) x, (float) y);
                    y += fm.getHeight();
                }
                return;
            }
            if (autoSize) {
                double nw = thick + 2 * pad, nh = len + 2 * pad;
                if (align == 0) b.y = b.getMaxY() - nh; else if (align == 1) b.y = b.getCenterY() - nh / 2;
                b.width = nw; b.height = nh;
            }
            // rotate about the bottom-left corner, undo by hand (FreeHEP-safe)
            double ox = b.x + pad + fm.getAscent(), oy = b.getMaxY() - pad, avail = b.height - 2 * pad;
            g.translate(ox, oy);
            g.rotate(-Math.PI / 2);
            double yy = 0;
            for (String l : lines) {
                double tw = fm.getStringBounds(l, g).getWidth();
                double x = align == 1 ? (avail - tw) / 2 : align == 2 ? avail - tw : 0;
                g.drawString(l, (float) x, (float) yy);
                yy += fm.getHeight();
            }
            g.rotate(Math.PI / 2);
            g.translate(-ox, -oy);
        }
        JPanel settingsPanel(LayoutPanel lp) {
            JPanel p = titled("Text");
            JTextArea ta = new JTextArea(text, 4, 30); ta.setName("text");
            ta.setLineWrap(false);
            JScrollPane sp = new JScrollPane(ta); sp.setName("textscroll");
            FontPanel f = new FontPanel(font, color); f.setName("font");
            JComboBox<String> al = new JComboBox<>(new String[]{"Left / bottom", "Centre", "Right / top"}); al.setSelectedIndex(align); al.setName("align");
            JComboBox<String> dir = new JComboBox<>(new String[]{"Horizontal", "Vertical (reading upwards)"});
            dir.setSelectedIndex(vertical ? 1 : 0); dir.setName("dir");
            JCheckBox au = new JCheckBox("Fit box to text", autoSize); au.setName("auto");
            row(p, "Text:", sp);
            row(p, "Font:", f);
            row(p, "Alignment:", al);
            row(p, "Direction:", dir);
            row(p, "", au);
            row(p, "", new JLabel("<html><i>Background colour and frame: in the Frame & background section.</i></html>"));
            return p;
        }
        void applySettings(JPanel p) {
            boolean dirChanged = false;
            for (Component c : p.getComponents()) {
                String n = c.getName();
                if ("textscroll".equals(n)) text = ((JTextArea) ((JScrollPane) c).getViewport().getView()).getText();
                if ("font".equals(n)) { font = ((FontPanel) c).font(); color = ((FontPanel) c).color.color; }
                if ("align".equals(n)) align = ((JComboBox<?>) c).getSelectedIndex();
                if ("dir".equals(n)) {
                    boolean v = ((JComboBox<?>) c).getSelectedIndex() == 1;
                    if (v != vertical) { vertical = v; dirChanged = true; }
                }
                if ("auto".equals(n)) autoSize = ((JCheckBox) c).isSelected();
            }
            if (dirChanged) autoSize = true;      // re-fit the box to the new direction
        }
        LayoutElement copyContent() {
            Text t = new Text(0, 0, 1, 1, text, font, align); t.color = color; t.autoSize = autoSize; t.vertical = vertical; return t;
        }
    }

    public static class Picture extends LayoutElement {
        BufferedImage img;
        String path;
        public Picture(double x, double y, double w, double h, BufferedImage img, String path) {
            super(x, y, w, h); this.img = img; this.path = path; keepAspect = true;
        }
        public String kind() { return "Picture"; }
        void drawContent(Graphics2D g, LayoutPanel lp) {
            if (img == null) return;
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.drawImage(img, (int) Math.round(b.x), (int) Math.round(b.y), (int) Math.round(b.width), (int) Math.round(b.height), null);
        }
        JPanel settingsPanel(LayoutPanel lp) {
            JPanel p = titled("Picture");
            JCheckBox k = new JCheckBox("Keep proportions when resizing", keepAspect); k.setName("keep");
            row(p, "File:", new JLabel(path == null ? "" : new File(path).getName()));
            row(p, "", k);
            return p;
        }
        void applySettings(JPanel p) {
            for (Component c : p.getComponents()) if ("keep".equals(c.getName())) keepAspect = ((JCheckBox) c).isSelected();
        }
        LayoutElement copyContent() { return new Picture(0, 0, 1, 1, img, path); }
        static Picture load(File f, double x, double y) throws java.io.IOException {
            BufferedImage im = ImageIO.read(f);
            if (im == null) throw new java.io.IOException("Not an image: " + f.getName());
            double w = Math.min(160, im.getWidth()), h = w * im.getHeight() / im.getWidth();
            return new Picture(x, y, w, h, im, f.getAbsolutePath());
        }
    }

    // ================================================================== Plot frame (cluster plots etc.)

    /** Items whose map can be zoomed and panned inside their box on the page. */
    public interface Zoomable {
        boolean canZoom();
        /** f > 1 zooms in; the map point under page point p stays in place (p null = centre). */
        void zoom(double f, Point2D p, LayoutPanel lp);
        /** Move the map content by (dx, dy) page points. */
        void pan(double dx, double dy, LayoutPanel lp);
        void resetZoom(LayoutPanel lp);
    }

    /** lon/lat under local point (x, y) of a recorded map {minLon, maxLon, minLat, maxLat, rx, ry, rw, rh}. */
    static double[] lonLatAt(double[] m, double x, double y) {
        return new double[]{m[0] + (x - m[4]) / m[6] * (m[1] - m[0]), m[3] - (y - m[5]) / m[7] * (m[3] - m[2])};
    }

    /** Something that can draw itself into a w x h box (one part of a plot window). */
    public interface PlotSource { void draw(Graphics2D g, int w, int h); }

    /** Width / size multipliers in effect while a PlotFrame draws (1 elsewhere). */
    public static final class PlotStyle {
        public static double line = 1, marker = 1, map = 1;
        /** Map zoom factor and centre shift (degrees) of the plot being drawn. */
        public static double zoom = 1, panLon = 0, panLat = 0;
        /** Non-null: maps drawn record {minLon, maxLon, minLat, maxLat, x, y, w, h} here. */
        public static List<double[]> maps = null;
        /** true: the plot leaves out its titles and labels (they are separate text boxes). */
        public static boolean hideTexts = false;
        /** true: the plot leaves out its own colour key (a Legend item on the page replaces it). */
        public static boolean hideLegend = false;
        /** Non-null: the plot records its titles and labels here instead of drawing them. */
        public static List<TextItem> collect = null;
    }

    /** A plot title or label; x, y = start of the baseline (vertical: bottom end), plot coordinates. */
    public static final class TextItem {
        public final String text; public final double x, y; public final Font font; public final Color color;
        public final boolean vertical, centred; public final Color background;
        public TextItem(String text, double x, double y, Font font, Color color, boolean vertical, boolean centred, Color background) {
            this.text = text; this.x = x; this.y = y; this.font = font; this.color = color;
            this.vertical = vertical; this.centred = centred; this.background = background;
        }
    }

    public static class PlotFrame extends LayoutElement implements Zoomable {
        public String key;
        public double zoom = 1, panLon = 0, panLat = 0;
        /** Maps drawn in the last paint (local coordinates). */
        transient List<double[]> maps = new ArrayList<>();
        public double lineScale = 1, markerScale = 1, mapScale = 1;
        /** Titles and labels are separate Text items on the page (not drawn by the plot). */
        public boolean separateTexts = false;
        /** The plot's own colour key is left out (an editable Legend item replaces it). */
        public boolean separateLegend = false;
        private transient LayoutPanel editLp;

        public PlotFrame(double x, double y, double w, double h, String key) {
            super(x, y, w, h); this.key = key; fill = Color.WHITE;
        }
        public String kind() { return "Plot"; }
        public String layerName() { return "Plot - " + key; }

        void drawContent(Graphics2D g, LayoutPanel lp) {
            PlotSource src = lp.plots.get(key);
            clipTo(g, b);
            if (src == null) {
                g.setColor(Color.GRAY);
                g.drawString("(plot not available: " + key + ")", (float) b.x + 4, (float) b.y + 14);
                return;
            }
            g.translate(b.x, b.y);
            SvgGraphics2D.setLayerPrefix(g, key + " - ");
            PlotStyle.line = lineScale; PlotStyle.marker = markerScale; PlotStyle.map = mapScale;
            PlotStyle.hideTexts = separateTexts;
            PlotStyle.hideLegend = separateLegend;
            PlotStyle.zoom = zoom; PlotStyle.panLon = panLon; PlotStyle.panLat = panLat;
            List<double[]> rec = new ArrayList<>();
            PlotStyle.maps = rec;
            try {
                src.draw(g, (int) Math.round(b.width), (int) Math.round(b.height));
            } finally {
                PlotStyle.line = 1; PlotStyle.marker = 1; PlotStyle.map = 1; PlotStyle.hideTexts = false; PlotStyle.hideLegend = false;
                PlotStyle.zoom = 1; PlotStyle.panLon = 0; PlotStyle.panLat = 0; PlotStyle.maps = null;
            }
            maps = rec;
        }

        public boolean canZoom() { return !maps.isEmpty(); }

        private double[] mapAt(Point2D p) {
            if (maps.isEmpty()) return null;
            if (p != null)
                for (double[] m : maps)
                    if (new Rectangle2D.Double(m[4], m[5], m[6], m[7]).contains(p.getX() - b.x, p.getY() - b.y)) return m;
            return maps.get(0);
        }

        public void zoom(double f, Point2D p, LayoutPanel lp) {
            double[] m = mapAt(p);
            if (m == null) return;
            double nz = Math.max(0.2, Math.min(200, zoom * f));
            double oldLon = panLon, oldLat = panLat;
            f = nz / zoom;
            boolean inside = p != null && new Rectangle2D.Double(m[4], m[5], m[6], m[7]).contains(p.getX() - b.x, p.getY() - b.y);
            double cx = (m[0] + m[1]) / 2, cy = (m[2] + m[3]) / 2;
            if (inside) {
                double[] ll = lonLatAt(m, p.getX() - b.x, p.getY() - b.y);
                panLon += (ll[0] - (ll[0] - cx) / f) - cx;
                panLat += (ll[1] - (ll[1] - cy) / f) - cy;
            }
            double dLon = panLon - oldLon, dLat = panLat - oldLat;
            zoom = nz;
            moveRecorded(dLon, dLat, f);
            viewChanged(lp);
        }

        /** Update the recorded map extents at once (more wheel steps can arrive before the next paint). */
        private void moveRecorded(double dLon, double dLat, double f) {
            for (double[] m : maps) {
                double cx = (m[0] + m[1]) / 2 + dLon, cy = (m[2] + m[3]) / 2 + dLat;
                double hw = (m[1] - m[0]) / 2 / f, hh = (m[3] - m[2]) / 2 / f;
                m[0] = cx - hw; m[1] = cx + hw; m[2] = cy - hh; m[3] = cy + hh;
            }
        }

        public void pan(double dx, double dy, LayoutPanel lp) {
            double[] m = mapAt(null);
            if (m == null) return;
            double dpp = (m[1] - m[0]) / m[6];
            panLon -= dx * dpp;
            panLat += dy * dpp;
            moveRecorded(-dx * dpp, dy * dpp, 1);
            viewChanged(lp);
        }

        public void resetZoom(LayoutPanel lp) {
            moveRecorded(-panLon, -panLat, 1 / zoom);
            zoom = 1; panLon = 0; panLat = 0;
            viewChanged(lp);
        }

        /** Re-place this plot's text boxes (map labels move with the map); hide those now off the map. */
        private void viewChanged(LayoutPanel lp) {
            if (!separateTexts || lp == null) return;
            LayoutElement.PlotSource src = lp.plots.get(key);
            if (src == null) return;
            List<TextItem> items = collect(src);
            BufferedImage bi = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = bi.createGraphics();
            List<TextItem> left = new ArrayList<>(items);
            for (LayoutElement e : lp.els) {
                if (!(e instanceof Text) || ((Text) e).owner != this) continue;
                Text t = (Text) e;
                TextItem match = null;
                for (TextItem it : left) if (it.text.equals(t.text) && it.vertical == t.vertical) { match = it; break; }
                if (match == null) {
                    // only map labels can leave the view; others keep their place
                    if (t.text.matches("\\d+ \\(\\d+%\\)|CL-\\d+ \\d+%")) t.hidden = true;
                    continue;
                }
                left.remove(match);
                t.hidden = false;
                FontMetrics fm = g.getFontMetrics(t.font);
                if (!t.vertical) { t.b.x = b.x + match.x - 3; t.b.y = b.y + match.y - fm.getAscent() - 3; }
            }
            g.dispose();
        }

        private List<TextItem> collect(LayoutElement.PlotSource src) {
            List<TextItem> items = new ArrayList<>();
            BufferedImage bi = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = bi.createGraphics();
            PlotStyle.line = lineScale; PlotStyle.marker = markerScale; PlotStyle.map = mapScale;
            PlotStyle.zoom = zoom; PlotStyle.panLon = panLon; PlotStyle.panLat = panLat;
            PlotStyle.collect = items;
            PlotStyle.hideLegend = separateLegend;
            try {
                src.draw(g, (int) Math.round(b.width), (int) Math.round(b.height));
            } finally {
                PlotStyle.collect = null; PlotStyle.hideLegend = false; PlotStyle.line = 1; PlotStyle.marker = 1; PlotStyle.map = 1;
                PlotStyle.zoom = 1; PlotStyle.panLon = 0; PlotStyle.panLat = 0;
                g.dispose();
            }
            return items;
        }

        /** Turn this plot's titles and labels into Text items placed just above it in the page order. */
        public void splitTexts(LayoutPanel lp) {
            removeTexts(lp);
            LayoutElement.PlotSource src = lp.plots.get(key);
            if (src == null) return;
            List<TextItem> items = collect(src);
            BufferedImage bi = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = bi.createGraphics();
            int at = lp.els.indexOf(this) + 1;
            double pad = 3;
            for (TextItem it : items) {
                FontMetrics fm = g.getFontMetrics(it.font);
                double tw = fm.getStringBounds(it.text, g).getWidth(), th = fm.getHeight() + 2 * pad;
                Text t;
                if (!it.vertical) {
                    t = new Text(b.x + it.x - pad, b.y + it.y - fm.getAscent() - pad, tw + 2 * pad, th, it.text, it.font, it.centred ? 1 : 0);
                } else {
                    t = new Text(b.x + it.x - fm.getAscent() - pad, b.y + it.y + pad - (tw + 2 * pad), th, tw + 2 * pad, it.text, it.font,
                            it.centred ? 1 : 0);
                    t.vertical = true;
                }
                t.color = it.color;
                if (it.background != null) t.fill = it.background;
                t.owner = this;
                lp.els.add(Math.min(at++, lp.els.size()), t);
            }
            g.dispose();
            separateTexts = true;
        }

        /** Remove the Text items made by {@link #splitTexts}; the plot draws its own labels again. */
        public void removeTexts(LayoutPanel lp) {
            lp.els.removeIf(e -> e instanceof Text && ((Text) e).owner == this);
            separateTexts = false;
        }

        JPanel settingsPanel(LayoutPanel lp) {
            JPanel p = titled("Plot");
            JComboBox<String> box = new JComboBox<>(lp.plots.keySet().toArray(new String[0]));
            box.setSelectedItem(key);
            box.setName("key");
            row(p, "Plot:", box);
            JSpinner ls = scaleSpinner(lineScale, "line"), ms = scaleSpinner(markerScale, "marker"), ps = scaleSpinner(mapScale, "map");
            row(p, "Trajectory / curve line width:", ls);
            row(p, "Marker and star size:", ms);
            row(p, "Map and frame lines (coast, borders, axes):", ps);
            row(p, "", new JLabel("<html><i>1 = normal, 0.5 = half as thick, 2 = twice as thick</i></html>"));
            JCheckBox sep = new JCheckBox("Titles, axis titles and labels as separate text boxes (move / restyle each one)", separateTexts);
            sep.setName("sep");
            row(p, "", sep);
            JCheckBox leg = new JCheckBox("Leave out the plot's own colour key (use an editable Legend item instead)", separateLegend);
            leg.setName("leg");
            row(p, "", leg);
            editLp = lp;
            return p;
        }
        private static JSpinner scaleSpinner(double v, String name) {
            JSpinner s = new JSpinner(new SpinnerNumberModel(v, 0.1, 4.0, 0.1));
            s.setEditor(new JSpinner.NumberEditor(s, "0.0#"));
            s.setName(name);
            return s;
        }
        void applySettings(JPanel p) {
            for (Component c : p.getComponents()) {
                String n = c.getName();
                if ("key".equals(n)) key = (String) ((JComboBox<?>) c).getSelectedItem();
                if ("line".equals(n)) lineScale = ((Number) ((JSpinner) c).getValue()).doubleValue();
                if ("marker".equals(n)) markerScale = ((Number) ((JSpinner) c).getValue()).doubleValue();
                if ("map".equals(n)) mapScale = ((Number) ((JSpinner) c).getValue()).doubleValue();
                if ("leg".equals(n)) separateLegend = ((JCheckBox) c).isSelected();
                if ("sep".equals(n) && editLp != null) {
                    boolean want = ((JCheckBox) c).isSelected();
                    if (want && !separateTexts) splitTexts(editLp);
                    else if (!want && separateTexts) removeTexts(editLp);
                }
            }
        }
        LayoutElement copyContent() {
            PlotFrame f = new PlotFrame(0, 0, 1, 1, key);
            f.lineScale = lineScale; f.markerScale = markerScale; f.mapScale = mapScale;
            f.zoom = zoom; f.panLon = panLon; f.panLat = panLat; f.separateLegend = separateLegend;
            return f;
        }
    }

    // ================================================================== editable key legend

    /** Legend with free entries, one per line: "#RRGGBB Label". */
    public static class KeyLegend extends LayoutElement {
        public static final String[] SYMBOLS = {"Line", "Line + HYSPLIT markers", "Box", "Circle"};
        public String title = "Legend";
        public String entries;
        public int symbol = 0;
        public double lineWidth = 2.2;
        public Font titleFont = new Font(Fonts.FAMILY, Font.BOLD, 11);
        public Font font = new Font(Fonts.FAMILY, Font.PLAIN, 10);
        public Color textColor = Color.BLACK;
        /** Colour bar across the width with the labels under it (journal style). */
        public boolean horizontal = false;

        public KeyLegend(double x, double y, double w, double h, String entries) {
            super(x, y, w, h); this.entries = entries; fill = Color.WHITE; border = true;
        }
        public String kind() { return "Legend"; }

        void drawContent(Graphics2D g, LayoutPanel lp) {
            clipTo(g, b);
            double x = b.x + 5, y = b.y + 5;
            g.setColor(textColor);
            if (!title.isEmpty()) {
                g.setFont(titleFont);
                g.drawString(title, (float) x, (float) (y + g.getFontMetrics().getAscent()));
                y += g.getFontMetrics().getHeight() + 3;
            }
            g.setFont(font);
            FontMetrics fm = g.getFontMetrics();
            if (horizontal) { drawBar(g, x, y, fm); return; }
            int idx = 0;
            for (String line : entries.split("\\n")) {
                line = line.trim();
                if (line.isEmpty()) continue;
                Color c = textColor;
                String label = line;
                if (line.startsWith("#") && line.length() >= 7) {
                    try { c = Color.decode(line.substring(0, 7)); label = line.substring(7).trim(); } catch (NumberFormatException ignored) { }
                }
                double mid = y + fm.getHeight() / 2.0;
                g.setColor(c);
                if (symbol <= 1) {
                    g.setStroke(new BasicStroke((float) lineWidth));
                    g.draw(new Line2D.Double(x, mid, x + 18, mid));
                    if (symbol == 1) ClusterPlotFrame.symbol(g, idx, x + 9, mid, 1.6 + lineWidth * 0.85);
                } else if (symbol == 2) g.fill(new Rectangle2D.Double(x + 3, mid - 5, 12, 10));
                else g.fill(new Ellipse2D.Double(x + 4, mid - 5, 10, 10));
                g.setColor(textColor);
                g.drawString(label, (float) (x + 24), (float) (y + fm.getAscent()));
                y += fm.getHeight() + 2;
                idx++;
            }
        }
        private void drawBar(Graphics2D g, double x, double y, FontMetrics fm) {
            List<Color> cols = new ArrayList<>();
            List<String> labels = new ArrayList<>();
            for (String line : entries.split("\\n")) {
                line = line.trim();
                if (line.isEmpty()) continue;
                Color c = textColor;
                String label = line;
                if (line.startsWith("#") && line.length() >= 7) {
                    try { c = Color.decode(line.substring(0, 7)); label = line.substring(7).trim(); } catch (NumberFormatException ignored) { }
                }
                cols.add(c);
                labels.add(label);
            }
            if (cols.isEmpty()) return;
            double w = b.width - 10, dx = w / cols.size(), bh = Math.max(4, fm.getHeight() * 0.75);
            for (int i = 0; i < cols.size(); i++) {
                g.setColor(cols.get(i));
                g.fill(new Rectangle2D.Double(x + i * dx, y, dx - 0.5, bh));
                g.setColor(textColor);
                double tw = fm.getStringBounds(labels.get(i), g).getWidth();
                g.drawString(labels.get(i), (float) (x + (i + 0.5) * dx - tw / 2), (float) (y + bh + 2 + fm.getAscent()));
            }
        }

        JPanel settingsPanel(LayoutPanel lp) {
            JPanel p = titled("Legend");
            JTextField ti = new JTextField(title, 20); ti.setName("title");
            JTextArea en = new JTextArea(entries, 6, 26);
            JScrollPane sp = new JScrollPane(en); sp.setName("entries");
            JComboBox<String> sy = new JComboBox<>(SYMBOLS); sy.setSelectedIndex(symbol); sy.setName("symbol");
            FontPanel tf = new FontPanel(titleFont, textColor); tf.setName("tfont");
            FontPanel lf = new FontPanel(font, textColor); lf.setName("lfont");
            row(p, "Title:", ti);
            row(p, "Entries (#RRGGBB Label):", sp);
            row(p, "Symbol:", sy);
            JCheckBox hz = new JCheckBox("Colour bar across (labels under the boxes)", horizontal); hz.setName("hz");
            row(p, "", hz);
            JSpinner lwS = new JSpinner(new SpinnerNumberModel(lineWidth, 0.3, 6.0, 0.1)); lwS.setName("lw");
            row(p, "Line width (pt):", lwS);
            row(p, "Title font:", tf);
            row(p, "Label font:", lf);
            return p;
        }
        void applySettings(JPanel p) {
            for (Component c : p.getComponents()) {
                String n = c.getName();
                if ("title".equals(n)) title = ((JTextField) c).getText();
                if ("entries".equals(n)) entries = ((JTextArea) ((JScrollPane) c).getViewport().getView()).getText();
                if ("symbol".equals(n)) symbol = ((JComboBox<?>) c).getSelectedIndex();
                if ("hz".equals(n)) horizontal = ((JCheckBox) c).isSelected();
                if ("lw".equals(n)) lineWidth = ((Number) ((JSpinner) c).getValue()).doubleValue();
                if ("tfont".equals(n)) { titleFont = ((FontPanel) c).font(); textColor = ((FontPanel) c).color.color; }
                if ("lfont".equals(n)) font = ((FontPanel) c).font();
            }
        }
        LayoutElement copyContent() {
            KeyLegend k = new KeyLegend(0, 0, 1, 1, entries);
            k.title = title; k.symbol = symbol; k.lineWidth = lineWidth; k.titleFont = titleFont; k.font = font; k.textColor = textColor;
            k.horizontal = horizontal;
            return k;
        }
    }
}
