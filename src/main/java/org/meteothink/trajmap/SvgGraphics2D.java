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

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.font.FontRenderContext;
import java.awt.font.GlyphVector;
import java.awt.geom.*;
import java.awt.image.*;
import java.awt.image.renderable.RenderableImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.text.AttributedCharacterIterator;
import java.util.*;
import java.util.List;

/**
 * A Graphics2D that writes a layered SVG file for Adobe Illustrator, Inkscape, Affinity Designer
 * and CorelDRAW. Drawing code calls {@link #layer(Graphics, String)} before each part of the
 * picture; every part becomes one top-level group (one layer). Text stays editable text, lines
 * and areas stay vector paths, and pictures (smooth grid shading) are embedded PNG images.
 * <p>
 * SVG has no real layers, so Illustrator opens these groups inside "Layer 1". The companion
 * script written by {@link #writeIllustratorScript} turns them into real, named Illustrator layers
 * and saves an .ai file. Inkscape and Affinity read the layers directly.
 */
public class SvgGraphics2D extends Graphics2D {

    // ------------------------------------------------------------------ shared document

    private static final class Doc {
        final double width, height;
        final String generator;
        final StringBuilder defs = new StringBuilder();
        final List<String[]> layers = new ArrayList<>();      // {name, content}
        StringBuilder cur = new StringBuilder();
        String curName = "Page background";
        String prefix = "";
        String openClip = null;
        final Map<String, String> clipIds = new HashMap<>();
        final Set<String> names = new HashSet<>();
        int seq = 0;
        Doc(double w, double h, String gen) { width = w; height = h; generator = gen; }
    }

    private static final Graphics2D METRICS;
    static {
        BufferedImage bi = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        METRICS = bi.createGraphics();
        METRICS.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        METRICS.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
    }

    private final Doc d;
    private AffineTransform tx = new AffineTransform();
    private Shape clip;                 // device space, null = no clip
    private Paint paint = Color.BLACK;
    private Color background = Color.WHITE;
    private Stroke stroke = new BasicStroke(1f);
    private Font font = new Font("SansSerif", Font.PLAIN, 12);
    private Composite composite = AlphaComposite.SrcOver;
    private RenderingHints hints = new RenderingHints(null);

    /** Page of width x height points (1 SVG unit = 1 pt). */
    public SvgGraphics2D(double width, double height, String generator) { d = new Doc(width, height, generator); }

    private SvgGraphics2D(SvgGraphics2D o) {
        d = o.d; tx = new AffineTransform(o.tx); clip = o.clip; paint = o.paint; background = o.background;
        stroke = o.stroke; font = o.font; composite = o.composite; hints = (RenderingHints) o.hints.clone();
    }

    // ------------------------------------------------------------------ layers

    /** Start a new layer if g is an SVG export graphics; does nothing for screen, PNG or PDF output. */
    public static void layer(Graphics g, String name) {
        if (g instanceof SvgGraphics2D) ((SvgGraphics2D) g).beginLayer(name);
    }

    /** Text put in front of the following layer names (e.g. "Map 2 - "). */
    public static void setLayerPrefix(Graphics g, String prefix) {
        if (g instanceof SvgGraphics2D) ((SvgGraphics2D) g).d.prefix = prefix == null ? "" : prefix;
    }

    public static String currentLayer(Graphics g) {
        return g instanceof SvgGraphics2D ? ((SvgGraphics2D) g).d.curName : null;
    }

    public void beginLayer(String name) {
        String full = (d.prefix + name).trim();
        if (full.equals(d.curName)) return;
        flushLayer();
        d.curName = full;
    }

    private void flushLayer() {
        closeClip();
        if (d.cur.length() > 0) {
            String n = d.curName, u = n;
            for (int i = 2; d.names.contains(u); i++) u = n + " (" + i + ")";
            d.names.add(u);
            d.layers.add(new String[]{u, d.cur.toString()});
        }
        d.cur = new StringBuilder();
    }

    private void closeClip() {
        if (d.openClip != null) { d.cur.append("</g>\n"); d.openClip = null; }
    }

