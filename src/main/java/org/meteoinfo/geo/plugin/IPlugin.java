package org.meteoinfo.geo.plugin;

/**
 * Stub interface for compilation — MeteoInfoMap provides the real one at runtime.
 */
public interface IPlugin {
    String getName();
    void setName(String name);
    String getAuthor();
    void setAuthor(String author);
    String getVersion();
    void setVersion(String version);
    String getDescription();
    void setDescription(String description);
    IApplication getApplication();
    void setApplication(IApplication application);
    void load();
    void unload();
}
