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

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.List;

/** File output for the study: figures (PNG, PDF, SVG), tables (CSV, HTML), derived data and GIS layers. */
public class StudyExport {

    final StudyEngine e;
    final StudyFigures figs;
    final StudyTables tabs;

    public StudyExport(StudyEngine e) { this.e = e; figs = new StudyFigures(e); tabs = new StudyTables(e); }

    // ------------------------------------------------------------------ figures

    public void png(int fig, File f, double dpi) throws IOException {
        double s = dpi / 72.0;
        int w = (int) Math.round(StudyFigures.WIDTH * s), h = (int) Math.round(figs.height(fig) * s);
        BufferedImage im = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = im.createGraphics();
        g.scale(s, s);
        figs.draw(g, fig);
        g.dispose();
        javax.imageio.ImageIO.write(im, "png", f);
    }

    /** Layered SVG (one layer per map item / panel element) plus the Illustrator script. */
    public File svg(int fig, File f) throws IOException {
        SvgGraphics2D g = new SvgGraphics2D(StudyFigures.WIDTH, figs.height(fig), figs.title(fig));
        figs.draw(g, fig);
        g.write(f);
        return SvgGraphics2D.writeIllustratorScript(f);
    }

    /** Vector PDF / EPS / EMF through the bundled FreeHEP library. */
    public void vector(int fig, File f, String fmt) throws Exception {
        String cls = fmt.equals("pdf") ? "org.freehep.graphicsio.pdf.PDFGraphics2D"
                : fmt.equals("eps") ? "org.freehep.graphicsio.ps.EPSGraphics2D" : "org.freehep.graphicsio.emf.EMFGraphics2D";
        String pre = fmt.equals("eps") ? "org.freehep.graphicsio.ps.PSGraphics2D." : cls + ".";
        Class<?> c = LayoutPanel.loadClass(cls);
        if (c == null) throw new Exception("The FreeHEP export library was not found (needed for " + fmt.toUpperCase(Locale.ROOT) + ").");
        Dimension d = new Dimension((int) Math.round(StudyFigures.WIDTH), figs.height(fig));
        Object vg = c.getConstructor(File.class, Dimension.class).newInstance(f, d);
        Class<?> up = LayoutPanel.loadClass("org.freehep.graphicsbase.util.UserProperties");
        Object p = up.getConstructor().newInstance();
        if (!fmt.equals("emf")) {
            up.getMethod("setProperty", String.class, String.class).invoke(p, pre + "PageSize", pre + "Custom PageSize");
            up.getMethod("setProperty", String.class, Dimension.class).invoke(p, pre + "Custom PageSize", d);
            up.getMethod("setProperty", String.class, Insets.class).invoke(p, pre + "PageMargins", new Insets(0, 0, 0, 0));
            up.getMethod("setProperty", String.class, boolean.class).invoke(p, pre + "FitToPage", false);
        }
        if (fmt.equals("pdf")) up.getMethod("setProperty", String.class, boolean.class).invoke(p, pre + "EmbedFonts", true);
        c.getMethod("setProperties", Properties.class).invoke(vg, p);
        c.getMethod("startExport").invoke(vg);
        figs.draw((Graphics2D) vg, fig);
        c.getMethod("endExport").invoke(vg);
    }

    // ------------------------------------------------------------------ everything

    /** What an earlier export or other work has in the folder under the names used by {@link #all}. */
    static List<File> existing(File dir) {
        List<File> l = new ArrayList<>();
        for (String s : new String[]{"README.txt", "Key_numbers.txt", "Key_numbers.html", "Study-Tables.xlsx", "Study-Data.xlsx", "figures", "tables", "data", "GIS", "source"}) {
            File f = new File(dir, s);
            String[] in = f.list();
            if (f.isFile() || in != null && in.length > 0) l.add(f);
        }
        return l;
    }