    // ------------------------------------------------------------------ output

    public String toSvg() {
        flushLayer();
        StringBuilder o = new StringBuilder(1 << 16);
        o.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        o.append("<!-- ").append(esc(d.generator)).append(": each top-level group is one layer. In Adobe Illustrator run the "
                + "companion .jsx script (File > Scripts > Other Script) to turn them into real layers. -->\n");
        o.append("<svg xmlns=\"http://www.w3.org/2000/svg\" xmlns:xlink=\"http://www.w3.org/1999/xlink\" "
                + "xmlns:inkscape=\"http://www.inkscape.org/namespaces/inkscape\" version=\"1.1\" ")
                .append("width=\"").append(n(d.width)).append("pt\" height=\"").append(n(d.height)).append("pt\" ")
                .append("viewBox=\"0 0 ").append(n(d.width)).append(' ').append(n(d.height)).append("\">\n");
        if (d.defs.length() > 0) o.append("<defs>\n").append(d.defs).append("</defs>\n");
        for (String[] l : d.layers) {
            o.append("<g id=\"").append(layerId(l[0])).append("\" data-name=\"").append(esc(l[0]))
                    .append("\" inkscape:groupmode=\"layer\" inkscape:label=\"").append(esc(l[0])).append("\">\n")
                    .append(l[1]).append("</g>\n");
        }
        o.append("</svg>\n");
        return o.toString();
    }

    public List<String> layerNames() {
        flushLayer();
        List<String> r = new ArrayList<>();
        for (String[] l : d.layers) r.add(l[0]);
        return r;
    }

    public void write(File f) throws IOException {
        try (Writer w = new OutputStreamWriter(new FileOutputStream(f), StandardCharsets.UTF_8)) { w.write(toSvg()); }
    }

