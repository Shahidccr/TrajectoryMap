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

import java.io.*;
import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Writes a grid analysis result to files other software can open:
 * CSV (cell centres), ESRI ASCII grid (.asc + .prj), GeoTIFF (32-bit float, WGS84)
 * and a polygon shapefile of the cells (.shp/.shx/.dbf/.prj).
 * Empty cells are written as -9999 (raster) or left out (CSV, shapefile).
 */
public class GridExport {

    public static final double NODATA = -9999;
    static final String WGS84_WKT = "GEOGCS[\"GCS_WGS_1984\",DATUM[\"D_WGS_1984\",SPHEROID[\"WGS_1984\",6378137.0,298.257223563]],"
            + "PRIMEM[\"Greenwich\",0.0],UNIT[\"Degree\",0.0174532925199433]]";

    private static boolean has(GridAnalysis.GridResult g, int r, int c) {
        double v = g.values[r][c];
        return !Double.isNaN(v) && v > 0;
    }

    // ------------------------------------------------------------------ CSV

    public static void csv(GridAnalysis.GridResult g, File f) throws IOException {
        boolean sig = g.pValue != null;
        try (PrintWriter w = new PrintWriter(new OutputStreamWriter(new FileOutputStream(f), StandardCharsets.UTF_8))) {
            w.println("lon,lat,lon_min,lon_max,lat_min,lat_max,row,col," + g.method.label.toLowerCase(Locale.ROOT)
                    + (sig ? ",p_value,significant" : ""));
            GridAnalysis.GridConfig c = g.config;
            for (int r = 0; r < c.nRows; r++)
                for (int k = 0; k < c.nCols; k++) {
                    if (!has(g, r, k)) continue;
                    double lon = g.getCellLon(k), lat = g.getCellLat(r);
                    w.print(String.format(Locale.ROOT, "%.4f,%.4f,%.4f,%.4f,%.4f,%.4f,%d,%d,%.6g",
                            lon, lat, lon - c.cellSize / 2, lon + c.cellSize / 2, lat - c.cellSize / 2, lat + c.cellSize / 2,
                            r, k, g.values[r][k]));
                    if (sig) w.print(String.format(Locale.ROOT, ",%.4f,%d", g.pValue[r][k], g.significant[r][k] ? 1 : 0));
                    w.println();
                }
        }
    }

    // ------------------------------------------------------------------ ESRI ASCII grid

    public static void asciiGrid(GridAnalysis.GridResult g, File f) throws IOException {
        GridAnalysis.GridConfig c = g.config;
        try (PrintWriter w = new PrintWriter(new OutputStreamWriter(new FileOutputStream(f), StandardCharsets.US_ASCII))) {
            w.println("ncols " + c.nCols);
            w.println("nrows " + c.nRows);
            w.println(String.format(Locale.ROOT, "xllcorner %.6f", c.minLon));
            w.println(String.format(Locale.ROOT, "yllcorner %.6f", c.maxLat - c.nRows * c.cellSize));
            w.println(String.format(Locale.ROOT, "cellsize %.6f", c.cellSize));
            w.println("NODATA_value -9999");
            for (int r = 0; r < c.nRows; r++) {
                StringBuilder sb = new StringBuilder();
                for (int k = 0; k < c.nCols; k++) {
                    if (k > 0) sb.append(' ');
                    sb.append(has(g, r, k) ? String.format(Locale.ROOT, "%.6g", g.values[r][k]) : "-9999");
                }
                w.println(sb);
            }
        }
        writePrj(f);
    }

    // ------------------------------------------------------------------ GeoTIFF

