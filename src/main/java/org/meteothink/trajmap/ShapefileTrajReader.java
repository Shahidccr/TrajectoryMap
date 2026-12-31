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
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.Charset;
import java.util.*;

/**
 * Reads trajectory polyline shapefiles as written by MeteoInfoMap / TrajStat
 * ("Convert to Line" / TGS to shapefile): one PolyLine, PolyLineZ or PolyLineM
 * record per trajectory, Z = height, M = pressure, and a .dbf table with
 * ID, Date, Year, Month, Day, Hour, Height plus optional data fields (e.g. PM10, Cluster).
 * No external libraries are needed.
 */
public class ShapefileTrajReader {

    public static TdumpParser.TdumpData read(File shp) throws IOException {
        String base = shp.getPath().replaceAll("(?i)\\.(shp|dbf|shx)$", "");
        File shpFile = sibling(base, ".shp");
        File dbfFile = sibling(base, ".dbf");
        if (shpFile == null) throw new IOException("Shapefile not found: " + base + ".shp");

        List<double[][]> geoms = readShp(shpFile);   // per record: [x[], y[], z[], m[]]
        List<Map<String, String>> rows = dbfFile != null ? readDbf(dbfFile) : new ArrayList<>();
        List<String> fieldNames = rows.isEmpty() ? new ArrayList<>() : new ArrayList<>(rows.get(0).keySet());

        TdumpParser.TdumpData data = new TdumpParser.TdumpData();
        data.direction = "BACKWARD";
        boolean hasM = false;
        for (double[][] g : geoms) if (g != null && g[3] != null) { hasM = true; break; }
        if (hasM) data.diagnosticNames.add("PRESSURE");

        // numeric attribute fields that are not date/ID/height bookkeeping -> candidate concentration data
        Set<String> skip = new HashSet<>(Arrays.asList("ID", "DATE", "YEAR", "MONTH", "DAY", "HOUR", "HEIGHT", "CLUSTER", "CLUSTER_ID", "TRAJ", "TRAJ_ID"));
        for (String f : fieldNames) {
            if (skip.contains(f.toUpperCase(Locale.ROOT))) continue;
            boolean numeric = false;
            for (Map<String, String> r : rows) {
                String v = r.get(f);
                if (v == null || v.isEmpty()) continue;
                try { Double.parseDouble(v); numeric = true; } catch (NumberFormatException e) { numeric = false; break; }
            }
            if (numeric) data.attributeNames.add(f);
        }

        int id = 1;
        for (int i = 0; i < geoms.size(); i++) {
            double[][] g = geoms.get(i);
            if (g == null || g[0].length == 0) continue;
            Map<String, String> rec = i < rows.size() ? rows.get(i) : Collections.emptyMap();
            TdumpParser.Trajectory t = new TdumpParser.Trajectory();
            t.id = id;
            int[] st = startTime(rec);
            if (st != null) { t.startYear = st[0]; t.startMonth = st[1]; t.startDay = st[2]; t.startHour = st[3]; }
            double[] x = g[0], y = g[1], z = g[2], m = g[3];
            for (int k = 0; k < x.length; k++) {
                TdumpParser.TrajectoryPoint p = new TdumpParser.TrajectoryPoint();
                p.trajId = id;
                p.lon = x[k];
                p.lat = y[k];
                p.alt = z != null ? z[k] : 0;
                p.age = -k;                       // TrajStat writes hourly points from the receptor outward
                if (m != null && m[k] > -1e38) p.diagnostics.put("PRESSURE", m[k]);
                t.points.add(p);
            }
            TdumpParser.TrajectoryPoint p0 = t.points.get(0);
            t.startLat = p0.lat;
            t.startLon = p0.lon;
            double h = num(rec.get(findKey(rec, "Height")));
            t.startAlt = !Double.isNaN(h) ? h : p0.alt;
            for (String a : data.attributeNames) {
                double v = num(rec.get(a));
                if (!Double.isNaN(v)) t.attributes.put(a, v);
            }
            t.label = String.format(Locale.ROOT, "%d: %04d/%02d/%02d %02dh", id, t.startYear, t.startMonth, t.startDay, t.startHour);
            data.trajectories.add(t);
            id++;
        }
        if (data.trajectories.isEmpty()) throw new IOException("No polyline trajectories found in " + shpFile.getName());
        return data;
    }

    private static int[] startTime(Map<String, String> rec) {
        double y = num(rec.get(findKey(rec, "Year"))), mo = num(rec.get(findKey(rec, "Month"))),
               d = num(rec.get(findKey(rec, "Day"))), h = num(rec.get(findKey(rec, "Hour")));
        if (!Double.isNaN(y) && !Double.isNaN(mo) && !Double.isNaN(d)) {
            return new int[]{(int) y, (int) mo, (int) d, Double.isNaN(h) ? 0 : (int) h};
        }
        String date = rec.get(findKey(rec, "Date"));
        if (date != null && date.matches("\\d{8}")) {
            return new int[]{Integer.parseInt(date.substring(0, 4)), Integer.parseInt(date.substring(4, 6)),
                    Integer.parseInt(date.substring(6, 8)), Double.isNaN(h) ? 0 : (int) h};
        }
        return null;
    }

