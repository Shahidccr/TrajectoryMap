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
 * Adds a "Trajectory Map..." item to the Plugin menu.
 */
public class TrajectoryMapPlugin implements IPlugin {

    /** One name for both entries. MeteoInfoMap shows it as a switch next to the menu items that open the windows. */
    static final String NAME = "TrajectoryMap on/off";
    private String name = NAME;
    private String author = HelpDialog.AUTHOR;
    private String version = HelpDialog.VERSION;
    private String description = "Trajectory-based receptor modeling (Frequency, CFA, CWT, PSCF, "
            + "RTWC, SQRT-CWT), event analysis, emission inventory, GIS editing, Focus/Peak grid analysis, "
            + "and the AQI & Transport Study.";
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
        added = addMenuItems(application.getPluginMenu());
    }

    @Override
    public void unload() {
        for (JMenuItem mi : added) application.getPluginMenu().remove(mi);
        added = new ArrayList<>();
    }

    /**
     * Adds both tools, whichever plugin class is enabled: MeteoInfoMap registers only the first plugin class
     * it finds in a jar. Items already in the menu are left alone. Returns the items added.
     */
    static List<JMenuItem> addMenuItems(JMenu menu) {
        List<JMenuItem> out = new ArrayList<>();
        addItem(menu, out, "Trajectory Map...", () -> new TrajectoryMapFrame().setVisible(true));
        addItem(menu, out, "AQI & Transport Study...", () -> new StudyFrame().setVisible(true));
        return out;
    }

    private static void addItem(JMenu menu, List<JMenuItem> out, String text, Runnable open) {
        for (int i = 0; i < menu.getItemCount(); i++) {
            JMenuItem existing = menu.getItem(i);
            if (existing != null && text.equals(existing.getText())) return;
        }
        JMenuItem mi = new JMenuItem(text);
        mi.addActionListener(e -> SwingUtilities.invokeLater(open));
        menu.add(mi);
        out.add(mi);
    }
}
