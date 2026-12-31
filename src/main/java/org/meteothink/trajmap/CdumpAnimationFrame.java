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

import org.jcodec.api.awt.AWTSequenceEncoder;
import org.jcodec.common.io.NIOUtils;
import org.jcodec.common.io.SeekableByteChannel;
import org.jcodec.common.model.Rational;
import org.w3c.dom.Node;

import javax.imageio.*;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.ImageOutputStream;
import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Animation of HYSPLIT concentration (cdump) fields on the main map: play / step through
 * the frames, and export them as an animated GIF, an MP4 (H.264) video or PNG frames.
 */
public class CdumpAnimationFrame extends JDialog {

    private final MapPanel map;
    private final LayoutTab layout;
    private final List<CdumpReader.Cdump> cdumps;
    private final CdumpLoader.Options opts;
    private final Runnable restore;

    private List<CdumpLoader.Frame> frames = new ArrayList<>();
    private int current = 0;

    private final JComboBox<String> modeBox = new JComboBox<>(CdumpLoader.FRAME_MODES);
    private final JComboBox<String> seasonBox;
    private final JComboBox<String> runBox = new JComboBox<>();
    private final List<CdumpReader.Cdump> runList = new ArrayList<>();
    private final JComboBox<String> sourceBox = new JComboBox<>(new String[]{
            "Map window", "Layout page (title, legend, text boxes; {period} {run} ... filled in)"});
    private final JSpinner rings = new JSpinner(new SpinnerNumberModel(0, 0, 20, 1));
    private final JSpinner ringKm = new JSpinner(new SpinnerNumberModel(100.0, 1.0, 5000.0, 50.0));
    private final JCheckBox calendar = new JCheckBox("Calendar order (oldest day first)", false);
    private final JCheckBox perRun = new JCheckBox("One file per run (e.g. each month separately)");
    private final JCheckBox sameScale = new JCheckBox("Same colour scale for all frames", true);
    private final JSlider slider = new JSlider(0, 0, 0);
    private final JLabel frameLabel = new JLabel(" ");
    private final JButton playBtn = new JButton("\u25B6 Play");
    private final JSpinner speed = new JSpinner(new SpinnerNumberModel(2.0, 0.2, 25.0, 0.5));
    private final JCheckBox loop = new JCheckBox("Loop", true);
    private final JCheckBox captionBox = new JCheckBox("Show time on map", true);
    private final JComboBox<String> sizeBox = new JComboBox<>(new String[]{
            "Same as map window / layout page", "1280 x 720 (HD)", "1920 x 1080 (Full HD)", "1024 x 768", "800 x 600"});
    private final JLabel status = new JLabel(" ");
    private final Timer timer;
    private boolean busy;