    /** Illustrator's own id encoding: characters other than letters/digits become _xHH_ (Illustrator decodes them). */
    static String layerId(String name) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '-' || c == '.')
                b.append(c);
            else b.append("_x").append(String.format(Locale.ROOT, "%02X", (int) c)).append('_');
        }
        if (b.length() == 0 || !Character.isLetter(b.charAt(0))) b.insert(0, "L_");
        return b.toString();
    }

    /**
     * Writes an Illustrator script next to the SVG: it opens the SVG, turns each top-level group into
     * a named layer (same order) and saves an editable .ai file beside it.
     */
    static final String SCRIPT = "_Illustrator_layers.jsx";

    public static File writeIllustratorScript(File svg) throws IOException {
        String base = svg.getName().replaceAll("(?i)\\.svg$", "");
        File js = new File(svg.getParentFile(), base + SCRIPT);
        String name = svg.getName().replace("\\", "\\\\").replace("\"", "\\\"");      // no folder: it would show the name of the user
        String s = ""
                + "// Opens the layered SVG exported by the MeteoInfo plugin in Adobe Illustrator,\n"
                + "// turns every top-level group into a real, named layer and saves an .ai file beside it.\n"
                + "// Run in Illustrator: File > Scripts > Other Script... and pick this file.\n"
                + "#target illustrator\n"
                + "(function () {\n"
                + "    var svg = new File(new File($.fileName).parent.fsName + \"/" + name + "\");\n"
                + "    if (!svg.exists) svg = File.openDialog(\"Select the layered SVG file\", \"*.svg\");\n"
                + "    if (!svg) return;\n"
                + "    var doc = app.open(svg);\n"
                + "    function clean(n) {\n"
                + "        return String(n).replace(/_x([0-9A-Fa-f]{2,4})_/g, function (m, h) { return String.fromCharCode(parseInt(h, 16)); });\n"
                + "    }\n"
                + "    var made = 0;\n"
                + "    if (doc.layers.length == 1) {\n"
                + "        var host = doc.layers[0], items = [], i;\n"
                + "        for (i = 0; i < host.layers.length; i++) items.push(host.layers[i]);\n"
                + "        for (i = 0; i < host.pageItems.length; i++) items.push(host.pageItems[i]);\n"
                + "        // top of the stack first; each item goes directly above the (soon empty) host layer\n"
                + "        for (i = 0; i < items.length; i++) {\n"
                + "            var it = items[i], nm = clean(it.name || (\"Layer \" + (items.length - i)));\n"
                + "            if (it.typename == \"Layer\") {\n"
                + "                it.move(host, ElementPlacement.PLACEBEFORE);\n"
                + "                it.name = nm;\n"
                + "            } else {\n"
                + "                var lay = doc.layers.add();\n"
                + "                lay.move(host, ElementPlacement.PLACEBEFORE);\n"
                + "                lay.name = nm;\n"
                + "                it.move(lay, ElementPlacement.PLACEATBEGINNING);\n"
                + "            }\n"
                + "            made++;\n"
                + "        }\n"
                + "        if (host.pageItems.length == 0 && host.layers.length == 0) host.remove();\n"
                + "    } else {\n"
                + "        for (var j = 0; j < doc.layers.length; j++) doc.layers[j].name = clean(doc.layers[j].name);\n"
                + "        made = doc.layers.length;\n"
                + "    }\n"
                + "    var ai = new File(svg.fsName.replace(/\\.svg$/i, \"\") + \".ai\");\n"
                + "    doc.saveAs(ai, new IllustratorSaveOptions());\n"
                + "    alert(made + \" layers created.\\nSaved as \" + ai.fsName);\n"
                + "})();\n";
        try (Writer w = new OutputStreamWriter(new FileOutputStream(js), StandardCharsets.UTF_8)) {
            w.write('﻿');   // BOM: ExtendScript then reads the file as UTF-8
            w.write(s);
        }
        return js;
    }

    // ------------------------------------------------------------------ element output

    /** Append an element whose device-space bounds are given (null = always draw, clipped). */
    private void emit(String el, Rectangle2D dev) {
        String clipId = null;
        if (clip != null) {
            Rectangle2D cb = clip.getBounds2D();
            if (dev != null) {
                if (!dev.intersects(cb) && !(dev.getWidth() == 0 || dev.getHeight() == 0)) return;
                if ((dev.getWidth() == 0 || dev.getHeight() == 0)
                        && (dev.getMaxX() < cb.getMinX() || dev.getMinX() > cb.getMaxX()
                        || dev.getMaxY() < cb.getMinY() || dev.getMinY() > cb.getMaxY())) return;
            }
            boolean inside = dev != null && clip instanceof Rectangle2D && cb.contains(dev);
            if (!inside) clipId = clipId();
        }
        if (!Objects.equals(clipId, d.openClip)) {
            closeClip();
            if (clipId != null) { d.cur.append("<g clip-path=\"url(#").append(clipId).append(")\">\n"); d.openClip = clipId; }
        }
        d.cur.append(el).append('\n');
    }

    private String clipId() {
        String pd = pathData(clip);
        String id = d.clipIds.get(pd);
        if (id == null) {
            id = "clip" + (++d.seq);
            d.clipIds.put(pd, id);
            d.defs.append("<clipPath id=\"").append(id).append("\" clipPathUnits=\"userSpaceOnUse\"><path d=\"")
                    .append(pd).append("\"/></clipPath>\n");
        }
        return id;
    }

    private static String pathData(Shape s) {
        StringBuilder b = new StringBuilder();
        double[] c = new double[6];
        for (PathIterator it = s.getPathIterator(null); !it.isDone(); it.next()) {
            switch (it.currentSegment(c)) {
                case PathIterator.SEG_MOVETO: b.append('M').append(n(c[0])).append(' ').append(n(c[1])); break;
                case PathIterator.SEG_LINETO: b.append('L').append(n(c[0])).append(' ').append(n(c[1])); break;
                case PathIterator.SEG_QUADTO: b.append('Q').append(n(c[0])).append(' ').append(n(c[1])).append(' ')
                        .append(n(c[2])).append(' ').append(n(c[3])); break;
                case PathIterator.SEG_CUBICTO: b.append('C').append(n(c[0])).append(' ').append(n(c[1])).append(' ')
                        .append(n(c[2])).append(' ').append(n(c[3])).append(' ').append(n(c[4])).append(' ').append(n(c[5])); break;
                case PathIterator.SEG_CLOSE: b.append('Z'); break;
            }
        }
        return b.toString();
    }

    private static int windingRule(Shape s) { return s.getPathIterator(null).getWindingRule(); }

    static String n(double v) {
        if (Math.abs(v) < 0.0005) return "0";
        String s = String.format(Locale.ROOT, "%.3f", v);
        int e = s.length();
        while (s.charAt(e - 1) == '0') e--;
        if (s.charAt(e - 1) == '.') e--;
        return s.substring(0, e);
    }

    static String esc(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '<': b.append("&lt;"); break;
                case '>': b.append("&gt;"); break;
                case '&': b.append("&amp;"); break;
                case '"': b.append("&quot;"); break;
                default: if (c >= 0x20 || c == '\t') b.append(c);
            }
        }
        return b.toString();
    }

    private float alpha() {
        return composite instanceof AlphaComposite ? ((AlphaComposite) composite).getAlpha() : 1f;
    }

    private static String hex(Color c) { return String.format(Locale.ROOT, "#%06x", c.getRGB() & 0xFFFFFF); }

    /** fill="..." (and opacity) for the current paint; null when nothing would be visible. */
    private String paintAttr(String kind) {
        float a = alpha();
        if (paint instanceof Color) {
            Color c = (Color) paint;
            double op = c.getAlpha() / 255.0 * a;
            if (op <= 0.002) return null;
            return kind + "=\"" + hex(c) + "\"" + (op < 0.999 ? " " + kind + "-opacity=\"" + n(op) + "\"" : "");
        }
        if (paint instanceof GradientPaint) {
            GradientPaint gp = (GradientPaint) paint;
            return kind + "=\"url(#" + gradient(new Point2D[]{gp.getPoint1(), gp.getPoint2()}, new float[]{0, 1},
                    new Color[]{gp.getColor1(), gp.getColor2()}, a) + ")\"";
        }
        if (paint instanceof LinearGradientPaint) {
            LinearGradientPaint lp = (LinearGradientPaint) paint;
            return kind + "=\"url(#" + gradient(new Point2D[]{lp.getStartPoint(), lp.getEndPoint()}, lp.getFractions(),
                    lp.getColors(), a) + ")\"";
        }
        return kind + "=\"#808080\"";
    }

    private String gradient(Point2D[] p, float[] f, Color[] cs, float a) {
        Point2D p1 = tx.transform(p[0], null), p2 = tx.transform(p[1], null);
        String id = "grad" + (++d.seq);
        d.defs.append("<linearGradient id=\"").append(id).append("\" gradientUnits=\"userSpaceOnUse\" x1=\"").append(n(p1.getX()))
                .append("\" y1=\"").append(n(p1.getY())).append("\" x2=\"").append(n(p2.getX())).append("\" y2=\"").append(n(p2.getY()))
                .append("\">");
        for (int i = 0; i < f.length; i++) {
            double op = cs[i].getAlpha() / 255.0 * a;
            d.defs.append("<stop offset=\"").append(n(f[i])).append("\" stop-color=\"").append(hex(cs[i])).append('"')
                    .append(op < 0.999 ? " stop-opacity=\"" + n(op) + "\"" : "").append("/>");
        }
        d.defs.append("</linearGradient>\n");
        return id;
    }

    private double scaleFactor() { return Math.sqrt(Math.abs(tx.getDeterminant())); }

    // ------------------------------------------------------------------ drawing

    @Override public void fill(Shape s) {
        String p = paintAttr("fill");
        if (p == null) return;
        Shape dev = tx.createTransformedShape(s);
        Rectangle2D b = dev.getBounds2D();
        String pd = pathData(dev);
        if (pd.isEmpty()) return;
        emit("<path d=\"" + pd + "\" " + p + (windingRule(s) == PathIterator.WIND_EVEN_ODD ? " fill-rule=\"evenodd\"" : "")
                + "/>", b);
    }

    @Override public void draw(Shape s) {
        if (!(stroke instanceof BasicStroke)) { fill(stroke.createStrokedShape(s)); return; }
        String p = paintAttr("stroke");
        if (p == null) return;
        BasicStroke bs = (BasicStroke) stroke;
        double sf = scaleFactor();
        double w = bs.getLineWidth() * sf;
        if (w <= 0) w = 0.25;
        Shape dev = tx.createTransformedShape(s);
        String pd = pathData(dev);
        if (pd.isEmpty()) return;
        StringBuilder e = new StringBuilder(pd.length() + 160);
        e.append("<path d=\"").append(pd).append("\" fill=\"none\" ").append(p).append(" stroke-width=\"").append(n(w)).append('"');
        if (bs.getEndCap() == BasicStroke.CAP_ROUND) e.append(" stroke-linecap=\"round\"");
        else if (bs.getEndCap() == BasicStroke.CAP_SQUARE) e.append(" stroke-linecap=\"square\"");
        if (bs.getLineJoin() == BasicStroke.JOIN_ROUND) e.append(" stroke-linejoin=\"round\"");
        else if (bs.getLineJoin() == BasicStroke.JOIN_BEVEL) e.append(" stroke-linejoin=\"bevel\"");
        else if (bs.getMiterLimit() != 4f) e.append(" stroke-miterlimit=\"").append(n(Math.max(1, bs.getMiterLimit()))).append('"');
        float[] dash = bs.getDashArray();
        if (dash != null && dash.length > 0) {
            e.append(" stroke-dasharray=\"");
            for (int i = 0; i < dash.length; i++) e.append(i > 0 ? "," : "").append(n(dash[i] * sf));
            e.append('"');
            if (bs.getDashPhase() != 0) e.append(" stroke-dashoffset=\"").append(n(bs.getDashPhase() * sf)).append('"');
        }
        e.append("/>");
        Rectangle2D b = dev.getBounds2D();
        double g = w / 2 + (bs.getLineJoin() == BasicStroke.JOIN_MITER ? w * bs.getMiterLimit() / 2 : 0);
        b = new Rectangle2D.Double(b.getX() - g, b.getY() - g, b.getWidth() + 2 * g, b.getHeight() + 2 * g);
        emit(e.toString(), b);
    }

    private static String family(Font f) {
        String fam = f.getFamily();
        switch (fam) {
            case "SansSerif": case "Dialog": case "DialogInput": return "Arial";
            case "Serif": return "Times New Roman";
            case "Monospaced": return "Courier New";
            default: return fam;
        }
    }

    @Override public void drawString(String str, float x, float y) {
        if (str == null || str.isEmpty()) return;
        String p = paintAttr("fill");
        if (p == null) return;
        if (font.isTransformed()) { fill(font.createGlyphVector(getFontRenderContext(), str).getOutline(x, y)); return; }
        Rectangle2D lb = font.getStringBounds(str, getFontRenderContext());
        Rectangle2D dev = tx.createTransformedShape(new Rectangle2D.Double(x + lb.getX(), y + lb.getY(),
                lb.getWidth(), lb.getHeight())).getBounds2D();
        StringBuilder e = new StringBuilder();
        double size = font.getSize2D();
        boolean simple = tx.getShearX() == 0 && tx.getShearY() == 0 && tx.getScaleX() > 0
                && Math.abs(tx.getScaleX() - tx.getScaleY()) < 1e-9;
        e.append("<text xml:space=\"preserve\"");
        if (simple) {
            Point2D pt = tx.transform(new Point2D.Double(x, y), null);
            e.append(" x=\"").append(n(pt.getX())).append("\" y=\"").append(n(pt.getY())).append('"');
            size *= tx.getScaleX();
        } else {
            e.append(" x=\"").append(n(x)).append("\" y=\"").append(n(y)).append("\" transform=\"matrix(")
                    .append(n(tx.getScaleX())).append(' ').append(n(tx.getShearY())).append(' ')
                    .append(n(tx.getShearX())).append(' ').append(n(tx.getScaleY())).append(' ')
                    .append(n(tx.getTranslateX())).append(' ').append(n(tx.getTranslateY())).append(")\"");
        }
        e.append(" font-family=\"").append(esc(family(font))).append("\" font-size=\"").append(n(size)).append('"');
        if (font.isBold()) e.append(" font-weight=\"bold\"");
        if (font.isItalic()) e.append(" font-style=\"italic\"");
        e.append(' ').append(p).append('>').append(esc(str)).append("</text>");
        emit(e.toString(), dev);
    }

    @Override public void drawString(String str, int x, int y) { drawString(str, (float) x, (float) y); }

    @Override public void drawString(AttributedCharacterIterator it, float x, float y) {
        StringBuilder b = new StringBuilder();
        for (char c = it.first(); c != AttributedCharacterIterator.DONE; c = it.next()) b.append(c);
        drawString(b.toString(), x, y);
    }

    @Override public void drawString(AttributedCharacterIterator it, int x, int y) { drawString(it, (float) x, (float) y); }

    @Override public void drawGlyphVector(GlyphVector g, float x, float y) { fill(g.getOutline(x, y)); }

    // ------------------------------------------------------------------ images

    private static BufferedImage toBuffered(Image img) {
        if (img instanceof BufferedImage) return (BufferedImage) img;
        int w = img.getWidth(null), h = img.getHeight(null);
        if (w <= 0 || h <= 0) return null;
        BufferedImage b = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = b.createGraphics();
        g.drawImage(img, 0, 0, null);
        g.dispose();
        return b;
    }

    private void image(BufferedImage img, AffineTransform xform) {
        if (img == null) return;
        AffineTransform t = new AffineTransform(tx);
        if (xform != null) t.concatenate(xform);
        int w = img.getWidth(), h = img.getHeight();
        String data;
        try {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            ImageIO.write(img, "png", bo);
            data = Base64.getEncoder().encodeToString(bo.toByteArray());
        } catch (IOException e) { return; }
        float a = alpha();
        String el = "<image width=\"" + w + "\" height=\"" + h + "\" preserveAspectRatio=\"none\" transform=\"matrix("
                + n(t.getScaleX()) + ' ' + n(t.getShearY()) + ' ' + n(t.getShearX()) + ' ' + n(t.getScaleY()) + ' '
                + n(t.getTranslateX()) + ' ' + n(t.getTranslateY()) + ")\"" + (a < 0.999 ? " opacity=\"" + n(a) + "\"" : "")
                + " xlink:href=\"data:image/png;base64," + data + "\"/>";
        emit(el, t.createTransformedShape(new Rectangle2D.Double(0, 0, w, h)).getBounds2D());
    }

    @Override public boolean drawImage(Image img, AffineTransform xform, ImageObserver obs) {
        image(toBuffered(img), xform); return true;
    }

    @Override public void drawImage(BufferedImage img, BufferedImageOp op, int x, int y) {
        image(op == null ? img : op.filter(img, null), AffineTransform.getTranslateInstance(x, y));
    }

    @Override public void drawRenderedImage(RenderedImage img, AffineTransform xform) {
        BufferedImage b;
        if (img instanceof BufferedImage) b = (BufferedImage) img;
        else {
            ColorModel cm = img.getColorModel();
            WritableRaster r = cm.createCompatibleWritableRaster(img.getWidth(), img.getHeight());
            img.copyData(r);
            b = new BufferedImage(cm, r, cm.isAlphaPremultiplied(), null);
        }
        image(b, xform);
    }

    @Override public void drawRenderableImage(RenderableImage img, AffineTransform xform) {
        drawRenderedImage(img.createDefaultRendering(), xform);
    }

    @Override public boolean drawImage(Image img, int x, int y, ImageObserver o) {
        image(toBuffered(img), AffineTransform.getTranslateInstance(x, y)); return true;
    }

    @Override public boolean drawImage(Image img, int x, int y, int w, int h, ImageObserver o) {
        BufferedImage b = toBuffered(img);
        if (b == null) return true;
        AffineTransform t = AffineTransform.getTranslateInstance(x, y);
        t.scale(w / (double) b.getWidth(), h / (double) b.getHeight());
        image(b, t);
        return true;
    }

    @Override public boolean drawImage(Image img, int x, int y, Color bg, ImageObserver o) {
        BufferedImage b = toBuffered(img);
        if (b != null && bg != null) { Paint p = paint; setColor(bg); fillRect(x, y, b.getWidth(), b.getHeight()); paint = p; }
        return drawImage(img, x, y, o);
    }

    @Override public boolean drawImage(Image img, int x, int y, int w, int h, Color bg, ImageObserver o) {
        if (bg != null) { Paint p = paint; setColor(bg); fillRect(x, y, w, h); paint = p; }
        return drawImage(img, x, y, w, h, o);
    }

    @Override public boolean drawImage(Image img, int dx1, int dy1, int dx2, int dy2, int sx1, int sy1, int sx2, int sy2,
                                       ImageObserver o) {
        BufferedImage b = toBuffered(img);
        if (b == null) return true;
        int x = Math.max(0, Math.min(sx1, sx2)), y = Math.max(0, Math.min(sy1, sy2));
        int w = Math.min(b.getWidth() - x, Math.abs(sx2 - sx1)), h = Math.min(b.getHeight() - y, Math.abs(sy2 - sy1));
        if (w <= 0 || h <= 0) return true;
        return drawImage(b.getSubimage(x, y, w, h), Math.min(dx1, dx2), Math.min(dy1, dy2), Math.abs(dx2 - dx1),
                Math.abs(dy2 - dy1), o);
    }

    @Override public boolean drawImage(Image img, int dx1, int dy1, int dx2, int dy2, int sx1, int sy1, int sx2, int sy2,
                                       Color bg, ImageObserver o) {
        if (bg != null) { Paint p = paint; setColor(bg); fillRect(Math.min(dx1, dx2), Math.min(dy1, dy2),
                Math.abs(dx2 - dx1), Math.abs(dy2 - dy1)); paint = p; }
        return drawImage(img, dx1, dy1, dx2, dy2, sx1, sy1, sx2, sy2, o);
    }

    // ------------------------------------------------------------------ simple shapes

    @Override public void drawLine(int x1, int y1, int x2, int y2) { draw(new Line2D.Double(x1, y1, x2, y2)); }
    @Override public void fillRect(int x, int y, int w, int h) { fill(new Rectangle(x, y, w, h)); }
    @Override public void clearRect(int x, int y, int w, int h) {
        Paint p = paint; Composite c = composite;
        paint = background; composite = AlphaComposite.SrcOver;
        fillRect(x, y, w, h);
        paint = p; composite = c;
    }
    @Override public void drawRoundRect(int x, int y, int w, int h, int aw, int ah) { draw(new RoundRectangle2D.Double(x, y, w, h, aw, ah)); }
    @Override public void fillRoundRect(int x, int y, int w, int h, int aw, int ah) { fill(new RoundRectangle2D.Double(x, y, w, h, aw, ah)); }
    @Override public void drawOval(int x, int y, int w, int h) { draw(new Ellipse2D.Double(x, y, w, h)); }
    @Override public void fillOval(int x, int y, int w, int h) { fill(new Ellipse2D.Double(x, y, w, h)); }
    @Override public void drawArc(int x, int y, int w, int h, int s, int a) { draw(new Arc2D.Double(x, y, w, h, s, a, Arc2D.OPEN)); }
    @Override public void fillArc(int x, int y, int w, int h, int s, int a) { fill(new Arc2D.Double(x, y, w, h, s, a, Arc2D.PIE)); }
    @Override public void drawPolyline(int[] xs, int[] ys, int n) {
        if (n < 2) return;
        Path2D.Double p = new Path2D.Double();
        p.moveTo(xs[0], ys[0]);
        for (int i = 1; i < n; i++) p.lineTo(xs[i], ys[i]);
        draw(p);
    }
    @Override public void drawPolygon(int[] xs, int[] ys, int n) { draw(new Polygon(xs, ys, n)); }
    @Override public void fillPolygon(int[] xs, int[] ys, int n) { fill(new Polygon(xs, ys, n)); }
    @Override public void copyArea(int x, int y, int w, int h, int dx, int dy) { }

    // ------------------------------------------------------------------ state

    @Override public Graphics create() { return new SvgGraphics2D(this); }
    @Override public void dispose() { }
    @Override public Color getColor() { return paint instanceof Color ? (Color) paint : Color.BLACK; }
    @Override public void setColor(Color c) { if (c != null) paint = c; }
    @Override public void setPaintMode() { }
    @Override public void setXORMode(Color c) { }
    @Override public Font getFont() { return font; }
    @Override public void setFont(Font f) { if (f != null) font = f; }
    @Override public FontMetrics getFontMetrics(Font f) { return METRICS.getFontMetrics(f); }
    @Override public FontRenderContext getFontRenderContext() { return METRICS.getFontRenderContext(); }
    @Override public GraphicsConfiguration getDeviceConfiguration() { return METRICS.getDeviceConfiguration(); }

    @Override public Rectangle getClipBounds() {
        Shape c = getClip();
        return c == null ? null : c.getBounds();
    }
    @Override public void clipRect(int x, int y, int w, int h) { clip(new Rectangle(x, y, w, h)); }
    @Override public void setClip(int x, int y, int w, int h) { setClip(new Rectangle(x, y, w, h)); }
    @Override public Shape getClip() {
        if (clip == null) return null;
        try { return tx.createInverse().createTransformedShape(clip); }
        catch (NoninvertibleTransformException e) { return null; }
    }
    @Override public void setClip(Shape s) { clip = s == null ? null : normal(new Area(tx.createTransformedShape(s))); }
    @Override public void clip(Shape s) {
        if (s == null) { clip = null; return; }
        Area a = new Area(tx.createTransformedShape(s));
        if (clip != null) a.intersect(new Area(clip));
        clip = normal(a);
    }
    private static Shape normal(Area a) {
        if (a.isRectangular()) return a.getBounds2D();
        return new Path2D.Double(a);
    }
    @Override public boolean hit(Rectangle r, Shape s, boolean onStroke) {
        Shape dev = tx.createTransformedShape(onStroke ? stroke.createStrokedShape(s) : s);
        return dev.intersects(r);
    }

    @Override public void setComposite(Composite c) { if (c != null) composite = c; }
    @Override public Composite getComposite() { return composite; }
    @Override public void setPaint(Paint p) { if (p != null) paint = p; }
    @Override public Paint getPaint() { return paint; }
    @Override public void setStroke(Stroke s) { if (s != null) stroke = s; }
    @Override public Stroke getStroke() { return stroke; }
    @Override public void setBackground(Color c) { background = c; }
    @Override public Color getBackground() { return background; }

    @Override public void setRenderingHint(RenderingHints.Key k, Object v) { hints.put(k, v); }
    @Override public Object getRenderingHint(RenderingHints.Key k) { return hints.get(k); }
    @Override public void setRenderingHints(Map<?, ?> m) { hints = new RenderingHints(null); hints.putAll(m); }
    @Override public void addRenderingHints(Map<?, ?> m) { hints.putAll(m); }
    @Override public RenderingHints getRenderingHints() { return (RenderingHints) hints.clone(); }

    @Override public void translate(int x, int y) { tx.translate(x, y); }
    @Override public void translate(double x, double y) { tx.translate(x, y); }
    @Override public void rotate(double t) { tx.rotate(t); }
    @Override public void rotate(double t, double x, double y) { tx.rotate(t, x, y); }
    @Override public void scale(double sx, double sy) { tx.scale(sx, sy); }
    @Override public void shear(double sx, double sy) { tx.shear(sx, sy); }
    @Override public void transform(AffineTransform t) { tx.concatenate(t); }
    @Override public void setTransform(AffineTransform t) { tx = new AffineTransform(t); }
    @Override public AffineTransform getTransform() { return new AffineTransform(tx); }
}
