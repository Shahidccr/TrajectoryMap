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
import java.awt.geom.*;
import java.util.*;
import java.util.List;

/**
 * Base class for GIS annotation objects that can be placed on the map.
 * Supports: Text, Point/Marker, Line, Polygon.
 */
public abstract class GISObject {
    protected static final int HANDLE_SIZE = 6;
    protected static final Color HANDLE_COLOR = new Color(0, 190, 210);

    public enum Type { TEXT, POINT, LINE, POLYGON }

    protected Type type;
    protected boolean selected = false;

    public abstract void draw(Graphics2D g2, MapPanel map, int w, int h);
    public abstract void drawHandles(Graphics2D g2, MapPanel map, int w, int h);
    public abstract boolean containsPoint(int px, int py, MapPanel map, int w, int h);
    public abstract int getHandleAt(int px, int py, MapPanel map, int w, int h);
    public abstract void moveBy(double dLon, double dLat);
    public abstract void showPropertiesDialog(Component parent);

    public Type getType() { return type; }

    protected void drawHandle(Graphics2D g2, int x, int y) {
        g2.setColor(HANDLE_COLOR);
        g2.fillRect(x - HANDLE_SIZE / 2, y - HANDLE_SIZE / 2, HANDLE_SIZE, HANDLE_SIZE);
        g2.setColor(Color.WHITE);
        g2.drawRect(x - HANDLE_SIZE / 2, y - HANDLE_SIZE / 2, HANDLE_SIZE, HANDLE_SIZE);
    }

    // ================================================================
    // Text annotation
    // ================================================================
    public static class TextObject extends GISObject {
        public double lat, lon;
        public String text;
        public int fontSize = 12;
        public Color textColor = Color.BLACK;
        public boolean showBackground = false;
        public String fontName = Fonts.FAMILY;
        public int fontStyle = Font.PLAIN;
        public boolean showMarker = false;

        public TextObject(double lat, double lon, String text) {
            this.type = Type.TEXT;
            this.lat = lat;
            this.lon = lon;
            this.text = text;
        }

        @Override
        public void draw(Graphics2D g2, MapPanel map, int w, int h) {
            int x = map.mapLonToX(lon);
            int y = map.mapLatToY(lat);
            g2.setFont(new Font(fontName, fontStyle, fontSize));
            FontMetrics fm = g2.getFontMetrics();

            if (showMarker) {
                g2.setColor(textColor);
                g2.fillOval(x - 3, y - 3, 6, 6);
            }

            if (showBackground) {
                int tw = fm.stringWidth(text);
                g2.setColor(new Color(255, 255, 255, 200));
                g2.fillRect(x + 5, y - fm.getAscent(), tw + 4, fm.getHeight());
            }
            g2.setColor(textColor);
            g2.drawString(text, x + 5, y);
        }

        @Override
        public void drawHandles(Graphics2D g2, MapPanel map, int w, int h) {
            int x = map.mapLonToX(lon);
            int y = map.mapLatToY(lat);
            g2.setFont(new Font(fontName, fontStyle, fontSize));
            FontMetrics fm = g2.getFontMetrics();
            int tw = fm.stringWidth(text);
            int th = fm.getHeight();

            g2.setColor(Color.CYAN);
            g2.setStroke(new BasicStroke(1.0f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER,
                    10.0f, new float[]{3, 2}, 0));
            g2.drawRect(x + 3, y - fm.getAscent() - 2, tw + 8, th + 4);

            drawHandle(g2, x + 3, y - fm.getAscent() - 2);
            drawHandle(g2, x + 3 + tw + 8, y - fm.getAscent() - 2);
            drawHandle(g2, x + 3, y - fm.getAscent() + th + 2);
            drawHandle(g2, x + 3 + tw + 8, y - fm.getAscent() + th + 2);
        }

        @Override
        public boolean containsPoint(int px, int py, MapPanel map, int w, int h) {
            int x = map.mapLonToX(lon);
            int y = map.mapLatToY(lat);
            return px >= x - 5 && px <= x + 150 && py >= y - 20 && py <= y + 10;
        }

        @Override
        public int getHandleAt(int px, int py, MapPanel map, int w, int h) { return -1; }

