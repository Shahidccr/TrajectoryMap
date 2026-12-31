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
import java.util.Locale;

/**
 * Grid control: analysis grid (cell size, extent), weight function W(n_ij),
 * PSCF criterion, grid display (smooth / cells) and map display (extent, scale, grid lines).
 */
public class GridSettingsDialog extends JDialog {

    private final MapPanel map;
    private final TdumpParser.TdumpData data;
    private final GridSettings gs;
    private final GridAnalysis.WeightConfig wc;
    private boolean confirmed = false;

    // analysis grid
    private JComboBox<String> cellBox;
    private JCheckBox autoExtBox;
    private JTextField marginF, minLonF, maxLonF, minLatF, maxLatF;
    private JLabel cellInfo;
    private JCheckBox centerBox, lineBox;
    // weight
    private JCheckBox weightBox;
    private JTextField t1F, t2F, t3F, w1F, w2F, w3F, w4F;
    private JSpinner minCountSpin;
    // pscf
    private JRadioButton pctRadio, valRadio;
    private JTextField pctF, valF;
    // display
    private JRadioButton smoothRadio, cellRadio;
    private JCheckBox edgesBox, aspectBox;
    private JTextField spacingF, mMinLon, mMaxLon, mMinLat, mMaxLat;

    public GridSettingsDialog(Frame owner, MapPanel map, TdumpParser.TdumpData data, GridSettings current) {
        super(owner, "Grid Settings", true);
        this.map = map;
        this.data = data;
        this.gs = current.copy();
        this.wc = GridAnalysis.weight.copy();

        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Analysis Grid", gridTab());
        tabs.addTab("Weight Function", weightTab());
        tabs.addTab("PSCF", pscfTab());
        tabs.addTab("Display", displayTab());

        JButton ok = new JButton("OK & Re-run"), cancel = new JButton("Cancel");
        ok.addActionListener(e -> { if (read()) { confirmed = true; dispose(); } });
        cancel.addActionListener(e -> dispose());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.add(ok); buttons.add(cancel);

        getContentPane().setLayout(new BorderLayout());
        getContentPane().add(tabs, BorderLayout.CENTER);
        getContentPane().add(buttons, BorderLayout.SOUTH);
        pack();
        setMinimumSize(new Dimension(470, getHeight()));
        setLocationRelativeTo(owner);
        updateCellInfo();
    }

    public boolean isConfirmed() { return confirmed; }
    public GridSettings getSettings() { return gs; }
    public GridAnalysis.WeightConfig getWeight() { return wc; }

    // ---------------------------------------------------------------- tabs

    private JPanel gridTab() {
        JPanel p = form();
        cellBox = new JComboBox<>(new String[]{"0.1", "0.25", "0.5", "1.0", "2.0"});
        cellBox.setEditable(true);
        cellBox.setSelectedItem(trim(gs.cellSize));
        autoExtBox = new JCheckBox("Automatic (fit to trajectories)", gs.autoExtent);
        marginF = field(gs.margin);
        minLonF = field(gs.minLon); maxLonF = field(gs.maxLon);
        minLatF = field(gs.minLat); maxLatF = field(gs.maxLat);
        JButton fromView = new JButton("Use current map view");
        fromView.addActionListener(e -> {
            double[] v = map.getViewExtent();
            minLonF.setText(trim(v[0])); maxLonF.setText(trim(v[1]));
            minLatF.setText(trim(v[2])); maxLatF.setText(trim(v[3]));
            autoExtBox.setSelected(false);
            syncExtent();
        });
        cellInfo = new JLabel(" ");
        cellInfo.setForeground(new Color(70, 70, 70));

        row(p, "Cell size (degrees):", cellBox);
        row(p, "Extent:", autoExtBox);
        row(p, "Margin (degrees):", marginF);
        centerBox = new JCheckBox("Centre a grid cell on the receptor", gs.centerOnReceptor);
        centerBox.setToolTipText("Avoids the receptor falling on a cell corner (e.g. 23.0N, 90.0E with 0.5\u00B0 cells)");
        row(p, "", centerBox);
        lineBox = new JCheckBox("Count every cell the trajectory line crosses", gs.countAlongLines);
        lineBox.setToolTipText("<html>Off: count hourly trajectory endpoints only (standard, as in TrajStat).<br>"
                + "On: split each hour into short time-weighted steps, so fast trajectories<br>"
                + "do not skip cells. Residence time per trajectory is unchanged.</html>");
        row(p, "Counting:", lineBox);
        centerBox.addActionListener(e -> updateCellInfo());
        row(p, "Longitude:", pair("from", minLonF, "to", maxLonF));
        row(p, "Latitude:", pair("from", minLatF, "to", maxLatF));
        row(p, "", fromView);
        row(p, "", cellInfo);

        autoExtBox.addActionListener(e -> syncExtent());
        cellBox.addActionListener(e -> updateCellInfo());
        syncExtent();
        return wrap(p);
    }