    /** Writes figures/, tables/, data/, GIS/ and the key numbers into the folder. Returns a short report. */
    public String all(File dir, double dpi, java.util.function.Consumer<String> progress) throws Exception {
        File fd = new File(dir, "figures"), td = new File(dir, "tables"), dd = new File(dir, "data"), gd = new File(dir, "GIS");
        for (File x : new File[]{fd, td, dd, gd}) x.mkdirs();
        int nf = 0, nt = 0;
        List<String> warn = new ArrayList<>();
        for (int i = 0; i < StudyFigures.FILES.length; i++) {
            if (!figs.available(i)) continue;
            if (progress != null) progress.accept("Figure " + StudyFigures.FILES[i]);
            png(i, new File(fd, StudyFigures.FILES[i] + ".png"), dpi);
            svg(i, new File(fd, StudyFigures.FILES[i] + ".svg"));
            try { vector(i, new File(fd, StudyFigures.FILES[i] + ".pdf"), "pdf"); }
            catch (Throwable t) { if (warn.isEmpty()) warn.add("PDF figures skipped: " + t.getMessage()); }
            nf++;
        }
        StringBuilder book = new StringBuilder("<html><head><meta charset='utf-8'><title>Tables</title></head><body style='font-family:\"Times New Roman\",serif'>");
        for (StudyTables.Table t : tabs.all()) {
            write(new File(td, t.id + ".csv"), t.csv());
            write(new File(td, t.id + ".html"), t.html(true));
            book.append(t.html(false)).append("<br>");
            nt++;
        }
        write(new File(td, "all_tables.html"), book.append("</body></html>").toString());
        write(new File(dir, "Key_numbers.txt"), tabs.summaryText());
        write(new File(dir, "Key_numbers.html"), tabs.summaryHtml());
        if (progress != null) progress.accept("Derived data");
        data(dd);
        if (progress != null) progress.accept("GIS layers");
        int ng = gis(gd);
        if (progress != null) progress.accept("Excel workbooks");
        String xl = excel(dir, dd, warn);
        if (progress != null) progress.accept("Plugin source code");
        int ns = source(new File(dir, "source"));
        write(new File(dir, "README.txt"), readme());
        return nf + " figures (PNG " + (int) dpi + " dpi, layered SVG, PDF), " + nt + " tables (CSV, HTML), derived data, " + ng + " GIS layers, " + xl
                + (ns > 0 ? ", plugin source code (" + ns + " files)" : "")
                + (warn.isEmpty() ? "" : "\n" + String.join("\n", warn));
    }

    /** Study-Tables.xlsx (one sheet per table) and Study-Data.xlsx (the derived data). */
    String excel(File dir, File dd, List<String> warn) {
        try {
            String q = e.quantity().fileName();
            XlsxWriter t = new XlsxWriter();
            for (StudyTables.Table x : tabs.all()) {
                String nm = x.title.replaceFirst("^(Table S?\\d+)\\..*", "$1");
                t.add(nm, x.title, x.head, x.rows, x.note);
            }
            t.write(new File(dir, "Study-Tables.xlsx"));
            XlsxWriter d = new XlsxWriter();
            String[][] files = {{"daily.csv", "Daily " + q}, {"trajectories.csv", "Trajectories"}, {"cell_statistics.csv", "Cells PSCF CWT"},
                    {"dispersion_runs.csv", "Dispersion runs"}, {"mean_paths.csv", "Mean paths"}};
            for (String[] f : files) {
                File c = new File(dd, f[0]);
                if (c.isFile()) d.addCsv(f[1], new String(Files.readAllBytes(c.toPath()), StandardCharsets.UTF_8));
            }
            List<String[]> rd = new ArrayList<>();
            rd.add(new String[]{"Sheet", "Contents"});
            rd.add(new String[]{"Daily " + q, "One row per calendar day: archive value, date check status, verified " + e.quantity().label() + ", month, season, departure from the month mean, share of arrivals in the chosen sector (NW unless changed), linked arrivals, local retention (share within the local radius), share within the far radius, R50 (km)"});
            rd.add(new String[]{"Trajectories", "One row per trajectory: direction, start (UTC), local day, season, " + e.quantity().label() + ", cluster, 72 h distance, flags for the chosen sector and for south at 24/48/72 h"});
            rd.add(new String[]{"Cells PSCF CWT", "One row per grid cell and season: centre, positions, distinct dates, high-" + e.quantity().name + " positions, PSCF, CWT, weight, WPSCF, WCWT"});
            rd.add(new String[]{"Dispersion runs", "One row per HYSPLIT concentration run: R50, R90, shares within and beyond the radii, directional shares"});
            rd.add(new String[]{"Mean paths", "Hourly positions of each cluster mean path"});
            d.add("About", "Data behind the figures and tables", rd.get(0), rd.subList(1, rd.size()), null);
            d.write(new File(dir, "Study-Data.xlsx"));
            return "Excel workbooks (Study-Tables.xlsx, Study-Data.xlsx)";
        } catch (Exception ex) {
            warn.add("Excel workbooks skipped: " + ex.getMessage());
            return "no Excel workbooks";
        }
    }