    public CdumpAnimationFrame(Frame owner, MapPanel map, LayoutTab layout, List<CdumpReader.Cdump> cdumps, CdumpLoader.Options base,
                               Runnable restore) {
        super(owner, "Concentration (cdump) Animation", false);
        this.map = map;
        this.layout = layout;
        this.cdumps = cdumps;
        this.restore = restore;
        opts = new CdumpLoader.Options();
        opts.pollutant = base.pollutant; opts.level = base.level; opts.levelM = base.levelM; opts.period = base.period;
        opts.season = base.season; opts.combine = base.combine; opts.log = base.log;

        String[] sn = SeasonalReport.seasonNames(0);
        String[] seasons = new String[sn.length + 1];
        seasons[0] = "All files";
        System.arraycopy(sn, 0, seasons, 1, sn.length);
        seasonBox = new JComboBox<>(seasons);
        seasonBox.setSelectedIndex(opts.season + 1);

        timer = new Timer(500, e -> {
            if (frames.isEmpty()) return;
            int n = current + 1;
            if (n >= frames.size()) {
                if (!loop.isSelected()) { stop(); return; }
                n = 0;
            }
            show(n);
        });

        JPanel p = new JPanel(new GridBagLayout());
        p.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(3, 4, 3, 4);
        g.anchor = GridBagConstraints.WEST;
        g.fill = GridBagConstraints.HORIZONTAL;
        int y = 0;
        g.gridx = 0; g.gridy = y; p.add(new JLabel("Frames:"), g);
        g.gridx = 1; g.gridwidth = 3; g.weightx = 1; p.add(modeBox, g); g.gridwidth = 1; g.weightx = 0;
        y++;
        g.gridx = 0; g.gridy = y; p.add(new JLabel("Season:"), g);
        g.gridx = 1; p.add(seasonBox, g);
        g.gridx = 2; g.gridwidth = 2; p.add(sameScale, g); g.gridwidth = 1;
        y++;
        g.gridx = 0; g.gridy = y; p.add(new JLabel("Run:"), g);
        g.gridx = 1; g.gridwidth = 2; p.add(runBox, g); g.gridwidth = 1;
        calendar.setToolTipText("Backward runs go back in time from their start; tick to show each run's days 1st -> last instead");
        g.gridx = 3; p.add(calendar, g);
        y++;
        g.gridx = 0; g.gridy = y; p.add(new JLabel("Draw frames from:"), g);
        g.gridx = 1; g.gridwidth = 2; p.add(sourceBox, g); g.gridwidth = 1;
        JButton tmpl = new JButton("Concentration layout...");
        tmpl.setToolTipText("Build a HYSPLIT concplot-style page on the Layout tab (title, map, colour bar, info box); edit it there");
        g.gridx = 3; p.add(tmpl, g);
        y++;
        JPanel rp = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        rp.add(new JLabel("Range circles around the receptor:")); rp.add(rings); rp.add(new JLabel("every")); rp.add(ringKm); rp.add(new JLabel("km"));
        g.gridx = 0; g.gridy = y; g.gridwidth = 4; p.add(rp, g); g.gridwidth = 1;
        y++;
        JLabel using = new JLabel(String.format(Locale.ROOT, "<html><font color=#555555>%s at %d m, %s of combined fields, %s colours "
                        + "(change in File > Concentration (cdump) Settings)</font></html>", opts.pollutant,
                cdumps.get(0).levels[opts.level], CdumpLoader.howWord(opts), opts.log ? "log" : "linear"));
        g.gridx = 0; g.gridy = y; g.gridwidth = 4; p.add(using, g); g.gridwidth = 1;
        y++;
        g.gridx = 0; g.gridy = y; g.gridwidth = 4; p.add(new JSeparator(), g); g.gridwidth = 1;
        y++;
        g.gridx = 0; g.gridy = y; g.gridwidth = 4; p.add(slider, g); g.gridwidth = 1;
        y++;
        frameLabel.setFont(frameLabel.getFont().deriveFont(Font.BOLD));
        g.gridx = 0; g.gridy = y; g.gridwidth = 4; p.add(frameLabel, g); g.gridwidth = 1;
        y++;
        JPanel ctl = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        JButton first = new JButton("|\u25C0"), prev = new JButton("\u25C0"), next = new JButton("\u25B6|"), last = new JButton("\u25B6\u25B6|");
        first.setToolTipText("First frame"); prev.setToolTipText("Previous frame");
        next.setToolTipText("Next frame"); last.setToolTipText("Last frame");
        ctl.add(first); ctl.add(prev); ctl.add(playBtn); ctl.add(next); ctl.add(last);
        ctl.add(Box.createHorizontalStrut(10));
        ctl.add(new JLabel("Speed (frames/s):")); ctl.add(speed); ctl.add(loop); ctl.add(captionBox);
        g.gridx = 0; g.gridy = y; g.gridwidth = 4; p.add(ctl, g); g.gridwidth = 1;
        y++;
        g.gridx = 0; g.gridy = y; g.gridwidth = 4; p.add(new JSeparator(), g); g.gridwidth = 1;
        y++;
        JPanel ex = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        JButton gif = new JButton("Export GIF..."), mp4 = new JButton("Export MP4 video..."), pdf = new JButton("Export PDF series..."),
                png = new JButton("Save frames (PNG)...");
        pdf.setToolTipText("One page per frame, like HYSPLIT concplot (vector pages when drawn from the Layout page)");
        ex.add(gif); ex.add(mp4); ex.add(pdf); ex.add(png);
        g.gridx = 0; g.gridy = y; g.gridwidth = 4; p.add(ex, g); g.gridwidth = 1;
        y++;
        JPanel ex2 = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        ex2.add(new JLabel("Export size:")); ex2.add(sizeBox); ex2.add(perRun);
        g.gridx = 0; g.gridy = y; g.gridwidth = 4; p.add(ex2, g); g.gridwidth = 1;
        y++;
        status.setForeground(new Color(80, 80, 80));
        g.gridx = 0; g.gridy = y; g.gridwidth = 3; g.weightx = 1; p.add(status, g); g.gridwidth = 1; g.weightx = 0;
        JButton close = new JButton("Close");
        g.gridx = 3; g.anchor = GridBagConstraints.EAST; g.fill = GridBagConstraints.NONE; p.add(close, g);
        setContentPane(p);

        runList.addAll(CdumpLoader.select(cdumps, opts));
        fillRuns();
        modeBox.addActionListener(e -> rebuild());
        runBox.addActionListener(e -> { if (!busy) rebuild(); });
        calendar.addActionListener(e -> rebuild());
        sourceBox.addActionListener(e -> { if (sourceBox.getSelectedIndex() == 1) layout.shown(); });
        tmpl.addActionListener(e -> buildTemplate());
        rings.setValue(map.getRingCount());
        ringKm.setValue(map.getRingKm());
        rings.addChangeListener(e -> applyRings());
        ringKm.addChangeListener(e -> applyRings());
        pdf.addActionListener(e -> export(3));
        seasonBox.addActionListener(e -> { opts.season = seasonBox.getSelectedIndex() - 1; fillRuns(); rebuild(); });
        sameScale.addActionListener(e -> rebuild());
        slider.addChangeListener(e -> { if (!busy && slider.getValue() != current) show(slider.getValue()); });
        first.addActionListener(e -> { stop(); show(0); });
        prev.addActionListener(e -> { stop(); show(Math.max(0, current - 1)); });
        next.addActionListener(e -> { stop(); show(Math.min(frames.size() - 1, current + 1)); });
        last.addActionListener(e -> { stop(); show(frames.size() - 1); });
        playBtn.addActionListener(e -> { if (timer.isRunning()) stop(); else play(); });
        speed.addChangeListener(e -> timer.setDelay(delayMs()));
        captionBox.addActionListener(e -> show(current));
        gif.addActionListener(e -> export(0));
        mp4.addActionListener(e -> export(1));
        png.addActionListener(e -> export(2));
        close.addActionListener(e -> dispose());

        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        pack();
        setMinimumSize(new Dimension(Math.max(620, getWidth()), getHeight()));
        Rectangle ob = owner.getBounds();
        setLocation(ob.x + Math.max(0, ob.width - getWidth() - 30), ob.y + Math.max(0, ob.height - getHeight() - 40));
        rebuild();
    }

