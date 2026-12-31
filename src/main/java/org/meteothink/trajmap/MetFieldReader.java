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

import java.io.BufferedInputStream;
import java.io.Closeable;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.*;

/**
 * Reads gridded weather data (NetCDF-3/4, GRIB-1/2, e.g. NCEP/NCAR reanalysis, ERA5, GFS)
 * through the NetCDF-Java library (ucar.nc2, cdm-core) that ships with MeteoInfo and with the portable edition.
 * The library is used by reflection, so this plugin has no build-time dependency on it.
 * Datasets are opened "enhanced": scale_factor/add_offset and missing values are applied.
 */
public class MetFieldReader implements Closeable {

    /** A variable that can be mapped: it has latitude and longitude dimensions. */
    public static class Field {
        public String name, longName, units;
        public String[] dims;
        public int[] shape;
        public int latDim = -1, lonDim = -1, levDim = -1, timeDim = -1;
        public double[] levels;          // level values (hPa when the unit is Pa)
        public String levelUnits = "";
        public double[] times;           // epoch hours (UTC); NaN when not decodable
        @Override public String toString() {
            String ln = longName != null && !longName.isEmpty() && !longName.equals(name) ? " – " + longName : "";
            return TdumpParser.plain(name + ln + (units != null && !units.isEmpty() ? " [" + units + "]" : ""));
        }
    }

    /** A 2D slice: values[lat][lon] with coordinate vectors. */
    public static class Slice {
        public double[] lat, lon;
        public double[][] v;
        public String units = "";
        public double vmin = Double.NaN, vmax = Double.NaN;

        /** Bilinear value at (lon, lat); handles 0-360 longitudes and descending latitudes. NaN outside. */
        public double at(double qlon, double qlat) {
            double lo = wrap(qlon);
            double fi = frac(lat, qlat), fj = frac(lon, lo);
            if (Double.isNaN(fi) || Double.isNaN(fj)) {
                // global grid that wraps around (e.g. 0 ... 357.5): allow the gap between last and first column
                if (!Double.isNaN(fi) && globalLon() && lon.length > 1) {
                    double last = lon[lon.length - 1], step = lon[1] - lon[0];
                    double d = lo - last;
                    if (d < 0) d += 360;
                    if (d >= 0 && d <= Math.abs(step)) return interp(fi, lon.length - 1, 0, d / Math.abs(step));
                }
                return Double.NaN;
            }
            int j0 = (int) Math.floor(fj);
            int j1 = Math.min(lon.length - 1, j0 + 1);
            return interp(fi, j0, j1, fj - j0);
        }

        private double interp(double fi, int j0, int j1, double tx) {
            int i0 = (int) Math.floor(fi), i1 = Math.min(lat.length - 1, i0 + 1);
            double ty = fi - i0;
            double a = v[i0][j0], b = v[i0][j1], c = v[i1][j0], d = v[i1][j1];
            double ws = 0, s = 0;
            double[] vals = {a, b, c, d}, wts = {(1 - ty) * (1 - tx), (1 - ty) * tx, ty * (1 - tx), ty * tx};
            for (int k = 0; k < 4; k++) if (!Double.isNaN(vals[k])) { ws += wts[k]; s += wts[k] * vals[k]; }
            return ws > 0.5 ? s / ws : Double.NaN;
        }

        boolean globalLon() {
            return lon.length > 2 && Math.abs(Math.abs(lon[lon.length - 1] - lon[0]) + Math.abs(lon[1] - lon[0]) - 360) < 1e-3;
        }

        double wrap(double q) {
            double a = Math.min(lon[0], lon[lon.length - 1]), b = Math.max(lon[0], lon[lon.length - 1]);
            while (q < a && q + 360 <= b + 1e-9) q += 360;
            while (q > b && q - 360 >= a - 1e-9) q -= 360;
            if (q < a && globalLon()) q += 360;
            return q;
        }

