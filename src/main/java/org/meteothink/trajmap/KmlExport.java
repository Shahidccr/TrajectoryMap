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
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Google Earth export (KML, or KMZ = zipped KML with pictures).
 * <ul>
 *   <li>Trajectories as 3D lines (height above ground, as HYSPLIT gives it) or draped on the ground,
 *       in sub-folders per cluster when clusters exist; click a line for date, height and concentration.</li>
 *   <li>Cluster mean paths with "C1 45%" labels.</li>
 *   <li>Grid result (PSCF, CWT, ...) as coloured cell polygons with value and p-value on click; in KMZ also
 *       as a smooth picture draped on the ground with a colour-bar overlay (same look as the map).</li>
 *   <li>Receptor and emission sources as points.</li>
 * </ul>
 */
public class KmlExport {

    public static class Options {
        public boolean trajectories = true, clusters = true, grid = true, gridPolygons = true, receptor = true,
                emission = true, height3d = true, extrude = false, timeStamps = false;
        public double lineWidth = 1.5;
    }

    private static final int CLASSES = 64;

    public static void write(File f, boolean kmz, MapPanel mp, double[] conc, Options o) throws IOException {
        TdumpParser.TdumpData data = mp.getTrajectoryData();
        GridAnalysis.GridResult g = mp.getGridResult();
        TrajectoryCluster.Result cl = mp.getClusters();
        MapStyle style = mp.getStyle();
        boolean doGrid = o.grid && g != null;
        boolean overlay = kmz && doGrid;
        TrajectoryFilter filter = mp.getTrajectoryFilter();
        int nShown = 0;
        if (data != null) for (TdumpParser.Trajectory t : data.trajectories) if (filter.accepts(t)) nShown++;

        StringBuilder k = new StringBuilder(1 << 20);
        k.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<kml xmlns=\"http://www.opengis.net/kml/2.2\">\n<Document>\n");
        k.append("<name>").append(esc(stripExt(f.getName()))).append("</name>\n<open>1</open>\n");
        k.append("<description><![CDATA[Exported from the MeteoInfo TrajectoryMap plugin.<br>")
                .append(data != null ? nShown + " trajectories" : "no trajectories")
                .append(filter.active() ? " (" + esc(filter.toString()) + ")" : "")
                .append(doGrid ? "<br>Grid result: " + esc(g.label) + String.format(Locale.ROOT, " (%.3g deg cells)", g.config.cellSize) : "")
                .append("<br>Heights are metres above ground level.]]></description>\n");

        // camera
        double vLat = mp.getStationLat(), vLon = mp.getStationLon();
        if (Double.isNaN(vLat) && data != null && !data.trajectories.isEmpty()) {
            vLat = data.trajectories.get(0).startLat; vLon = data.trajectories.get(0).startLon;
        }
        if (!Double.isNaN(vLat))
            k.append(String.format(Locale.ROOT, "<LookAt><longitude>%.5f</longitude><latitude>%.5f</latitude><altitude>0</altitude>"
                    + "<range>4500000</range><tilt>%d</tilt><heading>0</heading></LookAt>\n", vLon, vLat, o.height3d ? 35 : 0));

        // ---------------------------------------------------------------- styles
        k.append("<Style id=\"receptor\"><IconStyle><color>ff00ffff</color><scale>1.3</scale><Icon><href>"
                + "http://maps.google.com/mapfiles/kml/shapes/star.png</href></Icon></IconStyle>"
                + "<LabelStyle><scale>1.0</scale></LabelStyle></Style>\n");
        k.append("<Style id=\"emission\"><IconStyle><color>ff0000ff</color><scale>0.8</scale><Icon><href>"
                + "http://maps.google.com/mapfiles/kml/shapes/placemark_circle.png</href></Icon></IconStyle>"
                + "<LabelStyle><scale>0</scale></LabelStyle></Style>\n");
        k.append("<Style id=\"label\"><IconStyle><scale>0</scale></IconStyle><LabelStyle><scale>1.1</scale></LabelStyle></Style>\n");
        if (doGrid && o.gridPolygons) {
            for (int i = 0; i < CLASSES; i++) {
                String col = kml(style.gridColor(i / (double) (CLASSES - 1)), style.gridAlpha);
                k.append("<Style id=\"g").append(i).append("\"><LineStyle><width>0</width></LineStyle><PolyStyle><color>")
                        .append(col).append("</color><outline>0</outline></PolyStyle></Style>\n");
                k.append("<Style id=\"g").append(i).append("s\"><LineStyle><color>ff000000</color><width>1.5</width></LineStyle>"
                        + "<PolyStyle><color>").append(col).append("</color><outline>1</outline></PolyStyle></Style>\n");
            }
        }

