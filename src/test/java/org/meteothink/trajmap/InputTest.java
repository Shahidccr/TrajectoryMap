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
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.meteothink.trajmap.SmokeTest.check;
import static org.meteothink.trajmap.SmokeTest.error;
import static org.meteothink.trajmap.SmokeTest.tdump;
import static org.meteothink.trajmap.SmokeTest.text;

/** Daily files as people write them, damaged and hostile files, and exports that must not lose a file. Part of SmokeTest. */
public class InputTest {

    static void run() throws Exception {
        File d = Files.createTempDirectory("trajmap").toFile();
        dailyFile(d);
        study(d);
        damaged(d);
        output(d);
        delete(d);
    }

    static void delete(File f) {
        File[] in = f.listFiles();
        if (in != null) for (File x : in) delete(x);
        f.delete();
    }

    static TdumpParser.Trajectory start(int y, int m, int d, int h) {
        TdumpParser.Trajectory t = new TdumpParser.Trajectory();
        t.startYear = y; t.startMonth = m; t.startDay = d; t.startHour = h;
        return t;
    }

    static void dailyFile(File d) throws Exception {
        ConcentrationData q = ConcentrationData.read(text(d, "q.csv", "Date,Place,PM10\n2024-01-01,\"Dhaka, BD\",\"1,234.5\"\n2024-01-02,\"Dhaka, BD\",\"35,5\"\nTotal,,1270\n"));
        check(q.valueColumns.equals(Arrays.asList("Place", "PM10")) && q.rowValues.get(0)[1] == 1234.5 && q.rowValues.get(1)[1] == 35.5, "quoted commas in a CSV file");
        check(q.rowValues.size() == 2 && q.skipped == 1 && q.firstSkipped.equals("Total"), "a Total row is left out and counted");

        List<TdumpParser.Trajectory> two = Arrays.asList(start(2024, 1, 1, 12), start(2024, 1, 1, 18));
        ConcentrationData day = ConcentrationData.read(text(d, "d.csv", "date,AQI\n2024-01-01,100\n2024-01-02,200\n"));
        check(Arrays.equals(day.pair(two).values, new double[]{100, 100}), "days of the file in UTC");
        day.utcOffset = ConcentrationData.utcOffset(90.4);
        check(day.utcOffset == 6 && Arrays.equals(day.pair(two).values, new double[]{100, 200}), "18 UTC is the next day in Dhaka");
        check(ConcentrationData.utcOffset(-74) == -5 && ConcentrationData.utcOffset(2) == 0, "time zone from the longitude");
        double[] v = {100, 200};
        check(TrajectoryMapFrame.specialEvents(two, v, 6, true, 1).length == 1, "events are days of the daily file");
        ConcentrationData hour = ConcentrationData.read(text(d, "h.csv", "time,AQI\n2024-01-01 18:00,1\n2024-01-02 00:00,2\n"));
        hour.utcOffset = 6;
        check(hour.hourly && hour.pair(two).values[0] == 1 && hour.pair(two).values[1] == 2, "hours of the file in local time");

        ConcentrationData n = ConcentrationData.read(text(d, "n.csv", "date,AQI\n2024-01-01,-99\n2024-01-02,200\n2024-01-03,Infinity\n"));
        check(n.negatives(0)[0] == 1 && n.negatives(0)[1] == -99 && Double.isNaN(n.rowValues.get(2)[0]), "values below zero are counted, infinity is missing");
        check(n.pair(two).values[0] == -99, "values below zero are kept when they are wanted");
        n.noNegatives = true;
        check(n.pair(two).matched == 0, "values below zero can count as missing");

        ConcentrationData s = ConcentrationData.read(text(d, "s.csv", "date,PM10,PM10\n2024-01-01,1,2\n"));
        s.column = 1;
        check(s.valueColumns.equals(Arrays.asList("PM10", "PM10 (column 3)")) && s.pair(two).values[0] == 2, "two columns of one name");

        File amb = text(d, "a.csv", "date,AQI\n01/02/2024,5\n03/04/2024,6\n");
        List<TdumpParser.Trajectory> jan = Collections.singletonList(start(2024, 1, 2, 0));
        check(ConcentrationData.read(amb).unclearDate.equals("01/02/2024") && ConcentrationData.read(amb).pair(jan).matched == 0
                && ConcentrationData.read(amb, true).pair(jan).values[0] == 5, "order of day and month can be chosen when the file does not tell it");
        check(ConcentrationData.read(text(d, "b.csv", "date,AQI\n01/02/2024,5\n31/01/2024,6\n")).unclearDate == null, "no question when a date tells the order");
        check(ConcentrationData.dateKey("2024-02-31") == null && ConcentrationData.dateKey("2024-02-29") != null, "31 February is no date");

        File u16 = new File(d, "u.txt");
        Files.write(u16.toPath(), "\uFEFFdate\tAQI\r\n2024-01-01\t35,5\r\n".getBytes(StandardCharsets.UTF_16LE));
        check(ConcentrationData.read(u16).rowValues.get(0)[0] == 35.5, "Unicode text of Excel in the map window");
        StudyEngine.Aqi a = StudyEngine.readAqi(u16, new StudyEngine.Settings(), new ArrayList<>());
        check(a.n == 1 && a.value[0] == 35.5, "Unicode text of Excel in the study");
        check(ConcentrationData.read(text(d, "x.csv", "date,<html><img src=http://x/>\n2024-01-01,1\n")).valueColumns.get(0).equals("< html>< img src=http://x/>"), "names from files are no web pages");
    }

