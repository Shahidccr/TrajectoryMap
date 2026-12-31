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
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.*;
import java.util.List;

/**
 * Main frame for the TrajectoryMap plugin.
 * Provides toolbar, map panel, analysis controls, layer management.
 */
public class TrajectoryMapFrame extends JFrame {

    private MapPanel mapPanel;
    private LayoutTab layoutTab;
    private JTabbedPane mainTabs;
    private JList<String> layerList;
    private DefaultListModel<String> layerModel;
    private JLabel statusBar;

    // Loaded data
    private TdumpParser.TdumpData trajectoryData;
    private double[] concentrations;
    private final List<MapPanel.EmissionData> emissionData = new ArrayList<>();

    // Layer tracking
    private final List<MapLayer> layers = new ArrayList<>();

    // Grid analysis config
    private GridSettings gridSettings = new GridSettings();
    private GridAnalysis.Method lastMethod = null;
    private GridAnalysis.GridResult lastSignificance = null;

    public TrajectoryMapFrame() {
        super("TrajectoryMap - Trajectory Analysis");
        setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        setSize(1100, 750);
        setLocationRelativeTo(null);

        initMenuBar();
        initToolbar();
        initMainPanel();
        initStatusBar();

        // Default layers
        addLayer(new MapLayer("Coastlines", MapLayer.LayerType.COASTLINE, true, 0));
        addLayer(new MapLayer("Boundaries", MapLayer.LayerType.BOUNDARY, true, 1));
        addLayer(new MapLayer("Grid Lines", MapLayer.LayerType.GRID_LINES, true, 2));
        updateLayerList();
    }

