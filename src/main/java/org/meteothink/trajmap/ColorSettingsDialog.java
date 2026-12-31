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
 * Dialog for changing map colours: grid colour ramp (palette, reverse,
 * classes, range, transparency), trajectory colours, emission colours and
 * base-map colours. Changes preview live on the map; Cancel restores.
 */
public class ColorSettingsDialog extends JDialog {

    private final MapPanel map;
    private final MapStyle original;
    private final MapStyle work;

    private JComboBox<String> paletteBox, emisPaletteBox;
    private JCheckBox reverseBox, autoRangeBox, multiColorBox, markerBox, emisSameBox;
    private JSpinner classesSpin, widthSpin;
    private JTextField minField, maxField;
    private JSlider alphaSlider, emisAlphaSlider;
    private JButton trajColorBtn, bgBtn, coastBtn, borderBtn, stationBtn;
    private RampPreview preview;

    public ColorSettingsDialog(Frame owner, MapPanel map) {
        super(owner, "Color Settings", true);
        this.map = map;
        this.original = map.getStyle().copy();
        this.work = map.getStyle().copy();

        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Grid Analysis", gridTab());
        tabs.addTab("Trajectories", trajTab());
        tabs.addTab("Emission", emissionTab());
        tabs.addTab("Base Map", baseTab());

        JButton ok = new JButton("OK"), apply = new JButton("Apply"),
                cancel = new JButton("Cancel"), reset = new JButton("Defaults");
        ok.addActionListener(e -> { if (read()) { map.setStyle(work.copy()); dispose(); } });
        apply.addActionListener(e -> { if (read()) map.setStyle(work.copy()); });
        cancel.addActionListener(e -> { map.setStyle(original); dispose(); });
        reset.addActionListener(e -> {
            MapStyle d = new MapStyle();
            d.gridAlpha = work.gridAlpha;
            loadInto(d);
            map.setStyle(work.copy());
        });
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.add(reset); buttons.add(apply); buttons.add(ok); buttons.add(cancel);

        getContentPane().setLayout(new BorderLayout());
        getContentPane().add(tabs, BorderLayout.CENTER);
        getContentPane().add(buttons, BorderLayout.SOUTH);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new java.awt.event.WindowAdapter() {
            public void windowClosing(java.awt.event.WindowEvent e) { map.setStyle(original); dispose(); }
        });
        pack();
        setMinimumSize(new Dimension(440, getHeight()));
        setLocationRelativeTo(owner);
    }

    // ------------------------------------------------------------ tabs

    private JPanel gridTab() {
        JPanel p = form();
        paletteBox = new JComboBox<>(MapStyle.PALETTES.keySet().toArray(new String[0]));
        paletteBox.setRenderer(new PaletteRenderer());
        paletteBox.setSelectedItem(work.gridPalette);
        reverseBox = new JCheckBox("Reverse colours", work.reverse);
        classesSpin = new JSpinner(new SpinnerNumberModel(work.classes, 0, 30, 1));
        autoRangeBox = new JCheckBox("Automatic (data min/max)",
                Double.isNaN(work.minValue) && Double.isNaN(work.maxValue));
        GridAnalysis.GridResult g = map.getGridResult();
        minField = new JTextField(fmt(Double.isNaN(work.minValue) ? (g != null ? g.minValue : 0) : work.minValue), 8);
        maxField = new JTextField(fmt(Double.isNaN(work.maxValue) ? (g != null ? g.maxValue : 1) : work.maxValue), 8);
        alphaSlider = slider(work.gridAlpha);
        preview = new RampPreview();

        row(p, "Colour ramp:", paletteBox);
        row(p, "", reverseBox);
        row(p, "Classes (0 = smooth):", classesSpin);
        row(p, "Value range:", autoRangeBox);
        JPanel mm = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        mm.add(new JLabel("Min")); mm.add(minField); mm.add(new JLabel("Max")); mm.add(maxField);
        row(p, "", mm);
        row(p, "Opacity:", alphaSlider);
        row(p, "Preview:", preview);

        Runnable live = () -> { if (read()) { map.setStyle(work.copy()); preview.repaint(); } };
        paletteBox.addActionListener(e -> live.run());
        reverseBox.addActionListener(e -> live.run());
        classesSpin.addChangeListener(e -> live.run());
        alphaSlider.addChangeListener(e -> { if (!alphaSlider.getValueIsAdjusting()) live.run(); });
        autoRangeBox.addActionListener(e -> { syncRange(); live.run(); });
        minField.addActionListener(e -> live.run());
        maxField.addActionListener(e -> live.run());
        syncRange();
        return wrap(p);
    }

    private JPanel trajTab() {
        JPanel p = form();
        multiColorBox = new JCheckBox("Different colour for each trajectory", work.trajMultiColor);
        trajColorBtn = colorButton(work.trajColor);
        widthSpin = new JSpinner(new SpinnerNumberModel((double) work.trajWidth, 0.5, 6.0, 0.5));
        markerBox = new JCheckBox("Show point markers", work.trajMarkers);
        row(p, "", multiColorBox);
        row(p, "Single colour:", trajColorBtn);
        row(p, "Line width:", widthSpin);
        row(p, "", markerBox);
        Runnable live = () -> { trajColorBtn.setEnabled(!multiColorBox.isSelected());
                                if (read()) map.setStyle(work.copy()); };
        multiColorBox.addActionListener(e -> live.run());
        widthSpin.addChangeListener(e -> live.run());
        markerBox.addActionListener(e -> live.run());
        trajColorBtn.setEnabled(!work.trajMultiColor);
        return wrap(p);
    }

    private JPanel emissionTab() {
        JPanel p = form();
        emisSameBox = new JCheckBox("Use the grid colour ramp", work.emissionUseGridPalette);
        emisPaletteBox = new JComboBox<>(MapStyle.PALETTES.keySet().toArray(new String[0]));
        emisPaletteBox.setRenderer(new PaletteRenderer());
        emisPaletteBox.setSelectedItem(work.emissionPalette);
        emisAlphaSlider = slider(work.emissionAlpha);
        row(p, "", emisSameBox);
        row(p, "Colour ramp:", emisPaletteBox);
        row(p, "Opacity:", emisAlphaSlider);
        Runnable live = () -> { emisPaletteBox.setEnabled(!emisSameBox.isSelected());
                                if (read()) map.setStyle(work.copy()); };
        emisSameBox.addActionListener(e -> live.run());
        emisPaletteBox.addActionListener(e -> live.run());
        emisAlphaSlider.addChangeListener(e -> { if (!emisAlphaSlider.getValueIsAdjusting()) live.run(); });
        emisPaletteBox.setEnabled(!work.emissionUseGridPalette);
        return wrap(p);
    }

    private JPanel baseTab() {
        JPanel p = form();
        bgBtn = colorButton(work.background);
        coastBtn = colorButton(work.coastline);
        borderBtn = colorButton(work.border);
        stationBtn = colorButton(work.stationColor);
        row(p, "Sea / background:", bgBtn);
        row(p, "Coastlines:", coastBtn);
        row(p, "Country borders:", borderBtn);
        row(p, "Station marker:", stationBtn);
        return wrap(p);
    }

    // ------------------------------------------------------------ state

    private void syncRange() {
        boolean auto = autoRangeBox.isSelected();
        minField.setEnabled(!auto);
        maxField.setEnabled(!auto);
    }

    /** Copy widget values into {@code work}. Returns false on invalid input. */
    private boolean read() {
        if (paletteBox == null || emisPaletteBox == null || bgBtn == null || multiColorBox == null) return false;
        work.gridPalette = (String) paletteBox.getSelectedItem();
        work.reverse = reverseBox.isSelected();
        work.classes = (Integer) classesSpin.getValue();
        work.gridAlpha = alphaSlider.getValue() / 100f;
        if (autoRangeBox.isSelected()) {
            work.minValue = Double.NaN;
            work.maxValue = Double.NaN;
        } else {
            try {
                double lo = Double.parseDouble(minField.getText().trim());
                double hi = Double.parseDouble(maxField.getText().trim());
                if (hi <= lo) throw new NumberFormatException();
                work.minValue = lo;
                work.maxValue = hi;
            } catch (NumberFormatException ex) {
                JOptionPane.showMessageDialog(this, "Enter numbers with Max greater than Min.",
                        "Value range", JOptionPane.WARNING_MESSAGE);
                return false;
            }
        }
        work.trajMultiColor = multiColorBox.isSelected();
        work.trajColor = trajColorBtn.getBackground();
        work.trajWidth = ((Double) widthSpin.getValue()).floatValue();
        work.trajMarkers = markerBox.isSelected();
        work.emissionUseGridPalette = emisSameBox.isSelected();
        work.emissionPalette = (String) emisPaletteBox.getSelectedItem();
        work.emissionAlpha = emisAlphaSlider.getValue() / 100f;
        work.background = bgBtn.getBackground();
        work.coastline = coastBtn.getBackground();
        work.border = borderBtn.getBackground();
        work.stationColor = stationBtn.getBackground();
        return true;
    }

    private void loadInto(MapStyle s) {
        paletteBox.setSelectedItem(s.gridPalette);
        reverseBox.setSelected(s.reverse);
        classesSpin.setValue(s.classes);
        autoRangeBox.setSelected(true);
        syncRange();
        alphaSlider.setValue(Math.round(s.gridAlpha * 100));
        multiColorBox.setSelected(s.trajMultiColor);
        trajColorBtn.setBackground(s.trajColor);
        trajColorBtn.setEnabled(!s.trajMultiColor);
        widthSpin.setValue((double) s.trajWidth);
        markerBox.setSelected(s.trajMarkers);
        emisSameBox.setSelected(s.emissionUseGridPalette);
        emisPaletteBox.setSelectedItem(s.emissionPalette);
        emisAlphaSlider.setValue(Math.round(s.emissionAlpha * 100));
        bgBtn.setBackground(s.background);
        coastBtn.setBackground(s.coastline);
        borderBtn.setBackground(s.border);
        stationBtn.setBackground(s.stationColor);
        read();
        preview.repaint();
    }

    // ------------------------------------------------------------ widgets

    private JButton colorButton(Color c) {
        JButton b = new JButton("      ");
        b.setBackground(c);
        b.setOpaque(true);
        b.setFocusPainted(false);
        b.setPreferredSize(new Dimension(60, 22));
        b.addActionListener(e -> {
            Color picked = JColorChooser.showDialog(this, "Choose colour", b.getBackground());
            if (picked != null) {
                b.setBackground(picked);
                if (read()) map.setStyle(work.copy());
            }
        });
        return b;
    }

    private static JSlider slider(float v) {
        JSlider s = new JSlider(10, 100, Math.round(v * 100));
        s.setMajorTickSpacing(30);
        s.setPaintLabels(true);
        return s;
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

    private static String fmt(double v) {
        return Math.abs(v) >= 100 ? String.format(Locale.ROOT, "%.1f", v) : String.format(Locale.ROOT, "%.4g", v);
    }

    /** Draws the current grid ramp as a horizontal bar. */
    private class RampPreview extends JComponent {
        RampPreview() { setPreferredSize(new Dimension(220, 22)); }
        @Override protected void paintComponent(Graphics g) {
            int w = getWidth() - 1, h = getHeight() - 1;
            for (int x = 0; x <= w; x++) {
                g.setColor(work.gridColor((double) x / Math.max(1, w)));
                g.drawLine(x, 0, x, h);
            }
            g.setColor(Color.DARK_GRAY);
            g.drawRect(0, 0, w, h);
        }
    }

    /** Combo-box renderer that shows each palette as a gradient swatch with its name. */
    private static class PaletteRenderer extends DefaultListCellRenderer {
        private String name;
        @Override
        public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                      boolean sel, boolean focus) {
            super.getListCellRendererComponent(list, value, index, sel, focus);
            name = (String) value;
            setText("");
            setPreferredSize(new Dimension(230, 22));
            return this;
        }
        @Override protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (name == null) return;
            Color[] ramp = MapStyle.PALETTES.get(name);
            int sw = 90, h = getHeight() - 6;
            for (int x = 0; x < sw; x++) {
                g.setColor(MapStyle.rampColor(ramp, (double) x / (sw - 1), false, 0));
                g.drawLine(4 + x, 3, 4 + x, 3 + h);
            }
            g.setColor(Color.GRAY);
            g.drawRect(4, 3, sw, h);
            g.setColor(getForeground());
            g.drawString(name, sw + 12, getHeight() / 2 + g.getFontMetrics().getAscent() / 2 - 2);
        }
    }
}
