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

/** Parameters controlling the analysis grid (cell size, extent, PSCF criterion). */
public class GridSettings {
    public double cellSize = 0.5;          // degrees
    public boolean autoExtent = true;      // fit grid to trajectories
    public double margin = 1.0;            // degrees added around trajectories when automatic
    public double minLon = 60, maxLon = 110, minLat = 5, maxLat = 40;
    /** Shift the automatic grid so the receptor (trajectory start point) is at a cell centre. */
    public boolean centerOnReceptor = true;
    /** Count every cell the trajectory line crosses (time-weighted), not only hourly endpoints. */
    public boolean countAlongLines = false;

    public boolean pscfUsePercentile = true;
    public double pscfPercentile = 75;     // %
    public double pscfValue = 0;           // used when pscfUsePercentile is false

    public GridSettings copy() {
        GridSettings g = new GridSettings();
        g.cellSize = cellSize; g.autoExtent = autoExtent; g.margin = margin;
        g.minLon = minLon; g.maxLon = maxLon; g.minLat = minLat; g.maxLat = maxLat;
        g.centerOnReceptor = centerOnReceptor;
        g.countAlongLines = countAlongLines;
        g.pscfUsePercentile = pscfUsePercentile; g.pscfPercentile = pscfPercentile; g.pscfValue = pscfValue;
        return g;
    }

    public GridAnalysis.GridConfig buildConfig(TdumpParser.TdumpData data) {
        GridAnalysis.segmentMode = countAlongLines;
        if (autoExtent || data == null) {
            double[] rc = centerOnReceptor ? receptor(data) : null;
            if (rc == null) return GridAnalysis.autoGrid(data, cellSize, margin);
            // cell edges at receptor +/- half a cell, then whole cells outward to cover the data
            double lo0 = rc[1] - cellSize / 2, la0 = rc[0] - cellSize / 2;
            double a = lo0 - Math.ceil((lo0 - (data.getMinLon() - margin)) / cellSize - 1e-9) * cellSize;
            double b = lo0 + Math.ceil(((data.getMaxLon() + margin) - lo0) / cellSize - 1e-9) * cellSize;
            double c = la0 - Math.ceil((la0 - (data.getMinLat() - margin)) / cellSize - 1e-9) * cellSize;
            double d = la0 + Math.ceil(((data.getMaxLat() + margin) - la0) / cellSize - 1e-9) * cellSize;
            return new GridAnalysis.GridConfig(a, b, c, d, cellSize);
        }
        double a = Math.floor(minLon / cellSize) * cellSize, b = Math.ceil(maxLon / cellSize) * cellSize;
        double c = Math.floor(minLat / cellSize) * cellSize, d = Math.ceil(maxLat / cellSize) * cellSize;
        return new GridAnalysis.GridConfig(a, b, c, d, cellSize);
    }

    /** The receptor: the start point shared by most trajectories (null if none). */
    public static double[] receptor(TdumpParser.TdumpData data) {
        if (data == null || data.trajectories.isEmpty()) return null;
        Map<String, Integer> count = new HashMap<>();
        String best = null;
        for (TdumpParser.Trajectory t : data.trajectories) {
            String k = String.format(Locale.ROOT, "%.3f,%.3f", t.startLat, t.startLon);
            int n = count.merge(k, 1, Integer::sum);
            if (best == null || n > count.get(best)) best = k;
        }
        String[] p = best.split(",");
        return new double[]{Double.parseDouble(p[0]), Double.parseDouble(p[1])};
    }

    /** PSCF threshold for the given concentrations (percentile of valid values, or a fixed value). */
    public double pscfThreshold(double[] conc) {
        if (!pscfUsePercentile) return pscfValue;
        double[] v = java.util.Arrays.stream(conc).filter(x -> !Double.isNaN(x)).sorted().toArray();
        if (v.length == 0) return 0;
        double pos = pscfPercentile / 100.0 * (v.length - 1);
        int i = (int) Math.floor(pos);
        if (i >= v.length - 1) return v[v.length - 1];
        return v[i] + (pos - i) * (v[i + 1] - v[i]);
    }
}
