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
import java.awt.event.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.*;
import java.util.List;

/**
 * Java2D map panel for rendering trajectories, grid analysis results,
 * coastlines, boundaries, and GIS annotation objects.
 */
public class MapPanel extends JPanel {

    // Map bounds and projection
    private double centerLon = 0, centerLat = 30;
    private double zoomLevel = 1.0;
    private double viewMinLon = -180, viewMaxLon = 180, viewMinLat = -90, viewMaxLat = 90;
    /** Extent the user asked for; the drawn view is this extent widened to keep 1 deg lon = 1 deg lat. */
    private double reqMinLon = -180, reqMaxLon = 180, reqMinLat = -90, reqMaxLat = 90;
    private boolean equalAspect = true;

    // Data layers
    private TdumpParser.TdumpData trajectoryData;
    private GridAnalysis.GridResult gridResult;
    private List<EmissionData> emissionData;
    private final List<MapLayer> layers = new ArrayList<>();
    private final List<GISObject> gisObjects = new ArrayList<>();

    // Station marker
    private double stationLat = Double.NaN, stationLon = Double.NaN;
    private String stationName = "";

    // Rendering settings
    private boolean showCoastlines = true;
    private boolean showBoundaries = true;
    /**
     * Drawing order from bottom to top, set from the layer list: GRID, EMISSION, COAST, BORDER, GRIDLINES,
     * TRAJ (all trajectories) or TRAJ:group, CLUSTER. Null = the built-in order.
     */
    private List<String> drawOrder;
    private boolean showGridLines = true;
    private boolean showTrajectories = true;
    private boolean showGrid = true;
    private boolean showLegend = true;
    private boolean showEmission = true;
    private TrajectoryCluster.Result clusters;
    private boolean showClusters = true;
    public static final Color[] CLUSTER_COLORS = {
            new Color(228, 26, 28), new Color(55, 126, 184), new Color(77, 175, 74), new Color(152, 78, 163),
            new Color(255, 127, 0), new Color(166, 86, 40), new Color(247, 129, 191), new Color(102, 102, 102),
            new Color(23, 190, 207), new Color(188, 189, 34), new Color(31, 60, 136), new Color(140, 20, 60)};
    private MapStyle style = new MapStyle();
    private double gridLineSpacing = 0; // 0 = automatic

    // Trajectory colors (one per trajectory)
    private final Color[] TRAJ_COLORS = {
        new Color(0, 128, 0),    // green
        new Color(0, 0, 200),    // blue
        new Color(200, 0, 0),    // red
        new Color(200, 128, 0),  // orange
        new Color(128, 0, 200),  // purple
        new Color(0, 180, 180),  // cyan
        new Color(180, 0, 180),  // magenta
        new Color(128, 128, 0),  // olive
        new Color(0, 100, 0),    // dark green
        new Color(100, 0, 0),    // dark red
    };

    // Heatmap color ramp: yellow -> orange -> red
    private final Color[] HEATMAP_COLORS = {
        new Color(255, 255, 230),  // very light yellow
        new Color(255, 255, 180),  // light yellow
        new Color(255, 255, 100),  // yellow
        new Color(255, 220, 50),   // gold
        new Color(255, 180, 0),    // orange-yellow
        new Color(255, 130, 0),    // orange
        new Color(255, 80, 0),     // red-orange
        new Color(230, 30, 0),     // red
        new Color(180, 0, 0),      // dark red
        new Color(128, 0, 0),      // very dark red
    };

    // Pan/zoom state
    private int dragStartX, dragStartY;
    private double dragStartCenterLon, dragStartCenterLat;
    private boolean isDragging = false;
    private String currentTool = "Pan"; // Pan, Zoom, Text

    // Selection state for GIS editing
    private GISObject selectedObject = null;
    private int selectedHandle = -1;

    // Margins
    private int ML = 50, MR = 60, MT = 30, MB = 40;   // plot margins (changed temporarily for layout rendering)
    private boolean layoutRender = false;
    private int layoutW, layoutH;                     // size of the page frame while layoutRender is on