        @Override
        public void moveBy(double dLon, double dLat) {
            lon += dLon;
            lat += dLat;
        }

        @Override
        public void showPropertiesDialog(Component parent) {
            JPanel panel = new JPanel(new GridLayout(0, 2, 5, 5));
            JTextField textField = new JTextField(text);
            JSpinner sizeSpinner = new JSpinner(new SpinnerNumberModel(fontSize, 6, 72, 1));
            JTextField latField = new JTextField(String.format(Locale.ROOT, "%.4f", lat));
            JTextField lonField = new JTextField(String.format(Locale.ROOT, "%.4f", lon));
            JCheckBox bgCheck = new JCheckBox("", showBackground);
            JCheckBox markerCheck = new JCheckBox("", showMarker);

            panel.add(new JLabel("Text Content:"));
            panel.add(textField);
            panel.add(new JLabel("Size:"));
            panel.add(sizeSpinner);
            panel.add(new JLabel("Location (lat, lon):"));
            JPanel locPanel = new JPanel(new GridLayout(1, 2));
            locPanel.add(latField);
            locPanel.add(lonField);
            panel.add(locPanel);
            panel.add(new JLabel("Marker (y/n):"));
            panel.add(markerCheck);
            panel.add(new JLabel("Background:"));
            panel.add(bgCheck);

            int result = JOptionPane.showConfirmDialog(parent, panel, "Text Properties",
                    JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
            if (result == JOptionPane.OK_OPTION) {
                text = textField.getText();
                fontSize = (Integer) sizeSpinner.getValue();
                showBackground = bgCheck.isSelected();
                showMarker = markerCheck.isSelected();
                try {
                    lat = Double.parseDouble(latField.getText().trim());
                    lon = Double.parseDouble(lonField.getText().trim());
                } catch (NumberFormatException ignored) {}
            }
        }
    }

    // ================================================================
    // Point/Marker object
    // ================================================================
    public static class PointObject extends GISObject {
        public double lat, lon;
        public int size = 8;
        public float edgeWidth = 1.0f;
        public Color edgeColor = Color.BLACK;
        public Color faceColor = Color.RED;
        public int markerType = 0; // 0=circle, 1=square, 2=triangle, 3=diamond

        public PointObject(double lat, double lon) {
            this.type = Type.POINT;
            this.lat = lat;
            this.lon = lon;
        }

        @Override
        public void draw(Graphics2D g2, MapPanel map, int w, int h) {
            int x = map.mapLonToX(lon);
            int y = map.mapLatToY(lat);
            g2.setStroke(new BasicStroke(edgeWidth));

            switch (markerType) {
                case 0: // circle
                    g2.setColor(faceColor);
                    g2.fillOval(x - size / 2, y - size / 2, size, size);
                    g2.setColor(edgeColor);
                    g2.drawOval(x - size / 2, y - size / 2, size, size);
                    break;
                case 1: // square
                    g2.setColor(faceColor);
                    g2.fillRect(x - size / 2, y - size / 2, size, size);
                    g2.setColor(edgeColor);
                    g2.drawRect(x - size / 2, y - size / 2, size, size);
                    break;
                case 2: // triangle
                    int[] tx = {x, x + size / 2, x - size / 2};
                    int[] ty = {y - size / 2, y + size / 2, y + size / 2};
                    g2.setColor(faceColor);
                    g2.fillPolygon(tx, ty, 3);
                    g2.setColor(edgeColor);
                    g2.drawPolygon(tx, ty, 3);
                    break;
                case 3: // diamond
                    int[] dx = {x, x + size / 2, x, x - size / 2};
                    int[] dy = {y - size / 2, y, y + size / 2, y};
                    g2.setColor(faceColor);
                    g2.fillPolygon(dx, dy, 4);
                    g2.setColor(edgeColor);
                    g2.drawPolygon(dx, dy, 4);
                    break;
            }
        }

        @Override
        public void drawHandles(Graphics2D g2, MapPanel map, int w, int h) {
            int x = map.mapLonToX(lon);
            int y = map.mapLatToY(lat);
            drawHandle(g2, x - size, y - size);
            drawHandle(g2, x + size, y - size);
            drawHandle(g2, x - size, y + size);
            drawHandle(g2, x + size, y + size);
        }

