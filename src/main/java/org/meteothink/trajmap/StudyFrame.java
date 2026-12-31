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
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.datatransfer.*;
import java.io.File;
import java.util.*;
import java.util.List;
import java.util.prefs.Preferences;

/**
 * "AQI & Transport Study" window: links a daily AQI series to HYSPLIT trajectories and dispersion
 * runs and produces the manuscript figures, tables, key numbers, derived data and GIS layers.
 */
public class StudyFrame extends JFrame {

    final Preferences prefs = Preferences.userNodeForPackage(StudyFrame.class).node("study");

    StudyEngine engine;
    StudyFigures figs;
    StudyTables tabs;
    List<StudyTables.Table> tables = new ArrayList<>();

    final DefaultListModel<String> items = new DefaultListModel<>();
    final JList<String> list = new JList<>(items);
    final CardLayout cards = new CardLayout();
    final JPanel view = new JPanel(cards);
    final FigurePanel figPanel = new FigurePanel();
    final TablePanel tablePanel = new TablePanel();
    final JEditorPane html = new JEditorPane("text/html", "");
    final JLabel status = new JLabel(" ");
    LayoutTab layoutTab;
    final JComboBox<String> layoutFig = new JComboBox<>(StudyFigures.TITLES);
    final JCheckBox editTexts = new JCheckBox("Texts as editable boxes", true);
    final JCheckBox editLegend = new JCheckBox("Legend as editable item", true);
    final JTabbedPane tabsPane = new JTabbedPane();

    public StudyFrame() {
        super("AQI & Transport Study (figures, tables and numbers for the paper)");
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        JToolBar tb = new JToolBar();
        tb.setFloatable(false);
        JButton in = new JButton("Inputs & Settings..."), run = new JButton("Run analysis"), ex = new JButton("Export selected..."),
                all = new JButton("Export all..."), copy = new JButton("Copy table (for Word/Excel)"), tstyle = new JButton("Table style...");
        tb.add(in); tb.add(run); tb.addSeparator(); tb.add(ex); tb.add(all); tb.add(copy); tb.add(tstyle);
        tstyle.addActionListener(e -> tableStyle());
        if (!prefs.getBoolean("fontTNR", false)) {        // one-time switch of saved styles to the new default font
            if ("Arial".equals(prefs.get("t.family", "Arial"))) prefs.put("t.family", Fonts.FAMILY);
            if ("Arial".equals(prefs.get("f2.family", ""))) prefs.put("f2.family", "");
            prefs.putBoolean("fontTNR", true);
        }
        StudyTables.STYLE = StudyTables.Style.load(prefs);
        JButton f2 = new JButton("Figure 2 style...");
        tb.add(f2);
        f2.addActionListener(e -> fig2Style());
        StudyFigures.FIG2 = StudyFigures.Fig2Style.load(prefs);
        JButton ms = new JButton("Map style (smooth image)...");
        tb.add(ms);
        ms.addActionListener(e -> mapStyle());
        StudyFigures.MAP = StudyFigures.MapStyle.load(prefs);
        JButton cst = new JButton("Chart colours (Fig 6, 7)...");
        tb.add(cst);
        cst.addActionListener(e -> chartStyle());
        StudyFigures.CHART = StudyFigures.ChartStyle.load(prefs);
        JButton cl = new JButton("Cluster layout (HYSPLIT style)...");
        tb.add(cl);
        cl.addActionListener(e -> clusterLayout());
        tb.addSeparator();
        JButton help = new JButton("Help & tutorial");
        help.setToolTipText("Tutorial, methods, licence and copyright (F1)");
        help.addActionListener(e -> HelpDialog.show(this, 0));
        tb.add(help);
        getRootPane().registerKeyboardAction(e -> HelpDialog.show(this, 0), KeyStroke.getKeyStroke("F1"), JComponent.WHEN_IN_FOCUSED_WINDOW);
        in.addActionListener(e -> { if (inputs()) analyse(); });
        run.addActionListener(e -> analyse());
        ex.addActionListener(e -> exportSelected());
        all.addActionListener(e -> exportAll());
        copy.addActionListener(e -> copyTable());

        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.addListSelectionListener(e -> { if (!e.getValueIsAdjusting()) showItem(); });
        JScrollPane ls = new JScrollPane(list);
        ls.setPreferredSize(new Dimension(330, 400));

        html.setEditable(false);
        view.add(new JScrollPane(figPanel), "fig");
        view.add(new JScrollPane(html), "html");
        view.add(new JScrollPane(tablePanel), "table");
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, ls, view);
        split.setDividerLocation(330);

        layoutTab = new LayoutTab(null, true);
        layoutTab.page.defaultBuilder = this::buildPage;
        layoutTab.page.figureFontSetter = fam -> {
            StudyFigures.family = Fonts.FAMILY;
            StudyTables.STYLE.family = Fonts.FAMILY;
            StudyTables.STYLE.save(prefs);
            if (figPanel != null) figPanel.repaint();
            if (tablePanel != null) tablePanel.repaint();
        };
        layoutTab.page.pageChangeHandler = (w, h) -> {
            LayoutPanel pg = layoutTab.page;
            if (pg.els.isEmpty()) { pageOverride = new double[]{w, h}; return false; }
            Object[] opts = {"Rebuild the page for this size", "Keep my edits, scale evenly", "Cancel"};
            int r = JOptionPane.showOptionDialog(this, "The page size is changing. Rebuild the figure page so it fills the new page?\n"
                    + "(Rebuilding replaces the items on the page; Undo brings them back.)", "Page size",
                    JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, opts, opts[0]);
            if (r == 0) { pageOverride = new double[]{w, h}; pg.buildDefault(); }
            else if (r == 1) { pageOverride = new double[]{w, h}; pg.setPageUniform(w, h); }
            SwingUtilities.invokeLater(layoutTab::shown);
            return true;
        };
        JPanel lt = new JPanel(new BorderLayout());
        JPanel lbar = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
        JButton build = new JButton("Build page");
        lbar.add(new JLabel("Page with figure or table:"));
        lbar.add(layoutFig);
        lbar.add(editTexts);
        lbar.add(editLegend);
        lbar.add(build);
        editTexts.setToolTipText("Panel titles, axis labels and notes become text boxes: double-click to change the words, font, size or colour; drag to move");
        editLegend.setToolTipText("The colour key becomes a Legend item: change its title, labels, colours, fonts, size and place");
        build.addActionListener(e -> { layoutTab.page.buildDefault(); layoutTab.shown(); });
        JPanel north = new JPanel(new BorderLayout());
        north.add(lbar, BorderLayout.NORTH);
        north.add(new JLabel("<html><font color=#555>&nbsp;&nbsp;Double-click any title, label, caption or legend to edit its text, font and colour; drag to move; "
                + "the Add bar adds more text, legends, a north arrow or pictures. Export from the Layout toolbar (PDF, SVG for Illustrator, PNG).</font></html>"), BorderLayout.SOUTH);
        lt.add(north, BorderLayout.NORTH);
        lt.add(layoutTab, BorderLayout.CENTER);

        tabsPane.addTab("Figures and tables", split);
        tabsPane.addTab("Layout", lt);
        tabsPane.addChangeListener(e -> { if (tabsPane.getSelectedIndex() == 1) layoutTab.shown(); });