    @Override
    public void dispose() {
        timer.stop();
        super.dispose();
        map.setFrameCaption(null);
        if (restore != null) restore.run();
    }

    private int delayMs() { return (int) Math.round(1000.0 / ((Number) speed.getValue()).doubleValue()); }

    private void play() {
        if (frames.size() < 2) return;
        if (current >= frames.size() - 1) show(0);
        timer.setDelay(delayMs());
        timer.setInitialDelay(delayMs());
        timer.start();
        playBtn.setText("\u275A\u275A Pause");
    }

    private void stop() {
        timer.stop();
        playBtn.setText("\u25B6 Play");
    }

    private void fillRuns() {
        busy = true;
        runList.clear();
        runList.addAll(CdumpLoader.select(cdumps, opts));
        runBox.removeAllItems();
        runBox.addItem("All runs, one after another (" + runList.size() + " files)");
        for (CdumpReader.Cdump c : runList) {
            int np = c.periods.size();
            long h = np > 0 ? CdumpLoader.periodHours(c, np - 1)[1] : 0;
            runBox.addItem(CdumpLoader.runName(c) + "  -  " + c.file.getName() + "  (" + np + " periods, " + h + " h)");
        }
        busy = false;
    }

    private CdumpReader.Cdump selectedRun() {
        int i = runBox.getSelectedIndex();
        return i <= 0 || i > runList.size() ? null : runList.get(i - 1);
    }

    private void applyRings() {
        map.setRings((Integer) rings.getValue(), ((Number) ringKm.getValue()).doubleValue());
        layout.page.repaint();
    }

    private List<CdumpLoader.Frame> makeFrames(CdumpReader.Cdump only) {
        return CdumpLoader.frames(cdumps, opts, modeBox.getSelectedIndex(), sameScale.isSelected(), only, calendar.isSelected());
    }