    /** Single-band float32 GeoTIFF in WGS84 (EPSG:4326), pixel-is-area, nodata -9999. */
    public static void geoTiff(GridAnalysis.GridResult g, File f) throws IOException {
        GridAnalysis.GridConfig c = g.config;
        int W = c.nCols, H = c.nRows;
        byte[] nodata = "-9999\0".getBytes(StandardCharsets.US_ASCII);
        double[] scale = {c.cellSize, c.cellSize, 0};
        double[] tie = {0, 0, 0, c.minLon, c.maxLat, 0};
        short[] geokeys = {1, 1, 0, 3,  1024, 0, 1, 2,  1025, 0, 1, 1,  2048, 0, 1, 4326};

        int nTags = 15;
        int ifdOff = 8;
        int ifdSize = 2 + nTags * 12 + 4;
        int extra = ifdOff + ifdSize;                 // out-of-line tag data follows the IFD
        int scaleOff = extra;              extra += 8 * scale.length;
        int tieOff = extra;                extra += 8 * tie.length;
        int keysOff = extra;               extra += 2 * geokeys.length;
        int ndOff = extra;                 extra += nodata.length;
        if (extra % 2 == 1) extra++;
        int dataOff = extra;
        int dataLen = W * H * 4;

        ByteBuffer b = ByteBuffer.allocate(dataOff + dataLen).order(ByteOrder.LITTLE_ENDIAN);
        b.put((byte) 'I').put((byte) 'I').putShort((short) 42).putInt(ifdOff);
        ((Buffer) b).position(ifdOff);                // cast: ByteBuffer.position differs between Java 8 and 9+
        b.putShort((short) nTags);                    // tags in ascending order
        tag(b, 256, 4, 1, W);                         // ImageWidth
        tag(b, 257, 4, 1, H);                         // ImageLength
        tag(b, 258, 3, 1, 32);                        // BitsPerSample
        tag(b, 259, 3, 1, 1);                         // Compression: none
        tag(b, 262, 3, 1, 1);                         // Photometric: black is zero
        tag(b, 273, 4, 1, dataOff);                   // StripOffsets
        tag(b, 277, 3, 1, 1);                         // SamplesPerPixel
        tag(b, 278, 4, 1, H);                         // RowsPerStrip
        tag(b, 279, 4, 1, dataLen);                   // StripByteCounts
        tag(b, 284, 3, 1, 1);                         // PlanarConfiguration
        tag(b, 339, 3, 1, 3);                         // SampleFormat: IEEE float
        tag(b, 33550, 12, scale.length, scaleOff);    // ModelPixelScaleTag
        tag(b, 33922, 12, tie.length, tieOff);        // ModelTiepointTag
        tag(b, 34735, 3, geokeys.length, keysOff);    // GeoKeyDirectoryTag (WGS84, pixel is area)
        tag(b, 42113, 2, nodata.length, ndOff);       // GDAL_NODATA = -9999
        b.putInt(0);                                  // no next IFD
        ((Buffer) b).position(scaleOff); for (double d : scale) b.putDouble(d);
        ((Buffer) b).position(tieOff); for (double d : tie) b.putDouble(d);
        ((Buffer) b).position(keysOff); for (short s : geokeys) b.putShort(s);
        ((Buffer) b).position(ndOff); b.put(nodata);
        ((Buffer) b).position(dataOff);
        for (int r = 0; r < H; r++)
            for (int k = 0; k < W; k++) b.putFloat(has(g, r, k) ? (float) g.values[r][k] : (float) NODATA);
        try (OutputStream o = new BufferedOutputStream(new FileOutputStream(f))) { o.write(b.array()); }
    }

    private static void tag(ByteBuffer b, int id, int type, int count, int value) {
        b.putShort((short) id).putShort((short) type).putInt(count);
        if (type == 3 && count == 1) { b.putShort((short) value).putShort((short) 0); }
        else b.putInt(value);
    }

    // ------------------------------------------------------------------ polygon shapefile