        @Override
        public boolean containsPoint(int px, int py, MapPanel map, int w, int h) {
            int x = map.mapLonToX(lon);
            int y = map.mapLatToY(lat);
            return Math.abs(px - x) <= size && Math.abs(py - y) <= size;
        }

        @Override
        public int getHandleAt(int px, int py, MapPanel map, int w, int h) { return -1; }

        @Override
        public void moveBy(double dLon, double dLat) {
            lon += dLon;
            lat += dLat;
        }

        @Override
        public void showPropertiesDialog(Component parent) {
            JPanel panel = new JPanel(new GridLayout(0, 2, 5, 5));
            JSpinner sizeSpinner = new JSpinner(new SpinnerNumberModel(size, 2, 50, 1));
            JSpinner widthSpinner = new JSpinner(new SpinnerNumberModel((double)edgeWidth, 0.5, 10.0, 0.5));
            JComboBox<String> typeCombo = new JComboBox<>(
                    new String[]{"Circle", "Square", "Triangle", "Diamond"});
            typeCombo.setSelectedIndex(markerType);

            panel.add(new JLabel("Point:"));
            panel.add(new JLabel(""));
            panel.add(new JLabel("Size:"));
            panel.add(sizeSpinner);
            panel.add(new JLabel("Edge Width:"));
            panel.add(widthSpinner);
            panel.add(new JLabel("Type:"));
            panel.add(typeCombo);

            int result = JOptionPane.showConfirmDialog(parent, panel, "Point Properties",
                    JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
            if (result == JOptionPane.OK_OPTION) {
                size = (Integer) sizeSpinner.getValue();
                edgeWidth = ((Double) widthSpinner.getValue()).floatValue();
                markerType = typeCombo.getSelectedIndex();
            }
        }
    }

    // ================================================================
    // Line object
    // ================================================================
    public static class LineObject extends GISObject {
        public final List<double[]> points = new ArrayList<>(); // [lon, lat]
        public float width = 1.5f;
        public Color color = Color.BLUE;

        public LineObject() {
            this.type = Type.LINE;
        }

        @Override
        public void draw(Graphics2D g2, MapPanel map, int w, int h) {
            if (points.size() < 2) return;
            g2.setColor(color);
            g2.setStroke(new BasicStroke(width));
            GeneralPath path = new GeneralPath();
            path.moveTo(map.mapLonToX(points.get(0)[0]), map.mapLatToY(points.get(0)[1]));
            for (int i = 1; i < points.size(); i++) {
                path.lineTo(map.mapLonToX(points.get(i)[0]), map.mapLatToY(points.get(i)[1]));
            }
            g2.draw(path);
        }

        @Override
        public void drawHandles(Graphics2D g2, MapPanel map, int w, int h) {
            for (double[] pt : points) {
                drawHandle(g2, map.mapLonToX(pt[0]), map.mapLatToY(pt[1]));
            }
        }

        @Override
        public boolean containsPoint(int px, int py, MapPanel map, int w, int h) {
            for (int i = 0; i < points.size() - 1; i++) {
                int x1 = map.mapLonToX(points.get(i)[0]);
                int y1 = map.mapLatToY(points.get(i)[1]);
                int x2 = map.mapLonToX(points.get(i + 1)[0]);
                int y2 = map.mapLatToY(points.get(i + 1)[1]);
                double dist = Line2D.ptSegDist(x1, y1, x2, y2, px, py);
                if (dist < 8) return true;
            }
            return false;
        }

        @Override
        public int getHandleAt(int px, int py, MapPanel map, int w, int h) {
            for (int i = 0; i < points.size(); i++) {
                int x = map.mapLonToX(points.get(i)[0]);
                int y = map.mapLatToY(points.get(i)[1]);
                if (Math.abs(px - x) <= HANDLE_SIZE && Math.abs(py - y) <= HANDLE_SIZE) return i;
            }
            return -1;
        }

        @Override
        public void moveBy(double dLon, double dLat) {
            for (double[] pt : points) { pt[0] += dLon; pt[1] += dLat; }
        }