    private void rebuild() {
        stop();
        opts.season = seasonBox.getSelectedIndex() - 1;
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        try {
            frames = makeFrames(selectedRun());
        } catch (Exception ex) {
            frames = new ArrayList<>();
            status.setText("Error: " + ex.getMessage());
        } finally { setCursor(Cursor.getDefaultCursor()); }
        busy = true;
        slider.setMaximum(Math.max(0, frames.size() - 1));
        slider.setValue(0);
        slider.setMajorTickSpacing(Math.max(1, frames.size() / 12));
        slider.setPaintTicks(frames.size() > 1);
        busy = false;
        if (frames.isEmpty()) {
            frameLabel.setText("No frames: no file matches the chosen season / period.");
            return;
        }
        status.setText(frames.size() + " frames" + (sameScale.isSelected()
                ? String.format(Locale.ROOT, ", colour range %.3g - %.3g", frames.get(0).res().minValue, frames.get(0).res().maxValue) : ""));
        current = -1;
        show(0);
    }

    /** Put frame f (number i of n) on the map and into the layout placeholders. */
    private void apply(CdumpLoader.Frame f, int i, int n) {
        map.setGridResult(f.res());
        map.setShowGrid(true);
        map.setFrameCaption(captionBox.isSelected() ? f.caption : null);
        LayoutElement.TOKENS.putAll(f.tokens);
        LayoutElement.TOKENS.put("frame", String.valueOf(i + 1));
        LayoutElement.TOKENS.put("frames", String.valueOf(n));
        layout.page.repaint();
    }

    private void show(int i) {
        if (frames.isEmpty()) return;
        i = Math.max(0, Math.min(frames.size() - 1, i));
        current = i;
        CdumpLoader.Frame f = frames.get(i);
        apply(f, i, frames.size());
        busy = true;
        slider.setValue(i);
        busy = false;
        frameLabel.setText("Frame " + (i + 1) + " / " + frames.size() + ":  " + f.caption);
    }

    // ------------------------------------------------------------------ layout template

    /** HYSPLIT concplot-style page on the Layout tab: title lines, map, colour bar, info box. */
    private void buildTemplate() {
        LayoutPanel lp = layout.page;
        if (!lp.els.isEmpty()) {
            int r = JOptionPane.showConfirmDialog(this, "Replace the current Layout page with the concentration layout?\n"
                    + "(Undo on the Layout tab brings the old page back.)", "Concentration layout", JOptionPane.OK_CANCEL_OPTION);
            if (r != JOptionPane.OK_OPTION) return;
            lp.pushUndo();
        }
        lp.els.clear();
        lp.pageW = 595; lp.pageH = 842;                 // A4 portrait, like concplot
        double m = 30, W = lp.pageW - 2 * m;
        Font big = new Font(Fonts.FAMILY, Font.BOLD, 15), mid = new Font(Fonts.FAMILY, Font.PLAIN, 10);
        lp.els.add(new LayoutElement.Text(lp.pageW / 2 - 200, 16, 400, 22,
                "HYSPLIT {direction} concentration - {pollutant} at {level} AGL", big, 1));
        lp.els.add(new LayoutElement.Text(lp.pageW / 2 - 200, 42, 400, 16, "{period}", mid, 1));
        lp.els.add(new LayoutElement.Text(lp.pageW / 2 - 200, 58, 400, 16, "{run}   |   receptor {receptor}", mid, 1));
        double mapY = 82, mapH = 560;
        LayoutElement.MapFrame mf = new LayoutElement.MapFrame(m, mapY, W, mapH);
        lp.els.add(mf);
        lp.els.add(new LayoutElement.NorthArrow(m + W - 44, mapY + 10, 26, 40));
        lp.els.add(new LayoutElement.ScaleBar(m + 46, mapY + mapH - 56, 180, 30));
        LayoutElement.Legend lg = new LayoutElement.Legend(m, mapY + mapH + 12, W, 64);
        lg.type = 1;
        lg.horizontal = true;
        lg.border = true;
        lg.title = "{pollutant} {combine} (HYSPLIT concentration units)";
        lp.els.add(lg);
        LayoutElement.Text info = new LayoutElement.Text(m, mapY + mapH + 90, W, 60,
                "Maximum: {max}     Minimum: {min}\n"
                        + "Meteorology: {met}     Release height: {height}     Season: {season}\n"
                        + "Frame {frame} of {frames}     File: {file}", new Font(Fonts.FAMILY, Font.PLAIN, 9), 0);
        info.border = true;
        info.fill = Color.WHITE;
        lp.els.add(info);
        LayoutElement.Text note = new LayoutElement.Text(m, lp.pageH - 24, 300, 14,
                "Created with TrajectoryMap (MeteoInfo plugin) from HYSPLIT cdump output", new Font(Fonts.FAMILY, Font.ITALIC, 8), 0);
        note.color = new Color(90, 90, 90);
        lp.els.add(note);
        lp.onChange.run();
        lp.revalidate();
        layout.shown();
        sourceBox.setSelectedIndex(1);
        captionBox.setSelected(false);          // the page has its own time lines
        show(Math.max(0, current));
        if (!Boolean.getBoolean("trajmap.test")) JOptionPane.showMessageDialog(this, "<html>The concentration layout is on the <b>Layout</b> tab: drag, resize or edit any item there.<br>"
                + "Text boxes can use these placeholders; they are filled in for every frame:<br>"
                + "<tt>{period} {run} {time} {frame} {frames} {pollutant} {level} {direction} {receptor} {height}<br>"
                + "{met} {season} {combine} {max} {min} {file} {files}</tt><br><br>"
                + "Frames, the PDF series, GIF and MP4 are now drawn from this page.</html>",
                "Concentration layout", JOptionPane.INFORMATION_MESSAGE);
    }

