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
import java.io.File;
import java.util.Locale;
import java.util.prefs.Preferences;
import javax.swing.*;

/** The "Inputs & Settings" page of the AQI & Transport Study: shows the saved settings, checks the entries and saves them. */
class StudyInputs extends JPanel {

    static final double[][] LIMITS = {{10, 20, 80}, {1, 1.5, 3}}, WEIGHTS = {{1, .72, .42, .05}, {1, .7, .42, .17}};     // study, TrajStat

    private final Preferences prefs;
    final JTextField aqi, back, backF, fwd, fwdF, daily, month, dateCol, valueCol, lat, lon, city, custom, hi, vhi, cell, seed, near, far;
    final JComboBox<String> order, quantity, dirBox, scheme, cm, wMode;
    final JCheckBox toAqi = new JCheckBox("convert to US AQI"), classes = new JCheckBox("CWT colour classes from the data");
    final JSpinner utc, k, md, md2, lag, reps, block;
    final JTextField[] wl = new JTextField[3], wv = new JTextField[4];
    final JButton studyW = new JButton("Study default"), trajstatW = new JButton("TrajStat default");
    private final JLabel unit = new JLabel();
    private String quantityNow;
    private int modeNow;
    private int y;

    StudyInputs(Preferences prefs, String defaultFile) {
        super(new GridBagLayout());
        this.prefs = prefs;
        StudyEngine.Settings s = settings(prefs);
        aqi = new JTextField(prefs.get("aqi", defaultFile), 48);
        back = new JTextField(prefs.get("back", ""), 48); backF = new JTextField(prefs.get("backF", "Backward"), 8);
        fwd = new JTextField(prefs.get("fwd", ""), 48); fwdF = new JTextField(prefs.get("fwdF", "Forward"), 8);
        daily = new JTextField(prefs.get("daily", ""), 48); month = new JTextField(prefs.get("month", ""), 48);
        dateCol = new JTextField(s.dateColumn, 9); valueCol = new JTextField(s.valueColumn, 9);
        String tip = "Column name in the first line of the file, or its number (1 = first). Empty = found automatically.";
        dateCol.setToolTipText(tip); valueCol.setToolTipText(tip);
        order = new JComboBox<>(new String[]{"AUTO", "DMY", "MDY", "YMD"});
        order.setSelectedItem(s.dateOrder);
        order.setToolTipText("<html>Order of dates such as 03/04/2024. AUTO finds it from days above 12.<br>DMY = day/month/year, MDY = month/day/year, YMD = only dates that start with the year.</html>");
        quantity = new JComboBox<>(Quantity.LIST);
        quantity.setEditable(true);
        quantity.setSelectedItem(s.quantity);
        quantity.setToolTipText("Choose from the list or write your own, for example Black carbon (ng/m\u00b3): the unit stands in brackets");
        toAqi.setSelected(s.toUsAqi);
        toAqi.setToolTipText("<html>Computes the US AQI from the daily mean of PM2.5 or PM10 in \u00b5g/m\u00b3 (EPA breakpoints of 2024)<br>and uses this AQI in the whole study.</html>");
        classes.setSelected(s.autoClasses);
        classes.setToolTipText("Figure 5: seven rounded class limits up to the highest value on the maps. Without this tick the limits are 25, 50, ... 200, which suit AQI.");
        hi = new JTextField(StudyFigures.fmt0(s.high), 5); vhi = new JTextField(StudyFigures.fmt0(s.veryHigh), 5);
        lat = new JTextField(String.valueOf(s.lat0), 8); lon = new JTextField(String.valueOf(s.lon0), 8);
        city = new JTextField(s.city, 12);
        city.setToolTipText("Receptor name shown in figure and table text");
        String[] dirItems = {"NW - northwest quadrant", "NE - northeast quadrant", "SE - southeast quadrant", "SW - southwest quadrant",
                "N - north half", "E - east half", "S - south half", "W - west half", "AUTO - quadrant with the highest CWT"};
        dirBox = new JComboBox<>(dirItems);
        for (String d : dirItems) if (d.startsWith(s.direction.toUpperCase(Locale.ROOT) + " ")) dirBox.setSelectedItem(d);
        dirBox.setToolTipText("<html>Sector tested by the within-month regression (position of each arrival at the hour set below).<br>"
                + "Quadrants split at the receptor's latitude and longitude. AUTO picks the quadrant from the CWT map of the same data,<br>"
                + "so its regression is exploratory; choose a fixed sector for a confirmatory test.</html>");
        utc = new JSpinner(new SpinnerNumberModel(s.utcOffset, -12, 14, 1));
        scheme = new JComboBox<>(new String[]{"Bangladesh 4 seasons: Winter DJF, Pre-monsoon MAM, Monsoon JJAS, Post-monsoon ON",
                "Bangladesh 3 seasons: Dry Nov-Feb, Pre-monsoon Mar-May, Wet Jun-Oct",
                "Northern Hemisphere: Winter DJF, Spring MAM, Summer JJA, Autumn SON",
                "Southern Hemisphere: Summer DJF, Autumn MAM, Winter JJA, Spring SON",
                "Custom: my own seasons (write them below)"});
        scheme.setSelectedIndex(Math.min(s.seasonScheme, scheme.getItemCount() - 1));
        custom = new JTextField(s.customSeasons, 48);
        custom.setToolTipText("<html>Name: months; Name: months; ...  (2 to 4 seasons, every month once)<br>"
                + "Months as numbers or names, lists or ranges: 12-2 = Dec to Feb, 6,7,8 = Jun to Aug.<br>"
                + "Example: Dry: Nov-Apr; Wet: May-Oct</html>");
        custom.setEnabled(scheme.getSelectedIndex() == StudyEngine.CUSTOM);
        scheme.addActionListener(ev -> custom.setEnabled(scheme.getSelectedIndex() == StudyEngine.CUSTOM));
        k = new JSpinner(new SpinnerNumberModel(s.clusters, 2, 10, 1));
        cm = new JComboBox<>(new String[]{"HYSPLIT method (same result as cluster.exe, about 1 min)", "Ward (cos-latitude, hourly positions)",
                "Run HYSPLIT's cluster.exe (very slow for thousands of tracks)"});
        cm.setSelectedIndex(s.clusterMethod);
        cell = new JTextField(String.valueOf(s.cell), 5);
        md = new JSpinner(new SpinnerNumberModel(s.minDays, 1, 50, 1)); md2 = new JSpinner(new SpinnerNumberModel(s.minDays2, 1, 100, 1));
        wMode = new JComboBox<>(new String[]{"Fixed endpoint counts", "Relative to the mean count (TrajStat style)"});
        wMode.setSelectedIndex(s.relativeWeights ? 1 : 0);
        for (int i = 0; i < 3; i++) wl[i] = new JTextField(StudyFigures.fmt0(s.weightLimits[i]), 4);
        for (int i = 0; i < 4; i++) wv[i] = new JTextField(StudyFigures.fmt0(s.weightValues[i]), 4);
        lag = new JSpinner(new SpinnerNumberModel(s.lag, 1, 240, 1));
        reps = new JSpinner(new SpinnerNumberModel(s.reps, 100, 20000, 500)); block = new JSpinner(new SpinnerNumberModel(s.block, 1, 31, 1));
        seed = new JTextField(String.valueOf(s.seed), 8);
        near = new JTextField(StudyFigures.fmt0(s.localKm), 5); far = new JTextField(StudyFigures.fmt0(s.farKm), 5);

        quantityNow = label();
        modeNow = wMode.getSelectedIndex();
        toAqi.setEnabled(new Quantity(quantityNow).pm() != 0);
        quantity.addActionListener(ev -> quantityChanged());
        toAqi.addActionListener(ev -> suggest());
        wMode.addActionListener(ev -> { if (wMode.getSelectedIndex() != modeNow) weights(wMode.getSelectedIndex()); });
        studyW.addActionListener(ev -> weights(0));
        trajstatW.addActionListener(ev -> weights(1));

        JButton fill = new JButton("Fill all from one folder...");
        fill.setToolTipText("Choose the study inputs folder (with 01-Trajectories, 02-Daily-Concentration, 03-Monthly-Concentration); the daily file is looked for there and one level up");
        fill.addActionListener(ev -> fillAll());
        row("Study files", fill, new JLabel("<html><font color=#555555>fills the five fields below from one folder</font></html>"));
        row("Daily values (CSV or text)", aqi, browse(aqi, false));
        row("Columns of this file", new JLabel("date"), dateCol, new JLabel("value"), valueCol, new JLabel("date order"), order, new JLabel("<html><font color=#555555>empty and AUTO = found automatically</font></html>"));
        row("Quantity", quantity, toAqi);
        row("Limits", new JLabel("high >"), hi, new JLabel("very high >"), vhi, classes);
        row("Backward trajectories", back, browse(back, true), new JLabel("only folders named"), backF);
        row("Forward trajectories", fwd, browse(fwd, true), new JLabel("only folders named"), fwdF);
        row("Daily 72 h cdump runs", daily, browse(daily, true));
        row("Whole-month cdump runs", month, browse(month, true));
        wide(new JLabel("<html><font color=#555555>Several folders can be separated with ;  Leave a field empty to skip the figures that need it. "
                + "Folder-name filters keep e.g. only the monthly Backward folders (and skip test or duplicate folders).</font></html>"));
        wide(new JSeparator());
        row("Receptor (lat, lon)", lat, lon, new JLabel("   local day = UTC +"), utc);
        row("Receptor name", city);
        row("Seasons", scheme);
        row("Custom seasons", custom);
        row("", new JLabel("<html><font color=#555555>Name: months; ...  e.g. Dry: Nov-Apr; Wet: May-Oct  (2-4 seasons, months 1-12 or Jan-Dec, 12-2 wraps the year)</font></html>"));
        row("Clusters per direction", k, new JLabel("   method"), cm);
        row("PSCF / CWT cell (deg)", cell, new JLabel("   min dates"), md, new JLabel("and"), md2);
        row("PSCF / CWT weights", wMode, studyW, trajstatW);
        row("", new JLabel("n >"), wl[2], new JLabel(":"), wv[0], new JLabel("   n >"), wl[1], new JLabel(":"), wv[1], new JLabel("   n >"), wl[0], new JLabel(":"), wv[2], new JLabel("   otherwise"), wv[3], unit);
        unit();
        row("Arrival sector", dirBox, new JLabel("   share at"), lag, new JLabel("h before arrival"));
        row("Block bootstrap", reps, new JLabel("replicates,"), block, new JLabel("-day blocks, seed"), seed);
        row("Dispersion distances (km)", near, new JLabel("local,"), far, new JLabel("far"));
    }