    private static String findKey(Map<String, String> rec, String name) {
        for (String k : rec.keySet()) if (k.equalsIgnoreCase(name)) return k;
        return null;
    }

    private static double num(String s) {
        if (s == null) return Double.NaN;
        try { return Double.parseDouble(s.trim()); } catch (NumberFormatException e) { return Double.NaN; }
    }

    private static File sibling(String base, String ext) {
        for (String e : new String[]{ext, ext.toUpperCase(Locale.ROOT)}) {
            File f = new File(base + e);
            if (f.exists()) return f;
        }
        return null;
    }

    // ------------------------------------------------------------------ .shp

    private static IOException damaged(File f) { return new IOException(f.getName() + " is damaged: its lengths do not fit the size of the file."); }

    private static List<double[][]> readShp(File f) throws IOException {
        byte[] all = readAll(f);
        if (all.length < 100) throw damaged(f);
        ByteBuffer bb = ByteBuffer.wrap(all);
        bb.order(ByteOrder.BIG_ENDIAN);
        if (bb.getInt(0) != 9994) throw new IOException("Not a shapefile: " + f.getName());
        bb.order(ByteOrder.LITTLE_ENDIAN);
        int shapeType = bb.getInt(32);
        if (shapeType != 3 && shapeType != 13 && shapeType != 23) {
            throw new IOException("Shapefile must contain polylines (trajectories); found shape type " + shapeType);
        }
        List<double[][]> out = new ArrayList<>();
        int pos = 100;
        while (pos + 8 <= all.length) {
            bb.order(ByteOrder.BIG_ENDIAN);
            int contentLen = bb.getInt(pos + 4) * 2;
            int rs = pos + 8;
            if (contentLen < 4) throw damaged(f);
            if ((long) rs + contentLen > all.length) break;
            pos = rs + contentLen;
            bb.order(ByteOrder.LITTLE_ENDIAN);
            int type = bb.getInt(rs);
            if (type == 0) { out.add(null); continue; }
            if (contentLen < 44) throw damaged(f);
            int numParts = bb.getInt(rs + 36);
            int numPoints = bb.getInt(rs + 40);
            if (numParts < 0 || numPoints < 0 || 44 + 4L * numParts + (type == 13 ? 24L : 16L) * numPoints + (type == 13 ? 16 : 0) > contentLen) throw damaged(f);
            int pts = rs + 44 + 4 * numParts;
            double[] x = new double[numPoints], y = new double[numPoints];
            for (int i = 0; i < numPoints; i++) {
                x[i] = bb.getDouble(pts + 16 * i);
                y[i] = bb.getDouble(pts + 16 * i + 8);
                TdumpParser.checkPosition(y[i], x[i]);
            }
            int after = pts + 16 * numPoints;
            double[] z = null, m = null;
            if (type == 13) {
                z = new double[numPoints];
                for (int i = 0; i < numPoints; i++) z[i] = bb.getDouble(after + 16 + 8 * i);
                after += 16 + 8 * numPoints;
            }
            if ((type == 13 || type == 23) && after + 16 + 8 * numPoints <= rs + contentLen) {
                m = new double[numPoints];
                for (int i = 0; i < numPoints; i++) m[i] = bb.getDouble(after + 16 + 8 * i);
            }
            out.add(new double[][]{x, y, z, m});
        }
        return out;
    }

    // ------------------------------------------------------------------ .dbf

    private static List<Map<String, String>> readDbf(File f) throws IOException {
        byte[] all = readAll(f);
        if (all.length < 32) throw damaged(f);
        ByteBuffer bb = ByteBuffer.wrap(all).order(ByteOrder.LITTLE_ENDIAN);
        int nRec = bb.getInt(4);
        int headerLen = bb.getShort(8) & 0xFFFF;
        int recLen = bb.getShort(10) & 0xFFFF;
        List<String> names = new ArrayList<>();
        List<Integer> lens = new ArrayList<>();
        int width = 1;
        if (headerLen > all.length || recLen < 1) throw damaged(f);
        for (int p = 32; p + 32 <= headerLen && all[p] != 0x0D; p += 32) {
            int e = 0;
            while (e < 11 && all[p + e] != 0) e++;
            names.add(TdumpParser.plain(new String(all, p, e, "ISO-8859-1").trim()));
            lens.add(all[p + 16] & 0xFF);
            width += all[p + 16] & 0xFF;
        }
        if (width > recLen) throw damaged(f);
        Charset cs = Charset.forName("ISO-8859-1");
        List<Map<String, String>> rows = new ArrayList<>();
        for (int r = 0; r < nRec; r++) {
            if (headerLen + (r + 1L) * recLen > all.length) break;
            int p = headerLen + r * recLen;
            Map<String, String> row = new LinkedHashMap<>();
            int q = p + 1;                              // skip deletion flag
            for (int k = 0; k < names.size(); k++) {
                row.put(names.get(k), new String(all, q, lens.get(k), cs).trim());
                q += lens.get(k);
            }
            rows.add(row);                              // keep deleted rows too, to stay aligned with .shp
        }
        return rows;
    }

    private static byte[] readAll(File f) throws IOException {
        try (InputStream in = new BufferedInputStream(new FileInputStream(f))) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream((int) Math.max(1024, f.length()));
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            return bo.toByteArray();
        }
    }
}