        /** Fractional index of q in a monotonic array (increasing or decreasing); NaN outside. */
        static double frac(double[] x, double q) {
            int n = x.length;
            if (n == 1) return Math.abs(q - x[0]) < 1e-9 ? 0 : Double.NaN;
            boolean inc = x[n - 1] > x[0];
            double lo = inc ? x[0] : x[n - 1], hi = inc ? x[n - 1] : x[0];
            if (q < lo - 1e-9 || q > hi + 1e-9) return Double.NaN;
            int a = 0, b = n - 1;
            while (b - a > 1) {
                int m = (a + b) >>> 1;
                if ((x[m] <= q) == inc) a = m; else b = m;
            }
            double d = x[b] - x[a];
            return d == 0 ? a : a + (q - x[a]) / d;
        }

        void range() {
            double a = Double.MAX_VALUE, b = -Double.MAX_VALUE;
            for (double[] r : v) for (double x : r) if (!Double.isNaN(x)) { a = Math.min(a, x); b = Math.max(b, x); }
            vmin = a; vmax = b;
        }
    }

    private final Object ds;                    // ucar.nc2.dataset.NetcdfDataset
    public final List<Field> fields = new ArrayList<>();
    public final String location;

    private MetFieldReader(Object ds, String location) {
        this.ds = ds;
        this.location = location;
    }

    /** True when the NetCDF-Java library can be found. */
    public static boolean available() {
        return cls("ucar.nc2.dataset.NetcdfDatasets") != null || cls("ucar.nc2.dataset.NetcdfDataset") != null;
    }

    /** Only data files on this computer: the library would also open web addresses, and NcML/XML files that name other files and addresses. */
    private static void checkFile(String path) throws IOException {
        File f = new File(path);
        if (!f.isFile()) throw new IOException("Cannot open " + path + ": there is no such file.");
        boolean xml = f.getName().toLowerCase(Locale.ROOT).matches(".*\\.(ncml|xml)");
        try (InputStream in = new BufferedInputStream(new FileInputStream(f))) {
            int b = in.read();
            while (b == 0xEF || b == 0xBB || b == 0xBF || b == 0xFE || b == 0xFF || b == 0 || b == ' ' || b == '\t' || b == '\r' || b == '\n') b = in.read();
            xml |= b == '<';
        }
        if (xml) throw new IOException("Cannot open " + f.getName() + ": XML and NcML files are not supported. Open the NetCDF or GRIB file itself.");
    }

    public static MetFieldReader open(String path) throws IOException {
        checkFile(path);
        Object ds;
        try {
            Class<?> c = cls("ucar.nc2.dataset.NetcdfDatasets");
            if (c != null) ds = c.getMethod("openDataset", String.class).invoke(null, path);
            else {
                c = cls("ucar.nc2.dataset.NetcdfDataset");
                if (c == null) throw new IOException("The NetCDF library (cdm-core) was not found.");
                ds = c.getMethod("openDataset", String.class).invoke(null, path);
            }
        } catch (java.lang.reflect.InvocationTargetException e) {
            Throwable t = e.getCause() != null ? e.getCause() : e;
            throw new IOException("Cannot open " + path + ": " + t.getMessage(), t);
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("Cannot open " + path + ": " + e, e);
        }
        MetFieldReader r = new MetFieldReader(ds, path);
        r.scan();
        return r;
    }

    @Override public void close() {
        try { call(ds, "close"); } catch (Exception ignored) { }
    }

    // ------------------------------------------------------------------ discovery