    private void row(String label, JComponent... comps) {
        GridBagConstraints g = at(0, 1);
        add(new JLabel(label), g);
        JPanel r = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        for (JComponent c : comps) r.add(c);
        g.gridx = 1; g.weightx = 1;
        add(r, g);
        y++;
    }

    private void wide(JComponent c) { add(c, at(0, 2)); y++; }

    private GridBagConstraints at(int x, int width) {
        return new GridBagConstraints(x, y, width, 1, 0, 0, GridBagConstraints.WEST, GridBagConstraints.HORIZONTAL, new Insets(2, 4, 2, 4), 0, 0);
    }

    String label() { Object o = quantity.getEditor().getItem(); return o == null ? "" : new Quantity(o.toString()).label(); }

    /** Another quantity: its limits (empty if there are none to suggest), and colour classes that fit it. */
    void quantityChanged() {
        if (label().equals(quantityNow)) return;
        quantityNow = label();
        boolean pm = new Quantity(quantityNow).pm() != 0;
        toAqi.setEnabled(pm);
        if (!pm) toAqi.setSelected(false);
        suggest();
    }

    private void suggest() {
        double[] l = Quantity.limits(toAqi.isSelected() ? "AQI" : quantityNow);
        hi.setText(l == null ? "" : StudyFigures.fmt0(l[0]));
        vhi.setText(l == null ? "" : StudyFigures.fmt0(l[1]));
        classes.setSelected(!toAqi.isSelected() && !new Quantity(quantityNow).isAqi());
    }

