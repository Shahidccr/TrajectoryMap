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

import javax.swing.*;
import java.awt.*;
import java.io.*;
import java.nio.charset.StandardCharsets;

/** Help window: the tutorial, the copyright notice and the licence texts, all read from the plugin jar. */
public final class HelpDialog {
    public static final String VERSION = "1.0.2";
    static final String AUTHOR = "Shahidul Islam";
    public static final String COPYRIGHT = "Copyright (C) 2026 Shahidul Islam <shahidccr@gmail.com>";
    public static final String LICENCE_LINE = "Free software under the GNU Lesser General Public License, version 3 or later.";

    private HelpDialog() {}

    static String resource(String name) {
        try (InputStream in = HelpDialog.class.getResourceAsStream(name)) {
            if (in == null) return null;
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0; ) b.write(buf, 0, n);
            return new String(b.toByteArray(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }

    /** Short text for the About box. */
    public static String aboutText() {
        return "TrajectoryMap plugin, version " + VERSION + "\n\n"
                + "HYSPLIT trajectory and dispersion analysis for MeteoInfoMap:\n"
                + "maps, clustering, PSCF, CWT, RTWC, SQRT-CWT, CFA, and the AQI & Transport Study.\n\n"
                + COPYRIGHT + "\n" + LICENCE_LINE + "\n"
                + "This program comes with ABSOLUTELY NO WARRANTY. See Help > Licence.";
    }

    /** Opens the help window on a tab: 0 = tutorial, 1 = licence. */
    public static void show(Component parent, int tab) {
        Window owner = parent == null ? null : SwingUtilities.getWindowAncestor(parent);
        JDialog d = new JDialog(owner, "TrajectoryMap help", Dialog.ModalityType.MODELESS);
        JTabbedPane tabs = new JTabbedPane();

        JEditorPane tut = new JEditorPane();
        tut.setContentType("text/html");
        tut.setEditable(false);
        String html = resource("tutorial.html");
        tut.setText(html != null ? html : "<html><body>The tutorial is missing from this copy of the plugin.</body></html>");
        tut.setCaretPosition(0);
        tabs.addTab("Tutorial", new JScrollPane(tut));

        String lesser = resource("COPYING.LESSER.txt"), gpl = resource("COPYING.txt");
        JTextArea lic = new JTextArea("TrajectoryMap " + VERSION + "\n" + COPYRIGHT + "\n\n"
                + "This program is free software: you can redistribute it and/or modify it under the terms of the\n"
                + "GNU Lesser General Public License as published by the Free Software Foundation, either version 3\n"
                + "of the License, or (at your option) any later version.\n\n"
                + "This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without\n"
                + "even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU\n"
                + "Lesser General Public License for more details.\n\n"
                + "HYSPLIT is a NOAA Air Resources Laboratory model and is not covered by this licence.\n\n"
                + "==================================================================================\n\n"
                + (lesser != null ? lesser : "GNU LGPL v3: https://www.gnu.org/licenses/lgpl-3.0.html") + "\n\n"
                + "==================================================================================\n\n"
                + (gpl != null ? gpl : "GNU GPL v3: https://www.gnu.org/licenses/gpl-3.0.html"));
        lic.setEditable(false);
        lic.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 11));
        lic.setCaretPosition(0);
        tabs.addTab("Licence", new JScrollPane(lic));
        tabs.setSelectedIndex(Math.max(0, Math.min(1, tab)));

        JButton close = new JButton("Close");
        close.addActionListener(e -> d.dispose());
        JPanel south = new JPanel(new BorderLayout());
        south.add(new JLabel("  " + COPYRIGHT.replace("<", "(").replace(">", ")") + "   \u2022   LGPL-3.0-or-later"), BorderLayout.WEST);
        JPanel bp = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        bp.add(close);
        south.add(bp, BorderLayout.EAST);

        d.getContentPane().add(tabs, BorderLayout.CENTER);
        d.getContentPane().add(south, BorderLayout.SOUTH);
        d.setSize(900, 700);
        d.setLocationRelativeTo(parent);
        d.setVisible(true);
    }
}
