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

import java.util.*;

/**
 * Season, month and start-height filter of the loaded trajectories (side panel of Trajectory Map).
 * Season and month are those of the trajectory start time in the file (UTC). A new filter accepts everything.
 */
public final class TrajectoryFilter {

    /** A named set of months. */
    public static final class Season {
        public final String name;
        private final boolean[] in;       // index 0 = January
        Season(String name, boolean[] in) { this.name = name; this.in = in; }
        public boolean has(int month) { return month >= 1 && month <= 12 && in[month - 1]; }
        @Override public String toString() { return name; }
    }

    public Season season;                 // null = all
    public int month;                     // 1-12, 0 = all
    public long height = -1;              // m above ground, -1 = all

    public boolean active() { return season != null || month != 0 || height >= 0; }

    public boolean accepts(TdumpParser.Trajectory t) {
        return (season == null || season.has(t.startMonth)) && (month == 0 || t.startMonth == month)
                && (height < 0 || Math.round(t.startAlt) == height);
    }

    /** Short description for layer names and exported settings, e.g. "Pre-monsoon (Mar-May), 500 m". */
    @Override public String toString() {
        List<String> a = new ArrayList<>();
        if (season != null) a.add(season.name);
        if (month != 0) a.add(monthName(month));
        if (height >= 0) a.add(height + " m");
        return a.isEmpty() ? "all" : String.join(", ", a);
    }

    public static String monthName(int month) { return SeasonalReport.seasonNames(3)[month - 1]; }

    /** Seasons of the built-in schemes, each set of months once. */
    public static List<Season> seasons() {
        List<Season> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (int scheme : new int[]{0, 1, 4, 2}) {
            String[] names = SeasonalReport.seasonNames(scheme);
            int[] map = SeasonalReport.monthMap(scheme);
            for (int s = 0; s < names.length; s++) {
                boolean[] in = new boolean[12];
                for (int m = 0; m < 12; m++) in[m] = map[m] == s;
                if (seen.add(Arrays.toString(in))) out.add(new Season(names[s].replaceAll(" - [^(]*\\(", " ("), in));
            }
        }
        return out;
    }

    /** Months (1-12) in which the trajectories start. */
    public static SortedSet<Integer> months(List<TdumpParser.Trajectory> ts) {
        SortedSet<Integer> s = new TreeSet<>();
        for (TdumpParser.Trajectory t : ts) if (t.startMonth >= 1 && t.startMonth <= 12) s.add(t.startMonth);
        return s;
    }

    /** Start heights of the trajectories, rounded to 1 m. */
    public static SortedSet<Long> heights(List<TdumpParser.Trajectory> ts) {
        SortedSet<Long> s = new TreeSet<>();
        for (TdumpParser.Trajectory t : ts) if (t.startAlt >= 0) s.add(Math.round(t.startAlt));
        return s;
    }
}