    private void unit() {
        unit.setText("<html><font color=#555555>&nbsp; n = hourly positions in the cell" + (modeNow == 1 ? "; limits x mean n of the occupied cells" : "") + "</font></html>");
    }

    private void weights(int mode) {
        modeNow = mode;
        wMode.setSelectedIndex(mode);
        unit();
        for (int i = 0; i < 3; i++) wl[i].setText(StudyFigures.fmt0(LIMITS[mode][i]));
        for (int i = 0; i < 4; i++) wv[i].setText(StudyFigures.fmt0(WEIGHTS[mode][i]));
    }

    private static double number(JTextField f, String what) {
        String t = f.getText().trim().replace(',', '.');
        double v;
        try { v = Double.parseDouble(t); } catch (NumberFormatException ex) { v = Double.NaN; }
        if (Double.isNaN(v) || Double.isInfinite(v)) throw new IllegalArgumentException(what + (t.isEmpty() ? " is empty: please write a number." : " is not a number: " + t));
        return v;
    }

    /** Saves every entry and returns null, or returns what is wrong and saves nothing. */
    String save() {
        quantityChanged();
        double la, lo, h, vh, c, ne, fa;
        long sd;
        double[] l = new double[3], w = new double[4];
        try {
            la = number(lat, "Receptor latitude"); lo = number(lon, "Receptor longitude");
            h = number(hi, "The high limit for " + quantityNow); vh = number(vhi, "The very high limit for " + quantityNow);
            c = number(cell, "PSCF / CWT cell"); sd = (long) number(seed, "The seed"); ne = number(near, "The local distance"); fa = number(far, "The far distance");
            for (int i = 0; i < 3; i++) l[i] = number(wl[i], "A limit of the PSCF / CWT weights");
            for (int i = 0; i < 4; i++) w[i] = number(wv[i], "A PSCF / CWT weight");
            if (scheme.getSelectedIndex() == StudyEngine.CUSTOM)
                try { StudyEngine.parseSeasons(custom.getText()); } catch (IllegalArgumentException ex) { return "Custom seasons: " + ex.getMessage(); }
        } catch (IllegalArgumentException ex) { return ex.getMessage(); }
        if (Math.abs(la) > 90 || Math.abs(lo) > 360) return "The receptor must be a latitude (-90 to 90) and a longitude (-180 to 180).";
        if (vh < h) return "The very high limit must not be below the high limit.";
        if (!(c > 0)) return "The PSCF / CWT cell must be above 0.";
        String bad = StudyEngine.weightError(wMode.getSelectedIndex() == 1, l, w);
        if (bad != null) return "PSCF / CWT weights: " + bad;

        prefs.put("aqi", aqi.getText().trim()); prefs.put("back", back.getText().trim()); prefs.put("backF", backF.getText().trim());
        prefs.put("fwd", fwd.getText().trim()); prefs.put("fwdF", fwdF.getText().trim());
        prefs.put("daily", daily.getText().trim()); prefs.put("month", month.getText().trim());
        prefs.put("dateCol", dateCol.getText().trim()); prefs.put("valueCol", valueCol.getText().trim()); prefs.put("dateOrder", (String) order.getSelectedItem());
        prefs.put("quantity", quantityNow); prefs.putBoolean("toAqi", toAqi.isSelected()); prefs.putBoolean("autoClasses", classes.isSelected());
        prefs.put("customSeasons", custom.getText().trim());
        prefs.putDouble("lat0", la); prefs.putDouble("lon0", lo);
        prefs.put("city", city.getText().trim()); prefs.put("dir", ((String) dirBox.getSelectedItem()).split(" ")[0]);
        prefs.putInt("utc", (Integer) utc.getValue()); prefs.putInt("scheme", scheme.getSelectedIndex()); prefs.putInt("k", (Integer) k.getValue()); prefs.putInt("cmethodW", cm.getSelectedIndex());
        prefs.putDouble("high", h); prefs.putDouble("vhigh", vh);
        prefs.putDouble("cell", c); prefs.putInt("md", (Integer) md.getValue()); prefs.putInt("md2", (Integer) md2.getValue());
        prefs.putBoolean("wRel", wMode.getSelectedIndex() == 1);
        for (int i = 0; i < 3; i++) prefs.putDouble("wL" + (i + 1), l[i]);
        for (int i = 0; i < 4; i++) prefs.putDouble("wV" + (i + 1), w[i]);
        prefs.putInt("lag", (Integer) lag.getValue()); prefs.putInt("reps", (Integer) reps.getValue()); prefs.putInt("block", (Integer) block.getValue());
        prefs.putLong("seed", sd);
        prefs.putDouble("near", ne); prefs.putDouble("far", fa);
        return null;
    }