        @Override
        public void showPropertiesDialog(Component parent) {
            JPanel panel = new JPanel(new GridLayout(0, 2, 5, 5));
            JSpinner widthSpinner = new JSpinner(new SpinnerNumberModel((double)width, 0.5, 10.0, 0.5));
            panel.add(new JLabel("Line:"));
            panel.add(new JLabel(""));
            panel.add(new JLabel("Width:"));
            panel.add(widthSpinner);

            int result = JOptionPane.showConfirmDialog(parent, panel, "Line Properties",
                    JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
            if (result == JOptionPane.OK_OPTION) {
                width = ((Double) widthSpinner.getValue()).floatValue();
            }
        }
    }

    // ================================================================
    // Polygon object
    // ================================================================
    public static class PolygonObject extends GISObject {
        public final List<double[]> points = new ArrayList<>(); // [lon, lat]
        public float edgeWidth = 0.5f;
        public Color edgeColor = Color.BLACK;
        public Color faceColor = new Color(0, 200, 200, 128);
        public float transparency = 1.0f;

        public PolygonObject() {
            this.type = Type.POLYGON;
        }

        @Override
        public void draw(Graphics2D g2, MapPanel map, int w, int h) {
            if (points.size() < 3) return;
            int[] xpts = new int[points.size()];
            int[] ypts = new int[points.size()];
            for (int i = 0; i < points.size(); i++) {
                xpts[i] = map.mapLonToX(points.get(i)[0]);
                ypts[i] = map.mapLatToY(points.get(i)[1]);
            }

            Composite old = g2.getComposite();
            g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, transparency));
            g2.setColor(faceColor);
            g2.fillPolygon(xpts, ypts, points.size());
            g2.setComposite(old);

            g2.setColor(edgeColor);
            g2.setStroke(new BasicStroke(edgeWidth));
            g2.drawPolygon(xpts, ypts, points.size());
        }

        @Override
        public void drawHandles(Graphics2D g2, MapPanel map, int w, int h) {
            for (double[] pt : points) {
                drawHandle(g2, map.mapLonToX(pt[0]), map.mapLatToY(pt[1]));
            }
        }

        @Override
        public boolean containsPoint(int px, int py, MapPanel map, int w, int h) {
            int[] xpts = new int[points.size()];
            int[] ypts = new int[points.size()];
            for (int i = 0; i < points.size(); i++) {
                xpts[i] = map.mapLonToX(points.get(i)[0]);
                ypts[i] = map.mapLatToY(points.get(i)[1]);
            }
            return new Polygon(xpts, ypts, points.size()).contains(px, py);
        }

        @Override
        public int getHandleAt(int px, int py, MapPanel map, int w, int h) {
            for (int i = 0; i < points.size(); i++) {
                int x = map.mapLonToX(points.get(i)[0]);
                int y = map.mapLatToY(points.get(i)[1]);
                if (Math.abs(px - x) <= HANDLE_SIZE && Math.abs(py - y) <= HANDLE_SIZE) return i;
            }
            return -1;
        }

        @Override
        public void moveBy(double dLon, double dLat) {
            for (double[] pt : points) { pt[0] += dLon; pt[1] += dLat; }
        }

        @Override
        public void showPropertiesDialog(Component parent) {
            JPanel panel = new JPanel(new GridLayout(0, 2, 5, 5));
            JSpinner widthSpinner = new JSpinner(new SpinnerNumberModel((double)edgeWidth, 0.1, 10.0, 0.5));
            JSpinner transSpinner = new JSpinner(new SpinnerNumberModel((double)transparency, 0.0, 1.0, 0.1));

            panel.add(new JLabel("Polygon:"));
            panel.add(new JLabel(""));
            panel.add(new JLabel("Edge Width:"));
            panel.add(widthSpinner);
            panel.add(new JLabel("Transparency:"));
            panel.add(transSpinner);

            int result = JOptionPane.showConfirmDialog(parent, panel, "Polygon Properties",
                    JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
            if (result == JOptionPane.OK_OPTION) {
                edgeWidth = ((Double) widthSpinner.getValue()).floatValue();
                transparency = ((Double) transSpinner.getValue()).floatValue();
            }
        }
    }
}
