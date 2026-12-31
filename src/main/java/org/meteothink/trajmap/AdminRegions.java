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
import java.util.*;
import java.util.zip.GZIPInputStream;

/**
 * Country (worldwide, 1:50m) and state / province names (1:10m, cut to 25-125E / 15S-60N and simplified to about 2 km)
 * at a point, from Natural Earth polygons. Public domain data.
 */
public final class AdminRegions {

    private static final class Poly {
        final String name, country;
        final float[] x, y;
        final float minX, maxX, minY, maxY;
        Poly(String name, String country, float[] x, float[] y) {
            this.name = name; this.country = country; this.x = x; this.y = y;
            float a = Float.MAX_VALUE, b = -Float.MAX_VALUE, c = Float.MAX_VALUE, d = -Float.MAX_VALUE;
            for (int i = 0; i < x.length; i++) { a = Math.min(a, x[i]); b = Math.max(b, x[i]); c = Math.min(c, y[i]); d = Math.max(d, y[i]); }
            minX = a; maxX = b; minY = c; maxY = d;
        }
        boolean contains(double px, double py) {
            if (px < minX || px > maxX || py < minY || py > maxY) return false;
            boolean in = false;
            for (int i = 0, j = x.length - 1; i < x.length; j = i++)
                if ((y[i] > py) != (y[j] > py) && px < (x[j] - x[i]) * (py - y[i]) / (y[j] - y[i]) + x[i]) in = !in;
            return in;
        }
    }

    private static final double W = -180, S = -90, E = 180, N = 90;
    private static List<Poly> countries, states;
    private static List<Integer>[] cGrid, sGrid;      // 1-degree cells -> polygon indices
    private static final int NX = (int) (E - W), NY = (int) (N - S);

    private AdminRegions() { }

    static {
        countries = read("countries_50m.txt.gz");      // smallest first, so that Lesotho is found before South Africa
        states = read("admin_south_asia.txt.gz");
        cGrid = index(countries);
        sGrid = index(states);
    }

    private static List<Poly> read(String name) {
        List<Poly> list = new ArrayList<>();
        try (InputStream raw = AdminRegions.class.getResourceAsStream(name);
             BufferedReader r = new BufferedReader(new InputStreamReader(new GZIPInputStream(raw), "UTF-8"))) {
            String line;
            while ((line = r.readLine()) != null) {
                String[] p = line.split("\\|", 4);
                if (p.length < 4) continue;
                String[] pts = p[3].trim().split(" ");
                float[] xs = new float[pts.length], ys = new float[pts.length];
                for (int i = 0; i < pts.length; i++) {
                    int c = pts[i].indexOf(',');
                    xs[i] = Float.parseFloat(pts[i].substring(0, c));
                    ys[i] = Float.parseFloat(pts[i].substring(c + 1));
                }
                list.add(new Poly(p[1], p[0].equals("C") ? p[1] : p[2], xs, ys));
            }
        } catch (Exception e) {
            // without the data, names are simply not available
        }
        return list;
    }

    @SuppressWarnings("unchecked")
    private static List<Integer>[] index(List<Poly> list) {
        List<Integer>[] g = new List[NX * NY];
        for (int i = 0; i < list.size(); i++) {
            Poly p = list.get(i);
            int x0 = Math.max(0, (int) Math.floor(p.minX - W)), x1 = Math.min(NX - 1, (int) Math.floor(p.maxX - W));
            int y0 = Math.max(0, (int) Math.floor(p.minY - S)), y1 = Math.min(NY - 1, (int) Math.floor(p.maxY - S));
            for (int yy = y0; yy <= y1; yy++)
                for (int xx = x0; xx <= x1; xx++) {
                    int k = yy * NX + xx;
                    if (g[k] == null) g[k] = new ArrayList<>(2);
                    g[k].add(i);
                }
        }
        return g;
    }

    private static Poly find(List<Poly> list, List<Integer>[] grid, double lat, double lon) {
        if (lon < W || lon >= E || lat < S || lat >= N) return null;
        List<Integer> cand = grid[(int) (lat - S) * NX + (int) (lon - W)];
        if (cand == null) return null;
        for (int i : cand) if (list.get(i).contains(lon, lat)) return list.get(i);
        return null;
    }

    /** Country at the point, or null over the sea. */
    public static String country(double lat, double lon) {
        lon = TdumpParser.wrapLon(lon);
        Poly p = find(countries, cGrid, lat, lon);
        if (p != null) return p.name;
        Poly s = find(states, sGrid, lat, lon);   // small islands and coasts missing at 1:50m
        return s != null ? s.country : null;
    }

    /** State / province / division at the point, or null. */
    public static String state(double lat, double lon) {
        lon = TdumpParser.wrapLon(lon);
        Poly p = find(states, sGrid, lat, lon);
        return p != null ? p.name : null;
    }

    /** Seas as boxes {south, north, west, east}; the first that fits counts. */
    private static final String[] SEA_NAMES = {"Andaman Sea", "Bay of Bengal", "Persian Gulf", "Arabian Sea", "Red Sea", "Black Sea", "Caspian Sea",
            "Mediterranean Sea", "Mediterranean Sea", "Baltic Sea", "North Sea", "South China Sea", "Gulf of Aden", "Indian Ocean", "Indian Ocean",
            "Atlantic Ocean", "Atlantic Ocean", "Atlantic Ocean", "Pacific Ocean", "Pacific Ocean", "Pacific Ocean", "Pacific Ocean", "Pacific Ocean"};
    private static final double[][] SEA_BOXES = {{5, 17, 95, 99}, {5, 23, 79, 95}, {23.5, 30.5, 47.5, 56.5}, {5, 26, 50, 78}, {12.5, 30, 32, 43.5}, {41, 47.3, 27.5, 42},
            {36, 47.5, 46, 55.5}, {30, 41, -5.6, 36.3}, {41, 46, 0, 27.5}, {53.5, 63, 10.5, 30.5}, {51, 61, -2, 10.5}, {0, 25, 99, 121}, {10, 15.5, 43.5, 51.3}, {-60, 10, 40, 99},
            {-60, -9, 20, 115}, {-60, 5, -50, 20}, {5, 65, -60, 15}, {22, 45, -80, -60}, {-60, 55, 150, 180}, {-60, 55, -180, -100}, {-55, 7, -100, -70}, {0, 30, 127, 150},
            {30, 43, 142, 150}};

    /** Name of the sea for points not on land (approximate boxes). */
    public static String sea(double lat, double lon) {
        lon = TdumpParser.wrapLon(lon);
        for (int i = 0; i < SEA_BOXES.length; i++) {
            double[] b = SEA_BOXES[i];
            if (lat >= b[0] && lat <= b[1] && lon >= b[2] && lon <= b[3]) return SEA_NAMES[i];
        }
        return "sea";
    }
}