    private JPanel weightTab() {
        JPanel p = form();
        weightBox = new JCheckBox("Apply weight function W(nᵢⱼ) to CFA, CWT, PSCF, RTWC, SQRT-CWT", wc.enabled);
        t1F = field(wc.t1); t2F = field(wc.t2); t3F = field(wc.t3);
        w1F = field(wc.w1); w2F = field(wc.w2); w3F = field(wc.w3); w4F = field(wc.w4);
        minCountSpin = new JSpinner(new SpinnerNumberModel(wc.minCount, 0, 1000, 1));
        row(p, "", weightBox);
        row(p, "n ≥ (× n_avg):", pair("", t1F, "  W =", w1F));
        row(p, "n ≥ (× n_avg):", pair("", t2F, "  W =", w2F));
        row(p, "n ≥ (× n_avg):", pair("", t3F, "  W =", w3F));
        row(p, "otherwise:", pair("", new JLabel("      "), "  W =", w4F));
        row(p, "Hide cells with n <", minCountSpin);
        JLabel note = new JLabel("<html><i>n = endpoints in a cell, n_avg = mean over cells with data. "
                + "Defaults (3, 1.5, 1 → 1.0, 0.70, 0.42, 0.17) follow TrajStat.</i></html>");
        note.setPreferredSize(new Dimension(380, 34));
        row(p, "", note);
        weightBox.addActionListener(e -> syncWeight());
        syncWeight();
        return wrap(p);
    }

    private JPanel pscfTab() {
        JPanel p = form();
        pctRadio = new JRadioButton("Percentile of concentrations", gs.pscfUsePercentile);
        valRadio = new JRadioButton("Fixed concentration value", !gs.pscfUsePercentile);
        ButtonGroup bg = new ButtonGroup(); bg.add(pctRadio); bg.add(valRadio);
        pctF = field(gs.pscfPercentile);
        valF = field(gs.pscfValue);
        row(p, "High-pollution criterion:", pctRadio);
        row(p, "Percentile (%):", pctF);
        row(p, "", valRadio);
        row(p, "Value:", valF);
        pctRadio.addActionListener(e -> syncPscf());
        valRadio.addActionListener(e -> syncPscf());
        syncPscf();
        return wrap(p);
    }

    private JPanel displayTab() {
        JPanel p = form();
        MapStyle st = map.getStyle();
        smoothRadio = new JRadioButton("Smooth (interpolated)", st.smoothGrid);
        cellRadio = new JRadioButton("Grid cells (squares)", !st.smoothGrid);
        ButtonGroup bg = new ButtonGroup(); bg.add(smoothRadio); bg.add(cellRadio);
        edgesBox = new JCheckBox("Show cell outlines", st.showCellEdges);
        aspectBox = new JCheckBox("True scale (1° lon = 1° lat)", map.isEqualAspect());
        spacingF = new JTextField("auto", 6);
        double[] v = map.getViewExtent();
        mMinLon = field(round1(v[0])); mMaxLon = field(round1(v[1]));
        mMinLat = field(round1(v[2])); mMaxLat = field(round1(v[3]));

        row(p, "Grid shading:", smoothRadio);
        row(p, "", cellRadio);
        row(p, "", edgesBox);
        row(p, "Map scale:", aspectBox);
        row(p, "Lat/lon line spacing:", spacingF);
        row(p, "Map longitude:", pair("from", mMinLon, "to", mMaxLon));
        row(p, "Map latitude:", pair("from", mMinLat, "to", mMaxLat));
        return wrap(p);
    }

    // ---------------------------------------------------------------- logic

    private void syncExtent() {
        boolean auto = autoExtBox.isSelected();
        marginF.setEnabled(auto);
        if (centerBox != null) centerBox.setEnabled(auto);
        for (JTextField f : new JTextField[]{minLonF, maxLonF, minLatF, maxLatF}) f.setEnabled(!auto);
        updateCellInfo();
    }

    private void syncWeight() {
        boolean on = weightBox.isSelected();
        for (JTextField f : new JTextField[]{t1F, t2F, t3F, w1F, w2F, w3F, w4F}) f.setEnabled(on);
    }

    private void syncPscf() {
        pctF.setEnabled(pctRadio.isSelected());
        valF.setEnabled(valRadio.isSelected());
    }

    private void updateCellInfo() {
        if (cellInfo == null) return;
        try {
            GridSettings t = gs.copy();
            t.cellSize = num(cellBox.getSelectedItem().toString());
            t.autoExtent = autoExtBox.isSelected();
            t.margin = num(marginF.getText());
            t.centerOnReceptor = centerBox.isSelected();
            if (!t.autoExtent) {
                t.minLon = num(minLonF.getText()); t.maxLon = num(maxLonF.getText());
                t.minLat = num(minLatF.getText()); t.maxLat = num(maxLatF.getText());
            }
            if (t.autoExtent && data == null) { cellInfo.setText("Load trajectories to see grid size"); return; }
            GridAnalysis.GridConfig c = t.buildConfig(data);
            cellInfo.setText(String.format(Locale.ROOT, "Grid: %d × %d cells  (%.1f–%.1f°E, %.1f–%.1f°N)",
                    c.nCols, c.nRows, c.minLon, c.maxLon, c.minLat, c.maxLat));
        } catch (Exception ex) {
            cellInfo.setText(" ");
        }
    }