    public MapPanel() {
        setBackground(Color.WHITE);
        setPreferredSize(new Dimension(800, 600));

        MouseAdapter ma = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                handleMousePressed(e);
            }
            @Override
            public void mouseDragged(MouseEvent e) {
                handleMouseDragged(e);
            }
            @Override
            public void mouseReleased(MouseEvent e) {
                isDragging = false;
                repaint();
            }
            @Override
            public void mouseWheelMoved(MouseWheelEvent e) {
                handleMouseWheel(e);
            }
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) {
                    handleDoubleClick(e);
                }
            }
        };
        addMouseListener(ma);
        addMouseMotionListener(ma);
        addMouseWheelListener(ma);
    }

    // ================================================================
    // Data setters
    // ================================================================

    public void setTrajectoryData(TdumpParser.TdumpData data) {
        this.clusters = null;
        this.trajectoryData = data;
        if (data != null && !data.trajectories.isEmpty()) {
            fitToData();
        }
        repaint();
    }

    public void setGridResult(GridAnalysis.GridResult result) {
        this.gridResult = result;
        repaint();
    }

    /** Distance circles around the receptor / source (like HYSPLIT concplot -g5:100). */
    private int ringCount = 0;
    private double ringKm = 100;
    public void setRings(int n, double km) { ringCount = n; ringKm = km; repaint(); }
    public int getRingCount() { return ringCount; }
    public double getRingKm() { return ringKm; }

    private void drawRings(Graphics2D g2, int w, int h) {
        g2.setColor(new Color(60, 60, 60, 200));
        g2.setStroke(new BasicStroke(0.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1f, new float[]{4f, 3f}, 0f));
        double la = Math.toRadians(stationLat), lo = Math.toRadians(stationLon);
        g2.setFont(new Font(Fonts.FAMILY, Font.PLAIN, 9));
        for (int k = 1; k <= ringCount; k++) {
            double d = k * ringKm / 6371.0;
            java.awt.geom.Path2D.Double path = new java.awt.geom.Path2D.Double();
            for (int i = 0; i <= 120; i++) {
                double br = 2 * Math.PI * i / 120;
                double lat2 = Math.asin(Math.sin(la) * Math.cos(d) + Math.cos(la) * Math.sin(d) * Math.cos(br));
                double lon2 = lo + Math.atan2(Math.sin(br) * Math.sin(d) * Math.cos(la), Math.cos(d) - Math.sin(la) * Math.sin(lat2));
                double x = lonToXd(Math.toDegrees(lon2), w), y = latToYd(Math.toDegrees(lat2), h);
                if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
            }
            g2.draw(path);
            if (k == ringCount) {
                double lat2 = Math.toDegrees(Math.asin(Math.sin(la) * Math.cos(d) + Math.cos(la) * Math.sin(d)));
                g2.drawString(Math.round(k * ringKm) + " km", (float) lonToXd(stationLon, w) + 2, (float) latToYd(lat2, h) - 2);
            }
        }
    }

    /** Caption drawn in the top-left corner of the map (animation frame time); null = none. */
    private String frameCaption;
    public void setFrameCaption(String c) { frameCaption = c; repaint(); }
    public String getFrameCaption() { return frameCaption; }

    private void drawFrameCaption(Graphics2D g2, int w, int h) {
        g2.setFont(new Font(Fonts.FAMILY, Font.BOLD, 12));
        FontMetrics fm = g2.getFontMetrics();
        int maxW = w - ML - MR - 16;
        String c = frameCaption;
        while (fm.stringWidth(c) > maxW && c.length() > 8) c = c.substring(0, c.length() - 4) + "...";
        int tw = fm.stringWidth(c), x = ML + 6, y = MT + 6;
        g2.setColor(new Color(255, 255, 255, 225));
        g2.fillRoundRect(x, y, tw + 12, fm.getHeight() + 6, 6, 6);
        g2.setColor(new Color(90, 90, 90));
        g2.setStroke(new BasicStroke(0.8f));
        g2.drawRoundRect(x, y, tw + 12, fm.getHeight() + 6, 6, 6);
        g2.setColor(Color.BLACK);
        g2.drawString(c, x + 6, y + 3 + fm.getAscent());
    }

    public void setEmissionData(List<EmissionData> data) {
        this.emissionData = data;
        repaint();
    }

    public void setStation(double lat, double lon, String name) {
        this.stationLat = lat;
        this.stationLon = lon;
        this.stationName = name;
        repaint();
    }

    public void setGridTransparency(float t) {
        style.gridAlpha = t;
        repaint();
    }

    public void setShowCoastlines(boolean b) { showCoastlines = b; repaint(); }
    public void setShowBoundaries(boolean b) { showBoundaries = b; repaint(); }
    public void setDrawOrder(List<String> order) { drawOrder = order == null ? null : new ArrayList<>(order); repaint(); }
    public List<String> getDrawOrder() { return drawOrder; }
    public void setShowGridLines(boolean b) { showGridLines = b; repaint(); }
    public void setShowTrajectories(boolean b) { showTrajectories = b; repaint(); }
    public void setShowGrid(boolean b) { showGrid = b; repaint(); }
    public void setShowEmission(boolean b) { showEmission = b; repaint(); }
    public void setClusters(TrajectoryCluster.Result r) { clusters = r; showClusters = true; repaint(); }
    public TrajectoryCluster.Result getClusters() { return clusters; }
    public void setShowClusters(boolean b) { showClusters = b; repaint(); }
    public MapStyle getStyle() { return style; }
    public void setStyle(MapStyle s) { style = s; repaint(); }
    public List<EmissionData> getEmissionData() { return emissionData; }

    /** Colour-scale range actually used: user override or data range. */
    /** Position 0..1 of a value on the colour scale (log10 for layers with logScale). */
    double normValue(double v) {
        double lo = rangeMin(), hi = rangeMax();
        if (gridResult != null && gridResult.logScale) {
            if (!(v > 0)) return 0;
            double a = Math.log10(Math.max(lo, 1e-30)), b = Math.log10(Math.max(hi, lo * 1.000001));
            return Math.max(0, Math.min(1, (Math.log10(v) - a) / (b - a)));
        }
        double span = hi - lo == 0 ? 1 : hi - lo;
        return Math.max(0, Math.min(1, (v - lo) / span));
    }

    /** Value at position f (0..1) of the colour scale. */
    double valueAtFrac(double f) {
        double lo = rangeMin(), hi = rangeMax();
        if (gridResult != null && gridResult.logScale) {
            double a = Math.log10(Math.max(lo, 1e-30)), b = Math.log10(Math.max(hi, lo * 1.000001));
            return Math.pow(10, a + (b - a) * f);
        }
        return lo + (hi - lo) * f;
    }

    double rangeMin() {
        return Double.isNaN(style.minValue) ? gridResult.minValue : style.minValue;
    }
    double rangeMax() {
        return Double.isNaN(style.maxValue) ? gridResult.maxValue : style.maxValue;
    }
    public void setShowLegend(boolean b) { showLegend = b; repaint(); }
    public void setGridLineSpacing(double d) { gridLineSpacing = d; repaint(); }

    /** Grid spacing: fixed if set > 0, otherwise chosen from the visible span (~4-8 lines). */
    private double spacing() {
        if (gridLineSpacing > 0) return gridLineSpacing;
        double span = Math.min(viewMaxLon - viewMinLon, viewMaxLat - viewMinLat);
        double[] steps = {0.5, 1, 2, 5, 10, 15, 20, 30};
        for (double st : steps) if (span / st <= 8) return st;
        return 30;
    }
    public void setCurrentTool(String tool) { this.currentTool = tool; }

    public TdumpParser.TdumpData getTrajectoryData() { return trajectoryData; }
    public GridAnalysis.GridResult getGridResult() { return gridResult; }
    public List<GISObject> getGisObjects() { return gisObjects; }

    public void addGISObject(GISObject obj) {
        gisObjects.add(obj);
        repaint();
    }

    public void removeGISObject(GISObject obj) {
        gisObjects.remove(obj);
        if (selectedObject == obj) selectedObject = null;
        repaint();
    }

    public void fitToData() {
        if (trajectoryData == null) return;
        double minLon = trajectoryData.getMinLon();
        double maxLon = trajectoryData.getMaxLon();
        double minLat = trajectoryData.getMinLat();
        double maxLat = trajectoryData.getMaxLat();
        double lonRange = maxLon - minLon;
        double latRange = maxLat - minLat;
        double margin = Math.max(lonRange, latRange) * 0.15;
        viewMinLon = minLon - margin;
        viewMaxLon = maxLon + margin;
        viewMinLat = minLat - margin;
        viewMaxLat = maxLat + margin;
        centerLon = (viewMinLon + viewMaxLon) / 2;
        centerLat = (viewMinLat + viewMaxLat) / 2;
        syncRequested();
    }

    /** Show a given lon/lat extent (it is widened as needed to keep the true 1:1 degree scale). */
    public void setViewExtent(double minLon, double maxLon, double minLat, double maxLat) {
        viewMinLon = minLon; viewMaxLon = maxLon; viewMinLat = minLat; viewMaxLat = maxLat;
        centerLon = (minLon + maxLon) / 2;
        centerLat = (minLat + maxLat) / 2;
        syncRequested();
        repaint();
    }

    public double[] getViewExtent() {
        return new double[]{viewMinLon, viewMaxLon, viewMinLat, viewMaxLat};
    }

    public void setEqualAspect(boolean b) { equalAspect = b; repaint(); }
    public boolean isEqualAspect() { return equalAspect; }

    private void syncRequested() {
        reqMinLon = viewMinLon; reqMaxLon = viewMaxLon;
        reqMinLat = viewMinLat; reqMaxLat = viewMaxLat;
    }

    /**
     * Derive the drawn view from the requested extent so one degree of longitude
     * and one degree of latitude take the same number of pixels (MeteoInfo LongLat projection).
     */
    private void applyAspect(int w, int h) {
        double pw = Math.max(1, w - ML - MR), ph = Math.max(1, h - MT - MB);
        double lonR = reqMaxLon - reqMinLon, latR = reqMaxLat - reqMinLat;
        double cLon = (reqMinLon + reqMaxLon) / 2, cLat = (reqMinLat + reqMaxLat) / 2;
        if (equalAspect) {
            double degPerPx = Math.max(lonR / pw, latR / ph);
            lonR = degPerPx * pw;
            latR = degPerPx * ph;
        }
        viewMinLon = cLon - lonR / 2; viewMaxLon = cLon + lonR / 2;
        viewMinLat = cLat - latR / 2; viewMaxLat = cLat + latR / 2;
        centerLon = cLon; centerLat = cLat;
    }

    private static void setQualityHints(Graphics2D g2) {
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g2.setRenderingHint(RenderingHints.KEY_COLOR_RENDERING, RenderingHints.VALUE_COLOR_RENDER_QUALITY);
        g2.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
    }

    // ================================================================
    // Coordinate conversions
    // ================================================================

    private int lonToX(double lon, int w) {
        return ML + (int) ((lon - viewMinLon) / (viewMaxLon - viewMinLon) * (w - ML - MR));
    }

    private int latToY(double lat, int h) {
        return MT + (int) ((viewMaxLat - lat) / (viewMaxLat - viewMinLat) * (h - MT - MB));
    }

    /** Sub-pixel versions used for smooth, anti-aliased line drawing. */
    private double lonToXd(double lon, int w) {
        return ML + (lon - viewMinLon) / (viewMaxLon - viewMinLon) * (w - ML - MR);
    }

    private double latToYd(double lat, int h) {
        return MT + (viewMaxLat - lat) / (viewMaxLat - viewMinLat) * (h - MT - MB);
    }

    private double xToLon(int x, int w) {
        return viewMinLon + (double)(x - ML) / (w - ML - MR) * (viewMaxLon - viewMinLon);
    }

    private double yToLat(int y, int h) {
        return viewMaxLat - (double)(y - MT) / (h - MT - MB) * (viewMaxLat - viewMinLat);
    }

    // ================================================================
    // Painting
    // ================================================================

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        Graphics2D g2 = (Graphics2D) g.create();
        setQualityHints(g2);
        paintMap(g2, getWidth(), getHeight());
        g2.dispose();
    }

    /**
     * Draw the map into a layout page frame of size w x h (page units), without the
     * built-in colour bar, legend or selection handles (those are separate layout items).
     * Returns {minLon, maxLon, minLat, maxLat, plotX, plotY, plotW, plotH} of the drawn map.
     */
    /** As below, but showing the lon/lat extent ext (the Map tab's own view is left unchanged). */
    public double[] renderForLayout(Graphics2D g, int w, int h, boolean axisLabels, double[] ext) {
        if (ext == null) return renderForLayout(g, w, h, axisLabels);
        double[] s = {viewMinLon, viewMaxLon, viewMinLat, viewMaxLat, reqMinLon, reqMaxLon, reqMinLat, reqMaxLat, centerLon, centerLat};
        try {
            viewMinLon = ext[0]; viewMaxLon = ext[1]; viewMinLat = ext[2]; viewMaxLat = ext[3];
            centerLon = (ext[0] + ext[1]) / 2; centerLat = (ext[2] + ext[3]) / 2;
            syncRequested();
            return renderForLayout(g, w, h, axisLabels);
        } finally {
            viewMinLon = s[0]; viewMaxLon = s[1]; viewMinLat = s[2]; viewMaxLat = s[3];
            reqMinLon = s[4]; reqMaxLon = s[5]; reqMinLat = s[6]; reqMaxLat = s[7]; centerLon = s[8]; centerLat = s[9];
        }
    }

    public double[] renderForLayout(Graphics2D g, int w, int h, boolean axisLabels) {
        int oML = ML, oMR = MR, oMT = MT, oMB = MB;
        boolean oLayout = layoutRender;
        try {
            layoutRender = true;
            layoutW = w; layoutH = h;
            ML = axisLabels ? 40 : 1; MR = axisLabels ? 8 : 1; MT = axisLabels ? 8 : 1; MB = axisLabels ? 22 : 1;
            // no g.create(): FreeHEP vector export mis-places fills/images in created graphics
            LayoutElement.GState st = LayoutElement.GState.save(g);
            setQualityHints(g);
            paintMap(g, w, h);
            st.restore(g);
            return new double[]{viewMinLon, viewMaxLon, viewMinLat, viewMaxLat, ML, MT, w - ML - MR, h - MT - MB};
        } finally {
            ML = oML; MR = oMR; MT = oMT; MB = oMB;
            layoutRender = oLayout;
        }
    }

    private void paintMap(Graphics2D g2, int w, int h) {
        applyAspect(w, h);

        // Map area background
        SvgGraphics2D.layer(g2, "Background");
        g2.setColor(style.background);
        g2.fillRect(ML, MT, w - ML - MR, h - MT - MB);

        // Clip to map area
        Shape oldClip = g2.getClip();
        g2.setClip(ML, MT, w - ML - MR, h - MT - MB);
        if (layoutRender) LayoutElement.resync(g2);

        // Draw layers from bottom to top
        List<String> order = drawOrder != null ? drawOrder
                : Arrays.asList("GRID", "EMISSION", "COAST", "BORDER", "GRIDLINES", "SIG", "TRAJ", "CLUSTER");
        boolean sigDrawn = false;
        for (String tok : order) {
            switch (tok.indexOf(':') > 0 ? tok.substring(0, tok.indexOf(':')) : tok) {
                case "GRID":
                    if (showGrid && gridResult != null) {
                        SvgGraphics2D.layer(g2, "Grid " + gridResult.label); drawGridResult(g2, w, h);
                        if (drawOrder != null && gridResult.significant != null) { SvgGraphics2D.layer(g2, "Significance dots"); drawSignificance(g2, w, h); sigDrawn = true; }
                    }
                    break;
                case "SIG":
                    if (!sigDrawn && showGrid && gridResult != null && gridResult.significant != null) { SvgGraphics2D.layer(g2, "Significance dots"); drawSignificance(g2, w, h); }
                    break;
                case "EMISSION":
                    if (showEmission && emissionData != null && !emissionData.isEmpty()) { SvgGraphics2D.layer(g2, "Emission sources"); drawEmissionData(g2, w, h); }
                    break;
                case "COAST":
                    if (showCoastlines) { SvgGraphics2D.layer(g2, "Coastlines"); drawCoastlines(g2, w, h); }
                    break;
                case "BORDER":
                    if (showBoundaries) { SvgGraphics2D.layer(g2, "Country borders"); drawBoundaries(g2, w, h); }
                    break;
                case "GRIDLINES":
                    if (showGridLines) { SvgGraphics2D.layer(g2, "Lat-lon grid lines"); drawGridLines(g2, w, h); }
                    break;
                case "TRAJ":
                    if (showTrajectories && trajectoryData != null) {
                        String grp = tok.indexOf(':') > 0 ? tok.substring(tok.indexOf(':') + 1) : null;
                        SvgGraphics2D.layer(g2, grp == null ? "Trajectories" : "Trajectories " + grp);
                        drawTrajectories(g2, w, h, grp);
                    }
                    break;
                case "CLUSTER":
                    if (showClusters && clusters != null) { SvgGraphics2D.layer(g2, "Cluster means"); drawClusterMeans(g2, w, h); }
                    break;
                default: break;
            }
        }

        if (!Double.isNaN(stationLat) && ringCount > 0 && ringKm > 0) { SvgGraphics2D.layer(g2, "Range circles"); drawRings(g2, w, h); }

        // Station marker
        if (!Double.isNaN(stationLat)) { SvgGraphics2D.layer(g2, "Receptor"); drawStation(g2, w, h); }

        // GIS objects
        if (!gisObjects.isEmpty()) SvgGraphics2D.layer(g2, "Drawn text and points");
        for (GISObject obj : gisObjects) {
            obj.draw(g2, this, w, h);
        }

        if (frameCaption != null && !frameCaption.isEmpty()) { SvgGraphics2D.layer(g2, "Frame time"); drawFrameCaption(g2, w, h); }

        g2.setClip(oldClip);
        if (layoutRender) LayoutElement.resync(g2);

        // Axis labels
        SvgGraphics2D.layer(g2, "Axis labels and frame");
        drawAxisLabels(g2, w, h);

        if (layoutRender) {
            g2.setColor(Color.BLACK);
            g2.setStroke(new BasicStroke(0.8f));
            g2.drawRect(ML, MT, w - ML - MR, h - MT - MB);
            return;
        }

        // Legend/colorbar
        if (showLegend && gridResult != null) { SvgGraphics2D.layer(g2, "Colour bar"); drawColorbar(g2, w, h); }
        if (showLegend && showTrajectories && trajectoryData != null) { SvgGraphics2D.layer(g2, "Trajectory legend"); drawTrajectoryLegend(g2, w, h); }

        // Selected GIS object handles
        if (selectedObject != null) {
            selectedObject.drawHandles(g2, this, w, h);
        }
    }

    public boolean isShowTrajectories() { return showTrajectories; }
    public boolean isShowGrid() { return showGrid; }
    public boolean isShowClusters() { return showClusters; }
    public boolean isShowEmission() { return showEmission; }
    public List<EmissionData> getEmissionList() { return emissionData; }
    public String getStationName() { return stationName; }
    public double getStationLat() { return stationLat; }
    public double getStationLon() { return stationLon; }

    private void drawCoastlines(Graphics2D g2, int w, int h) {
        g2.setColor(style.coastline);
        g2.setStroke(new BasicStroke(1.0f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        for (CoastlineData.Segment seg : CoastlineData.around(CoastlineData.getCoastlines(), viewMinLon, viewMaxLon)) {
            if (!seg.intersects(viewMinLon, viewMaxLon, viewMinLat, viewMaxLat)) continue;
            drawSegment(g2, seg.lons, seg.lats, w, h);
        }
    }

    private void drawBoundaries(Graphics2D g2, int w, int h) {
        g2.setColor(style.border);
        g2.setStroke(new BasicStroke(0.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        for (CoastlineData.Segment seg : CoastlineData.around(CoastlineData.getBoundaries(), viewMinLon, viewMaxLon)) {
            if (!seg.intersects(viewMinLon, viewMaxLon, viewMinLat, viewMaxLat)) continue;
            drawSegment(g2, seg.lons, seg.lats, w, h);
        }
    }

    private void drawSegment(Graphics2D g2, double[] lons, double[] lats, int w, int h) {
        Path2D.Double path = new Path2D.Double();
        boolean started = false;
        for (int i = 0; i < lons.length; i++) {
            double x = lonToXd(lons[i], w);
            double y = latToYd(lats[i], h);
            if (!started || Math.abs(lons[i] - lons[i - 1]) > 180) {
                // new sub-path; also breaks lines that wrap across the antimeridian
                path.moveTo(x, y);
                started = true;
            } else {
                path.lineTo(x, y);
            }
        }
        g2.draw(path);
    }

    private void drawGridLines(Graphics2D g2, int w, int h) {
        g2.setColor(new Color(200, 200, 200, 100));
        g2.setStroke(new BasicStroke(0.5f));
        Font smallFont = new Font(Fonts.FAMILY, Font.PLAIN, 9);
        g2.setFont(smallFont);

        double startLon = Math.ceil(viewMinLon / spacing()) * spacing();
        double startLat = Math.ceil(viewMinLat / spacing()) * spacing();

        for (double lon = startLon; lon <= viewMaxLon; lon += spacing()) {
            int x = lonToX(lon, w);
            g2.drawLine(x, MT, x, h - MB);
        }
        for (double lat = startLat; lat <= viewMaxLat; lat += spacing()) {
            int y = latToY(lat, h);
            g2.drawLine(ML, y, w - MR, y);
        }
    }

    /** Folder groups whose trajectories are hidden on the map (Layers list). */
    private final Set<String> hiddenGroups = new HashSet<>();

    public void setGroupVisible(String group, boolean visible) {
        if (visible) hiddenGroups.remove(group); else hiddenGroups.add(group);
        repaint();
    }

    public void clearHiddenGroups() { hiddenGroups.clear(); }

    /** Season / month / height filter of the side panel; accepts everything by default. */
    private TrajectoryFilter trajFilter = new TrajectoryFilter();

    public void setTrajectoryFilter(TrajectoryFilter f) { trajFilter = f; repaint(); }

    public TrajectoryFilter getTrajectoryFilter() { return trajFilter; }

    boolean isTrajectoryShown(TdumpParser.Trajectory t) {
        return trajFilter.accepts(t) && !hiddenGroups.contains(t.group);
    }

    private void drawTrajectories(Graphics2D g2, int w, int h) { drawTrajectories(g2, w, h, null); }

    /** Draws the shown trajectories; with onlyGroup set, only those of that folder group (colours stay the same). */
    private void drawTrajectories(Graphics2D g2, int w, int h, String onlyGroup) {
        if (trajectoryData == null) return;

        int idx = 0;
        for (TdumpParser.Trajectory traj : trajectoryData.trajectories) {
            if (!isTrajectoryShown(traj) || (onlyGroup != null && !onlyGroup.equals(traj.group))) { idx++; continue; }
            Color color = trajColor(idx);
            g2.setColor(color);
            g2.setStroke(new BasicStroke(style.trajWidth, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));

            Path2D.Double path = new Path2D.Double();
            boolean started = false;
            for (TdumpParser.TrajectoryPoint pt : traj.points) {
                double x = lonToXd(pt.lon, w);
                double y = latToYd(pt.lat, h);
                if (!started) {
                    path.moveTo(x, y);
                    started = true;
                } else {
                    path.lineTo(x, y);
                }
            }
            g2.draw(path);

            // Draw endpoint markers at regular intervals
            g2.setStroke(new BasicStroke(1.0f));
            int step = Math.max(1, traj.points.size() / 12);
            for (int i = 0; style.trajMarkers && i < traj.points.size(); i += step) {
                TdumpParser.TrajectoryPoint pt = traj.points.get(i);
                double x = lonToXd(pt.lon, w);
                double y = latToYd(pt.lat, h);
                g2.fill(new Ellipse2D.Double(x - 2.5, y - 2.5, 5, 5));
            }

            // Start point (larger diamond)
            if (!traj.points.isEmpty()) {
                TdumpParser.TrajectoryPoint start = traj.points.get(0);
                int sx = lonToX(start.lon, w);
                int sy = latToY(start.lat, h);
                g2.setColor(color);
                int[] xp = {sx, sx + 5, sx, sx - 5};
                int[] yp = {sy - 5, sy, sy + 5, sy};
                g2.fillPolygon(xp, yp, 4);
                g2.setColor(Color.BLACK);
                g2.drawPolygon(xp, yp, 4);
            }

            idx++;
        }
    }

    private void drawGridResult(Graphics2D g2, int w, int h) {
        if (gridResult == null) return;
        if (style.smoothGrid) {
            drawGridSmooth(g2, w, h);
            if (style.showCellEdges) drawCellEdges(g2, w, h);
            return;
        }
        GridAnalysis.GridConfig gc = gridResult.config;

        Composite oldComp = g2.getComposite();
        g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, style.gridAlpha));

        double lo = rangeMin(), hi = rangeMax();
        double span = (hi - lo) == 0 ? 1 : (hi - lo);
        for (int r = 0; r < gc.nRows; r++) {
            for (int c = 0; c < gc.nCols; c++) {
                double val = gridResult.values[r][c];
                if (Double.isNaN(val) || val <= 0) continue;

                double cellLon = gc.minLon + c * gc.cellSize;
                double cellLat = gc.maxLat - r * gc.cellSize;

                int x1 = lonToX(cellLon, w);
                int y1 = latToY(cellLat, h);
                int x2 = lonToX(cellLon + gc.cellSize, w);
                int y2 = latToY(cellLat - gc.cellSize, h);

                double norm = normValue(val);
                norm = Math.max(0, Math.min(1, norm));
                Color cellColor = style.gridColor(norm);
                g2.setColor(cellColor);
                g2.fillRect(Math.min(x1, x2), Math.min(y1, y2),
                        Math.abs(x2 - x1) + 1, Math.abs(y2 - y1) + 1);
            }
        }

        g2.setComposite(oldComp);
        if (style.showCellEdges) drawCellEdges(g2, w, h);
    }

    /**
     * Smooth (bilinear) rendering of the grid: each output pixel is interpolated from
     * the four nearest cell centres; empty cells fade out softly instead of hard steps.
     * Rendered at the device scale so exports and HiDPI screens stay sharp.
     */
    private void drawGridSmooth(Graphics2D g2, int w, int h) {
        int pw = w - ML - MR, ph = h - MT - MB;
        if (pw <= 0 || ph <= 0) return;
        double scale = Math.max(1.0, Math.min(4.0, Math.abs(g2.getTransform().getScaleX())));
        if (g2 instanceof SvgGraphics2D) scale = 3.0;      // ~216 dpi raster inside the vector file
        int iw = (int) Math.ceil(pw * scale), ih = (int) Math.ceil(ph * scale);
        BufferedImage img = renderGridImage(viewMinLon, viewMaxLon, viewMinLat, viewMaxLat, iw, ih);
        g2.drawImage(img, ML, MT, pw, ph, null);
    }

    /** Smooth grid picture of the given lon/lat box (also used for the KMZ ground overlay). */
    BufferedImage renderGridImage(double west, double east, double south, double north, int iw, int ih) {
        GridAnalysis.GridConfig gc = gridResult.config;
        double lo = rangeMin(), hi = rangeMax();
        double span = (hi - lo) == 0 ? 1 : (hi - lo);
        final int LUT = 1024;
        int[] lut = new int[LUT];
        for (int i = 0; i < LUT; i++) lut[i] = style.gridColor(i / (double) (LUT - 1)).getRGB() & 0xFFFFFF;
        int baseA = Math.round(style.gridAlpha * 255);

        double[][] v = gridResult.values;
        BufferedImage img = new BufferedImage(iw, ih, BufferedImage.TYPE_INT_ARGB);
        int[] px = new int[iw * ih];
        double lonPerPx = (east - west) / iw, latPerPx = (north - south) / ih;

        // Opacity: Gaussian-weighted share of non-empty neighbour cells, so the outline
        // of the data area is rounded, not stepped. Colour: bilinear (see below).
        final double sigma = 0.55;
        final int R = 2;
        final double inv2s2 = 1.0 / (2 * sigma * sigma);
        for (int y = 0; y < ih; y++) {
            double lat = north - (y + 0.5) * latPerPx;
            double fr = (gc.maxLat - lat) / gc.cellSize - 0.5;   // fractional row of cell centres
            int rc = (int) Math.round(fr);
            if (rc < -R || rc >= gc.nRows + R) continue;
            for (int x = 0; x < iw; x++) {
                double lon = west + (x + 0.5) * lonPerPx;
                double fc = (lon - gc.minLon) / gc.cellSize - 0.5;
                int cc0 = (int) Math.round(fc);
                if (cc0 < -R || cc0 >= gc.nCols + R) continue;
                double wAll = 0, wVal = 0, vsum = 0;
                for (int rr = rc - R; rr <= rc + R; rr++) {
                    double dy = fr - rr;
                    for (int cc = cc0 - R; cc <= cc0 + R; cc++) {
                        double dx = fc - cc;
                        double wt = Math.exp(-(dx * dx + dy * dy) * inv2s2);
                        wAll += wt;
                        if (rr < 0 || rr >= gc.nRows || cc < 0 || cc >= gc.nCols) continue;
                        double val = v[rr][cc];
                        if (Double.isNaN(val) || val <= 0) continue;
                        wVal += wt;
                        vsum += wt * val;
                    }
                }
                if (wVal <= 1e-9) continue;
                double occ = wVal / wAll;
                double e = Math.max(0, Math.min(1, (occ - 0.28) / 0.30));
                e = e * e * (3 - 2 * e);
                int a = (int) Math.round(baseA * e);
                if (a <= 0) continue;

                // Colour value: bilinear interpolation between the 4 surrounding cell
                // centres (exact at every cell centre, so peaks are not flattened).
                int r0 = (int) Math.floor(fr), c0 = (int) Math.floor(fc);
                double ty = fr - r0, tx = fc - c0, bw = 0, bv = 0;
                for (int k = 0; k < 4; k++) {
                    int rr = r0 + (k >> 1), cc = c0 + (k & 1);
                    if (rr < 0 || rr >= gc.nRows || cc < 0 || cc >= gc.nCols) continue;
                    double val = v[rr][cc];
                    if (Double.isNaN(val) || val <= 0) continue;
                    double wt = ((k >> 1) == 1 ? ty : 1 - ty) * ((k & 1) == 1 ? tx : 1 - tx);
                    bw += wt;
                    bv += wt * val;
                }
                double value = bw > 1e-9 ? bv / bw : vsum / wVal;
                double norm = normValue(value);
                px[y * iw + x] = (a << 24) | lut[(int) Math.round(norm * (LUT - 1))];
            }
        }
        img.setRGB(0, 0, iw, ih, px, 0, iw);
        return img;
    }

    private void drawCellEdges(Graphics2D g2, int w, int h) {
        GridAnalysis.GridConfig gc = gridResult.config;
        g2.setColor(new Color(90, 90, 90, 70));
        g2.setStroke(new BasicStroke(0.4f));
        for (int r = 0; r < gc.nRows; r++) {
            for (int c = 0; c < gc.nCols; c++) {
                double val = gridResult.values[r][c];
                if (Double.isNaN(val) || val <= 0) continue;
                double x1 = lonToXd(gc.minLon + c * gc.cellSize, w);
                double y1 = latToYd(gc.maxLat - r * gc.cellSize, h);
                double x2 = lonToXd(gc.minLon + (c + 1) * gc.cellSize, w);
                double y2 = latToYd(gc.maxLat - (r + 1) * gc.cellSize, h);
                g2.draw(new Rectangle2D.Double(x1, y1, x2 - x1, y2 - y1));
            }
        }
    }

    private void drawEmissionData(Graphics2D g2, int w, int h) {
        if (emissionData == null) return;

        // Find range
        double maxVal = 0;
        for (EmissionData ed : emissionData) maxVal = Math.max(maxVal, ed.amount);
        if (maxVal <= 0) return;

        Composite oldComp = g2.getComposite();
        g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, style.emissionAlpha));

        for (EmissionData ed : emissionData) {
            int x = lonToX(ed.lon, w);
            int y = latToY(ed.lat, h);
            double norm = ed.amount / maxVal;
            int radius = 3 + (int)(norm * 15);
            Color c = style.emissionColor(norm);
            g2.setColor(c);
            g2.fillOval(x - radius, y - radius, radius * 2, radius * 2);
            g2.setColor(c.darker().darker());
            g2.setStroke(new BasicStroke(0.8f));
            g2.drawOval(x - radius, y - radius, radius * 2, radius * 2);
        }

        g2.setComposite(oldComp);
    }

    private void drawStation(Graphics2D g2, int w, int h) {
        int x = lonToX(stationLon, w);
        int y = latToY(stationLat, h);

        // Blue dot
        g2.setColor(style.stationColor);
        g2.fillOval(x - 5, y - 5, 10, 10);
        g2.setColor(Color.BLACK);
        g2.drawOval(x - 5, y - 5, 10, 10);

        // Label
        if (!stationName.isEmpty()) {
            g2.setFont(new Font(Fonts.FAMILY, Font.BOLD, 11));
            FontMetrics fm = g2.getFontMetrics();
            int tw = fm.stringWidth(stationName);
            g2.setColor(new Color(255, 255, 255, 200));
            g2.fillRect(x + 8, y - fm.getAscent() - 1, tw + 4, fm.getHeight() + 2);
            g2.setColor(Color.BLACK);
            g2.drawString(stationName, x + 10, y);
        }
    }

    private void drawAxisLabels(Graphics2D g2, int w, int h) {
        g2.setColor(Color.BLACK);
        g2.setFont(new Font(Fonts.FAMILY, Font.PLAIN, 10));
        FontMetrics fm = g2.getFontMetrics();

        // Longitude labels
        double startLon = Math.ceil(viewMinLon / spacing()) * spacing();
        for (double lon = startLon; lon <= viewMaxLon; lon += spacing()) {
            int x = lonToX(lon, w);
            String label = formatLon(lon);
            g2.drawString(label, x - fm.stringWidth(label) / 2, h - MB + 15);
        }

        // Latitude labels
        double startLat = Math.ceil(viewMinLat / spacing()) * spacing();
        for (double lat = startLat; lat <= viewMaxLat; lat += spacing()) {
            if (Math.abs(lat) > 90) continue;
            int y = latToY(lat, h);
            String label = formatLat(lat);
            g2.drawString(label, ML - fm.stringWidth(label) - 5, y + 4);
        }

        // Map border
        g2.setColor(Color.BLACK);
        g2.setStroke(new BasicStroke(1.0f));
        g2.drawRect(ML, MT, w - ML - MR, h - MT - MB);
    }

    private void drawColorbar(Graphics2D g2, int w, int h) {
        if (gridResult == null) return;

        int barW = 15;
        int barH = h - MT - MB - 40;
        int barX = w - MR + 10;
        int barY = MT + 20;

        // Color gradient bar
        for (int i = 0; i < barH; i++) {
            double norm = 1.0 - (double) i / barH;
            g2.setColor(style.gridColor(norm));
            g2.fillRect(barX, barY + i, barW, i < barH - 1 ? 2 : 1);   // overlap: no seams in vector editors
        }
        g2.setColor(Color.BLACK);
        g2.drawRect(barX, barY, barW, barH);

        // Value labels
        g2.setFont(new Font(Fonts.FAMILY, Font.PLAIN, 9));
        int numLabels = (style.classes > 1 && style.classes <= 12) ? style.classes : 5;
        for (int i = 0; i <= numLabels; i++) {
            double frac = (double) i / numLabels;
            double val = valueAtFrac(1 - frac);
            int y = barY + (int)(frac * barH);
            String label = formatValue(val);
            g2.drawString(label, barX + barW + 3, y + 4);
            g2.drawLine(barX + barW, y, barX + barW + 2, y);
        }

        // Method label above colorbar
        g2.setFont(new Font(Fonts.FAMILY, Font.BOLD, 10));
        int tw = g2.getFontMetrics().stringWidth(gridResult.label);
        if (tw > MR + 20) { g2.setFont(new Font(Fonts.FAMILY, Font.BOLD, 8)); tw = g2.getFontMetrics().stringWidth(gridResult.label); }
        g2.drawString(gridResult.label, Math.max(MR > 0 ? w - MR - 30 : 0, Math.min(barX - 2, w - 4 - tw)), barY - 8);
    }

    /** Black dots on cells that passed the permutation test. */
    private void drawSignificance(Graphics2D g2, int w, int h) {
        GridAnalysis.GridConfig gc = gridResult.config;
        double cellPx = Math.abs(lonToXd(gc.minLon + gc.cellSize, w) - lonToXd(gc.minLon, w));
        double r = Math.max(1.2, Math.min(3.5, cellPx * 0.12));
        g2.setColor(new Color(0, 0, 0, 200));
        for (int row = 0; row < gc.nRows; row++)
            for (int c = 0; c < gc.nCols; c++) {
                if (!gridResult.significant[row][c]) continue;
                double x = lonToXd(gridResult.getCellLon(c), w), y = latToYd(gridResult.getCellLat(row), h);
                if (x < ML || x > w - MR || y < MT || y > h - MB) continue;
                g2.fill(new Ellipse2D.Double(x - r, y - r, 2 * r, 2 * r));
            }
        g2.setFont(new Font(Fonts.FAMILY, Font.PLAIN, 10));
        String note = "\u25CF significant (p < " + gridResult.alpha + ", " + gridResult.permutations + " permutations)";
        int tw = g2.getFontMetrics().stringWidth(note);
        g2.setColor(new Color(255, 255, 255, 220));
        g2.fillRect(ML + 6, h - MB - 20, tw + 8, 15);
        g2.setColor(Color.BLACK);
        g2.drawString(note, ML + 10, h - MB - 9);
    }

    /** Mean path of each cluster: thick line with white halo, label "C1 45%" at the far end. */
    private void drawClusterMeans(Graphics2D g2, int w, int h) {
        int total = 0;
        for (int c : clusters.count) total += c;
        Font f = new Font(Fonts.FAMILY, Font.BOLD, 12);
        g2.setFont(f);
        FontMetrics fm = g2.getFontMetrics();
        for (int c = 0; c < clusters.k; c++) {
            Path2D.Double path = new Path2D.Double();
            double[] lo = clusters.meanLon[c], la = clusters.meanLat[c];
            for (int j = 0; j < lo.length; j++) {
                double x = lonToXd(lo[j], w), y = latToYd(la[j], h);
                if (j == 0) path.moveTo(x, y); else path.lineTo(x, y);
            }
            g2.setColor(Color.WHITE);
            g2.setStroke(new BasicStroke(6.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.draw(path);
            Color col = CLUSTER_COLORS[c % CLUSTER_COLORS.length];
            g2.setColor(col);
            g2.setStroke(new BasicStroke(4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.draw(path);
            // marker every 6 hours along the mean path
            for (int j = 6; j < lo.length; j += 6) {
                double x = lonToXd(lo[j], w), y = latToYd(la[j], h);
                g2.setColor(Color.WHITE);
                g2.fill(new Ellipse2D.Double(x - 3.5, y - 3.5, 7, 7));
                g2.setColor(col);
                g2.fill(new Ellipse2D.Double(x - 2.3, y - 2.3, 4.6, 4.6));
            }
            String lbl = String.format(Locale.ROOT, "C%d  %.1f%%", c + 1, 100.0 * clusters.count[c] / Math.max(1, total));
            double ex = lonToXd(lo[lo.length - 1], w), ey = latToYd(la[la.length - 1], h);
            int tw = fm.stringWidth(lbl) + 8, th = fm.getHeight();
            double bx = Math.max(ML + 2, Math.min(w - MR - tw - 2, ex - tw / 2.0));
            double by = Math.max(MT + 2, Math.min(h - MB - th - 2, ey - th - 6));
            g2.setColor(new Color(255, 255, 255, 225));
            g2.fill(new RoundRectangle2D.Double(bx, by, tw, th, 6, 6));
            g2.setColor(col);
            g2.setStroke(new BasicStroke(1.5f));
            g2.draw(new RoundRectangle2D.Double(bx, by, tw, th, 6, 6));
            g2.drawString(lbl, (float) (bx + 4), (float) (by + fm.getAscent()));
        }
    }

    private void drawTrajectoryLegend(Graphics2D g2, int w, int h) {
        if (trajectoryData == null || trajectoryData.trajectories.isEmpty()) return;
        if (gridResult != null) return; // colorbar takes that space
        if (clusters != null && showClusters) {
            int total = 0;
            for (int c : clusters.count) total += c;
            g2.setFont(new Font(Fonts.FAMILY, Font.PLAIN, 11));
            FontMetrics fm = g2.getFontMetrics();
            int bw = 30 + fm.stringWidth("C10 (100.0%)") + 10, bh = 8 + 17 * clusters.k;
            int x = w - MR - bw - 8, y = MT + 8;
            g2.setColor(new Color(255, 255, 255, 230));
            g2.fillRoundRect(x, y, bw, bh, 8, 8);
            g2.setColor(new Color(150, 150, 150));
            g2.setStroke(new BasicStroke(0.8f));
            g2.drawRoundRect(x, y, bw, bh, 8, 8);
            for (int c = 0; c < clusters.k; c++) {
                int yy = y + 6 + 17 * c;
                g2.setColor(CLUSTER_COLORS[c % CLUSTER_COLORS.length]);
                g2.setStroke(new BasicStroke(4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g2.drawLine(x + 8, yy + 7, x + 26, yy + 7);
                g2.setColor(Color.BLACK);
                g2.drawString(String.format(Locale.ROOT, "C%d (%.1f%%)", c + 1, 100.0 * clusters.count[c] / Math.max(1, total)), x + 32, yy + 11);
            }
            return;
        }

        // a box inside the map, as for the clusters: the labels are wider than the margin
        List<Integer> shown = new ArrayList<>();
        for (int i = 0; i < trajectoryData.trajectories.size(); i++) if (isTrajectoryShown(trajectoryData.trajectories.get(i))) shown.add(i);
        if (shown.isEmpty()) return;
        int rows = shown.size() <= 12 ? shown.size() : 10;
        String more = shown.size() > rows ? "... and " + (shown.size() - rows) + " more" : "";
        g2.setFont(new Font(Fonts.FAMILY, Font.PLAIN, 10));
        FontMetrics fm = g2.getFontMetrics();
        int tw = fm.stringWidth(more);
        for (int i : shown.subList(0, rows)) tw = Math.max(tw, fm.stringWidth(trajectoryData.trajectories.get(i).label));
        int bw = 30 + tw + 8, bh = 8 + 16 * (rows + (more.isEmpty() ? 0 : 1)), x = w - MR - bw - 8, y = MT + 8;
        g2.setColor(new Color(255, 255, 255, 230));
        g2.fillRoundRect(x, y, bw, bh, 8, 8);
        g2.setColor(new Color(150, 150, 150));
        g2.setStroke(new BasicStroke(0.8f));
        g2.drawRoundRect(x, y, bw, bh, 8, 8);
        for (int i = 0; i < rows; i++) {
            int yy = y + 5 + 16 * i;
            g2.setColor(trajColor(shown.get(i)));
            g2.setStroke(new BasicStroke(2.0f));
            g2.drawLine(x + 6, yy + 6, x + 24, yy + 6);
            g2.setColor(Color.BLACK);
            g2.drawString(trajectoryData.trajectories.get(shown.get(i)).label, x + 30, yy + 10);
        }
        if (!more.isEmpty()) g2.drawString(more, x + 30, y + 5 + 16 * rows + 10);
    }

    // ================================================================
    // Color mapping
    // ================================================================

    /** Colour used for trajectory number idx on the 2D map (shared with the 3D view). */
    public Color getTrajectoryColor(int idx) { return new Color(trajColor(idx).getRGB() & 0xFFFFFF); }

    private Color trajColor(int idx) {
        if (clusters != null && showClusters && idx < clusters.assign.length && clusters.assign[idx] >= 0) {
            Color c = CLUSTER_COLORS[clusters.assign[idx] % CLUSTER_COLORS.length];
            return new Color(c.getRed(), c.getGreen(), c.getBlue(), 110);   // faded; mean paths stand out
        }
        return style.trajMultiColor ? TRAJ_COLORS[idx % TRAJ_COLORS.length] : style.trajColor;
    }

    private Color getHeatmapColor(double normalized) {
        if (normalized <= 0) return HEATMAP_COLORS[0];
        if (normalized >= 1) return HEATMAP_COLORS[HEATMAP_COLORS.length - 1];

        double pos = normalized * (HEATMAP_COLORS.length - 1);
        int idx = (int) pos;
        double frac = pos - idx;

        if (idx >= HEATMAP_COLORS.length - 1) return HEATMAP_COLORS[HEATMAP_COLORS.length - 1];

        Color c1 = HEATMAP_COLORS[idx];
        Color c2 = HEATMAP_COLORS[idx + 1];
        return new Color(
            (int)(c1.getRed() + frac * (c2.getRed() - c1.getRed())),
            (int)(c1.getGreen() + frac * (c2.getGreen() - c1.getGreen())),
            (int)(c1.getBlue() + frac * (c2.getBlue() - c1.getBlue()))
        );
    }

    // ================================================================
    // Formatting
    // ================================================================

    private static String trimNum(double v) {
        double r = Math.round(v * 10) / 10.0;
        return (r == Math.rint(r)) ? String.valueOf((long) r) : String.valueOf(r);
    }

    private String formatLon(double lon) {
        lon = TdumpParser.wrapLon(lon);
        if (lon == 0) return "0°";
        return (trimNum(Math.abs(lon)) + "°" + (lon > 0 ? "E" : "W"));
    }

    private String formatLat(double lat) {
        if (lat == 0) return "0°";
        return (trimNum(Math.abs(lat)) + "°" + (lat > 0 ? "N" : "S"));
    }

    private String formatValue(double val) {
        double a = Math.abs(val);
        String out;
        if (a == 0) return "0";
        else if (a >= 100) out = String.format(Locale.ROOT, "%.0f", val);
        else if (a >= 10) out = String.format(Locale.ROOT, "%.1f", val);
        else if (a >= 1) out = String.format(Locale.ROOT, "%.2f", val);
        else if (a >= 0.01) out = String.format(Locale.ROOT, "%.3f", val);
        else return String.format(Locale.ROOT, "%.1E", val);
        if (out.contains(".")) out = out.replaceAll("0+$", "").replaceAll("\\.$", "");
        return out;
    }

    // ================================================================
    // Mouse interaction
    // ================================================================

    private void handleMousePressed(MouseEvent e) {
        dragStartX = e.getX();
        dragStartY = e.getY();
        dragStartCenterLon = centerLon;
        dragStartCenterLat = centerLat;

        if ("Text".equals(currentTool)) {
            // Check if clicking on existing GIS object
            selectedObject = null;
            for (int i = gisObjects.size() - 1; i >= 0; i--) {
                GISObject obj = gisObjects.get(i);
                if (obj.containsPoint(e.getX(), e.getY(), this, getWidth(), getHeight())) {
                    selectedObject = obj;
                    selectedHandle = obj.getHandleAt(e.getX(), e.getY(), this, getWidth(), getHeight());
                    isDragging = true;
                    repaint();
                    return;
                }
            }
        }

        isDragging = true;
    }

    private void handleMouseDragged(MouseEvent e) {
        if (!isDragging) return;

        if (selectedObject != null && "Text".equals(currentTool)) {
            // Move GIS object
            int dx = e.getX() - dragStartX;
            int dy = e.getY() - dragStartY;
            double dLon = (double) dx / (getWidth() - ML - MR) * (viewMaxLon - viewMinLon);
            double dLat = -(double) dy / (getHeight() - MT - MB) * (viewMaxLat - viewMinLat);
            selectedObject.moveBy(dLon, dLat);
            dragStartX = e.getX();
            dragStartY = e.getY();
            repaint();
            return;
        }

        if ("Pan".equals(currentTool)) {
            int dx = e.getX() - dragStartX;
            int dy = e.getY() - dragStartY;
            double dLon = -(double) dx / (getWidth() - ML - MR) * (viewMaxLon - viewMinLon);
            double dLat = (double) dy / (getHeight() - MT - MB) * (viewMaxLat - viewMinLat);

            double lonRange = viewMaxLon - viewMinLon;
            double latRange = viewMaxLat - viewMinLat;
            centerLon = dragStartCenterLon + dLon;
            centerLat = dragStartCenterLat + dLat;
            viewMinLon = centerLon - lonRange / 2;
            viewMaxLon = centerLon + lonRange / 2;
            viewMinLat = centerLat - latRange / 2;
            viewMaxLat = centerLat + latRange / 2;
            syncRequested();
            repaint();
        }
    }

    private void handleMouseWheel(MouseWheelEvent e) {
        double factor = e.getWheelRotation() < 0 ? 0.8 : 1.25;

        // Zoom centered on mouse position
        int mx = e.getX();
        int my = e.getY();
        double mouseLon = xToLon(mx, getWidth());
        double mouseLat = yToLat(my, getHeight());

        double lonRange = (viewMaxLon - viewMinLon) * factor;
        double latRange = (viewMaxLat - viewMinLat) * factor;

        // Keep mouse position fixed
        double fracX = (double)(mx - ML) / (getWidth() - ML - MR);
        double fracY = (double)(my - MT) / (getHeight() - MT - MB);
        viewMinLon = mouseLon - fracX * lonRange;
        viewMaxLon = viewMinLon + lonRange;
        viewMaxLat = mouseLat + fracY * latRange;
        viewMinLat = viewMaxLat - latRange;
        centerLon = (viewMinLon + viewMaxLon) / 2;
        centerLat = (viewMinLat + viewMaxLat) / 2;
        syncRequested();
        repaint();
    }

    private void handleDoubleClick(MouseEvent e) {
        if ("Text".equals(currentTool) && selectedObject != null) {
            selectedObject.showPropertiesDialog(this);
            repaint();
        }
    }

    // ================================================================
    // Export
    // ================================================================

    /**
     * Export at the current on-screen layout but {@code scale} times the pixel
     * resolution (e.g. 3 = roughly 300 dpi). Lines, text and the smooth grid are
     * rendered at full resolution, not enlarged.
     */
    /** Layered SVG of the Map tab as shown on screen (Illustrator / Inkscape). Returns the Illustrator script file. */
    public File exportLayeredSvg(File f) throws java.io.IOException {
        int w = Math.max(1, getWidth()), h = Math.max(1, getHeight());
        SvgGraphics2D g = new SvgGraphics2D(w, h, "TrajectoryMap");
        GISObject keep = selectedObject;
        selectedObject = null;
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, w, h);
            paintComponent(g);
        } finally { selectedObject = keep; }
        g.write(f);
        return SvgGraphics2D.writeIllustratorScript(f);
    }

    public BufferedImage exportImageScaled(double scale) {
        int w = Math.max(1, getWidth()), h = Math.max(1, getHeight());
        BufferedImage img = new BufferedImage((int) Math.round(w * scale), (int) Math.round(h * scale),
                BufferedImage.TYPE_INT_ARGB);
        Graphics2D g2 = img.createGraphics();
        setQualityHints(g2);
        g2.setColor(Color.WHITE);
        g2.fillRect(0, 0, img.getWidth(), img.getHeight());
        g2.scale(scale, scale);
        paintComponent(g2);
        g2.dispose();
        return img;
    }

    public BufferedImage exportImage(int width, int height) {
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g2 = img.createGraphics();
        setQualityHints(g2);
        g2.setColor(Color.WHITE);
        g2.fillRect(0, 0, width, height);

        // Temporarily resize for rendering
        Dimension oldSize = getSize();
        setSize(width, height);
        paintComponent(g2);
        setSize(oldSize);

        g2.dispose();
        return img;
    }

    public void resetView() {
        viewMinLon = -180;
        viewMaxLon = 180;
        viewMinLat = -90;
        viewMaxLat = 90;
        centerLon = 0;
        centerLat = 0;
        syncRequested();
        if (trajectoryData != null) fitToData();
        repaint();
    }

    // Public coordinate accessors for GIS objects
    public int mapLonToX(double lon) { return lonToX(lon, layoutRender ? layoutW : getWidth()); }
    public int mapLatToY(double lat) { return latToY(lat, layoutRender ? layoutH : getHeight()); }
    public double mapXToLon(int x) { return xToLon(x, getWidth()); }
    public double mapYToLat(int y) { return yToLat(y, getHeight()); }

    // ================================================================
    // Emission data class
    // ================================================================

    public static class EmissionData {
        public double lat, lon, amount;
        public String name;

        public EmissionData(double lat, double lon, double amount, String name) {
            this.lat = lat;
            this.lon = lon;
            this.amount = amount;
            this.name = name;
        }
    }
}
