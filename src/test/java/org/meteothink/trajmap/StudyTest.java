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

import java.io.File;
import java.nio.file.Files;
import java.time.LocalDate;
import java.util.*;

import static org.meteothink.trajmap.SmokeTest.check;
import static org.meteothink.trajmap.SmokeTest.text;

/** Checks that the study follows its data and settings: any years, daily files, quantities, weights and warnings. Invented data only. */
final class StudyTest {
    private StudyTest() {}

    static final double LAT = 45, LON = 10;

    /** One invented 72 h trajectory per day (12 UTC): straight lines whose direction and speed change from day to day. */
    static StudyEngine.Tracks tracks(int y1, int y2, boolean backward) {
        LocalDate d0 = LocalDate.of(y1, 1, 1);
        int n = (int) java.time.temporal.ChronoUnit.DAYS.between(d0, LocalDate.of(y2 + 1, 1, 1));
        StudyEngine.Tracks t = new StudyEngine.Tracks();
        t.direction = backward ? "backward" : "forward";
        t.nHours = 72;
        t.start = new java.time.LocalDateTime[n];
        t.lat = new float[n][73]; t.lon = new float[n][73]; t.hgt = new float[n][73];
        t.top = new int[n]; t.src = new File[n]; t.srcIdx = new int[n];
        Random r = new Random(3);
        for (int i = 0; i < n; i++) {
            t.start[i] = d0.plusDays(i).atTime(12, 0);
            double b = Math.toRadians(90 * r.nextInt(4) + 20 * r.nextGaussian()), v = 0.05 + 0.08 * r.nextDouble();
            for (int a = 0; a <= 72; a++) { t.lat[i][a] = (float) (LAT + v * a * Math.cos(b)); t.lon[i][a] = (float) (LON + 1.4 * v * a * Math.sin(b)); t.hgt[i][a] = 500; }
        }
        return t;
    }

    /** Daily values: high in winter, about 20 to 220. */
    static double value(LocalDate d) { return Math.round(120 + 70 * Math.cos(2 * Math.PI * d.getDayOfYear() / 365.25) + 30 * Math.sin(d.toEpochDay() * 1.7)); }

    static String iso(int y1, int y2) {
        StringBuilder b = new StringBuilder("date,AQI\n");
        for (LocalDate d = LocalDate.of(y1, 1, 1); d.getYear() <= y2; d = d.plusDays(1)) b.append(d).append(',').append((int) value(d)).append('\n');
        return b.toString();
    }

    static StudyEngine.Settings settings() {
        StudyEngine.Settings s = new StudyEngine.Settings();
        s.lat0 = LAT; s.lon0 = LON; s.utcOffset = 1; s.city = "Demo site"; s.direction = "NE"; s.seasonScheme = 2; s.reps = 100;
        return s;
    }

    static StudyTables.Table table(List<StudyTables.Table> all, String id) {
        for (StudyTables.Table t : all) if (t.id.equals(id)) return t;
        throw new AssertionError("no table " + id);
    }

    static String numbers(StudyEngine e) {
        StringBuilder b = new StringBuilder();
        for (String[] s : new StudyTables(e).sections()) b.append(String.join("\n", s)).append('\n');
        return b.toString();
    }

    static String figure(StudyEngine e, File d, int fig) throws Exception {
        File f = new File(d, "fig.svg");
        SvgGraphics2D g = new SvgGraphics2D(StudyFigures.WIDTH, new StudyFigures(e).height(fig), "test");
        new StudyFigures(e).draw(g, fig);
        g.write(f);
        return new String(Files.readAllBytes(f.toPath()), "UTF-8");
    }

    public static void main(String[] a) throws Exception { run(); System.exit(0); }

    static void run() throws Exception {
        File d = Files.createTempDirectory("study").toFile();
        dailyFiles(d);
        conversion(d);
        quantities(d);
        inputs(d);
        checks(d);
        weights(d);
        years(d);
        for (File f : SmokeTest.files(d, new ArrayList<>())) f.delete();
        d.delete();
    }

