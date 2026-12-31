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
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.io.File;
import java.io.PrintWriter;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;

/** Settings, number-of-clusters (TSV) chart, statistics table and export for cluster analysis. */
public class ClusterDialog extends JDialog {

    private final TdumpParser.TdumpData data;
    private final double[] conc;          // may be null
    private final double threshold;       // polluted-day threshold (PSCF criterion)
    private final Consumer<TrajectoryCluster.Result> onResult;

    private final JSpinner kSpin = new JSpinner(new SpinnerNumberModel(4, 2, 12, 1));
    private final JComboBox<String> distBox = new JComboBox<>(new String[]{"HYSPLIT method (same result as cluster.exe)", "Euclidean (k-means)", "Angle (k-means)", "Ward (cos-latitude, hourly positions)",
            "Run HYSPLIT cluster.exe (very slow)"});
    private final TsvChart chart = new TsvChart();
    private final DefaultTableModel table = new DefaultTableModel();
    private TrajectoryCluster.Result result;

    /** Trajectories to report when clustering all loaded ones (null = report all). */
    private boolean[] keep;
    private TrajectoryCluster.Result fullResult;
    private String scope = "";

    public ClusterDialog(Frame owner, TdumpParser.TdumpData data, double[] conc, double threshold,
                         Consumer<TrajectoryCluster.Result> onResult, boolean[] keep, String scope) {
        this(owner, data, conc, threshold, onResult);
        this.keep = keep;
        this.scope = scope == null ? "" : scope;
        if (!this.scope.isEmpty()) setTitle("Cluster Analysis \u2013 " + this.scope);
    }

    public ClusterDialog(Frame owner, TdumpParser.TdumpData data, double[] conc, double threshold,
                         Consumer<TrajectoryCluster.Result> onResult) {
        super(owner, "Cluster Analysis", false);
        this.data = data;
        this.conc = conc;
        this.threshold = threshold;
        this.onResult = onResult;

        distBox.setSelectedIndex(3);
        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
        top.add(new JLabel("Number of clusters:"));
        top.add(kSpin);
        top.add(new JLabel("  Distance:"));
        top.add(distBox);
        JButton tsv = new JButton("Help choose (TSV curve)");
        JButton run = new JButton("Run Clustering");
        run.setFont(run.getFont().deriveFont(Font.BOLD));
        top.add(tsv);
        top.add(run);

        int n = TrajectoryCluster.commonLength(data.trajectories);
        JLabel info = new JLabel(String.format(Locale.ROOT, "  %d trajectories, %d points each are compared.%s",
                data.trajectories.size(), n,
                conc == null ? "  (Import concentrations to get mean values per cluster.)" : ""));
        info.setForeground(new Color(80, 80, 80));

        JTable t = new JTable(table);
        t.setRowHeight(22);
        JScrollPane sp = new JScrollPane(t);
        sp.setBorder(BorderFactory.createTitledBorder("Cluster statistics"));

        chart.setPreferredSize(new Dimension(360, 230));
        chart.setBorder(BorderFactory.createTitledBorder("Total spatial variance (TSV) vs number of clusters"));

        JPanel center = new JPanel(new BorderLayout(6, 6));
        center.add(sp, BorderLayout.CENTER);
        center.add(chart, BorderLayout.EAST);

        JButton plots = new JButton("HYSPLIT-style Plots...");
        plots.setFont(plots.getFont().deriveFont(Font.BOLD));
        plots.addActionListener(e -> {
            if (result == null) { JOptionPane.showMessageDialog(this, "Run clustering first."); return; }
            new ClusterPlotFrame(this, data, result, GridSettings.receptor(data)).setVisible(true);
        });
        JButton exTraj = new JButton("Export trajectory list (CSV)");
        JButton exSum = new JButton("Export statistics (CSV)");
        JButton close = new JButton("Close");
        JPanel bottom = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        bottom.add(plots); bottom.add(exTraj); bottom.add(exSum); bottom.add(close);

        JPanel north = new JPanel(new BorderLayout());
        north.add(top, BorderLayout.NORTH);
        north.add(info, BorderLayout.SOUTH);

        getContentPane().setLayout(new BorderLayout(6, 6));
        getContentPane().add(north, BorderLayout.NORTH);
        getContentPane().add(center, BorderLayout.CENTER);
        getContentPane().add(bottom, BorderLayout.SOUTH);

        run.addActionListener(e -> runClustering());
        tsv.addActionListener(e -> runTsv());
        exTraj.addActionListener(e -> exportTrajectories());
        exSum.addActionListener(e -> exportSummary());
        close.addActionListener(e -> dispose());

        setSize(1080, 430);
        setLocationRelativeTo(owner);
    }