    /** Copies the plugin's Java source (bundled in the jar under source/) for the supplementary material. */
    int source(File sd) {
        int k = 0;
        try {
            java.net.URL u = StudyExport.class.getProtectionDomain().getCodeSource().getLocation();
            File jar = new File(u.toURI());
            if (!jar.isFile()) return 0;
            try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(jar)) {
                java.util.Enumeration<? extends java.util.zip.ZipEntry> en = z.entries();
                while (en.hasMoreElements()) {
                    java.util.zip.ZipEntry ze = en.nextElement();
                    if (ze.isDirectory() || !ze.getName().startsWith("source/")) continue;
                    File out = new File(sd, ze.getName().substring(7));
                    out.getParentFile().mkdirs();
                    try (InputStream in = z.getInputStream(ze)) { Files.copy(in, out.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING); }
                    k++;
                }
            }
        } catch (Exception ex) { return k; }
        return k;
    }

    static void write(File f, String s) throws IOException { Files.write(f.toPath(), s.getBytes(StandardCharsets.UTF_8)); }

    static String n(double v) { return Double.isNaN(v) ? "" : String.format(Locale.ROOT, "%.7g", v); }

    void data(File dd) throws IOException {
        if (e.aqi != null) {
            StringBuilder b = new StringBuilder("date,archive_value,status," + e.quantity().fileName() + ",month,season,anomaly," + e.dir() + e.set.lag + ",linked,local_retention,within_" + StudyFigures.fmt0(e.set.farKm) + "km,R50_km\r\n");
            double[] w5 = e.runs.isEmpty() ? null : e.dailyRunMeasure(1), r5 = e.runs.isEmpty() ? null : e.dailyRunMeasure(2);
            int[] linked = e.back != null && e.back.day != null ? e.dailyLinked() : null;
            String[] st = {"matched", "conflict", "missing"};
            for (int d = 0; d < e.aqi.n; d++) {
                java.time.LocalDate dt = e.aqi.date(d);
                b.append(dt).append(',').append(n(e.aqi.archive[d])).append(',').append(st[e.aqi.status[d]]).append(',').append(n(e.aqi.value[d])).append(',')
                        .append(java.time.YearMonth.from(dt)).append(',').append(e.seasons()[e.season(dt.getMonthValue())]).append(',').append(n(e.aqi.anomaly[d])).append(',')
                        .append(e.nwShare == null ? "" : n(e.nwShare[d])).append(',').append(linked == null ? "" : String.valueOf(linked[d])).append(',')
                        .append(e.retentionIndex == null ? "" : n(e.retentionIndex[d])).append(',').append(w5 == null ? "" : n(w5[d])).append(',').append(r5 == null ? "" : n(r5[d])).append("\r\n");
            }
            write(new File(dd, "daily.csv"), b.toString());
        }
        boolean hasCmp = (e.back != null && e.back.clusterCompare != null) || (e.fwd != null && e.fwd.clusterCompare != null);
        StringBuilder t = new StringBuilder("direction,UTC,local_day,utc_season,model_top_m," + e.quantity().fileName() + ",cluster," + (hasCmp ? "cluster_" + (e.compareMethod.toLowerCase(Locale.ROOT).contains("hysplit") ? "HYSPLIT" : "compare") + "," : "") + "distance" + (e.back != null && e.back.n() > 0 ? e.back.nHours : e.fwd != null && e.fwd.n() > 0 ? e.fwd.nHours : 72) + "_km," + e.dir() + "24,south24," + e.dir() + "48,south48," + e.dir() + "72,south72\r\n");
        for (StudyEngine.Tracks tr : Arrays.asList(e.back, e.fwd)) {
            if (tr == null || tr.cluster == null) continue;
            for (int i = 0; i < tr.n(); i++) {
                t.append(tr.direction).append(',').append(tr.start[i].toString().replace('T', ' ')).append(',')
                        .append(tr.day[i] < 0 ? "" : e.aqi.date(tr.day[i]).toString()).append(',').append(e.seasons()[e.season(tr.start[i].getMonthValue())]).append(',')
                        .append(tr.top[i] == 0 ? "" : String.valueOf(tr.top[i])).append(',').append(n(e.aqi == null ? Double.NaN : e.aqiOf(tr, i))).append(',')
                        .append(tr.cluster[i]).append(',').append(hasCmp ? (tr.clusterCompare == null ? "," : tr.clusterCompare[i] + ",") : "").append(n(tr.d72[i]));
                for (int lag : new int[]{24, 48, 72}) {
                    boolean ok = lag <= tr.nHours;
                    t.append(',').append(ok ? (e.nw(tr, i, lag) ? "1" : "0") : "").append(',').append(ok ? (e.south(tr, i, lag) ? "1" : "0") : "");
                }
                t.append("\r\n");
            }
        }
        write(new File(dd, "trajectories.csv"), t.toString());
        StringBuilder mp = new StringBuilder("direction,cluster,age,latitude,longitude,height\r\n");
        for (List<StudyEngine.ClusterStat> L : Arrays.asList(e.backClusters, e.fwdClusters)) {
            if (L == null) continue;
            for (StudyEngine.ClusterStat c : L)
                for (int a = 0; a < c.path.length; a++)
                    mp.append(c.direction).append(',').append(c.k).append(',').append(a).append(',').append(n(c.path[a][0])).append(',').append(n(TdumpParser.wrapLon(c.path[a][1]))).append(',').append(n(c.path[a][2])).append("\r\n");
        }
        write(new File(dd, "mean_paths.csv"), mp.toString());
        if (e.seasonCells != null) {
            StringBuilder c = new StringBuilder("y,x,n,days,high,pscf,pscf" + StudyFigures.fmt0(e.set.veryHigh) + ",cwt,residual,season,weight,wpscf,wcwt\r\n");
            for (int s = 0; s < e.seasonCells.size(); s++) {
                String name = s < e.nSeasons() ? e.seasons()[s] : "all";
                for (StudyEngine.Cell q : e.seasonCells.get(s))
                    c.append(n(q.y)).append(',').append(n(TdumpParser.wrapLon(q.x))).append(',').append(q.n).append(',').append(q.days).append(',').append(q.high).append(',')
                            .append(n(q.pscf)).append(',').append(n(q.pscf2)).append(',').append(n(q.cwt)).append(',').append(n(q.residual)).append(',')
                            .append(name).append(',').append(n(q.weight)).append(',').append(n(q.wpscf())).append(',').append(n(q.wcwt())).append("\r\n");
            }
            write(new File(dd, "cell_statistics.csv"), c.toString());
        }
        if (!e.runs.isEmpty()) {
            StringBuilder r = new StringBuilder("experiment,direction,season,anchor,periods,r50_km,r90_km,within_km_pct,beyond_km_pct,north_pct,south_pct,west_pct,east_pct,file\r\n");
            for (StudyEngine.Run x : e.runs)
                r.append(x.experiment).append(',').append(x.direction).append(',').append(e.seasons()[x.season]).append(',').append(x.anchor).append(',').append(x.periods).append(',')
                        .append(n(x.r50)).append(',').append(n(x.r90)).append(',').append(n(x.within)).append(',').append(n(x.beyond)).append(',').append(n(x.north)).append(',')
                        .append(n(x.south)).append(',').append(n(x.west)).append(',').append(n(x.east)).append(',').append(StudyTables.Table.cell(x.file)).append("\r\n");
            write(new File(dd, "dispersion_runs.csv"), r.toString());
        }
    }

    int gis(File gd) throws IOException {
        int k = 0;
        if (e.seasonCells != null) {
            for (int s = 0; s < e.seasonCells.size(); s++) {
                String name = s < e.nSeasons() ? e.seasons()[s] : "all";
                StringBuilder b = new StringBuilder("{\"type\":\"FeatureCollection\",\"features\":[");
                boolean first = true;
                double r = e.set.cell / 2;
                for (StudyEngine.Cell q : e.seasonCells.get(s)) {
                    if (q.days < e.set.minDays) continue;
                    if (!first) b.append(',');
                    first = false;
                    double X = TdumpParser.wrapLon(q.x);
                    b.append(String.format(Locale.ROOT, "{\"type\":\"Feature\",\"properties\":{\"y\":%s,\"x\":%s,\"n\":%d,\"days\":%d,\"high\":%d,\"pscf\":%s,\"cwt\":%s,\"weight\":%s,\"wpscf\":%s,\"wcwt\":%s,\"wpscf2\":%s},",
                            n(q.y), n(X), q.n, q.days, q.high, n(q.pscf), n(q.cwt), n(q.weight), n(q.wpscf()), n(q.wcwt()), n(q.wpscf2())));
                    b.append(String.format(Locale.ROOT, "\"geometry\":{\"type\":\"Polygon\",\"coordinates\":[[[%s,%s],[%s,%s],[%s,%s],[%s,%s],[%s,%s]]]}}",
                            n(X - r), n(q.y - r), n(X + r), n(q.y - r), n(X + r), n(q.y + r), n(X - r), n(q.y + r), n(X - r), n(q.y - r)));
                }
                write(new File(gd, e.quantity().fileName() + "_" + name + ".geojson"), b.append("]}").toString());
                k++;
            }
        }
        StringBuilder p = new StringBuilder("{\"type\":\"FeatureCollection\",\"features\":[");
        boolean first = true;
        for (List<StudyEngine.ClusterStat> L : Arrays.asList(e.backClusters, e.fwdClusters)) {
            if (L == null) continue;
            for (StudyEngine.ClusterStat c : L) {
                if (!first) p.append(',');
                first = false;
                p.append("{\"type\":\"Feature\",\"properties\":{\"direction\":\"").append(c.direction).append("\",\"cluster\":").append(c.k)
                        .append(",\"name\":\"").append(c.direction.equals("backward") ? "B" : "F").append(c.k).append("\"},\"geometry\":{\"type\":\"LineString\",\"coordinates\":[");
                for (int a = 0; a < c.path.length; a++) p.append(a > 0 ? "," : "").append('[').append(n(c.path[a][1])).append(',').append(n(c.path[a][0])).append(']');
                p.append("]}}");
            }
        }
        if (!first) { write(new File(gd, "Cluster_paths.geojson"), p.append("]}").toString()); k++; }
        String prj = "GEOGCS[\"GCS_WGS_1984\",DATUM[\"D_WGS_1984\",SPHEROID[\"WGS_1984\",6378137,298.257223563]],PRIMEM[\"Greenwich\",0],UNIT[\"Degree\",0.0174532925199433]]";
        for (StudyEngine.Footprint f : e.footprints.values()) {
            String name = "share_" + f.experiment + "_" + f.direction + "_" + (f.season.equals("All") ? "ALL" : seasonCode(f.season));
            int ny = f.share.length, nx = f.share[0].length;
            double dl = e.gridLat.length > 1 ? e.gridLat[1] - e.gridLat[0] : .25;
            StringBuilder b = new StringBuilder();
            b.append("ncols ").append(nx).append("\nnrows ").append(ny).append(String.format(Locale.ROOT, "\nxllcorner %.6f\nyllcorner %.6f\ncellsize %s\nNODATA_value -9999\n",
                    e.gridLon[0] - dl / 2, e.gridLat[0] - dl / 2, n(dl)));
            for (int j = ny - 1; j >= 0; j--) {
                for (int i = 0; i < nx; i++) { if (i > 0) b.append(' '); b.append(String.format(Locale.ROOT, "%.9g", f.share[j][i])); }
                b.append('\n');
            }
            write(new File(gd, name + ".asc"), b.toString());
            write(new File(gd, name + ".prj"), prj);
            k++;
        }
        return k;
    }

    String seasonCode(String name) {
        String[] n = e.seasonNames();
        for (int i = 0; i < n.length; i++) if (n[i].equals(name)) return e.seasons()[i];
        return name;
    }

    String readme() {
        Quantity q = e.quantity();
        return q.name + " and atmospheric transport study - output of the TrajectoryMap plugin (MeteoInfoMap)\r\n\r\n"
                + "figures/  manuscript figures: PNG, layered SVG (open in Illustrator with the .jsx script, or in Inkscape), vector PDF\r\n"
                + "tables/   manuscript and supplementary tables as CSV and Word-ready HTML (all_tables.html holds all of them)\r\n"
                + "data/     daily.csv, trajectories.csv, mean_paths.csv, cell_statistics.csv, dispersion_runs.csv\r\n"
                + "GIS/      " + q.fileName() + "_<season>.geojson (cells with at least the minimum dates), Cluster_paths.geojson,\r\n"
                + "          share_<experiment>_<direction>_<season>.asc + .prj (percent of the in-grid area-weighted response, WGS 84)\r\n"
                + "Key_numbers.txt / .html  numbers quoted in the text\r\n\r\n"
                + String.format(Locale.ROOT, "Settings: receptor %.4f N %.4f E, local time UTC%+d, %d clusters, %s thresholds %s/%s, cell %s deg, minimum dates %d/%d, %s share at %d h, bootstrap %d x %d-day blocks (seed %d), distances %s/%s km.\r\n",
                e.set.lat0, e.set.lon0, e.set.utcOffset, e.set.clusters, q.name, StudyFigures.fmt0(e.set.high), StudyFigures.fmt0(e.set.veryHigh), n(e.set.cell), e.set.minDays, e.set.minDays2, e.dir(),
                e.set.lag, e.set.reps, e.set.block, e.set.seed, StudyFigures.fmt0(e.set.localKm), StudyFigures.fmt0(e.set.farKm))
                + "Daily values: " + q.label() + (e.set.toUsAqi ? ", computed from " + new Quantity(e.set.quantity).label() + " (US AQI of the daily mean, EPA breakpoints of 2024)" : "") + ".\r\n"
                + "PSCF and CWT weights: " + e.weightRule() + ".\r\n"
                + "Bootstrap replicates are drawn with NumPy's default_rng (PCG64) algorithm, so intervals equal those of the original NumPy analysis with the same seed.\r\n"
                + "Main clustering: " + (e.clusterMethodUsed.isEmpty() ? "Ward" : e.clusterMethodUsed)  + ".\r\n\r\n"
                + "Study-Tables.xlsx  every table, one sheet each (Table 1-9, S1-S7)\r\n"
                + "Study-Data.xlsx    the derived data (daily, trajectories, cells, dispersion runs, mean paths)\r\n"
                + "source/            Java source code of the plugin that produced these files\r\n\r\n"
                + "How to reproduce: open AQI & Transport Study in TrajectoryMap (on its own or in the Plugins menu of MeteoInfoMap), select the daily file,\r\n"
                + "the backward and forward trajectory folders and the daily and monthly concentration folders, keep the default settings, press Run, then Export all.\r\n";
    }
}