    static void years(File d) throws Exception {
        for (int[] y : new int[][]{{2024, 2024}, {2024, 2025}, {2016, 2025}}) {
            StudyEngine e = new StudyEngine(settings());
            e.aqi = read(d, iso(y[0], y[1]), e.set, new ArrayList<>());
            e.back = tracks(y[0], y[1], true);
            e.compute(null);
            int n = y[1] - y[0] + 1;
            StudyTables.Table t = table(new StudyTables(e).all(), "table9_years");
            check(t.head.length == (n == 1 ? 3 : 2 + 2 * n), n + " year(s): one column of days and of means per year");
            StudyEngine.SensSeason w = e.sensitivity.get(0);
            if (n > 1) check(t.rows.get(0)[1 + 2 * n].equals(new StudyTables(e).sgn(w.yearMean[n - 1] - w.yearMean[0])), "Difference is the last year minus the first");
            check(numbers(e).contains(y[1] + " mean") == (n > 1) && numbers(e).contains(" vs " + y[0] + " mean") == (n > 1), "key numbers compare the last year with the first");
            String svg = figure(e, d, 1);
            check(svg.split(">F</text>", -1).length - 1 == (12 * n <= 36 ? n : 0), "Figure 2 shows month initials for at most 36 months");
        }
    }

    static StudyEngine.Aqi read(File d, String csv, StudyEngine.Settings s, List<String> notes) throws Exception { return StudyEngine.readAqi(text(d, "daily.csv", csv), s, notes); }

    static String error(File d, String csv, StudyEngine.Settings s) { return SmokeTest.error(() -> read(d, csv, s, new ArrayList<>())); }

    static boolean has(List<String> notes, String part) { return String.join("\n", notes).contains(part); }

    static void dailyFiles(File d) throws Exception {
        String want = "2024-01-31 [100.0, NaN, 50.5]";
        String[][] files = {
                {"comma, ISO", "date,AQI\n2024-01-31,100\n2024-02-02,50.5\n"},
                {"semicolon, D.M.YYYY, decimal comma", "date;AQI\n31.1.2024;100\n2.2.2024;50,5\n"},
                {"tab, D-M-YYYY", "date\tAQI\n31-01-2024\t100\n02-02-2024\t50,5\n"},
                {"YYYYMMDD", "date,AQI\n20240131,100\n20240202,50.5\n"},
                {"YYYY/M/D with a time", "date,AQI\n2024/1/31 13:00,100\n2024/2/2 00:00,50.5\n"},
                {"YYYY.M.D", "date,AQI\n2024.1.31,100\n2024.2.2,50.5\n"},
                {"ISO with T", "date,AQI\n2024-01-31T06:00:00Z,100\n2024-02-02T06:00:00Z,50.5\n"},
                {"M/D/YYYY with a time", "date,AQI\n1/31/2024 12:00 AM,100\n2/2/2024 12:00 AM,50.5\n"},
                {"quoted, Windows line ends", "\"date\",\"AQI\"\r\n\"2024-01-31\",\"100\"\r\n\"2024-02-02\",\"50.5\"\r\n"}};
        for (String[] f : files) {
            List<String> notes = new ArrayList<>();
            StudyEngine.Aqi a = read(d, f[1], settings(), notes);
            check((a.first + " " + Arrays.toString(a.value)).equals(want) && notes.isEmpty(), "daily file: " + f[0]);
        }

        // date order
        String unclear = "date,AQI\n03/04/2024,100\n04/04/2024,50\n";
        List<String> notes = new ArrayList<>();
        check(read(d, unclear, settings(), notes).first.toString().equals("2024-04-03") && has(notes, "Date order"), "unclear dates are read as day/month with a note");
        StudyEngine.Settings s = settings();
        s.dateOrder = "MDY"; notes.clear();
        check(read(d, unclear, s, notes).first.toString().equals("2024-03-04") && notes.isEmpty(), "Date order MDY");
        s.dateOrder = "YMD";
        check(error(d, unclear, s).contains("03/04/2024"), "Date order YMD refuses other dates and shows one");

        // several rows per day
        String hourly = "date,AQI\n", status = "date,AQI,status\n2024-01-01,10,matched\n2024-01-01,20,matched\n2024-01-01,90,conflict\n2024-01-02,40,conflict\n2024-01-03,,\n";
        for (int h = 0; h < 24; h++) hourly += String.format(Locale.ROOT, "2024-01-01 %02d:00,%.1f\n", h, 150 + (h % 2 == 0 ? 7.3 : -7.3));
        for (int h = 0; h < 10; h++) hourly += String.format(Locale.ROOT, "2024-01-02 %02d:00,%s\n", h, h == 0 ? "-999" : "30");
        for (int h = 0; h < 24; h++) hourly += String.format(Locale.ROOT, "2024-01-03 %02d:00,60\n", h);
        notes.clear();
        StudyEngine.Aqi a = read(d, hourly, settings(), notes);
        check(Arrays.equals(a.value, new double[]{150, 30, 60}) && has(notes, "daily mean") && has(notes, "1 day has fewer than 75 %"), "hourly values become exact daily means: " + notes);
        a = read(d, status, settings(), new ArrayList<>());
        check(a.value[0] == 15 && a.archive[0] == 40 && a.status[0] == StudyEngine.MATCHED && a.status[1] == StudyEngine.CONFLICT && a.archive[1] == 40 && Double.isNaN(a.value[1]) && a.status[2] == StudyEngine.MISSING, "several rows with a status");

        // columns
        String other = "station;Tag;PM2.5 (\u00b5g/m\u00b3);AQI\nA;1.2.2024;12,5;50\nA;14.2.2024;-999;60\n";
        s = settings();
        s.dateColumn = "tag"; s.valueColumn = "3";
        a = read(d, other, s, new ArrayList<>());
        check(a.first.toString().equals("2024-02-01") && a.value[0] == 12.5 && Double.isNaN(a.value[13]) && a.status[13] == StudyEngine.MISSING, "chosen date and value columns, by name and by number");
        s.valueColumn = "PM10";
        String m = error(d, other, s);
        check(m.contains("PM10") && m.contains("station") && m.contains("Tag") && m.contains("PM2.5"), "a wrong column name lists the columns: " + m);
        s.valueColumn = "9";
        check(error(d, other, s).contains("4 AQI"), "a wrong column number lists the columns");
        check(error(d, "date,ozone\n2024-01-01,5\n", settings()).contains("2 ozone"), "no value column lists the columns");

        // missing codes and unreadable rows
        notes.clear();
        a = read(d, "date,AQI\n2024-01-01,\n2024-01-02,NA\n2024-01-03,NaN\n2024-01-04,-999\n2024-01-05,-9999\n2024-01-06,-3\n2024-01-07,0\nTotal,55\n2024-13-08,5\n2024-01-08,broken\n", settings(), notes);
        int valid = 0;
        for (double v : a.value) if (!Double.isNaN(v)) valid++;
        check(valid == 1 && a.value[6] == 0 && a.n == 8, "empty, NA, NaN, -999, -9999 and negative values are missing; 0 is a value");
        check(has(notes, "2 rows") && has(notes, "Total") && has(notes, "3 values are negative") && has(notes, "broken"), "skipped rows and values are reported: " + notes);
        check(error(d, "date,AQI\nabc,1\n", settings()).contains("abc"), "no readable date at all is an error");
    }