    private void scan() throws IOException {
        List<?> vars = (List<?>) call(ds, "getVariables");
        for (Object v : vars) {
            int rank = (Integer) call(v, "getRank");
            if (rank < 2) continue;
            Field f = new Field();
            f.name = (String) call(v, "getShortName");
            f.longName = attr(v, "long_name");
            if (f.longName == null) f.longName = (String) callOpt(v, "getDescription");
            f.units = attr(v, "units");
            if (f.units == null) f.units = (String) callOpt(v, "getUnitsString");
            f.shape = (int[]) call(v, "getShape");
            List<?> dims = (List<?>) call(v, "getDimensions");
            f.dims = new String[dims.size()];
            for (int i = 0; i < dims.size(); i++) {
                Object dn = callOpt(dims.get(i), "getShortName");
                f.dims[i] = dn == null ? "" : dn.toString();     // anonymous dimensions have no name
            }
            for (int i = 0; i < f.dims.length; i++) {
                String kind = axisKind(f.dims[i]);
                if ("lat".equals(kind) && f.latDim < 0) f.latDim = i;
                else if ("lon".equals(kind) && f.lonDim < 0) f.lonDim = i;
                else if ("time".equals(kind) && f.timeDim < 0) f.timeDim = i;
                else if ("lev".equals(kind) && f.levDim < 0) f.levDim = i;
            }
            if (f.latDim < 0 || f.lonDim < 0) continue;
            if (f.levDim < 0) {   // any other vertical coordinate (sigma, PV surface, height above ground ...)
                for (int i = 0; i < f.dims.length; i++)
                    if (i != f.latDim && i != f.lonDim && i != f.timeDim && f.shape[i] > 0 && !f.dims[i].isEmpty()) { f.levDim = i; break; }
            }
            if (f.levDim >= 0) {
                Object cv = findVar(f.dims[f.levDim]);
                f.levels = cv != null ? read1D(cv) : seq(f.shape[f.levDim]);
                f.levelUnits = cv != null && attr(cv, "units") != null ? attr(cv, "units") : "";
                if (f.levelUnits.equalsIgnoreCase("Pa")) {
                    for (int i = 0; i < f.levels.length; i++) f.levels[i] /= 100.0;
                    f.levelUnits = "hPa";
                }
            }
            if (f.timeDim >= 0) {
                Object cv = findVar(f.dims[f.timeDim]);
                double[] t = cv != null ? read1D(cv) : seq(f.shape[f.timeDim]);
                String tu = cv != null ? attr(cv, "units") : null;
                f.times = new double[t.length];
                for (int i = 0; i < t.length; i++) f.times[i] = cfTime(t[i], tu);
            }
            fields.add(f);
        }
        if (fields.isEmpty()) throw new IOException("No latitude/longitude grids found in this file.");
    }

    /** Classify a dimension by its coordinate variable (units, standard_name) or its name. */
    private String axisKind(String dim) throws IOException {
        if (dim == null || dim.isEmpty()) return "";
        Object cv = findVar(dim);
        String n = dim.toLowerCase(Locale.ROOT);
        String u = cv != null && attr(cv, "units") != null ? attr(cv, "units").toLowerCase(Locale.ROOT) : "";
        String sn = cv != null && attr(cv, "standard_name") != null ? attr(cv, "standard_name").toLowerCase(Locale.ROOT) : "";
        String axis = cv != null && attr(cv, "axis") != null ? attr(cv, "axis").toUpperCase(Locale.ROOT) : "";
        if (sn.equals("latitude") || u.matches("degrees?_?north|degrees?_?n|degree_n") || n.equals("lat") || n.equals("latitude") || n.startsWith("lat"))
            return "lat";
        if (sn.equals("longitude") || u.matches("degrees?_?east|degrees?_?e|degree_e") || n.equals("lon") || n.equals("longitude") || n.startsWith("lon"))
            return "lon";
        if (u.contains(" since ") || axis.equals("T") || n.contains("time")) return "time";
        if (axis.equals("Z") || n.contains("isobaric") || n.contains("level") || n.equals("lev") || n.contains("plev")
                || n.contains("pressure") || u.equals("pa") || u.equals("hpa") || u.equals("millibar") || u.equals("mb"))
            return "lev";
        return "";
    }

    // ------------------------------------------------------------------ reading

