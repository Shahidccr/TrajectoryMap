package org.meteoinfo.geo.plugin;

import javax.swing.*;

/**
 * Stub interface for compilation — MeteoInfoMap provides the real one at runtime.
 * getMapView and getMapDocument return MapView and LayersLegend there; the plugin does not use them.
 */
public interface IApplication {
    Object getMapView();
    Object getMapDocument();
    JMenuBar getMainMenuBar();
    JMenu getPluginMenu();
    JPanel getToolBarPanel();
    AbstractButton getCurrentTool();
    void setCurrentTool(AbstractButton tool);
    JProgressBar getProgressBar();
    JLabel getProgressBarLabel();
    void openProjectFile(String filePath);
}