    private boolean read() {
        try {
            gs.cellSize = num(cellBox.getSelectedItem().toString());
            if (gs.cellSize <= 0 || gs.cellSize > 10) throw new IllegalArgumentException("Cell size must be between 0 and 10 degrees.");
            gs.autoExtent = autoExtBox.isSelected();
            gs.margin = num(marginF.getText());
            gs.centerOnReceptor = centerBox.isSelected();
            gs.countAlongLines = lineBox.isSelected();
            gs.minLon = num(minLonF.getText()); gs.maxLon = num(maxLonF.getText());
            gs.minLat = num(minLatF.getText()); gs.maxLat = num(maxLatF.getText());
            if (!gs.autoExtent && (gs.maxLon <= gs.minLon || gs.maxLat <= gs.minLat))
                throw new IllegalArgumentException("Grid extent: 'to' must be greater than 'from'.");
            GridAnalysis.GridConfig c = gs.buildConfig(data);
            if ((long) c.nCols * c.nRows > 4_000_000)
                throw new IllegalArgumentException("Grid is too large (" + c.nCols + " × " + c.nRows + "). Use a larger cell size or smaller extent.");

            wc.enabled = weightBox.isSelected();
            wc.t1 = num(t1F.getText()); wc.t2 = num(t2F.getText()); wc.t3 = num(t3F.getText());
            wc.w1 = num(w1F.getText()); wc.w2 = num(w2F.getText());
            wc.w3 = num(w3F.getText()); wc.w4 = num(w4F.getText());
            wc.minCount = (Integer) minCountSpin.getValue();

            gs.pscfUsePercentile = pctRadio.isSelected();
            gs.pscfPercentile = num(pctF.getText());
            gs.pscfValue = num(valF.getText());
            if (gs.pscfPercentile < 0 || gs.pscfPercentile > 100)
                throw new IllegalArgumentException("Percentile must be 0–100.");

            // display settings apply immediately
            MapStyle st = map.getStyle().copy();
            st.smoothGrid = smoothRadio.isSelected();
            st.showCellEdges = edgesBox.isSelected();
            map.setStyle(st);
            map.setEqualAspect(aspectBox.isSelected());
            String sp = spacingF.getText().trim();
            map.setGridLineSpacing(sp.isEmpty() || sp.equalsIgnoreCase("auto") ? 0 : num(sp));
            double a = num(mMinLon.getText()), b = num(mMaxLon.getText());
            double cc = num(mMinLat.getText()), d = num(mMaxLat.getText());
            double[] v = map.getViewExtent();
            if (b > a && d > cc && (Math.abs(a - v[0]) > 0.05 || Math.abs(b - v[1]) > 0.05
                    || Math.abs(cc - v[2]) > 0.05 || Math.abs(d - v[3]) > 0.05)) {
                map.setViewExtent(a, b, cc, d);
            }
            return true;
        } catch (NumberFormatException ex) {
            JOptionPane.showMessageDialog(this, "Please enter valid numbers.", "Grid Settings", JOptionPane.WARNING_MESSAGE);
        } catch (IllegalArgumentException ex) {
            JOptionPane.showMessageDialog(this, ex.getMessage(), "Grid Settings", JOptionPane.WARNING_MESSAGE);
        }
        return false;
    }

    // ---------------------------------------------------------------- helpers

    private static double num(String s) { return Double.parseDouble(s.trim()); }
    private static double round1(double v) { return Math.round(v * 10) / 10.0; }
    private static String trim(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) + ".0" : String.valueOf(v);
    }
    private static JTextField field(double v) {
        JTextField f = new JTextField(v == Math.rint(v) && Math.abs(v) < 1e6 ? String.valueOf((long) v) : String.valueOf(v), 6);
        return f;
    }
    private static JPanel pair(String l1, JComponent a, String l2, JComponent b) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        if (!l1.isEmpty()) p.add(new JLabel(l1));
        p.add(a);
        p.add(new JLabel(l2));
        p.add(b);
        return p;
    }
    private static JPanel form() {
        JPanel p = new JPanel(new GridBagLayout());
        p.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        return p;
    }
    private static JPanel wrap(JPanel p) {
        JPanel w = new JPanel(new BorderLayout());
        w.add(p, BorderLayout.NORTH);
        return w;
    }
    private static void row(JPanel p, String label, JComponent comp) {
        GridBagConstraints c = new GridBagConstraints();
        c.gridy = p.getComponentCount() / 2;
        c.insets = new Insets(3, 3, 3, 3);
        c.anchor = GridBagConstraints.WEST;
        c.gridx = 0;
        p.add(new JLabel(label), c);
        c.gridx = 1;
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        p.add(comp, c);
    }
}
