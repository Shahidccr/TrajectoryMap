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
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * A small Excel (.xlsx) writer: several sheets of text and numbers, a bold title, a bold header row
 * with a fill, a frozen header and column widths. Numbers stay numbers (with their shown decimals).
 */
public class XlsxWriter {

    static class Sheet {
        String name;
        String title, note;
        String[] head;
        List<String[]> rows = new ArrayList<>();
    }

    private final List<Sheet> sheets = new ArrayList<>();

    /** Adds a sheet; title and note may be null. Returns nothing; names are made unique and Excel-safe. */
    public void add(String name, String title, String[] head, List<String[]> rows, String note) {
        Sheet s = new Sheet();
        String n = name.replaceAll("[\\\\/?*\\[\\]:]", "_");
        if (n.length() > 31) n = n.substring(0, 31);
        String base = n; int k = 2;
        while (exists(n)) { String suf = "_" + k++; n = (base.length() + suf.length() > 31 ? base.substring(0, 31 - suf.length()) : base) + suf; }
        s.name = n; s.title = title; s.head = head; s.rows = rows; s.note = note;
        sheets.add(s);
    }

    private boolean exists(String n) { for (Sheet s : sheets) if (s.name.equalsIgnoreCase(n)) return true; return false; }

    /** Parses CSV text (RFC 4180 quotes) into header + rows and adds it as a sheet. */
    public void addCsv(String name, String csv) {
        List<String[]> all = parseCsv(csv);
        if (all.isEmpty()) return;
        add(name, null, all.get(0), all.subList(1, all.size()), null);
    }