        // ---------------------------------------------------------------- receptor + sources
        if (o.receptor && !Double.isNaN(mp.getStationLat())) {
            String nm = mp.getStationName() == null || mp.getStationName().isEmpty() ? "Receptor" : mp.getStationName();
            k.append("<Placemark><name>").append(esc(nm)).append("</name><styleUrl>#receptor</styleUrl>")
                    .append(String.format(Locale.ROOT, "<description>%.4f N, %.4f E</description><Point><coordinates>%.5f,%.5f,0</coordinates></Point></Placemark>\n",
                            mp.getStationLat(), mp.getStationLon(), mp.getStationLon(), mp.getStationLat()));
        }
        List<MapPanel.EmissionData> em = mp.getEmissionData();
        if (o.emission && em != null && !em.isEmpty() && mp.isShowEmission()) {
            k.append("<Folder><name>Emission sources (").append(em.size()).append(")</name>\n");
            for (MapPanel.EmissionData e : em) {
                k.append("<Placemark><name>").append(esc(e.name == null ? "" : e.name)).append("</name><styleUrl>#emission</styleUrl>")
                        .append(String.format(Locale.ROOT, "<description>Emission: %.6g</description><Point><coordinates>%.5f,%.5f,0</coordinates></Point></Placemark>\n",
                                e.amount, e.lon, e.lat));
            }
            k.append("</Folder>\n");
        }

        // ---------------------------------------------------------------- grid
        if (doGrid) {
            GridAnalysis.GridConfig c = g.config;
            double lo = mp.rangeMin(), hi = mp.rangeMax(), span = hi - lo == 0 ? 1 : hi - lo;
            double west = c.minLon, east = c.minLon + c.nCols * c.cellSize, north = c.maxLat, south = c.maxLat - c.nRows * c.cellSize;
            if (overlay) {
                k.append("<GroundOverlay><name>").append(esc(g.label)).append(" (shaded)</name><drawOrder>1</drawOrder>")
                        .append("<Icon><href>files/grid.png</href></Icon>")
                        .append(String.format(Locale.ROOT, "<LatLonBox><north>%.6f</north><south>%.6f</south><east>%.6f</east><west>%.6f</west></LatLonBox>",
                                north + c.cellSize, south - c.cellSize, east + c.cellSize, west - c.cellSize))
                        .append("</GroundOverlay>\n");
                k.append("<ScreenOverlay><name>Colour bar</name><Icon><href>files/legend.png</href></Icon>"
                        + "<overlayXY x=\"1\" y=\"0.5\" xunits=\"fraction\" yunits=\"fraction\"/>"
                        + "<screenXY x=\"0.985\" y=\"0.5\" xunits=\"fraction\" yunits=\"fraction\"/>"
                        + "<size x=\"0\" y=\"0\" xunits=\"pixels\" yunits=\"pixels\"/></ScreenOverlay>\n");
            }
            if (o.gridPolygons) {
                int n = 0;
                StringBuilder cells = new StringBuilder();
                for (int r = 0; r < c.nRows; r++)
                    for (int q = 0; q < c.nCols; q++) {
                        double v = g.values[r][q];
                        if (Double.isNaN(v) || v <= 0) continue;
                        n++;
                        double norm = mp.normValue(v);
                        boolean sig = g.significant != null && g.significant[r][q];
                        double x0 = TdumpParser.wrapLon(c.minLon + (q + .5) * c.cellSize) - c.cellSize / 2, x1 = x0 + c.cellSize, y1 = c.maxLat - r * c.cellSize, y0 = y1 - c.cellSize;
                        cells.append("<Placemark><name>").append(fmt(v)).append("</name><styleUrl>#g")
                                .append((int) Math.round(norm * (CLASSES - 1))).append(sig ? "s" : "").append("</styleUrl>")
                                .append(String.format(Locale.ROOT, "<description><![CDATA[%s = %s<br>Cell centre %.4f N, %.4f E",
                                        esc(g.label), fmt(v), g.getCellLat(r), TdumpParser.wrapLon(g.getCellLon(q))));
                        if (g.pValue != null) cells.append(String.format(Locale.ROOT, "<br>p = %.4f%s", g.pValue[r][q], sig ? " (significant)" : ""));
                        cells.append("]]></description><Polygon><tessellate>1</tessellate><outerBoundaryIs><LinearRing><coordinates>")
                                .append(String.format(Locale.ROOT, "%.6f,%.6f,0 %.6f,%.6f,0 %.6f,%.6f,0 %.6f,%.6f,0 %.6f,%.6f,0",
                                        x0, y0, x1, y0, x1, y1, x0, y1, x0, y0))
                                .append("</coordinates></LinearRing></outerBoundaryIs></Polygon></Placemark>\n");
                    }
                k.append("<Folder><name>").append(esc(g.label)).append(" cells (").append(n).append(", click for values)</name>")
                        .append("<visibility>").append(overlay ? 0 : 1).append("</visibility>\n");
                if (overlay) k.append(cells.toString().replace("<Placemark>", "<Placemark><visibility>0</visibility>"));
                else k.append(cells);
                k.append("</Folder>\n");
            }
        }

