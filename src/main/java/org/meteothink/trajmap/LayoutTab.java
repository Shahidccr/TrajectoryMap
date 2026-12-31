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
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.*;
import java.awt.geom.Point2D;
import java.io.File;
import java.util.Locale;

/** The Layout tab: tool bars, page editor and a status line. */
public class LayoutTab extends JPanel {

    public final LayoutPanel page;
    private JComboBox<String> pageBox;
    private boolean syncing;
    private final JScrollPane scroll;
    private final JLabel status = new JLabel(" ");
    private final JComboBox<String> zoomBox = new JComboBox<>(new String[]{"Fit", "50%", "75%", "100%", "125%", "150%", "200%"});

    static final String[] PAGES = {"A4 landscape", "A4 portrait", "A3 landscape", "A3 portrait", "Letter landscape",
            "Letter portrait", "16:9 slide", "Custom..."};
    static final double[][] SIZES = {{842, 595}, {595, 842}, {1191, 842}, {842, 1191}, {792, 612}, {612, 792}, {960, 540}};

    /** Entries for the Legend button in plot mode ("#RRGGBB Label" lines). */
    public java.util.function.Supplier<String> legendEntries;
    public String legendTitle = "Legend";
    public int legendSymbol = 0;

    public LayoutTab(MapPanel map) { this(map, false); }

