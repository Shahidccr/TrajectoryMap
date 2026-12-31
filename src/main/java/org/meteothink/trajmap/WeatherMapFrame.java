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
 * Weather map: a shaded field (e.g. geopotential height at 850 hPa) with wind vectors,
 * read from NetCDF or GRIB through MeteoInfo's NetCDF-Java, optionally with the
 * trajectories drawn on top.
 */
public class WeatherMapFrame extends JFrame {

    private final TdumpParser.TdumpData traj;     // may be null
    private MetFieldReader reader;
    private MetFieldReader.Slice shade, uS, vS;
    private String shadeUnits = "";
    private String title1 = "", title2 = "";

    private final JLabel fileLabel = new JLabel("No file opened");
    private final JComboBox<MetFieldReader.Field> fieldBox = new JComboBox<>();
    private final JComboBox<String> levelBox = new JComboBox<>(), timeBox = new JComboBox<>();
    private final JComboBox<Object> uBox = new JComboBox<>(), vBox = new JComboBox<>();
    private final JCheckBox windBox = new JCheckBox("Wind vectors", true);
    private final JCheckBox trajBox = new JCheckBox("Show trajectories", true);
    private final JCheckBox convBox = new JCheckBox("Convert units (gpm→dam, K→°C, Pa→hPa)", true);
    private final JComboBox<String> paletteBox = new JComboBox<>(MapStyle.PALETTES.keySet().toArray(new String[0]));
    private final JCheckBox reverseBox = new JCheckBox("Reverse colours");
    private final JSpinner spacingSpin = new JSpinner(new SpinnerNumberModel(28, 12, 80, 2));
    private final JComboBox<String> arrowColorBox = new JComboBox<>(new String[]{"White", "Black"});
    private final JTextField minLon = new JTextField(6), maxLon = new JTextField(6), minLat = new JTextField(6), maxLat = new JTextField(6);
    private final ClusterPlotFrame.Plot plot;
    private boolean updating = false;

    public WeatherMapFrame(Window owner, TdumpParser.TdumpData trajectories) {
        super("Weather Map (shaded field + wind)");
        this.traj = trajectories;
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setSize(1250, 820);
        setLocationRelativeTo(owner);
        plot = new ClusterPlotFrame.Plot() { void draw(Graphics2D g, int w, int h) { drawMap(g, w, h); } };
        add(plot, BorderLayout.CENTER);
        add(controls(), BorderLayout.WEST);
        trajBox.setEnabled(traj != null);
        trajBox.setSelected(traj != null);
        paletteBox.setSelectedItem("Rainbow (Jet)");
        if (traj != null && !traj.trajectories.isEmpty()) fitToTrajectories(); else setExtent(60, 110, 5, 40);
    }

    // ================================================================== controls

