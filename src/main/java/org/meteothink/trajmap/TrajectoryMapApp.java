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

/** Runs the two tools without MeteoInfoMap: double-click the jar, or java -jar trajectorymap-1.0.1.jar. */
public final class TrajectoryMapApp {
    private TrajectoryMapApp() {}

    private static boolean telling;

    /** An error nobody handled, such as "out of memory": without a console window the user would not hear of it. */
    private static void tell(Throwable ex) {
        ex.printStackTrace();
        SwingUtilities.invokeLater(() -> {
            if (telling) return;
            telling = true;
            JOptionPane.showMessageDialog(null, ex instanceof OutOfMemoryError ? "There is not enough memory for this step. Open fewer or smaller files."
                    : "This step stopped with an error:\n" + ex, "TrajectoryMap", JOptionPane.ERROR_MESSAGE);
            telling = false;
        });
    }

    public static void main(String[] args) {
        Thread.setDefaultUncaughtExceptionHandler((t, ex) -> tell(ex));
        SwingUtilities.invokeLater(() -> {
            try { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()); } catch (Exception ignored) { }
            JFrame f = new JFrame("TrajectoryMap " + HelpDialog.VERSION);
            f.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);   // the program ends when its last window is closed
            JPanel p = new JPanel(new GridLayout(0, 1, 0, 10));
            p.setBorder(BorderFactory.createEmptyBorder(20, 30, 20, 30));
            p.add(button("Trajectory Map", () -> new TrajectoryMapFrame().setVisible(true)));
            p.add(button("AQI & Transport Study", () -> new StudyFrame().setVisible(true)));
            p.add(button("Tutorial and licence", () -> HelpDialog.show(f.getRootPane(), 0)));
            f.setContentPane(p);
            f.pack();
            f.setLocationRelativeTo(null);
            f.setVisible(true);
        });
    }

    private static JButton button(String text, Runnable open) {
        JButton b = new JButton(text);
        b.setPreferredSize(new Dimension(300, 44));
        b.addActionListener(e -> open.run());
        return b;
    }
}