    // ================================================================
    // Menu bar
    // ================================================================
    private void initMenuBar() {
        JMenuBar mb = new JMenuBar();

        // File menu
        JMenu fileMenu = new JMenu("File");
        JMenuItem openTraj = new JMenuItem("Open Trajectory (tdump / TGS / shapefile / CSV)...");
        openTraj.addActionListener(e -> openTrajectoryFile());
        fileMenu.add(openTraj);

        JMenuItem openMulti = new JMenuItem("Open Multiple Trajectories...");
        openMulti.addActionListener(e -> openMultipleTrajectories());
        fileMenu.add(openMulti);

        JMenuItem openFolder = new JMenuItem("Open Trajectory Folder(s) (all tdump files, Ctrl+click for several)...");
        openFolder.addActionListener(e -> openTrajectoryFolder());
        fileMenu.add(openFolder);

        fileMenu.addSeparator();
        JMenuItem openCd = new JMenuItem("Open HYSPLIT Concentration (cdump) file(s)...");
        openCd.addActionListener(e -> openCdumpFiles());
        fileMenu.add(openCd);
        JMenuItem openCdF = new JMenuItem("Open cdump Folder(s) (e.g. all Concentration_Backward)...");
        openCdF.addActionListener(e -> openCdumpFolders());
        fileMenu.add(openCdF);
        JMenuItem cdSet = new JMenuItem("Concentration (cdump) Settings...");
        cdSet.addActionListener(e -> {
            if (cdumps == null || cdumps.isEmpty())
                JOptionPane.showMessageDialog(this, "Open cdump files first.", "cdump", JOptionPane.INFORMATION_MESSAGE);
            else showCdump(cdumpOptions);
        });
        fileMenu.add(cdSet);
        JMenuItem cdAnim = new JMenuItem("Animate Concentration (cdump) - play, GIF, MP4...");
        cdAnim.addActionListener(e -> animateCdump());
        fileMenu.add(cdAnim);

        fileMenu.addSeparator();

        JMenuItem importConc = new JMenuItem("Import Concentration Data...");
        importConc.addActionListener(e -> importConcentrations());
        fileMenu.add(importConc);

        fileMenu.addSeparator();

        JMenuItem exportRes = new JMenuItem("Export Analysis Result (GeoTIFF / ASCII grid / shapefile / CSV)...");
        exportRes.addActionListener(e -> exportResult());
        fileMenu.add(exportRes);

        JMenuItem kmlItem = new JMenuItem("Export to Google Earth (KML / KMZ)...");
        kmlItem.addActionListener(e -> exportKml());
        fileMenu.add(kmlItem);

        JMenuItem svgItem = new JMenuItem("Export Map for Adobe Illustrator (layered SVG)...");
        svgItem.addActionListener(e -> exportLayeredSvg());
        fileMenu.add(svgItem);

        JMenuItem layoutItem = new JMenuItem("Page Layout (title, legend, north arrow, scale bar)...");
        layoutItem.addActionListener(e -> mainTabs.setSelectedComponent(layoutTab));
        fileMenu.add(layoutItem);

        JMenuItem savePng = new JMenuItem("Save as PNG...");
        savePng.addActionListener(e -> saveAsPNG());
        fileMenu.add(savePng);

        JMenuItem saveHighRes = new JMenuItem("Save High Resolution...");
        saveHighRes.addActionListener(e -> saveHighResolution());
        fileMenu.add(saveHighRes);

        fileMenu.addSeparator();

        JMenuItem close = new JMenuItem("Close");
        close.addActionListener(e -> dispose());
        fileMenu.add(close);

        mb.add(fileMenu);

        // Trajectory menu
        JMenu trajMenu = new JMenu("Trajectory");
        JMenuItem setStation = new JMenuItem("Set Station...");
        setStation.addActionListener(e -> setStationDialog());
        trajMenu.add(setStation);

        JMenuItem gridConfig = new JMenuItem("Grid Settings...");
        gridConfig.addActionListener(e -> gridConfigDialog());
        trajMenu.add(gridConfig);

        JMenuItem hyPlot = new JMenuItem("Trajectory Plot (HYSPLIT style)...");
        hyPlot.addActionListener(e -> openTrajectoryPlot(null));
        trajMenu.add(hyPlot);

        JMenuItem wx = new JMenuItem("Weather Map (NetCDF / GRIB, shaded field + wind)...");
        wx.addActionListener(e -> new WeatherMapFrame(this, filteredData()).setVisible(true));
        trajMenu.add(wx);

        JMenuItem view3d = new JMenuItem("3D View...");
        view3d.addActionListener(e -> open3DView(null));
        trajMenu.add(view3d);

        mb.add(trajMenu);

        // Analysis menu
        JMenu analysisMenu = new JMenu("Analysis");
        for (GridAnalysis.Method method : GridAnalysis.Method.values()) {
            if (method == GridAnalysis.Method.CONCENTRATION) continue;
            JMenuItem item = new JMenuItem(method.label);
            item.setToolTipText(method.about());
            item.addActionListener(e -> runAnalysis(method));
            analysisMenu.add(item);
        }
        analysisMenu.addSeparator();

        JMenuItem seasonal = new JMenuItem("Seasonal Report...");
        seasonal.addActionListener(e -> seasonalReport());
        analysisMenu.add(seasonal);
        JMenuItem study = new JMenuItem("AQI & Transport Study (paper figures, tables, numbers)...");
        study.addActionListener(e -> new StudyFrame().setVisible(true));
        analysisMenu.add(study);

        JMenuItem selEvent = new JMenuItem("Selected Event...");
        selEvent.addActionListener(e -> selectedEventDialog());
        analysisMenu.add(selEvent);

        JMenuItem emissionInv = new JMenuItem("Emission Inventory...");
        emissionInv.addActionListener(e -> importEmissionInventory());
        analysisMenu.add(emissionInv);

        analysisMenu.addSeparator();

        JMenuItem clusterItem = new JMenuItem("Cluster Analysis...");
        clusterItem.addActionListener(e -> clusterDialog());
        analysisMenu.add(clusterItem);

        JMenuItem clusterPlots = new JMenuItem("Cluster Plots (HYSPLIT style)...");
        clusterPlots.addActionListener(e -> {
            if (mapPanel.getClusters() == null) {
                JOptionPane.showMessageDialog(this, "Run Cluster Analysis first.", "Cluster Plots",
                        JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            new ClusterPlotFrame(this, trajectoryData, mapPanel.getClusters(),
                    GridSettings.receptor(trajectoryData)).setVisible(true);
        });
        analysisMenu.add(clusterPlots);

        analysisMenu.addSeparator();

        JMenuItem focusSmooth = new JMenuItem("Focus (Smooth Grid)");
        focusSmooth.addActionListener(e -> focusGrid());
        analysisMenu.add(focusSmooth);

        JMenuItem findPeak = new JMenuItem("Peak (Find Peaks)");
        findPeak.addActionListener(e -> findPeaks());
        analysisMenu.add(findPeak);

        JMenuItem clearGrid = new JMenuItem("Clear Grid Result");
        clearGrid.addActionListener(e -> {
            mapPanel.setGridResult(null);
            removeLayers(MapLayer.LayerType.GRID_ANALYSIS);
            updateLayerList();
        });
        analysisMenu.add(clearGrid);

        JMenuItem clearEmis = new JMenuItem("Clear Emission Inventory");
        clearEmis.addActionListener(e -> {
            emissionData.clear();
            mapPanel.setEmissionData(null);
            removeLayers(MapLayer.LayerType.EMISSION);
            updateLayerList();
        });
        analysisMenu.add(clearEmis);

        mb.add(analysisMenu);

        // View menu
        JMenu viewMenu = new JMenu("View");
        JMenuItem colorItem = new JMenuItem("Color Settings...");
        colorItem.addActionListener(e -> colorbarDialog());
        viewMenu.add(colorItem);
        linesItem.setToolTipText("Hides or shows the lines only: the analysis still uses all trajectories. To leave trajectories out, untick them in Layers.");
        linesItem.addActionListener(e -> mapPanel.setShowTrajectories(linesItem.isSelected()));
        viewMenu.add(linesItem);
        mb.add(viewMenu);

        // Help menu: tutorial, licence, about
        JMenu aboutMenu = new JMenu("Help");
        JMenuItem tutItem = new JMenuItem("Tutorial");
        tutItem.setAccelerator(KeyStroke.getKeyStroke("F1"));
        tutItem.addActionListener(e -> HelpDialog.show(this, 0));
        JMenuItem licItem = new JMenuItem("Licence");
        licItem.addActionListener(e -> HelpDialog.show(this, 1));
        JMenuItem aboutItem = new JMenuItem("About TrajectoryMap");
        aboutItem.addActionListener(e -> JOptionPane.showMessageDialog(this, HelpDialog.aboutText(),
                "About", JOptionPane.INFORMATION_MESSAGE));
        aboutMenu.add(tutItem);
        aboutMenu.add(licItem);
        aboutMenu.addSeparator();
        aboutMenu.add(aboutItem);
        mb.add(aboutMenu);

        setJMenuBar(mb);
    }

    // ================================================================
    // Toolbar
    // ================================================================
    private void initToolbar() {
        JToolBar tb = new JToolBar();
        tb.setFloatable(false);

        JButton resetBtn = new JButton("Reset");
        resetBtn.addActionListener(e -> mapPanel.resetView());
        tb.add(resetBtn);

        JButton panBtn = new JButton("Pan");
        panBtn.addActionListener(e -> mapPanel.setCurrentTool("Pan"));
        tb.add(panBtn);

        JButton zoomInBtn = new JButton("Zoom");
        zoomInBtn.addActionListener(e -> mapPanel.setCurrentTool("Zoom"));
        tb.add(zoomInBtn);

        tb.addSeparator();

        JButton colorBtn = new JButton("Color");
        colorBtn.addActionListener(e -> colorbarDialog());
        tb.add(colorBtn);

        JButton textBtn = new JButton("Text");
        textBtn.addActionListener(e -> addTextDialog());
        tb.add(textBtn);

        JButton pointBtn = new JButton("Point");
        pointBtn.addActionListener(e -> addPointDialog());
        tb.add(pointBtn);

        tb.addSeparator();

        JButton gridBtn = new JButton("Grid");
        gridBtn.setToolTipText("Grid settings: cell size, extent, weight function, smooth shading, map scale");
        gridBtn.addActionListener(e -> gridConfigDialog());
        tb.add(gridBtn);

        JButton plotBtn = new JButton("Plot");
        plotBtn.setToolTipText("HYSPLIT-style trajectory plot with height panel");
        plotBtn.addActionListener(e -> openTrajectoryPlot(null));
        tb.add(plotBtn);

        JButton wxBtn = new JButton("Weather");
        wxBtn.setToolTipText("Weather map from NetCDF / GRIB: shaded field (e.g. 850 hPa height) with wind vectors");
        wxBtn.addActionListener(e -> new WeatherMapFrame(this, filteredData()).setVisible(true));
        tb.add(wxBtn);

        JButton view3dBtn = new JButton("3D");
        view3dBtn.setToolTipText("3D view of trajectories with their height");
        view3dBtn.addActionListener(e -> open3DView(null));
        tb.add(view3dBtn);

        JButton saveBtn = new JButton("Save");
        saveBtn.addActionListener(e -> saveAsPNG());
        tb.add(saveBtn);

        tb.addSeparator();

        // Layer dropdown for quick toggle
        JLabel layerLabel = new JLabel("  Layers: ");
        tb.add(layerLabel);

        add(tb, BorderLayout.NORTH);
    }

    // ================================================================
    // Main panel with map and side panels
    // ================================================================
    private void initMainPanel() {
        mapPanel = new MapPanel();

        // Right side: Layer list + Analysis buttons
        JPanel rightPanel = new JPanel(new BorderLayout());
        rightPanel.setPreferredSize(new Dimension(250, 0));

        // Layer list panel
        JPanel layerPanel = new JPanel(new BorderLayout());
        layerPanel.setBorder(BorderFactory.createTitledBorder("Map"));
        layerModel = new DefaultListModel<>();
        layerList = new JList<>(layerModel);
        layerList.setFont(new Font("SansSerif", Font.PLAIN, 11));
        layerList.setToolTipText("<html>Click: show/hide layer &nbsp;|&nbsp; Drag up or down: change drawing order (top of the list is drawn on top)"
                + "<br>Right-click: remove analysis, cluster or emission layer</html>");
        layerList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        // drag a layer up or down to change the drawing order
        MouseAdapter dragger = new MouseAdapter() {
            int from = -1;
            boolean moved;
            @Override public void mousePressed(MouseEvent e) {
                from = SwingUtilities.isLeftMouseButton(e) ? layerList.locationToIndex(e.getPoint()) : -1;
                moved = false;
            }
            @Override public void mouseDragged(MouseEvent e) {
                if (from < 0) return;
                int to = layerList.locationToIndex(e.getPoint());
                if (to >= 0 && to != from) {
                    moveLayer(from, to);
                    from = to;
                    moved = true;
                    layerList.setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
                }
            }
            @Override public void mouseReleased(MouseEvent e) {
                layerList.setCursor(Cursor.getDefaultCursor());
                from = -1;
            }
        };
        layerList.addMouseListener(dragger);
        layerList.addMouseMotionListener(dragger);
        layerList.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                int idx = layerList.locationToIndex(e.getPoint());
                if (idx >= 0 && idx < layers.size()) {
                    if (SwingUtilities.isLeftMouseButton(e)) {
                        MapLayer layer = layers.get(idx);
                        layer.setVisible(!layer.isVisible());
                        applyLayerVisibility(layer);
                        updateLayerList();
                    } else if (SwingUtilities.isRightMouseButton(e)) {
                        // Right click to delete analysis layers
                        MapLayer layer = layers.get(idx);
                        if (layer.getType() == MapLayer.LayerType.GRID_ANALYSIS
                                || layer.getType() == MapLayer.LayerType.EMISSION
                                || layer.getType() == MapLayer.LayerType.CLUSTER) {
                            int result = JOptionPane.showConfirmDialog(TrajectoryMapFrame.this,
                                    "Delete layer: " + layer.getName() + "?",
                                    "Delete Layer", JOptionPane.YES_NO_OPTION);
                            if (result == JOptionPane.YES_OPTION) {
                                layers.remove(idx);
                                if (layer.getType() == MapLayer.LayerType.GRID_ANALYSIS) {
                                    mapPanel.setGridResult(null);
                                } else if (layer.getType() == MapLayer.LayerType.CLUSTER) {
                                    mapPanel.setClusters(null);
                                } else if (layer.getType() == MapLayer.LayerType.EMISSION) {
                                    emissionData.clear();
                                    mapPanel.setEmissionData(null);
                                }
                                updateLayerList();
                                statusBar.setText(" Removed layer: " + layer.getName());
                            }
                        }
                    }
                }
            }
        });
        JScrollPane layerScroll = new JScrollPane(layerList);
        layerPanel.add(layerScroll, BorderLayout.CENTER);
        JPanel orderBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 3, 1));
        JButton upBtn = new JButton("\u25B2 Up"), downBtn = new JButton("\u25BC Down");
        upBtn.setToolTipText("Move the selected layer up (drawn above the layers below it)");
        downBtn.setToolTipText("Move the selected layer down");
        for (JButton b : new JButton[]{upBtn, downBtn}) { b.setMargin(new Insets(1, 6, 1, 6)); b.setFont(new Font("SansSerif", Font.PLAIN, 11)); }
        upBtn.addActionListener(e -> { int i = layerList.getSelectedIndex(); if (i > 0) moveLayer(i, i - 1); });
        downBtn.addActionListener(e -> { int i = layerList.getSelectedIndex(); if (i >= 0 && i < layers.size() - 1) moveLayer(i, i + 1); });
        orderBar.add(upBtn); orderBar.add(downBtn);
        orderBar.add(new JLabel("<html><font color=#666>or drag; top = drawn on top</font></html>"));
        layerPanel.add(orderBar, BorderLayout.SOUTH);
        rightPanel.add(filterPanel(), BorderLayout.NORTH);
        rightPanel.add(layerPanel, BorderLayout.CENTER);

        // Analysis buttons panel
        JPanel analysisPanel = new JPanel(new GridLayout(0, 2, 3, 3));
        analysisPanel.setBorder(BorderFactory.createTitledBorder("Trajectory Based Analysis"));

        JButton freqBtn = createAnalysisButton("Frequency", GridAnalysis.Method.FREQUENCY);
        JButton cfaBtn = createAnalysisButton("CFA", GridAnalysis.Method.CFA);
        JButton cwtBtn = createAnalysisButton("CWT", GridAnalysis.Method.CWT);
        JButton selEvtBtn = new JButton("Selected Event");
        selEvtBtn.addActionListener(e -> selectedEventDialog());
        JButton pscfBtn = createAnalysisButton("PSCF", GridAnalysis.Method.PSCF);
        JButton rtwcBtn = createAnalysisButton("RTWC", GridAnalysis.Method.RTWC);
        JButton sqrtBtn = createAnalysisButton("SQRT-CWT", GridAnalysis.Method.SQRT_CWT);
        JButton emissionBtn = new JButton("Emission Inventory");
        emissionBtn.addActionListener(e -> importEmissionInventory());

        for (JButton b : new JButton[]{freqBtn, cfaBtn, cwtBtn, selEvtBtn, pscfBtn, rtwcBtn, sqrtBtn, emissionBtn}) {
            b.setMargin(new Insets(3, 4, 3, 4));
            b.setFont(new Font("SansSerif", Font.PLAIN, 11));
        }
        JButton clusterBtn = new JButton("Cluster");
        clusterBtn.addActionListener(e -> clusterDialog());
        JButton sigBtn = new JButton("Significance");
        sigBtn.setToolTipText("Permutation test: which cells of PSCF / CWT / CFA / RTWC are statistically significant");
        sigBtn.addActionListener(e -> significanceDialog());
        for (JButton b : new JButton[]{clusterBtn, sigBtn}) {
            b.setMargin(new Insets(3, 4, 3, 4));
            b.setFont(new Font("SansSerif", Font.PLAIN, 11));
        }
        analysisPanel.add(freqBtn);
        analysisPanel.add(cfaBtn);
        analysisPanel.add(cwtBtn);
        analysisPanel.add(selEvtBtn);
        analysisPanel.add(pscfBtn);
        analysisPanel.add(rtwcBtn);
        analysisPanel.add(sqrtBtn);
        analysisPanel.add(emissionBtn);
        analysisPanel.add(clusterBtn);
        analysisPanel.add(sigBtn);
        JButton seasonBtn = new JButton("Seasonal Report");
        seasonBtn.setToolTipText("Dry season / pre-monsoon / wet season report of the trajectories (all, or those that match the filter)");
        seasonBtn.setFont(clusterBtn.getFont());
        seasonBtn.setMargin(clusterBtn.getMargin());
        seasonBtn.addActionListener(e -> seasonalReport());
        analysisPanel.add(seasonBtn);

        rightPanel.add(analysisPanel, BorderLayout.SOUTH);

        // Split pane
        JSplitPane splitPane = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, mapPanel, rightPanel);
        splitPane.setResizeWeight(1.0);
        splitPane.setDividerLocation(830);

        layoutTab = new LayoutTab(mapPanel);
        mainTabs = new JTabbedPane();
        mainTabs.addTab("Map", splitPane);
        mainTabs.addTab("Layout", layoutTab);
        mainTabs.setToolTipTextAt(1, "Arrange map, legend, north arrow, scale bar, title and text on a page for printing or export");
        mainTabs.addChangeListener(e -> { if (mainTabs.getSelectedComponent() == layoutTab) layoutTab.shown(); });
        add(mainTabs, BorderLayout.CENTER);
    }

    // ================================================================ season / month / height filter

    private final JComboBox<Object> seasonBox = new JComboBox<>(), monthBox = new JComboBox<>(), heightBox = new JComboBox<>();
    private final JLabel filterInfo = new JLabel(" ");
    private final JButton filterReset = new JButton("Show all");
    private boolean filterBusy;       // true while the lists are being filled
    /** Trajectories behind the grid now on the map, for the exported settings file (null = all, or not from trajectories). */
    private String gridScope;

    private JPanel filterPanel() {
        JPanel p = new JPanel(new GridBagLayout());
        p.setBorder(BorderFactory.createTitledBorder("Filter trajectories"));
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(1, 3, 1, 3);
        c.fill = GridBagConstraints.HORIZONTAL;
        String[] names = {"Season:", "Month:", "Height:"};
        String[] tips = {"Season in which the trajectory starts (UTC)", "Month in which the trajectory starts (UTC), in every loaded year",
                "Start height of the trajectory, metres above ground"};
        JComboBox<?>[] boxes = {seasonBox, monthBox, heightBox};
        Font small = new Font("SansSerif", Font.PLAIN, 11);
        for (int i = 0; i < boxes.length; i++) {
            JLabel l = new JLabel(names[i]);
            l.setFont(small);
            boxes[i].setFont(small);
            boxes[i].setToolTipText(tips[i]);
            boxes[i].setMinimumSize(new Dimension(60, boxes[i].getPreferredSize().height));
            boxes[i].addActionListener(e -> applyFilter());
            c.gridy = i;
            c.gridx = 0; c.weightx = 0; p.add(l, c);
            c.gridx = 1; c.weightx = 1; p.add(boxes[i], c);
        }
        filterInfo.setFont(small);
        filterReset.setFont(small);
        filterReset.setMargin(new Insets(1, 6, 1, 6));
        filterReset.addActionListener(e -> {
            filterBusy = true;
            for (JComboBox<?> b : boxes) b.setSelectedIndex(0);
            filterBusy = false;
            applyFilter();
        });
        JPanel south = new JPanel(new BorderLayout(4, 0));
        south.add(filterInfo, BorderLayout.CENTER);
        south.add(filterReset, BorderLayout.EAST);
        c.gridy = boxes.length; c.gridx = 0; c.gridwidth = 2; p.add(south, c);
        fillFilter();
        return p;
    }

    /** Fills the three lists from the loaded trajectories and sets them to "All". */
    private void fillFilter() {
        filterBusy = true;
        for (JComboBox<Object> b : java.util.Arrays.asList(seasonBox, monthBox, heightBox)) { b.removeAllItems(); b.addItem("All"); }
        if (trajectoryData != null) {
            for (TrajectoryFilter.Season s : TrajectoryFilter.seasons()) seasonBox.addItem(s);
            for (int m : TrajectoryFilter.months(trajectoryData.trajectories)) monthBox.addItem(TrajectoryFilter.monthName(m));
            for (long h : TrajectoryFilter.heights(trajectoryData.trajectories)) heightBox.addItem(h + " m");
        }
        for (JComboBox<?> b : new JComboBox<?>[]{seasonBox, monthBox, heightBox}) b.setEnabled(trajectoryData != null);
        filterBusy = false;
        mapPanel.setTrajectoryFilter(new TrajectoryFilter());
        filterInfo();
    }

    private void filterInfo() {
        boolean on = mapPanel.getTrajectoryFilter().active();
        filterReset.setEnabled(on);
        filterInfo.setText(trajectoryData == null ? "No trajectories loaded"
                : on ? filteredIndex().length + " of " + trajectoryData.trajectories.size() + " trajectories"
                : "All " + trajectoryData.trajectories.size() + " trajectories");
        filterInfo.setForeground(on ? new Color(180, 60, 0) : Color.DARK_GRAY);
    }

    /** Uses the chosen season, month and height; the grid on the map is calculated again, clusters are taken off. */
    private void applyFilter() {
        if (filterBusy || trajectoryData == null) return;
        TrajectoryFilter f = new TrajectoryFilter();
        if (seasonBox.getSelectedIndex() > 0) f.season = (TrajectoryFilter.Season) seasonBox.getSelectedItem();
        if (monthBox.getSelectedIndex() > 0)
            f.month = new ArrayList<>(TrajectoryFilter.months(trajectoryData.trajectories)).get(monthBox.getSelectedIndex() - 1);
        if (heightBox.getSelectedIndex() > 0)
            f.height = new ArrayList<>(TrajectoryFilter.heights(trajectoryData.trajectories)).get(heightBox.getSelectedIndex() - 1);
        if (f.toString().equals(mapPanel.getTrajectoryFilter().toString())) return;
        mapPanel.setTrajectoryFilter(f);
        filterInfo();
        String note = "";
        if (mapPanel.getClusters() != null) {
            mapPanel.setClusters(null);
            removeLayers(MapLayer.LayerType.CLUSTER);
            note = "; clusters removed, run Cluster again";
        }
        String grid = null;
        for (MapLayer l : layers) if (l.getType() == MapLayer.LayerType.GRID_ANALYSIS) grid = l.getName();
        boolean rerun = false;
        if (grid != null && !grid.startsWith("Concentration - ")) {      // cdump maps do not depend on trajectories
            rerun = lastMethod != null && grid.startsWith(lastMethod.label + " Analysis") && !grid.contains("(p<")
                    && checkedIndex().length > 0 && (lastMethod == GridAnalysis.Method.FREQUENCY || concentrations != null);
            if (!rerun) {
                mapPanel.setGridResult(null);
                removeLayers(MapLayer.LayerType.GRID_ANALYSIS);
                note += "; analysis map removed, run it again";
            }
        }
        updateLayerList();
        if (rerun) runAnalysis(lastMethod);
        statusBar.setText((rerun ? statusBar.getText() : " Filter: " + f + " (" + filteredIndex().length + " of "
                + trajectoryData.trajectories.size() + " trajectories)") + note);
    }

    /** Indices of the loaded trajectories that pass the filter (layer ticks are not looked at). */
    int[] filteredIndex() {
        List<TdumpParser.Trajectory> ts = trajectoryData.trajectories;
        return java.util.stream.IntStream.range(0, ts.size()).filter(i -> mapPanel.getTrajectoryFilter().accepts(ts.get(i))).toArray();
    }

    /** The loaded data, or only the part that passes the filter when one is set. */
    private TdumpParser.TdumpData filteredData() {
        return trajectoryData == null || !mapPanel.getTrajectoryFilter().active() ? trajectoryData : checkedData(filteredIndex());
    }

    /** True (with a message) when trajectories are loaded but none passes the filter. */
    private boolean filterEmpty() {
        if (trajectoryData == null || trajectoryData.trajectories.isEmpty() || filteredIndex().length > 0) return false;
        JOptionPane.showMessageDialog(this, "No trajectory matches the filter (" + mapPanel.getTrajectoryFilter()
                + ").\nChange it, or press \"Show all\" in the side panel.", "Filter", JOptionPane.WARNING_MESSAGE);
        return true;
    }

    /** " [filter]" for layer names, empty when no filter is set. */
    private String filterTag() {
        return mapPanel.getTrajectoryFilter().active() ? " [" + mapPanel.getTrajectoryFilter() + "]" : "";
    }

    private JButton createAnalysisButton(String label, GridAnalysis.Method method) {
        JButton btn = new JButton(label);
        btn.setFont(new Font("SansSerif", Font.PLAIN, 11));
        btn.addActionListener(e -> runAnalysis(method));
        btn.setToolTipText(method.about());
        return btn;
    }

    private void initStatusBar() {
        statusBar = new JLabel(" Ready");
        statusBar.setBorder(BorderFactory.createLoweredBevelBorder());
        add(statusBar, BorderLayout.SOUTH);
    }

    // ================================================================
    // Layer management
    // ================================================================

    /** Default stacking rank (higher = drawn later, nearer the top of the list). */
    private static int rank(MapLayer.LayerType t) {
        switch (t) {
            case GRID_ANALYSIS: return 0;
            case EMISSION: return 1;
            case COASTLINE: return 2;
            case BOUNDARY: return 3;
            case GRID_LINES: return 4;
            case TRAJECTORY: return 5;
            case CLUSTER: return 6;
            default: return 7;
        }
    }

    /** Adds a layer at its default place: the list runs from the top layer (drawn last) to the bottom one. */
    private void addLayer(MapLayer l) {
        int r = rank(l.getType()), i = 0;
        while (i < layers.size() && rank(layers.get(i).getType()) >= r) i++;
        layers.add(i, l);
    }

    /** Inserts at a list position (where an earlier layer of the same kind was), or at the default place if pos < 0. */
    private void insertLayer(int pos, MapLayer l) {
        if (pos < 0 || pos > layers.size()) addLayer(l); else layers.add(pos, l);
    }

    /** Removes all layers of a type and returns the list position of the first one (-1 if none). */
    private int removeLayers(MapLayer.LayerType t) {
        int first = -1;
        for (int i = 0; i < layers.size(); i++) if (layers.get(i).getType() == t) { first = i; break; }
        layers.removeIf(l -> l.getType() == t);
        return first;
    }

    /** Moves a layer within the list (drag and drop or the arrow buttons). */
    private void moveLayer(int from, int to) {
        if (from < 0 || from >= layers.size() || to < 0 || to >= layers.size() || from == to) return;
        MapLayer l = layers.remove(from);
        layers.add(to, l);
        updateLayerList();
        layerList.setSelectedIndex(to);
        statusBar.setText(" Layer order: " + l.getName() + " moved " + (to < from ? "up" : "down"));
    }

    private void updateLayerList() {
        layerModel.clear();
        for (MapLayer layer : layers) {
            layerModel.addElement(layer.toString());
        }
        // the map draws from the bottom of the list to the top
        List<String> order = new ArrayList<>();
        for (int i = layers.size() - 1; i >= 0; i--) {
            MapLayer l = layers.get(i);
            switch (l.getType()) {
                case GRID_ANALYSIS: if (!order.contains("GRID")) order.add("GRID"); break;
                case EMISSION: order.add("EMISSION"); break;
                case COASTLINE: order.add("COAST"); break;
                case BOUNDARY: order.add("BORDER"); break;
                case GRID_LINES: order.add("GRIDLINES"); break;
                case TRAJECTORY: order.add(l.group == null ? "TRAJ" : "TRAJ:" + l.group); break;
                case CLUSTER: order.add("CLUSTER"); break;
                default: break;
            }
        }
        if (mapPanel != null) mapPanel.setDrawOrder(order);
    }

    private void applyLayerVisibility(MapLayer layer) {
        switch (layer.getType()) {
            case COASTLINE: mapPanel.setShowCoastlines(layer.isVisible()); break;
            case BOUNDARY: mapPanel.setShowBoundaries(layer.isVisible()); break;
            case GRID_LINES: mapPanel.setShowGridLines(layer.isVisible()); break;
            case TRAJECTORY:
                if (layer.group == null) mapPanel.setShowTrajectories(layer.isVisible());
                else {
                    mapPanel.setGroupVisible(layer.group, layer.isVisible());
                    boolean any = false;
                    for (MapLayer l : layers) if (l.getType() == MapLayer.LayerType.TRAJECTORY && l.isVisible()) any = true;
                    mapPanel.setShowTrajectories(any);
                }
                break;
            case GRID_ANALYSIS: mapPanel.setShowGrid(layer.isVisible()); break;
            case EMISSION: mapPanel.setShowEmission(layer.isVisible()); break;
            case CLUSTER: mapPanel.setShowClusters(layer.isVisible()); break;
            default: break;
        }
    }

    // ================================================================
    // File operations
    // ================================================================

    private static final String[] TRAJ_EXT = {"tdump", "tgs", "shp", "csv", "txt", "trj", "tsv", "dat"};

    /**
     * Accepts files by extension and, for HYSPLIT, files with no extension or named tdump...
     * (HYSPLIT writes tdump24010100 etc. without an extension).
     */
    private static javax.swing.filechooser.FileFilter trajFilter(String desc, boolean hysplitNames, String... ext) {
        return new javax.swing.filechooser.FileFilter() {
            public boolean accept(File f) {
                if (f.isDirectory()) return true;
                String n = f.getName().toLowerCase(Locale.ROOT);
                if (hysplitNames && (n.startsWith("tdump") || n.indexOf('.') < 0)) return true;
                int d = n.lastIndexOf('.');
                if (d < 0) return false;
                String e = n.substring(d + 1);
                for (String x : ext) if (x.equals(e)) return true;
                return false;
            }
            public String getDescription() { return desc; }
        };
    }

    /** True if f looks like a HYSPLIT tdump file (first line: one or two integers). Reads at most 80 bytes. */
    static boolean looksLikeTdump(File f) {
        byte[] buf = new byte[80];
        int n;
        try (InputStream in = new FileInputStream(f)) {
            n = in.read(buf);
        } catch (Exception e) {
            return false;
        }
        if (n <= 0) return false;
        StringBuilder line = new StringBuilder();
        for (int i = 0; i < n; i++) {
            int c = buf[i] & 0xFF;
            if (c == '\n') break;
            if (c == '\r') continue;
            if (c != ' ' && c != '\t' && (c < '0' || c > '9')) return false;   // binary or text: not a tdump header
            line.append((char) c);
        }
        String[] t = line.toString().trim().split("\\s+");
        return !t[0].isEmpty() && t.length <= 2;
    }

    /** HYSPLIT files that are never trajectories (skipped without opening them). */
    private static boolean hysplitNonTrajectory(String lowerName) {
        for (String p : new String[]{"cdump", "control", "message", "setup", "warning", "pardump", "startup", "labels",
                "ascdata", "traj.cfg", "conc.cfg", "readme", "parinit"})
            if (lowerName.startsWith(p)) return true;
        return false;
    }

    private JFileChooser trajChooser(String title, boolean multi) {
        JFileChooser fc = new JFileChooser(lastDir);
        fc.setDialogTitle(title);
        fc.setMultiSelectionEnabled(multi);
        fc.addChoosableFileFilter(trajFilter(
                "All trajectory files (tdump24010100, *.tdump, *.tgs, *.shp, *.csv, *.txt)", true, TRAJ_EXT));
        fc.addChoosableFileFilter(trajFilter("HYSPLIT tdump (tdump*, no extension, *.tdump, *.txt)", true, "tdump", "txt", "trj"));
        fc.addChoosableFileFilter(trajFilter("MeteoInfoMap / TrajStat TGS (*.tgs)", false, "tgs"));
        fc.addChoosableFileFilter(trajFilter("MeteoInfoMap / TrajStat shapefile (*.shp)", false, "shp"));
        fc.addChoosableFileFilter(trajFilter("CSV trajectory table (*.csv)", false, "csv", "tsv"));
        fc.setFileFilter(fc.getChoosableFileFilters()[1]);   // "All trajectory files"
        fc.setAcceptAllFileFilterUsed(true);
        return fc;
    }

    private File lastDir = null;
    private String trajSourceName = null;

    private void exportResult() {
        GridAnalysis.GridResult g = mapPanel.getGridResult();
        if (g == null) {
            JOptionPane.showMessageDialog(this, "Run an analysis first (e.g. PSCF or CWT).", "Export",
                    JOptionPane.WARNING_MESSAGE);
            return;
        }
        JFileChooser fc = new JFileChooser(lastDir);
        fc.setDialogTitle("Export " + g.label + " result");
        FileNameExtensionFilter tif = new FileNameExtensionFilter("GeoTIFF raster (*.tif) - ArcGIS, QGIS, R, Python", "tif", "tiff");
        FileNameExtensionFilter asc = new FileNameExtensionFilter("ESRI ASCII grid (*.asc)", "asc");
        FileNameExtensionFilter shp = new FileNameExtensionFilter("Shapefile of grid cells (*.shp)", "shp");
        FileNameExtensionFilter csv = new FileNameExtensionFilter("CSV table of cells (*.csv) - Excel, R, Python", "csv");
        for (FileNameExtensionFilter f : new FileNameExtensionFilter[]{tif, asc, shp, csv}) fc.addChoosableFileFilter(f);
        fc.setAcceptAllFileFilterUsed(false);
        fc.setFileFilter(tif);
        String base = g.method.label.toLowerCase(Locale.ROOT) + (g.pValue != null ? "_significance" : "");
        fc.setSelectedFile(new File(base));
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        File f = fc.getSelectedFile();
        String name = f.getName().toLowerCase(Locale.ROOT);
        javax.swing.filechooser.FileFilter ff = fc.getFileFilter();
        String ext = name.endsWith(".tif") || name.endsWith(".tiff") ? "tif" : name.endsWith(".asc") ? "asc"
                : name.endsWith(".shp") ? "shp" : name.endsWith(".csv") ? "csv"
                : ff == asc ? "asc" : ff == shp ? "shp" : ff == csv ? "csv" : "tif";
        if (!name.endsWith("." + ext) && !(ext.equals("tif") && name.endsWith(".tiff"))) f = new File(f.getPath() + "." + ext);
        if (!Dialogs.replace(this, Dialogs.files(f, ext.equals("shp") ? new String[]{"_settings.txt", ".shx", ".dbf", ".prj"} : new String[]{"_settings.txt"}))) return;
        try {
            switch (ext) {
                case "asc": GridExport.asciiGrid(g, f); break;
                case "shp": GridExport.shapefile(g, f); break;
                case "csv": GridExport.csv(g, f); break;
                default: GridExport.geoTiff(g, f);
            }
            GridExport.settings(f, g, gridSettings, trajectoryData, concentrations, trajSourceName, gridScope);
            statusBar.setText(" Exported " + f.getName() + " (+ settings file)");
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Export failed: " + ex.getMessage(), "Export", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void openTrajectoryFile() {
        JFileChooser fc = trajChooser("Open Trajectory File (HYSPLIT tdump or MeteoInfoMap TGS / shapefile)", false);
        if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            loadAskAdd(Collections.singletonList(fc.getSelectedFile()));
        }
    }

    /** Load every trajectory file in a folder (optionally its subfolders), e.g. a folder of HYSPLIT tdump files. */
    private void openTrajectoryFolder() {
        JFileChooser fc = new JFileChooser(lastDir);
        fc.setDialogTitle("Open Trajectory Folder(s) - Ctrl+click to pick several folders");
        fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        fc.setMultiSelectionEnabled(true);
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        File[] picked = fc.getSelectedFiles();
        if (picked == null || picked.length == 0) picked = new File[]{fc.getSelectedFile()};
        List<File> dirs = new ArrayList<>();
        for (File d : picked) {
            if (d == null) continue;
            if (!d.isDirectory()) d = d.getParentFile();
            if (d != null && !dirs.contains(d)) dirs.add(d);
        }
        if (dirs.isEmpty()) return;
        // find every folder (selected ones and all their subfolders) that holds trajectory files - in the background
        statusBar.setText(" Searching folders for trajectory files...");
        java.util.concurrent.atomic.AtomicInteger nDirs = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicBoolean cancel = new java.util.concurrent.atomic.AtomicBoolean();
        JDialog prog = new JDialog(this, "Open Trajectory Folder", Dialog.ModalityType.MODELESS);
        JLabel pl = new JLabel("Searching for trajectory files...");
        JProgressBar bar = new JProgressBar();
        bar.setIndeterminate(true);
        JButton stop = new JButton("Cancel");
        stop.addActionListener(e -> cancel.set(true));
        JPanel pp = new JPanel(new BorderLayout(6, 6));
        pp.setBorder(BorderFactory.createEmptyBorder(12, 14, 10, 14));
        pp.add(pl, BorderLayout.NORTH); pp.add(bar, BorderLayout.CENTER);
        JPanel sb = new JPanel(); sb.add(stop); pp.add(sb, BorderLayout.SOUTH);
        prog.setContentPane(pp);
        prog.setSize(420, 140);
        prog.setLocationRelativeTo(this);
        javax.swing.Timer tick = new javax.swing.Timer(250, e -> pl.setText("Searching for trajectory files...  "
                + nDirs.get() + " folders checked"));
        Map<File, List<File>> byDir = new LinkedHashMap<>();
        new SwingWorker<Void, Void>() {
            protected Void doInBackground() {
                for (File d : dirs) scanTrajFolders(d, byDir, 0, nDirs, cancel);
                return null;
            }
            protected void done() {
                tick.stop();
                prog.dispose();
                if (cancel.get()) { statusBar.setText(" Folder search cancelled"); return; }
                try { afterFolderScan(dirs, byDir); }
                catch (Throwable ex) {
                    JOptionPane.showMessageDialog(TrajectoryMapFrame.this, "Error: " + ex, "Open Trajectory Folder", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
        tick.start();
        prog.setVisible(true);
    }

    private void afterFolderScan(List<File> dirs, Map<File, List<File>> byDir) {
        List<File> found = new ArrayList<>();
        if (byDir.isEmpty()) {
            JOptionPane.showMessageDialog(this, "No trajectory files found in the selected folder(s) or their subfolders.\n"
                    + "Looked for HYSPLIT tdump files (with or without extension), *.tgs and *.csv.",
                    "Open Trajectory Folder", JOptionPane.WARNING_MESSAGE);
            statusBar.setText(" Ready");
            return;
        }
        boolean onlyPicked = byDir.size() == dirs.size() && dirs.containsAll(byDir.keySet());
        if (onlyPicked) {
            for (List<File> l : byDir.values()) found.addAll(l);
        } else {
            List<File> chosen = chooseTrajFolders(dirs, byDir);
            if (chosen == null) { statusBar.setText(" Ready"); return; }
            for (File d : chosen) found.addAll(byDir.get(d));
        }
        found.sort(Comparator.comparing(File::getPath));
        if (found.isEmpty()) { statusBar.setText(" Ready"); return; }
        lastDir = dirs.get(0).getParentFile() != null ? dirs.get(0).getParentFile() : dirs.get(0);
        loadAskAdd(found);
    }

    /** Folders under dir (any depth, up to 8 levels) that directly contain trajectory files. */
    static void scanTrajFolders(File dir, Map<File, List<File>> out, int depth) {
        scanTrajFolders(dir, out, depth, new java.util.concurrent.atomic.AtomicInteger(), new java.util.concurrent.atomic.AtomicBoolean());
    }

    static void scanTrajFolders(File dir, Map<File, List<File>> out, int depth,
                                java.util.concurrent.atomic.AtomicInteger nDirs, java.util.concurrent.atomic.AtomicBoolean cancel) {
        // one pass with file attributes from the directory listing (fast on Windows, no extra call per file)
        Map<File, List<File>> found = new TreeMap<>(Comparator.comparing(File::getPath));
        try {
            java.nio.file.Files.walkFileTree(dir.toPath(), EnumSet.noneOf(java.nio.file.FileVisitOption.class), 9 - depth,
                    new java.nio.file.SimpleFileVisitor<java.nio.file.Path>() {
                public java.nio.file.FileVisitResult preVisitDirectory(java.nio.file.Path d, java.nio.file.attribute.BasicFileAttributes a) {
                    nDirs.incrementAndGet();
                    return cancel.get() ? java.nio.file.FileVisitResult.TERMINATE : java.nio.file.FileVisitResult.CONTINUE;
                }
                public java.nio.file.FileVisitResult visitFile(java.nio.file.Path fp, java.nio.file.attribute.BasicFileAttributes a) {
                    if (cancel.get()) return java.nio.file.FileVisitResult.TERMINATE;
                    if (!a.isRegularFile()) return java.nio.file.FileVisitResult.CONTINUE;
                    File f = fp.toFile();
                    if (isTrajFile(f)) found.computeIfAbsent(f.getParentFile(), k -> new ArrayList<>()).add(f);
                    return java.nio.file.FileVisitResult.CONTINUE;
                }
                public java.nio.file.FileVisitResult visitFileFailed(java.nio.file.Path fp, IOException e) {
                    return java.nio.file.FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException ignored) { }
        for (Map.Entry<File, List<File>> e : found.entrySet()) {
            e.getValue().sort(Comparator.comparing(File::getName));
            out.put(e.getKey(), e.getValue());
        }
    }

    /** Trajectory file test by name first; opens the file (80 bytes) only when the name leaves it open. */
    static boolean isTrajFile(File f) {
        String n = f.getName().toLowerCase(Locale.ROOT);
        if (n.endsWith(".tgs") || n.endsWith(".csv")) return true;
        if (hysplitNonTrajectory(n)) return false;
        if (n.startsWith("tdump") && !n.endsWith(".ps") && !n.endsWith(".pdf") && !n.endsWith(".png")) return true;
        int dot = n.lastIndexOf('.');
        String ext = dot < 0 ? "" : n.substring(dot + 1);
        boolean candidate = ext.isEmpty() || ext.equals("tdump") || ext.equals("txt") || ext.equals("trj")
                || ext.equals("dat") || ext.matches("\\d+");
        return candidate && looksLikeTdump(f);
    }

    /** Dialog listing the trajectory folders found, with checkboxes and "only folders named ..." selection. */
    private List<File> chooseTrajFolders(List<File> roots, Map<File, List<File>> byDir) {
        return chooseFolders(roots, byDir, f -> {
            try { return TdumpParser.parse(f).direction; } catch (Exception e) { return "?"; }
        }, "Backward", "Choose Trajectory Folders", "Trajectory folders");
    }

    /** Folder list with checkboxes; dirOf gives BACKWARD/FORWARD of a folder's first file; preferName is ticked first. */
    private List<File> chooseFolders(List<File> roots, Map<File, List<File>> byDir,
                                     java.util.function.Function<File, String> dirOf, String preferName,
                                     String dialogTitle, String what) {
        List<File> folders = new ArrayList<>(byDir.keySet());
        int n = folders.size();
        String[] dirn = new String[n];
        boolean[] sel = new boolean[n];
        Map<String, Integer> names = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (int i = 0; i < n; i++) {
            dirn[i] = dirOf.apply(byDir.get(folders.get(i)).get(0));
            names.merge(folders.get(i).getName(), 1, Integer::sum);
        }
        // default: backward runs (source-region analysis); all if there are none
        boolean anyBack = false;
        for (String d : dirn) if (d != null && d.toUpperCase(Locale.ROOT).startsWith("B")) anyBack = true;
        // folders named "Backward" (the usual HYSPLIT layout) if there are any; else every backward-run folder
        boolean anyNamedBack = false;
        for (File f : folders) if (f.getName().equalsIgnoreCase(preferName)) anyNamedBack = true;
        for (int i = 0; i < n; i++)
            sel[i] = anyNamedBack ? folders.get(i).getName().equalsIgnoreCase(preferName)
                    : !anyBack || (dirn[i] != null && dirn[i].toUpperCase(Locale.ROOT).startsWith("B"));

        File base = roots.size() == 1 ? roots.get(0) : roots.get(0).getParentFile();
        String[] label = new String[n];
        for (int i = 0; i < n; i++) {
            String rel = folders.get(i).getAbsolutePath();
            if (base != null && rel.startsWith(base.getAbsolutePath())) rel = rel.substring(base.getAbsolutePath().length());
            rel = rel.replace('\\', '/');
            if (rel.startsWith("/")) rel = rel.substring(1);
            if (rel.isEmpty()) rel = folders.get(i).getName();
            label[i] = rel;
        }
        javax.swing.table.AbstractTableModel model = new javax.swing.table.AbstractTableModel() {
            final String[] cols = {"Load", "Folder", "Files", "Direction"};
            public int getRowCount() { return n; }
            public int getColumnCount() { return 4; }
            public String getColumnName(int c) { return cols[c]; }
            public Class<?> getColumnClass(int c) { return c == 0 ? Boolean.class : c == 2 ? Integer.class : String.class; }
            public boolean isCellEditable(int r, int c) { return c == 0; }
            public Object getValueAt(int r, int c) {
                switch (c) {
                    case 0: return sel[r];
                    case 1: return label[r];
                    case 2: return byDir.get(folders.get(r)).size();
                    default: return dirn[r] == null ? "" : dirn[r].charAt(0) + dirn[r].substring(1).toLowerCase(Locale.ROOT);
                }
            }
            public void setValueAt(Object v, int r, int c) { if (c == 0) { sel[r] = (Boolean) v; fireTableCellUpdated(r, c); } }
        };
        JTable table = new JTable(model);
        table.setAutoCreateRowSorter(true);
        table.getColumnModel().getColumn(0).setMaxWidth(45);
        table.getColumnModel().getColumn(2).setMaxWidth(60);
        table.getColumnModel().getColumn(3).setMaxWidth(90);
        table.getColumnModel().getColumn(1).setPreferredWidth(380);
        JScrollPane sp = new JScrollPane(table);
        sp.setPreferredSize(new Dimension(620, Math.min(420, 60 + 20 * n)));

        JLabel count = new JLabel();
        Runnable upd = () -> {
            int nf = 0, nd = 0;
            for (int i = 0; i < n; i++) if (sel[i]) { nd++; nf += byDir.get(folders.get(i)).size(); }
            count.setText(nd + " of " + n + " folders selected, " + nf + " files");
        };
        model.addTableModelListener(e -> upd.run());
        upd.run();

        JComboBox<String> nameBox = new JComboBox<>(names.keySet().toArray(new String[0]));
        for (String k : names.keySet()) if (k.equalsIgnoreCase(preferName)) nameBox.setSelectedItem(k);
        JButton only = new JButton("Select only these");
        only.addActionListener(e -> {
            String want = (String) nameBox.getSelectedItem();
            for (int i = 0; i < n; i++) sel[i] = folders.get(i).getName().equalsIgnoreCase(want);
            model.fireTableDataChanged();
        });
        JButton all = new JButton("All"), none = new JButton("None");
        all.addActionListener(e -> { Arrays.fill(sel, true); model.fireTableDataChanged(); });
        none.addActionListener(e -> { Arrays.fill(sel, false); model.fireTableDataChanged(); });

        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        top.add(new JLabel("Folders named:"));
        top.add(nameBox);
        top.add(only);
        top.add(new JLabel("   "));
        for (String way : new String[]{"BACKWARD", "FORWARD"}) {
            JButton b = new JButton("Only " + way.toLowerCase(Locale.ROOT));
            b.setEnabled(Arrays.asList(dirn).contains(way));
            b.addActionListener(e -> {
                for (int i = 0; i < n; i++) sel[i] = way.equals(dirn[i]);
                model.fireTableDataChanged();
            });
            top.add(b);
        }
        top.add(all);
        top.add(none);
        JPanel p = new JPanel(new BorderLayout(4, 6));
        p.add(new JLabel("<html>" + what + " found under <b>" + (base != null ? base.getName() : "") + "</b>. "
                + "Tick the ones to load (click a column title to sort).<br>One analysis needs one direction: backward runs show where the air comes from, "
                + "forward runs where it goes. Backward runs are ticked first.</html>"), BorderLayout.NORTH);
        JPanel mid = new JPanel(new BorderLayout(4, 4));
        mid.add(top, BorderLayout.NORTH);
        mid.add(sp, BorderLayout.CENTER);
        mid.add(count, BorderLayout.SOUTH);
        p.add(mid, BorderLayout.CENTER);
        if (JOptionPane.showConfirmDialog(this, p, dialogTitle, JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return null;
        List<File> out = new ArrayList<>();
        for (int i = 0; i < n; i++) if (sel[i]) out.add(folders.get(i));
        return out;
    }

    // ================================================================== HYSPLIT concentration (cdump)

    private List<CdumpReader.Cdump> cdumps;
    private CdumpLoader.Options cdumpOptions;

    private void openCdumpFiles() {
        JFileChooser fc = new JFileChooser(lastDir);
        fc.setDialogTitle("Open HYSPLIT Concentration file(s) - cdump (Ctrl+A or Ctrl+click for several)");
        fc.setMultiSelectionEnabled(true);
        javax.swing.filechooser.FileFilter ff = new javax.swing.filechooser.FileFilter() {
            public boolean accept(File f) {
                if (f.isDirectory()) return true;
                String n = f.getName().toLowerCase(Locale.ROOT);
                return n.startsWith("cdump") || n.indexOf('.') < 0 || n.endsWith(".bin") || n.endsWith(".cdump");
            }
            public String getDescription() { return "HYSPLIT concentration (cdump*, no extension, *.bin)"; }
        };
        fc.addChoosableFileFilter(ff);
        fc.setFileFilter(ff);
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        List<File> files = new ArrayList<>();
        for (File f : fc.getSelectedFiles()) if (f.isFile() && CdumpLoader.isCdumpFile(f)) files.add(f);
        if (files.isEmpty()) {
            JOptionPane.showMessageDialog(this, "None of the selected files is a HYSPLIT cdump file.", "cdump", JOptionPane.WARNING_MESSAGE);
            return;
        }
        lastDir = files.get(0).getParentFile();
        loadCdumps(files);
    }

    private void openCdumpFolders() {
        JFileChooser fc = new JFileChooser(lastDir);
        fc.setDialogTitle("Open cdump Folder(s) - pick a top folder (it may hold many runs) or Ctrl+click several");
        fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        fc.setMultiSelectionEnabled(true);
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        File[] picked = fc.getSelectedFiles();
        if (picked == null || picked.length == 0) picked = new File[]{fc.getSelectedFile()};
        List<File> dirs = new ArrayList<>();
        for (File d : picked) if (d != null) dirs.add(d.isDirectory() ? d : d.getParentFile());
        if (dirs.isEmpty()) return;
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        statusBar.setText(" Searching folders for cdump files...");
        Map<File, List<File>> byDir = new TreeMap<>(Comparator.comparing(File::getPath));
        new SwingWorker<Void, Void>() {
            protected Void doInBackground() {
                for (File d : dirs) {
                    try {
                        java.nio.file.Files.walkFileTree(d.toPath(), EnumSet.noneOf(java.nio.file.FileVisitOption.class), 9,
                                new java.nio.file.SimpleFileVisitor<java.nio.file.Path>() {
                            public java.nio.file.FileVisitResult visitFile(java.nio.file.Path fp, java.nio.file.attribute.BasicFileAttributes a) {
                                File f = fp.toFile();
                                if (a.isRegularFile() && CdumpLoader.isCdumpFile(f))
                                    byDir.computeIfAbsent(f.getParentFile(), k -> new ArrayList<>()).add(f);
                                return java.nio.file.FileVisitResult.CONTINUE;
                            }
                            public java.nio.file.FileVisitResult visitFileFailed(java.nio.file.Path fp, IOException e) {
                                return java.nio.file.FileVisitResult.CONTINUE;
                            }
                        });
                    } catch (IOException ignored) { }
                }
                return null;
            }
            protected void done() {
                setCursor(Cursor.getDefaultCursor());
                if (byDir.isEmpty()) {
                    statusBar.setText(" Ready");
                    JOptionPane.showMessageDialog(TrajectoryMapFrame.this, "No HYSPLIT cdump files found in the selected folder(s).",
                            "cdump", JOptionPane.WARNING_MESSAGE);
                    return;
                }
                List<File> chosen = new ArrayList<>(byDir.keySet());
                if (byDir.size() > 1) {
                    chosen = chooseFolders(dirs, byDir, f -> {
                        try {
                            CdumpReader.Cdump c = CdumpReader.read(f);
                            return c.periods.isEmpty() ? "empty" : c.backward() ? "BACKWARD" : "FORWARD";
                        } catch (Exception e) { return "?"; }
                    }, "Concentration_Backward", "Choose cdump Folders", "Folders with HYSPLIT concentration (cdump) files");
                    if (chosen == null) { statusBar.setText(" Ready"); return; }
                }
                List<File> files = new ArrayList<>();
                for (File d : chosen) files.addAll(byDir.get(d));
                lastDir = dirs.get(0);
                if (!files.isEmpty()) loadCdumps(files);
            }
        }.execute();
    }

    private void loadCdumps(List<File> files) {
        List<String> errors = new ArrayList<>();
        List<CdumpReader.Cdump> list;
        try { list = Dialogs.busy(this, "Reading " + files.size() + " concentration file(s)...", () -> CdumpLoader.readAll(files, errors)); }
        catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Could not read the files:\n" + ex.getMessage(), "cdump", JOptionPane.ERROR_MESSAGE);
            return;
        }
        if (list.isEmpty()) {
            JOptionPane.showMessageDialog(this, "No usable cdump files.\n" + String.join("\n", errors.subList(0, Math.min(8, errors.size()))),
                    "cdump", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (!errors.isEmpty())
            JOptionPane.showMessageDialog(this, errors.size() + " file(s) left out:\n" + String.join("\n", errors.subList(0, Math.min(8, errors.size())))
                    + (errors.size() > 8 ? "\n..." : ""), "cdump", JOptionPane.INFORMATION_MESSAGE);
        cdumps = list;
        showCdump(null);
    }

    /** Settings dialog, then the combined grid as the map's grid layer. */
    private void showCdump(CdumpLoader.Options prev) {
        CdumpLoader.Options o = CdumpLoader.dialog(this, cdumps, prev);
        if (o == null) return;
        StringBuilder info = new StringBuilder();
        GridAnalysis.GridResult res;
        try {
            res = CdumpLoader.combine(cdumps, o, info);
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Error: " + ex.getMessage(), "cdump", JOptionPane.ERROR_MESSAGE);
            return;
        }
        if (res == null) {
            JOptionPane.showMessageDialog(this, "No file matches the chosen season / period.", "cdump", JOptionPane.WARNING_MESSAGE);
            return;
        }
        cdumpOptions = o;
        gridScope = null;
        mapPanel.setGridResult(res);
        int posGRID_ANALYSIS = removeLayers(MapLayer.LayerType.GRID_ANALYSIS);
        insertLayer(posGRID_ANALYSIS, new MapLayer("Concentration - " + res.label + (cdumps.get(0).backward() ? " (backward)" : " (forward)")
                + ", " + (o.season < 0 ? "all files" : SeasonalReport.seasonNames(0)[o.season]), MapLayer.LayerType.GRID_ANALYSIS, true, 2));
        mapPanel.setShowGrid(true);
        updateLayerList();
        // with no trajectories loaded: put the receptor / source on the map and zoom to the plume
        CdumpReader.Cdump c0 = cdumps.get(0);
        if (trajectoryData == null && !c0.sources.isEmpty())
            mapPanel.setStation(c0.sources.get(0)[0], c0.sources.get(0)[1], "Receptor");
        if (trajectoryData == null) {
            double a = 1e9, b = -1e9, c = 1e9, d = -1e9;
            GridAnalysis.GridConfig g = res.config;
            for (int r = 0; r < g.nRows; r++)
                for (int q = 0; q < g.nCols; q++)
                    if (res.values[r][q] > 0) {
                        double lon = g.minLon + (q + 0.5) * g.cellSize, lat = g.maxLat - (r + 0.5) * g.cellSize;
                        a = Math.min(a, lon); b = Math.max(b, lon); c = Math.min(c, lat); d = Math.max(d, lat);
                    }
            if (a < b) {
                double pad = Math.max(b - a, d - c) * 0.1 + 1;
                mapPanel.setViewExtent(a - pad, b + pad, c - pad, d + pad);
            }
        }
        statusBar.setText(String.format(Locale.ROOT, " %s. Range %.3g - %.3g%s", info, res.minValue, res.maxValue,
                res.logScale ? " (log colour scale)" : ""));
    }

    private CdumpAnimationFrame cdumpAnim;

    /** Animation window; when it closes the map shows the combined field again. */
    private void animateCdump() {
        if (cdumps == null || cdumps.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Open cdump files first (File > Open HYSPLIT Concentration (cdump) file(s) or Open cdump Folder(s)).",
                    "cdump", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        if (cdumpAnim != null && cdumpAnim.isDisplayable()) { cdumpAnim.toFront(); return; }
        CdumpLoader.Options o = cdumpOptions;
        if (o == null) {
            showCdump(null);
            if ((o = cdumpOptions) == null) return;
        }
        final GridAnalysis.GridResult before = mapPanel.getGridResult();
        cdumpAnim = new CdumpAnimationFrame(this, mapPanel, layoutTab, cdumps, o, () -> {
            if (mapPanel.getGridResult() != before) mapPanel.setGridResult(before);
            cdumpAnim = null;
        });
        cdumpAnim.setVisible(true);
    }

    /** If trajectories are already loaded, ask whether to add the new files to them or replace them. */
    private void loadAskAdd(List<File> files) {
        if (trajectoryData == null || loadedFiles.isEmpty()) { loadTrajectories(files, false); return; }
        Object[] opts = {"Add to loaded", "Replace", "Cancel"};
        int r = JOptionPane.showOptionDialog(this,
                trajectoryData.trajectories.size() + " trajectories from " + loadedFiles.size() + " file(s) are already loaded.\n"
                + "Add the " + files.size() + " new file(s) to them, or replace them?",
                "Load Trajectories", JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, opts, opts[0]);
        if (r == 0) loadTrajectories(files, true);
        else if (r == 1) loadTrajectories(files, false);
    }

    static void collectTrajFiles(File dir, boolean sub, List<File> out) {
        File[] fs = dir.listFiles();
        if (fs == null) return;
        for (File f : fs) {
            if (f.isDirectory()) { if (sub) collectTrajFiles(f, true, out); continue; }
            if (isTrajFile(f)) out.add(f);
        }
    }

    private void seasonalReport() {
        if (trajectoryData == null || trajectoryData.trajectories.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Load trajectories first (File > Open Trajectory Folder).",
                    "Seasonal Report", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (filterEmpty()) return;
        // one report for the backward and one for the forward trajectories: they answer different questions
        for (boolean forward : new boolean[]{true, false}) {
            int[] idx = Arrays.stream(filteredIndex()).filter(i -> SeasonalReport.isForward(trajectoryData, trajectoryData.trajectories.get(i)) == forward).toArray();
            if (idx.length > 0) new SeasonalReportFrame(this, checkedData(idx), checkedConc(idx), concName()).setVisible(true);
        }
    }

    private String concName() {
        return lastConc != null ? lastConc.valueColumns.get(lastConc.column) : "Concentration";
    }

    private void openMultipleTrajectories() {
        JFileChooser fc = trajChooser("Open Multiple Trajectory Files (Ctrl+A selects all)", true);
        if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            // skip HYSPLIT's CONTROL, MESSAGE, SETUP.CFG ... if they were selected with the tdump files
            List<File> ok = new ArrayList<>();
            for (File f : fc.getSelectedFiles()) {
                if (f.isDirectory()) { collectTrajFiles(f, false, ok); continue; }
                String n = f.getName().toLowerCase(Locale.ROOT);
                boolean known = n.endsWith(".tgs") || n.endsWith(".csv") || n.endsWith(".tsv") || n.endsWith(".shp");
                if (known || looksLikeTdump(f)) ok.add(f);
            }
            ok.sort(Comparator.comparing(File::getPath));
            if (ok.isEmpty()) {
                JOptionPane.showMessageDialog(this, "None of the selected files is a trajectory file.", "Open", JOptionPane.WARNING_MESSAGE);
                return;
            }
            loadAskAdd(ok);
        }
    }

    /** Files behind the loaded trajectories (for adding more). */
    private final List<File> loadedFiles = new ArrayList<>();
    /** Last imported concentration file with its column, re-matched after trajectories are added. */
    private ConcentrationData lastConc;
    private final JCheckBoxMenuItem linesItem = new JCheckBoxMenuItem("Show Trajectory Lines", true);

    /** Folder label of a trajectory file, e.g. "2024-01_Jan / Backward". */
    static String groupLabel(File f) {
        File p = f.getAbsoluteFile().getParentFile();
        if (p == null) return f.getName();
        File gp = p.getParentFile();
        return gp != null && !gp.getName().isEmpty() ? gp.getName() + " / " + p.getName() : p.getName();
    }

    private void loadTrajectories(List<File> files) { loadTrajectories(files, false); }

    /** Shared loader for every trajectory format (tdump, TGS, CSV, shapefile; one or many files). add = keep loaded ones. */
    private void loadTrajectories(List<File> files, boolean add) {
        if (files.isEmpty()) return;
        lastDir = files.get(0).getParentFile();
        try {
            final List<File> all = new ArrayList<>();
            Set<String> seen = new HashSet<>();
            int dup = 0;
            for (File f : add ? loadedFiles : Collections.<File>emptyList()) if (seen.add(f.getCanonicalPath())) all.add(f);
            for (File f : files) { if (seen.add(f.getCanonicalPath())) all.add(f); else dup++; }
            statusBar.setText(" Loading " + all.size() + " trajectory file(s)...");
            Map<File, String> bad = new LinkedHashMap<>();       // files that cannot be read are left out
            TdumpParser.TdumpData data = Dialogs.busy(this, "Reading " + all.size() + " trajectory file(s)...",
                    () -> all.size() == 1 ? TdumpParser.parse(all.get(0)) : TdumpParser.parseMultiple(all, bad));
            all.removeAll(bad.keySet());
            for (TdumpParser.Trajectory t : data.trajectories) {
                if (t.source == null) t.source = all.get(0);
                t.group = groupLabel(t.source);
            }
            // backward and forward runs should not be mixed in one analysis
            if (all.size() > 1) {
                if (data.directions.size() > 1 && JOptionPane.showConfirmDialog(this,
                        "The files mix BACKWARD and FORWARD trajectories.\nCFA, CWT, PSCF and clustering assume one direction.\n"
                        + "Load them together anyway?", "Mixed directions", JOptionPane.YES_NO_OPTION,
                        JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION) return;
            }
            loadedFiles.clear();
            loadedFiles.addAll(all);
            trajectoryData = data;
            concentrations = null;
            mapPanel.clearHiddenGroups();
            fillFilter();
            String old = dropAnalysis(false);
            mapPanel.setTrajectoryData(trajectoryData);

            // one Layers entry per folder (show/hide on the map)
            int posTRAJECTORY = removeLayers(MapLayer.LayerType.TRAJECTORY);
            Map<String, Integer> perGroup = new LinkedHashMap<>();
            Map<String, Integer> filesPerGroup = new LinkedHashMap<>();
            for (TdumpParser.Trajectory t : data.trajectories) perGroup.merge(t.group, 1, Integer::sum);
            for (File f : all) filesPerGroup.merge(groupLabel(f), 1, Integer::sum);
            String name = all.size() == 1 ? all.get(0).getName() : all.size() + " files";
            trajSourceName = perGroup.size() > 1 ? perGroup.size() + " folders, " + all.size() + " files" : name;
            if (perGroup.size() <= 1) {
                insertLayer(posTRAJECTORY, new MapLayer("Trajectories - " + name, MapLayer.LayerType.TRAJECTORY, true, 3));
            } else {
                int pg = posTRAJECTORY;
                for (Map.Entry<String, Integer> e : perGroup.entrySet()) {
                    MapLayer ml = new MapLayer("Trajectories - " + e.getKey() + " (" + filesPerGroup.getOrDefault(e.getKey(), 0)
                            + " files, " + e.getValue() + " traj.)", MapLayer.LayerType.TRAJECTORY, true, 3);
                    ml.group = e.getKey();
                    insertLayer(pg, ml);
                    if (pg >= 0) pg++;
                }
            }
            mapPanel.setShowTrajectories(true);
            linesItem.setSelected(true);
            updateLayerList();

            String msg = " Loaded " + data.trajectories.size() + " trajectories (" + data.direction.toLowerCase(Locale.ROOT)
                    + ") from " + trajSourceName + (dup > 0 ? "; " + dup + " file(s) already loaded were skipped" : "")
                    + (data.copies > 0 ? "; " + data.copies + " duplicate(s) left out, another file holds the same trajectory" : "") + old;
            if (!bad.isEmpty()) {
                List<String> l = new ArrayList<>();
                for (Map.Entry<File, String> e : bad.entrySet()) l.add(e.getKey().getName() + ": " + e.getValue());
                msg += "; " + bad.size() + " unreadable file(s) skipped";
                JOptionPane.showMessageDialog(this, bad.size() + " file(s) could not be read and were left out:\n" + Dialogs.list(l), "Load Trajectories", JOptionPane.WARNING_MESSAGE);
            }
            // concentrations imported before: match them again to the new set (by date)
            if (add && lastConc != null && lastConc.hasDates) {
                ConcentrationData.Match m = lastConc.pair(data.trajectories);
                if (m.matched > 0) {
                    concentrations = m.values;
                    msg += "; concentration re-matched: " + m.matched + " of " + data.trajectories.size();
                }
            }
            // Shapefiles from TrajStat can carry the concentration with each trajectory (e.g. PM10)
            if (!data.attributeNames.isEmpty()) {
                String[] opts = new String[data.attributeNames.size() + 1];
                for (int i = 0; i < data.attributeNames.size(); i++) opts[i] = data.attributeNames.get(i);
                opts[opts.length - 1] = "None (import a concentration file later)";
                Object pick = JOptionPane.showInputDialog(this,
                        "This file contains data fields for each trajectory.\n"
                        + "Use one as the concentration for CFA / CWT / PSCF / RTWC / SQRT-CWT?",
                        "Concentration Field", JOptionPane.QUESTION_MESSAGE, null, opts, opts[0]);
                if (pick != null && data.attributeNames.contains(pick.toString())) {
                    String f = pick.toString();
                    concentrations = new double[data.trajectories.size()];
                    int n = 0;
                    for (int i = 0; i < concentrations.length; i++) {
                        Double v = data.trajectories.get(i).attributes.get(f);
                        concentrations[i] = v == null || v <= -999 ? Double.NaN : v;
                        if (!Double.isNaN(concentrations[i])) n++;
                    }
                    msg += "; concentration = " + f + " (" + n + " values)";
                }
            }
            statusBar.setText(msg);
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Could not read trajectory file:\n" + ex.getMessage(),
                    "Error", JOptionPane.ERROR_MESSAGE);
            statusBar.setText(" Error loading file");
        }
    }

    /** Takes the analysis map off after the data behind it changed (with newConc only maps made from concentrations); returns a note for the status bar. */
    private String dropAnalysis(boolean newConc) {
        String note = "";
        if (!newConc && mapPanel.getClusters() != null) {
            mapPanel.setClusters(null);
            removeLayers(MapLayer.LayerType.CLUSTER);
            note = "; clusters removed, run Cluster again";
        }
        GridAnalysis.GridResult g = mapPanel.getGridResult();
        if (g != null && g.method != GridAnalysis.Method.CONCENTRATION && !(newConc && g.method == GridAnalysis.Method.FREQUENCY)) {
            mapPanel.setGridResult(null);
            removeLayers(MapLayer.LayerType.GRID_ANALYSIS);
            note += "; the analysis map of the earlier data was removed, run it again";
        }
        return note;
    }

    /** Asks for the column and for what the file does not tell: its time zone, the order of day and month, the meaning of values below zero. Null = cancelled. */
    private ConcentrationData askConcentration(ConcentrationData cd, File f) throws IOException {
        JPanel p = new JPanel(new GridLayout(0, 1, 2, 3));
        String[] names = cd.valueColumns.toArray(new String[0]);
        JComboBox<String> col = new JComboBox<>(names);
        col.setSelectedIndex(names.length - 1);
        if (names.length > 1) { p.add(new JLabel("Which column holds the concentration?")); p.add(col); }
        double zone = cd.hourly ? 0 : ConcentrationData.utcOffset(GridSettings.receptor(trajectoryData)[1]);
        JSpinner utc = new JSpinner(new SpinnerNumberModel(zone, -12.0, 14.0, 0.25));
        if (cd.hasDates) {
            JPanel r = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
            r.add(new JLabel((cd.hourly ? "The hours" : "The days") + " in this file are local time: UTC +"));
            r.add(utc);
            r.add(new JLabel("h"));
            p.add(r);
            p.add(new JLabel(cd.hourly ? "0 = the file is in UTC, as the trajectories are." : "Suggested from the longitude of the receptor; 0 = the days of the file are UTC days."));
        }
        JComboBox<String> order = new JComboBox<>();
        if (cd.unclearDate != null) {
            order.addItem(ConcentrationData.isoDate(cd.unclearDate, false) + "  (day/month/year)");
            order.addItem(ConcentrationData.isoDate(cd.unclearDate, true) + "  (month/day/year)");
            p.add(new JLabel("The date " + cd.unclearDate + " in this file means:"));
            p.add(order);
        }
        JCheckBox neg = new JCheckBox("", true);
        Runnable show = () -> {
            double[] n = cd.negatives(col.getSelectedIndex());
            neg.setText(String.format(Locale.ROOT, "Values below zero are missing values (%.0f in this column, the first is %s)", n[0], Quantity.number(n[1])));
            neg.setEnabled(n[0] > 0);
        };
        col.addActionListener(e -> show.run());
        show.run();
        boolean any = false;
        for (int i = 0; i < names.length; i++) any |= cd.negatives(i)[0] > 0;
        if (any) p.add(neg);
        if (cd.skipped > 0) p.add(new JLabel(cd.skipped + " row(s) without a date are left out (the first starts with \"" + TdumpParser.plain(cd.firstSkipped) + "\")."));
        if (p.getComponentCount() > 0 && JOptionPane.showConfirmDialog(this, p, "Concentration Data", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return null;
        ConcentrationData r = order.getSelectedIndex() == 1 ? ConcentrationData.read(f, true) : cd;
        r.column = col.getSelectedIndex();
        r.utcOffset = cd.hasDates ? ((Number) utc.getValue()).doubleValue() : 0;
        r.noNegatives = any && neg.isSelected();
        return r;
    }

    private void importConcentrations() {
        if (trajectoryData == null) {
            JOptionPane.showMessageDialog(this, "Load trajectories first, so concentrations can be matched to them.",
                    "No Trajectories", JOptionPane.WARNING_MESSAGE);
            return;
        }
        JFileChooser fc = new JFileChooser(lastDir);
        fc.setDialogTitle("Import Concentration Data (e.g. Date,PM10)");
        fc.setFileFilter(new FileNameExtensionFilter("CSV/Text files", "csv", "txt", "tsv"));
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        try {
            ConcentrationData cd = askConcentration(ConcentrationData.read(fc.getSelectedFile()), fc.getSelectedFile());
            if (cd == null) return;
            ConcentrationData.Match m = cd.pair(trajectoryData.trajectories);
            if (m.matched == 0) {
                throw new IOException(cd.hasDates
                        ? "No dates in the file match the trajectory start dates."
                        : "No numeric concentration values found.");
            }
            concentrations = m.values;
            lastConc = cd;
            String old = dropAnalysis(true);
            updateLayerList();
            double thr = gridSettings.pscfThreshold(concentrations);
            int n = trajectoryData.trajectories.size();
            if (m.matched < n) {
                JOptionPane.showMessageDialog(this,
                        m.matched + " of " + n + " trajectories got a concentration (" + m.mode + ").\n"
                        + "Trajectories without a value are left out of CFA, CWT, PSCF, RTWC and SQRT-CWT.",
                        "Concentration Data", JOptionPane.INFORMATION_MESSAGE);
            }
            statusBar.setText(String.format(Locale.ROOT, " Concentration '%s': %d of %d trajectories %s%s. PSCF threshold %.3f%s", concName(), m.matched, n, m.mode,
                    cd.hasDates ? " (UTC" + (cd.utcOffset < 0 ? "" : "+") + String.valueOf(cd.utcOffset).replaceAll("\\.0$", "") + ")" : "", thr, old));
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Error: " + ex.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    // ================================================================
    // Analysis methods
    // ================================================================

    // ================================================================ checked (visible) layers

    /** Indices of the trajectories that pass the filter and whose layer is ticked in the Layers list. */
    int[] checkedIndex() {
        List<Integer> a = new ArrayList<>();
        for (int i = 0; i < trajectoryData.trajectories.size(); i++)
            if (mapPanel.isTrajectoryShown(trajectoryData.trajectories.get(i))) a.add(i);
        int[] r = new int[a.size()];
        for (int i = 0; i < r.length; i++) r[i] = a.get(i);
        return r;
    }

    boolean someUnchecked() { return checkedIndex().length < trajectoryData.trajectories.size(); }

    /** The loaded data restricted to the ticked layers (same direction and fields). */
    TdumpParser.TdumpData checkedData(int[] idx) {
        TdumpParser.TdumpData d = new TdumpParser.TdumpData();
        d.direction = trajectoryData.direction;
        d.diagnosticNames.addAll(trajectoryData.diagnosticNames);
        d.attributeNames.addAll(trajectoryData.attributeNames);
        d.metModels.addAll(trajectoryData.metModels);
        for (int i : idx) d.trajectories.add(trajectoryData.trajectories.get(i));
        return d;
    }

    double[] checkedConc(int[] idx) {
        if (concentrations == null) return null;
        double[] c = new double[idx.length];
        for (int i = 0; i < idx.length; i++) c[i] = idx[i] < concentrations.length ? concentrations[idx[i]] : Double.NaN;
        return c;
    }

    String scopeText(int[] idx) {
        return idx.length == trajectoryData.trajectories.size() ? "all " + idx.length + " trajectories"
                : (mapPanel.getTrajectoryFilter().active() ? mapPanel.getTrajectoryFilter() + ": " : "checked layers: ")
                + idx.length + " of " + trajectoryData.trajectories.size() + " trajectories";
    }

    private void runAnalysis(GridAnalysis.Method method) {
        if (trajectoryData == null || trajectoryData.trajectories.isEmpty()) {
            JOptionPane.showMessageDialog(this,
                    "Please load trajectory data first (File > Open Trajectory).",
                    "No Data", JOptionPane.WARNING_MESSAGE);
            return;
        }

        // Methods other than Frequency require concentration data
        if (method != GridAnalysis.Method.FREQUENCY && (concentrations == null || concentrations.length == 0)) {
            JOptionPane.showMessageDialog(this,
                    "Please import concentration data first (File > Import Concentration Data).\n" +
                    "One value per trajectory, one per line.",
                    "No Concentration Data", JOptionPane.WARNING_MESSAGE);
            return;
        }

        statusBar.setText(" Running " + method.label + " analysis...");

        GridAnalysis.GridConfig config = gridSettings.buildConfig(trajectoryData);
        double pscfThreshold = concentrations != null ? gridSettings.pscfThreshold(concentrations) : 0;
        lastMethod = method;
        GridAnalysis.GridResult result;
        int[] sel = checkedIndex();
        if (filterEmpty()) return;
        if (sel.length == 0) {
            JOptionPane.showMessageDialog(this, "No trajectory layer is ticked in the Layers list.", "No Data", JOptionPane.WARNING_MESSAGE);
            return;
        }
        final List<TdumpParser.Trajectory> trajs = checkedData(sel).trajectories;
        final double[] concentrations = checkedConc(sel);

        switch (method) {
            case FREQUENCY:
                result = GridAnalysis.frequency(trajs, config);
                break;
            case CFA:
                result = GridAnalysis.cfa(trajs, concentrations, config);
                break;
            case CWT:
                result = GridAnalysis.cwt(trajs, concentrations, config);
                break;
            case PSCF:
                result = GridAnalysis.pscf(trajs, concentrations, pscfThreshold, config);
                break;
            case RTWC:
                result = GridAnalysis.rtwc(trajs, concentrations, config);
                break;
            case SQRT_CWT:
                result = GridAnalysis.sqrtCwt(trajs, concentrations, config);
                break;
            default:
                return;
        }

        gridScope = sel.length < trajectoryData.trajectories.size() ? scopeText(sel) : null;
        mapPanel.setGridResult(result);

        // Update layers
        // Remove existing analysis layer
        int posGRID_ANALYSIS = removeLayers(MapLayer.LayerType.GRID_ANALYSIS);
        insertLayer(posGRID_ANALYSIS, new MapLayer(method.label + " Analysis" + filterTag(),
                MapLayer.LayerType.GRID_ANALYSIS, true, 2));
        mapPanel.setShowGrid(true);
        updateLayerList();

        statusBar.setText(" " + method.label + " analysis complete (" + scopeText(sel) + "). " +
                "Range: " + String.format(Locale.ROOT, "%.4f", result.minValue) +
                " - " + String.format(Locale.ROOT, "%.4f", result.maxValue) + ".  To see it without the lines: View > Show Trajectory Lines.");
    }

    private void focusGrid() {
        GridAnalysis.GridResult current = mapPanel.getGridResult();
        if (current == null) {
            JOptionPane.showMessageDialog(this, "Run an analysis first.", "No Grid", JOptionPane.WARNING_MESSAGE);
            return;
        }
        String input = JOptionPane.showInputDialog(this, "Smoothing radius (cells):", "3");
        if (input != null) {
            try {
                int radius = Integer.parseInt(input.trim());
                GridAnalysis.GridResult smoothed = current.smooth(radius);
                mapPanel.setGridResult(smoothed);
                statusBar.setText(" Grid smoothed with radius " + radius);
            } catch (NumberFormatException ex) {
                JOptionPane.showMessageDialog(this, "Invalid number", "Error", JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    private void findPeaks() {
        GridAnalysis.GridResult current = mapPanel.getGridResult();
        if (current == null) {
            JOptionPane.showMessageDialog(this, "Run an analysis first.", "No Grid", JOptionPane.WARNING_MESSAGE);
            return;
        }

        List<int[]> peaks = current.findPeaks(0.3);
        StringBuilder sb = new StringBuilder("Peak locations:\n\n");
        int idx = 1;
        for (int[] peak : peaks) {
            double lat = current.getCellLat(peak[0]);
            double lon = current.getCellLon(peak[1]);
            double val = current.values[peak[0]][peak[1]];
            sb.append(String.format(Locale.ROOT, "%d. Lat: %.2f, Lon: %.2f, Value: %.4f\n", idx, lat, lon, val));

            // Add peak marker on map
            GISObject.TextObject marker = new GISObject.TextObject(lat, lon, String.valueOf(idx));
            marker.fontSize = 10;
            marker.showMarker = true;
            marker.textColor = Color.RED;
            marker.showBackground = true;
            mapPanel.addGISObject(marker);
            idx++;
        }

        JOptionPane.showMessageDialog(this, sb.toString(), "Peak Analysis",
                JOptionPane.INFORMATION_MESSAGE);
        statusBar.setText(" Found " + peaks.size() + " peaks");
    }

    // ================================================================
    // Dialogs
    // ================================================================

    private void setStationDialog() {
        JPanel panel = new JPanel(new GridLayout(3, 2, 5, 5));
        // start with the receptor of the loaded trajectories
        boolean got = trajectoryData != null && !trajectoryData.trajectories.isEmpty();
        TdumpParser.Trajectory t0 = got ? trajectoryData.trajectories.get(0) : null;
        JTextField latField = new JTextField(got ? String.valueOf(t0.startLat) : "23.7644");
        JTextField lonField = new JTextField(got ? String.valueOf(t0.startLon) : "90.3892");
        JTextField nameField = new JTextField(got ? "Receptor" : "Dhaka");
        panel.add(new JLabel("Latitude:"));
        panel.add(latField);
        panel.add(new JLabel("Longitude:"));
        panel.add(lonField);
        panel.add(new JLabel("Station Name:"));
        panel.add(nameField);

        int result = JOptionPane.showConfirmDialog(this, panel, "Set Station",
                JOptionPane.OK_CANCEL_OPTION);
        if (result == JOptionPane.OK_OPTION) {
            try {
                double lat = Double.parseDouble(latField.getText().trim());
                double lon = Double.parseDouble(lonField.getText().trim());
                mapPanel.setStation(lat, lon, nameField.getText().trim());
                statusBar.setText(" Station set: " + nameField.getText().trim() +
                        " (" + lat + ", " + lon + ")");
            } catch (NumberFormatException ex) {
                JOptionPane.showMessageDialog(this, "Invalid coordinates", "Error", JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    private void clusterDialog() {
        if (trajectoryData == null || trajectoryData.trajectories.size() < 3) {
            JOptionPane.showMessageDialog(this, "Load at least 3 trajectories first.", "Cluster Analysis",
                    JOptionPane.WARNING_MESSAGE);
            return;
        }
        double thr = concentrations != null ? gridSettings.pscfThreshold(concentrations) : 0;
        final int[] sel = checkedIndex();
        final int all = trajectoryData.trajectories.size();
        final boolean filtered = mapPanel.getTrajectoryFilter().active();
        final String what = filtered ? "selected trajectories" : "checked layers";
        int mode = 0;     // 0 all loaded, 1 checked only, 2 all loaded with IDs reported for checked layers
        if (sel.length < all) {
            if (sel.length < 3) {
                JOptionPane.showMessageDialog(this, filtered ? "Fewer than 3 trajectories match the filter and the ticked layers."
                        : "Tick at least 3 trajectories' layers in the Layers list.", "Cluster Analysis", JOptionPane.WARNING_MESSAGE);
                return;
            }
            JRadioButton only = new JRadioButton("<html><b>Cluster only the " + what + "</b> (" + sel.length + " trajectories)<br>"
                    + "<small>New clusters made from this period alone. Cluster numbers will not match a full-period table.</small></html>", filtered);
            JRadioButton paper = new JRadioButton("<html><b>Cluster all loaded trajectories, report the " + what + "</b> (" + all + " clustered, "
                    + sel.length + " reported)<br><small>Cluster numbers stay those of the full period (as in the paper's Table 2 and Figure S1). "
                    + "Counts, shares and mean paths use only the " + what + ".</small></html>", !filtered);
            ButtonGroup bg = new ButtonGroup(); bg.add(only); bg.add(paper);
            JPanel q = new JPanel(new GridLayout(0, 1, 4, 8));
            q.add(new JLabel(sel.length + " of " + all + " loaded trajectories are " + (filtered ? "selected (" + mapPanel.getTrajectoryFilter() + ")" : "in ticked layers") + ". How should they be clustered?"));
            q.add(paper); q.add(only);
            if (JOptionPane.showConfirmDialog(this, q, "Cluster Analysis: " + what, JOptionPane.OK_CANCEL_OPTION,
                    JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
            mode = only.isSelected() ? 1 : 2;
        }
        final int fm = mode;
        java.util.function.Consumer<TrajectoryCluster.Result> show = r -> {
            TrajectoryCluster.Result onMap = fm == 1 ? TrajectoryCluster.expand(r, sel, all) : r;
            mapPanel.setClusters(onMap);
            int posCLUSTER = removeLayers(MapLayer.LayerType.CLUSTER);
            insertLayer(posCLUSTER, new MapLayer("Clusters (" + r.k + ", " + r.distance.label + (fm == 0 ? "" : fm == 1 ? filtered ? ", selected only" : ", checked only" : ", full-period IDs") + ")" + filterTag(),
                    MapLayer.LayerType.CLUSTER, true, 5));
            updateLayerList();
            int shown = 0;
            for (int c : r.count) shown += c;
            statusBar.setText(fm == 0 ? " Clustered " + (all - r.excluded) + " trajectories into " + r.k + " clusters (" + r.distance.label + " distance)"
                    : fm == 1 ? " Clustered the " + shown + " " + (filtered ? what : "trajectories of the checked layers") + " into " + r.k + " clusters (" + r.distance.label + " distance)"
                    : " Clustered all " + (all - r.excluded) + " trajectories into " + r.k + " clusters; showing the " + shown + " " + (filtered ? "selected" : "in checked layers"));
        };
        if (fm == 1) new ClusterDialog(this, checkedData(sel), checkedConc(sel), thr, show, null, what + " only").setVisible(true);
        else if (fm == 2) {
            boolean[] keep = new boolean[all];
            for (int i : sel) keep[i] = true;
            new ClusterDialog(this, trajectoryData, concentrations, thr, show, keep, "full-period IDs, " + what + " reported").setVisible(true);
        } else new ClusterDialog(this, trajectoryData, concentrations, thr, show).setVisible(true);
    }

    private void significanceDialog() {
        if (trajectoryData == null || concentrations == null) {
            JOptionPane.showMessageDialog(this, "Load trajectories and concentration data first.",
                    "Significance Test", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (filterEmpty()) return;
        GridAnalysis.Method[] ms = {GridAnalysis.Method.PSCF, GridAnalysis.Method.CWT, GridAnalysis.Method.CFA,
                GridAnalysis.Method.RTWC, GridAnalysis.Method.SQRT_CWT};
        JComboBox<String> mBox = new JComboBox<>();
        for (GridAnalysis.Method m : ms) mBox.addItem(m.label);
        if (lastMethod != null && lastMethod != GridAnalysis.Method.FREQUENCY) mBox.setSelectedItem(lastMethod.label);
        JComboBox<Integer> nBox = new JComboBox<>(new Integer[]{99, 199, 499, 999, 1999});
        nBox.setSelectedItem(499);
        JComboBox<Double> aBox = new JComboBox<>(new Double[]{0.05, 0.01, 0.10});
        JRadioButton dots = new JRadioButton("Mark significant cells with dots", true);
        JRadioButton only = new JRadioButton("Show only significant cells");
        ButtonGroup bg = new ButtonGroup(); bg.add(dots); bg.add(only);

        JPanel p = new JPanel(new GridLayout(0, 2, 6, 6));
        p.add(new JLabel("Method:")); p.add(mBox);
        p.add(new JLabel("Permutations:")); p.add(nBox);
        p.add(new JLabel("Significance level (\u03B1):")); p.add(aBox);
        p.add(new JLabel("Display:")); p.add(dots);
        p.add(new JLabel("")); p.add(only);
        JLabel note = new JLabel("<html><small>Concentrations are shuffled among trajectories many times; a cell is "
                + "significant when its real value is higher than in almost all shuffles (p &lt; \u03B1).</small></html>");
        JPanel outer = new JPanel(new BorderLayout(4, 8));
        outer.add(p, BorderLayout.CENTER);
        outer.add(note, BorderLayout.SOUTH);
        outer.setPreferredSize(new Dimension(430, 210));
        if (JOptionPane.showConfirmDialog(this, outer, "Significance Test (permutation)",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;

        GridAnalysis.Method method = ms[mBox.getSelectedIndex()];
        int n = (Integer) nBox.getSelectedItem();
        double alpha = (Double) aBox.getSelectedItem();
        boolean onlySig = only.isSelected();
        GridAnalysis.GridConfig cfg = gridSettings.buildConfig(trajectoryData);
        double thr = gridSettings.pscfThreshold(concentrations);
        ProgressMonitor pm = new ProgressMonitor(this, "Permutation test: " + method.label, "", 0, n);
        pm.setMillisToDecideToPopup(200);
        final int[] sel = checkedIndex();
        final double[] conc = checkedConc(sel);
        final List<TdumpParser.Trajectory> trajs = checkedData(sel).trajectories;
        final String tag = filterTag(), scope = scopeText(sel);
        new SwingWorker<GridAnalysis.GridResult, Integer>() {
            @Override protected GridAnalysis.GridResult doInBackground() {
                return GridAnalysis.permutationTest(method, trajs, conc, thr, cfg, n, alpha, 42,
                        (done, total) -> { publish(done); return !pm.isCanceled(); });
            }
            @Override protected void process(List<Integer> c) {
                int d = c.get(c.size() - 1);
                pm.setProgress(d);
                pm.setNote(d + " of " + n);
            }
            @Override protected void done() {
                pm.close();
                try {
                    GridAnalysis.GridResult r = get();
                    if (r == null) { statusBar.setText(" Significance test cancelled"); return; }
                    int sig = 0, cells = 0;
                    for (int i = 0; i < r.config.nRows; i++)
                        for (int j = 0; j < r.config.nCols; j++) {
                            if (!Double.isNaN(r.values[i][j]) && r.values[i][j] > 0) cells++;
                            if (r.significant[i][j]) sig++;
                        }
                    GridAnalysis.GridResult shown = onlySig ? GridAnalysis.maskNonSignificant(r) : r;
                    lastMethod = method;
                    lastSignificance = r;
                    gridScope = sel.length < trajectoryData.trajectories.size() ? scope : null;
                    mapPanel.setGridResult(shown);
                    mapPanel.setShowGrid(true);
                    int posGRID_ANALYSIS = removeLayers(MapLayer.LayerType.GRID_ANALYSIS);
                    insertLayer(posGRID_ANALYSIS, new MapLayer(method.label + " Analysis (p<" + alpha + ")" + tag,
                            MapLayer.LayerType.GRID_ANALYSIS, true, 2));
                    updateLayerList();
                    statusBar.setText(String.format(Locale.ROOT, " %s: %d of %d cells significant at p < %s (%d permutations; %s)",
                            method.label, sig, cells, alpha, n, scope));
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(TrajectoryMapFrame.this, "Error: " + ex.getMessage(),
                            "Significance Test", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private void openTrajectoryPlot(int[] idx) {
        if (trajectoryData == null || trajectoryData.trajectories.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Load trajectories first (File > Open Trajectory).",
                    "No Data", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (filterEmpty()) return;
        if (idx == null) idx = filteredIndex();
        new TrajectoryPlotFrame(this, trajectoryData, idx).setVisible(true);
    }

    /** Open the 3D trajectory view; idx = trajectories to show (null = all). */
    private void open3DView(int[] idx) {
        if (trajectoryData == null || trajectoryData.trajectories.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Load trajectories first (File > Open Trajectory).",
                    "No Data", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (filterEmpty()) return;
        if (idx == null && mapPanel.getTrajectoryFilter().active()) idx = filteredIndex();
        Trajectory3DFrame f = new Trajectory3DFrame(this, trajectoryData, mapPanel,
                GridSettings.receptor(trajectoryData));
        if (idx != null) f.selectOnly(idx);
        f.setVisible(true);
    }

    private void gridConfigDialog() {
        GridSettingsDialog d = new GridSettingsDialog(this, mapPanel, trajectoryData, gridSettings);
        d.setVisible(true);
        if (!d.isConfirmed()) return;
        gridSettings = d.getSettings();
        GridAnalysis.weight = d.getWeight();
        GridAnalysis.GridConfig c = gridSettings.buildConfig(trajectoryData);
        statusBar.setText(String.format(Locale.ROOT, " Grid: %.2f\u00B0 cells, %d \u00D7 %d", gridSettings.cellSize, c.nCols, c.nRows));
        if (lastMethod != null && trajectoryData != null) runAnalysis(lastMethod);
    }

    /**
     * Rows of the number events with the highest (or lowest) values. The trajectories of one date with the same value are
     * one event: the whole day for daily values, a single arrival when every trajectory has its own value.
     */
    static int[] specialEvents(List<TdumpParser.Trajectory> trajs, double[] conc, double utcOffset, boolean highest, int number) {
        Map<String, List<Integer>> events = new LinkedHashMap<>();
        for (int i = 0; i < trajs.size(); i++) {
            TdumpParser.Trajectory t = trajs.get(i);
            java.time.LocalDateTime day = ConcentrationData.local(t, utcOffset);      // the day the value belongs to
            if (!Double.isNaN(conc[i]))
                events.computeIfAbsent((day == null ? "" : day.toLocalDate()) + " " + conc[i], k -> new ArrayList<>()).add(i);
        }
        Comparator<List<Integer>> byValue = Comparator.comparingDouble(e -> highest ? -conc[e.get(0)] : conc[e.get(0)]);
        return events.values().stream().sorted(byValue).limit(number).flatMap(List::stream).mapToInt(i -> i).toArray();
    }

    private void selectedEventDialog() {
        if (trajectoryData == null) {
            JOptionPane.showMessageDialog(this, "Load trajectories first.", "No Data", JOptionPane.WARNING_MESSAGE);
            return;
        }

        if (filterEmpty()) return;
        final int[] listed = filteredIndex();
        final double[] conc = checkedConc(listed);
        JPanel panel = new JPanel(new BorderLayout(5, 5));

        // List of trajectories as selectable events
        DefaultListModel<String> eventModel = new DefaultListModel<>();
        for (int i = 0; i < listed.length; i++) {
            TdumpParser.Trajectory t = trajectoryData.trajectories.get(listed[i]);
            eventModel.addElement(t.label + " (Alt: " + String.format(Locale.ROOT, "%.0f", t.startAlt) + "m)"
                    + (conc == null || Double.isNaN(conc[i]) ? "" : String.format(Locale.ROOT, "  %s %.2f", concName(), conc[i])));
        }
        JList<String> eventList = new JList<>(eventModel);
        eventList.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);

        // Special event options
        JPanel specialPanel = new JPanel(new FlowLayout(FlowLayout.LEFT));
        JRadioButton highestBtn = new JRadioButton("Highest");
        JRadioButton lowestBtn = new JRadioButton("Lowest");
        ButtonGroup bg = new ButtonGroup();
        bg.add(highestBtn);
        bg.add(lowestBtn);
        JSpinner numSpinner = new JSpinner(new SpinnerNumberModel(5, 1, 100, 1));
        specialPanel.add(new JLabel("Special Event:"));
        specialPanel.add(highestBtn);
        specialPanel.add(lowestBtn);
        specialPanel.add(new JLabel("Number:"));
        specialPanel.add(numSpinner);
        if (conc == null) {
            for (Component c : specialPanel.getComponents()) c.setEnabled(false);
            specialPanel.add(new JLabel("(needs File > Import Concentration Data)"));
        } else {
            List<TdumpParser.Trajectory> trajs = filteredData().trajectories;
            boolean[] picking = {false};
            Runnable pick = () -> {
                if (bg.getSelection() == null) return;
                int[] rows = specialEvents(trajs, conc, lastConc == null ? 0 : lastConc.utcOffset, highestBtn.isSelected(), (Integer) numSpinner.getValue());
                picking[0] = true;
                eventList.setSelectedIndices(rows);
                picking[0] = false;
                if (rows.length > 0) SwingUtilities.invokeLater(() -> eventList.ensureIndexIsVisible(rows[0]));   // after the list is shown
            };
            highestBtn.addActionListener(e -> pick.run());
            lowestBtn.addActionListener(e -> pick.run());
            numSpinner.addChangeListener(e -> pick.run());
            eventList.addListSelectionListener(e -> { if (!picking[0]) bg.clearSelection(); });   // chosen by hand
            highestBtn.setSelected(true);
            pick.run();
        }

        panel.add(new JScrollPane(eventList), BorderLayout.CENTER);
        panel.add(specialPanel, BorderLayout.SOUTH);

        int result = JOptionPane.showConfirmDialog(this, panel, "Event Analysis",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (result == JOptionPane.OK_OPTION) {
            int[] selected = java.util.Arrays.stream(eventList.getSelectedIndices()).map(i -> listed[i]).toArray();
            if (selected.length > 0) {
                open3DView(selected);
                // Show selected trajectories prominently
                for (int idx : selected) {
                    TdumpParser.Trajectory traj = trajectoryData.trajectories.get(idx);
                    // at the far end: at the receptor the labels of all events would cover each other
                    TdumpParser.TrajectoryPoint end = traj.points.get(traj.points.size() - 1);
                    GISObject.TextObject label = new GISObject.TextObject(end.lat, end.lon, traj.label);
                    label.textColor = Color.RED;
                    label.fontSize = 10;
                    label.showMarker = true;
                    label.showBackground = true;
                    mapPanel.addGISObject(label);
                }
                statusBar.setText(" Selected " + selected.length + " trajectories");
            } else statusBar.setText(" No event selected");
        }
    }

    private void importEmissionInventory() {
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle("Import Emission Inventory (CSV: name, lat, lon, amount)");
        fc.setFileFilter(new FileNameExtensionFilter("CSV files", "csv", "txt"));

        if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            try (BufferedReader br = new BufferedReader(new FileReader(fc.getSelectedFile()))) {
                emissionData.clear();
                String line;
                int skipped = 0;
                // Accepts "lat,lon,amount" or "name,lat,lon,amount"; header lines are skipped
                while ((line = br.readLine()) != null) {
                    line = line.trim();
                    if (line.isEmpty()) continue;
                    String[] parts = line.split("[,\\t;]");
                    for (int i = 0; i < parts.length; i++) parts[i] = parts[i].trim();
                    try {
                        if (parts.length >= 4) {
                            emissionData.add(new MapPanel.EmissionData(
                                    Double.parseDouble(parts[1]), Double.parseDouble(parts[2]),
                                    Double.parseDouble(parts[3]), parts[0]));
                        } else if (parts.length == 3) {
                            emissionData.add(new MapPanel.EmissionData(
                                    Double.parseDouble(parts[0]), Double.parseDouble(parts[1]),
                                    Double.parseDouble(parts[2]), ""));
                        } else {
                            skipped++;
                        }
                    } catch (NumberFormatException nfe) {
                        skipped++; // header or bad row
                    }
                }
                if (emissionData.isEmpty()) {
                    throw new IOException("No valid rows. Expected columns: lat,lon,amount or name,lat,lon,amount");
                }

                mapPanel.setEmissionData(new ArrayList<>(emissionData));
                mapPanel.setShowEmission(true);

                int posEMISSION = removeLayers(MapLayer.LayerType.EMISSION);
                insertLayer(posEMISSION, new MapLayer("Emission: " + fc.getSelectedFile().getName(),
                        MapLayer.LayerType.EMISSION, true, 4));
                updateLayerList();

                statusBar.setText(" Loaded " + emissionData.size() + " emission sources");
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(this, "Error: " + ex.getMessage(),
                        "Error", JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    private void addTextDialog() {
        JPanel panel = new JPanel(new GridLayout(4, 2, 5, 5));
        JTextField textField = new JTextField("Label");
        JTextField latField = new JTextField("");
        JTextField lonField = new JTextField("");
        JCheckBox markerCheck = new JCheckBox("Show marker", true);

        panel.add(new JLabel("Text Content:"));
        panel.add(textField);
        panel.add(new JLabel("Location (lat, lon):"));
        JPanel locPanel = new JPanel(new GridLayout(1, 2));
        locPanel.add(latField);
        locPanel.add(lonField);
        panel.add(locPanel);
        panel.add(new JLabel("Marker (y/n):"));
        panel.add(markerCheck);

        int result = JOptionPane.showConfirmDialog(this, panel, "Add Text/Marker",
                JOptionPane.OK_CANCEL_OPTION);
        if (result == JOptionPane.OK_OPTION) {
            try {
                double lat = latField.getText().isEmpty() ? 0 : Double.parseDouble(latField.getText().trim());
                double lon = lonField.getText().isEmpty() ? 0 : Double.parseDouble(lonField.getText().trim());
                GISObject.TextObject obj = new GISObject.TextObject(lat, lon, textField.getText());
                obj.showMarker = markerCheck.isSelected();
                obj.showBackground = true;
                mapPanel.addGISObject(obj);
                mapPanel.setCurrentTool("Text");
                statusBar.setText(" Added text: " + textField.getText());
            } catch (NumberFormatException ex) {
                JOptionPane.showMessageDialog(this, "Invalid coordinates", "Error", JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    private void addPointDialog() {
        JPanel panel = new JPanel(new GridLayout(3, 2, 5, 5));
        JTextField latField = new JTextField("");
        JTextField lonField = new JTextField("");
        JComboBox<String> typeCombo = new JComboBox<>(
                new String[]{"Circle", "Square", "Triangle", "Diamond"});

        panel.add(new JLabel("Latitude:"));
        panel.add(latField);
        panel.add(new JLabel("Longitude:"));
        panel.add(lonField);
        panel.add(new JLabel("Type:"));
        panel.add(typeCombo);

        int result = JOptionPane.showConfirmDialog(this, panel, "Add Point",
                JOptionPane.OK_CANCEL_OPTION);
        if (result == JOptionPane.OK_OPTION) {
            try {
                double lat = Double.parseDouble(latField.getText().trim());
                double lon = Double.parseDouble(lonField.getText().trim());
                GISObject.PointObject obj = new GISObject.PointObject(lat, lon);
                obj.markerType = typeCombo.getSelectedIndex();
                mapPanel.addGISObject(obj);
                mapPanel.setCurrentTool("Text");
            } catch (NumberFormatException ex) {
                JOptionPane.showMessageDialog(this, "Invalid coordinates", "Error", JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    private void colorbarDialog() {
        new ColorSettingsDialog(this, mapPanel).setVisible(true);
    }

    // ================================================================
    // Export
    // ================================================================

    private void exportLayeredSvg() {
        JFileChooser fc = new JFileChooser(lastDir);
        fc.setDialogTitle("Export map as layered SVG (Adobe Illustrator / Inkscape)");
        fc.setFileFilter(new FileNameExtensionFilter("Layered SVG (*.svg)", "svg"));
        fc.setSelectedFile(new File("trajectory_map.svg"));
        File f = Dialogs.save(fc, this, "svg", SvgGraphics2D.SCRIPT);
        if (f == null) return;
        try {
            File js = mapPanel.exportLayeredSvg(f);
            statusBar.setText(" Saved: " + f.getAbsolutePath());
            JOptionPane.showMessageDialog(this, LayoutPanel.illustratorHelp(f, js), "Export", JOptionPane.INFORMATION_MESSAGE);
        } catch (Throwable ex) {
            JOptionPane.showMessageDialog(this, "Export failed: " + ex, "Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void exportKml() {
        if (mapPanel.getTrajectoryData() == null && mapPanel.getGridResult() == null) {
            JOptionPane.showMessageDialog(this, "Load trajectories first.", "Google Earth export", JOptionPane.WARNING_MESSAGE);
            return;
        }
        KmlExport.Options o = new KmlExport.Options();
        boolean hasGrid = mapPanel.getGridResult() != null, hasCl = mapPanel.getClusters() != null;
        JCheckBox cTraj = new JCheckBox("Trajectories" + (hasCl ? " (in a folder per cluster)" : ""), mapPanel.getTrajectoryData() != null);
        JCheckBox cCl = new JCheckBox("Cluster mean paths", hasCl);
        JCheckBox cGrid = new JCheckBox(hasGrid ? "Grid result: " + mapPanel.getGridResult().label : "Grid result (run an analysis first)", hasGrid);
        JCheckBox cPoly = new JCheckBox("Grid cells as polygons (click a cell for its value / p-value)", true);
        JCheckBox cRec = new JCheckBox("Receptor point", true);
        JCheckBox cEm = new JCheckBox("Emission sources", true);
        JCheckBox c3d = new JCheckBox("3D lines at their height above ground (off = draped on the ground)", true);
        JCheckBox cEx = new JCheckBox("Vertical curtains under trajectories (extrude)", false);
        JCheckBox cTime = new JCheckBox("Time stamps (Google Earth time slider)", false);
        JSpinner lw = new JSpinner(new SpinnerNumberModel(1.5, 0.5, 8.0, 0.5));
        cTraj.setEnabled(mapPanel.getTrajectoryData() != null);
        cCl.setEnabled(hasCl); cGrid.setEnabled(hasGrid); cPoly.setEnabled(hasGrid);
        JRadioButton kmz = new JRadioButton("KMZ - one file with the smooth shaded grid picture and colour bar (recommended)", true);
        JRadioButton kml = new JRadioButton("KML - plain text (grid as polygons only)");
        ButtonGroup bg = new ButtonGroup(); bg.add(kmz); bg.add(kml);
        JPanel p = new JPanel(new GridLayout(0, 1, 2, 2));
        p.add(new JLabel("Include:"));
        for (JComponent c : new JComponent[]{cTraj, cCl, cGrid, cPoly, cRec, cEm}) p.add(c);
        p.add(new JLabel("Display:"));
        p.add(c3d); p.add(cEx); p.add(cTime);
        JPanel lwp = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        lwp.add(new JLabel("Trajectory line width (px): ")); lwp.add(lw);
        p.add(lwp);
        p.add(new JLabel("Format:"));
        p.add(kmz); p.add(kml);
        if (JOptionPane.showConfirmDialog(this, p, "Export to Google Earth", JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
        o.trajectories = cTraj.isSelected(); o.clusters = cCl.isSelected(); o.grid = cGrid.isSelected();
        o.gridPolygons = cPoly.isSelected(); o.receptor = cRec.isSelected(); o.emission = cEm.isSelected();
        o.height3d = c3d.isSelected(); o.extrude = cEx.isSelected(); o.timeStamps = cTime.isSelected();
        o.lineWidth = (Double) lw.getValue();
        boolean z = kmz.isSelected();
        String ext = z ? "kmz" : "kml";

        JFileChooser fc = new JFileChooser(lastDir);
        fc.setDialogTitle("Save Google Earth file");
        fc.setFileFilter(new FileNameExtensionFilter(z ? "Google Earth KMZ (*.kmz)" : "Google Earth KML (*.kml)", ext));
        fc.setSelectedFile(new File("trajectories." + ext));
        File f = Dialogs.save(fc, this, ext);
        if (f == null) return;
        try {
            KmlExport.write(f, z, mapPanel, concentrations, o);
            statusBar.setText(" Saved: " + f.getAbsolutePath());
            JOptionPane.showMessageDialog(this, "<html>Saved <b>" + f.getName() + "</b>.<br>Open it in Google Earth (Pro or web), "
                    + "QGIS, ArcGIS (KML To Layer) or Google My Maps.</html>", "Google Earth export", JOptionPane.INFORMATION_MESSAGE);
        } catch (Throwable ex) {
            JOptionPane.showMessageDialog(this, "Export failed: " + ex, "Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void saveAsPNG() {
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle("Save Map as PNG");
        fc.setFileFilter(new FileNameExtensionFilter("PNG Image", "png"));
        fc.setSelectedFile(new File("trajectory_map.png"));

        File file = Dialogs.save(fc, this, "png");
        if (file != null) {
            try {
                BufferedImage img = mapPanel.exportImageScaled(2.0);
                ImageIO.write(img, "png", file);
                statusBar.setText(" Saved: " + file.getAbsolutePath());
            } catch (IOException ex) {
                JOptionPane.showMessageDialog(this, "Error saving: " + ex.getMessage(),
                        "Error", JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    private void saveHighResolution() {
        JComboBox<String> scaleBox = new JComboBox<>(new String[]{
                "2\u00D7  (~200 dpi)", "3\u00D7  (~300 dpi, publication)", "4\u00D7  (~400 dpi)", "6\u00D7  (~600 dpi)"});
        scaleBox.setSelectedIndex(1);
        JPanel panel = new JPanel(new GridLayout(2, 1, 5, 5));
        panel.add(new JLabel("Resolution (same layout as on screen, " + mapPanel.getWidth() + "\u00D7" + mapPanel.getHeight() + " px):"));
        panel.add(scaleBox);
        if (JOptionPane.showConfirmDialog(this, panel, "High Resolution Export",
                JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
        double scale = new double[]{2, 3, 4, 6}[scaleBox.getSelectedIndex()];

        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle("Save High Resolution PNG");
        fc.setFileFilter(new FileNameExtensionFilter("PNG Image", "png"));
        fc.setSelectedFile(new File("trajectory_map_highres.png"));
        File file = Dialogs.save(fc, this, "png");
        if (file != null) {
            try {
                BufferedImage img = mapPanel.exportImageScaled(scale);
                ImageIO.write(img, "png", file);
                statusBar.setText(" Saved high-res: " + file.getAbsolutePath() + " (" + img.getWidth() + "x" + img.getHeight() + ")");
            } catch (IOException | OutOfMemoryError ex) {
                JOptionPane.showMessageDialog(this, "Error: " + ex.getMessage(),
                        "Error", JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    // ================================================================
    // Public API for plugin
    // ================================================================

    public MapPanel getMapPanel() { return mapPanel; }

    public void loadTrajectoryFile(File file) {
        loadTrajectories(Collections.singletonList(file));
    }
}
