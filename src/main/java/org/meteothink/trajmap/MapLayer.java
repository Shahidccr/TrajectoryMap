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

/**
 * Represents a togglable layer in the map panel.
 * Used by the layer list in the main frame.
 */
public class MapLayer {
    public enum LayerType {
        COASTLINE, BOUNDARY, GRID_LINES, TRAJECTORY, GRID_ANALYSIS, EMISSION, GIS_OBJECTS, CLUSTER
    }

    private String name;
    private LayerType type;
    private boolean visible;
    private int order; // drawing order (lower = drawn first = behind)
    /** Trajectory layers: the folder group they show (null = all trajectories). */
    public String group;

    public MapLayer(String name, LayerType type, boolean visible, int order) {
        this.name = name;
        this.type = type;
        this.visible = visible;
        this.order = order;
    }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public LayerType getType() { return type; }
    public boolean isVisible() { return visible; }
    public void setVisible(boolean visible) { this.visible = visible; }
    public int getOrder() { return order; }
    public void setOrder(int order) { this.order = order; }

    @Override
    public String toString() {
        return (visible ? "[X] " : "[O] ") + name;
    }
}