        JPanel south = new JPanel(new BorderLayout());
        south.setBorder(new EmptyBorder(3, 8, 3, 8));
        south.add(status, BorderLayout.CENTER);
        getContentPane().add(tb, BorderLayout.NORTH);
        getContentPane().add(tabsPane, BorderLayout.CENTER);
        getContentPane().add(south, BorderLayout.SOUTH);
        setSize(1250, 860);
        setLocationRelativeTo(null);
        html.setText("<html><body style='font-family:Arial;font-size:11pt;margin:18px'><h2>AQI &amp; Transport Study</h2>"
                + "<p>Choose <b>Inputs &amp; Settings...</b> to point to:</p><ul>"
                + "<li>the file with daily values: AQI, PM2.5, PM10, a gas or any other daily series (date and value; hourly rows are averaged),</li>"
                + "<li>the backward and forward trajectory (tdump) folders,</li>"
                + "<li>the daily 72-hour and whole-month concentration (cdump) folders.</li></ul>"
                + "<p>Then <b>Run analysis</b>. The list on the left shows every figure, table and the key numbers of the paper. "
                + "Everything can be exported: figures as PNG, vector PDF and layered SVG (Illustrator), tables as CSV and Word-ready HTML, "
                + "plus the derived data and GIS layers.</p></body></html>");
        cards.show(view, "html");
    }

    // ------------------------------------------------------------------ inputs

    String defAqi() {
        String plug = "";
        try {
            File jar = new File(StudyFrame.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            File f = findAqi(new File(jar.getParentFile(), "study"), 1, StudyInputs.settings(prefs).quantity);
            if (f != null) plug = f.getPath();
        } catch (Exception ignored) { }
        return plug;
    }

    boolean inputs() {
        StudyInputs in = new StudyInputs(prefs, defAqi());
        while (JOptionPane.showConfirmDialog(this, in, "Inputs & Settings", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION) {
            String wrong = in.save();
            if (wrong == null) return true;
            JOptionPane.showMessageDialog(this, wrong, "Inputs & Settings", JOptionPane.ERROR_MESSAGE);
        }
        return false;
    }

    /** {aqi csv, backward folder, forward folder, daily cdump folder, monthly cdump folder} found under root (null = not found). */
    static String[] fillFromFolder(File root, String quantity) {
        String[] out = new String[5];
        File traj = firstDir(root, "01-Trajectories", "Trajectories", "tdump");
        if (traj == null) traj = root;
        File b = child(traj, "Backward"), f = child(traj, "Forward");
        if (b != null && hasFile(b, "tdump")) out[1] = b.getPath();
        if (f != null && hasFile(f, "tdump")) out[2] = f.getPath();
        File d = firstDir(root, "02-Daily-Concentration", "Daily");
        File m = firstDir(root, "03-Monthly-Concentration", "Month");
        if (d != null && hasFile(d, "cdump")) out[3] = d.getPath();
        if (m != null && hasFile(m, "cdump")) out[4] = m.getPath();
        File a = findAqi(root, 2, quantity);
        if (a == null && root.getParentFile() != null) a = findAqi(root.getParentFile(), 2, quantity);
        if (a != null) out[0] = a.getPath();
        return out;
    }

    /** Start latitude and longitude of the first readable tdump file under the folder, or null. */
    static double[] startPoint(String folder) {
        if (folder == null) return null;
        try (java.util.stream.Stream<java.nio.file.Path> w = java.nio.file.Files.walk(new File(folder).toPath(), 4)) {
            for (java.nio.file.Path q : (Iterable<java.nio.file.Path>) w.filter(x -> x.getFileName().toString().toLowerCase(java.util.Locale.ROOT).startsWith("tdump")).sorted()::iterator)
                try { TdumpParser.Trajectory t = TdumpParser.parse(q.toFile()).trajectories.get(0); return new double[]{t.startLat, t.startLon}; } catch (java.io.IOException ex) { /* next file */ }
        } catch (Exception ex) { /* not found */ }
        return null;
    }

    static File child(File dir, String name) {
        File[] l = dir.listFiles(File::isDirectory);
        if (l != null) for (File x : l) if (x.getName().equalsIgnoreCase(name)) return x;
        return null;
    }

    /** A sub-folder with exactly the first name, else the first whose name contains one of the others. */
    static File firstDir(File root, String exact, String... contains) {
        File e = child(root, exact);
        if (e != null) return e;
        File[] l = root.listFiles(File::isDirectory);
        if (l == null) return null;
        java.util.Arrays.sort(l);
        for (String c : contains) for (File x : l) if (x.getName().toLowerCase(java.util.Locale.ROOT).contains(c.toLowerCase(java.util.Locale.ROOT))) return x;
        return null;
    }

    static boolean hasFile(File dir, String prefix) {
        try (java.util.stream.Stream<java.nio.file.Path> w = java.nio.file.Files.walk(dir.toPath(), 4)) {
            return w.anyMatch(q -> q.getFileName().toString().toLowerCase(java.util.Locale.ROOT).startsWith(prefix));
        } catch (Exception ex) { return false; }
    }

    /** A text table whose header has a date column and a column with the daily values of the quantity. */
    static File findAqi(File dir, int depth, String quantity) {
        File best = null;
        StudyEngine.Settings set = new StudyEngine.Settings();
        set.quantity = quantity;
        try (java.util.stream.Stream<java.nio.file.Path> w = java.nio.file.Files.walk(dir.toPath(), depth)) {
            for (java.nio.file.Path q : (Iterable<java.nio.file.Path>) w.filter(x -> x.toString().toLowerCase(java.util.Locale.ROOT).matches(".*\\.(csv|txt|tsv)")).sorted()::iterator) {
                String h;
                try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(java.nio.file.Files.newInputStream(q), java.nio.charset.StandardCharsets.UTF_8))) { h = r.readLine(); }
                catch (Exception ex) { continue; }
                if (h == null) continue;
                h = h.replace("\uFEFF", "");
                boolean val = true;
                try { StudyEngine.dailyColumns(StudyEngine.splitCsv(h, StudyEngine.separator(h)), set); } catch (java.io.IOException ex) { val = false; }
                if (val && h.toLowerCase(java.util.Locale.ROOT).contains("date")) {
                    if (q.getFileName().toString().toLowerCase(java.util.Locale.ROOT).contains("provenance")) return q.toFile();
                    if (best == null) best = q.toFile();
                }
            }
        } catch (Exception ex) { }
        return best;
    }

    static List<File> files(String s) {
        List<File> out = new ArrayList<>();
        for (String p : s.split(";")) if (!p.trim().isEmpty()) out.add(new File(p.trim()));
        return out;
    }

    // ------------------------------------------------------------------ run

    void analyse() {
        if (prefs.get("aqi", null) == null && !inputs()) return;
        StudyEngine eng = new StudyEngine(StudyInputs.settings(prefs));
        if (eng.set.clusterMethod == 2) HysplitCluster.ask(this);
        JDialog prog = new JDialog(this, "AQI & Transport Study", false);
        JLabel msg = new JLabel("Reading inputs...");
        msg.setBorder(new EmptyBorder(14, 16, 14, 16));
        JProgressBar bar = new JProgressBar();
        bar.setIndeterminate(true);
        JPanel pp = new JPanel(new BorderLayout(6, 6));
        pp.add(msg, BorderLayout.NORTH);
        pp.add(bar, BorderLayout.CENTER);
        pp.setBorder(new EmptyBorder(6, 6, 10, 6));
        prog.setContentPane(pp);
        prog.setSize(460, 110);
        prog.setLocationRelativeTo(this);
        List<String> notes = new ArrayList<>();
        SwingWorker<Void, String> w = new SwingWorker<Void, String>() {
            double[] start;          // where the trajectories start, if that is not the receptor

            @Override
            protected Void doInBackground() throws Exception {
                java.util.function.Consumer<String> pr = this::publish;
                String a = prefs.get("aqi", "").trim();
                if (!a.isEmpty()) { publish("Reading the daily values"); eng.aqi = StudyEngine.readAqi(new File(a), eng.set, eng.notes); }
                String b = prefs.get("back", "").trim();
                if (!b.isEmpty()) {
                    publish("Reading backward trajectories");
                    eng.back = StudyEngine.readTracks(files(b), true, prefs.get("backF", ""), pr);
                    if (eng.back.n() == 0) notes.add("No backward trajectories found in " + b);
                    StudyEngine.readNotes(eng.back, notes);
                }
                String f = prefs.get("fwd", "").trim();
                if (!f.isEmpty()) {
                    publish("Reading forward trajectories");
                    eng.fwd = StudyEngine.readTracks(files(f), false, prefs.get("fwdF", ""), pr);
                    if (eng.fwd.n() == 0) notes.add("No forward trajectories found in " + f);
                    StudyEngine.readNotes(eng.fwd, notes);
                }
                List<File> cd = new ArrayList<>();
                cd.addAll(files(prefs.get("daily", "")));
                cd.addAll(files(prefs.get("month", "")));
                if (!cd.isEmpty()) {
                    publish("Reading concentration files");
                    List<String> probs = new ArrayList<>();
                    eng.readDispersion(cd, pr, probs);
                    if (!probs.isEmpty()) notes.add(probs.size() + " concentration files skipped (first: " + probs.get(0) + ")");
                }
                for (StudyEngine.Tracks t : Arrays.asList(eng.back, eng.fwd))
                    if (t != null && t.n() > 0 && t.nHours != 72) notes.add(t.direction + " trajectories are " + t.nHours + " h long; the statistics use all " + t.nHours + " h.");
                StudyEngine.Tracks used = eng.back != null && eng.back.n() > 0 ? eng.back : eng.fwd;
                for (String s : new String[]{StudyEngine.receptorNote(eng.set, used), StudyEngine.utcNote(eng.set, used), StudyEngine.limitNote(eng.set, eng.aqi)}) if (s != null) eng.notes.add(s);
                start = StudyEngine.wrongReceptor(eng.set, used);
                eng.compute(pr);
                return null;
            }

            @Override
            protected void process(List<String> c) { msg.setText(c.get(c.size() - 1)); }

            @Override
            protected void done() {
                prog.dispose();
                try {
                    get();
                    engine = eng;
                    notes.addAll(eng.notes);
                    if (!eng.clusterMethodUsed.isEmpty()) notes.add(0, "Clustering: " + eng.clusterMethodUsed + ".");
                    figs = new StudyFigures(eng);
                    String outside = eng.aqi == null ? null : figs.axisNote();
                    if (outside != null) notes.add(outside);
                    tabs = new StudyTables(eng);
                    tables = tabs.all();
                    fillList();
                    registerPlots();
                    status.setText(String.format(Locale.ROOT, " %s: %s days  |  backward %d, forward %d tracks  |  %d concentration files%s",
                            eng.quantity().name, eng.aqi == null ? "\u2014" : String.valueOf(eng.aqi.n), eng.back == null ? 0 : eng.back.n(), eng.fwd == null ? 0 : eng.fwd.n(),
                            eng.runs.size(), notes.isEmpty() ? "" : "  |  " + notes.size() + " note(s)"));
                    if (start != null) {
                        Object[] choice = {"Use detected point and run again", "Keep my receptor"};
                        if (JOptionPane.showOptionDialog(StudyFrame.this, noteBox(notes), "Please check the receptor", JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, choice, choice[0]) == 0) {
                            prefs.putDouble("lat0", start[0]); prefs.putDouble("lon0", start[1]);
                            analyse();
                        }
                    } else if (notes.size() > 1 || !eng.notes.isEmpty() || outside != null) JOptionPane.showMessageDialog(StudyFrame.this, noteBox(notes), "Notes", JOptionPane.INFORMATION_MESSAGE);
                } catch (Exception ex) {
                    Throwable t = ex.getCause() != null ? ex.getCause() : ex;
                    t.printStackTrace();
                    JOptionPane.showMessageDialog(StudyFrame.this, noteBox(java.util.Collections.singletonList("Analysis failed: " + (t instanceof java.io.IOException || t instanceof IllegalStateException ? t.getMessage() : t))), "AQI & Transport Study", JOptionPane.ERROR_MESSAGE);
                }
            }
        };
        prog.setVisible(true);
        w.execute();
    }

    /** The notes of a run, wrapped, one paragraph each. */
    static JComponent noteBox(List<String> notes) {
        JTextArea t = new JTextArea(String.join("\n\n", notes), 0, 70);
        t.setLineWrap(true); t.setWrapStyleWord(true); t.setEditable(false); t.setOpaque(false);
        t.setFont(new JLabel().getFont());
        t.setSize(new Dimension(620, Short.MAX_VALUE));
        JScrollPane s = new JScrollPane(t);
        s.setBorder(null);
        s.setPreferredSize(new Dimension(650, Math.min(420, t.getPreferredSize().height + 8)));
        return s;
    }

    void fillList() {
        items.clear();
        for (int i = 0; i < StudyFigures.TITLES.length; i++) items.addElement((figs.available(i) ? "" : "(no data) ") + figs.title(i));
        for (StudyTables.Table t : tables) items.addElement(t.title);
        items.addElement("Key numbers for the text");
        list.setSelectedIndex(0);
        int keep = layoutFig.getSelectedIndex();
        DefaultComboBoxModel<String> m = new DefaultComboBoxModel<>();
        for (int i = 0; i < StudyFigures.TITLES.length; i++) m.addElement(figs.title(i));
        for (StudyTables.Table t : tables) m.addElement(t.title);
        layoutFig.setModel(m);
        layoutFig.setSelectedIndex(Math.max(0, Math.min(keep, m.getSize() - 1)));
    }

    int selFigure() { int i = list.getSelectedIndex(); return i >= 0 && i < StudyFigures.TITLES.length ? i : -1; }

    StudyTables.Table selTable() {
        int i = list.getSelectedIndex() - StudyFigures.TITLES.length;
        return i >= 0 && i < tables.size() ? tables.get(i) : null;
    }

    boolean selSummary() { return engine != null && list.getSelectedIndex() == items.size() - 1; }

    void showItem() {
        if (engine == null) return;
        int f = selFigure();
        if (f >= 0) { figPanel.fig = f; figPanel.revalidate(); figPanel.repaint(); cards.show(view, "fig"); return; }
        StudyTables.Table t = selTable();
        if (t != null) { tablePanel.table = t; tablePanel.revalidate(); tablePanel.repaint(); cards.show(view, "table"); return; }
        if (selSummary()) { html.setText(tabs.summaryHtml()); html.setCaretPosition(0); cards.show(view, "html"); }
    }

    class FigurePanel extends JPanel {
        int fig = -1;
        FigurePanel() { setBackground(new Color(0xE8EDF0)); }

        @Override
        public Dimension getPreferredSize() {
            if (fig < 0 || figs == null) return new Dimension(600, 400);
            double w = Math.max(600, getParent() == null ? 900 : getParent().getWidth() - 30);
            return new Dimension((int) w, (int) (w / StudyFigures.WIDTH * figs.height(fig)) + 30);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            super.paintComponent(g0);
            if (fig < 0 || figs == null) return;
            Graphics2D g = (Graphics2D) g0.create();
            double w = getWidth() - 30, s = w / StudyFigures.WIDTH;
            g.translate(15, 15);
            g.setColor(new Color(0, 0, 0, 30));
            g.fillRect(3, 3, (int) w, (int) (figs.height(fig) * s));
            g.scale(s, s);
            figs.draw(g, fig);
            g.dispose();
        }
    }

    class TablePanel extends JPanel {
        StudyTables.Table table;
        double zoom = 1.6;
        TablePanel() { setBackground(new Color(0xE8EDF0)); }

        @Override
        public Dimension getPreferredSize() {
            if (table == null) return new Dimension(600, 400);
            double[] d = measure(table);
            return new Dimension((int) (d[0] * zoom) + 60, (int) (d[1] * zoom) + 60);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            super.paintComponent(g0);
            if (table == null) return;
            Graphics2D g = (Graphics2D) g0.create();
            double[] d = measure(table);
            g.setColor(Color.WHITE);
            g.fillRect(20, 20, (int) (d[0] * zoom) + 20, (int) (d[1] * zoom) + 20);
            g.translate(30, 30);
            g.scale(zoom, zoom);
            table.draw(g, StudyTables.STYLE);
            g.dispose();
        }
    }

    /** Font, colours and lines of all tables, with a live preview. */
    void tableStyle() {
        StudyTables.Style st = StudyTables.STYLE.copy();
        StudyTables.Table sample = selTable() != null ? selTable() : tables.isEmpty() ? null : tables.get(0);
        String[] fams = GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames();
        JComboBox<String> fam = new JComboBox<>(fams);
        fam.setSelectedItem(st.family);
        JSpinner size = new JSpinner(new SpinnerNumberModel(st.size, 5.0, 24.0, 0.5));
        JSpinner lw = new JSpinner(new SpinnerNumberModel(st.lineWidth, 0.25, 5.0, 0.25));
        JSpinner pad = new JSpinner(new SpinnerNumberModel(st.padding, 1, 15, 1));
        JComboBox<String> rules = new JComboBox<>(new String[]{"Journal: lines above and below the header and at the end",
                "Line under every row", "Full grid (all cell borders)"});
        rules.setSelectedIndex(st.rules);
        JCheckBox tb = new JCheckBox("Bold title", st.titleBold), hb = new JCheckBox("Bold header", st.headBold),
                fb = new JCheckBox("Bold first column", st.firstBold), stripe = new JCheckBox("Striped rows", st.stripe);
        Color[][] col = {{st.text}, {st.titleColor}, {st.noteColor}, {st.headBg}, {st.headText}, {st.body}, {st.stripeBg}, {st.line}};
        String[] names = {"Text", "Title", "Note", "Header background", "Header text", "Table background", "Stripe colour", "Line colour"};
        JPanel preview = new JPanel() {
            @Override protected void paintComponent(Graphics g0) {
                super.paintComponent(g0);
                if (sample == null) return;
                Graphics2D g = (Graphics2D) g0.create();
                g.setColor(Color.WHITE); g.fillRect(0, 0, getWidth(), getHeight());
                StudyTables.Style cur = read(st, fam, size, lw, pad, rules, tb, hb, fb, stripe, col);
                java.awt.image.BufferedImage bi = new java.awt.image.BufferedImage(1, 1, java.awt.image.BufferedImage.TYPE_INT_RGB);
                Graphics2D gm = bi.createGraphics();
                double[] d = sample.draw(gm, cur);
                gm.dispose();
                double sc = Math.min(1.4, Math.min((getWidth() - 20) / d[0], (getHeight() - 20) / d[1]));
                g.translate(10, 10); g.scale(sc, sc);
                sample.draw(g, cur);
                g.dispose();
            }
        };
        preview.setPreferredSize(new Dimension(620, 330));
        Runnable rp = preview::repaint;
        fam.addActionListener(e -> rp.run()); rules.addActionListener(e -> rp.run());
        for (JSpinner sp : new JSpinner[]{size, lw, pad}) sp.addChangeListener(e -> rp.run());
        for (JCheckBox c : new JCheckBox[]{tb, hb, fb, stripe}) c.addActionListener(e -> rp.run());
        JPanel colours = new JPanel(new GridLayout(0, 4, 6, 4));
        for (int i = 0; i < names.length; i++) {
            final int k = i;
            JButton b = new JButton(names[i]);
            b.setIcon(swatch(col[k][0]));
            b.setHorizontalAlignment(SwingConstants.LEFT);
            b.addActionListener(e -> {
                Color c = JColorChooser.showDialog(this, names[k], col[k][0]);
                if (c != null) { col[k][0] = c; b.setIcon(swatch(c)); rp.run(); }
            });
            colours.add(b);
        }
        JPanel p = new JPanel(new BorderLayout(6, 6));
        JPanel top = new JPanel(new GridBagLayout());
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(3, 4, 3, 4); g.anchor = GridBagConstraints.WEST;
        g.gridy = 0; g.gridx = 0; top.add(new JLabel("Font"), g); g.gridx = 1; top.add(fam, g);
        g.gridx = 2; top.add(new JLabel("Size (pt)"), g); g.gridx = 3; top.add(size, g);
        g.gridy = 1; g.gridx = 0; top.add(new JLabel("Lines"), g); g.gridx = 1; top.add(rules, g);
        g.gridx = 2; top.add(new JLabel("Line width (pt)"), g); g.gridx = 3; top.add(lw, g);
        g.gridy = 2; g.gridx = 0; top.add(new JLabel("Cell padding"), g); g.gridx = 1;
        JPanel cb = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        cb.add(pad); cb.add(tb); cb.add(hb); cb.add(fb); cb.add(stripe);
        g.gridwidth = 3; top.add(cb, g); g.gridwidth = 1;
        g.gridy = 3; g.gridx = 0; g.gridwidth = 4; g.fill = GridBagConstraints.HORIZONTAL; top.add(colours, g);
        JButton reset = new JButton("Journal default");
        reset.addActionListener(e -> {
            StudyTables.Style d = new StudyTables.Style();
            fam.setSelectedItem(d.family); size.setValue(d.size); lw.setValue(d.lineWidth); pad.setValue(d.padding); rules.setSelectedIndex(d.rules);
            tb.setSelected(d.titleBold); hb.setSelected(d.headBold); fb.setSelected(d.firstBold); stripe.setSelected(d.stripe);
            Color[] dc = {d.text, d.titleColor, d.noteColor, d.headBg, d.headText, d.body, d.stripeBg, d.line};
            for (int i = 0; i < dc.length; i++) { col[i][0] = dc[i]; ((JButton) colours.getComponent(i)).setIcon(swatch(dc[i])); }
            rp.run();
        });
        g.gridy = 4; g.gridwidth = 1; g.fill = GridBagConstraints.NONE; top.add(reset, g);
        p.add(top, BorderLayout.NORTH);
        p.add(new JScrollPane(preview), BorderLayout.CENTER);
        p.add(new JLabel("<html><font color=#555>Applies to every table: the preview here, Copy table (Word / Excel), HTML export, Export all and tables on Layout pages.</font></html>"), BorderLayout.SOUTH);
        int r = JOptionPane.showConfirmDialog(this, p, "Table style", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (r != JOptionPane.OK_OPTION) return;
        StudyTables.STYLE = read(st, fam, size, lw, pad, rules, tb, hb, fb, stripe, col);
        StudyTables.STYLE.save(prefs);
        tablePanel.revalidate();
        tablePanel.repaint();
        layoutTab.page.repaint();
    }

    /** Colours, sizes, axes, texts and chart type of Figure 2, with a live preview. */
    void fig2Style() {
        if (figs == null || !figs.available(1)) { JOptionPane.showMessageDialog(this, "Run the analysis with a daily file first."); return; }
        StudyFigures.Fig2Style st = StudyFigures.FIG2.copy();
        JPanel preview = new JPanel() {
            @Override protected void paintComponent(Graphics g0) {
                super.paintComponent(g0);
                Graphics2D g = (Graphics2D) g0.create();
                double sc = Math.min((getWidth() - 10) / StudyFigures.WIDTH, (getHeight() - 10) / (double) figs.height(1));
                g.translate(5, 5); g.scale(sc, sc);
                StudyFigures.Fig2Style keep = StudyFigures.FIG2;
                StudyFigures.FIG2 = st;
                try { figs.draw(g, 1); } finally { StudyFigures.FIG2 = keep; }
                g.dispose();
            }
        };
        preview.setPreferredSize(new Dimension(760, 330));
        Runnable rp = preview::repaint;
        JTabbedPane tp = new JTabbedPane();

        // --- chart type and content
        JPanel ch = form();
        String onlyAqi = engine.quantity().isAqi() ? "" : " - only for AQI";
        JComboBox<String> points = combo(new String[]{"Dots", "Line", "Dots and line", "None"}, st.points, v -> { st.points = v; rp.run(); });
        JComboBox<String> summary = combo(new String[]{"Monthly mean bars", "Monthly box plots (quartiles, median, whiskers)", "Monthly mean \u00b1 SD", "None"}, st.summary, v -> { st.summary = v; rp.run(); });
        JComboBox<String> band = combo(new String[]{"Seasons", "AQI categories (DoE: Good ... Extremely unhealthy)" + onlyAqi, "None"}, st.band, v -> { st.band = v; rp.run(); });
        JComboBox<String> colorBy = combo(new String[]{"Below / above the threshold", "AQI category" + onlyAqi, "Season"}, st.colorBy, v -> { st.colorBy = v; rp.run(); });
        addRow(ch, "Daily values", points);
        addRow(ch, "Monthly summary", summary);
        addRow(ch, "Background", band);
        addRow(ch, "Colour the dots by", colorBy);
        addRow(ch, "", check("Show date-conflict values (open circles)", st.showConflicts, v -> { st.showConflicts = v; rp.run(); }));
        addRow(ch, "", check("Show excluded-date ticks", st.showExcluded, v -> { st.showExcluded = v; rp.run(); }));
        addRow(ch, "", check("Show threshold line", st.showThreshold, v -> { st.showThreshold = v; rp.run(); }));
        tp.addTab("Chart type", ch);

        // --- colours and sizes
        JPanel co = new JPanel(new BorderLayout(6, 6));
        JPanel cb = new JPanel(new GridLayout(0, 4, 5, 4));
        String[] sn = engine.seasonNames();
        for (int i = 0; i < 4; i++) { final int k = i; String nm = i < sn.length ? sn[i] : "Season " + (i + 1);
            cb.add(colourButton(nm + " shading", () -> st.seasonFill[k], c -> st.seasonFill[k] = c, rp)); }
        for (int i = 0; i < 4; i++) { final int k = i; String nm = i < sn.length ? sn[i] : "Season " + (i + 1);
            cb.add(colourButton(nm + " dots", () -> st.seasonDot[k], c -> st.seasonDot[k] = c, rp)); }
        for (int i = 0; i < 6; i++) { final int k = i; cb.add(colourButton(StudyFigures.Fig2Style.CATS[i], () -> st.catColor[k], c -> st.catColor[k] = c, rp)); }
        cb.add(colourButton("Dots below threshold", () -> st.low, c -> st.low = c, rp));
        cb.add(colourButton("Dots above threshold", () -> st.high, c -> st.high = c, rp));
        cb.add(colourButton("Mean / summary", () -> st.mean, c -> st.mean = c, rp));
        cb.add(colourButton("Threshold line", () -> st.threshold, c -> st.threshold = c, rp));
        cb.add(colourButton("Daily line, year divider", () -> st.line, c -> st.line = c, rp));
        cb.add(colourButton("Excluded ticks", () -> st.excluded, c -> st.excluded = c, rp));
        cb.add(colourButton("Date conflicts", () -> st.conflict, c -> st.conflict = c, rp));
        cb.add(colourButton("Background", () -> st.background, c -> st.background = c, rp));
        cb.add(colourButton("Grid lines", () -> st.grid, c -> st.grid = c, rp));
        co.add(cb, BorderLayout.NORTH);
        JPanel sz = form();
        addRow(sz, "Dot size", spin(st.dotSize, .3, 5, .1, v -> { st.dotSize = v; rp.run(); }));
        addRow(sz, "Mean / summary line width", spin(st.meanWidth, .3, 6, .1, v -> { st.meanWidth = v; rp.run(); }));
        addRow(sz, "Threshold line width", spin(st.thresholdWidth, .2, 4, .1, v -> { st.thresholdWidth = v; rp.run(); }));
        addRow(sz, "Daily line width", spin(st.lineWidth, .2, 4, .1, v -> { st.lineWidth = v; rp.run(); }));
        addRow(sz, "", check("Dashed threshold line", st.dashed, v -> { st.dashed = v; rp.run(); }));
        co.add(sz, BorderLayout.CENTER);
        tp.addTab("Colours and sizes", co);

        // --- axes
        JPanel ax = form();
        double[] scale = figs.axis2();             // the scale now shown; it is kept as soon as one of its numbers is changed
        double by = engine.quantity().isAqi() ? 5 : scale[2] / 5;
        Runnable keep = () -> { if (scale[2] > 0) { st.yMin = scale[0]; st.yMax = scale[1]; st.yStep = scale[2]; scale[2] = 0; } };
        addRow(ax, "Axis from", spin(scale[0], -100, 1e6, by, v -> { keep.run(); st.yMin = v; rp.run(); }));
        addRow(ax, "Axis to", spin(scale[1], 0, 1e6, 2 * by, v -> { keep.run(); st.yMax = v; rp.run(); }));
        addRow(ax, "Label step", spin(scale[2], by, 1e6, by, v -> { keep.run(); st.yStep = v; rp.run(); }));
        addRow(ax, "Threshold value", spin(Double.isNaN(st.thresholdValue) ? engine.set.high : st.thresholdValue, 0, 1e6, by, v -> { st.thresholdValue = v; rp.run(); }));
        addRow(ax, "", check("Horizontal grid lines", st.showGrid, v -> { st.showGrid = v; rp.run(); }));
        addRow(ax, "", check("Month letters", st.showMonths, v -> { st.showMonths = v; rp.run(); }));
        addRow(ax, "", check("Year labels", st.showYears, v -> { st.showYears = v; rp.run(); }));
        tp.addTab("Axes and scale", ax);

        // --- fonts and texts
        JPanel tx = form();
        String[] fams = GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames();
        String[] fl = new String[fams.length + 1];
        fl[0] = "(figure font)";
        System.arraycopy(fams, 0, fl, 1, fams.length);
        JComboBox<String> fam = new JComboBox<>(fl);
        fam.setSelectedItem(st.family.isEmpty() ? fl[0] : st.family);
        fam.addActionListener(e -> { st.family = fam.getSelectedIndex() == 0 ? "" : (String) fam.getSelectedItem(); rp.run(); });
        addRow(tx, "Font", fam);
        addRow(tx, "Text size (x)", spin(st.fontScale, .5, 2.5, .05, v -> { st.fontScale = v; rp.run(); }));
        addRow(tx, "Axis title", text(st.axisTitle, v -> { st.axisTitle = v; rp.run(); }));
        addRow(tx, "Mean label", text(st.meanLabel, v -> { st.meanLabel = v; rp.run(); }));
        addRow(tx, "Legend names (separate with |)", text(String.join("|", st.legendNames), v -> { st.legendNames = v.isEmpty() ? new String[0] : v.split("\\|", -1); rp.run(); }));
        addRow(tx, "Bottom note (empty = automatic)", text(st.note, v -> { st.note = v; rp.run(); }));
        addRow(tx, "", check("Show legend", st.showLegend, v -> { st.showLegend = v; rp.run(); }));
        addRow(tx, "", check("Show bottom note", st.showNote, v -> { st.showNote = v; rp.run(); }));
        tp.addTab("Fonts and texts", tx);

        JPanel p = new JPanel(new BorderLayout(6, 6));
        p.add(tp, BorderLayout.NORTH);
        p.add(preview, BorderLayout.CENTER);
        JButton reset = new JButton("Paper style (reset)");
        p.add(reset, BorderLayout.SOUTH);
        final boolean[] resetAsked = {false};
        reset.addActionListener(e -> { resetAsked[0] = true; SwingUtilities.getWindowAncestor(p).dispose(); });
        int r = JOptionPane.showConfirmDialog(this, p, "Figure 2 style", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (resetAsked[0]) {
            StudyFigures.FIG2 = new StudyFigures.Fig2Style();
            StudyFigures.FIG2.save(prefs);
            figPanel.repaint(); layoutTab.page.repaint();
            fig2Style();
            return;
        }
        if (r != JOptionPane.OK_OPTION) return;
        StudyFigures.FIG2 = st;
        st.save(prefs);
        figPanel.repaint();
        layoutTab.page.repaint();
    }

    void mapStyle() {
        if (figs == null) { JOptionPane.showMessageDialog(this, "Run the analysis first."); return; }
        StudyFigures.MapStyle st = StudyFigures.MAP.copy();
        int[] figIdx = StudyFigures.MapStyle.FIGS;
        JComboBox<String> which = new JComboBox<>(StudyFigures.MapStyle.FIG_NAMES);
        int firstOn = 1;
        for (int i = 0; i < figIdx.length; i++) if (figs.available(figIdx[i])) { if (st.apply[i]) { firstOn = i; break; } }
        which.setSelectedIndex(firstOn);
        JLabel info = new JLabel(" ");
        JPanel preview = new JPanel() {
            @Override protected void paintComponent(Graphics g0) {
                super.paintComponent(g0);
                int fig = figIdx[which.getSelectedIndex()];
                Graphics2D g = (Graphics2D) g0.create();
                double sc = Math.min((getWidth() - 10) / StudyFigures.WIDTH, (getHeight() - 10) / (double) figs.height(fig));
                g.translate(5, 5); g.scale(sc, sc);
                StudyFigures.MapStyle keep = StudyFigures.MAP;
                StudyFigures.MAP = st;
                long t0 = System.currentTimeMillis();
                try { figs.draw(g, fig); } finally { StudyFigures.MAP = keep; }
                g.dispose();
                long ms = System.currentTimeMillis() - t0;
                double w = 37 / st.pixel;
                SwingUtilities.invokeLater(() -> info.setText(st.mode == 0 ? "Paper cells (vector)." :
                        String.format(Locale.ROOT, "Image about %.0f px wide per map panel (%.0f dpi at print size); drawn in %d ms.", w, w / (227 / 72.0), ms)));
            }
        };
        preview.setPreferredSize(new Dimension(760, 560));
        Runnable rp = preview::repaint;
        which.addActionListener(e -> rp.run());

        JPanel f = form();
        JComboBox<String> mode = combo(new String[]{"Cells, as in the paper", "Smooth image"}, st.mode, v -> { st.mode = v; rp.run(); });
        addRow(f, "Draw maps as", mode);
        JPanel ap = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        for (int i = 0; i < figIdx.length; i++) { final int k = i;
            ap.add(check(StudyFigures.MapStyle.FIG_NAMES[i], st.apply[i], v -> { st.apply[k] = v; rp.run(); })); }
        addRow(f, "Use the smooth image on", ap);
        addRow(f, "Smoothing", combo(new String[]{"Bilinear", "Bicubic (smoothest without changing values)", "Gaussian blur, then bicubic", "None (pixelated cells)"}, st.method, v -> { st.method = v; rp.run(); }));
        addRow(f, "Gaussian width (cells)", spin(st.sigma, .2, 5, .1, v -> { st.sigma = v; rp.run(); }));
        addRow(f, "Pixel size (degrees)", spin(st.pixel, .002, .5, .005, v -> { st.pixel = v; rp.run(); }));
        addRow(f, "Colours", combo(new String[]{"Classed: same 8 classes and colours as the legend", "Continuous: blend between the legend colours"}, st.colour, v -> { st.colour = v; rp.run(); }));
        addRow(f, "Edge of the data", combo(new String[]{"Follow the cells (block outline)", "Smooth outline"}, st.edge, v -> { st.edge = v; rp.run(); }));
        addRow(f, "Fill empty gaps (cells)", spin(st.fillGaps, 0, 5, 1, v -> { st.fillGaps = (int) Math.round(v); rp.run(); }));
        addRow(f, "Opacity", spin(st.opacity, .1, 1, .05, v -> { st.opacity = v; rp.run(); }));
        addRow(f, "", check("Soft (feathered) edge", st.feather, v -> { st.feather = v; rp.run(); }));
        addRow(f, "", check("Smooth the image again when scaled", st.bilinearDraw, v -> { st.bilinearDraw = v; rp.run(); }));
        addRow(f, "Preview", which);

        // --- colours
        JPanel colTab = new JPanel(new BorderLayout(6, 6));
        JPanel grp = new JPanel(new GridLayout(0, 1, 4, 4));
        grp.setBorder(new EmptyBorder(6, 6, 6, 6));
        Object[][] sets = {{"Figures 4 and 5 (WPSCF, WCWT)", (java.util.function.Supplier<String[]>) () -> st.ramp45},
                {"Figures 8 and 9 (dispersion)", (java.util.function.Supplier<String[]>) () -> st.ramp89},
                {"Figure 1 (residence)", (java.util.function.Supplier<String[]>) () -> st.dens}};
        java.util.List<Runnable> refreshers = new java.util.ArrayList<>();
        for (Object[] set : sets) {
            @SuppressWarnings("unchecked") java.util.function.Supplier<String[]> arr = (java.util.function.Supplier<String[]>) set[1];
            JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 3, 0));
            JLabel lb = new JLabel((String) set[0]);
            lb.setPreferredSize(new Dimension(210, 24));
            row.add(lb);
            JComboBox<String> preset = new JComboBox<>(StudyFigures.MapStyle.PRESETS);
            preset.setSelectedIndex(-1);
            row.add(preset);
            JButton rev = new JButton("Reverse");
            row.add(rev);
            JButton[] sw = new JButton[arr.get().length];
            Runnable ref = () -> { for (int i = 0; i < sw.length; i++) sw[i].setBackground(StudyFigures.c(arr.get()[i])); };
            for (int i = 0; i < sw.length; i++) {
                final int k = i;
                JButton b = new JButton();
                b.setPreferredSize(new Dimension(30, 22));
                b.setOpaque(true); b.setContentAreaFilled(true); b.setBorderPainted(true);
                b.setToolTipText("Class " + (i + 1) + ": click to choose a colour");
                b.addActionListener(e -> {
                    Color cc = JColorChooser.showDialog(b, "Class " + (k + 1), StudyFigures.c(arr.get()[k]));
                    if (cc != null) { arr.get()[k] = StudyFigures.hex(cc); ref.run(); rp.run(); }
                });
                sw[i] = b;
                row.add(b);
            }
            preset.addActionListener(e -> {
                int pi = preset.getSelectedIndex();
                if (pi < 0) return;
                String[] pal = StudyFigures.MapStyle.palette(pi, sw.length);
                System.arraycopy(pal, 0, arr.get(), 0, sw.length);
                ref.run(); rp.run();
            });
            rev.addActionListener(e -> {
                String[] a = arr.get();
                for (int i = 0, j = a.length - 1; i < j; i++, j--) { String t = a[i]; a[i] = a[j]; a[j] = t; }
                ref.run(); rp.run();
            });
            ref.run();
            refreshers.add(ref);
            grp.add(row);
        }
        JPanel other = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        other.add(colourButton("Map background", () -> StudyFigures.c(st.bg), cc -> st.bg = StudyFigures.hex(cc), rp));
        other.add(colourButton("Grid lines", () -> StudyFigures.c(st.grid), cc -> st.grid = StudyFigures.hex(cc), rp));
        other.add(colourButton("Country borders", () -> StudyFigures.c(st.border), cc -> st.border = StudyFigures.hex(cc), rp));
        other.add(colourButton("Map frame", () -> StudyFigures.c(st.frame), cc -> st.frame = StudyFigures.hex(cc), rp));
        other.add(check("Grid lines", st.showGrid, v -> { st.showGrid = v; rp.run(); }));
        grp.add(other);
        JLabel hint = new JLabel("<html><font color=#555>Colours apply to the maps, their legends and the Layout legends, in cell and smooth mode alike. "
                + "Class limits and legend numbers stay the same.</font></html>");
        grp.add(hint);
        colTab.add(grp, BorderLayout.NORTH);

        JTabbedPane mtabs = new JTabbedPane();
        mtabs.addTab("Image and smoothing", f);
        mtabs.addTab("Colours", colTab);

        JPanel p = new JPanel(new BorderLayout(6, 6));
        p.add(mtabs, BorderLayout.NORTH);
        p.add(preview, BorderLayout.CENTER);
        JPanel south = new JPanel(new BorderLayout());
        south.add(info, BorderLayout.CENTER);
        JButton reset = new JButton("Paper style (reset)");
        south.add(reset, BorderLayout.EAST);
        p.add(south, BorderLayout.SOUTH);
        final boolean[] resetAsked = {false};
        reset.addActionListener(e -> { resetAsked[0] = true; SwingUtilities.getWindowAncestor(p).dispose(); });
        int r = JOptionPane.showConfirmDialog(this, p, "Map style: cells or smooth image", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (resetAsked[0]) {
            StudyFigures.MAP = new StudyFigures.MapStyle();
            StudyFigures.MAP.save(prefs);
            figPanel.repaint(); layoutTab.page.repaint();
            mapStyle();
            return;
        }
        if (r != JOptionPane.OK_OPTION) return;
        StudyFigures.MAP = st;
        st.save(prefs);
        figPanel.repaint();
        layoutTab.page.repaint();
    }

    void chartStyle() {
        if (figs == null || !figs.available(5) && !figs.available(6)) { JOptionPane.showMessageDialog(this, "Run the analysis with the daily file and backward tracks first."); return; }
        StudyFigures.ChartStyle st = StudyFigures.CHART.copy();
        JComboBox<String> which = new JComboBox<>(new String[]{StudyFigures.TITLES[5], StudyFigures.TITLES[6]});
        if (!figs.available(5)) which.setSelectedIndex(1);
        JPanel preview = new JPanel() {
            @Override protected void paintComponent(Graphics g0) {
                super.paintComponent(g0);
                int fig = 5 + which.getSelectedIndex();
                Graphics2D g = (Graphics2D) g0.create();
                double sc = Math.min((getWidth() - 10) / StudyFigures.WIDTH, (getHeight() - 10) / (double) figs.height(fig));
                g.translate(5, 5); g.scale(sc, sc);
                StudyFigures.ChartStyle keep = StudyFigures.CHART;
                StudyFigures.CHART = st;
                try { figs.draw(g, fig); } finally { StudyFigures.CHART = keep; }
                g.dispose();
            }
        };
        preview.setPreferredSize(new Dimension(780, 330));
        Runnable rp = preview::repaint;
        which.addActionListener(e -> rp.run());
        JPanel top = form();
        JComboBox<String> pair = new JComboBox<>(StudyFigures.ChartStyle.PAIRS);
        pair.setSelectedIndex(-1);
        addRow(top, "Preview", which);
        addRow(top, "Figure 6 design", combo(new String[]{"Forest plot (dots and intervals)", "Bar table (A: how much higher, B: how often)"}, st.fig6Design,
                v -> { st.fig6Design = v; rp.run(); }));
        addRow(top, "Figure 7 design", combo(new String[]{"Dots and intervals (two panels)", "Bar table (arrival share and local retention)"}, st.fig7Design,
                v -> { st.fig7Design = v; rp.run(); }));
        addRow(top, "Ready-made colours", pair);
        JPanel cb = new JPanel(new GridLayout(0, 4, 5, 4));
        cb.setBorder(new EmptyBorder(4, 6, 4, 6));
        java.util.List<JButton> btns = new java.util.ArrayList<>();
        btns.add(colourButton("Fig 6: primary (48 h)", () -> st.primary, c -> st.primary = c, rp));
        btns.add(colourButton("Fig 6: other estimates", () -> st.other, c -> st.other = c, rp));
        btns.add(colourButton("Fig 6: bars", () -> st.bars, c -> st.bars = c, rp));
        btns.add(colourButton("Fig 6: 0% bar", () -> st.zeroBar, c -> st.zeroBar = c, rp));
        btns.add(colourButton("Fig 7: arrival share", () -> st.nw, c -> st.nw = c, rp));
        btns.add(colourButton("Fig 7: local retention", () -> st.ret, c -> st.ret = c, rp));
        btns.add(colourButton("Text", () -> st.text, c -> st.text = c, rp));
        btns.add(colourButton("Axis numbers, notes", () -> st.sub, c -> st.sub = c, rp));
        btns.add(colourButton("Grid lines", () -> st.grid, c -> st.grid = c, rp));
        btns.add(colourButton("Zero line", () -> st.zero, c -> st.zero = c, rp));
        btns.add(colourButton("Bar table: other bars", () -> st.otherBar, c -> st.otherBar = c, rp));
        btns.add(colourButton("Bar table: panel B bars", () -> st.nwBars, c -> st.nwBars = c, rp));
        btns.add(colourButton("Bar table: main-row shading", () -> st.highlight, c -> st.highlight = c, rp));
        for (JButton b : btns) cb.add(b);
        java.util.List<java.util.function.Supplier<Color>> gets = java.util.Arrays.asList(() -> st.primary, () -> st.other, () -> st.bars, () -> st.zeroBar,
                () -> st.nw, () -> st.ret, () -> st.text, () -> st.sub, () -> st.grid, () -> st.zero, () -> st.otherBar, () -> st.nwBars, () -> st.highlight);
        pair.addActionListener(e -> {
            if (pair.getSelectedIndex() < 0) return;
            st.pair(pair.getSelectedIndex());
            for (int i = 0; i < btns.size(); i++) btns.get(i).setIcon(swatch(gets.get(i).get()));
            rp.run();
        });
        JPanel sz = form();
        addRow(sz, "Line width (x)", spin(st.lineWidth, .3, 4, .1, v -> { st.lineWidth = v; rp.run(); }));
        addRow(sz, "Dot size (x)", spin(st.dotSize, .3, 4, .1, v -> { st.dotSize = v; rp.run(); }));
        addRow(sz, "", check("Grid lines", st.showGrid, v -> { st.showGrid = v; rp.run(); }));
        addRow(sz, "", check("Show values (+7.63, 410 ...)", st.showValues, v -> { st.showValues = v; rp.run(); }));
        addRow(sz, "", check("Values in text colour (not the line colour)", st.valuesInText, v -> { st.valuesInText = v; rp.run(); }));
        addRow(sz, "Text size (x)", spin(st.fontScale, .6, 2, .05, v -> { st.fontScale = v; rp.run(); }));
        addRow(sz, "", check("Fig 7 bar table: mark intervals that include zero with *", st.star, v -> { st.star = v; rp.run(); }));
        addRow(sz, "", check("Bar table: 95% interval column", st.showCI, v -> { st.showCI = v; rp.run(); }));
        addRow(sz, "", check("Bar table: shade the main row", st.showHighlight, v -> { st.showHighlight = v; rp.run(); }));
        addRow(sz, "", check("Bar table: percent column in panel B", st.showPercent, v -> { st.showPercent = v; rp.run(); }));
        addRow(sz, "", check("Bar table: coloured top rules and dividers", st.showRules, v -> { st.showRules = v; rp.run(); }));
        JPanel txt = form();
        addRow(txt, "", new JLabel("<html><font color=#555>{city} = receptor name, {dir} = sector code (e.g. NW), {dirword} = northwest</font></html>"));
        addRow(txt, "A title", text(st.titleA, v -> { st.titleA = v; rp.run(); }));
        addRow(txt, "A subtitle (| = new line)", text(st.subA, v -> { st.subA = v; rp.run(); }));
        addRow(txt, "A column headings", text(st.colAnalysis + "|" + st.colAqi + "|" + st.colCi, v -> { String[] q = (v + "||").split("\\|", -1);
            st.colAnalysis = q[0]; st.colAqi = q[1]; st.colCi = q[2]; rp.run(); }));
        addRow(txt, "A row names (separate with |)", text(st.rowNames, v -> { st.rowNames = v; rp.run(); }));
        addRow(txt, "A note (empty = automatic)", text(st.noteA, v -> { st.noteA = v; rp.run(); }));
        addRow(txt, "B title", text(st.titleB, v -> { st.titleB = v; rp.run(); }));
        addRow(txt, "B subtitle (empty = automatic)", text(st.subB, v -> { st.subB = v; rp.run(); }));
        addRow(txt, "B column headings", text(st.colPaths + "|" + st.colDays, v -> { String[] q = (v + "|").split("\\|", -1);
            st.colPaths = q[0]; st.colDays = q[1]; rp.run(); }));
        addRow(txt, "B note (empty = automatic)", text(st.noteB, v -> { st.noteB = v; rp.run(); }));
        JTabbedPane ctabs = new JTabbedPane();
        JPanel colsP = new JPanel(new BorderLayout());
        colsP.add(cb, BorderLayout.NORTH);
        colsP.add(sz, BorderLayout.CENTER);
        ctabs.addTab("Colours and sizes", colsP);
        ctabs.addTab("Texts: Figure 6", txt);
        JPanel t7 = form();
        addRow(t7, "Title", text(st.title7, v -> { st.title7 = v; rp.run(); }));
        addRow(t7, "Subtitle", text(st.sub7, v -> { st.sub7 = v; rp.run(); }));
        addRow(t7, "Left group title", text(st.grpA, v -> { st.grpA = v; rp.run(); }));
        addRow(t7, "Left group subtitle (empty = automatic)", text(st.grpAsub, v -> { st.grpAsub = v; rp.run(); }));
        addRow(t7, "Right group title", text(st.grpB, v -> { st.grpB = v; rp.run(); }));
        addRow(t7, "Right group subtitle (empty = automatic)", text(st.grpBsub, v -> { st.grpBsub = v; rp.run(); }));
        addRow(t7, "Column headings", text(st.colPeriod + "|" + st.colAqi7 + "|" + st.colCi7, v -> { String[] q = (v + "||").split("\\|", -1);
            st.colPeriod = q[0]; st.colAqi7 = q[1]; st.colCi7 = q[2]; rp.run(); }));
        addRow(t7, "First row ({n} = number of days)", text(st.allRow, v -> { st.allRow = v; rp.run(); }));
        addRow(t7, "Season rows (separate with |, empty = automatic)", text(st.seasonRows, v -> { st.seasonRows = v; rp.run(); }));
        addRow(t7, "Note (empty = automatic, | = new line)", text(st.note7, v -> { st.note7 = v; rp.run(); }));
        addRow(t7, "Footnote (empty = automatic)", text(st.foot7, v -> { st.foot7 = v; rp.run(); }));
        ctabs.addTab("Texts: Figure 7", t7);
        JPanel north = new JPanel(new BorderLayout());
        north.add(top, BorderLayout.NORTH);
        north.add(ctabs, BorderLayout.CENTER);
        JPanel p = new JPanel(new BorderLayout(6, 6));
        p.add(north, BorderLayout.NORTH);
        p.add(preview, BorderLayout.CENTER);
        JButton reset = new JButton("Paper style (reset)");
        p.add(reset, BorderLayout.SOUTH);
        final boolean[] resetAsked = {false};
        reset.addActionListener(e -> { resetAsked[0] = true; SwingUtilities.getWindowAncestor(p).dispose(); });
        int r = JOptionPane.showConfirmDialog(this, p, "Charts: Figures 6 and 7", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (resetAsked[0]) {
            StudyFigures.CHART = new StudyFigures.ChartStyle();
            StudyFigures.CHART.save(prefs);
            figPanel.repaint(); layoutTab.page.repaint();
            chartStyle();
            return;
        }
        if (r != JOptionPane.OK_OPTION) return;
        StudyFigures.CHART = st;
        st.save(prefs);
        figPanel.repaint();
        layoutTab.page.repaint();
    }

    static JPanel form() { JPanel p = new JPanel(new GridBagLayout()); p.setBorder(new EmptyBorder(6, 6, 6, 6)); return p; }

    static void addRow(JPanel p, String label, JComponent c) {
        GridBagConstraints g = new GridBagConstraints();
        g.gridy = p.getComponentCount() / 2; g.insets = new Insets(2, 4, 2, 4); g.anchor = GridBagConstraints.WEST;
        g.gridx = 0; p.add(new JLabel(label), g);
        g.gridx = 1; g.fill = GridBagConstraints.HORIZONTAL; g.weightx = 1; p.add(c, g);
    }

    static JComboBox<String> combo(String[] items, int sel, java.util.function.IntConsumer on) {
        JComboBox<String> b = new JComboBox<>(items);
        b.setSelectedIndex(sel);
        b.addActionListener(e -> on.accept(b.getSelectedIndex()));
        return b;
    }

    static JCheckBox check(String t, boolean v, java.util.function.Consumer<Boolean> on) {
        JCheckBox c = new JCheckBox(t, v);
        c.addActionListener(e -> on.accept(c.isSelected()));
        return c;
    }

    static JSpinner spin(double v, double min, double max, double step, java.util.function.DoubleConsumer on) {
        JSpinner s = new JSpinner(new SpinnerNumberModel(Math.max(min, Math.min(max, v)), min, max, step));
        s.addChangeListener(e -> on.accept(((Number) s.getValue()).doubleValue()));
        return s;
    }

    static JTextField text(String v, java.util.function.Consumer<String> on) {
        JTextField f = new JTextField(v, 30);
        f.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { on.accept(f.getText()); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { on.accept(f.getText()); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { on.accept(f.getText()); }
        });
        return f;
    }

    JButton colourButton(String name, java.util.function.Supplier<Color> get, java.util.function.Consumer<Color> set, Runnable after) {
        JButton b = new JButton(name, swatch(get.get()));
        b.setHorizontalAlignment(SwingConstants.LEFT);
        b.setMargin(new Insets(2, 4, 2, 4));
        b.addActionListener(e -> {
            Color c = JColorChooser.showDialog(this, name, get.get());
            if (c != null) { set.accept(c); b.setIcon(swatch(c)); after.run(); }
        });
        return b;
    }

    static StudyTables.Style read(StudyTables.Style base, JComboBox<String> fam, JSpinner size, JSpinner lw, JSpinner pad, JComboBox<String> rules,
                                  JCheckBox tb, JCheckBox hb, JCheckBox fb, JCheckBox stripe, Color[][] col) {
        StudyTables.Style s = base.copy();
        s.family = (String) fam.getSelectedItem();
        s.size = ((Number) size.getValue()).doubleValue();
        s.lineWidth = ((Number) lw.getValue()).doubleValue();
        s.padding = ((Number) pad.getValue()).intValue();
        s.rules = rules.getSelectedIndex();
        s.titleBold = tb.isSelected(); s.headBold = hb.isSelected(); s.firstBold = fb.isSelected(); s.stripe = stripe.isSelected();
        s.text = col[0][0]; s.titleColor = col[1][0]; s.noteColor = col[2][0]; s.headBg = col[3][0]; s.headText = col[4][0];
        s.body = col[5][0]; s.stripeBg = col[6][0]; s.line = col[7][0];
        return s;
    }

    static Icon swatch(Color c) {
        java.awt.image.BufferedImage im = new java.awt.image.BufferedImage(16, 12, java.awt.image.BufferedImage.TYPE_INT_RGB);
        Graphics2D g = im.createGraphics();
        g.setColor(c); g.fillRect(0, 0, 16, 12);
        g.setColor(Color.GRAY); g.drawRect(0, 0, 15, 11);
        g.dispose();
        return new ImageIcon(im);
    }

    // ------------------------------------------------------------------ layout

    void registerPlots() {
        layoutTab.page.plots.clear();
        for (int i = 0; i < StudyFigures.TITLES.length; i++) {
            final int fi = i;
            if (!figs.available(i)) continue;
            layoutTab.page.plots.put(figs.title(i), (g, w, h) -> {
                double s = Math.min(w / StudyFigures.WIDTH, h / (double) figs.height(fi));
                java.awt.geom.AffineTransform t = g.getTransform();
                double dx = (w - StudyFigures.WIDTH * s) / 2;
                figs.ox = dx; figs.oy = 0; figs.os = s;
                g.translate(dx, 0);
                g.scale(s, s);
                try { figs.draw(g, fi); } finally { g.setTransform(t); figs.ox = 0; figs.os = 1; }
            });
        }
        for (StudyTables.Table t : tables) {
            layoutTab.page.plots.put(t.title, (g, w, h) -> {
                double[] d = measure(t);
                double sc = Math.min(w / d[0], h / d[1]);
                java.awt.geom.AffineTransform tr = g.getTransform();
                g.scale(sc, sc);
                try { t.draw(g, StudyTables.STYLE); } finally { g.setTransform(tr); }
            });
        }
        layoutTab.page.repaint();
    }

    static double[] measure(StudyTables.Table t) {
        java.awt.image.BufferedImage bi = new java.awt.image.BufferedImage(1, 1, java.awt.image.BufferedImage.TYPE_INT_RGB);
        Graphics2D g = bi.createGraphics();
        double[] d = t.draw(g, StudyTables.STYLE);
        g.dispose();
        return d;
    }

    /** Page with the chosen figure: title, plot, (editable) texts and legend, caption and a source note. */
    /** Page size chosen by the user on the Layout tab (null = automatic portrait or landscape). */
    double[] pageOverride;

    void buildPage(LayoutPanel pg) {
        int fi = layoutFig.getSelectedIndex();
        if (figs == null) return;
        if (fi >= StudyFigures.TITLES.length) {          // a table
            StudyTables.Table t = tables.get(fi - StudyFigures.TITLES.length);
            double[] d = measure(t);
            boolean wide = d[0] > 523;
            pg.pageW = pageOverride != null ? pageOverride[0] : wide ? 842 : 595;
            pg.pageH = pageOverride != null ? pageOverride[1] : wide ? 595 : 842;
            double m = 36, sc = Math.min(1, Math.min((pg.pageW - 2 * m) / d[0], (pg.pageH - 80) / d[1]));
            LayoutElement.PlotFrame f = new LayoutElement.PlotFrame(m, 40, d[0] * sc, d[1] * sc, t.title);
            f.fill = null;
            pg.els.add(f);
            LayoutElement.Text note = new LayoutElement.Text(m, pg.pageH - 24, 320, 14, "Created with TrajectoryMap (MeteoInfo plugin)", new Font(Fonts.FAMILY, Font.ITALIC, 8), 0);
            note.color = new Color(90, 90, 90);
            pg.els.add(note);
            return;
        }
        double fh = figs.height(fi);
        boolean tall = fh > 300;
        pg.pageW = pageOverride != null ? pageOverride[0] : tall ? 595 : 842;
        pg.pageH = pageOverride != null ? pageOverride[1] : tall ? 842 : 595;
        double m = 36, top = 58, W = pg.pageW - 2 * m, H = W / StudyFigures.WIDTH * fh;
        if (H > pg.pageH - top - 110) { H = pg.pageH - top - 110; W = H * StudyFigures.WIDTH / fh; }
        String full = figs.title(fi);
        String title = full.replaceFirst("^Figure S?\\d+\\.\\s*", "");
        LayoutElement.Text tt = new LayoutElement.Text(m, 16, pg.pageW - 2 * m, 26, title, new Font(Fonts.FAMILY, Font.BOLD, 15), 1);
        pg.els.add(tt);
        double fx = (pg.pageW - W) / 2;
        LayoutElement.PlotFrame f = new LayoutElement.PlotFrame(fx, top, W, H, full);
        f.fill = null;
        Object[] key = figs.keySpec(fi);
        if (editLegend.isSelected() && key != null) f.separateLegend = true;
        pg.els.add(f);
        if (editTexts.isSelected()) f.splitTexts(pg);
        double s = W / StudyFigures.WIDTH;
        double below = top + H + 10;
        if (f.separateLegend) {
            String[] cols = (String[]) key[1], words = (String[]) key[2];
            StringBuilder en = new StringBuilder();
            for (int i = 0; i < cols.length; i++) en.append('#').append(cols[i]).append(' ').append(words[i]).append('\n');
            double kx = fx + (Double) key[3] * s, ky = top + ((Double) key[4] - 10) * s, kw = (Double) key[5] * s;
            LayoutElement.KeyLegend kl = new LayoutElement.KeyLegend(kx, ky, kw, 44, en.toString().trim());
            kl.title = (String) key[0];
            kl.horizontal = true;
            kl.border = false;
            kl.fill = null;
            kl.titleFont = new Font(Fonts.FAMILY, Font.BOLD, 9);
            kl.font = new Font(Fonts.FAMILY, Font.PLAIN, 8);
            kl.textColor = new Color(0x17, 0x2D, 0x43);
            pg.els.add(kl);
            below = Math.max(below, ky + 48);
        }
        LayoutElement.Text cap = new LayoutElement.Text(fx + 10 * s, below, W - 10 * s, 40, full + ".", new Font(Fonts.FAMILY, Font.PLAIN, 10), 0);
        pg.els.add(cap);
        LayoutElement.Text note = new LayoutElement.Text(m, pg.pageH - 24, 320, 14, "Created with TrajectoryMap (MeteoInfo plugin)", new Font(Fonts.FAMILY, Font.ITALIC, 8), 0);
        note.color = new Color(90, 90, 90);
        pg.els.add(note);
    }

    // ------------------------------------------------------------------ export

    void exportSelected() {
        if (engine == null) return;
        StudyExport ex = new StudyExport(engine);
        int f = selFigure();
        JFileChooser fc = new JFileChooser(prefs.get("outDir", null));
        try {
            if (f >= 0) {
                String[] fmts = {"PNG image (*.png)", "PDF, vector (*.pdf)", "SVG with layers, for Illustrator (*.svg)", "EPS (*.eps)", "EMF, for Word (*.emf)"};
                JComboBox<String> fb = new JComboBox<>(fmts);
                JSpinner dpi = new JSpinner(new SpinnerNumberModel(prefs.getInt("dpi", 300), 72, 1200, 50));
                JPanel acc = new JPanel(new GridLayout(4, 1, 2, 2));
                acc.add(new JLabel("Format")); acc.add(fb); acc.add(new JLabel("PNG resolution (dpi)")); acc.add(dpi);
                fc.setAccessory(acc);
                fc.setSelectedFile(new File(StudyFigures.FILES[f] + ".png"));
                fb.addActionListener(e2 -> {
                    String ext = new String[]{"png", "pdf", "svg", "eps", "emf"}[fb.getSelectedIndex()];
                    fc.setSelectedFile(new File(StudyFigures.FILES[f] + "." + ext));
                });
                if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
                String ext = new String[]{"png", "pdf", "svg", "eps", "emf"}[fb.getSelectedIndex()];
                File out = withExt(fc.getSelectedFile(), ext);
                if (!Dialogs.replace(this, Dialogs.files(out, ext.equals("svg") ? new String[]{SvgGraphics2D.SCRIPT} : new String[0]))) return;
                prefs.put("outDir", out.getParent());
                prefs.putInt("dpi", (Integer) dpi.getValue());
                if (ext.equals("png")) ex.png(f, out, (Integer) dpi.getValue());
                else if (ext.equals("svg")) {
                    File js = ex.svg(f, out);
                    JOptionPane.showMessageDialog(this, LayoutPanel.illustratorHelp(out, js), "SVG", JOptionPane.INFORMATION_MESSAGE);
                    return;
                } else ex.vector(f, out, ext);
                status.setText(" Saved " + out.getPath());
                return;
            }
            StudyTables.Table t = selTable();
            String text = t != null ? null : selSummary() ? tabs.summaryText() : null;
            if (t == null && text == null) return;
            JComboBox<String> fb = new JComboBox<>(t != null ? new String[]{"CSV (*.csv)", "HTML for Word (*.html)"} : new String[]{"Text (*.txt)", "HTML (*.html)"});
            fc.setAccessory(fb);
            String base = t != null ? t.id : "Key_numbers";
            fc.setSelectedFile(new File(base + (t != null ? ".csv" : ".txt")));
            if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
            String ext = fb.getSelectedIndex() == 0 ? (t != null ? "csv" : "txt") : "html";
            File out = withExt(fc.getSelectedFile(), ext);
            if (!Dialogs.replace(this, Dialogs.files(out))) return;
            prefs.put("outDir", out.getParent());
            String s = t != null ? (ext.equals("csv") ? t.csv() : t.html(true)) : (ext.equals("txt") ? text : tabs.summaryHtml());
            StudyExport.write(out, s);
            status.setText(" Saved " + out.getPath());
        } catch (Throwable ex2) {
            JOptionPane.showMessageDialog(this, "Export failed:\n" + ex2, "Export", JOptionPane.ERROR_MESSAGE);
        }
    }

    static File withExt(File f, String ext) {
        return f.getName().toLowerCase(Locale.ROOT).endsWith("." + ext) ? f : new File(f.getPath() + "." + ext);
    }


    /** Opens the four-panel cluster page (mean paths, height profile, each cluster, change in TSV) for the study's clusters. */
    void clusterLayout() {
        if (engine == null || (engine.back == null && engine.fwd == null)) {
            JOptionPane.showMessageDialog(this, "Run the analysis first.", "Cluster layout", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        java.util.List<String> opts = new java.util.ArrayList<>();
        if (engine.back != null && engine.back.cluster != null) opts.add("Backward trajectories (arriving at the receptor)");
        if (engine.fwd != null && engine.fwd.cluster != null) opts.add("Forward trajectories (leaving the receptor)");
        if (opts.isEmpty()) return;
        boolean cmp = engine.backCompare != null || engine.fwdCompare != null;
        JComboBox<String> dir = new JComboBox<>(opts.toArray(new String[0]));
        JComboBox<String> meth = new JComboBox<>(cmp ? new String[]{"Main clustering (" + (engine.clusterMethodUsed.isEmpty() ? "Ward" : engine.clusterMethodUsed) + ")",
                "Comparison clustering (" + engine.compareMethod + ", Table S3)"} : new String[]{"Main clustering (" + (engine.clusterMethodUsed.isEmpty() ? "Ward" : engine.clusterMethodUsed) + ")"});
        JPanel p = new JPanel(new GridLayout(4, 1, 4, 4));
        p.add(new JLabel("Trajectories")); p.add(dir); p.add(new JLabel("Clusters")); p.add(meth);
        if (JOptionPane.showConfirmDialog(this, p, "Cluster layout", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
        boolean backward = ((String) dir.getSelectedItem()).startsWith("Backward");
        boolean compare = meth.getSelectedIndex() == 1;
        Object[] dr = clusterInputs(engine, backward, compare);
        if (dr == null) return;
        new ClusterPlotFrame(this, (TdumpParser.TdumpData) dr[0], (TrajectoryCluster.Result) dr[1], new double[]{engine.set.lat0, engine.set.lon0}).setVisible(true);
    }

    /** {TdumpData, Result} for the study's backward or forward tracks and the main or comparison clusters; null if absent. */
    static Object[] clusterInputs(StudyEngine engine, boolean backward, boolean compare) {
        StudyEngine.Tracks t = backward ? engine.back : engine.fwd;
        int[] lab = compare ? t.clusterCompare : t.cluster;
        if (lab == null) return null;
        String used = compare ? engine.compareMethod : engine.clusterMethodUsed;
        boolean hy = used.toLowerCase(java.util.Locale.ROOT).contains("hysplit");
        int H = t.nHours, n = t.n(), k = engine.set.clusters;
        TdumpParser.TdumpData data = new TdumpParser.TdumpData();
        data.direction = backward ? "BACKWARD" : "FORWARD";
        if (n > 0 && t.src[0] != null) data.metModels.addAll(StudyEngine.metModels(t.src[0]));
        TrajectoryCluster.Result r = new TrajectoryCluster.Result();
        r.k = k; r.nPoints = H + 1; r.assign = new int[n]; r.count = new int[k];
        r.distance = hy ? TrajectoryCluster.Distance.HYSPLIT : TrajectoryCluster.Distance.WARD;
        r.meanLat = new double[k][H + 1]; r.meanLon = new double[k][H + 1]; r.meanAlt = new double[k][H + 1];
        int sign = backward ? -1 : 1;
        for (int i = 0; i < n; i++) {
            TdumpParser.Trajectory tr = new TdumpParser.Trajectory();
            java.time.LocalDateTime st = t.start[i];
            tr.id = i + 1; tr.startYear = st.getYear(); tr.startMonth = st.getMonthValue(); tr.startDay = st.getDayOfMonth(); tr.startHour = st.getHour();
            tr.startLat = t.lat[i][0]; tr.startLon = t.lon[i][0]; tr.startAlt = t.hgt[i][0];
            for (int a = 0; a <= H; a++) {
                TdumpParser.TrajectoryPoint q = new TdumpParser.TrajectoryPoint();
                java.time.LocalDateTime when = st.plusHours((long) sign * a);
                q.trajId = tr.id; q.year = when.getYear(); q.month = when.getMonthValue(); q.day = when.getDayOfMonth(); q.hour = when.getHour();
                q.age = sign * a; q.lat = t.lat[i][a]; q.lon = t.lon[i][a]; q.alt = t.hgt[i][a];
                tr.points.add(q);
            }
            data.trajectories.add(tr);
            int c = lab[i] - 1;
            r.assign[i] = c;
            if (c < 0 || c >= k) continue;
            r.count[c]++;
            for (int a = 0; a <= H; a++) { r.meanLat[c][a] += t.lat[i][a]; r.meanLon[c][a] += t.lon[i][a]; r.meanAlt[c][a] += t.hgt[i][a]; }
        }
        for (int c = 0; c < k; c++) if (r.count[c] > 0)
            for (int a = 0; a <= H; a++) { r.meanLat[c][a] /= r.count[c]; r.meanLon[c][a] /= r.count[c]; r.meanAlt[c][a] /= r.count[c]; }
        return new Object[]{data, r};
    }

    void exportAll() {
        if (engine == null) return;
        JFileChooser fc = new JFileChooser(prefs.get("outDir", null));
        fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        fc.setDialogTitle("Folder for all figures, tables, data and GIS layers");
        JSpinner dpi = new JSpinner(new SpinnerNumberModel(prefs.getInt("dpi", 300), 72, 1200, 50));
        JPanel acc = new JPanel(new GridLayout(2, 1));
        acc.add(new JLabel("PNG dpi"));
        acc.add(dpi);
        fc.setAccessory(acc);
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        File dir = fc.getSelectedFile();
        List<String> old = new java.util.ArrayList<>();
        for (File f : StudyExport.existing(dir)) old.add(f.isDirectory() ? "folder " + f.getName() : f.getName());
        Object[] yn = {"Replace", "Cancel"};
        if (!old.isEmpty() && JOptionPane.showOptionDialog(this, "The folder " + dir.getName() + " already has:\n" + String.join("\n", old)
                + "\n\nFiles with the names of this export are replaced, other files stay.\nTo keep the old ones, choose an empty folder.",
                "Export all", JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, yn, yn[1]) != 0) return;
        prefs.put("outDir", dir.getPath());
        status.setText(" Exporting...");
        new SwingWorker<String, String>() {
            @Override protected String doInBackground() throws Exception {
                return new StudyExport(engine).all(dir, (Integer) dpi.getValue(), this::publish);
            }
            @Override protected void process(List<String> c) { status.setText(" Exporting: " + c.get(c.size() - 1)); }
            @Override protected void done() {
                try {
                    String r = get();
                    status.setText(" Saved to " + dir.getPath());
                    JOptionPane.showMessageDialog(StudyFrame.this, "Saved in " + dir.getPath() + ":\n" + r, "Export all", JOptionPane.INFORMATION_MESSAGE);
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(StudyFrame.this, "Export failed:\n" + (ex.getCause() != null ? ex.getCause() : ex), "Export all", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    /** Copies the selected table as HTML (Word / Excel keep the table) and as tab-separated text. */
    void copyTable() {
        StudyTables.Table t = selTable();
        if (t == null) {
            if (selSummary()) { Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(tabs.summaryText()), null); status.setText(" Key numbers copied"); }
            return;
        }
        StringBuilder tsv = new StringBuilder(t.title).append("\n").append(String.join("\t", t.head)).append("\n");
        for (String[] r : t.rows) tsv.append(String.join("\t", r)).append("\n");
        final String h = t.html(true), plain = tsv.toString();
        Transferable tr = new Transferable() {
            final DataFlavor htmlF = new DataFlavor("text/html;class=java.lang.String", "HTML");
            public DataFlavor[] getTransferDataFlavors() { return new DataFlavor[]{htmlF, DataFlavor.stringFlavor}; }
            public boolean isDataFlavorSupported(DataFlavor f) { return f.equals(htmlF) || f.equals(DataFlavor.stringFlavor); }
            public Object getTransferData(DataFlavor f) { return f.equals(htmlF) ? h : plain; }
        };
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(tr, null);
        status.setText(" " + t.title + " copied - paste into Word or Excel");
    }
}
