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
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.List;

/**
 * Seasonal report of all loaded trajectories: one map per season (how often trajectories passed each grid
 * cell, with the main pathways), direction roses, a comparison table and a written summary.
 */
public class SeasonalReportFrame extends JFrame {

    private final TdumpParser.TdumpData data;
    private final double[] conc;
    private final String concName;
    private SeasonalReport rep;

    private final JComboBox<String> schemeBox = new JComboBox<>(SeasonalReport.SCHEMES);
    private final JSpinner kSpin = new JSpinner(new SpinnerNumberModel(4, 0, 8, 1));
    private final JComboBox<String> cellBox = new JComboBox<>(new String[]{"0.5", "1", "2"});
    private final JLabel status = new JLabel(" ");
    private final JTabbedPane tabs = new JTabbedPane();
    private final MapsPanel maps = new MapsPanel();
    private final RosePanel roses = new RosePanel();
    private final MonthPanel monthly = new MonthPanel();
    private final JTable table = new JTable();
    private final JEditorPane text = new JEditorPane("text/html", "");
    private final JEditorPane pathsText = new JEditorPane("text/html", "");
    private String[] customNames = {"Dry season", "Pre-monsoon", "Wet season"};
    private int[] customMap = SeasonalReport.monthMap(0);
    private int lastScheme = 0;
    private final LayoutTab layoutTab = new LayoutTab(null, true);
    private final JComboBox<String> templateBox = new JComboBox<>(new String[]{
            "Seasonal maps", "Direction roses", "Clusters by month", "Cluster paths"});
    private static final String[] TEMPLATE_NOTE = {
            "A4 landscape: one map per season, colour and cluster legends",
            "A4 landscape: one rose per season, distance legend",
            "A4 portrait: one chart per season with figure captions",
            "A4 portrait: one table per season with table captions"};

    private static final double[] BREAKS = {0.5, 1, 2, 5, 10, 20, 50};   // % of trajectories passing a cell

