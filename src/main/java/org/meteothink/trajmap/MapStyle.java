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

import java.awt.Color;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * All user-adjustable colours of the map: grid colour ramp, trajectories,
 * emission sources and the base map.
 */
public class MapStyle {

    /** Named colour ramps (low -> high). */
    public static final Map<String, Color[]> PALETTES = new LinkedHashMap<>();
    static {
        PALETTES.put("Yellow-Orange-Red", c("#ffffcc", "#ffeda0", "#fed976", "#feb24c", "#fd8d3c",
                "#fc4e2a", "#e31a1c", "#bd0026", "#800026"));
        PALETTES.put("Rainbow (Jet)", c("#00007f", "#0000ff", "#007fff", "#00ffff", "#7fff7f",
                "#ffff00", "#ff7f00", "#ff0000", "#7f0000"));
        PALETTES.put("Blue-White-Red", c("#2166ac", "#67a9cf", "#d1e5f0", "#f7f7f7", "#fddbc7",
                "#ef8a62", "#b2182b"));
        PALETTES.put("Spectral", c("#3288bd", "#66c2a5", "#abdda4", "#e6f598", "#fee08b",
                "#fdae61", "#f46d43", "#d53e4f"));
        PALETTES.put("Viridis", c("#440154", "#482878", "#3e4989", "#31688e", "#26828e",
                "#1f9e89", "#35b779", "#6ece58", "#b5de2b", "#fde725"));
        PALETTES.put("Plasma", c("#0d0887", "#5302a3", "#8b0aa5", "#b83289", "#db5c68",
                "#f48849", "#febd2a", "#f0f921"));
        PALETTES.put("Green-Yellow-Red (AQI)", c("#00e400", "#ffff00", "#ff7e00", "#ff0000",
                "#8f3f97", "#7e0023"));
        PALETTES.put("Blues", c("#f7fbff", "#c6dbef", "#9ecae1", "#6baed6", "#3182bd", "#08519c"));
        PALETTES.put("Greens", c("#f7fcf5", "#c7e9c0", "#a1d99b", "#74c476", "#31a354", "#006d2c"));
        PALETTES.put("Purples", c("#fcfbfd", "#dadaeb", "#bcbddc", "#9e9ac8", "#756bb1", "#54278f"));
        PALETTES.put("Grayscale", c("#f0f0f0", "#bdbdbd", "#737373", "#252525"));
    }

    private static Color[] c(String... hex) {
        Color[] out = new Color[hex.length];
        for (int i = 0; i < hex.length; i++) out[i] = Color.decode(hex[i]);
        return out;
    }

    // --- Grid analysis (heatmap) ---
    public String gridPalette = "Yellow-Orange-Red";
    public boolean reverse = false;
    public int classes = 0;                       // 0 = continuous, else number of colour steps
    public double minValue = Double.NaN;          // NaN = automatic from data
    public double maxValue = Double.NaN;
    public float gridAlpha = 0.6f;
    public boolean smoothGrid = true;             // bilinear smooth shading instead of square cells
    public boolean showCellEdges = false;         // outline each grid cell

    // --- Trajectories ---
    public boolean trajMultiColor = true;
    public Color trajColor = new Color(0, 0, 200);
    public float trajWidth = 1.5f;
    public boolean trajMarkers = true;

    // --- Emission inventory ---
    public boolean emissionUseGridPalette = false;
    public String emissionPalette = "Purples";
    public float emissionAlpha = 0.75f;

    // --- Base map ---
    public Color background = new Color(240, 248, 255);
    public Color coastline = new Color(60, 60, 60);
    public Color border = new Color(120, 120, 120);
    public Color stationColor = new Color(0, 100, 255);

    public MapStyle copy() {
        MapStyle s = new MapStyle();
        s.gridPalette = gridPalette; s.reverse = reverse; s.classes = classes;
        s.minValue = minValue; s.maxValue = maxValue; s.gridAlpha = gridAlpha;
        s.smoothGrid = smoothGrid; s.showCellEdges = showCellEdges;
        s.trajMultiColor = trajMultiColor; s.trajColor = trajColor; s.trajWidth = trajWidth;
        s.trajMarkers = trajMarkers;
        s.emissionUseGridPalette = emissionUseGridPalette; s.emissionPalette = emissionPalette;
        s.emissionAlpha = emissionAlpha;
        s.background = background; s.coastline = coastline; s.border = border;
        s.stationColor = stationColor;
        return s;
    }

    /** Colour for a normalised value 0..1 on the grid ramp (respects reverse and classes). */
    public Color gridColor(double t) {
        return rampColor(PALETTES.getOrDefault(gridPalette, PALETTES.values().iterator().next()),
                t, reverse, classes);
    }

    public Color emissionColor(double t) {
        if (emissionUseGridPalette) return gridColor(t);
        return rampColor(PALETTES.getOrDefault(emissionPalette, PALETTES.get("Purples")),
                0.25 + 0.75 * t, false, 0);
    }

    public static Color rampColor(Color[] ramp, double t, boolean reverse, int classes) {
        if (Double.isNaN(t)) t = 0;
        t = Math.max(0, Math.min(1, t));
        if (reverse) t = 1 - t;
        if (classes > 1) {
            int k = Math.min(classes - 1, (int) (t * classes));
            t = (double) k / (classes - 1);
        }
        double pos = t * (ramp.length - 1);
        int i = Math.min(ramp.length - 2, (int) pos);
        double f = pos - i;
        Color a = ramp[i], b = ramp[i + 1];
        return new Color(
                (int) Math.round(a.getRed() + f * (b.getRed() - a.getRed())),
                (int) Math.round(a.getGreen() + f * (b.getGreen() - a.getGreen())),
                (int) Math.round(a.getBlue() + f * (b.getBlue() - a.getBlue())));
    }
}