    static void study(File d) throws Exception {
        StudyEngine.Settings set = new StudyEngine.Settings();
        check(StudyEngine.parseDate("2204-01-05", "") == null && StudyEngine.parseDate("2024-01-05", "") != null, "a typing error in the year is no date");
        check(error(() -> StudyEngine.readAqi(text(d, "e.csv", "\n\n"), set, new ArrayList<>())).contains("daily"), "file with empty lines only is reported");
        List<String> notes = new ArrayList<>();
        StudyEngine.readAqi(text(d, "same.csv", "date,AQI,AQI\n2024-01-01,1,2\n"), set, notes);
        check(notes.toString().contains("columns 2, 3"), "two columns of one name are reported in the study");

        check(Double.isNaN(Quantity.usAqi(-5, true)) && Quantity.usAqi(0, true) == 0 && Quantity.usAqi(35.4, true) == 100, "no US AQI below zero");
        set.quantity = "PM2.5 (\u00b5g/m\u00b3)"; set.toUsAqi = true;
        notes.clear();
        StudyEngine.readAqi(text(d, "pm.csv", "date,PM2.5\n2024-01-01,1000\n2024-01-02,20\n"), set, notes);
        check(notes.toString().contains("1 day is above 500"), "US AQI above the table is reported");

        StudyEngine.SeasonDef k = StudyEngine.parseSeasons("Spring: Mar; Early summer: May; Rest: Jan, Feb, Apr, Jun-Dec");
        check(!k.codes[0].equals(k.codes[1]) && k.codes[0].equals("Mar"), "seasons with the same letters keep different names");

        File in = new File(d, "tracks");
        check(in.mkdir(), "folder");
        for (int i = 1; i <= 2; i++) tdump(in, "tdump_" + i, new double[]{24, 2, i, 45, 10, 0.5, 48});
        StudyEngine e = new StudyEngine(new StudyEngine.Settings());
        e.set.clusters = 1;
        e.fwd = StudyEngine.readTracks(Collections.singletonList(in), true, null);
        e.fwd.direction = "forward";
        e.compute(null);
        StudyTables t = new StudyTables(e);
        check(t.summaryText().contains("model top of the 2 forward paths is not known") && !t.summaryText().contains("0 of 2"), "unknown model top is called unknown");
        check(t.tableS4().rows.get(0)[t.tableS4().head.length - 1].equals("\u2014"), "unknown model top in Table S4");
        text(in, "File-Provenance.csv", "file,model_top_m\ntdump_1,20000\ntdump_2,10000\n");
        e.fwd = StudyEngine.readTracks(Collections.singletonList(in), true, null);
        e.fwd.direction = "forward";
        e.compute(null);
        check(new StudyTables(e).summaryText().contains("1 of 2 forward paths use a model top above 10 km"), "known model top is counted");
    }

