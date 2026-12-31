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

import org.meteoinfo.geo.plugin.IPlugin;
import javax.swing.*;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Checks the built jar without a display: every class loads the way MeteoInfoMap scans a plugin jar, one plugin
 * entry adds both tools, and the study runs on the demo data and exports every format.
 * Usage: java -cp target/trajectorymap-1.0.2.jar;target/test-classes;target/classes org.meteothink.trajmap.SmokeTest jar demo-data outDir
 * (use : instead of ; on Linux and macOS)
 */
public class SmokeTest {
    static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        System.out.println("ok  " + what);
    }

    public static void main(String[] a) throws Exception {
        File jar = new File(a[0]), demo = new File(a[1]), out = new File(a[2]);

        int plugins = 0;
        URLClassLoader cl = new URLClassLoader(new URL[]{jar.toURI().toURL()});
        try (ZipFile z = new ZipFile(jar)) {
            Properties pom = new Properties();
            pom.load(z.getInputStream(z.getEntry("META-INF/maven/org.meteothink/trajectorymap/pom.properties")));
            ZipEntry notices = z.getEntry("META-INF/THIRD-PARTY-NOTICES.md");
            String text = notices == null ? "" : new Scanner(z.getInputStream(notices), "UTF-8").useDelimiter("\\A").next();
            for (String s : new String[]{"JCodec", "FreeHEP", "GIFEncoder", "Natural Earth", "TERMS AND CONDITIONS FOR USE, REPRODUCTION, AND DISTRIBUTION"})
                check(text.contains(s), "the jar carries the notices of the bundled libraries: " + s);
            for (IPlugin p : new IPlugin[]{new StudyPlugin(), new TrajectoryMapPlugin()})
                check(p.getAuthor().equals("Shahidul Islam") && p.getVersion().equals(pom.getProperty("version")), "Plugin Manager shows the author and the version of the jar: " + p.getAuthor() + ", " + p.getVersion());
            for (ZipEntry e : Collections.list(z.entries())) {
                String n = e.getName();
                if (!n.endsWith(".class")) continue;
                Class<?> c = cl.loadClass(n.substring(0, n.length() - 6).replace('/', '.'));
                if (Arrays.asList(c.getInterfaces()).contains(IPlugin.class)) plugins++;
            }
        }
        check(plugins == 2, "all classes load, 2 plugin classes");

        JMenu menu = new JMenu();
        List<JMenuItem> items = TrajectoryMapPlugin.addMenuItems(menu);
        check(items.size() == 2 && TrajectoryMapPlugin.addMenuItems(menu).isEmpty(), "one plugin entry adds both tools, once");

        TdumpParser.Trajectory t = new TdumpParser.Trajectory();
        t.startMonth = 12; t.startAlt = 499.6;
        TrajectoryFilter tf = new TrajectoryFilter();
        check(!tf.active() && tf.accepts(t), "empty filter accepts everything");
        tf.season = TrajectoryFilter.seasons().get(0); tf.month = 12; tf.height = 500;
        check(tf.accepts(t) && tf.toString().equals("Dry season (Nov-Feb), December, 500 m"), "season, month and height filter");
        t.startMonth = 3;
        check(!tf.accepts(t), "other season is filtered out");

        unusualInput();
        mapWindow();
        InputTest.run();
        StudyTest.run();

        StudyEngine.Settings s = new StudyEngine.Settings();
        s.lat0 = 45; s.lon0 = 10; s.utcOffset = 0; s.city = "Demo site"; s.direction = "NE"; s.seasonScheme = 2; s.reps = 200;
        StudyEngine e = new StudyEngine(s);
        e.aqi = StudyEngine.readAqi(new File(demo, "demo_AQI.csv"), s, new ArrayList<>());
        e.back = StudyEngine.readTracks(Collections.singletonList(demo), true, null);
        check(e.back.n() == 2924, "2924 demo trajectories read");
        StudyEngine.Settings dhaka = new StudyEngine.Settings();
        double[] at = StudyEngine.wrongReceptor(dhaka, e.back);
        check(at != null && at[0] == 45 && at[1] == 10 && StudyEngine.receptorNote(dhaka, e.back) != null && StudyEngine.utcNote(dhaka, e.back) != null, "default settings with the demo data: receptor and local time are reported");
        check(StudyEngine.receptorNote(s, e.back) == null && StudyEngine.utcNote(s, e.back) == null && StudyEngine.limitNote(s, e.aqi) == null, "the demo settings give no warning");
        e.compute(null);
        String report = new StudyExport(e).all(out, 100, null);
        System.out.println(report);
        check(!report.contains("skipped"), "no export format skipped");

        GridAnalysis.GridResult g = new GridAnalysis.GridResult(new GridAnalysis.GridConfig(0, 2, 40, 41, 0.5),
                GridAnalysis.Method.CWT, new double[][]{{1, 2, 3, 4}, {5, 6, 7, 8}});
        GridExport.geoTiff(g, new File(out, "grid.tif"));
        GridExport.shapefile(g, new File(out, "grid.shp"));

        Map<String, Integer> kinds = new TreeMap<>();
        for (File f : files(out, new ArrayList<>())) {
            check(f.length() > 0, f.getName());
            String x = f.getName().substring(f.getName().lastIndexOf('.') + 1);
            kinds.merge(x, 1, Integer::sum);
            byte[] b = Files.readAllBytes(f.toPath());
            if (x.equals("pdf")) check(b[0] == '%' && b[1] == 'P', "is a PDF");
            if (x.equals("tif")) check(b[0] == 'I' && b[1] == 'I' && b[2] == 42, "is a TIFF");
        }
        System.out.println(kinds);
        for (String x : new String[]{"png", "svg", "pdf", "csv", "xlsx", "tif", "shp"}) check(kinds.containsKey(x), x + " files written");
        System.exit(0);
    }

    /** A tdump file: one trajectory per start {year, month, day, start latitude, start longitude, degrees west per hour, hours}. */
    static File tdump(File dir, String name, double[]... tr) throws Exception {
        StringBuilder b = new StringBuilder("     1     1\n    GDAS1       24     1     1     0     0\n" + String.format(Locale.ROOT, "%6d BACKWARD OMEGA\n", tr.length));
        for (double[] r : tr) b.append(String.format(Locale.ROOT, "%6d%6d%6d     6%9.3f%9.3f   500.0\n", (int) r[0], (int) r[1], (int) r[2], r[3], r[4]));
        b.append("     1 PRESSURE\n");
        for (int i = 0; i < tr.length; i++)
            for (int h = 0; h <= tr[i][6]; h++) {
                double lon = tr[i][4] - h * tr[i][5];
                if (lon < -180) lon += 360;
                b.append(String.format(Locale.ROOT, "%6d     1%6d%6d%6d     6     0     0%8.1f%9.3f%9.3f%9.1f    950.0\n", i + 1, (int) tr[i][0], (int) tr[i][1], (int) tr[i][2], (double) -h, tr[i][3], lon, 500.0));
            }
        File f = new File(dir, name);
        Files.write(f.toPath(), b.toString().getBytes("US-ASCII"));
        return f;
    }

    static File text(File dir, String name, String s) throws Exception {
        File f = new File(dir, name);
        Files.write(f.toPath(), s.getBytes("UTF-8"));
        return f;
    }

    static String error(java.util.concurrent.Callable<?> c) {
        try { c.call(); return "no error"; } catch (Exception e) { return String.valueOf(e.getMessage()); }
    }

    /** Year 2000, failed and short runs, the date line, other languages, other date forms, damaged files. */
    static void unusualInput() throws Exception {
        File d = Files.createTempDirectory("trajmap").toFile();
        TdumpParser.TdumpData y = TdumpParser.parse(tdump(d, "tdump_2000", new double[]{0, 1, 2, 24, 90, 0.5, 6}));
        check(y.trajectories.get(0).startYear == 2000 && y.trajectories.get(0).points.get(0).year == 2000, "year 2000, written as 0");

        TdumpParser.TdumpData m = TdumpParser.parse(tdump(d, "tdump_failed", new double[]{24, 1, 2, 24, 90, 0.5, -1}, new double[]{24, 1, 3, 24, 90, 0.5, 6}));
        TdumpParser.Trajectory only = m.trajectories.get(0);
        check(m.trajectories.size() == 1 && only.id == 1 && only.fileIndex == 1 && only.startDay == 3, "trajectory without positions is left out");
        check(error(() -> TdumpParser.parse(tdump(d, "tdump_none", new double[]{24, 1, 2, 24, 90, 0.5, -1}))).contains("no trajectory positions"), "file without positions is reported");

        // the first pair crosses the date line, the second pair lies far away
        TdumpParser.TdumpData x = TdumpParser.parse(tdump(d, "tdump_dateline", new double[]{24, 1, 2, -18, -179, 0.5, 24}, new double[]{24, 1, 3, -18, -177, 0.5, 24},
                new double[]{24, 1, 4, 40, 10, 0.5, 24}, new double[]{24, 1, 5, 40, 12, 0.5, 24}));
        for (TrajectoryCluster.Distance q : new TrajectoryCluster.Distance[]{TrajectoryCluster.Distance.EUCLIDEAN, TrajectoryCluster.Distance.WARD, TrajectoryCluster.Distance.HYSPLIT}) {
            TrajectoryCluster.Result r = TrajectoryCluster.run(x.trajectories, 2, q, 1);
            int c = r.assign[0];
            check(c == r.assign[1] && c != r.assign[2] && Math.abs(TdumpParser.wrapLon(r.meanLon[c][24]) - 170) < 1e-3, "clusters across the date line, " + q);
        }

        File study = new File(d, "study");
        check(study.mkdir(), "folder");
        for (int i = 1; i <= 4; i++) tdump(study, "tdump_" + i, new double[]{24, 2, i, 45, 10, 0.5, 48});
        tdump(study, "tdump_5", new double[]{24, 2, 5, 45, 10, 0.5, 5});
        text(study, "tdump_6", "damaged");
        StudyEngine.Tracks tr = StudyEngine.readTracks(Collections.singletonList(study), true, null);
        check(tr.n() == 4 && tr.nHours == 48 && tr.skipped.size() == 2, "one short run does not shorten the study: " + tr.skipped);
        StudyEngine.Settings far = new StudyEngine.Settings();
        check(StudyEngine.receptorNote(far, tr) != null, "receptor far from the trajectories is reported");
        far.lat0 = 45; far.lon0 = 10;
        check(StudyEngine.receptorNote(far, tr) == null, "right receptor gives no warning");

        String iso = "date,AQI\n2024-01-31,100\n2024-02-01,50\n", eu = "date;AQI\n31/01/2024;100,5\n01/02/2024;50\n", us = "date,AQI\n01/31/2024,100\n02/01/2024,50\n";
        for (String c : new String[]{iso, eu, us}) {
            StudyEngine.Aqi q = StudyEngine.readAqi(text(d, "aqi.csv", c), far, new ArrayList<>());
            check(q.n == 2 && q.first.toString().equals("2024-01-31") && q.value[1] == 50, "AQI dates such as " + c.split("\n")[1]);
        }
        check(error(() -> ConcentrationData.read(text(d, "c.csv", "date,pm25\nJan 5 2024,10\nJan 6 2024,20\n"))).contains("cannot be read"), "unreadable dates are reported");

        check(error(() -> CdumpReader.read(text(d, "cdump0", ""))).contains("empty"), "empty cdump is reported");
        check(error(() -> CdumpReader.read(text(d, "cdump1", "this text is certainly not a HYSPLIT concentration file"))).contains("not a HYSPLIT cdump"), "text instead of a cdump is reported");

        Locale old = Locale.getDefault();
        Locale.setDefault(new Locale("bn", "BD"));
        String label = TdumpParser.parse(new File(d, "tdump_2000")).trajectories.get(0).label;
        Locale.setDefault(old);
        check(label.equals("1: 2000/01/02 06h  500 m"), "labels do not depend on the language of the computer");
        for (File f : files(d, new ArrayList<>())) f.delete();
        study.delete(); d.delete();
    }

    /** Tools of the Trajectory Map window that need no display. */
    static void mapWindow() {
        MapPanel map = new MapPanel();
        map.setSize(900, 600);
        GISObject.TextObject mark = new GISObject.TextObject(50, 20, "");
        mark.showMarker = true; mark.textColor = Color.RED;
        map.addGISObject(mark);
        int tabX = map.mapLonToX(20);
        BufferedImage page = new BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = page.createGraphics();
        double[] r = map.renderForLayout(g, 400, 300, true, new double[]{0, 40, 30, 60});
        g.dispose();
        int x = (int) (r[4] + (20 - r[0]) / (r[1] - r[0]) * r[6]), y = (int) (r[5] + (r[3] - 50) / (r[3] - r[2]) * r[7]);
        check(page.getRGB(x, y) == Color.RED.getRGB(), "page layout draws a mark at its longitude and latitude");
        check(map.mapLonToX(20) == tabX, "the Map tab keeps its own scale");

        List<TdumpParser.Trajectory> days = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            TdumpParser.Trajectory t = new TdumpParser.Trajectory();
            t.startYear = 2024; t.startMonth = 1; t.startDay = 1 + i / 2; t.startHour = 12 * (i % 2);
            days.add(t);
        }
        double[] daily = {30, 30, 90, 90, Double.NaN, Double.NaN, 90, 90}, single = {1, 8, 3, 4, 5, 6, 7, 2};
        check(Arrays.equals(TrajectoryMapFrame.specialEvents(days, daily, 0, true, 2), new int[]{2, 3, 6, 7})
                && Arrays.equals(TrajectoryMapFrame.specialEvents(days, daily, 0, false, 1), new int[]{0, 1}), "highest and lowest days, all their trajectories");
        check(TrajectoryMapFrame.specialEvents(days, daily, 0, true, 100).length == 6, "days without a value are no events");
        check(Arrays.equals(TrajectoryMapFrame.specialEvents(days, single, 0, true, 2), new int[]{1, 6}), "one value per trajectory: single arrivals");

        Object[][] places = {{41.9, 12.5, "Italy"}, {36.6, 3, "Algeria"}, {41, -75, "United States"}, {-18, 178, "Fiji"}, {-29.5, 28.2, "Lesotho"}, {33.7, 73, "Pakistan"},
                {34.0, 77.0, "India"}, {39, 35, "Turkey"}, {22, 57, "Oman"}, {20, 93.8, "Myanmar"}, {7.5, 81, "Sri Lanka"}, {36, 138, "Japan"}, {62, 100, "Russia"}, {15, 90, null}, {45, -30, null}};
        for (Object[] p : places)
            check(Objects.equals(AdminRegions.country(((Number) p[0]).doubleValue(), ((Number) p[1]).doubleValue()), p[2]), "country at " + p[0] + ", " + p[1] + ": " + p[2]);

        String iran = season(23.8, 90.4, 33, 55, -1), spain = season(41.9, 12.5, 40, -4, -1), away = season(23.8, 90.4, 15, 101, 1);
        check(iran.contains("mainly arrived from the NW (100%)") && iran.contains("passed over Afghanistan (100% of the trajectories), India (100%), Iran (100%) and Pakistan (100%)")
                && iran.contains("From the northwest, arriving from the west, over Iran, Afghanistan, Pakistan and India to Bangladesh"), "backward: from where and over which countries: " + iran);
        check(spain.contains("over Spain, the Mediterranean Sea and France to Italy") && spain.contains("passed over France (100% of the trajectories) and Spain (100%)."), "backward, site in Europe (the line crosses Corsica): " + spain);
        check(away.contains("mainly went to the SE (100%)") && away.contains("To the southeast, from Bangladesh over ") && away.contains("Myanmar") && away.contains("Thailand")
                && away.contains("h after leaving") && !away.matches("(?s).*(arriv|came|origin).*"), "forward: to where and over which countries: " + away);
        check(AdminRegions.sea(-20, 170).equals("Pacific Ocean") && AdminRegions.sea(15, 115).equals("South China Sea") && AdminRegions.sea(25, 53).equals("Persian Gulf")
                && AdminRegions.sea(45, -30).equals("Atlantic Ocean") && AdminRegions.sea(7, 78.5).equals("Indian Ocean") && AdminRegions.sea(35, -70).equals("Atlantic Ocean"), "names of seas");
    }

    /** Text of a seasonal report for straight tracks between a receptor and a far point; sign -1: backward, 1: forward. */
    static String season(double lat, double lon, double farLat, double farLon, int sign) {
        TdumpParser.TdumpData d = new TdumpParser.TdumpData();
        for (int i = 0; i < 24; i++) {
            TdumpParser.Trajectory t = new TdumpParser.Trajectory();
            t.startYear = 2024; t.startMonth = i < 12 ? 1 : 7; t.startDay = 1 + i; t.startLat = lat; t.startLon = lon; t.startAlt = 500;
            for (int h = 0; h <= 72; h++) {
                TdumpParser.TrajectoryPoint p = new TdumpParser.TrajectoryPoint();
                p.lat = lat + (farLat + 0.01 * i - lat) * h / 72; p.lon = lon + (farLon - lon) * h / 72; p.alt = 500; p.age = sign * h;
                t.points.add(p);
            }
            d.trajectories.add(t);
        }
        double[] pm = new double[24];
        for (int i = 0; i < 24; i++) pm[i] = i;
        SeasonalReport r = new SeasonalReport(d, pm, "PM2.5", SeasonalReport.seasonNames(0), SeasonalReport.monthMap(0), 1, 1, null);
        StringBuilder b = new StringBuilder(r.all.summary).append(' ').append(r.overall);
        for (SeasonalReport.Season s : r.seasons) b.append(' ').append(s.summary);
        return b.toString();
    }

    static List<File> files(File d, List<File> l) {
        for (File f : Objects.requireNonNull(d.listFiles())) if (f.isDirectory()) files(f, l); else l.add(f);
        return l;
    }
}