    public SeasonalReportFrame(Window owner, TdumpParser.TdumpData data, double[] conc, String concName) {
        super("Seasonal Report - " + data.trajectories.size() + (SeasonalReport.isForward(data, data.trajectories.get(0)) ? " forward" : " backward") + " trajectories");
        this.data = data;
        this.conc = conc;
        this.concName = concName;
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setSize(1250, 860);
        setLocationRelativeTo(owner);

        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
        top.add(new JLabel("Seasons:"));
        schemeBox.setPrototypeDisplayValue("Bangladesh 3 seasons (Dry/cool winter Nov-Feb, Pre-monsoon Mar-May, ...)");
        top.add(schemeBox);
        top.add(new JLabel("  Pathways (clusters) per season:"));
        kSpin.setToolTipText("0 = no clustering");
        top.add(kSpin);
        top.add(new JLabel("  Map grid (deg):"));
        cellBox.setSelectedIndex(1);
        top.add(cellBox);
        JButton run = new JButton("Update report");
        run.addActionListener(e -> compute());
        top.add(run);
        schemeBox.addActionListener(e -> {
            if (schemeBox.getSelectedIndex() == SeasonalReport.CUSTOM) {
                if (!editCustom()) { schemeBox.setSelectedIndex(lastScheme); return; }
            }
            lastScheme = schemeBox.getSelectedIndex();
            compute();
        });

        JPanel south = new JPanel(new BorderLayout());
        text.setEditable(false);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        table.setRowHeight(20);
        tabs.addTab("Report", new JScrollPane(text));
        tabs.addTab("Seasonal maps", maps);
        tabs.addTab("Direction roses", roses);
        tabs.addTab("Clusters by month", new JScrollPane(monthly));
        pathsText.setEditable(false);
        tabs.addTab("Cluster paths", new JScrollPane(pathsText));
        // Layout: page editor with templates for the four results
        JPanel layPanel = new JPanel(new BorderLayout());
        JPanel tp = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 3));
        tp.add(new JLabel("Page template:"));
        tp.add(templateBox);
        JLabel note = new JLabel(TEMPLATE_NOTE[0]);
        note.setForeground(Color.DARK_GRAY);
        JButton build = new JButton("Build page");
        build.setToolTipText("Replace the page with the chosen template (Undo brings the old page back)");
        build.addActionListener(e -> {
            if (!layoutTab.page.els.isEmpty() && JOptionPane.showConfirmDialog(this,
                    "Replace the current page with the '" + templateBox.getSelectedItem() + "' template?\n(Undo brings it back.)",
                    "Layout", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
            layoutTab.page.buildDefault();
            layoutTab.shown();
        });
        templateBox.addActionListener(e -> note.setText(TEMPLATE_NOTE[templateBox.getSelectedIndex()]));
        tp.add(build);
        tp.add(note);
        tp.add(new JLabel("   Add > Plot adds any map, rose, chart or table."));
        layPanel.add(tp, BorderLayout.NORTH);
        layPanel.add(layoutTab, BorderLayout.CENTER);
        tabs.addTab("Layout", layPanel);
        layoutTab.page.defaultBuilder = this::buildTemplate;
        layoutTab.page.titleSupplier = () -> "Seasonal trajectory analysis";
        tabs.addChangeListener(e -> {
            boolean lay = tabs.getSelectedComponent() == layPanel;
            south.setVisible(!lay);
            if (lay && rep != null) layoutTab.shown();
        });
        tabs.addTab("Table", new JScrollPane(table));

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 4));
        JButton html = new JButton("Save report (HTML, with figures)...");
        JButton png = new JButton("Save maps / roses PNG...");
        JButton csv = new JButton("Save table CSV...");
        JButton ai = new JButton("Export for Illustrator (layered SVG)...");
        ai.setToolTipText("The figure of the current tab (maps, roses, clusters by month or cluster paths) as a layered, "
                + "editable SVG for Adobe Illustrator, with the script that turns the groups into Illustrator layers");
        ai.addActionListener(e -> exportIllustrator());
        html.addActionListener(e -> saveHtml());
        png.addActionListener(e -> savePng());
        csv.addActionListener(e -> saveCsv());
        btns.add(ai); btns.add(html); btns.add(png); btns.add(csv);
        south.add(status, BorderLayout.CENTER);
        south.add(btns, BorderLayout.EAST);
        status.setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 0));

        add(top, BorderLayout.NORTH);
        add(tabs, BorderLayout.CENTER);
        add(south, BorderLayout.SOUTH);
        compute();
    }

    // ================================================================== seasons

    private String[] names() {
        int s = schemeBox.getSelectedIndex();
        if (s == SeasonalReport.CUSTOM) {
            String[] n = new String[customNames.length];
            for (int i = 0; i < n.length; i++) n[i] = customNames[i] + " (" + SeasonalReport.monthRange(customMap, i) + ")";
            return n;
        }
        return SeasonalReport.seasonNames(s);
    }

    private int[] map() {
        int s = schemeBox.getSelectedIndex();
        return s == SeasonalReport.CUSTOM ? customMap : SeasonalReport.monthMap(s);
    }

    /** Dialog: season names and the season of each month. */
    private boolean editCustom() {
        JTextField namesF = new JTextField(String.join(", ", customNames), 40);
        List<JComboBox<String>> combos = new ArrayList<>();
        JPanel grid = new JPanel(new GridLayout(4, 6, 6, 4));
        Runnable rebuild = () -> {
            String[] nm = parseNames(namesF.getText());
            for (int m = 0; m < 12; m++) {
                JComboBox<String> c = combos.get(m);
                int old = c.getSelectedIndex();
                c.removeAllItems();
                c.addItem("(leave out)");
                for (String x : nm) c.addItem(x);
                c.setSelectedIndex(Math.max(0, Math.min(old, nm.length)));
            }
        };
        String[] nm0 = customNames;
        for (int m = 0; m < 12; m++) {
            JComboBox<String> c = new JComboBox<>();
            c.addItem("(leave out)");
            for (String x : nm0) c.addItem(x);
            c.setSelectedIndex(customMap[m] < 0 || customMap[m] >= nm0.length ? 0 : customMap[m] + 1);
            combos.add(c);
            grid.add(new JLabel(SeasonalReport.MONTHS[m] + ":", SwingConstants.RIGHT));
            grid.add(c);
        }
        JButton apply = new JButton("Use these names");
        apply.addActionListener(e -> rebuild.run());
        JPanel p = new JPanel(new BorderLayout(6, 8));
        JPanel np = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        np.add(new JLabel("Season names (comma-separated):"));
        np.add(namesF);
        np.add(apply);
        p.add(np, BorderLayout.NORTH);
        p.add(grid, BorderLayout.CENTER);
        p.add(new JLabel("<html><small>Example: Dry season, Pre-monsoon, Wet season - then choose the season of each month. "
                + "Months set to (leave out) are not used.</small></html>"), BorderLayout.SOUTH);
        if (JOptionPane.showConfirmDialog(this, p, "Custom seasons", JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return false;
        rebuild.run();
        String[] nm = parseNames(namesF.getText());
        int[] mp = new int[12];
        for (int m = 0; m < 12; m++) mp[m] = combos.get(m).getSelectedIndex() - 1;
        customNames = nm;
        customMap = mp;
        return true;
    }

    private static String[] parseNames(String s) {
        List<String> out = new ArrayList<>();
        for (String x : s.split(",")) if (!x.trim().isEmpty()) out.add(x.trim());
        if (out.isEmpty()) out.add("Season 1");
        return out.toArray(new String[0]);
    }

    // ================================================================== compute

    private void compute() {
        String[] names = names();
        int[] mp = map();
        int k = (Integer) kSpin.getValue();
        double cell = Double.parseDouble((String) cellBox.getSelectedItem());
        status.setText(" Working...");
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        new SwingWorker<SeasonalReport, String>() {
            protected SeasonalReport doInBackground() {
                return new SeasonalReport(data, conc, concName, names, mp, k, cell, this::publish);
            }
            protected void process(List<String> ch) { status.setText(" " + ch.get(ch.size() - 1)); }
            protected void done() {
                setCursor(Cursor.getDefaultCursor());
                try {
                    rep = get();
                    fill();
                    status.setText(" " + rep.all.idx.size() + " trajectories in " + rep.seasons.size() + " season(s)."
                            + (rep.hasConc ? " Concentration: " + concName + "." : " No concentration data loaded "
                            + "(File > Import Concentration Data adds the pollution part)."));
                } catch (Exception ex) {
                    status.setText(" Error: " + ex.getMessage());
                    JOptionPane.showMessageDialog(SeasonalReportFrame.this, "Error: " + ex, "Seasonal Report",
                            JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private void fill() {
        DefaultTableModel tm = new DefaultTableModel(tableRows(), tableHeader()) {
            public boolean isCellEditable(int r, int c) { return false; }
        };
        table.setModel(tm);
        table.getColumnModel().getColumn(0).setPreferredWidth(270);
        for (int c = 1; c < table.getColumnCount(); c++) table.getColumnModel().getColumn(c).setPreferredWidth(170);
        text.setText(html(false));
        text.setCaretPosition(0);
        pathsText.setText("<html><body style='font-family:Serif;font-size:12pt;margin:12px'>" + pathTables() + "</body></html>");
        pathsText.setCaretPosition(0);
        maps.extent = mapExtent();
        registerPlots();
        layoutTab.page.repaint();
        maps.repaint();
        roses.repaint();
        monthly.revalidate();
        monthly.repaint();
    }

    // ================================================================== table

    private String[] tableHeader() {
        String[] h = new String[rep.seasons.size() + 2];
        h[0] = "";
        for (int i = 0; i < rep.seasons.size(); i++) h[i + 1] = rep.seasons.get(i).name;
        h[h.length - 1] = rep.all.name;
        return h;
    }

    private Object[][] tableRows() {
        List<SeasonalReport.Season> cols = new ArrayList<>(rep.seasons);
        cols.add(rep.all);
        List<Object[]> rows = new ArrayList<>();
        java.util.function.BiConsumer<String, java.util.function.Function<SeasonalReport.Season, String>> row = (name, f) -> {
            Object[] r = new Object[cols.size() + 1];
            r[0] = name;
            for (int i = 0; i < cols.size(); i++) r[i + 1] = cols.get(i).idx.isEmpty() ? "-" : f.apply(cols.get(i));
            rows.add(r);
        };
        row.accept("Trajectories", s -> String.format(Locale.ROOT, "%,d", s.idx.size()));
        row.accept("Days with trajectories", s -> String.valueOf(s.days));
        row.accept("First / last date", s -> s.firstDate + " / " + s.lastDate);
        row.accept(rep.forward ? "Main directions of travel" : "Main origin directions", s -> SeasonalReport.top(s.sectorPct, SeasonalReport.SECTORS, 3, 5));
        for (int q = 0; q < 8; q++) {
            final int qq = q;
            row.accept((rep.forward ? "  to " : "  from ") + SeasonalReport.SECTORS[q] + " (%)", s -> f1(s.sectorPct[qq]));
        }
        for (int c = 0; c < 3; c++) {
            final int cc = c;
            row.accept(far() + " " + SeasonalReport.DIST_CLASSES[c] + " away (%)", s -> f1(s.distClassPct[cc]));
        }
        row.accept(far() + ": mean distance (km)", s -> String.format(Locale.ROOT, "%,.0f", s.meanOriginKm));
        row.accept(far() + ": median distance (km)", s -> String.format(Locale.ROOT, "%,.0f", s.medianOriginKm));
        row.accept("Mean path length (km)", s -> String.format(Locale.ROOT, "%,.0f", s.meanPathKm));
        row.accept("Mean transport speed (km/h)", s -> f1(s.meanSpeed));
        for (String c : SeasonalReport.ranked(rep.all.countryPct))
            if (cols.stream().anyMatch(s -> s.countryPct.getOrDefault(c, 0.0) >= 5))
                row.accept("Trajectories that pass over " + c + " (%)", s -> f1(s.countryPct.getOrDefault(c, 0.0)));
        row.accept("Travel time over the sea (%)", s -> f1(s.seaPct));
        row.accept("Mean height (m AGL)", s -> String.format(Locale.ROOT, "%,.0f", s.meanHeight));
        row.accept("Positions below 1000 m AGL (%)", s -> f1(s.pctBelow1000));
        row.accept(far() + ": mean height (m)", s -> String.format(Locale.ROOT, "%,.0f", s.meanOriginHeight));
        row.accept(rep.forward ? "Mean starting height (m)" : "Mean arrival height (m)", s -> String.format(Locale.ROOT, "%,.0f", s.meanArrivalHeight));
        row.accept("Mean highest point (m)", s -> String.format(Locale.ROOT, "%,.0f", s.meanMaxHeight));
        Set<String> diag = new LinkedHashSet<>(rep.all.diagnostics.keySet());
        for (String dname : diag)
            row.accept("Mean " + dname + " along paths", s -> s.diagnostics.containsKey(dname)
                    ? String.format(Locale.ROOT, "%.2f", s.diagnostics.get(dname)) : "-");
        if (rep.hasConc) {
            row.accept(concName + ": trajectories with data", s -> String.valueOf(s.nConc));
            row.accept(concName + ": mean", s -> rep.fmtConc(s.concMean));
            row.accept(concName + ": median", s -> rep.fmtConc(s.concMedian));
            row.accept(concName + ": 75th percentile", s -> rep.fmtConc(s.concP75));
            for (int q = 0; q < 8; q++) {
                final int qq = q;
                row.accept(concName + (rep.forward ? ": mean with air going " : ": mean with air from ") + SeasonalReport.SECTORS[q],
                        s -> s.sectorConcN[qq] == 0 ? "-" : rep.fmtConc(s.sectorConc[qq]) + " (n=" + s.sectorConcN[qq] + ")");
            }
            row.accept("Most polluted 25%: main directions", s -> SeasonalReport.top(s.highSectorPct, SeasonalReport.SECTORS, 3, 10));
        }
        row.accept("Main pathways (clusters)", s -> String.join(" | ", s.clusterText));
        return rows.toArray(new Object[0][]);
    }

    /** The far end of the trajectories, in words. */
    private String far() { return rep.forward ? "End point" : "Origin"; }

    private String directionNote() {
        return String.format(Locale.ROOT, rep.forward ? "Direction from the receptor to where the air was %.0f h later." : "Direction from the receptor to where the air was %.0f h earlier.",
                rep.all.hours);
    }

    private static String f1(double v) { return String.format(Locale.ROOT, "%.1f", v); }

    // ================================================================== report

    private String html(boolean withImages) {
        StringBuilder b = new StringBuilder();
        b.append("<html><head><meta charset='utf-8'><style>body{font-family:Arial,sans-serif;font-size:12pt;margin:14px;max-width:1100px}"
                + "h1{font-size:18pt} h2{font-size:14pt;margin-top:16px} td,th{border:1px solid #bbb;padding:3px 6px;font-size:10pt}"
                + "table{border-collapse:collapse} th{background:#eef}</style></head><body>");
        b.append("<h1>Seasonal trajectory report</h1>");
        b.append("<p>").append(String.format(Locale.ROOT, "%,d", rep.all.idx.size())).append(" ").append(rep.forward ? "forward" : "backward")
                .append(" trajectories, ").append(rep.all.firstDate).append(" to ").append(rep.all.lastDate)
                .append(". Directions are measured from the receptor to the far end of each trajectory (")
                .append(String.format(Locale.ROOT, "%.0f", rep.all.hours)).append(" h).</p>");
        if (!rep.overall.isEmpty()) b.append("<p><b>").append(esc(rep.overall)).append("</b></p>");
        for (SeasonalReport.Season s : rep.seasons) {
            b.append("<h2>").append(esc(s.name)).append("</h2><p>").append(esc(s.summary)).append("</p>");
        }
        b.append("<h2>All seasons</h2><p>").append(esc(rep.all.summary)).append("</p>");
        String pt = pathTables();
        if (!pt.isEmpty()) b.append("<h2>Path directions of the clusters</h2>").append(pt);
        if (withImages) {
            b.append("<h2>Seasonal maps</h2><img style='max-width:100%' src='data:image/png;base64,")
                    .append(b64(render(maps, 1600, 1100))).append("'>");
            b.append("<h2>Direction roses</h2><img style='max-width:100%' src='data:image/png;base64,")
                    .append(b64(render(roses, 1600, 700))).append("'>");
            if (monthly.charts() > 0)
                b.append("<h2>Clusters by month</h2><img style='max-width:100%' src='data:image/png;base64,")
                        .append(b64(render(monthly, 1400, monthly.prefHeight(1400)))).append("'>");
        }
        b.append("<h2>Table</h2><table><tr>");
        for (String h : tableHeader()) b.append("<th>").append(esc(h)).append("</th>");
        b.append("</tr>");
        for (Object[] r : tableRows()) {
            b.append("<tr>");
            for (Object o : r) b.append("<td>").append(esc(String.valueOf(o))).append("</td>");
            b.append("</tr>");
        }
        b.append("</table><p><small>").append("Countries: share of the trajectories that pass over the country at least once; one trajectory can pass over "
                        + "several. The country of the receptor is left out. Borders: Natural Earth 1:50m; they imply no opinion on the status of a territory.")
                .append(" Pathways: k-means clustering of the trajectories of each season (Euclidean distance).</small></p>");
        b.append("</body></html>");
        return b.toString();
    }

    /** "Table N. Path directions of the k clusters during the ..." for every season (paper style). */
    private String pathTables() {
        StringBuilder b = new StringBuilder();
        int tn = 1;
        for (SeasonalReport.Season s : rep.seasons) {
            if (s.paths.isEmpty()) continue;
            String sn = Character.toLowerCase(s.name.charAt(0)) + s.name.substring(1);
            b.append("<p style='margin-top:14px'><b>Table ").append(tn++).append(".</b> Path directions of the ")
                    .append(s.paths.size()).append(" clusters during the ").append(esc(sn)).append("</p>");
            b.append("<table style='border-collapse:collapse' cellpadding='4'>");
            b.append("<tr style='border-top:2px solid black;border-bottom:1px solid black'><th align='left'>Cluster</th>"
                    + "<th align='left'>Path direction of the " + (rep.forward ? "forward" : "backward") + " trajectories</th><th>Trajectories</th><th>Mean height</th></tr>");
            for (int i = 0; i < s.paths.size(); i++) {
                SeasonalReport.ClusterPath cp = s.paths.get(i);
                String bottom = i == s.paths.size() - 1 ? " style='border-bottom:2px solid black'" : "";
                b.append("<tr").append(bottom).append("><td valign='top'>CL-").append(cp.cluster + 1).append("</td><td>")
                        .append(esc(cp.description)).append("</td><td align='center' valign='top'>")
                        .append(String.format(Locale.ROOT, "%d (%.0f%%)", cp.n, cp.pct)).append("</td><td align='center' valign='top'>")
                        .append(String.format(Locale.ROOT, "%,.0f m", cp.meanHeight)).append("</td></tr>");
            }
            b.append("</table>");
        }
        if (b.length() > 0)
            b.append("<p><small>Directions are seen from the receptor. Countries and seas are those below the cluster mean line, in the order the "
                    + "air passes over them. Distance: length of the mean line.</small></p>");
        return b.toString();
    }

    private static String esc(String s) { return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"); }

    private static String b64(BufferedImage img) {
        try {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            ImageIO.write(img, "png", bo);
            return Base64.getEncoder().encodeToString(bo.toByteArray());
        } catch (IOException e) { return ""; }
    }

    private static BufferedImage render(JComponent c, int w, int h) {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, w, h);
        if (c instanceof MapsPanel) ((MapsPanel) c).draw(g, w, h);
        else if (c instanceof MonthPanel) ((MonthPanel) c).draw(g, w, h);
        else ((RosePanel) c).draw(g, w, h);
        g.dispose();
        return img;
    }

    // ================================================================== saving

    private File choose(String title, String desc, String ext, String name, String... alsoWritten) {
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle(title);
        fc.setFileFilter(new FileNameExtensionFilter(desc, ext));
        fc.setSelectedFile(new File(name));
        return Dialogs.save(fc, this, ext, alsoWritten);
    }

    private void saveHtml() {
        if (rep == null) return;
        File f = choose("Save seasonal report", "Web page (*.html) - opens in a browser and in Word", "html", "seasonal_report.html");
        if (f == null) return;
        try (Writer w = new OutputStreamWriter(new FileOutputStream(f), StandardCharsets.UTF_8)) {
            w.write(html(true));
            status.setText(" Saved " + f.getAbsolutePath());
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this, "Error: " + ex.getMessage());
        }
    }

    private void savePng() {
        if (rep == null) return;
        File f = choose("Save figures (maps, roses and clusters-by-month are saved as separate PNG files)", "PNG image", "png", "seasonal_maps.png", "_roses.png", "_clusters_by_month.png");
        if (f == null) return;
        try {
            ImageIO.write(render(maps, 2400, 1650), "png", f);
            File r = new File(f.getParentFile(), f.getName().replaceAll("(?i)\\.png$", "") + "_roses.png");
            ImageIO.write(render(roses, 2400, 1050), "png", r);
            String more = "";
            if (monthly.charts() > 0) {
                File mf = new File(f.getParentFile(), f.getName().replaceAll("(?i)\\.png$", "") + "_clusters_by_month.png");
                BufferedImage big = new BufferedImage(2000, monthly.prefHeight(1000) * 2, BufferedImage.TYPE_INT_RGB);
                Graphics2D g2 = big.createGraphics();
                g2.setColor(Color.WHITE); g2.fillRect(0, 0, big.getWidth(), big.getHeight());
                g2.scale(2, 2);
                monthly.draw(g2, 1000, monthly.prefHeight(1000));
                g2.dispose();
                ImageIO.write(big, "png", mf);
                more = " and " + mf.getName();
            }
            status.setText(" Saved " + f.getName() + ", " + r.getName() + more);
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this, "Error: " + ex.getMessage());
        }
    }

    /** Figure of the current tab as a layered SVG (one layer per part, real text) + Illustrator layer script. */
    private void exportIllustrator() {
        if (rep == null) return;
        Component sel = tabs.getSelectedComponent();
        if (sel instanceof JScrollPane) sel = ((JScrollPane) sel).getViewport().getView();
        String what;
        int w, h;
        if (sel == maps) { what = "seasonal_maps"; w = 1200; h = 820; }
        else if (sel == roses) { what = "direction_roses"; w = 1200; h = 560; }
        else if (sel == monthly) { what = "clusters_by_month"; w = 1000; h = monthly.prefHeight(1000); }
        else if (sel == pathsText) { what = "cluster_paths"; w = 760; h = 0; }
        else {
            JOptionPane.showMessageDialog(this, "<html>Open the Seasonal maps, Direction roses, Clusters by month or Cluster paths tab first.<br>"
                    + "For a full page, use the Layout tab: Export... &gt; Layered SVG.</html>", "Export for Illustrator",
                    JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        File f = choose("Export for Adobe Illustrator", "Layered SVG (*.svg) - Adobe Illustrator / Inkscape", "svg", what + ".svg");
        if (f == null) return;
        try {
            if (what.equals("cluster_paths")) {
                // measure first, then draw every season's table with its caption
                BufferedImage bi = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
                Graphics2D mg = bi.createGraphics();
                double hh = 20;
                for (SeasonalReport.Season s : rep.seasons) if (!s.paths.isEmpty()) hh += 26 + drawPathTable(mg, s, 0, 0, w - 40) + 20;
                mg.dispose();
                h = (int) Math.ceil(hh);
            }
            SvgGraphics2D g = new SvgGraphics2D(w, h, "TrajectoryMap seasonal report");
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, w, h);
            if (sel == maps) maps.draw(g, w, h); else if (sel == roses) roses.draw(g, w, h);
            else if (sel == monthly) monthly.draw(g, w, h);
            else {
                double y = 20;
                int no = 1;
                for (SeasonalReport.Season s : rep.seasons) {
                    if (s.paths.isEmpty()) continue;
                    SvgGraphics2D.layer(g, "Table " + no);
                    g.setColor(Color.BLACK);
                    g.setFont(new Font("Serif", Font.PLAIN, 12));
                    g.drawString("Table " + no++ + ". Path directions of the " + s.paths.size() + " clusters during the " + lower(s.name),
                            20f, (float) (y + 14));
                    y += 26;
                    y += drawPathTable(g, s, 20, y, w - 40) + 20;
                }
            }
            g.write(f);
            File js = SvgGraphics2D.writeIllustratorScript(f);
            JOptionPane.showMessageDialog(this, LayoutPanel.illustratorHelp(f, js), "Export for Illustrator", JOptionPane.INFORMATION_MESSAGE);
            status.setText(" Saved " + f.getAbsolutePath());
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Export failed: " + ex, "Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void saveCsv() {
        if (rep == null) return;
        File f = choose("Save table", "CSV (Excel)", "csv", "seasonal_table.csv", "_cluster_paths.csv", "_clusters_by_month.csv");
        if (f == null) return;
        try (Writer w = new OutputStreamWriter(new FileOutputStream(f), StandardCharsets.UTF_8)) {
            w.write('\uFEFF');
            w.write(csvLine(tableHeader()));
            for (Object[] r : tableRows()) w.write(csvLine(r));
            status.setText(" Saved " + f.getAbsolutePath());
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this, "Error: " + ex.getMessage());
            return;
        }
        File pf = new File(f.getParentFile(), f.getName().replaceAll("(?i)\\.csv$", "") + "_cluster_paths.csv");
        try (Writer w = new OutputStreamWriter(new FileOutputStream(pf), StandardCharsets.UTF_8)) {
            w.write('\uFEFF');
            w.write(csvLine(new Object[]{"Season", "Cluster", "Trajectories", "Percent", "Path direction", "Path length (km)",
                    far() + " distance (km)", "Mean height (m)", far(), "Countries and seas on the way"}));
            for (SeasonalReport.Season s : rep.seasons)
                for (SeasonalReport.ClusterPath cp : s.paths)
                    w.write(csvLine(new Object[]{s.name, "CL-" + (cp.cluster + 1), cp.n, String.format(Locale.ROOT, "%.1f", cp.pct),
                            cp.description, String.format(Locale.ROOT, "%.0f", cp.pathKm),
                            String.format(Locale.ROOT, "%.0f", cp.originKm), String.format(Locale.ROOT, "%.0f", cp.meanHeight),
                            cp.origin, cp.over}));
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this, "Error: " + ex.getMessage());
        }
        if (monthly.charts() == 0) return;
        File mf = new File(f.getParentFile(), f.getName().replaceAll("(?i)\\.csv$", "") + "_clusters_by_month.csv");
        try (Writer w = new OutputStreamWriter(new FileOutputStream(mf), StandardCharsets.UTF_8)) {
            w.write('\uFEFF');
            for (SeasonalReport.Season s : rep.seasons) {
                SeasonalReport.MonthClusters mc = rep.monthClusters(s, data.trajectories);
                if (mc.months.isEmpty()) continue;
                Object[] h = new Object[s.clusters.k + 3];
                h[0] = "Season"; h[1] = "Month"; h[2] = "Trajectories";
                for (int k = 0; k < s.clusters.k; k++) h[k + 3] = "CL-" + (k + 1) + " (%)";
                w.write(csvLine(h));
                for (int m = 0; m < mc.months.size(); m++) {
                    Object[] r = new Object[s.clusters.k + 3];
                    r[0] = s.name; r[1] = mc.months.get(m); r[2] = mc.totals.get(m);
                    for (int k = 0; k < s.clusters.k; k++) r[k + 3] = String.format(Locale.ROOT, "%.1f", mc.pct(m, k));
                    w.write(csvLine(r));
                }
            }
            status.setText(" Saved " + f.getName() + " and " + mf.getName());
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this, "Error: " + ex.getMessage());
        }
    }

    private static String csvLine(Object[] r) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < r.length; i++) {
            String v = String.valueOf(r[i]).replace("\"", "'");
            if (v.matches("[-\\d,.]+")) v = v.replace(",", "");      // 1,450 is a number; text keeps its commas
            if (i > 0) b.append(',');
            b.append('"').append(StudyTables.Table.noFormula(v.trim())).append('"');
        }
        return b.append("\r\n").toString();
    }

    // ================================================================== layout parts and templates

    private List<SeasonalReport.Season> withAll() {
        List<SeasonalReport.Season> l = new ArrayList<>(rep.seasons);
        l.add(rep.all);
        return l;
    }

    static final String MAP = "Map - ", ROSE = "Rose - ", MONTH = "Clusters by month - ", TABLE = "Cluster path table - ";

    /** Every figure part, by name, for Plot items on the Layout page (they follow the current report). */
    private void registerPlots() {
        LayoutPanel pg = layoutTab.page;
        pg.plots.clear();
        for (SeasonalReport.Season s0 : withAll()) {
            final String name = s0.name;
            pg.plots.put(MAP + name, (g, w, h) -> {
                SeasonalReport.Season s = season(name);
                if (s != null) maps.drawSeasonMap(g, new Rectangle2D.Double(40, 22, w - 56, h - 40), s, maps.extent);
            });
        }
        for (SeasonalReport.Season s0 : withAll()) {
            final String name = s0.name;
            pg.plots.put(ROSE + name, (g, w, h) -> {
                SeasonalReport.Season s = season(name);
                if (s == null) return;
                double[] rs = roses.ringScale();
                double R = Math.max(10, Math.min(w - 40, h - 70) / 2.0);
                roses.drawRose(g, s, w / 2.0, 38 + R + 4, R, rs[0], rs[1]);
            });
        }
        for (SeasonalReport.Season s0 : rep.seasons) {
            final String name = s0.name;
            if (s0.clusters == null) continue;
            pg.plots.put(MONTH + name, (g, w, h) -> {
                SeasonalReport.Season s = season(name);
                if (s != null && s.clusters != null) monthly.drawChart(g, s, rep.monthClusters(s, data.trajectories), 0, 0, w, h, 0);
            });
            pg.plots.put(TABLE + name, (g, w, h) -> {
                SeasonalReport.Season s = season(name);
                if (s != null) drawPathTable(g, s, 2, 2, w - 4);
            });
        }
    }

    private SeasonalReport.Season season(String name) {
        if (rep == null) return null;
        for (SeasonalReport.Season s : withAll()) if (s.name.equals(name)) return s;
        return null;
    }

    private String densityLegend() {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < BREAKS.length; i++) {
            String t = i + 1 < BREAKS.length ? fmtB(BREAKS[i]) + "-" + fmtB(BREAKS[i + 1]) : "> " + fmtB(BREAKS[i]);
            b.append(String.format(Locale.ROOT, "#%06x %s%n", classColor(i).getRGB() & 0xFFFFFF, t));
        }
        return b.toString();
    }

    private static String fmtB(double v) { return v == Math.rint(v) ? String.valueOf((int) v) : String.valueOf(v); }

    private String clusterLegend() {
        int k = 0;
        for (SeasonalReport.Season s : rep.seasons) if (s.clusters != null) k = Math.max(k, s.clusters.k);
        StringBuilder b = new StringBuilder();
        for (int c = 0; c < k; c++)
            b.append(String.format(Locale.ROOT, "#%06x CL-%d%n", ClusterPlotFrame.COLORS[c % ClusterPlotFrame.COLORS.length].getRGB() & 0xFFFFFF, c + 1));
        return b.toString();
    }

    private String distanceLegend() {
        StringBuilder b = new StringBuilder();
        for (int dc = 0; dc < 3; dc++)
            b.append(String.format(Locale.ROOT, "#%06x %s %s away%n", DIST_COLORS[dc].getRGB() & 0xFFFFFF, far().toLowerCase(Locale.ROOT), SeasonalReport.DIST_CLASSES[dc]));
        return b.toString();
    }

    private void buildTemplate(LayoutPanel pg) {
        if (rep == null) return;
        int t = templateBox.getSelectedIndex();
        if (t >= 2) { if (pg.pageW > pg.pageH) pg.setPage(595, 842); }
        else if (pg.pageH > pg.pageW) pg.setPage(842, 595);
        double W = pg.pageW, H = pg.pageH, m = 24;
        String sub = String.format(Locale.ROOT, "%,d %s trajectories, %s to %s (%.0f h)", rep.all.idx.size(), rep.forward ? "forward" : "backward",
                rep.all.firstDate, rep.all.lastDate, rep.all.hours);
        String[] titles = {"Seasonal trajectory frequency and main pathways", rep.forward ? "Direction of air-mass travel by season" : "Direction of air-mass origin by season",
                "Monthly share of each cluster by season", "Path directions of the clusters by season"};
        pg.els.add(new LayoutElement.Text(W / 2 - 230, 10, 460, 24, titles[t], new Font(Fonts.FAMILY, Font.BOLD, 16), 1));
        LayoutElement.Text st = new LayoutElement.Text(W / 2 - 230, 32, 460, 14, sub, new Font(Fonts.FAMILY, Font.PLAIN, 10), 1);
        st.color = new Color(70, 70, 70);
        pg.els.add(st);
        double top = 54;
        String[] tags = {"(a)", "(b)", "(c)", "(d)", "(e)", "(f)", "(g)", "(h)", "(i)", "(j)", "(k)", "(l)", "(m)"};
        if (t == 0 || t == 1) {
            List<SeasonalReport.Season> list = new ArrayList<>(rep.seasons);
            int n0 = list.size();
            int cols = n0 <= 2 ? n0 : n0 <= 4 ? 2 : n0 <= 6 ? 3 : 4, rows = (int) Math.ceil(n0 / (double) cols);
            if (n0 > 1 && cols * rows > n0) list.add(rep.all);
            if (t == 1 && cols * rows == n0) { list.add(rep.all); rows = (int) Math.ceil(list.size() / (double) cols); }
            double right = t == 0 ? 170 : 0, bottomRoom = t == 1 ? 78 : 12;
            double gw = W - 2 * m - right, gh = H - top - m - bottomRoom, gap = 10;
            double cw = (gw - (cols - 1) * gap) / cols, ch = (gh - (rows - 1) * gap) / rows;
            for (int i = 0; i < list.size(); i++) {
                double x = m + (i % cols) * (cw + gap), y = top + (i / cols) * (ch + gap);
                LayoutElement.PlotFrame f = new LayoutElement.PlotFrame(x, y, cw, ch, (t == 0 ? MAP : ROSE) + list.get(i).name);
                f.fill = null;
                pg.els.add(f);
                f.splitTexts(pg);
                if (i < tags.length)
                    pg.els.add(new LayoutElement.Text(x, y + 2, 24, 14, tags[i], new Font(Fonts.FAMILY, Font.BOLD, 11), 0));
            }
            if (t == 0) {
                double lx = W - m - right + 14;
                LayoutElement.KeyLegend dl = new LayoutElement.KeyLegend(lx, top + 20, right - 14, 24 + 15 * BREAKS.length, densityLegend());
                dl.title = "% of trajectories";
                dl.symbol = 2;
                pg.els.add(dl);
                String cle = clusterLegend();
                if (!cle.isEmpty()) {
                    int nk = cle.split("\n").length;
                    LayoutElement.KeyLegend cl = new LayoutElement.KeyLegend(lx, top + 50 + 15 * BREAKS.length, right - 14, 24 + 15 * nk, cle);
                    cl.title = "Mean cluster lines";
                    cl.symbol = 1;
                    pg.els.add(cl);
                }
                pg.els.add(new LayoutElement.NorthArrow(lx + 50, H - m - 120, 26, 40));
                LayoutElement.Text nt = new LayoutElement.Text(lx, H - m - 60, right - 14, 40,
                        "Star: receptor\nShading: % of the season's\ntrajectories passing each cell", new Font(Fonts.FAMILY, Font.PLAIN, 9), 0);
                pg.els.add(nt);
            } else {
                LayoutElement.KeyLegend dl = new LayoutElement.KeyLegend(m, H - m - 70, 190, 70, distanceLegend());
                dl.title = rep.forward ? "Distance of end point" : "Distance of origin";
                dl.symbol = 2;
                pg.els.add(dl);
                LayoutElement.Text nt = new LayoutElement.Text(m + 205, H - m - 20, 340, 14, directionNote(),
                        new Font(Fonts.FAMILY, Font.PLAIN, 9), 0);
                pg.els.add(nt);
            }
            return;
        }
        List<SeasonalReport.Season> list = new ArrayList<>();
        for (SeasonalReport.Season s : rep.seasons) if (s.clusters != null) list.add(s);
        if (list.isEmpty()) {
            pg.els.add(new LayoutElement.Text(m, top + 20, 400, 14, "Set 'Pathways (clusters) per season' above 0 and update the report.",
                    new Font(Fonts.FAMILY, Font.PLAIN, 11), 0));
            return;
        }
        double y = top;
        int no = 1;
        if (t == 2) {
            double ch = (H - top - m) / list.size() - 44;
            for (SeasonalReport.Season s : list) {
                LayoutElement.PlotFrame f = new LayoutElement.PlotFrame(m, y, W - 2 * m, ch, MONTH + s.name);
                f.fill = null;
                pg.els.add(f);
                f.splitTexts(pg);
                pg.els.add(new LayoutElement.Text(m, y + ch + 2, W - 2 * m, 30, "Fig. " + no++ + ". Percent of clusters for the trajectories "
                        + "associated with different months\nduring the " + lower(s.name) + ".", new Font("Serif", Font.PLAIN, 11), 0));
                y += ch + 44;
            }
        } else {
            BufferedImage bi = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
            Graphics2D mg = bi.createGraphics();
            mg.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            mg.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
            for (SeasonalReport.Season s : list) {
                pg.els.add(new LayoutElement.Text(m, y, W - 2 * m, 16, "Table " + no++ + ". Path directions of the " + s.paths.size()
                        + " clusters during the " + lower(s.name), new Font("Serif", Font.PLAIN, 11), 0));
                y += 18;
                double th = drawPathTable(mg, s, 2, 2, W - 2 * m - 4) + 26;
                LayoutElement.PlotFrame f = new LayoutElement.PlotFrame(m, y, W - 2 * m, th, TABLE + s.name);
                f.fill = null;
                pg.els.add(f);
                y += th + 14;
            }
            mg.dispose();
        }
    }

    private static String lower(String s) { return s.isEmpty() ? s : Character.toLowerCase(s.charAt(0)) + s.substring(1); }

    /** Paper-style table of the cluster paths (Cluster | Path direction | Trajectories | Mean height). Returns its height. */
    double drawPathTable(Graphics2D g, SeasonalReport.Season s, double x, double y, double w) {
        Font f = new Font("Serif", Font.PLAIN, 10), fb = new Font("Serif", Font.BOLD, 10);
        g.setFont(f);
        FontMetrics fm = g.getFontMetrics();
        double c1 = 46, c3 = 82, c4 = 76, c2 = w - c1 - c3 - c4;
        double lh = fm.getHeight(), yy = y;
        g.setColor(Color.BLACK);
        g.setStroke(new BasicStroke(1.4f));
        g.draw(new Line2D.Double(x, yy, x + w, yy));
        yy += 3 + fm.getAscent();
        g.setFont(fb);
        g.drawString("Cluster", (float) x + 2, (float) yy);
        g.drawString("Path direction of the " + (rep.forward ? "forward" : "backward") + " trajectories", (float) (x + c1), (float) yy);
        g.drawString("Trajectories", (float) (x + c1 + c2 + 4), (float) yy);
        g.drawString("Mean height", (float) (x + c1 + c2 + c3 + 4), (float) yy);
        yy += fm.getDescent() + 3;
        g.setStroke(new BasicStroke(0.7f));
        g.draw(new Line2D.Double(x, yy, x + w, yy));
        g.setFont(f);
        for (SeasonalReport.ClusterPath cp : s.paths) {
            List<String> lines = wrap(cp.description, fm, c2 - 8);
            double rowTop = yy + 3;
            g.drawString("CL-" + (cp.cluster + 1), (float) x + 2, (float) (rowTop + fm.getAscent()));
            g.drawString(String.format(Locale.ROOT, "%d (%.0f%%)", cp.n, cp.pct), (float) (x + c1 + c2 + 4), (float) (rowTop + fm.getAscent()));
            g.drawString(String.format(Locale.ROOT, "%,.0f m", cp.meanHeight), (float) (x + c1 + c2 + c3 + 4), (float) (rowTop + fm.getAscent()));
            for (int i = 0; i < lines.size(); i++)
                g.drawString(lines.get(i), (float) (x + c1), (float) (rowTop + fm.getAscent() + i * lh));
            yy = rowTop + lines.size() * lh + 2;
        }
        g.setStroke(new BasicStroke(1.4f));
        g.draw(new Line2D.Double(x, yy, x + w, yy));
        return yy - y;
    }

    private static List<String> wrap(String text, FontMetrics fm, double width) {
        List<String> out = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : text.split(" ")) {
            String test = line.length() == 0 ? word : line + " " + word;
            if (fm.stringWidth(test) > width && line.length() > 0) { out.add(line.toString()); line = new StringBuilder(word); }
            else line = new StringBuilder(test);
        }
        if (line.length() > 0) out.add(line.toString());
        return out;
    }

    // ================================================================== maps

    /** Map extent: cells passed by at least 1% of the trajectories of any season (+ margin). */
    private double[] mapExtent() {
        double a = 1e9, b = -1e9, c = 1e9, d = -1e9;
        for (SeasonalReport.Season s : rep.seasons) {
            if (s.density == null) continue;
            for (int r = 0; r < rep.nRows; r++)
                for (int q = 0; q < rep.nCols; q++)
                    if (s.density[r][q] >= 1) {
                        double lon = rep.gridMinLon + q * rep.cell, lat = rep.gridMaxLat - r * rep.cell;
                        a = Math.min(a, lon); b = Math.max(b, lon + rep.cell); c = Math.min(c, lat - rep.cell); d = Math.max(d, lat);
                    }
        }
        if (a > b) return new double[]{60, 110, 0, 40};
        return new double[]{a, b, c, d};
    }

    private static Color classColor(int i) {
        Color[] ramp = MapStyle.PALETTES.get("Yellow-Orange-Red");
        return MapStyle.rampColor(ramp, (i + 0.6) / BREAKS.length, false, 0);
    }

    private class MapsPanel extends JPanel {
        double[] extent;
        MapsPanel() { setBackground(Color.WHITE); }
        @Override protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (rep != null) draw((Graphics2D) g, getWidth(), getHeight());
        }

        void draw(Graphics2D g, int w, int h) {
            g = (Graphics2D) g.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            double[] e = extent != null ? extent : mapExtent();
            List<SeasonalReport.Season> list = new ArrayList<>(rep.seasons);
            int n0 = list.size();
            int cols = n0 <= 2 ? n0 : n0 <= 4 ? 2 : n0 <= 6 ? 3 : 4, rows = (int) Math.ceil(n0 / (double) cols);
            if (n0 > 1 && cols * rows > n0) list.add(rep.all);       // fill the empty slot with all seasons
            int n = list.size();
            int top = 34, bottom = 46, gapX = 48, gapY = 34, left = 44;
            double cw = (w - left - 12 - (cols - 1) * gapX) / (double) cols;
            double ch = (h - top - bottom - (rows - 1) * gapY) / (double) rows;
            g.setColor(Color.BLACK);
            g.setFont(new Font(Fonts.FAMILY, Font.BOLD, 15));
            g.drawString("Trajectory frequency by season (% of the season's trajectories passing each "
                    + rep.cell + "° cell) with main pathways", left, 22);
            for (int i = 0; i < n; i++) {
                SeasonalReport.Season s = list.get(i);
                int r = i / cols, c = i % cols;
                Rectangle2D box = new Rectangle2D.Double(left + c * (cw + gapX), top + 18 + r * (ch + gapY), cw, ch - 34);
                SvgGraphics2D.setLayerPrefix(g, s.name + " - ");
                drawSeasonMap(g, box, s, e);
            }
            SvgGraphics2D.setLayerPrefix(g, "");
            SvgGraphics2D.layer(g, "Legend");
            // legend
            int lx = left, ly = h - 30;
            g.setFont(new Font(Fonts.FAMILY, Font.PLAIN, 11));
            g.setColor(Color.BLACK);
            g.drawString("% of trajectories:", lx, ly + 12);
            lx += 105;
            for (int i = 0; i < BREAKS.length; i++) {
                g.setColor(classColor(i));
                g.fillRect(lx, ly, 34, 16);
                g.setColor(Color.GRAY);
                g.drawRect(lx, ly, 34, 16);
                g.setColor(Color.BLACK);
                String t = i + 1 < BREAKS.length ? fmt(BREAKS[i]) + "-" + fmt(BREAKS[i + 1]) : "> " + fmt(BREAKS[i]);
                g.drawString(t, lx + 38, ly + 12);
                lx += 38 + g.getFontMetrics().stringWidth(t) + 14;
            }
            g.drawString("CL-1, CL-2 ...: mean cluster lines (main pathways, % of the season)   Star: receptor", lx + 10, ly + 12);
            g.dispose();
        }

        /** One season: frequency shading, pathways, receptor and the title above the box. */
        void drawSeasonMap(Graphics2D g, Rectangle2D box, SeasonalReport.Season s, double[] e) {
            ClusterPlotFrame.MapBox m = new ClusterPlotFrame.MapBox(e[0], e[1], e[2], e[3], box);
            SvgGraphics2D.layer(g, "Frequency shading and base map");
            ClusterPlotFrame.drawBaseMap(g, m, true, gg -> shade(gg, m, s));
            Shape clip = g.getClip();
            LayoutElement.clipTo(g, m.r);
            SvgGraphics2D.layer(g, "Cluster mean lines");
            if (s.clusters != null) drawPathways(g, m, s);
            SvgGraphics2D.layer(g, "Receptor");
            if (!s.idx.isEmpty()) {
                TdumpParser.Trajectory t0 = data.trajectories.get(s.idx.get(0));
                ClusterPlotFrame.sourceStar(g, m.x(t0.startLon), m.y(t0.startLat));
            }
            g.setClip(clip);
            LayoutElement.resync(g);
            SvgGraphics2D.layer(g, "Labels");
            if (s.clusters != null) drawPathwayLabels(g, m, s);
            boolean compact = box.getWidth() < 520;
            g.setFont(new Font(Fonts.FAMILY, Font.BOLD, compact ? 11 : 13));
            g.setColor(Color.BLACK);
            ClusterPlotFrame.label(g, compact ? s.name + " (" + String.format(Locale.ROOT, "%,d", s.idx.size()) + ")"
                            : s.name + "  -  " + String.format(Locale.ROOT, "%,d", s.idx.size()) + " trajectories",
                    box.getX(), box.getY() - 6, false, false, null);
        }

        private String fmt(double v) { return v == Math.rint(v) ? String.valueOf((int) v) : String.valueOf(v); }

        private void shade(Graphics2D g, ClusterPlotFrame.MapBox m, SeasonalReport.Season s) {
            if (s.density == null) return;
            for (int r = 0; r < rep.nRows; r++)
                for (int q = 0; q < rep.nCols; q++) {
                    double v = s.density[r][q];
                    if (v < BREAKS[0]) continue;
                    int cls = 0;
                    while (cls + 1 < BREAKS.length && v >= BREAKS[cls + 1]) cls++;
                    double lon = rep.gridMinLon + q * rep.cell, lat = rep.gridMaxLat - r * rep.cell;
                    double x0 = m.x(lon), x1 = m.x(lon + rep.cell), y0 = m.y(lat), y1 = m.y(lat - rep.cell);
                    g.setColor(classColor(cls));
                    g.fill(new Rectangle2D.Double(x0, y0, x1 - x0 + 0.6, y1 - y0 + 0.6));
                }
        }

        private void drawPathways(Graphics2D g, ClusterPlotFrame.MapBox m, SeasonalReport.Season s) {
            TrajectoryCluster.Result cl = s.clusters;
            for (int k = 0; k < cl.k; k++) {
                Color col = ClusterPlotFrame.COLORS[k % ClusterPlotFrame.COLORS.length];
                Path2D.Double p = new Path2D.Double();
                for (int j = 0; j < cl.nPoints; j++) {
                    double x = m.x(cl.meanLon[k][j]), y = m.y(cl.meanLat[k][j]);
                    if (j == 0) p.moveTo(x, y); else p.lineTo(x, y);
                }
                g.setColor(Color.WHITE);
                g.setStroke(new BasicStroke(ClusterPlotFrame.L(4), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(p);
                g.setColor(col);
                g.setStroke(new BasicStroke(ClusterPlotFrame.L(2.2), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(p);
                for (int j = 6; j < cl.nPoints; j += 6)
                    ClusterPlotFrame.symbol(g, k, m.x(cl.meanLon[k][j]), m.y(cl.meanLat[k][j]), 3.2 * LayoutElement.PlotStyle.marker);
            }
        }

        /** "CL-1 50%" at the far end of each mean line (a text box on the Layout page); none if off the map. */
        private void drawPathwayLabels(Graphics2D g, ClusterPlotFrame.MapBox m, SeasonalReport.Season s) {
            TrajectoryCluster.Result cl = s.clusters;
            int tot = 0;
            for (int c : cl.count) tot += c;
            g.setFont(new Font(Fonts.FAMILY, Font.BOLD, 11));
            FontMetrics fm = g.getFontMetrics();
            for (int k = 0; k < cl.k; k++) {
                int e = cl.nPoints - 1;
                double x = m.x(cl.meanLon[k][e]), y = m.y(cl.meanLat[k][e]) - 6;
                if (!m.r.contains(x, y + 6)) continue;
                String t = String.format(Locale.ROOT, "CL-%d %.0f%%", k + 1, 100.0 * cl.count[k] / Math.max(1, tot));
                g.setColor(ClusterPlotFrame.COLORS[k % ClusterPlotFrame.COLORS.length]);
                ClusterPlotFrame.label(g, t, x - fm.stringWidth(t) / 2.0, y, false, false, new Color(255, 255, 255, 210));
            }
        }
    }

    // ================================================================== clusters by month

    /** Per season: grouped bars, % of each month's trajectories in each cluster (CL-1 ... CL-k). */
    private class MonthPanel extends JPanel {
        static final int CHART_H = 330;
        MonthPanel() { setBackground(Color.WHITE); }

        int charts() {
            if (rep == null) return 0;
            int n = 0;
            for (SeasonalReport.Season s : rep.seasons) if (s.clusters != null) n++;
            return n;
        }

        int prefHeight(int w) { return Math.max(200, 40 + charts() * CHART_H); }

        @Override public Dimension getPreferredSize() {
            int w = getParent() != null ? getParent().getWidth() : 1200;
            return new Dimension(Math.max(600, w), prefHeight(w));
        }

        @Override protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (rep == null) return;
            if (charts() == 0) {
                g.setColor(Color.DARK_GRAY);
                g.drawString("Set 'Pathways (clusters) per season' above 0 to see this chart.", 20, 30);
                return;
            }
            draw((Graphics2D) g, getWidth(), prefHeight(getWidth()));
        }

        void draw(Graphics2D g, int w, int h) {
            g = (Graphics2D) g.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            int y0 = 10, fig = 1;
            for (SeasonalReport.Season s : rep.seasons) {
                if (s.clusters == null) continue;
                SvgGraphics2D.layer(g, "Chart - " + s.name);
                drawChart(g, s, rep.monthClusters(s, data.trajectories), 0, y0, w, CHART_H, fig++);
                y0 += CHART_H;
            }
            g.dispose();
        }

        void drawChart(Graphics2D g, SeasonalReport.Season s, SeasonalReport.MonthClusters mc,
                       int x, int y, int w, int h, int fig) {
            int k = s.clusters.k, nm = mc.months.size();
            boolean cap = fig > 0;
            Rectangle2D pr = new Rectangle2D.Double(x + 70, y + 14, w - 100, h - (cap ? 150 : 115));
            double maxPct = 0;
            for (int m = 0; m < nm; m++) for (int c = 0; c < k; c++) maxPct = Math.max(maxPct, mc.pct(m, c));
            double top = maxPct > 80 ? 100 : Math.max(20, Math.ceil(maxPct / 20) * 20);
            // axes and grid
            g.setFont(new Font(Fonts.FAMILY, Font.PLAIN, 11));
            FontMetrics fm = g.getFontMetrics();
            for (double v = 0; v <= top + 1e-6; v += 20) {
                double yy = pr.getMaxY() - v / top * pr.getHeight();
                g.setColor(v == 0 ? Color.BLACK : new Color(225, 225, 225));
                g.draw(new Line2D.Double(pr.getMinX(), yy, pr.getMaxX(), yy));
                g.setColor(Color.BLACK);
                String t = String.format(Locale.ROOT, "%.0f", v);
                g.drawString(t, (float) (pr.getMinX() - 6 - fm.stringWidth(t)), (float) (yy + 4));
            }
            g.draw(new Line2D.Double(pr.getMinX(), pr.getMinY(), pr.getMinX(), pr.getMaxY()));
            String yl = "% of clusters linked to each month";
            Font axf = g.getFont();
            if (fm.stringWidth(yl) > pr.getHeight() + 30) { g.setFont(new Font(Fonts.FAMILY, Font.PLAIN, 9)); fm = g.getFontMetrics(); }
            if (fm.stringWidth(yl) > pr.getHeight() + 30) yl = "% of clusters";
            ClusterPlotFrame.label(g, yl, pr.getMinX() - 40, pr.getCenterY() + fm.stringWidth(yl) / 2.0, true, true, null);
            g.setFont(axf);
            fm = g.getFontMetrics();
            // grouped bars
            double slot = pr.getWidth() / Math.max(1, nm);
            double bw = Math.max(1.5, slot * 0.8 / k);
            for (int m = 0; m < nm; m++) {
                double sx = pr.getMinX() + m * slot + slot * 0.1;
                for (int c = 0; c < k; c++) {
                    double v = mc.pct(m, c);
                    double bh = v / top * pr.getHeight();
                    g.setColor(ClusterPlotFrame.COLORS[c % ClusterPlotFrame.COLORS.length]);
                    g.fill(new Rectangle2D.Double(sx + c * bw, pr.getMaxY() - bh, bw * 0.92, bh));
                }
                // month label, rotated
                String t = mc.months.get(m);
                double lx = pr.getMinX() + (m + 0.5) * slot + fm.getAscent() / 2.0 - 1, ly = pr.getMaxY() + 6 + fm.stringWidth(t);
                g.setColor(Color.BLACK);
                g.draw(new Line2D.Double(pr.getMinX() + (m + 0.5) * slot, pr.getMaxY(), pr.getMinX() + (m + 0.5) * slot, pr.getMaxY() + 3));
                g.translate(lx, ly);
                g.rotate(-Math.PI / 2);
                g.drawString(t, 0, 0);
                g.rotate(Math.PI / 2);
                g.translate(-lx, -ly);
            }
            // legend
            double lgx = pr.getMinX() + 10, lgy = pr.getMaxY() + 62;
            g.setFont(new Font(Fonts.FAMILY, Font.PLAIN, 12));
            fm = g.getFontMetrics();
            int tot = 0;
            for (int cnt : s.clusters.count) tot += cnt;
            for (int c = 0; c < k; c++) {
                g.setColor(ClusterPlotFrame.COLORS[c % ClusterPlotFrame.COLORS.length]);
                g.fill(new Rectangle2D.Double(lgx, lgy - 10, 12, 12));
                g.setColor(Color.BLACK);
                String t = String.format(Locale.ROOT, "CL-%d (%.0f%%)", c + 1, 100.0 * s.clusters.count[c] / Math.max(1, tot));
                g.drawString(t, (float) (lgx + 16), (float) lgy);
                lgx += 16 + fm.stringWidth(t) + 22;
            }
            // caption
            g.setFont(new Font("Serif", Font.PLAIN, 13));
            if (!cap) return;
            String cap1 = "Fig. " + fig + ". ";
            g.setColor(Color.BLACK);
            g.setFont(new Font("Serif", Font.PLAIN, 13));
            ClusterPlotFrame.label(g, cap1 + "Percent of clusters for the trajectories associated with different months during the "
                    + (s.name.isEmpty() ? "" : Character.toLowerCase(s.name.charAt(0)) + s.name.substring(1)) + ".",
                    pr.getMinX(), pr.getMaxY() + 90, false, false, null);
        }
    }

    // ================================================================== roses

    private static final Color[] DIST_COLORS = {new Color(116, 173, 209), new Color(253, 174, 97), new Color(215, 48, 39)};

    private class RosePanel extends JPanel {
        RosePanel() { setBackground(Color.WHITE); }
        @Override protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (rep != null) draw((Graphics2D) g, getWidth(), getHeight());
        }

        void draw(Graphics2D g, int w, int h) {
            g = (Graphics2D) g.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            List<SeasonalReport.Season> list = new ArrayList<>(rep.seasons);
            list.add(rep.all);
            int n = list.size();
            int cols = n <= 3 ? n : n <= 5 ? (n + 1) / 2 : n <= 8 ? 4 : 5, rows = (int) Math.ceil(n / (double) cols);
            int top = 34, bottom = 40;
            double cw = w / (double) cols, ch = (h - top - bottom) / (double) rows;
            double[] rs = ringScale();
            double outer = rs[0], ring = rs[1];
            g.setColor(Color.BLACK);
            g.setFont(new Font(Fonts.FAMILY, Font.BOLD, 15));
            g.drawString((rep.forward ? "Where the air went: % of trajectories by direction of the end point" : "Where the air came from: % of trajectories by direction of origin") + ", split by distance", 14, 22);
            for (int i = 0; i < n; i++) {
                SeasonalReport.Season s = list.get(i);
                double cx = (i % cols + 0.5) * cw, cy = top + (i / cols + 0.5) * ch + 8;
                double R = Math.min(cw, ch) / 2 - 30;
                if (R < 20) continue;
                SvgGraphics2D.layer(g, "Rose - " + s.name);
                drawRose(g, s, cx, cy, R, outer, ring);
            }
            SvgGraphics2D.layer(g, "Legend");
            int lx = 14, ly = h - 26;
            g.setFont(new Font(Fonts.FAMILY, Font.PLAIN, 11));
            for (int dc = 0; dc < 3; dc++) {
                g.setColor(DIST_COLORS[dc]);
                g.fillRect(lx, ly, 26, 14);
                g.setColor(Color.BLACK);
                String t = far().toLowerCase(Locale.ROOT) + " " + SeasonalReport.DIST_CLASSES[dc] + " away";
                g.drawString(t, lx + 30, ly + 11);
                lx += 30 + g.getFontMetrics().stringWidth(t) + 20;
            }
            g.drawString(directionNote(), lx + 10, ly + 11);
            g.dispose();
        }

        double[] ringScale() {
            double maxPct = 0;
            for (SeasonalReport.Season s : rep.seasons) for (double v : s.sectorPct) maxPct = Math.max(maxPct, v);
            for (double v : rep.all.sectorPct) maxPct = Math.max(maxPct, v);
            double ring = maxPct > 40 ? 20 : maxPct > 20 ? 10 : 5;
            return new double[]{Math.max(ring, Math.ceil(maxPct / ring) * ring), ring};
        }

        /** One rose: centre (cx, cy), radius R; outer ring value and ring step in %. Title above as a label. */
        void drawRose(Graphics2D g, SeasonalReport.Season s, double cx, double cy, double R, double outer, double ring) {
            g.setStroke(new BasicStroke(0.8f));
            g.setFont(new Font(Fonts.FAMILY, Font.PLAIN, 9));
            for (double v = ring; v <= outer + 1e-6; v += ring) {
                double rr = R * v / outer;
                g.setColor(new Color(220, 220, 220));
                g.draw(new Ellipse2D.Double(cx - rr, cy - rr, 2 * rr, 2 * rr));
                g.setColor(Color.GRAY);
                g.drawString(String.format(Locale.ROOT, "%.0f%%", v), (float) (cx + 2), (float) (cy - rr + 9));
            }
            for (int q = 0; q < 8; q++) {
                double a0 = Math.toRadians(q * 45 - 18), a1 = Math.toRadians(q * 45 + 18);
                double acc = 0;
                for (int dc = 0; dc < 3; dc++) {
                    double v = s.sectorDistPct[q][dc];
                    if (v <= 0) continue;
                    double r0 = R * acc / outer, r1 = R * (acc + v) / outer;
                    g.setColor(DIST_COLORS[dc]);
                    g.fill(wedge(cx, cy, r0, r1, a0, a1));
                    g.setColor(Color.WHITE);
                    g.setStroke(new BasicStroke(0.6f));
                    g.draw(wedge(cx, cy, r0, r1, a0, a1));
                    acc += v;
                }
                g.setColor(Color.BLACK);
                g.setFont(new Font(Fonts.FAMILY, Font.BOLD, 11));
                String lab = SeasonalReport.SECTORS[q];
                double la = Math.toRadians(q * 45);
                double lx = cx + Math.sin(la) * (R + 13), ly = cy - Math.cos(la) * (R + 13);
                FontMetrics fm = g.getFontMetrics();
                g.drawString(lab, (float) (lx - fm.stringWidth(lab) / 2.0), (float) (ly + fm.getAscent() / 2.0 - 1));
            }
            g.setColor(Color.BLACK);
            g.setFont(new Font(Fonts.FAMILY, Font.BOLD, 12));
            String t = s.name + "  (" + String.format(Locale.ROOT, "%,d", s.idx.size()) + ")";
            ClusterPlotFrame.label(g, t, cx - g.getFontMetrics().stringWidth(t) / 2.0, cy - R - 22, false, true, null);
        }

        private Shape wedge(double cx, double cy, double r0, double r1, double a0, double a1) {
            Path2D.Double p = new Path2D.Double();
            int steps = 10;
            for (int i = 0; i <= steps; i++) {
                double a = a0 + (a1 - a0) * i / steps;
                double x = cx + Math.sin(a) * r1, y = cy - Math.cos(a) * r1;
                if (i == 0) p.moveTo(x, y); else p.lineTo(x, y);
            }
            for (int i = steps; i >= 0; i--) {
                double a = a0 + (a1 - a0) * i / steps;
                p.lineTo(cx + Math.sin(a) * r0, cy - Math.cos(a) * r0);
            }
            p.closePath();
            return p;
        }
    }
}