    static void damaged(File d) throws Exception {
        check(TdumpParser.wrapLon(190) == -170 && Double.isNaN(TdumpParser.wrapLon(Double.POSITIVE_INFINITY)) && Math.abs(TdumpParser.wrapLon(1e300)) <= 180, "huge longitudes end");
        for (double[] bad : new double[][]{{24, 1, 2, 95, 90, 0.5, 6}, {24, 1, 2, 24, 500, 0.5, 6}}) {
            File f = tdump(d, "tdump_bad", bad);
            check(error(() -> TdumpParser.parse(f)).contains("outside the world"), "position outside the world is refused in the map");
            StudyEngine.Tracks t = StudyEngine.readTracks(Collections.singletonList(tracks(d, f)), true, null);
            check(t.n() == 0 && t.skipped.toString().contains("outside the world"), "position outside the world is refused in the study");
        }
        check(error(() -> TdumpParser.parse(text(d, "tdump_g", "2000000000 1\n    GDAS1\n"))).contains("end of file"), "impossible number of weather grids ends");

        File one = tdump(d, "tdump_one", new double[]{24, 1, 2, 24, 90, 0.5, 6}, new double[]{24, 1, 3, 24, 90, 0.5, 6}), copy = new File(d, "tdump_one (1)"),
                other = tdump(d, "tdump_other", new double[]{24, 1, 4, 24, 90, 0.5, 6});
        Files.copy(one.toPath(), copy.toPath());
        TdumpParser.TdumpData all = TdumpParser.parseMultiple(Arrays.asList(one, copy, other));
        check(all.trajectories.size() == 3 && all.copies == 2 && all.trajectories.get(2).id == 3 && all.trajectories.get(2).label.startsWith("3: "), "copies of a file count once");
        Map<File, String> bad = new LinkedHashMap<>();
        check(TdumpParser.parseMultiple(Arrays.asList(one, text(d, "tdump_no", "no"), other), bad).trajectories.size() == 3 && bad.size() == 1, "unreadable files are left out with the reason");

        ByteBuffer s = ByteBuffer.allocate(100 + 8 + 44 + 4 + 32);
        s.putInt(0, 9994).putInt(100, 1).putInt(104, 40);
        s.order(ByteOrder.LITTLE_ENDIAN).putInt(32, 3).putInt(108, 3).putInt(144, 1).putInt(148, 2);
        for (int i = 0; i < 4; i++) s.putDouble(156 + 8 * i, 10 + i);
        File shp = new File(d, "line.shp");
        Files.write(shp.toPath(), s.array());
        check(TdumpParser.parse(shp).trajectories.get(0).points.size() == 2, "small shapefile");
        for (int[] c : new int[][]{{148, Integer.MAX_VALUE}, {148, -1}, {144, 1 << 29}}) {
            try (RandomAccessFile r = new RandomAccessFile(shp, "rw")) { r.write(s.array()); r.seek(c[0]); r.writeInt(Integer.reverseBytes(c[1])); }
            check(error(() -> TdumpParser.parse(shp)).contains("damaged"), "damaged shapefile is reported");
        }

        File cd = new File(d, "cdump");
        DemoCdump.write(cd, java.time.LocalDateTime.of(2024, 1, 1, 0, 0), 1, false, 24, 90, 200, 90);
        byte[] ok = Files.readAllBytes(cd.toPath());
        check(CdumpReader.read(cd).nlat > 1, "small cdump");
        ByteBuffer b = ByteBuffer.wrap(ok);
        int p = 0;
        for (int i = 0; i < 2; i++) p += 8 + b.getInt(p);          // third record: the grid
        for (int v : new int[]{Integer.MAX_VALUE, -3, 0}) {
            byte[] c = ok.clone();
            ByteBuffer.wrap(c).putInt(p + 4, v);
            Files.write(cd.toPath(), c);
            check(error(() -> CdumpReader.read(cd)).contains("damaged"), "cdump with an impossible grid is reported");
        }

        String x = "<?xml version=\"1.0\"?><netcdf location=\"http://127.0.0.1/x\"/>";
        for (String n : new String[]{"a.ncml", "a.xml", "a.nc"}) check(error(() -> MetFieldReader.open(text(d, n, x).getPath())).contains("not supported"), "XML as weather file is refused: " + n);
        check(error(() -> MetFieldReader.open("http://127.0.0.1/x.nc")).contains("no such file"), "web address as weather file is refused");
    }

    private static File tracks(File d, File f) throws Exception {
        File t = new File(d, "one");
        t.mkdir();
        Files.copy(f.toPath(), new File(t, "tdump_bad").toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        return t;
    }

    static void output(File d) throws Exception {
        String[] same = {"+7.63 (5.20 to 9.16)", "-1.5", "+12", "\u2014", "-", "Winter", "5\u201310"}, risky = {"=1+1", "@SUM(A1)", "+cmd|' /C calc'!A0", "-2+3+cmd|' /C calc'!A0", "\t=1"};
        for (String c : same) check(StudyTables.Table.cell(c).equals(c), "table cell stays: " + c);
        for (String c : risky) check(StudyTables.Table.cell(c).replace("\"", "").startsWith("'"), "table cell is no formula: " + c.trim());
        check(StudyTables.Table.cell("cdump, 2 \"b\"").equals("\"cdump, 2 \"\"b\"\"\""), "commas and quotes in a table cell");
        check(KmlExport.esc("a\u0001b<c").equals("ab&lt;c"), "no control characters in KML");

        File svg = text(d, "my map.svg", "<svg/>"), js = SvgGraphics2D.writeIllustratorScript(svg);
        String script = new String(Files.readAllBytes(js.toPath()), StandardCharsets.UTF_8);
        check(script.contains("/my map.svg\"") && !script.contains(d.getName()), "Illustrator script does not hold the folder");

        check(StudyFrame.withExt(new File("MAP.PNG"), "png").getName().equals("MAP.PNG"), "extension in capital letters");
        check(Dialogs.files(new File(d, "map.png"), "_roses.png").get(1).getName().equals("map_roses.png"), "names of the files written beside a map");
        check(Dialogs.replace(null, Collections.singletonList(new File(d, "new.png"))), "no question for a new file");
        File out = new File(d, "export");
        check(out.mkdir() && StudyExport.existing(out).isEmpty(), "empty folder for the export");
        text(out, "README.txt", "mine");
        text(out, "other.txt", "mine");
        check(StudyExport.existing(out).size() == 1, "files that an export would replace are found");
        check(Dialogs.busy(null, "", () -> 5) == 5 && error(() -> Dialogs.busy(null, "", () -> { throw new OutOfMemoryError(); })).contains("memory"), "not enough memory is reported");
        check(!HysplitCluster.exeFolders().toString().replace('\\', '/').contains("C:/hysplit"), "HYSPLIT on drive C needs a yes");
    }
}
