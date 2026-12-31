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

import java.awt.GraphicsEnvironment;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.prefs.Preferences;

/** The plugin's default font for figures, tables and layout pages (Times New Roman unless the user picks another). */
public final class Fonts {
    private Fonts() {}

    static final Preferences PREFS = Preferences.userNodeForPackage(Fonts.class).node("fonts");
    public static final String PREFERRED = "Times New Roman";

    public static String FAMILY = resolve(PREFS.get("family", PREFERRED));

    static Set<String> available() {
        try { return new HashSet<>(Arrays.asList(GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames())); }
        catch (Throwable t) { return new HashSet<>(); }
    }

    /** The named family if it is installed, else the closest serif substitute. */
    public static String resolve(String want) {
        Set<String> f = available();
        if (f.isEmpty() || f.contains(want)) return want;
        if (PREFERRED.equals(want)) {
            for (String s : new String[]{"Liberation Serif", "Tinos", "Nimbus Roman", "Nimbus Roman No9 L", "DejaVu Serif"}) if (f.contains(s)) return s;
            return "Serif";
        }
        return want;
    }

    public static void setDefault(String family) {
        FAMILY = resolve(family);
        PREFS.put("family", family);
        StudyFigures.family = FAMILY;
    }
}
