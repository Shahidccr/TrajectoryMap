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
import java.nio.file.Files;
import java.util.*;

/**
 * Reader for HYSPLIT binary concentration files (cdump): Fortran unformatted sequential records,
 * big-endian (little-endian is detected too), packed (only non-zero cells) or full grids.
 * <pre>
 * rec 1 : char*4 met model, int year, month, day, hour, forecast hour, n starting locations, packing flag
 * rec 2+: per location: int year, month, day, hour, real lat, lon, height, int minute
 * rec   : int nlat, nlon, real dlat, dlon, lat1, lon1   (lower-left grid point)
 * rec   : int nlev, int heights[nlev]
 * rec   : int npol, char*4 ids[npol]
 * then per sampling period:
 * rec   : sample start  int year, month, day, hour, minute, forecast
 * rec   : sample stop   int year, month, day, hour, minute, forecast
 * rec   : per pollutant and level: char*4 id, int level, then (packed) int n, n x (int*2 i, int*2 j, real c)
 *                                                           or (full)  real c[nlat][nlon]
 * </pre>
 */
public class CdumpReader {

    public static class Period {
        public int[] start, stop;              // year(4 digits), month, day, hour, minute, forecast
        /** key "POLLUTANT|levelIndex" -> concentrations [lat index j][lon index i] (null = all zero) */
        public final Map<String, float[][]> grids = new LinkedHashMap<>();
        public String label() {
            return String.format(Locale.ROOT, "%04d-%02d-%02d %02dh to %04d-%02d-%02d %02dh", start[0], start[1], start[2], start[3],
                    stop[0], stop[1], stop[2], stop[3]);
        }
    }

    public static class Cdump {
        public File file;
        public String metModel;
        public int[] runStart;                 // year, month, day, hour of the release (first starting location)
        public int[] metStart;                 // year, month, day, hour of the meteorological data
        public final List<double[]> sources = new ArrayList<>();   // lat, lon, height
        public int nlat, nlon;
        public double dlat, dlon, lat1, lon1;
        public int[] levels;
        public String[] pollutants;
        public boolean packed;
        public final List<Period> periods = new ArrayList<>();
        /** true when the sampling runs backward in time (stop before start). */
        public boolean backward() {
            if (periods.isEmpty()) return false;
            Period p = periods.get(0);
            return key(p.stop) < key(p.start);
        }
        static long key(int[] t) { return (((t[0] * 100L + t[1]) * 100 + t[2]) * 100 + t[3]) * 100 + (t.length > 4 ? t[4] : 0); }
    }

    private static int fullYear(int y) { return y < 100 ? (y < 50 ? 2000 + y : 1900 + y) : y; }