    public static void shapefile(GridAnalysis.GridResult g, File shp) throws IOException {
        String base = shp.getPath().replaceAll("(?i)\\.shp$", "");
        GridAnalysis.GridConfig c = g.config;
        List<int[]> cells = new ArrayList<>();
        for (int r = 0; r < c.nRows; r++) for (int k = 0; k < c.nCols; k++) if (has(g, r, k)) cells.add(new int[]{r, k});
        boolean sig = g.pValue != null;

        int recContent = 4 + 32 + 4 + 4 + 4 + 5 * 16;     // polygon, 1 part, 5 points = 128 bytes
        int shpLen = 100 + cells.size() * (8 + recContent);
        int shxLen = 100 + cells.size() * 8;
        double[] bb = {c.minLon, c.maxLat - c.nRows * c.cellSize, c.minLon + c.nCols * c.cellSize, c.maxLat};
        ByteBuffer s = ByteBuffer.allocate(shpLen), x = ByteBuffer.allocate(shxLen);
        header(s, shpLen, bb);
        header(x, shxLen, bb);
        int off = 100;
        int id = 1;
        for (int[] cell : cells) {
            double x0 = c.minLon + cell[1] * c.cellSize, x1 = x0 + c.cellSize;
            double y1 = c.maxLat - cell[0] * c.cellSize, y0 = y1 - c.cellSize;
            s.order(ByteOrder.BIG_ENDIAN).putInt(id++).putInt(recContent / 2);
            s.order(ByteOrder.LITTLE_ENDIAN).putInt(5).putDouble(x0).putDouble(y0).putDouble(x1).putDouble(y1)
             .putInt(1).putInt(5).putInt(0);
            // clockwise ring (outer ring in shapefile convention)
            double[][] ring = {{x0, y0}, {x0, y1}, {x1, y1}, {x1, y0}, {x0, y0}};
            for (double[] p : ring) s.putDouble(p[0]).putDouble(p[1]);
            x.order(ByteOrder.BIG_ENDIAN).putInt(off / 2).putInt(recContent / 2);
            off += 8 + recContent;
        }
        write(new File(base + ".shp"), s.array());
        write(new File(base + ".shx"), x.array());

        // dBASE III table
        String vname = fieldName(g.method.label);
        List<String[]> fields = new ArrayList<>(Arrays.asList(
                new String[]{"ID", "N", "10", "0"}, new String[]{"LON", "N", "12", "4"}, new String[]{"LAT", "N", "12", "4"},
                new String[]{"ROW", "N", "6", "0"}, new String[]{"COL", "N", "6", "0"}, new String[]{vname, "N", "19", "8"}));
        if (sig) { fields.add(new String[]{"P_VALUE", "N", "10", "6"}); fields.add(new String[]{"SIGNIF", "N", "2", "0"}); }
        int recLen = 1;
        for (String[] fd : fields) recLen += Integer.parseInt(fd[2]);
        int hdrLen = 32 + 32 * fields.size() + 1;
        ByteBuffer d = ByteBuffer.allocate(hdrLen + recLen * cells.size() + 1).order(ByteOrder.LITTLE_ENDIAN);
        Calendar now = Calendar.getInstance();
        d.put((byte) 3).put((byte) (now.get(Calendar.YEAR) - 1900)).put((byte) (now.get(Calendar.MONTH) + 1))
         .put((byte) now.get(Calendar.DAY_OF_MONTH)).putInt(cells.size()).putShort((short) hdrLen).putShort((short) recLen);
        ((Buffer) d).position(32);
        for (String[] fd : fields) {
            byte[] nm = Arrays.copyOf(fd[0].getBytes(StandardCharsets.US_ASCII), 11);
            d.put(nm).put((byte) fd[1].charAt(0)).putInt(0).put((byte) Integer.parseInt(fd[2]))
             .put((byte) Integer.parseInt(fd[3])).put(new byte[14]);
        }
        d.put((byte) 0x0D);
        int i = 1;
        for (int[] cell : cells) {
            d.put((byte) ' ');
            List<Double> vals = new ArrayList<>(Arrays.asList((double) i++, g.getCellLon(cell[1]), g.getCellLat(cell[0]),
                    (double) cell[0], (double) cell[1], g.values[cell[0]][cell[1]]));
            if (sig) { vals.add(g.pValue[cell[0]][cell[1]]); vals.add(g.significant[cell[0]][cell[1]] ? 1.0 : 0.0); }
            for (int k = 0; k < fields.size(); k++) {
                int len = Integer.parseInt(fields.get(k)[2]), dec = Integer.parseInt(fields.get(k)[3]);
                String v = String.format(Locale.ROOT, "%" + len + "." + dec + "f", vals.get(k));
                if (v.length() > len) v = v.substring(0, len);
                d.put(v.getBytes(StandardCharsets.US_ASCII));
            }
        }
        d.put((byte) 0x1A);
        write(new File(base + ".dbf"), d.array());
        writePrj(new File(base + ".shp"));
    }

