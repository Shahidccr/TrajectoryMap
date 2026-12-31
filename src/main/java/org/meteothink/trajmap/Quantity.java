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

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The daily quantity of the study: its name and unit, and the words used for it in figures, tables and file names. */
public class Quantity {

    public static final String[] LIST = {"AQI", "PM2.5 (\u00b5g/m\u00b3)", "PM10 (\u00b5g/m\u00b3)", "NO2 (ppb)", "O3 (ppb)", "SO2 (ppb)", "CO (ppm)"};

    public final String name, unit;      // the unit may be empty

    /** "PM2.5 (unit)" or a name alone; an empty text means AQI. */
    public Quantity(String label) {
        String s = label.replaceAll("\\p{Cntrl}", " ").trim();
        Matcher m = Pattern.compile("(.*\\S)\\s*\\(([^()]*)\\)").matcher(s);
        boolean two = m.matches();
        name = two ? m.group(1) : s.isEmpty() ? "AQI" : s;
        unit = two ? m.group(2).trim() : "";
    }

    public boolean isAqi() { return name.equalsIgnoreCase("AQI") && unit.isEmpty(); }

    public String label() { return unit.isEmpty() ? name : name + " (" + unit + ")"; }

    /** The name as part of file, sheet and column names. */
    public String fileName() { return name.replaceAll("[^\\p{L}\\p{N}.-]+", "_").replaceAll("^[_.]+|[_.]+$", ""); }

    /** The unit, or "points" for an index. */
    public String points() { return unit.isEmpty() ? "points" : unit; }

    /** A text written for AQI in the words of this quantity: "AQI" alone becomes the label, "AQI points" the unit, any other AQI the name. */
    public String text(String s) {
        if (isAqi()) return s;
        if (s.equals("AQI")) return label();
        Matcher m = Pattern.compile("AQI( index)?( points)?").matcher(s);
        StringBuffer b = new StringBuffer();
        while (m.find()) m.appendReplacement(b, Matcher.quoteReplacement(m.group(2) == null ? name : unit.isEmpty() ? name + " points" : unit));
        return m.appendTail(b).toString();
    }

    /** Whole numbers as they are, others with one decimal. */
    public static String number(double v) { return String.format(Locale.ROOT, v == Math.rint(v) ? "%.0f" : "%.1f", v); }

    /** The number with its unit. */
    public String value(double v) { return with(number(v)); }

    public String with(String number) { return unit.isEmpty() ? number : number + " " + unit; }

    /** High and very high limit: the US AQI limits of "Unhealthy" and "Very Unhealthy"; null = the user sets them. */
    public static double[] limits(String label) {
        Quantity q = new Quantity(label);
        return q.isAqi() ? new double[]{150, 200} : q.pm() == 25 ? new double[]{55.4, 125.4} : q.pm() == 10 ? new double[]{254, 354} : null;
    }

    /** 25 or 10 for PM2.5 or PM10 in micrograms per cubic metre, else 0. */
    public int pm() {
        String u = unit.toLowerCase(Locale.ROOT).replaceAll("[\u00b5\u03bc]", "u").replace("\u00b3", "3").replaceAll("[\\s^]", "");
        if (!u.equals("ug/m3") && !u.equals("ugm-3")) return 0;
        return key(name).equals("pm25") ? 25 : key(name).equals("pm10") ? 10 : 0;
    }

    /** A column or quantity name without unit, spaces, dots and case, for comparison. */
    static String key(String s) { return s.toLowerCase(Locale.ROOT).replaceAll("[(\\[].*", "").replaceAll("[\\s_.\"]", ""); }

    // EPA breakpoints of 2024 (40 CFR Part 58, Appendix G): lowest and highest concentration and index of each category
    private static final double[][] PM25 = {{0, 9, 0, 50}, {9.1, 35.4, 51, 100}, {35.5, 55.4, 101, 150}, {55.5, 125.4, 151, 200}, {125.5, 225.4, 201, 300}, {225.5, 325.4, 301, 500}},
            PM10 = {{0, 54, 0, 50}, {55, 154, 51, 100}, {155, 254, 101, 150}, {255, 354, 151, 200}, {355, 424, 201, 300}, {425, 604, 301, 500}};

    /** US AQI of a 24 h mean of PM2.5 or PM10; the last category is extended above its top. */
    public static double usAqi(double conc, boolean pm25) {
        if (!(conc >= 0)) return Double.NaN;
        double c = BigDecimal.valueOf(conc).setScale(pm25 ? 1 : 0, RoundingMode.DOWN).doubleValue();
        double[][] t = pm25 ? PM25 : PM10;
        int i = 0;
        while (i < t.length - 1 && c > t[i][1]) i++;
        return Math.round((t[i][3] - t[i][2]) / (t[i][1] - t[i][0]) * (c - t[i][0]) + t[i][2]);
    }
}