    static void conversion(File d) throws Exception {
        double[][] pm25 = {{0, 0}, {9.0, 50}, {9.1, 51}, {12.0, 56}, {35.4, 100}, {35.5, 101}, {55.4, 150}, {55.5, 151}, {125.4, 200}, {125.5, 201}, {225.4, 300}, {225.5, 301}, {325.4, 500},
                {9.0999, 50}, {35.49, 100}}, pm10 = {{0, 0}, {54, 50}, {55, 51}, {154, 100}, {155, 101}, {254, 150}, {255, 151}, {354, 200}, {355, 201}, {424, 300}, {425, 301}, {604, 500}, {54.9, 50}};
        StringBuilder bad = new StringBuilder();
        for (double[] v : pm25) if (Quantity.usAqi(v[0], true) != v[1]) bad.append(" PM2.5 ").append(v[0]).append("->").append(Quantity.usAqi(v[0], true));
        for (double[] v : pm10) if (Quantity.usAqi(v[0], false) != v[1]) bad.append(" PM10 ").append(v[0]).append("->").append(Quantity.usAqi(v[0], false));
        check(bad.length() == 0, "US AQI breakpoints" + bad);
        check(Quantity.usAqi(425.4, true) == 699 && Quantity.usAqi(783, false) == 699, "the last segment is extended above the top breakpoint");

        // the daily mean of the hourly values is converted, not the hourly values
        StudyEngine.Settings s = settings();
        s.quantity = "PM2.5 (\u00b5g/m\u00b3)"; s.toUsAqi = true;
        String hourly = "date,value\n2024-01-01 00:00,0\n2024-01-01 12:00,110.9\n2024-01-02 00:00,9.0\n2024-01-02 12:00,9.0\n";
        List<String> notes = new ArrayList<>();
        StudyEngine.Aqi a = read(d, hourly, s, notes);
        check(a.value[0] == 150 && a.archive[0] == 150 && a.value[1] == 50 && a.anomaly[0] == 50 && a.anomaly[1] == -50, "daily mean, then US AQI, then monthly departures");
        check(has(notes, "US AQI") && has(notes, "PM2.5"), "the conversion is noted: " + notes);
        s.quantity = "PM10 (ug/m3)";
        check(read(d, "date,value\n2024-01-01,154\n", s, new ArrayList<>()).value[0] == 100, "PM10 written with ug/m3 is converted");
        for (String q : new String[]{"NO2 (ppb)", "PM2.5", "PM2.5 (mg/m\u00b3)", "AQI"}) {
            s.quantity = q;
            check(error(d, "date,value\n2024-01-01,5\n", s).contains("\u00b5g/m\u00b3"), "no conversion for " + q);
        }
    }