    /**
     * plotMode = layout for a plot window (e.g. Cluster Plots): the caller fills page.plots and
     * page.defaultBuilder; the Add bar offers plots and an editable legend instead of map items.
     */
    public LayoutTab(MapPanel map, boolean plotMode) {
        super(new BorderLayout());
        page = new LayoutPanel(map);
        scroll = new JScrollPane(page);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        scroll.getHorizontalScrollBar().setUnitIncrement(16);

        JToolBar t1 = new JToolBar();
        t1.setFloatable(false);
        t1.add(new JLabel(" Page: "));
        pageBox = new JComboBox<>(PAGES);
        pageBox.setMaximumSize(pageBox.getPreferredSize());
        pageBox.addActionListener(e -> {
            if (syncing) return;
            int i = pageBox.getSelectedIndex();
            if (i < SIZES.length) page.setPage(SIZES[i][0], SIZES[i][1]);
            else customPage();
            if ("Fit".equals(zoomBox.getSelectedItem())) page.fitZoom(scroll.getViewport().getExtentSize());
        });
        t1.add(pageBox);
        t1.add(new JLabel("  Zoom: "));
        zoomBox.setMaximumSize(zoomBox.getPreferredSize());
        zoomBox.addActionListener(e -> applyZoom());
        t1.add(zoomBox);
        JCheckBox snap = new JCheckBox("Snap to 5 pt", true);
        snap.addActionListener(e -> page.snap = snap.isSelected());
        t1.add(snap);
        t1.addSeparator();
        t1.add(btn("Undo", "Undo (Ctrl+Z)", page::undo));
        t1.add(btn("Properties", "Edit the selected item (double-click also works)", page::editSelected));
        t1.add(btn("All fonts...", "Change the font of every text on the page at once", page::allFonts));
        t1.add(btn("Front", "Bring to front", page::toFront));
        t1.add(btn("Back", "Send to back", page::toBack));
        t1.add(btn("Duplicate", "Duplicate (Ctrl+D)", page::duplicate));
        t1.add(btn("Delete", "Delete (Del)", page::deleteSelected));
        t1.addSeparator();
        t1.add(btn("Reset Layout", "Rebuild the standard layout", () -> {
            if (JOptionPane.showConfirmDialog(this, "Replace the current layout with the standard one?", "Reset Layout",
                    JOptionPane.OK_CANCEL_OPTION) == JOptionPane.OK_OPTION) page.buildDefault();
        }));
        t1.addSeparator();
        JButton export = btn("Export...", "PNG, PDF, EPS, EMF or layered SVG for Adobe Illustrator", page::exportDialog);
        export.setFont(export.getFont().deriveFont(Font.BOLD));
        t1.add(export);
        t1.add(btn("Print...", "Print the page", page::print));

        JToolBar t2 = new JToolBar();
        t2.setFloatable(false);
        t2.add(new JLabel(" Add: "));
        t2.add(btn("Title", "Add a title", page::addTitle));
        t2.add(btn("Text", "Add a text box", () -> page.addText(new Point2D.Double(60, 60))));
        if (plotMode) {
            t2.add(btn("Plot", "Add a plot (map, height profile, cluster panel, TSV chart...)", this::addPlot));
            t2.add(btn("Legend", "Add a legend you can edit (colours and labels)", () -> {
                LayoutElement.KeyLegend k = new LayoutElement.KeyLegend(page.pageW - 170, 60, 130, 90,
                        legendEntries != null ? legendEntries.get() : "#dc0000 Series 1\n");
                k.title = legendTitle;
                k.symbol = legendSymbol;
                page.addElement(k);
            }));
            t2.add(btn("North Arrow", "Add a north arrow", () -> page.addElement(new LayoutElement.NorthArrow(page.pageW - 80, 60, 28, 44))));
        } else {
            t2.add(btn("Legend", "Add a legend or colour bar", () -> {
                LayoutElement.Legend l = new LayoutElement.Legend(page.pageW - 160, 60, 120, 200);
                l.border = true;
                page.addElement(l);
            }));
            t2.add(btn("North Arrow", "Add a north arrow", () -> page.addElement(new LayoutElement.NorthArrow(page.pageW - 80, 60, 28, 44))));
            t2.add(btn("Scale Bar", "Add a scale bar", () -> page.addElement(new LayoutElement.ScaleBar(60, page.pageH - 80, 190, 30))));
            t2.add(btn("Map Frame", "Add another view of the map", () ->
                    page.addElement(new LayoutElement.MapFrame(40, 60, page.pageW * 0.45, page.pageH * 0.45))));
        }
        t2.add(btn("Picture", "Add a logo or image (PNG/JPG)", this::addPicture));
        t2.addSeparator();
        t2.add(new JLabel("  Drag to move · drag cyan handles to resize · double-click to edit · right-click for more · arrow keys nudge"));

        JPanel bars = new JPanel(new GridLayout(2, 1));
        bars.add(t1);
        bars.add(t2);
        add(bars, BorderLayout.NORTH);
        add(scroll, BorderLayout.CENTER);
        status.setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 6));
        add(status, BorderLayout.SOUTH);

        page.onChange = this::updateStatus;
        scroll.addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override public void componentResized(java.awt.event.ComponentEvent e) { applyZoom(); }
        });
    }

    private static JButton btn(String t, String tip, Runnable r) {
        JButton b = new JButton(t);
        b.setToolTipText(tip);
        b.setFocusable(false);
        b.addActionListener(e -> r.run());
        return b;
    }

    private void applyZoom() {
        String z = (String) zoomBox.getSelectedItem();
        if (z == null || "Fit".equals(z)) page.fitZoom(scroll.getViewport().getExtentSize());
        else {
            page.zoom = Double.parseDouble(z.replace("%", "")) / 100.0;
            page.revalidate();
            page.repaint();
        }
    }

    private void customPage() {
        JTextField w = new JTextField(String.format(Locale.ROOT, "%.0f", page.pageW * 25.4 / 72), 6);
        JTextField h = new JTextField(String.format(Locale.ROOT, "%.0f", page.pageH * 25.4 / 72), 6);
        JPanel p = new JPanel(new GridLayout(2, 2, 4, 4));
        p.add(new JLabel("Width (mm):")); p.add(w);
        p.add(new JLabel("Height (mm):")); p.add(h);
        if (JOptionPane.showConfirmDialog(this, p, "Custom page size", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
        try {
            page.setPage(Double.parseDouble(w.getText().trim()) * 72 / 25.4, Double.parseDouble(h.getText().trim()) * 72 / 25.4);
        } catch (NumberFormatException ignored) { }
    }

    private void addPlot() {
        java.util.List<String> keys = new java.util.ArrayList<>(page.plots.keySet());
        if (keys.isEmpty()) return;
        Object k = JOptionPane.showInputDialog(this, "Plot to add:", "Add Plot", JOptionPane.QUESTION_MESSAGE, null,
                keys.toArray(), keys.get(0));
        if (k == null) return;
        page.addElement(new LayoutElement.PlotFrame(40, 50, page.pageW * 0.5, page.pageH * 0.45, k.toString()));
    }

    private void addPicture() {
        JFileChooser fc = new JFileChooser();
        fc.setFileFilter(new FileNameExtensionFilter("Images (PNG, JPG, GIF)", "png", "jpg", "jpeg", "gif"));
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        try {
            page.addElement(LayoutElement.Picture.load(fc.getSelectedFile(), 40, 40));
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, ex.getMessage(), "Picture", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void updateStatus() {
        LayoutElement s = page.sel;
        String pg = String.format(Locale.ROOT, "Page %.0f × %.0f mm", page.pageW * 25.4 / 72, page.pageH * 25.4 / 72);
        if (s == null) status.setText(pg + "   ·   " + page.els.size() + " items   ·   nothing selected");
        else status.setText(String.format(Locale.ROOT, "%s   ·   Selected: %s at %.1f, %.1f mm, size %.1f × %.1f mm",
                pg, s.kind(), s.b.x * 25.4 / 72, s.b.y * 25.4 / 72, s.b.width * 25.4 / 72, s.b.height * 25.4 / 72));
    }

    /** Called when the tab is shown: create the standard layout the first time, then refresh. */
    public void shown() {
        if (page.els.isEmpty()) page.buildDefault();
        // show the page size that is actually set (it can be changed by templates)
        for (int i = 0; i < SIZES.length; i++)
            if (Math.abs(SIZES[i][0] - page.pageW) < 1 && Math.abs(SIZES[i][1] - page.pageH) < 1 && pageBox.getSelectedIndex() != i) {
                syncing = true;
                pageBox.setSelectedIndex(i);
                syncing = false;
            }
        applyZoom();
        updateStatus();
        page.repaint();
        page.requestFocusInWindow();
    }
}