    static StudyEngine.Settings settings(Preferences prefs) {
        StudyEngine.Settings s = new StudyEngine.Settings();
        s.lat0 = prefs.getDouble("lat0", s.lat0); s.lon0 = prefs.getDouble("lon0", s.lon0);
        s.utcOffset = prefs.getInt("utc", s.utcOffset); s.seasonScheme = prefs.getInt("scheme", s.seasonScheme);
        s.city = prefs.get("city", s.city); s.customSeasons = prefs.get("customSeasons", s.customSeasons); s.direction = prefs.get("dir", s.direction);
        s.dateColumn = prefs.get("dateCol", s.dateColumn); s.valueColumn = prefs.get("valueCol", s.valueColumn); s.dateOrder = prefs.get("dateOrder", s.dateOrder);
        s.quantity = prefs.get("quantity", s.quantity); s.toUsAqi = prefs.getBoolean("toAqi", s.toUsAqi); s.autoClasses = prefs.getBoolean("autoClasses", s.autoClasses);
        s.clusters = prefs.getInt("k", s.clusters); s.clusterMethod = prefs.getInt("cmethodW", s.clusterMethod); s.high = prefs.getDouble("high", s.high); s.veryHigh = prefs.getDouble("vhigh", s.veryHigh);
        s.cell = prefs.getDouble("cell", s.cell); s.minDays = prefs.getInt("md", s.minDays); s.minDays2 = prefs.getInt("md2", s.minDays2);
        s.relativeWeights = prefs.getBoolean("wRel", s.relativeWeights);
        for (int i = 0; i < 3; i++) s.weightLimits[i] = prefs.getDouble("wL" + (i + 1), s.weightLimits[i]);
        for (int i = 0; i < 4; i++) s.weightValues[i] = prefs.getDouble("wV" + (i + 1), s.weightValues[i]);
        s.lag = prefs.getInt("lag", s.lag); s.reps = prefs.getInt("reps", s.reps); s.block = prefs.getInt("block", s.block);
        s.seed = prefs.getLong("seed", s.seed); s.localKm = prefs.getDouble("near", s.localKm); s.farKm = prefs.getDouble("far", s.farKm);
        return s;
    }