    static StudyEngine study(File d, String quantity, double high, double veryHigh, double factor) throws Exception {
        StudyEngine e = new StudyEngine(settings());
        e.set.quantity = quantity; e.set.high = high; e.set.veryHigh = veryHigh; e.set.reps = 50;
        StringBuilder b = new StringBuilder("date,value\n");
        for (LocalDate t = LocalDate.of(2024, 1, 1); t.getYear() < 2025; t = t.plusDays(1)) b.append(t).append(',').append(String.format(Locale.ROOT, "%.1f", value(t) * factor)).append('\n');
        e.aqi = read(d, b.toString(), e.set, e.notes);
        e.back = tracks(2024, 2024, true); e.fwd = tracks(2024, 2024, false);
        File cd = new File(d, "cd");
        if (cd.mkdir()) {
            Random r = new Random(9);
            for (LocalDate t = LocalDate.of(2024, 1, 1); t.getYear() < 2025; t = t.plusDays(2)) DemoCdump.write(new File(cd, "cdump_" + t), t.atStartOfDay(), 3, true, LAT, LON, 300 + 150 * r.nextDouble(), 360 * r.nextDouble());
            for (int m = 1; m < 13; m++) DemoCdump.write(new File(cd, "cdump_f" + m), LocalDate.of(2024, m, 1).atStartOfDay(), 3, false, LAT, LON, 400, 90);
        }
        e.readDispersion(Collections.singletonList(cd), null, new ArrayList<>());
        e.compute(null);
        return e;
    }