    /** Read the 2D lat-lon slice at the given level and time index (other extra dimensions at index 0). */
    public Slice read(Field f, int levIdx, int timeIdx) throws IOException {
        Object v = findVar(f.name);
        int rank = f.dims.length;
        int[] origin = new int[rank], shape = new int[rank];
        for (int i = 0; i < rank; i++) {
            if (i == f.latDim || i == f.lonDim) { origin[i] = 0; shape[i] = f.shape[i]; }
            else if (i == f.levDim) { origin[i] = Math.max(0, Math.min(f.shape[i] - 1, levIdx)); shape[i] = 1; }
            else if (i == f.timeDim) { origin[i] = Math.max(0, Math.min(f.shape[i] - 1, timeIdx)); shape[i] = 1; }
            else { origin[i] = 0; shape[i] = 1; }
        }
        Object arr;
        try {
            Class<?> vc = cls("ucar.nc2.Variable");
            Method m = (vc != null ? vc : v.getClass()).getMethod("read", int[].class, int[].class);
            arr = m.invoke(v, origin, shape);
        } catch (java.lang.reflect.InvocationTargetException e) {
            throw new IOException("Read failed: " + e.getCause(), e.getCause());
        } catch (Exception e) {
            throw new IOException("Read failed: " + e, e);
        }
        int ny = f.shape[f.latDim], nx = f.shape[f.lonDim];
        Slice s = new Slice();
        s.units = f.units == null ? "" : f.units;
        s.lat = read1D(findVar(f.dims[f.latDim]));
        s.lon = read1D(findVar(f.dims[f.lonDim]));
        s.v = new double[ny][nx];
        boolean latFirst = f.latDim < f.lonDim;
        for (int i = 0; i < ny; i++)
            for (int j = 0; j < nx; j++) {
                int k = latFirst ? i * nx + j : j * ny + i;
                double x = getDouble(arr, k);
                s.v[i][j] = Double.isInfinite(x) || Math.abs(x) > 9.0e36 ? Double.NaN : x;
            }
        s.range();
        return s;
    }

    /** Index of the level closest to a value (e.g. 850 hPa); 0 if no levels. */
    public static int nearestLevel(Field f, double want) {
        if (f.levels == null) return 0;
        int best = 0;
        for (int i = 1; i < f.levels.length; i++)
            if (Math.abs(f.levels[i] - want) < Math.abs(f.levels[best] - want)) best = i;
        return best;
    }

    // ------------------------------------------------------------------ CF time

    /** Convert a CF time value ("hours since 1800-01-01 00:00:0.0", "Hour since 2010-12-14T00:00:00Z") to epoch hours. */
    static double cfTime(double v, String units) {
        if (units == null || !units.toLowerCase(Locale.ROOT).contains(" since ")) return Double.NaN;
        String[] p = units.trim().split("(?i)\\s+since\\s+", 2);
        String u = p[0].trim().toLowerCase(Locale.ROOT);
        double mult = u.startsWith("d") ? 24 : u.startsWith("h") ? 1 : u.startsWith("mi") ? 1.0 / 60
                : u.startsWith("s") ? 1.0 / 3600 : u.startsWith("w") ? 168 : Double.NaN;
        if (Double.isNaN(mult)) return Double.NaN;
        String[] q = p[1].trim().split("[^0-9.]+");
        List<Double> n = new ArrayList<>();
        for (String x : q) if (!x.isEmpty()) try { n.add(Double.parseDouble(x)); } catch (NumberFormatException ignored) { }
        if (n.size() < 3) return Double.NaN;
        try {
            int y = (int) (double) n.get(0);
            LocalDateTime base = LocalDateTime.of(Math.max(1, y), (int) (double) n.get(1), (int) (double) n.get(2),
                    n.size() > 3 ? (int) (double) n.get(3) : 0, n.size() > 4 ? (int) (double) n.get(4) : 0);
            return base.toEpochSecond(ZoneOffset.UTC) / 3600.0 + v * mult;
        } catch (Exception e) {
            return Double.NaN;
        }
    }

    /** Readable time; climatologies with year 0001 are shown without the year. */
    public static String timeLabel(double eh) {
        if (Double.isNaN(eh)) return "";
        LocalDateTime d = LocalDateTime.ofEpochSecond(Math.round(eh * 3600), 0, ZoneOffset.UTC);
        String pat = d.getYear() <= 1 ? "dd MMM HH:mm 'UTC'" : "yyyy-MM-dd HH:mm 'UTC'";
        return d.format(java.time.format.DateTimeFormatter.ofPattern(pat, Locale.ENGLISH));
    }