        // ---------------------------------------------------------------- trajectories
        String alt = o.height3d ? "<altitudeMode>relativeToGround</altitudeMode>" + (o.extrude ? "<extrude>1</extrude>" : "")
                : "<altitudeMode>clampToGround</altitudeMode>";
        if (o.trajectories && data != null && !data.trajectories.isEmpty()) {
            List<TdumpParser.Trajectory> ts = data.trajectories;
            boolean byCluster = cl != null && cl.assign != null && cl.assign.length == ts.size();
            k.append("<Folder><name>Trajectories (").append(nShown).append(")</name>\n");
            int groups = byCluster ? cl.k + 1 : 1;
            for (int grp = 0; grp < groups; grp++) {
                if (byCluster) {
                    int cnt = 0;
                    for (int i = 0; i < ts.size(); i++) {
                        int a = cl.assign[i];
                        if (filter.accepts(ts.get(i)) && ((grp < cl.k && a == grp) || (grp == cl.k && a < 0))) cnt++;
                    }
                    if (cnt == 0) continue;
                    k.append("<Folder><name>").append(grp < cl.k ? "Cluster " + (grp + 1) : "Not clustered")
                            .append(" (").append(cnt).append(")</name>\n");
                }
                for (int i = 0; i < ts.size(); i++) {
                    if (byCluster && !((grp < cl.k && cl.assign[i] == grp) || (grp == cl.k && cl.assign[i] < 0))) continue;
                    TdumpParser.Trajectory t = ts.get(i);
                    if (t.points.size() < 2 || !filter.accepts(t)) continue;
                    String start = String.format(Locale.ROOT, "%04d-%02d-%02d %02d:00", TdumpParser.fullYear(t.startYear),
                            t.startMonth, t.startDay, t.startHour);
                    k.append("<Placemark><name>").append(start).append(" UTC</name>");
                    if (o.timeStamps)
                        k.append(String.format(Locale.ROOT, "<TimeStamp><when>%04d-%02d-%02dT%02d:00:00Z</when></TimeStamp>",
                                TdumpParser.fullYear(t.startYear), t.startMonth, t.startDay, t.startHour));
                    StringBuilder desc = new StringBuilder();
                    desc.append("Start: ").append(start).append(" UTC<br>");
                    desc.append(String.format(Locale.ROOT, "Start point: %.3f N, %.3f E, %.0f m AGL<br>", t.startLat, t.startLon, t.startAlt));
                    TdumpParser.TrajectoryPoint last = t.points.get(t.points.size() - 1);
                    desc.append(String.format(Locale.ROOT, "Duration: %.0f h, %d points<br>", Math.abs(last.age), t.points.size()));
                    if (byCluster && cl.assign[i] >= 0) desc.append("Cluster: ").append(cl.assign[i] + 1).append("<br>");
                    if (conc != null && i < conc.length && !Double.isNaN(conc[i]) && conc[i] > -999)
                        desc.append("Concentration: ").append(fmt(conc[i])).append("<br>");
                    for (Map.Entry<String, Double> e : t.attributes.entrySet())
                        desc.append(esc(e.getKey())).append(": ").append(fmt(e.getValue())).append("<br>");
                    k.append("<description><![CDATA[").append(desc).append("]]></description>");
                    k.append("<Style><LineStyle><color>").append(kml(mp.getTrajectoryColor(i), 1)).append("</color><width>")
                            .append(o.lineWidth).append("</width></LineStyle><PolyStyle><color>")
                            .append(kml(mp.getTrajectoryColor(i), 0.25)).append("</color></PolyStyle></Style>");
                    k.append("<LineString><tessellate>1</tessellate>").append(alt).append("<coordinates>");
                    for (TdumpParser.TrajectoryPoint p : t.points)
                        k.append(String.format(Locale.ROOT, "%.4f,%.4f,%.0f ", TdumpParser.wrapLon(p.lon), p.lat, Math.max(0, p.alt)));
                    k.append("</coordinates></LineString></Placemark>\n");
                }
                if (byCluster) k.append("</Folder>\n");
            }
            k.append("</Folder>\n");
        }