    static void quantities(File d) throws Exception {
        Quantity q = new Quantity("PM2.5 (\u00b5g/m\u00b3)"), n = new Quantity(" Pollen index "), a = new Quantity("AQI");
        check(q.name.equals("PM2.5") && q.unit.equals("\u00b5g/m\u00b3") && q.fileName().equals("PM2.5") && !q.isAqi() && a.isAqi() && !n.isAqi(), "name and unit");
        check(q.text("AQI").equals("PM2.5 (\u00b5g/m\u00b3)") && q.text("AQI points per").equals("\u00b5g/m\u00b3 per") && q.text("in AQI index points.").equals("in \u00b5g/m\u00b3.") && q.text("Daily AQI").equals("Daily PM2.5"), "words with a unit");
        check(n.text("AQI").equals("Pollen index") && n.text("AQI points").equals("Pollen index points") && new Quantity("US AQI").text("AQI points and AQI").equals("US AQI points and US AQI"), "words without a unit");
        check(a.text("AQI index points, AQI points, AQI").equals("AQI index points, AQI points, AQI"), "AQI texts stay as they are");
        check(q.value(84.3).equals("84.3 \u00b5g/m\u00b3") && q.value(84).equals("84 \u00b5g/m\u00b3") && a.value(84).equals("84") && a.value(84.25).equals("84.3"), "whole numbers without, others with one decimal");
        check(Arrays.equals(Quantity.limits("PM2.5 (\u00b5g/m\u00b3)"), new double[]{55.4, 125.4}) && Arrays.equals(Quantity.limits("PM10 (\u00b5g/m\u00b3)"), new double[]{254, 354})
                && Arrays.equals(Quantity.limits("AQI"), new double[]{150, 200}) && Quantity.limits("CO (ppm)") == null, "limits of the quantities");
        check(Arrays.equals(StudyFigures.classes(190), new double[]{25, 50, 75, 100, 125, 150, 175}) && Arrays.equals(StudyFigures.classes(0.9), new double[]{.2, .4, .6, .8, 1, 1.2, 1.4})
                && Arrays.equals(StudyFigures.classes(1600), new double[]{200, 400, 600, 800, 1000, 1200, 1400}) && StudyFigures.classes(0).length == 7, "rounded colour classes");
        check(String.join(" ", StudyFigures.classWords(new double[]{.2, .4, .6})).equals("<0.2 0.2\u20130.4 0.4\u20130.6 \u22650.6"), "legend words of the classes");
        check(StudyFigures.font(8, false).canDisplayUpTo("\u00b5g/m\u00b3") == -1, "the figure font has the characters of \u00b5g/m\u00b3");

        // PM2.5, automatic classes
        StudyEngine e = study(d, "PM2.5 (\u00b5g/m\u00b3)", 55.4, 125.4, 0.56);
        List<StudyTables.Table> all = new StudyTables(e).all();
        check(!e.retention.isEmpty() && e.contrasts.size() == 5, "the test study has every regression");
        check(table(all, "table1_PM2.5").head[5].equals(">55.4 (%)") && table(all, "table4_retention").note.startsWith("Values show \u00b5g/m\u00b3 per 25") && table(all, "table2_clusters").head[6].equals("PM2.5 (\u00b5g/m\u00b3)"), "PM2.5 in the tables");
        check(numbers(e).contains("Daily PM2.5 averaged 6") && numbers(e).matches("(?s).*reached \\d+\\.\\d \u00b5g/m\u00b3 on 2024.*") && numbers(e).contains("PM2.5 > 55.4"), "PM2.5 in the key numbers");
        String f2 = figure(e, d, 1), f5 = figure(e, d, 4);
        check(f2.contains(">PM2.5 (\u00b5g/m\u00b3)<") && f2.contains("marks PM2.5 55.4") && f2.contains(">0<") && !f2.contains(">375<"), "Figure 2: name, unit and a scale from the data");
        check(f5.contains("\u2265200"), "Figure 5 keeps the classes 25-200 unless changed");
        e.set.autoClasses = true;
        double max = 0;
        for (List<StudyEngine.Cell> l : e.seasonCells) for (StudyEngine.Cell c : l) if (c.days >= e.set.minDays) max = Math.max(max, c.wcwt());
        double[] k = StudyFigures.classes(max);
        f5 = figure(e, d, 4);
        check(f5.contains("\u2265" + StudyFigures.fmt0(k[6])) && !f5.contains("\u2265200") && max <= 8 * k[0] && max > 3 * k[0], "Figure 5: classes from the data, up to " + max + ": " + Arrays.toString(k));

        // small numbers keep their digits
        e = study(d, "CO (ppm)", 0.8, 1, 0.005);
        all = new StudyTables(e).all();
        String s3 = table(all, "tableS3_within_month").csv(), t1 = table(all, "table1_CO").csv();
        check(!s3.contains("+0.00,") && s3.matches("(?s).*[+\u2212]\\d\\.\\d{4},.*") && t1.matches("(?s).*,0\\.\\d{3},.*"), "CO in ppm is shown with more decimals: " + s3.split("\r\n")[1] + " | " + t1.split("\r\n")[1]);
        check(figure(e, d, 5).matches("(?s).*>[+-]\\d\\.\\d{4}<.*"), "also in Figure 6");

        // a name with every awkward character: nothing may still say AQI, every file must be readable
        e = study(d, "Ozone, 8 h \"max\" <x> & y/z (%)", 100, 150, 1);
        File out = new File(d, "out");
        new StudyExport(e).all(out, 40, null);
        check(new File(out, "GIS/Ozone_8_h_max_x_y_z_DJF.geojson").isFile() && new File(out, "tables/table1_Ozone_8_h_max_x_y_z.csv").isFile(), "file names without forbidden characters");
        StringBuilder left = new StringBuilder();
        for (File f : SmokeTest.files(out, new ArrayList<>())) {
            String nm = f.getName();
            if (nm.endsWith(".png") || nm.endsWith(".pdf") || nm.endsWith(".java")) continue;       // .java: the copy of the source code
            if (nm.endsWith(".xlsx")) {
                try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(f)) {
                    for (java.util.zip.ZipEntry x : Collections.list(z.entries())) {
                        java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
                        byte[] buf = new byte[8192];
                        try (java.io.InputStream in = z.getInputStream(x)) { for (int c; (c = in.read(buf)) > 0; ) o.write(buf, 0, c); }
                        xml(o.toByteArray(), nm + " " + x.getName());
                        if (o.toString("UTF-8").contains("AQI")) left.append(' ').append(nm).append('/').append(x.getName());
                    }
                }
                continue;
            }
            byte[] b = Files.readAllBytes(f.toPath());
            if (nm.endsWith(".svg")) xml(b, nm);
            if (new String(b, "UTF-8").replace("AQI & Transport Study", "").contains("AQI")) left.append(' ').append(nm);
        }
        check(left.length() == 0, "no AQI left with another quantity:" + left);
        String daily = new String(Files.readAllBytes(new File(out, "data/daily.csv").toPath()), "UTF-8");
        check(daily.startsWith("date,archive_value,status,Ozone_8_h_max_x_y_z,month"), "column name");