    private static String fieldName(String label) {
        String n = label.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9_]", "_");
        return n.length() > 10 ? n.substring(0, 10) : n;
    }

    private static void header(ByteBuffer b, int len, double[] bb) {
        b.order(ByteOrder.BIG_ENDIAN).putInt(9994).put(new byte[20]).putInt(len / 2);
        b.order(ByteOrder.LITTLE_ENDIAN).putInt(1000).putInt(5)
         .putDouble(bb[0]).putDouble(bb[1]).putDouble(bb[2]).putDouble(bb[3])
         .putDouble(0).putDouble(0).putDouble(0).putDouble(0);
    }

    private static void write(File f, byte[] data) throws IOException {
        try (OutputStream o = new BufferedOutputStream(new FileOutputStream(f))) { o.write(data); }
    }

    static void writePrj(File dataFile) throws IOException {
        String base = dataFile.getPath().replaceAll("\\.[^.\\\\/]+$", "");
        try (Writer w = new OutputStreamWriter(new FileOutputStream(base + ".prj"), StandardCharsets.US_ASCII)) {
            w.write(WGS84_WKT);
        }
    }

    // ------------------------------------------------------------------ settings record

    public static void settings(File dataFile, GridAnalysis.GridResult g, GridSettings gs, TdumpParser.TdumpData data,
                                double[] conc, String trajSource, String used) throws IOException {
        String base = dataFile.getPath().replaceAll("\\.[^.\\\\/]+$", "");
        GridAnalysis.GridConfig c = g.config;
        GridAnalysis.WeightConfig w = GridAnalysis.weight;
        int nConc = 0;
        if (conc != null) for (double v : conc) if (!Double.isNaN(v)) nConc++;
        try (PrintWriter p = new PrintWriter(new OutputStreamWriter(new FileOutputStream(base + "_settings.txt"), StandardCharsets.UTF_8))) {
            p.println("TrajectoryMap analysis settings");
            p.println("Exported: " + new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).format(new Date()));
            p.println();
            p.println("Method: " + g.label);
            p.println("Trajectories: " + (data != null ? data.trajectories.size() : 0) + (trajSource != null ? " (" + trajSource + ")" : ""));
            if (used != null) p.println("Trajectories used: " + used);
            if (conc != null) p.println("Trajectories with concentration: " + nConc);
            p.println(String.format(Locale.ROOT, "Grid: %.4f deg cells, %d cols x %d rows, lon %.4f to %.4f, lat %.4f to %.4f",
                    c.cellSize, c.nCols, c.nRows, c.minLon, c.minLon + c.nCols * c.cellSize, c.maxLat - c.nRows * c.cellSize, c.maxLat));
            p.println("Grid extent: " + (gs.autoExtent ? "automatic, margin " + gs.margin + " deg" : "fixed")
                    + (gs.autoExtent && gs.centerOnReceptor ? ", cell centred on receptor" : ""));
            p.println("Counting: " + (gs.countAlongLines ? "every cell crossed by trajectory lines (time-weighted)"
                    : "trajectory endpoints (hourly points)"));
            p.println("Weight function: " + (w.enabled ? String.format(Locale.ROOT,
                    "on; n>=%.2f*navg W=%.2f, n>=%.2f*navg W=%.2f, n>=%.2f*navg W=%.2f, else W=%.2f",
                    w.t1, w.w1, w.t2, w.w2, w.t3, w.w3, w.w4) : "off") + (w.minCount > 0 ? "; cells with n<" + w.minCount + " hidden" : ""));
            if (g.method == GridAnalysis.Method.PSCF && conc != null) {
                p.println("PSCF criterion: " + (gs.pscfUsePercentile ? gs.pscfPercentile + "th percentile" : "fixed value")
                        + String.format(Locale.ROOT, " = %.4f", gs.pscfThreshold(conc)));
            }
            if (g.pValue != null) {
                p.println("Significance: permutation test, " + g.permutations + " permutations, alpha = " + g.alpha
                        + " (one-sided, p = (b+1)/(n+1))");
            }
            p.println(String.format(Locale.ROOT, "Value range: %.6g to %.6g", g.minValue, g.maxValue));
            p.println("Empty cells: -9999 in rasters, omitted in CSV and shapefile. Coordinates: WGS84 (EPSG:4326).");
        }
    }
}