    static List<String[]> parseCsv(String s) {
        List<String[]> out = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder f = new StringBuilder();
        boolean q = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (q) {
                if (c == '"') { if (i + 1 < s.length() && s.charAt(i + 1) == '"') { f.append('"'); i++; } else q = false; }
                else f.append(c);
            } else if (c == '"') q = true;
            else if (c == ',') { row.add(f.toString()); f.setLength(0); }
            else if (c == '\r') { }
            else if (c == '\n') { row.add(f.toString()); f.setLength(0); out.add(row.toArray(new String[0])); row = new ArrayList<>(); }
            else f.append(c);
        }
        if (f.length() > 0 || !row.isEmpty()) { row.add(f.toString()); out.add(row.toArray(new String[0])); }
        return out;
    }

    // styles: 0 normal, 1 bold title, 2 header, 3 note (italic grey), 4 int, 5 1 dp, 6 2 dp, 7 thousands, 8 3+ dp general
    static final int S_TITLE = 1, S_HEAD = 2, S_NOTE = 3, S_INT = 4, S_D1 = 5, S_D2 = 6, S_K = 7, S_GEN = 8;

    public void write(File f) throws IOException {
        try (ZipOutputStream z = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(f)))) {
            put(z, "[Content_Types].xml", contentTypes());
            put(z, "_rels/.rels", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                    + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>");
            StringBuilder wb = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" "
                    + "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"><sheets>");
            StringBuilder rel = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">");
            for (int i = 0; i < sheets.size(); i++) {
                wb.append("<sheet name=\"").append(esc(sheets.get(i).name)).append("\" sheetId=\"").append(i + 1).append("\" r:id=\"rId").append(i + 1).append("\"/>");
                rel.append("<Relationship Id=\"rId").append(i + 1).append("\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet")
                        .append(i + 1).append(".xml\"/>");
            }
            rel.append("<Relationship Id=\"rId").append(sheets.size() + 1).append("\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>");
            put(z, "xl/workbook.xml", wb.append("</sheets></workbook>").toString());
            put(z, "xl/_rels/workbook.xml.rels", rel.append("</Relationships>").toString());
            put(z, "xl/styles.xml", styles());
            for (int i = 0; i < sheets.size(); i++) put(z, "xl/worksheets/sheet" + (i + 1) + ".xml", sheet(sheets.get(i)));
        }
    }

    private static void put(ZipOutputStream z, String name, String s) throws IOException {
        z.putNextEntry(new ZipEntry(name));
        z.write(s.getBytes(StandardCharsets.UTF_8));
        z.closeEntry();
    }

    private String contentTypes() {
        StringBuilder b = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                + "<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>"
                + "<Override PartName=\"/xl/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/>");
        for (int i = 0; i < sheets.size(); i++)
            b.append("<Override PartName=\"/xl/worksheets/sheet").append(i + 1).append(".xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>");
        return b.append("</Types>").toString();
    }

    private static String styles() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n<styleSheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">"
                + "<numFmts count=\"2\"><numFmt numFmtId=\"164\" formatCode=\"0.0\"/><numFmt numFmtId=\"165\" formatCode=\"#,##0\"/></numFmts>"
                + "<fonts count=\"4\"><font><sz val=\"11\"/><name val=\"Times New Roman\"/></font><font><b/><sz val=\"12\"/><name val=\"Times New Roman\"/></font>"
                + "<font><b/><sz val=\"11\"/><name val=\"Times New Roman\"/></font><font><i/><sz val=\"10\"/><color rgb=\"FF555555\"/><name val=\"Times New Roman\"/></font></fonts>"
                + "<fills count=\"3\"><fill><patternFill patternType=\"none\"/></fill><fill><patternFill patternType=\"gray125\"/></fill>"
                + "<fill><patternFill patternType=\"solid\"><fgColor rgb=\"FFE8EEF4\"/><bgColor indexed=\"64\"/></patternFill></fill></fills>"
                + "<borders count=\"2\"><border><left/><right/><top/><bottom/><diagonal/></border>"
                + "<border><left/><right/><top style=\"thin\"/><bottom style=\"thin\"/><diagonal/></border></borders>"
                + "<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>"
                + "<cellXfs count=\"9\">"
                + "<xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\"/>"
                + "<xf numFmtId=\"0\" fontId=\"1\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyFont=\"1\"/>"
                + "<xf numFmtId=\"0\" fontId=\"2\" fillId=\"2\" borderId=\"1\" xfId=\"0\" applyFont=\"1\" applyFill=\"1\" applyBorder=\"1\"/>"
                + "<xf numFmtId=\"0\" fontId=\"3\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyFont=\"1\"/>"
                + "<xf numFmtId=\"1\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/>"
                + "<xf numFmtId=\"164\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/>"
                + "<xf numFmtId=\"2\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/>"
                + "<xf numFmtId=\"165\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/>"
                + "<xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\"/>"
                + "</cellXfs><cellStyles count=\"1\"><cellStyle name=\"Normal\" xfId=\"0\" builtinId=\"0\"/></cellStyles></styleSheet>";
    }

    private String sheet(Sheet s) {
        int nc = s.head.length;
        for (String[] r : s.rows) nc = Math.max(nc, r.length);
        double[] w = new double[nc];
        for (int c = 0; c < nc; c++) w[c] = c < s.head.length ? s.head[c].length() : 4;
        for (String[] r : s.rows) for (int c = 0; c < r.length; c++) w[c] = Math.max(w[c], r[c].length());
        StringBuilder b = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">");
        int headRow = s.title == null ? 1 : 3;
        b.append("<sheetViews><sheetView workbookViewId=\"0\"><pane ySplit=\"").append(headRow).append("\" topLeftCell=\"A").append(headRow + 1)
                .append("\" activePane=\"bottomLeft\" state=\"frozen\"/></sheetView></sheetViews>");
        b.append("<cols>");
        for (int c = 0; c < nc; c++) b.append("<col min=\"").append(c + 1).append("\" max=\"").append(c + 1).append("\" width=\"")
                .append(String.format(Locale.ROOT, "%.1f", Math.min(60, Math.max(8, w[c] * 1.1 + 2)))).append("\" customWidth=\"1\"/>");
        b.append("</cols><sheetData>");
        int r = 1;
        if (s.title != null) {
            b.append("<row r=\"1\">").append(str(0, 1, s.title, S_TITLE)).append("</row>");
            r = 3;
        }
        b.append("<row r=\"").append(r).append("\">");
        for (int c = 0; c < s.head.length; c++) b.append(str(c, r, s.head[c], S_HEAD));
        b.append("</row>");
        for (String[] row : s.rows) {
            r++;
            b.append("<row r=\"").append(r).append("\">");
            for (int c = 0; c < row.length; c++) b.append(cell(c, r, row[c]));
            b.append("</row>");
        }
        if (s.note != null && !s.note.isEmpty()) {
            r += 2;
            b.append("<row r=\"").append(r).append("\">").append(str(0, r, s.note, S_NOTE)).append("</row>");
        }
        return b.append("</sheetData></worksheet>").toString();
    }

    static String ref(int c, int r) {
        StringBuilder b = new StringBuilder();
        int x = c + 1;
        while (x > 0) { int m = (x - 1) % 26; b.insert(0, (char) ('A' + m)); x = (x - 1) / 26; }
        return b.append(r).toString();
    }

    private static String str(int c, int r, String v, int style) {
        return "<c r=\"" + ref(c, r) + "\" t=\"inlineStr\"" + (style == 0 ? "" : " s=\"" + style + "\"") + "><is><t xml:space=\"preserve\">" + esc(v) + "</t></is></c>";
    }

    /** Numbers (also with thousands separators or a leading +/minus sign) become numeric cells. */
    static String cell(int c, int r, String v) {
        if (v == null || v.isEmpty()) return "";
        String t = v.trim().replace('\u2212', '-');
        if (t.startsWith("+")) t = t.substring(1);
        boolean thousands = t.matches("-?\\d{1,3}(,\\d{3})+(\\.\\d+)?");
        String plain = thousands ? t.replace(",", "") : t;
        if (plain.matches("-?\\d+(\\.\\d+)?([eE][-+]?\\d+)?") && !(plain.length() > 1 && plain.startsWith("0") && !plain.startsWith("0.") && !plain.contains("e"))) {
            int dot = plain.indexOf('.');
            int dec = dot < 0 || plain.contains("e") || plain.contains("E") ? 0 : plain.length() - dot - 1;
            int st = thousands ? S_K : plain.contains("e") || plain.contains("E") ? S_GEN : dec == 0 ? S_INT : dec == 1 ? S_D1 : dec == 2 ? S_D2 : S_GEN;
            return "<c r=\"" + ref(c, r) + "\" s=\"" + st + "\"><v>" + plain + "</v></c>";
        }
        return str(c, r, v, 0);
    }

    static String esc(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (char ch : s.toCharArray()) {
            switch (ch) {
                case '&': b.append("&amp;"); break;
                case '<': b.append("&lt;"); break;
                case '>': b.append("&gt;"); break;
                case '"': b.append("&quot;"); break;
                default: if (ch >= 0x20 || ch == '\t' || ch == '\n') b.append(ch);
            }
        }
        return b.toString();
    }
}