        // AQI computed from PM2.5
        StudyEngine u = new StudyEngine(settings());
        u.set.quantity = "PM2.5 (\u00b5g/m\u00b3)"; u.set.toUsAqi = true;
        u.aqi = read(d, "date,value\n2024-01-01,35.4\n2024-01-02,60\n", u.set, u.notes);
        u.compute(null);
        check(table(new StudyTables(u).all(), "table1_aqi").head[5].equals(">150 (%)") && new StudyExport(u).readme().contains("computed from PM2.5"), "converted data are shown as AQI and the README says so");
    }

    static void xml(byte[] b, String what) {
        try {
            javax.xml.parsers.DocumentBuilder p = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder();
            p.setErrorHandler(null);
            p.parse(new java.io.ByteArrayInputStream(b));
        } catch (Exception ex) { throw new AssertionError("not readable as XML: " + what + ": " + ex.getMessage()); }
    }

    static double rule(double n, double[] limits, double[] w, double unit, double top) { return n > top * unit ? w[0] : n > limits[1] * unit ? w[1] : n > limits[0] * unit ? w[2] : w[3]; }

    static void weights(File d) throws Exception {
        double[][] sets = {{0, 10, 20, 80, 1, .72, .42, .05, 20}, {0, 5, 15, 40, .9, .5, .2, 0, 20}, {1, 1, 1.5, 3, 1, .7, .42, .17, .5}, {1, .5, 1, 2, 1, .6, .6, .1, .5}};
        String[][] heads = {{"n \u2265 81", "T = 61", "T = 81 (main)", "T = 101", "W = 1.00", "W = 0.05"}, {"n \u2265 41", "T = 21", "T = 41 (main)", "T = 61", "W = 0.90", "W = 0.00"},
                {"n > 3 \u00d7 mean", "2.5 \u00d7 mean", "3 \u00d7 mean (main)", "3.5 \u00d7 mean", "W = 1.00", "W = 0.17"}, {"n > 2 \u00d7 mean", "1.5 \u00d7 mean", "2 \u00d7 mean (main)", "2.5 \u00d7 mean", "W = 1.00", "W = 0.10"}};
        for (int k = 0; k < sets.length; k++) {
            double[] v = sets[k], lim = {v[1], v[2], v[3]}, w = {v[4], v[5], v[6], v[7]};
            StudyEngine e = new StudyEngine(settings());
            if (k > 0) { e.set.relativeWeights = v[0] == 1; e.set.weightLimits = lim; e.set.weightValues = w; }
            e.aqi = read(d, iso(2024, 2024), e.set, new ArrayList<>());
            e.back = tracks(2024, 2024, true);
            e.compute(null);
            List<StudyTables.Table> all = new StudyTables(e).all();
            StringBuilder bad = new StringBuilder();
            for (int s = 0; s <= 4; s++) {
                List<StudyEngine.Cell> cells = e.seasonCells.get(s);
                double sum = 0, unit = 1;
                for (StudyEngine.Cell c : cells) sum += c.n;
                if (v[0] == 1) unit = sum / cells.size();
                double[] peak = {Double.NaN, Double.NaN, Double.NaN};
                int full = 0, hours = 0;
                for (StudyEngine.Cell c : cells) {
                    if (c.weight != rule(c.n, lim, w, unit, lim[2])) bad.append(" weight n=").append(c.n);
                    if (c.days < e.set.minDays) continue;
                    if (c.n > lim[2] * unit) { full++; hours += c.n; }
                    for (int q = 0; q < 3; q++) peak[q] = Math.max(Double.isNaN(peak[q]) ? 0 : peak[q], c.cwt * rule(c.n, lim, w, unit, lim[2] + (q - 1) * v[8]));
                }
                if (e.cellSummaries.get(s).full != full) bad.append(" full ").append(s);
                if (s == 4) continue;
                StudyEngine.SensSeason r = e.sensitivity.get(s);
                if (!Arrays.equals(peak, r.cutPeak) || r.fullHours != hours || r.weightCounts[0] != full || Arrays.stream(r.weightCounts).sum() != r.mapped5) bad.append(" sensitivity ").append(s);
            }
            check(bad.length() == 0, "weights " + Arrays.toString(v) + bad);
            String[] t3 = table(all, "table3_support").head, t7 = table(all, "table7_cutoff").head, s1 = table(all, "tableS1_weights").head;
            check(Arrays.equals(heads[k], new String[]{t3[3], t7[1], t7[2], t7[3], s1[1], s1[4]}), "headings of the weights: " + t3[3] + ", " + t7[1] + ", " + s1[4]);
            if (k == 2) {
                String notes = table(all, "table3_support").note + table(all, "table7_cutoff").note + table(all, "tableS1_weights").note + table(all, "tableS2_hours").note + new StudyExport(e).readme();
                check(!notes.contains("81") && !notes.contains("0.72") && !notes.contains("0.05") && notes.contains("mean number of positions") && !numbers(e).contains("n \u2265") && numbers(e).contains("(n > 3 \u00d7 mean, \u2265 5 dates)"),
                        "relative weights in notes, key numbers and README: " + notes);
                check(new StudyExport(e).readme().contains("1.00 for n > 3 x mean, 0.70 for n > 1.5 x mean, 0.42 for n > 1 x mean, otherwise 0.17"), "README records the weights");
            }
        }
        double[] ok = {1, .72, .42, .05};
        check(StudyEngine.weightError(false, new double[]{10, 20, 80}, ok) == null && StudyEngine.weightError(true, new double[]{1, 1.5, 3}, ok) == null, "valid weights");
        check(StudyEngine.weightError(false, new double[]{0, 20, 80}, ok).contains("above 0") && StudyEngine.weightError(false, new double[]{20, 20, 80}, ok).contains("increase")
                && StudyEngine.weightError(false, new double[]{10, 20.5, 80}, ok).contains("whole") && StudyEngine.weightError(true, new double[]{1, Double.NaN, 3}, ok) != null
                && StudyEngine.weightError(false, new double[]{10, 20, 80}, new double[]{1.2, .7, .4, 0}).contains("between 0 and 1") && StudyEngine.weightError(false, new double[]{10, 20, 80}, new double[]{1, .4, .7, 0}).contains("fewer"), "wrong weights are refused with a reason");
    }

    static void checks(File d) throws Exception {
        StudyEngine.Settings dhaka = new StudyEngine.Settings(), here = settings();
        StudyEngine.Tracks t = tracks(2024, 2024, true);
        String r = StudyEngine.receptorNote(dhaka, t), u = StudyEngine.utcNote(dhaka, t);
        check(r != null && r.contains("45.000, 10.000") && u != null && u.contains("UTC+6") && u.contains("UTC+1"), "default settings with trajectories from elsewhere: receptor and UTC are reported: " + r + " " + u);
        check(Arrays.equals(StudyEngine.wrongReceptor(dhaka, t), new double[]{45, 10}), "the start point is offered as receptor");
        t.lat[0][0] = 60; t.lon[1][0] = -100;
        check(StudyEngine.receptorNote(here, t) == null && StudyEngine.utcNote(here, t) == null, "single odd files do not matter: the median start point counts");
        here.utcOffset = 4;
        check(StudyEngine.utcNote(here, t) != null, "3 h difference is reported");
        here.utcOffset = 3;
        check(StudyEngine.utcNote(here, t) == null, "2 h difference is accepted (summer time)");
        here.lat0 = -21; here.lon0 = -175; here.utcOffset = 13;
        check(StudyEngine.utcNote(here, null) == null, "UTC+13 at 175 W is right");
        StudyEngine.Tracks f = tracks(2024, 2024, true);
        for (int i = 0; i < f.n(); i++) { f.lat[i][0] = -21; f.lon[i][0] = i % 2 == 0 ? 179.99f : -179.99f; }
        here.lon0 = 180; here.utcOffset = 12;
        check(StudyEngine.receptorNote(here, f) == null, "start points on both sides of the date line");

        StudyEngine.Settings s = settings();
        StudyEngine.Aqi a = read(d, iso(2024, 2024), s, new ArrayList<>());
        double[] v = a.value.clone();
        Arrays.sort(v);
        s.high = v[v.length - 1];
        check(StudyEngine.limitNote(s, a).contains("No day"), "no day above the limit");
        s.high = v[v.length - 4];
        check(StudyEngine.limitNote(s, a).matches("Only [1-3] of 366 days.*"), "fewer than 1 % of the days: " + StudyEngine.limitNote(s, a));
        s.high = 150;
        check(StudyEngine.limitNote(s, a) == null, "enough days above the limit");
        check(StudyEngine.memoryNote("Ward clustering", 4.0 * 14612 * 14612, 14612, 1L << 30) == null && StudyEngine.memoryNote("Ward clustering", 4.0 * 25000 * 25000, 25000, 1L << 31).contains("25,000 trajectories needs about 2.3 GB")
                && StudyEngine.memoryNote("Ward clustering", 4.0 * 70000 * 70000, 70000, 1L << 40) != null, "too many trajectories for the memory are reported before clustering");
    }

    static String show(StudyEngine.Settings s) throws Exception {
        StringBuilder b = new StringBuilder();
        for (java.lang.reflect.Field f : StudyEngine.Settings.class.getFields()) { Object v = f.get(s); b.append(f.getName()).append('=').append(v instanceof double[] ? Arrays.toString((double[]) v) : v).append(' '); }
        return b.toString();
    }

    /** The Inputs & Settings page without a window. */
    static void inputs(File d) throws Exception {
        java.util.prefs.Preferences p = java.util.prefs.Preferences.userRoot().node("trajectorymap-test-" + System.nanoTime()); // own node: two test runs at the same time
        try {
            p.clear();
            String preset = show(new StudyEngine.Settings());
            StudyInputs in = new StudyInputs(p, "");
            check(in.save() == null && show(StudyInputs.settings(p)).equals(preset), "the untouched page saves the default settings");

            in = new StudyInputs(p, "");
            check(!in.toAqi.isEnabled(), "AQI needs no conversion");
            in.quantity.setSelectedItem("PM2.5 (\u00b5g/m\u00b3)");
            check(in.hi.getText().equals("55.4") && in.vhi.getText().equals("125.4") && in.classes.isSelected() && in.toAqi.isEnabled(), "PM2.5 sets its limits and colour classes");
            in.toAqi.doClick();
            check(in.hi.getText().equals("150") && in.vhi.getText().equals("200") && !in.classes.isSelected(), "conversion sets the AQI limits");
            check(in.save() == null && StudyInputs.settings(p).toUsAqi && StudyInputs.settings(p).quantity.equals("PM2.5 (\u00b5g/m\u00b3)"), "conversion is saved");
            in.quantity.setSelectedItem("PM10 (\u00b5g/m\u00b3)");
            in.toAqi.doClick();
            check(in.hi.getText().equals("254") && in.vhi.getText().equals("354"), "PM10 without conversion");
            in.hi.setText("50,5"); in.vhi.setText("100");
            check(in.save() == null && StudyInputs.settings(p).high == 50.5, "own limits, decimal comma");
            in = new StudyInputs(p, "");
            check(in.save() == null && StudyInputs.settings(p).high == 50.5 && StudyInputs.settings(p).autoClasses, "own limits stay when the page is opened again");

            String before = show(StudyInputs.settings(p));
            in.quantity.setSelectedItem("NO2 (ppb)");
            String m = in.save();
            check(in.hi.getText().isEmpty() && m != null && m.contains("NO2 (ppb)") && !in.toAqi.isEnabled() && show(StudyInputs.settings(p)).equals(before), "a gas needs own limits; nothing is saved before: " + m);
            in.hi.setText("40"); in.vhi.setText("30");
            check(in.save().contains("very high"), "very high below high is refused");
            in.vhi.setText("60"); in.dateCol.setText("2"); in.valueCol.setText("NO2 mean"); in.order.setSelectedItem("MDY");
            in.trajstatW.doClick();
            check(in.save() == null, "gas with own limits");
            StudyEngine.Settings s = StudyInputs.settings(p);
            check(s.relativeWeights && Arrays.equals(s.weightLimits, new double[]{1, 1.5, 3}) && Arrays.equals(s.weightValues, new double[]{1, .7, .42, .17}) && s.dateColumn.equals("2") && s.valueColumn.equals("NO2 mean") && s.dateOrder.equals("MDY"), "TrajStat weights and columns are saved");
            in.wl[1].setText("0.5");
            check(in.save().contains("weights: The limits must increase"), "wrong weight limits are refused");
            in.wMode.setSelectedIndex(0);
            check(in.wl[2].getText().equals("80") && in.wv[1].getText().equals("0.72") && in.save() == null && !StudyInputs.settings(p).relativeWeights, "the study weights come back");
        } finally { p.removeNode(); }

        File box = new File(d, "box");
        box.mkdir();
        text(box, "pm.txt", "Date;PM2.5 (\u00b5g/m\u00b3)\n1.1.2024;5\n");
        text(box, "other.csv", "Date,Temperature\n2024-01-01,5\n");
        check(StudyFrame.findAqi(box, 1, "PM2.5 (\u00b5g/m\u00b3)").getName().equals("pm.txt") && StudyFrame.findAqi(box, 1, "AQI") == null, "the daily file is found by the quantity");
        text(box, "city.csv", "date\tDhakaAQI\n2024-01-01\t5\n");
        check(StudyFrame.findAqi(box, 1, "AQI").getName().equals("city.csv"), "the AQI file is found");
    }
}