    private JPanel controls() {
        JPanel p = new JPanel(new GridBagLayout());
        p.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        p.setPreferredSize(new Dimension(330, 0));
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0; c.gridwidth = 2; c.fill = GridBagConstraints.HORIZONTAL; c.weightx = 1; c.insets = new Insets(2, 0, 2, 0);
        int y = 0;
        JButton open = new JButton("Open weather data (NetCDF / GRIB)...");
        open.setFont(open.getFont().deriveFont(Font.BOLD));
        open.addActionListener(e -> openFile());
        c.gridy = y++; p.add(open, c);
        fileLabel.setForeground(new Color(80, 80, 80));
        c.gridy = y++; p.add(fileLabel, c);

        fieldBox.setRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean s, boolean f) {
                super.getListCellRendererComponent(l, v, i, s, f);
                if (v instanceof MetFieldReader.Field) setToolTipText(v.toString());
                return this;
            }
        });
        c.gridy = y++; p.add(sep("Shaded field"), c);
        c.gridy = y++; p.add(fieldBox, c);
        c.gridy = y++; p.add(row("Level:", levelBox), c);
        c.gridy = y++; p.add(row("Time:", timeBox), c);
        c.gridy = y++; p.add(convBox, c);
        c.gridy = y++; p.add(row("Colours:", paletteBox), c);
        c.gridy = y++; p.add(reverseBox, c);

        c.gridy = y++; p.add(sep("Wind"), c);
        c.gridy = y++; p.add(windBox, c);
        c.gridy = y++; p.add(row("U:", uBox), c);
        c.gridy = y++; p.add(row("V:", vBox), c);
        c.gridy = y++; p.add(row("Arrow spacing (px):", spacingSpin), c);
        c.gridy = y++; p.add(row("Arrow colour:", arrowColorBox), c);

        c.gridy = y++; p.add(sep("Map area"), c);
        JPanel ext = new JPanel(new GridLayout(2, 4, 3, 3));
        ext.add(new JLabel("Lon from")); ext.add(minLon); ext.add(new JLabel("to")); ext.add(maxLon);
        ext.add(new JLabel("Lat from")); ext.add(minLat); ext.add(new JLabel("to")); ext.add(maxLat);
        c.gridy = y++; p.add(ext, c);
        JPanel eb = new JPanel(new GridLayout(1, 3, 3, 3));
        JButton apply = new JButton("Apply"), fitT = new JButton("Trajectories"), fitD = new JButton("Whole data");
        apply.addActionListener(e -> plot.repaint());
        fitT.addActionListener(e -> { fitToTrajectories(); plot.repaint(); });
        fitT.setEnabled(traj != null);
        fitD.addActionListener(e -> { if (shade != null) setExtent(min(shade.lon), max(shade.lon), min(shade.lat), max(shade.lat)); plot.repaint(); });
        eb.add(apply); eb.add(fitT); eb.add(fitD);
        c.gridy = y++; p.add(eb, c);
        c.gridy = y++; p.add(trajBox, c);

        JButton save = new JButton("Save PNG...");
        save.addActionListener(e -> save());
        c.gridy = y++; c.insets = new Insets(10, 0, 2, 0); p.add(save, c);
        c.gridy = y; c.weighty = 1; p.add(new JLabel(" "), c);

        fieldBox.addActionListener(e -> { if (!updating) fieldChanged(); });
        levelBox.addActionListener(e -> { if (!updating) loadData(); });
        timeBox.addActionListener(e -> { if (!updating) loadData(); });
        uBox.addActionListener(e -> { if (!updating) loadData(); });
        vBox.addActionListener(e -> { if (!updating) loadData(); });
        for (JCheckBox b : new JCheckBox[]{windBox, trajBox, reverseBox}) b.addActionListener(e -> plot.repaint());
        convBox.addActionListener(e -> { if (!updating) loadData(); });
        paletteBox.addActionListener(e -> plot.repaint());
        arrowColorBox.addActionListener(e -> plot.repaint());
        spacingSpin.addChangeListener(e -> plot.repaint());
        return p;
    }

    private static JComponent sep(String t) {
        JLabel l = new JLabel(t);
        l.setFont(l.getFont().deriveFont(Font.BOLD));
        l.setBorder(BorderFactory.createEmptyBorder(8, 0, 0, 0));
        return l;
    }

    private static JPanel row(String label, JComponent c) {
        JPanel p = new JPanel(new BorderLayout(4, 0));
        p.add(new JLabel(label), BorderLayout.WEST);
        p.add(c, BorderLayout.CENTER);
        return p;
    }

    private void setExtent(double a, double b, double c, double d) {
        minLon.setText(fmt(a)); maxLon.setText(fmt(b)); minLat.setText(fmt(c)); maxLat.setText(fmt(d));
    }

    private void fitToTrajectories() {
        double a = 1e9, b = -1e9, c = 1e9, d = -1e9;
        for (TdumpParser.Trajectory t : traj.trajectories)
            for (TdumpParser.TrajectoryPoint p : t.points) {
                a = Math.min(a, p.lon); b = Math.max(b, p.lon); c = Math.min(c, p.lat); d = Math.max(d, p.lat);
            }
        double pad = Math.max(b - a, d - c) * 0.35 + 3;
        setExtent(Math.floor(a - pad), Math.ceil(b + pad), Math.max(-90, Math.floor(c - pad)), Math.min(90, Math.ceil(d + pad)));
    }

    private static String fmt(double v) { return v == Math.rint(v) ? String.valueOf((long) v) : String.format(Locale.ROOT, "%.2f", v); }
    private static double min(double[] x) { double m = Double.MAX_VALUE; for (double v : x) m = Math.min(m, v); return m; }
    private static double max(double[] x) { double m = -Double.MAX_VALUE; for (double v : x) m = Math.max(m, v); return m; }

    // ================================================================== data

    private void openFile() {
        if (!MetFieldReader.available()) {
            JOptionPane.showMessageDialog(this, "The NetCDF library (cdm-core) was not found.\n"
                    + "Use the portable edition of TrajectoryMap, or run the plugin inside MeteoInfoMap.", "Weather Map", JOptionPane.ERROR_MESSAGE);
            return;
        }
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle("Open weather data");
        fc.addChoosableFileFilter(new FileNameExtensionFilter("NetCDF (*.nc, *.nc4, *.cdf)", "nc", "nc4", "cdf", "netcdf"));
        fc.addChoosableFileFilter(new FileNameExtensionFilter("GRIB (*.grb, *.grb2, *.grib, *.grib2)", "grb", "grb2", "grib", "grib2"));
        fc.setAcceptAllFileFilterUsed(true);
        fc.setFileFilter(fc.getAcceptAllFileFilter());
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        load(fc.getSelectedFile());
    }

    /** Open a file and pick sensible defaults (geopotential height near 850 hPa, matching winds). */
    public void load(File f) {
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        try {
            if (reader != null) reader.close();
            reader = MetFieldReader.open(f.getAbsolutePath());
            fileLabel.setText(f.getName() + "  (" + reader.fields.size() + " fields)");
            updating = true;
            fieldBox.removeAllItems();
            uBox.removeAllItems(); vBox.removeAllItems();
            uBox.addItem("(none)"); vBox.addItem("(none)");
            for (MetFieldReader.Field x : reader.fields) { fieldBox.addItem(x); uBox.addItem(x); vBox.addItem(x); }
            MetFieldReader.Field def = pick(new String[]{"geopotential_height_isobaric", "hgt", "geopotential_height", "z", "gh",
                    "geopotential"}, true);
            fieldBox.setSelectedItem(def != null ? def : reader.fields.get(0));
            MetFieldReader.Field u = pick(new String[]{"u-component_of_wind_isobaric", "uwnd", "u", "ugrd", "u-component_of_wind"}, false);
            MetFieldReader.Field v = pick(new String[]{"v-component_of_wind_isobaric", "vwnd", "v", "vgrd", "v-component_of_wind"}, false);
            uBox.setSelectedItem(u != null ? u : "(none)");
            vBox.setSelectedItem(v != null ? v : "(none)");
            updating = false;
            fieldChanged();
        } catch (Exception ex) {
            updating = false;
            String msg = ex.getMessage() == null ? ex.toString() : ex.getMessage();
            boolean proto = false;
            for (Throwable t = ex; t != null && !proto; t = t.getCause())
                proto = String.valueOf(t).contains("Protobuf") || String.valueOf(t).contains("protobuf");
            if (proto) {
                msg = "MeteoInfo's GRIB reader cannot start because lib\\protobuf-java-4.35.1.jar is older than the\n"
                        + "version its GRIB library needs (4.36.1). NetCDF files work. Replace that jar with\n"
                        + "protobuf-java-4.36.1.jar to read GRIB.";
            }
            JOptionPane.showMessageDialog(this, "Could not open " + f.getName() + ":\n" + msg, "Weather Map", JOptionPane.ERROR_MESSAGE);
        } finally {
            setCursor(Cursor.getDefaultCursor());
        }
    }

    /** First field whose name matches one of the candidates (exact, then contains); prefer fields with pressure levels. */
    private MetFieldReader.Field pick(String[] names, boolean anyLevel) {
        for (String n : names)
            for (MetFieldReader.Field f : reader.fields)
                if (f.name.equalsIgnoreCase(n)) return f;
        for (String n : names)
            for (MetFieldReader.Field f : reader.fields)
                if (f.name.toLowerCase(Locale.ROOT).contains(n.toLowerCase(Locale.ROOT)) && "hPa".equals(f.levelUnits)) return f;
        return null;
    }

    private void fieldChanged() {
        MetFieldReader.Field f = (MetFieldReader.Field) fieldBox.getSelectedItem();
        if (f == null) return;
        updating = true;
        levelBox.removeAllItems();
        if (f.levels != null) for (double l : f.levels) levelBox.addItem(fmt(l) + (f.levelUnits.isEmpty() ? "" : " " + f.levelUnits));
        else levelBox.addItem("(single level)");
        if (f.levels != null && "hPa".equals(f.levelUnits)) levelBox.setSelectedIndex(MetFieldReader.nearestLevel(f, 850));
        timeBox.removeAllItems();
        if (f.times != null) for (int i = 0; i < f.times.length; i++) {
            String t = MetFieldReader.timeLabel(f.times[i]);
            timeBox.addItem(t.isEmpty() ? "step " + (i + 1) : t);
        } else timeBox.addItem("(single time)");
        timeBox.setSelectedIndex(nearestTime(f));
        updating = false;
        loadData();
    }

    /** Time step closest to the trajectories' arrival time, when known. */
    private int nearestTime(MetFieldReader.Field f) {
        if (f.times == null || traj == null || traj.trajectories.isEmpty()) return 0;
        TdumpParser.Trajectory t = traj.trajectories.get(0);
        double want = TdumpParser.epochHours(t.startYear, t.startMonth, t.startDay, t.startHour, 0);
        if (Double.isNaN(want)) return 0;
        int best = 0;
        for (int i = 0; i < f.times.length; i++)
            if (!Double.isNaN(f.times[i]) && Math.abs(f.times[i] - want) < Math.abs(f.times[best] - want)) best = i;
        return best;
    }

    private void loadData() {
        MetFieldReader.Field f = (MetFieldReader.Field) fieldBox.getSelectedItem();
        if (f == null || reader == null) return;
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        try {
            int li = Math.max(0, levelBox.getSelectedIndex()), ti = Math.max(0, timeBox.getSelectedIndex());
            shade = reader.read(f, li, ti);
            shadeUnits = convert(shade, f);
            String lev = f.levels != null ? fmt(f.levels[li]) + " " + f.levelUnits : "";
            String time = f.times != null ? MetFieldReader.timeLabel(f.times[ti]) : "";
            title1 = (f.longName != null && !f.longName.isEmpty() ? f.longName : f.name) + (lev.isEmpty() ? "" : "  at " + lev);
            title2 = time;
            uS = vS = null;
            if (uBox.getSelectedItem() instanceof MetFieldReader.Field && vBox.getSelectedItem() instanceof MetFieldReader.Field) {
                MetFieldReader.Field uf = (MetFieldReader.Field) uBox.getSelectedItem(), vf = (MetFieldReader.Field) vBox.getSelectedItem();
                double lv = f.levels != null ? f.levels[li] : Double.NaN;
                int ul = Double.isNaN(lv) ? 0 : MetFieldReader.nearestLevel(uf, lv), vl = Double.isNaN(lv) ? 0 : MetFieldReader.nearestLevel(vf, lv);
                int ut = sameTime(uf, f, ti), vt = sameTime(vf, f, ti);
                uS = reader.read(uf, ul, ut);
                vS = reader.read(vf, vl, vt);
                if (uf.levels != null && !Double.isNaN(lv) && Math.abs(uf.levels[ul] - lv) > 1e-6) title1 += "   (wind at " + fmt(uf.levels[ul]) + " " + uf.levelUnits + ")";
            }
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Read error: " + ex.getMessage(), "Weather Map", JOptionPane.ERROR_MESSAGE);
        } finally {
            setCursor(Cursor.getDefaultCursor());
        }
        plot.repaint();
    }

    private static int sameTime(MetFieldReader.Field g, MetFieldReader.Field f, int ti) {
        if (g.times == null || f.times == null) return 0;
        double want = f.times[Math.min(ti, f.times.length - 1)];
        int best = 0;
        for (int i = 0; i < g.times.length; i++) if (Math.abs(g.times[i] - want) < Math.abs(g.times[best] - want)) best = i;
        return best;
    }

    /** Convert for display: geopotential height to dam, geopotential (m2 s-2) to dam, K to degC, Pa to hPa. */
    private String convert(MetFieldReader.Slice s, MetFieldReader.Field f) {
        String u = f.units == null ? "" : f.units.trim();
        String ul = u.toLowerCase(Locale.ROOT).replace(" ", "");
        String n = (f.name + " " + (f.longName == null ? "" : f.longName)).toLowerCase(Locale.ROOT);
        if (ul.equals("degc") || ul.equals("celsius") || ul.equals("deg_c")) u = "\u00B0C";
        if (!convBox.isSelected()) return u;
        double mul = 1, add = 0;
        String out = u;
        if ((ul.equals("gpm") || ((ul.equals("m") || ul.equals("meters")) && (n.contains("geopot") || n.contains("hgt"))))) { mul = 0.1; out = "dam"; }
        else if ((ul.equals("m**2s**-2") || ul.equals("m2s-2") || ul.equals("m^2/s^2") || ul.equals("m2/s2")) && n.contains("geopot")) { mul = 1 / 98.0665; out = "dam"; }
        else if (ul.equals("k") || ul.equals("degk") || ul.equals("kelvin")) { add = -273.15; out = "°C"; }
        else if (ul.equals("pa") && (n.contains("press") || n.contains("mslp") || n.contains("prmsl"))) { mul = 0.01; out = "hPa"; }
        if (mul != 1 || add != 0) {
            for (double[] r : s.v) for (int j = 0; j < r.length; j++) if (!Double.isNaN(r[j])) r[j] = r[j] * mul + add;
            s.range();
        }
        return out;
    }

    // ================================================================== drawing

    void drawMap(Graphics2D g, int w, int h) {
        double a, b, c, d;
        try {
            a = Double.parseDouble(minLon.getText().trim()); b = Double.parseDouble(maxLon.getText().trim());
            c = Double.parseDouble(minLat.getText().trim()); d = Double.parseDouble(maxLat.getText().trim());
        } catch (NumberFormatException e) { a = 60; b = 110; c = 5; d = 40; }
        if (b <= a || d <= c) { a = 60; b = 110; c = 5; d = 40; }

        g.setColor(Color.BLACK);
        g.setFont(new Font(Fonts.FAMILY, Font.BOLD, 14));
        g.drawString(shade == null ? "Open a NetCDF or GRIB file to draw a weather map" : title1, 60, 24);
        g.setFont(new Font(Fonts.FAMILY, Font.PLAIN, 12));
        if (shade != null) g.drawString(title2 + (windBox.isSelected() && uS != null ? "   ·   arrows: wind" : ""), 60, 42);

        Rectangle2D mapR = new Rectangle2D.Double(60, 56, w - 160, h - 56 - 40);
        // MapBox adds a small pad; remove it so the map shows the requested area
        ClusterPlotFrame.MapBox m;
        double pad = Math.max(b - a, d - c) * 0.08 + 0.5;
        m = new ClusterPlotFrame.MapBox(a + pad, b - pad, c + pad, d - pad, mapR);

        double lo = shade != null ? shade.vmin : 0, hi = shade != null ? shade.vmax : 1;
        if (shade != null) {
            // colour range from the values inside the visible area
            double vlo = Double.MAX_VALUE, vhi = -Double.MAX_VALUE;
            for (int i = 0; i <= 60; i++) for (int j = 0; j <= 60; j++) {
                double v = shade.at(m.minLon + (m.maxLon - m.minLon) * j / 60.0, m.minLat + (m.maxLat - m.minLat) * i / 60.0);
                if (!Double.isNaN(v)) { vlo = Math.min(vlo, v); vhi = Math.max(vhi, v); }
            }
            if (vlo < vhi) { lo = vlo; hi = vhi; }
        }
        final double LO = lo, HI = hi;
        final ClusterPlotFrame.MapBox M = m;
        ClusterPlotFrame.drawBaseMap(g, m, true, gg -> { if (shade != null) shadeField(gg, M, LO, HI); });

        Shape clip = g.getClip();
        g.clip(mapR);
        if (shade != null && windBox.isSelected() && uS != null && vS != null) drawWind(g, m);
        if (traj != null && trajBox.isSelected()) drawTrajectories(g, m);
        g.setClip(clip);
        if (shade != null) colorBar(g, new Rectangle2D.Double(mapR.getMaxX() + 22, mapR.getY() + 10, 16, mapR.getHeight() - 20), lo, hi);
    }

    private Color[] ramp() {
        return MapStyle.PALETTES.getOrDefault((String) paletteBox.getSelectedItem(), MapStyle.PALETTES.get("Rainbow (Jet)"));
    }

    private void shadeField(Graphics2D g, ClusterPlotFrame.MapBox m, double lo, double hi) {
        Rectangle2D r = m.r;
        double scale = Math.max(1.0, Math.min(3.0, Math.abs(g.getTransform().getScaleX())));
        int iw = (int) Math.ceil(r.getWidth() * scale), ih = (int) Math.ceil(r.getHeight() * scale);
        BufferedImage img = new BufferedImage(iw, ih, BufferedImage.TYPE_INT_ARGB);
        int[] px = new int[iw * ih];
        Color[] ramp = ramp();
        boolean rev = reverseBox.isSelected();
        int[] lut = new int[512];
        for (int i = 0; i < lut.length; i++) lut[i] = MapStyle.rampColor(ramp, i / 511.0, rev, 0).getRGB();
        double span = hi - lo == 0 ? 1 : hi - lo;
        for (int y = 0; y < ih; y++) {
            double lat = m.maxLat - (y + 0.5) / ih * (m.maxLat - m.minLat);
            for (int x = 0; x < iw; x++) {
                double lon = m.minLon + (x + 0.5) / iw * (m.maxLon - m.minLon);
                double v = shade.at(lon, lat);
                if (Double.isNaN(v)) continue;
                double t = Math.max(0, Math.min(1, (v - lo) / span));
                px[y * iw + x] = lut[(int) Math.round(t * 511)];
            }
        }
        img.setRGB(0, 0, iw, ih, px, 0, iw);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(img, (int) Math.round(r.getX()), (int) Math.round(r.getY()), (int) Math.round(r.getWidth()), (int) Math.round(r.getHeight()), null);
    }

    private void drawWind(Graphics2D g, ClusterPlotFrame.MapBox m) {
        int sp = (Integer) spacingSpin.getValue();
        Rectangle2D r = m.r;
        // arrow scale: 90th percentile speed in view -> 0.9 * spacing
        List<Double> speeds = new ArrayList<>();
        for (double y = r.getMinY() + sp / 2.0; y < r.getMaxY(); y += sp)
            for (double x = r.getMinX() + sp / 2.0; x < r.getMaxX(); x += sp) {
                double lon = m.minLon + (x - r.getMinX()) / r.getWidth() * (m.maxLon - m.minLon);
                double lat = m.maxLat - (y - r.getMinY()) / r.getHeight() * (m.maxLat - m.minLat);
                double u = uS.at(lon, lat), v = vS.at(lon, lat);
                if (!Double.isNaN(u) && !Double.isNaN(v)) speeds.add(Math.hypot(u, v));
            }
        if (speeds.isEmpty()) return;
        Collections.sort(speeds);
        double ref = speeds.get((int) (speeds.size() * 0.9));
        double refNice = Trajectory3DFrame.niceStep(Math.max(1, ref));
        double pxPer = 0.9 * sp / Math.max(1e-6, ref);
        Color col = arrowColorBox.getSelectedIndex() == 0 ? Color.WHITE : Color.BLACK;
        g.setColor(col);
        g.setStroke(new BasicStroke(1.1f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        for (double y = r.getMinY() + sp / 2.0; y < r.getMaxY(); y += sp)
            for (double x = r.getMinX() + sp / 2.0; x < r.getMaxX(); x += sp) {
                double lon = m.minLon + (x - r.getMinX()) / r.getWidth() * (m.maxLon - m.minLon);
                double lat = m.maxLat - (y - r.getMinY()) / r.getHeight() * (m.maxLat - m.minLat);
                double u = uS.at(lon, lat), v = vS.at(lon, lat);
                if (Double.isNaN(u) || Double.isNaN(v)) continue;
                arrow(g, x, y, u * pxPer, -v * pxPer);
            }
        // reference arrow
        double len = refNice * pxPer;
        double bx = r.getMaxX() - len - 70, by = r.getMaxY() - 14;
        g.setColor(new Color(255, 255, 255, 220));
        g.fill(new Rectangle2D.Double(bx - 8, by - 14, len + 74, 24));
        g.setColor(Color.BLACK);
        arrow(g, bx, by, len, 0);
        g.setFont(new Font(Fonts.FAMILY, Font.PLAIN, 11));
        g.drawString(fmt(refNice) + " m/s", (float) (bx + len + 6), (float) (by + 4));
    }

    private static void arrow(Graphics2D g, double x, double y, double dx, double dy) {
        double L = Math.hypot(dx, dy);
        if (L < 1.5) return;
        double x2 = x + dx, y2 = y + dy;
        g.draw(new Line2D.Double(x, y, x2, y2));
        double hl = Math.min(6, Math.max(3, L * 0.3)), ang = Math.atan2(dy, dx);
        Path2D head = new Path2D.Double();
        head.moveTo(x2, y2);
        head.lineTo(x2 - hl * Math.cos(ang - 0.45), y2 - hl * Math.sin(ang - 0.45));
        head.lineTo(x2 - hl * Math.cos(ang + 0.45), y2 - hl * Math.sin(ang + 0.45));
        head.closePath();
        g.fill(head);
    }

    private void drawTrajectories(Graphics2D g, ClusterPlotFrame.MapBox m) {
        LinkedHashMap<String, double[]> src = new LinkedHashMap<>();
        for (int k = 0; k < traj.trajectories.size(); k++) {
            TdumpParser.Trajectory t = traj.trajectories.get(k);
            Color col = ClusterPlotFrame.COLORS[k % ClusterPlotFrame.COLORS.length];
            Path2D.Double p = new Path2D.Double();
            for (int j = 0; j < t.points.size(); j++) {
                TdumpParser.TrajectoryPoint q = t.points.get(j);
                if (j == 0) p.moveTo(m.x(q.lon), m.y(q.lat)); else p.lineTo(m.x(q.lon), m.y(q.lat));
            }
            g.setColor(Color.WHITE);
            g.setStroke(new BasicStroke(4.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(p);
            g.setColor(col);
            g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(p);
            src.putIfAbsent(String.format(Locale.ROOT, "%.3f,%.3f", t.startLat, t.startLon), new double[]{t.startLat, t.startLon});
        }
        for (double[] s : src.values()) {
            Shape st = ClusterPlotFrame.star(m.x(s[1]), m.y(s[0]), 8);
            g.setColor(Color.WHITE); g.setStroke(new BasicStroke(2f)); g.draw(st);
            g.setColor(Color.BLACK); g.fill(st);
        }
    }

    private void colorBar(Graphics2D g, Rectangle2D r, double lo, double hi) {
        Color[] ramp = ramp();
        boolean rev = reverseBox.isSelected();
        for (int i = 0; i < (int) r.getHeight(); i++) {
            g.setColor(MapStyle.rampColor(ramp, 1 - i / r.getHeight(), rev, 0));
            g.fill(new Rectangle2D.Double(r.getX(), r.getY() + i, r.getWidth(), 1.5));
        }
        g.setColor(Color.BLACK);
        g.setStroke(new BasicStroke(0.8f));
        g.draw(r);
        g.setFont(new Font(Fonts.FAMILY, Font.PLAIN, 10));
        double st = Trajectory3DFrame.niceStep((hi - lo) / 8);
        for (double v = Math.ceil(lo / st) * st; v <= hi + 1e-9; v += st) {
            double y = r.getMaxY() - (v - lo) / (hi - lo) * r.getHeight();
            g.draw(new Line2D.Double(r.getMaxX(), y, r.getMaxX() + 3, y));
            g.drawString(st >= 1 ? String.format(Locale.ROOT, "%.0f", v) : String.format(Locale.ROOT, "%.2f", v), (float) (r.getMaxX() + 5), (float) (y + 4));
        }
        g.setFont(new Font(Fonts.FAMILY, Font.BOLD, 11));
        g.drawString(shadeUnits, (float) r.getX() - 4, (float) (r.getMaxY() + 18));
    }

    private void save() {
        JFileChooser fc = new JFileChooser();
        fc.setFileFilter(new FileNameExtensionFilter("PNG Image", "png"));
        fc.setSelectedFile(new File("weather_map.png"));
        File f = Dialogs.save(fc, this, "png");
        if (f == null) return;
        try {
            ImageIO.write(plot.render(3.0), "png", f);
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Error: " + ex.getMessage());
        }
    }

    @Override public void dispose() {
        if (reader != null) reader.close();
        super.dispose();
    }
}