    private TrajectoryCluster.Distance dist() {
        int i = distBox.getSelectedIndex();
        return i == 0 ? TrajectoryCluster.Distance.HYSPLIT : i == 1 ? TrajectoryCluster.Distance.EUCLIDEAN
                : i == 2 ? TrajectoryCluster.Distance.ANGLE : i == 3 ? TrajectoryCluster.Distance.WARD : TrajectoryCluster.Distance.HYSPLIT_EXE;
    }

    /** Runs work in the background with a small log window (HYSPLIT can take minutes). */
    private <T> void background(String title, java.util.concurrent.Callable<T> job, Consumer<T> done) {
        JDialog d = new JDialog(this, title, false);
        JTextArea log = new JTextArea(10, 60);
        log.setEditable(false);
        log.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 11));
        JProgressBar bar = new JProgressBar();
        bar.setIndeterminate(true);
        d.getContentPane().add(bar, BorderLayout.NORTH);
        d.getContentPane().add(new JScrollPane(log), BorderLayout.CENTER);
        d.pack();
        d.setLocationRelativeTo(this);
        d.setVisible(true);
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        TrajectoryCluster.HYSPLIT_LOG = line -> SwingUtilities.invokeLater(() -> {
            log.append(line + "\n");
            log.setCaretPosition(log.getDocument().getLength());
        });
        new SwingWorker<T, Void>() {
            @Override protected T doInBackground() throws Exception { return job.call(); }
            @Override protected void done() {
                setCursor(Cursor.getDefaultCursor());
                TrajectoryCluster.HYSPLIT_LOG = null;
                try {
                    T r = get();
                    d.dispose();
                    done.accept(r);
                } catch (Exception ex) {
                    Throwable t = ex.getCause() != null ? ex.getCause() : ex;
                    log.append("\nERROR: " + t.getMessage() + "\n");
                    bar.setIndeterminate(false);
                    JOptionPane.showMessageDialog(ClusterDialog.this, t.getMessage(), "Cluster Analysis", JOptionPane.WARNING_MESSAGE);
                }
            }
        }.execute();
    }

    private void runTsv() {
        int maxK = Math.min(10, data.trajectories.size() - 1);
        TrajectoryCluster.Distance dd = dist();
        if (dd == TrajectoryCluster.Distance.HYSPLIT_EXE) HysplitCluster.ask(this);
        background("Total spatial variance", () -> TrajectoryCluster.tsvCurve(data.trajectories, maxK, dd, 42), v -> {
            chart.setValues(v);
            if (dd == TrajectoryCluster.Distance.HYSPLIT_EXE) {
                String sug = HysplitCluster.suggestions(maxK, null);
                if (!sug.isEmpty()) JOptionPane.showMessageDialog(this, "HYSPLIT (CLUSEND) suggests these numbers of clusters: " + sug,
                        "Cluster Analysis", JOptionPane.INFORMATION_MESSAGE);
            }
        });
    }

    private void runClustering() {
        int k = (Integer) kSpin.getValue();
        TrajectoryCluster.Distance dd = dist();
        if (dd == TrajectoryCluster.Distance.HYSPLIT_EXE) HysplitCluster.ask(this);
        background("Clustering (" + dd.label + ")", () -> TrajectoryCluster.run(data.trajectories, k, dd, 42), r -> {
            fullResult = r;
            result = keep == null ? fullResult : TrajectoryCluster.restrict(fullResult, keep, data.trajectories);
            fillTable();
            chart.mark(k);
            onResult.accept(result);
            if (result.excluded > 0) {
                JOptionPane.showMessageDialog(this, result.excluded + " trajectories were not clustered"
                        + (dd == TrajectoryCluster.Distance.HYSPLIT_EXE ? " by HYSPLIT (cluster 0)." : " (shorter than " + result.nPoints + " points)."),
                        "Cluster Analysis", JOptionPane.INFORMATION_MESSAGE);
            }
        });
    }

    /** Statistics per cluster: count, share, concentration summary, polluted share, mean height. */
    public static List<Object[]> stats(TrajectoryCluster.Result r, TdumpParser.TdumpData data,
                                       double[] conc, double threshold) {
        List<Object[]> rows = new ArrayList<>();
        int total = 0;
        for (int c : r.count) total += c;
        for (int c = 0; c < r.k; c++) {
            List<Double> v = new ArrayList<>();
            int polluted = 0;
            double hSum = 0; int hN = 0;
            for (int i = 0; i < r.assign.length; i++) {
                if (r.assign[i] != c) continue;
                for (TdumpParser.TrajectoryPoint p : data.trajectories.get(i).points) { hSum += p.alt; hN++; }
                if (conc != null && i < conc.length && !Double.isNaN(conc[i])) {
                    v.add(conc[i]);
                    if (conc[i] >= threshold) polluted++;
                }
            }
            Object mean = "", sd = "", med = "", pol = "", polPct = "";
            if (!v.isEmpty()) {
                double m = 0; for (double x : v) m += x; m /= v.size();
                double s = 0; for (double x : v) s += (x - m) * (x - m);
                s = v.size() > 1 ? Math.sqrt(s / (v.size() - 1)) : 0;
                Collections.sort(v);
                double md = v.size() % 2 == 1 ? v.get(v.size() / 2) : (v.get(v.size() / 2 - 1) + v.get(v.size() / 2)) / 2;
                mean = round(m); sd = round(s); med = round(md);
                pol = polluted;
                polPct = round(100.0 * polluted / v.size());
            }
            rows.add(new Object[]{"C" + (c + 1), r.count[c], round(100.0 * r.count[c] / Math.max(1, total)),
                    v.size(), mean, sd, med, pol, polPct, round(hN > 0 ? hSum / hN : 0)});
        }
        return rows;
    }

    public static final String[] COLS = {"Cluster", "Trajectories", "% of all", "With conc.", "Mean conc.",
            "SD", "Median", "Polluted (n)", "Polluted (%)", "Mean height (m)"};

    static final String[] SHORT = {"Cluster", "Trajs", "%", "N conc.", "Mean", "SD", "Median",
            "Polluted n", "Polluted %", "Height m"};

    private void fillTable() {
        List<Object[]> rows = stats(result, data, conc, threshold);
        if (keep == null || fullResult == null) { table.setDataVector(rows.toArray(new Object[0][]), SHORT); return; }
        int tot = 0;
        for (int c : fullResult.count) tot += c;
        String[] cols = new String[SHORT.length + 2];
        System.arraycopy(SHORT, 0, cols, 0, SHORT.length);
        cols[SHORT.length] = "All loaded";
        cols[SHORT.length + 1] = "All %";
        Object[][] out = new Object[rows.size()][];
        for (int i = 0; i < rows.size(); i++) {
            Object[] r = rows.get(i);
            out[i] = Arrays.copyOf(r, r.length + 2);
            out[i][r.length] = fullResult.count[i];
            out[i][r.length + 1] = round(100.0 * fullResult.count[i] / Math.max(1, tot));
        }
        table.setDataVector(out, cols);
    }

    private static double round(double v) { return Math.round(v * 100) / 100.0; }

    private File chooseCsv(String name) {
        JFileChooser fc = new JFileChooser();
        fc.setFileFilter(new FileNameExtensionFilter("CSV file", "csv"));
        fc.setSelectedFile(new File(name));
        return Dialogs.save(fc, this, "csv");
    }

    private void exportTrajectories() {
        if (result == null) { JOptionPane.showMessageDialog(this, "Run clustering first."); return; }
        File f = chooseCsv("cluster_trajectories.csv");
        if (f == null) return;
        try (PrintWriter w = new PrintWriter(f, "UTF-8")) {
            w.println("trajectory,start_date,start_hour,start_lat,start_lon,start_height,cluster"
                    + (conc != null ? ",concentration,polluted" : ""));
            for (int i = 0; i < data.trajectories.size(); i++) {
                TdumpParser.Trajectory t = data.trajectories.get(i);
                StringBuilder sb = new StringBuilder();
                sb.append(i + 1).append(',')
                  .append(String.format(Locale.ROOT, "%04d-%02d-%02d,%d,%.4f,%.4f,%.1f,",
                          t.startYear, t.startMonth, t.startDay, t.startHour, t.startLat, t.startLon, t.startAlt))
                  .append(result.assign[i] >= 0 ? "C" + (result.assign[i] + 1) : "");
                if (conc != null) {
                    double c = i < conc.length ? conc[i] : Double.NaN;
                    sb.append(',').append(Double.isNaN(c) ? "" : String.valueOf(c))
                      .append(',').append(Double.isNaN(c) ? "" : (c >= threshold ? "1" : "0"));
                }
                w.println(sb);
            }
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Error: " + ex.getMessage());
        }
    }

    private void exportSummary() {
        if (result == null) { JOptionPane.showMessageDialog(this, "Run clustering first."); return; }
        File f = chooseCsv("cluster_statistics.csv");
        if (f == null) return;
        try (PrintWriter w = new PrintWriter(f, "UTF-8")) {
            w.println("# clusters=" + result.k + ", distance=" + result.distance.label + ", points per trajectory="
                    + result.nPoints + ", TSV=" + String.format(Locale.ROOT, "%.4f", result.tsv)
                    + (conc != null ? ", polluted threshold=" + threshold : ""));
            w.println(String.join(",", COLS));
            for (Object[] row : stats(result, data, conc, threshold)) {
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < row.length; i++) { if (i > 0) sb.append(','); sb.append(row[i]); }
                w.println(sb);
            }
            // mean path of each cluster
            w.println();
            w.println("cluster,point,hours_back,mean_lat,mean_lon,mean_height");
            for (int c = 0; c < result.k; c++)
                for (int j = 0; j < result.nPoints; j++)
                    w.println(String.format(Locale.ROOT, "C%d,%d,%d,%.4f,%.4f,%.1f", c + 1, j, j,
                            result.meanLat[c][j], result.meanLon[c][j], result.meanAlt[c][j]));
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Error: " + ex.getMessage());
        }
    }

    /** Line chart of TSV and its % change, to spot the "elbow" (a jump means clusters were merged that differ). */
    private static class TsvChart extends JPanel {
        double[] v;
        int marked = -1;
        void setValues(double[] v) { this.v = v; repaint(); }
        void mark(int k) { marked = k; repaint(); }

        @Override protected void paintComponent(Graphics g0) {
            super.paintComponent(g0);
            Graphics2D g = (Graphics2D) g0;
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            Insets in = getInsets();
            int x0 = in.left + 50, y0 = in.top + 10, w = getWidth() - in.left - in.right - 65, h = getHeight() - in.top - in.bottom - 45;
            g.setFont(new Font(Fonts.FAMILY, Font.PLAIN, 10));
            if (v == null) {
                g.setColor(Color.GRAY);
                g.drawString("Click 'Help choose (TSV curve)'.", x0, y0 + h / 2);
                g.drawString("Choose k where one more cluster adds little (small red %).", x0, y0 + h / 2 + 14);
                return;
            }
            int maxK = v.length - 1;
            double max = v[1];
            g.setColor(Color.DARK_GRAY);
            g.drawLine(x0, y0 + h, x0 + w, y0 + h);
            g.drawLine(x0, y0, x0, y0 + h);
            for (int k = 1; k <= maxK; k++) {
                int x = x0 + (int) Math.round((k - 1) * w / (double) Math.max(1, maxK - 1));
                g.drawString(String.valueOf(k), x - 3, y0 + h + 13);
            }
            g.drawString("Number of clusters", x0 + w / 2 - 40, y0 + h + 27);
            for (int t = 0; t <= 4; t++) {
                int y = y0 + h - t * h / 4;
                g.drawString(String.format(Locale.ROOT, "%.0f%%", 100.0 * t / 4), x0 - 32, y + 4);
            }
            int px = -1, py = -1;
            for (int k = 1; k <= maxK; k++) {
                int x = x0 + (int) Math.round((k - 1) * w / (double) Math.max(1, maxK - 1));
                int y = y0 + h - (int) Math.round(h * v[k] / max);
                g.setColor(new Color(55, 126, 184));
                if (px >= 0) { g.setStroke(new BasicStroke(2f)); g.drawLine(px, py, x, y); }
                g.fillOval(x - 3, y - 3, 6, 6);
                if (k > 1 && v[k] > 0) {
                    double pct = 100.0 * (v[k - 1] - v[k]) / v[k - 1];
                    g.setColor(new Color(200, 60, 40));
                    g.drawString(String.format(Locale.ROOT, "%.0f", pct), x - 6, y - 6);
                }
                if (k == marked) {
                    g.setColor(new Color(228, 26, 28));
                    g.setStroke(new BasicStroke(1.5f));
                    g.drawOval(x - 6, y - 6, 12, 12);
                }
                px = x; py = y;
            }
            g.setColor(new Color(200, 60, 40));
            g.drawString("red: % drop in TSV from k-1", x0 + w - 150, y0 + 10);
        }
    }
}