        // ---------------------------------------------------------------- cluster means
        if (o.clusters && cl != null && cl.meanLon != null) {
            int total = 0;
            for (int c : cl.count) total += c;
            k.append("<Folder><name>Cluster mean paths (").append(cl.k).append(")</name>\n");
            for (int c = 0; c < cl.k; c++) {
                Color col = MapPanel.CLUSTER_COLORS[c % MapPanel.CLUSTER_COLORS.length];
                double pct = total > 0 ? 100.0 * cl.count[c] / total : 0;
                String nm = String.format(Locale.ROOT, "C%d %.0f%%", c + 1, pct);
                k.append("<Placemark><name>").append(nm).append("</name>")
                        .append(String.format(Locale.ROOT, "<description>Cluster %d: %d trajectories (%.1f%%)</description>", c + 1, cl.count[c], pct))
                        .append("<Style><LineStyle><color>").append(kml(col, 1)).append("</color><width>5</width></LineStyle></Style>")
                        .append("<LineString><tessellate>1</tessellate>").append(o.height3d ? "<altitudeMode>relativeToGround</altitudeMode>"
                                : "<altitudeMode>clampToGround</altitudeMode>").append("<coordinates>");
                double[] lo = cl.meanLon[c], la = cl.meanLat[c], al = cl.meanAlt != null ? cl.meanAlt[c] : null;
                for (int j = 0; j < lo.length; j++)
                    k.append(String.format(Locale.ROOT, "%.4f,%.4f,%.0f ", TdumpParser.wrapLon(lo[j]), la[j], al != null ? Math.max(0, al[j]) : 0));
                k.append("</coordinates></LineString></Placemark>\n");
                int e = lo.length - 1;
                k.append("<Placemark><name>").append(nm).append("</name><styleUrl>#label</styleUrl>")
                        .append(String.format(Locale.ROOT, "<Point><coordinates>%.4f,%.4f,0</coordinates></Point></Placemark>\n", TdumpParser.wrapLon(lo[e]), la[e]));
            }
            k.append("</Folder>\n");
        }

        k.append("</Document>\n</kml>\n");
        byte[] kmlBytes = k.toString().getBytes(StandardCharsets.UTF_8);

