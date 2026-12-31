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
import org.meteoinfo.geo.plugin.IApplication;
import javax.swing.*;
import java.util.ArrayList;
import java.util.List;

/**
 * MeteoInfoMap plugin entry point for TrajectoryMap.
 * Adds a "AQI & Transport Study..." item to the Plugin menu.
 */
public class StudyPlugin implements IPlugin {

    private String name = TrajectoryMapPlugin.NAME;
    private String author = HelpDialog.AUTHOR;
    private String version = HelpDialog.VERSION;
    private String description = "HYSPLIT trajectory maps, clusters, PSCF and CWT, and the AQI & Transport Study (figures, tables and GIS layers from a daily AQI series).";
    private IApplication application;
    private List<JMenuItem> added = new ArrayList<>();

    @Override public String getName() { return name; }
    @Override public void setName(String name) { this.name = name; }
    @Override public String getAuthor() { return author; }
    @Override public void setAuthor(String author) { this.author = author; }
    @Override public String getVersion() { return version; }
    @Override public void setVersion(String version) { this.version = version; }
    @Override public String getDescription() { return description; }
    @Override public void setDescription(String description) { this.description = description; }
    @Override public IApplication getApplication() { return application; }
    @Override public void setApplication(IApplication application) { this.application = application; }

    @Override
    public void load() {
        added = TrajectoryMapPlugin.addMenuItems(application.getPluginMenu());
    }

    @Override
    public void unload() {
        for (JMenuItem mi : added) application.getPluginMenu().remove(mi);
        added = new ArrayList<>();
    }
}
