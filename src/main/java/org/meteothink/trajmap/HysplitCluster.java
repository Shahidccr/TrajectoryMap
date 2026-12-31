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

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.function.Consumer;

/**
 * Runs HYSPLIT's own trajectory clustering programs (cluster.exe, then cluslist.exe), exactly as the HYSPLIT GUI does
 * (guicode/trajclus_run.tcl): CCONTROL = hours, endpoint interval 1, trajectory skip 1, output dir ./, projection 0;
 * INFILE = one tdump file per line. Each trajectory is first written to a short-named file in a work folder,
 * because the Fortran programs cannot read long paths or paths with spaces.
 */
public final class HysplitCluster {
    private HysplitCluster() {}

    /** One trajectory to cluster: the tdump file it is in and its position (0-based) among the trajectories of that file. */
    public static class Item {
        public final File file; public final int index; public final long timeKey;
        public Item(File file, int index, long timeKey) { this.file = file; this.index = index; this.timeKey = timeKey; }
    }

    private static final String[] USUAL = {"C:/hysplit/exec", "C:/hysplit4/exec"};

    private static java.util.prefs.Preferences prefs() { return java.util.prefs.Preferences.userNodeForPackage(HysplitCluster.class); }

    /** Asks once before HYSPLIT is started from its usual folder: every user of the computer can put a program there. */
    static void ask(java.awt.Component parent) {
        if (exe("cluster") != null) return;
        for (String s : USUAL) {
            File f = new File(s, "cluster.exe");
            if (!f.isFile()) continue;
            Object[] o = {"Use this program", "Cancel"};
            if (javax.swing.JOptionPane.showOptionDialog(parent, "HYSPLIT's cluster program was found here:\n" + f.getAbsolutePath()
                    + "\n\nStart it for the clustering? The answer is remembered.\nCancel if you did not install HYSPLIT in this folder yourself.", "HYSPLIT cluster.exe",
                    javax.swing.JOptionPane.DEFAULT_OPTION, javax.swing.JOptionPane.QUESTION_MESSAGE, null, o, o[1]) == 0) prefs().put("hysplitExec", new File(s).getPath());
            return;
        }
    }