    private void fillAll() {
        JFileChooser fc = new JFileChooser(back.getText().isEmpty() ? null : new File(back.getText().split(";")[0]).getParentFile());
        fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        fc.setDialogTitle("Folder with the study files");
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        String[] f = StudyFrame.fillFromFolder(fc.getSelectedFile(), label());
        if (f[0] != null) aqi.setText(f[0]);
        if (f[1] != null) { back.setText(f[1]); backF.setText("Backward"); }
        if (f[2] != null) { fwd.setText(f[2]); fwdF.setText("Forward"); }
        if (f[3] != null) daily.setText(f[3]);
        if (f[4] != null) month.setText(f[4]);
        double[] at = StudyFrame.startPoint(f[1] != null ? f[1] : f[2]);
        boolean moved = false;
        try { moved = at != null && SeasonalReport.haversineKm(at[0], at[1], Double.parseDouble(lat.getText().trim()), Double.parseDouble(lon.getText().trim())) > 25; }
        catch (NumberFormatException ex) { moved = at != null; }
        if (moved) {
            lat.setText(String.valueOf(at[0])); lon.setText(String.valueOf(at[1]));
            JOptionPane.showMessageDialog(this, "The receptor was set to " + at[0] + ", " + at[1] + ", where these trajectories start.\nPlease check the receptor name and the UTC offset of the local day too.", "Fill all", JOptionPane.INFORMATION_MESSAGE);
        }
        StringBuilder miss = new StringBuilder();
        String[] what = {"file with the daily values", "backward trajectories", "forward trajectories", "daily cdump runs", "whole-month cdump runs"};
        for (int i = 0; i < 5; i++) if (f[i] == null) miss.append("\n  - ").append(what[i]);
        if (miss.length() > 0) JOptionPane.showMessageDialog(this, "Not found, please choose by hand:" + miss, "Fill all", JOptionPane.INFORMATION_MESSAGE);
    }

    private JButton browse(JTextField f, boolean dir) {
        JButton b = new JButton("...");
        b.addActionListener(e -> {
            JFileChooser fc = new JFileChooser(f.getText().isEmpty() ? null : new File(f.getText().split(";")[0]).getParentFile());
            fc.setFileSelectionMode(dir ? JFileChooser.DIRECTORIES_ONLY : JFileChooser.FILES_ONLY);
            fc.setMultiSelectionEnabled(dir);
            if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
            if (dir) {
                StringBuilder s = new StringBuilder();
                for (File x : fc.getSelectedFiles()) { if (s.length() > 0) s.append(';'); s.append(x.getPath()); }
                f.setText(s.toString());
            } else f.setText(fc.getSelectedFile().getPath());
        });
        return b;
    }
}