    /** Quick check: does the file start like a cdump (first record of 28-40 bytes with model id)? */
    public static boolean looksLikeCdump(File f) {
        if (f.length() < 40) return false;
        try (DataInputStream in = new DataInputStream(new FileInputStream(f))) {
            byte[] b = new byte[40];
            in.readFully(b);
            ByteBuffer bb = ByteBuffer.wrap(b);
            int n = bb.getInt(0);
            if (n < 28 || n > 40) {
                n = bb.order(ByteOrder.LITTLE_ENDIAN).getInt(0);
                if (n < 28 || n > 40) return false;
            }
            for (int i = 4; i < 8; i++) if (b[i] < 32 || b[i] > 126) return false;   // model id is text
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    public static Cdump read(File f) throws IOException {
        try { return parse(f); }
        catch (IndexOutOfBoundsException | java.nio.BufferUnderflowException e) { throw new IOException(f.getName() + ": " + CUT, e); }
        catch (OutOfMemoryError e) { throw new IOException(f.getName() + ": the grid needs more memory than the program has", e); }
    }

    private static final String CUT = "incomplete cdump file (the HYSPLIT run or the copy stopped early)";

    private static Cdump parse(File f) throws IOException {
        byte[] all = Files.readAllBytes(f.toPath());
        if (all.length < 40) throw new IOException(f.getName() + ": empty file");
        ByteBuffer bb = ByteBuffer.wrap(all);
        int first = bb.getInt(0);
        if (first < 28 || first > 40) bb.order(ByteOrder.LITTLE_ENDIAN);
        List<ByteBuffer> recs = new ArrayList<>();
        int pos = 0;
        while (pos + 4 <= all.length) {
            int n = bb.getInt(pos);
            if (n < 0 || pos + 8L + n > all.length)
                throw new IOException(f.getName() + ": " + (pos > 0 && n >= 0 ? CUT : "not a HYSPLIT cdump file"));
            ByteBuffer r = ByteBuffer.wrap(all, pos + 4, n).slice().order(bb.order());
            recs.add(r);
            pos += 8 + n;
        }
        int ri = 0;
        Cdump c = new Cdump();
        c.file = f;
        ByteBuffer r = recs.get(ri++);
        c.metModel = text(r, 0, 4).trim();
        c.metStart = new int[]{fullYear(r.getInt(4)), r.getInt(8), r.getInt(12), r.getInt(16)};
        c.runStart = c.metStart;
        int nloc = r.getInt(24);
        c.packed = r.limit() >= 32 && r.getInt(28) == 1;
        for (int k = 0; k < nloc; k++) {
            r = recs.get(ri++);
            c.sources.add(new double[]{r.getFloat(16), r.getFloat(20), r.getFloat(24)});
            if (k == 0) c.runStart = new int[]{fullYear(r.getInt(0)), r.getInt(4), r.getInt(8), r.getInt(12)};
        }
        r = recs.get(ri++);
        c.nlat = r.getInt(0); c.nlon = r.getInt(4);
        c.dlat = r.getFloat(8); c.dlon = r.getFloat(12);
        c.lat1 = r.getFloat(16); c.lon1 = r.getFloat(20);
        String damaged = f.getName() + ": damaged cdump file, the size of its grid is not possible";
        // grid points are numbered with 2-byte integers in a cdump
        if (c.nlat < 1 || c.nlon < 1 || c.nlat > Short.MAX_VALUE || c.nlon > Short.MAX_VALUE || !(Math.abs(c.lat1) <= 90) || !(Math.abs(c.lon1) <= 360)
                || !(c.dlat > 0 && c.dlat * (c.nlat - 1) <= 181) || !(c.dlon > 0 && c.dlon * (c.nlon - 1) <= 361)) throw new IOException(damaged);
        r = recs.get(ri++);
        int nlev = r.getInt(0);
        if (nlev < 0 || 4 + 4L * nlev > r.limit()) throw new IOException(damaged);
        c.levels = new int[nlev];
        for (int k = 0; k < nlev; k++) c.levels[k] = r.getInt(4 + 4 * k);
        r = recs.get(ri++);
        int npol = r.getInt(0);
        if (npol < 0 || 4 + 4L * npol > r.limit()) throw new IOException(damaged);
        c.pollutants = new String[npol];
        for (int k = 0; k < npol; k++) c.pollutants[k] = text(r, 4 + 4 * k, 4).trim();
        while (ri + 2 <= recs.size()) {
            Period p = new Period();
            r = recs.get(ri++);
            p.start = new int[]{fullYear(r.getInt(0)), r.getInt(4), r.getInt(8), r.getInt(12), r.getInt(16), r.getInt(20)};
            r = recs.get(ri++);
            p.stop = new int[]{fullYear(r.getInt(0)), r.getInt(4), r.getInt(8), r.getInt(12), r.getInt(16), r.getInt(20)};
            for (int pl = 0; pl < npol * nlev && ri < recs.size(); pl++) {
                r = recs.get(ri++);
                String id = text(r, 0, 4).trim();
                int lev = r.getInt(4);
                int li = 0;
                for (int k = 0; k < nlev; k++) if (c.levels[k] == lev) li = k;
                float[][] g = null;
                if (c.packed) {
                    int n = r.getInt(8);
                    if (n > 0) g = new float[c.nlat][c.nlon];
                    for (int k = 0; k < n; k++) {
                        int o = 12 + 8 * k;
                        int i = r.getShort(o), j = r.getShort(o + 2);
                        float v = r.getFloat(o + 4);
                        if (i >= 1 && i <= c.nlon && j >= 1 && j <= c.nlat) g[j - 1][i - 1] = v;
                    }
                } else {
                    g = new float[c.nlat][c.nlon];
                    int o = 8;
                    for (int j = 0; j < c.nlat; j++)
                        for (int i = 0; i < c.nlon; i++) { g[j][i] = r.getFloat(o); o += 4; }
                }
                p.grids.put(id + "|" + li, g);
            }
            c.periods.add(p);
        }
        return c;
    }

    private static String text(ByteBuffer r, int off, int len) {
        byte[] b = new byte[len];
        for (int i = 0; i < len; i++) b[i] = r.get(off + i);
        return new String(b, java.nio.charset.StandardCharsets.US_ASCII);
    }
}