    /** Folders searched for the HYSPLIT programs, in order: beside this program, then the folder the user agreed to in {@link #ask}. */
    public static List<File> exeFolders() {
        List<File> d = new ArrayList<>();
        try {
            File jar = new File(HysplitCluster.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            File dir = jar.isFile() ? jar.getParentFile() : jar;
            d.add(new File(dir, "hysplit"));
        } catch (Exception ignored) { }
        String custom = prefs().get("hysplitExec", "");
        if (!custom.isEmpty()) d.add(new File(custom));
        return d;
    }

    public static File exe(String name) {
        for (File d : exeFolders()) {
            File f = new File(d, name + ".exe");
            if (f.isFile()) return f;
            f = new File(d, name);
            if (f.isFile() && !System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")) return f;
        }
        return null;
    }

    public static boolean available() { return exe("cluster") != null && exe("cluslist") != null; }

    /** Work folder of this program alone, it is emptied before a run: next to the plugin (hysplit/work/trajectorymap), else in the temp folder. */
    static File workDir() {
        for (File d : exeFolders()) {
            if (!d.isDirectory()) continue;
            File w = new File(d, "work/trajectorymap");
            if (w.isDirectory() || w.mkdirs()) { if (w.canWrite()) return w; }
            break;
        }
        File w = new File(System.getProperty("java.io.tmpdir"), "trajmap_hysplit_cluster");
        w.mkdirs();
        return w;
    }

    // cache of the last cluster.exe run (its CLUSTER file serves every number of clusters)
    static String lastKey;
    static File lastDir;

    /**
     * Cluster with HYSPLIT. Returns, per item, HYSPLIT's cluster number 1..k (0 = HYSPLIT left it out).
     * hours = trajectory hours used (72); log receives the programs' messages.
     */
    public static int[] run(List<Item> items, int k, int hours, Consumer<String> log) throws IOException, InterruptedException {
        File cl = exe("cluster"), ls = exe("cluslist");
        if (cl == null || ls == null)
            throw new IOException("HYSPLIT cluster programs not found. Put cluster.exe and cluslist.exe in " + exeFolders().get(0)
                    + " (or install HYSPLIT in C:\\hysplit and agree when the program asks to use it).");
        // trajectories in time order, as the HYSPLIT GUI lists tdumpYYMMDDHH files
        Integer[] ord = new Integer[items.size()];
        for (int i = 0; i < ord.length; i++) ord[i] = i;
        Arrays.sort(ord, Comparator.comparingLong(i -> items.get(i).timeKey));
        StringBuilder key = new StringBuilder(hours + ";");
        for (Integer i : ord) key.append(items.get(i).file.getPath()).append('#').append(items.get(i).index).append(';');
        String sig = Integer.toHexString(key.toString().hashCode()) + "_" + items.size();
        File w = workDir();
        boolean reuse = sig.equals(lastKey) && lastDir != null && new File(lastDir, "CLUSTER").isFile();
        if (!reuse) {
            clean(w);
            File e = new File(w, "e");
            e.mkdirs();
            try (PrintWriter in = new PrintWriter(new OutputStreamWriter(new FileOutputStream(new File(w, "INFILE")), StandardCharsets.US_ASCII))) {
                Map<File, List<String>> cache = new HashMap<>();
                for (int r = 0; r < ord.length; r++) {
                    Item it = items.get(ord[r]);
                    String name = String.format(Locale.ROOT, "T%05d", r + 1);
                    writeSingle(it, new File(e, name), cache);
                    if (cache.size() > 64) cache.clear();
                    in.print("e/" + name + "\r\n");
                }
            }
            try (PrintWriter c = new PrintWriter(new OutputStreamWriter(new FileOutputStream(new File(w, "CCONTROL")), StandardCharsets.US_ASCII))) {
                c.print(hours + "\r\n1\r\n1\r\n./\r\n0\r\n");
            }
            if (log != null) log.accept("Running HYSPLIT cluster.exe on " + items.size() + " trajectories (" + hours + " h). Large runs can take several minutes.");
            exec(w, log, cl.getPath());
            if (!new File(w, "CLUSTER").isFile())
                throw new IOException("cluster.exe did not write the CLUSTER file. See " + new File(w, "CMESSAGE") + ".");
            lastKey = sig; lastDir = w;
        }
        File list = new File(w, "CLUSLIST_" + k);
        list.delete();
        exec(w, log, ls.getPath(), "-iCLUSTER", "-oCLUSLIST_" + k, "-n" + k);
        if (!list.isFile()) throw new IOException("cluslist.exe did not write " + list.getName() + ".");
        int[] out = new int[items.size()];
        for (String line : Files.readAllLines(list.toPath(), StandardCharsets.ISO_8859_1)) {
            String[] t = line.trim().split("\\s+");
            if (t.length < 8) continue;
            String p = t[t.length - 1].replace('\\', '/');
            String nm = p.substring(p.lastIndexOf('/') + 1);
            if (!nm.startsWith("T")) continue;
            int r;
            try { r = Integer.parseInt(nm.substring(1)) - 1; } catch (NumberFormatException ex) { continue; }
            if (r >= 0 && r < ord.length) out[ord[r]] = Integer.parseInt(t[0]);
        }
        return out;
    }

    /** HYSPLIT's suggested numbers of clusters (CLUSEND, from the change in total spatial variance), or "" if not available. */
    public static String suggestions(int maxK, Consumer<String> log) {
        try {
            File ce = exe("clusend");
            if (ce == null || lastDir == null || !new File(lastDir, "DELPCT").isFile()) return "";
            File o = new File(lastDir, "CLUSEND");
            o.delete();
            exec(lastDir, log, ce.getPath(), "-iDELPCT", "-oCLUSEND", "-n3", "-a" + maxK, "-t" + 30, "-p30");
            if (!o.isFile()) return "";
            StringBuilder b = new StringBuilder();
            for (String l : Files.readAllLines(o.toPath(), StandardCharsets.ISO_8859_1)) {
                String[] t = l.trim().split("\\s+");
                if (t.length >= 1 && !t[0].isEmpty()) b.append(b.length() == 0 ? "" : ", ").append(t[0]);
            }
            return b.toString();
        } catch (Exception e) { return ""; }
    }

    static void exec(File dir, Consumer<String> log, String... cmd) throws IOException, InterruptedException {
        ProcessBuilder pb = new ProcessBuilder(cmd).directory(dir).redirectErrorStream(true);
        Process p = pb.start();
        p.getOutputStream().close();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.ISO_8859_1))) {
            String l;
            while ((l = r.readLine()) != null) if (log != null && !l.trim().isEmpty()) log.accept(l.trim());
        }
        p.waitFor();
    }

    static void clean(File w) {
        File[] fs = w.listFiles();
        if (fs == null) return;
        for (File f : fs) {
            if (f.isDirectory()) { File[] g = f.listFiles(); if (g != null) for (File x : g) x.delete(); }
            f.delete();
        }
    }

    /** Copy one trajectory into its own tdump file (the whole file if it holds just that one). */
    static void writeSingle(Item it, File out, Map<File, List<String>> cache) throws IOException {
        List<String> L = cache.get(it.file);
        if (L == null) { L = Files.readAllLines(it.file.toPath(), StandardCharsets.ISO_8859_1); cache.put(it.file, L); }
        int p = 0;
        int nGrid = Integer.parseInt(L.get(p++).trim().split("\\s+")[0]);
        int gridEnd = p + nGrid;
        p = gridEnd;
        String head = L.get(p++);
        int nTraj = Integer.parseInt(head.trim().split("\\s+")[0]);
        List<String> o = new ArrayList<>();
        if (nTraj == 1) o.addAll(L);
        else {
            o.addAll(L.subList(0, gridEnd));
            o.add(String.format(Locale.ROOT, "%6d", 1) + (head.length() > 6 ? head.substring(6) : ""));
            String start = L.get(p + it.index);
            o.add(start);
            p += nTraj;
            o.add(L.get(p++));        // diagnostic variables line
            String want = String.valueOf(it.index + 1);
            for (; p < L.size(); p++) {
                String s = L.get(p);
                String[] t = s.trim().split("\\s+");
                if (t.length > 1 && t[0].equals(want)) o.add(String.format(Locale.ROOT, "%6d", 1) + s.substring(6));
            }
        }
        try (Writer wr = new OutputStreamWriter(new FileOutputStream(out), StandardCharsets.ISO_8859_1)) {
            for (String s : o) wr.write(s + "\r\n");
        }
    }
}