    // ------------------------------------------------------------------ export

    private boolean fromLayout() { return sourceBox.getSelectedIndex() == 1; }

    /** Requested pixel width / height; 0 = natural size. */
    private int[] exportSize() {
        switch (sizeBox.getSelectedIndex()) {
            case 1: return new int[]{1280, 720};
            case 2: return new int[]{1920, 1080};
            case 3: return new int[]{1024, 768};
            case 4: return new int[]{800, 600};
            default: return new int[]{0, 0};
        }
    }

    /** Render frame f (number i of n) on the event thread; even = width and height made even (H.264). */
    private BufferedImage render(CdumpLoader.Frame f, int i, int n, boolean even) throws Exception {
        BufferedImage[] out = new BufferedImage[1];
        int[] sz = exportSize();
        Runnable r = () -> {
            apply(f, i, n);
            BufferedImage a;
            if (fromLayout()) {
                LayoutPanel lp = layout.page;
                double dpi = sz[0] > 0 ? 72.0 * Math.min(sz[0] / lp.pageW, sz[1] / lp.pageH) : 150;
                a = lp.renderImage(dpi);
            } else {
                int w = sz[0] > 0 ? sz[0] : Math.max(200, map.getWidth()), h = sz[1] > 0 ? sz[1] : Math.max(150, map.getHeight());
                a = map.exportImage(w, h);
            }
            int w = a.getWidth(), h = a.getHeight();
            if (even) { w += w & 1; h += h & 1; }
            BufferedImage rgb = new BufferedImage(w, h, BufferedImage.TYPE_3BYTE_BGR);
            Graphics2D g = rgb.createGraphics();
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, w, h);
            g.drawImage(a, 0, 0, null);
            g.dispose();
            out[0] = rgb;
        };
        if (SwingUtilities.isEventDispatchThread()) r.run(); else SwingUtilities.invokeAndWait(r);
        return out[0];
    }

    private static final String[] EXT = {"gif", "mp4", "", "pdf"};

    /** kind 0 = GIF, 1 = MP4, 2 = PNG frames, 3 = PDF series. */
    private void export(int kind) {
        if (frames.isEmpty()) return;
        stop();
        JFileChooser fc = new JFileChooser();
        CdumpReader.Cdump run = selectedRun();
        String base = "cdump_animation" + (run != null ? "_" + CdumpLoader.runName(run) : "");
        boolean batch = perRun.isSelected();
        if (kind == 0) fc.setFileFilter(new FileNameExtensionFilter("Animated GIF (*.gif)", "gif"));
        else if (kind == 1) fc.setFileFilter(new FileNameExtensionFilter("MP4 video, H.264 (*.mp4)", "mp4"));
        else if (kind == 3) fc.setFileFilter(new FileNameExtensionFilter("PDF, one page per frame (*.pdf)", "pdf"));
        if (kind == 2) { fc.setDialogTitle("Folder for the PNG frames"); fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY); }
        else {
            fc.setSelectedFile(new File(base + "." + EXT[kind]));
            if (batch) fc.setDialogTitle("Base name - each run is saved as <name>_YYYY-MM." + EXT[kind]);
        }
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        File f = fc.getSelectedFile();
        if (kind != 2 && !f.getName().toLowerCase(Locale.ROOT).endsWith("." + EXT[kind])) f = new File(f.getPath() + "." + EXT[kind]);
        if (kind == 2 && !f.exists() && !f.mkdirs()) { status.setText("Cannot create " + f); return; }
        List<File> outs = new ArrayList<>();
        for (CdumpReader.Cdump c : batch ? runList : Collections.<CdumpReader.Cdump>singletonList(null)) outs.add(outFile(kind, f, c));
        if (kind == 2) {
            List<File> old = new ArrayList<>();
            for (File d : outs) {
                File[] in = d.listFiles((dir, n) -> n.matches("frame_\\d+\\.png"));
                if (in != null) old.addAll(Arrays.asList(in));
            }
            outs = old;
        }
        if (Dialogs.replace(this, outs)) exportTo(kind, f, batch);
    }

    /** File (PNG: folder) of one run when every run is saved on its own; run null = the chosen file itself. */
    private static File outFile(int kind, File out, CdumpReader.Cdump run) {
        if (run == null) return out;
        String rn = CdumpLoader.runName(run), nm = out.getName(), ext = "." + EXT[kind];
        return kind == 2 ? new File(out, rn) : new File(out.getParentFile(), nm.substring(0, nm.length() - ext.length()) + "_" + rn + ext);
    }

    SwingWorker<String, Integer> exportTo(int kind, File f) { return exportTo(kind, f, false); }

    /**
     * Write the frames to out in the background. batch: one file per run (the current run
     * selection is ignored), named <name>_<run>.<ext> (PNG: a sub-folder per run).
     */
    SwingWorker<String, Integer> exportTo(int kind, File out, boolean batch) {
        final double fps = ((Number) speed.getValue()).doubleValue();
        final int keep = current;
        // jobs: (output file, frames)
        final List<File> outs = new ArrayList<>();
        final List<List<CdumpLoader.Frame>> sets = new ArrayList<>();
        if (batch) {
            for (CdumpReader.Cdump c : runList) {
                List<CdumpLoader.Frame> fs = makeFrames(c);
                if (fs.isEmpty()) continue;
                outs.add(outFile(kind, out, c));
                sets.add(fs);
            }
        } else {
            outs.add(out);
            sets.add(frames);
        }
        int total = 0;
        for (List<CdumpLoader.Frame> fs : sets) total += fs.size();

        JDialog prog = new JDialog(this, "Exporting", false);
        JProgressBar bar = new JProgressBar(0, Math.max(1, total));
        bar.setStringPainted(true);
        JButton cancel = new JButton("Cancel");
        JPanel pp = new JPanel(new BorderLayout(6, 6));
        pp.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        pp.add(new JLabel("Writing " + (outs.size() == 1 ? outs.get(0).getName() : outs.size() + " files") + " (" + total + " frames)"),
                BorderLayout.NORTH);
        pp.add(bar, BorderLayout.CENTER);
        pp.add(cancel, BorderLayout.EAST);
        prog.setContentPane(pp);
        prog.pack();
        prog.setSize(Math.max(420, prog.getWidth()), prog.getHeight());
        prog.setLocationRelativeTo(this);

        SwingWorker<String, Integer> sw = new SwingWorker<String, Integer>() {
            int done = 0;

            @Override
            protected String doInBackground() throws Exception {
                for (int j = 0; j < outs.size() && !isCancelled(); j++) {
                    File o = outs.get(j);
                    List<CdumpLoader.Frame> fs = sets.get(j);
                    if (kind == 0) writeGif(o, fs);
                    else if (kind == 1) writeMp4(o, fs);
                    else if (kind == 3) writePdf(o, fs);
                    else writePngs(o, fs);
                }
                if (isCancelled()) return null;
                return outs.size() == 1 ? outs.get(0).getPath()
                        : outs.size() + " files in " + outs.get(0).getParentFile().getPath() + "\n(" + outs.get(0).getName() + " ... "
                        + outs.get(outs.size() - 1).getName() + ")";
            }

            private void step() { publish(++done); }

            private void writeGif(File o, List<CdumpLoader.Frame> fs) throws Exception {
                ImageWriter wr = gifWriter();
                try (ImageOutputStream ios = ImageIO.createImageOutputStream(o)) {
                    wr.setOutput(ios);
                    wr.prepareWriteSequence(null);
                    int n = fs.size(), delay = Math.max(2, (int) Math.round(100.0 / fps));   // 1/100 s
                    for (int i = 0; i < n && !isCancelled(); i++) {
                        BufferedImage im = render(fs.get(i), i, n, false);
                        // hold the last frame a little longer before the loop starts again
                        int d = i == n - 1 && n > 1 ? Math.max(delay, 150) : delay;
                        wr.writeToSequence(new IIOImage(im, null, gifMeta(wr, im, d, loop.isSelected(), i == 0)), null);
                        step();
                    }
                    wr.endWriteSequence();
                } finally { wr.dispose(); }
            }

            private void writeMp4(File o, List<CdumpLoader.Frame> fs) throws Exception {
                SeekableByteChannel ch = NIOUtils.writableChannel(o);
                try {
                    // whole frames per second; slower speeds repeat each frame
                    int vfps = Math.max(1, (int) Math.round(fps)), rep = fps < 1 ? (int) Math.round(1 / fps) : 1;
                    AWTSequenceEncoder enc = new AWTSequenceEncoder(ch, Rational.R(vfps, 1));
                    int n = fs.size();
                    for (int i = 0; i < n && !isCancelled(); i++) {
                        BufferedImage im = render(fs.get(i), i, n, true);
                        int r = rep * (i == n - 1 && n > 1 ? Math.max(1, (int) Math.round(vfps * 1.5 / rep)) : 1);
                        for (int k = 0; k < r; k++) enc.encodeImage(im);
                        step();
                    }
                    enc.finish();
                } finally { NIOUtils.closeQuietly(ch); }
            }

            private void writePngs(File dir, List<CdumpLoader.Frame> fs) throws Exception {
                if (!dir.exists() && !dir.mkdirs()) throw new java.io.IOException("Cannot create " + dir);
                int n = fs.size(), digits = String.valueOf(n).length();
                for (int i = 0; i < n && !isCancelled(); i++) {
                    BufferedImage im = render(fs.get(i), i, n, false);
                    ImageIO.write(im, "png", new File(dir, String.format(Locale.ROOT, "frame_%0" + digits + "d.png", i + 1)));
                    step();
                }
            }

            /** One page per frame: vector pages from the Layout page, image pages from the map window. */
            private void writePdf(File o, List<CdumpLoader.Frame> fs) throws Exception {
                Class<?> c = LayoutPanel.loadClass("org.freehep.graphicsio.pdf.PDFGraphics2D");
                Class<?> up = LayoutPanel.loadClass("org.freehep.graphicsbase.util.UserProperties");
                if (c == null || up == null) throw new Exception("The FreeHEP PDF library was not found.");
                int n = fs.size();
                boolean lay = fromLayout();
                Dimension d;
                BufferedImage first = null;
                if (lay) d = new Dimension((int) Math.round(layout.page.pageW), (int) Math.round(layout.page.pageH));
                else {
                    first = render(fs.get(0), 0, n, false);
                    // page in points: the map at 96 dpi
                    d = new Dimension((int) Math.round(first.getWidth() * 0.75), (int) Math.round(first.getHeight() * 0.75));
                }
                Object vg = c.getConstructor(File.class, Dimension.class).newInstance(o, d);
                String pre = c.getName() + ".";
                Object p = up.getConstructor().newInstance();
                up.getMethod("setProperty", String.class, String.class).invoke(p, pre + "PageSize", pre + "Custom PageSize");
                up.getMethod("setProperty", String.class, Dimension.class).invoke(p, pre + "Custom PageSize", d);
                up.getMethod("setProperty", String.class, Insets.class).invoke(p, pre + "PageMargins", new Insets(0, 0, 0, 0));
                up.getMethod("setProperty", String.class, boolean.class).invoke(p, pre + "FitToPage", false);
                up.getMethod("setProperty", String.class, boolean.class).invoke(p, pre + "EmbedFonts", true);
                c.getMethod("setProperties", java.util.Properties.class).invoke(vg, p);
                c.getMethod("setMultiPage", boolean.class).invoke(vg, true);
                c.getMethod("startExport").invoke(vg);
                try {
                    for (int i = 0; i < n && !isCancelled(); i++) {
                        final int k = i;
                        String title = "Frame " + (i + 1) + ": " + fs.get(i).caption;
                        c.getMethod("openPage", Dimension.class, String.class).invoke(vg, d, title);
                        Graphics2D g = (Graphics2D) vg;
                        if (lay) {
                            Exception[] err = new Exception[1];
                            SwingUtilities.invokeAndWait(() -> {
                                try { apply(fs.get(k), k, n); layout.page.paintPage(g); } catch (Exception ex) { err[0] = ex; }
                            });
                            if (err[0] != null) throw err[0];
                        } else {
                            BufferedImage im = i == 0 ? first : render(fs.get(i), i, n, false);
                            g.drawImage(im, 0, 0, d.width, d.height, null);
                        }
                        c.getMethod("closePage").invoke(vg);
                        step();
                    }
                } finally { c.getMethod("endExport").invoke(vg); }
            }

            @Override
            protected void process(List<Integer> c) { bar.setValue(c.get(c.size() - 1)); }

            @Override
            protected void done() {
                prog.dispose();
                show(keep);
                try {
                    String r = get();
                    status.setText("Saved " + r.replace('\n', ' '));
                    if (!Boolean.getBoolean("trajmap.test"))
                        JOptionPane.showMessageDialog(CdumpAnimationFrame.this, "Saved:\n" + r, "Export", JOptionPane.INFORMATION_MESSAGE);
                } catch (java.util.concurrent.CancellationException ce) {
                    status.setText("Export cancelled (the last file is incomplete).");
                } catch (Exception ex) {
                    Throwable t = ex.getCause() != null ? ex.getCause() : ex;
                    if (t instanceof java.lang.reflect.InvocationTargetException && t.getCause() != null) t = t.getCause();
                    status.setText("Export failed: " + t);
                    t.printStackTrace();
                    JOptionPane.showMessageDialog(CdumpAnimationFrame.this, "Export failed:\n" + t, "Export", JOptionPane.ERROR_MESSAGE);
                }
            }
        };
        cancel.addActionListener(e -> sw.cancel(false));
        prog.setVisible(true);
        sw.execute();
        return sw;
    }

    /** A GIF writer that can write animations (MeteoInfo also ships FreeHEP's single-image GIF writer). */
    private static ImageWriter gifWriter() throws java.io.IOException {
        ImageWriter any = null;
        for (java.util.Iterator<ImageWriter> it = ImageIO.getImageWritersByFormatName("gif"); it.hasNext(); ) {
            ImageWriter w = it.next();
            if (w.canWriteSequence()) return w;
            any = w;
        }
        throw new java.io.IOException("No animated-GIF writer in this Java" + (any != null ? " (only " + any.getClass().getName() + ")" : ""));
    }

    /** GIF frame metadata: delay (1/100 s), and the loop extension on the first frame. */
    private static IIOMetadata gifMeta(ImageWriter wr, BufferedImage im, int delay, boolean loop, boolean first) throws Exception {
        ImageWriteParam prm = wr.getDefaultWriteParam();
        IIOMetadata md = wr.getDefaultImageMetadata(ImageTypeSpecifier.createFromRenderedImage(im), prm);
        String fmt = md.getNativeMetadataFormatName();
        IIOMetadataNode root = (IIOMetadataNode) md.getAsTree(fmt);
        IIOMetadataNode gce = child(root, "GraphicControlExtension");
        gce.setAttribute("disposalMethod", "none");
        gce.setAttribute("userInputFlag", "FALSE");
        gce.setAttribute("transparentColorFlag", "FALSE");
        gce.setAttribute("delayTime", Integer.toString(delay));
        gce.setAttribute("transparentColorIndex", "0");
        if (first && loop) {
            IIOMetadataNode aes = child(root, "ApplicationExtensions");
            IIOMetadataNode ae = new IIOMetadataNode("ApplicationExtension");
            ae.setAttribute("applicationID", "NETSCAPE");
            ae.setAttribute("authenticationCode", "2.0");
            ae.setUserObject(new byte[]{1, 0, 0});   // loop forever
            aes.appendChild(ae);
        }
        md.setFromTree(fmt, root);
        return md;
    }

    private static IIOMetadataNode child(IIOMetadataNode root, String name) {
        for (Node n = root.getFirstChild(); n != null; n = n.getNextSibling())
            if (n.getNodeName().equalsIgnoreCase(name)) return (IIOMetadataNode) n;
        IIOMetadataNode n = new IIOMetadataNode(name);
        root.appendChild(n);
        return n;
    }
}