        if (!kmz) {
            try (OutputStream os = new FileOutputStream(f)) { os.write(kmlBytes); }
            return;
        }
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(f))) {
            z.putNextEntry(new ZipEntry("doc.kml"));
            z.write(kmlBytes);
            z.closeEntry();
            if (overlay) {
                z.putNextEntry(new ZipEntry("files/grid.png"));
                ImageIO.write(gridImage(mp, g, style), "png", z);
                z.closeEntry();
                z.putNextEntry(new ZipEntry("files/legend.png"));
                ImageIO.write(legendImage(mp, g, style), "png", z);
                z.closeEntry();
            }
        }
    }

    /** Grid picture covering the grid plus one cell on each side (so smooth edges fade out). */
    private static BufferedImage gridImage(MapPanel mp, GridAnalysis.GridResult g, MapStyle style) {
        GridAnalysis.GridConfig c = g.config;
        int cols = c.nCols + 2, rows = c.nRows + 2;
        int ppc = (int) Math.max(4, Math.min(24, 3000.0 / Math.max(cols, rows)));
        int iw = cols * ppc, ih = rows * ppc;
        double west = c.minLon - c.cellSize, north = c.maxLat + c.cellSize;
        if (style.smoothGrid)
            return mp.renderGridImage(west, west + cols * c.cellSize, north - rows * c.cellSize, north, iw, ih);
        BufferedImage img = new BufferedImage(iw, ih, BufferedImage.TYPE_INT_ARGB);
        double lo = mp.rangeMin(), hi = mp.rangeMax(), span = hi - lo == 0 ? 1 : hi - lo;
        int a = Math.round(style.gridAlpha * 255);
        for (int r = 0; r < c.nRows; r++)
            for (int q = 0; q < c.nCols; q++) {
                double v = g.values[r][q];
                if (Double.isNaN(v) || v <= 0) continue;
                int rgb = (a << 24) | (style.gridColor(mp.normValue(v)).getRGB() & 0xFFFFFF);
                for (int y = (r + 1) * ppc; y < (r + 2) * ppc; y++)
                    for (int x = (q + 1) * ppc; x < (q + 2) * ppc; x++) img.setRGB(x, y, rgb);
            }
        return img;
    }

    private static BufferedImage legendImage(MapPanel mp, GridAnalysis.GridResult g, MapStyle style) {
        int W = 120, H = 300, bx = 14, by = 34, bw = 22, bh = H - by - 16;
        BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
        Graphics2D q = img.createGraphics();
        q.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        q.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        q.setColor(new Color(255, 255, 255, 225));
        q.fillRoundRect(0, 0, W - 1, H - 1, 10, 10);
        q.setColor(Color.BLACK);
        q.setFont(new Font(Fonts.FAMILY, Font.BOLD, 13));
        q.drawString(g.label, bx, 22);
        for (int i = 0; i < bh; i++) {
            q.setColor(style.gridColor(1.0 - i / (double) bh));
            q.fillRect(bx, by + i, bw, 1);
        }
        q.setColor(Color.BLACK);
        q.drawRect(bx, by, bw, bh);
        q.setFont(new Font(Fonts.FAMILY, Font.PLAIN, 11));
        double lo = mp.rangeMin(), hi = mp.rangeMax();
        int nl = (style.classes > 1 && style.classes <= 12) ? style.classes : 5;
        for (int i = 0; i <= nl; i++) {
            double fr = i / (double) nl;
            int y = by + (int) Math.round(fr * bh);
            q.drawLine(bx + bw, y, bx + bw + 3, y);
            q.drawString(fmt(mp.valueAtFrac(1 - fr)), bx + bw + 6, y + 4);
        }
        q.dispose();
        return img;
    }

    // ---------------------------------------------------------------- helpers

    /** KML colour: aabbggrr. */
    static String kml(Color c, double alpha) {
        int a = (int) Math.round(Math.max(0, Math.min(1, alpha)) * 255);
        return String.format(Locale.ROOT, "%02x%02x%02x%02x", a, c.getBlue(), c.getGreen(), c.getRed());
    }

    static String fmt(double v) {
        if (v == 0) return "0";
        double a = Math.abs(v);
        if (a >= 1000) return String.format(Locale.ROOT, "%.0f", v);
        if (a >= 10) return String.format(Locale.ROOT, "%.1f", v);
        if (a >= 0.01) return String.format(Locale.ROOT, "%.3f", v);
        return String.format(Locale.ROOT, "%.3g", v);
    }

    static String esc(String s) {
        return s.replaceAll("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F\\uFFFE\\uFFFF]", "").replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static String stripExt(String n) {
        int i = n.lastIndexOf('.');
        return i > 0 ? n.substring(0, i) : n;
    }
}