    // ------------------------------------------------------------------ reflection helpers

    private Object findVar(String name) throws IOException {
        return callOpt(ds, "findVariable", name);
    }

    private double[] read1D(Object v) throws IOException {
        if (v == null) return new double[0];
        Object arr = call(v, "read");
        long n = (Long) call(arr, "getSize");
        double[] out = new double[(int) n];
        for (int i = 0; i < n; i++) out[i] = getDouble(arr, i);
        return out;
    }

    private static Method GET_DOUBLE;

    private static double getDouble(Object arr, int i) throws IOException {
        try {
            if (GET_DOUBLE == null) {
                Class<?> ac = cls("ucar.ma2.Array");
                GET_DOUBLE = (ac != null ? ac : arr.getClass()).getMethod("getDouble", int.class);
            }
            return (Double) GET_DOUBLE.invoke(arr, i);
        } catch (Exception e) {
            throw new IOException("Cannot read value: " + e, e);
        }
    }

    private static String attr(Object v, String name) throws IOException {
        Object a = callOpt(v, "findAttribute", name);
        if (a == null) a = callOpt(v, "findAttributeIgnoreCase", name);
        if (a == null) return null;
        Object s = callOpt(a, "getStringValue");
        if (s != null) return s.toString();
        Object n = callOpt(a, "getNumericValue");
        return n != null ? n.toString() : null;
    }

    private static double[] seq(int n) {
        double[] s = new double[n];
        for (int i = 0; i < n; i++) s[i] = i;
        return s;
    }

    private static Class<?> cls(String name) {
        for (ClassLoader cl : new ClassLoader[]{MetFieldReader.class.getClassLoader(),
                Thread.currentThread().getContextClassLoader(), ClassLoader.getSystemClassLoader()}) {
            if (cl == null) continue;
            try { return Class.forName(name, true, cl); } catch (Throwable ignored) { }
        }
        return null;
    }

    private static Object call(Object o, String m, Object... args) throws IOException {
        try {
            Method mm = find(o.getClass(), m, args);
            if (mm == null) throw new NoSuchMethodException(o.getClass().getName() + "." + m);
            return mm.invoke(o, args);
        } catch (java.lang.reflect.InvocationTargetException e) {
            Throwable t = e.getCause() != null ? e.getCause() : e;
            throw new IOException(t.getMessage(), t);
        } catch (Exception e) {
            throw new IOException(e.toString(), e);
        }
    }

    private static Object callOpt(Object o, String m, Object... args) {
        try {
            Method mm = find(o.getClass(), m, args);
            return mm == null ? null : mm.invoke(o, args);
        } catch (Exception e) {
            return null;
        }
    }

    private static Method find(Class<?> c, String name, Object[] args) {
        // walk up to a public class/interface declaring the method, so invoke() is always allowed
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            if (!java.lang.reflect.Modifier.isPublic(k.getModifiers())) continue;
            Method m = match(k, name, args);
            if (m != null) return m;
        }
        return match(c, name, args);
    }

    private static Method match(Class<?> c, String name, Object[] args) {
        for (Method m : c.getMethods()) {
            if (!m.getName().equals(name) || m.getParameterCount() != args.length) continue;
            Class<?>[] p = m.getParameterTypes();
            boolean ok = true;
            for (int i = 0; i < p.length; i++)
                if (args[i] != null && !box(p[i]).isInstance(args[i])) { ok = false; break; }
            if (ok) { try { m.setAccessible(true); } catch (Exception ignored) { } return m; }
        }
        return null;
    }

    private static Class<?> box(Class<?> c) {
        if (!c.isPrimitive()) return c;
        if (c == int.class) return Integer.class;
        if (c == long.class) return Long.class;
        if (c == double.class) return Double.class;
        if (c == boolean.class) return Boolean.class;
        return c;
    }
}
