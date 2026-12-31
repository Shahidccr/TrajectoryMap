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
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Questions and waiting windows used by all tools: saving without losing a file, long work without a frozen window. */
final class Dialogs {
    private Dialogs() {}

    /** The file chosen for saving, with its extension (map.PNG stays as it is); null = cancelled. Existing files are replaced only after a question. */
    static File save(JFileChooser fc, Component parent, String ext, String... alsoWritten) {
        while (fc.showSaveDialog(parent) == JFileChooser.APPROVE_OPTION) {
            File f = StudyFrame.withExt(fc.getSelectedFile(), ext);
            if (replace(parent, files(f, alsoWritten))) return f;
        }
        return null;
    }

    /** f and the files written beside it: "_roses.png" for map.png is map_roses.png. */
    static List<File> files(File f, String... alsoWritten) {
        List<File> l = new ArrayList<>();
        l.add(f);
        for (String s : alsoWritten) l.add(new File(f.getPath().replaceAll("\\.[^.\\\\/]+$", "") + s));
        return l;
    }

    /** True when none of the files exists, or the user wants them replaced. Write-protected files are never replaced. */
    static boolean replace(Component parent, List<File> files) {
        List<String> old = new ArrayList<>(), locked = new ArrayList<>();
        for (File f : files) if (f.exists()) { old.add(f.getName()); if (!f.canWrite()) locked.add(f.getName()); }
        if (!locked.isEmpty()) {
            JOptionPane.showMessageDialog(parent, list(locked) + (locked.size() == 1 ? "\nis write-protected." : "\nare write-protected.") + " Choose another name or folder.",
                    "Save", JOptionPane.WARNING_MESSAGE);
            return false;
        }
        if (old.isEmpty()) return true;
        Object[] o = {"Replace", "Cancel"};
        return JOptionPane.showOptionDialog(parent, list(old) + (old.size() == 1 ? "\nalready exists in this folder. Replace it?" : "\nalready exist in this folder. Replace them?"),
                "Save", JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, o, o[1]) == 0;
    }

    /** One name per line, at most ten. */
    static String list(List<String> names) {
        return String.join("\n", names.subList(0, Math.min(10, names.size()))) + (names.size() > 10 ? "\n... and " + (names.size() - 10) + " more" : "");
    }

    /** Runs the work beside the window; a "please wait" window opens when it takes longer than a moment. The work must not touch the screen. */
    static <T> T busy(Component parent, String text, Callable<T> work) throws Exception {
        if (GraphicsEnvironment.isHeadless() || !SwingUtilities.isEventDispatchThread()) return guard(work);
        Window owner = parent == null ? null : parent instanceof Window ? (Window) parent : SwingUtilities.getWindowAncestor(parent);
        JDialog d = new JDialog(owner, "Please wait", Dialog.ModalityType.APPLICATION_MODAL);
        d.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        JProgressBar bar = new JProgressBar();
        bar.setIndeterminate(true);
        JPanel p = new JPanel(new BorderLayout(6, 10));
        p.setBorder(BorderFactory.createEmptyBorder(14, 18, 14, 18));
        p.add(new JLabel(text), BorderLayout.NORTH);
        p.add(bar, BorderLayout.CENTER);
        d.setContentPane(p);
        d.pack();
        d.setSize(Math.max(360, d.getWidth()), d.getHeight());
        d.setLocationRelativeTo(owner);
        SwingWorker<T, Void> w = new SwingWorker<T, Void>() {
            @Override protected T doInBackground() throws Exception { return guard(work); }
            @Override protected void done() { d.dispose(); }
        };
        w.execute();
        try {
            try { return w.get(300, TimeUnit.MILLISECONDS); }
            catch (TimeoutException e) { d.setVisible(true); }      // returns when done() closes the window
            return w.get();
        } catch (ExecutionException e) {
            if (e.getCause() instanceof Exception) throw (Exception) e.getCause();
            throw e;
        }
    }

    private static <T> T guard(Callable<T> work) throws Exception {
        try { return work.call(); }
        catch (OutOfMemoryError e) { throw new IOException("There is not enough memory for this. Open fewer or smaller files.", e); }
    }
}
