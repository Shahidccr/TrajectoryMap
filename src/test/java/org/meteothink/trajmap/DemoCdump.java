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
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;

/** Writes small invented HYSPLIT concentration files (cdump), so the dispersion figures and tables can be tested without real data. */
final class DemoCdump {
    private DemoCdump() {}

    static final int CELLS = 81;
    static final double STEP = 0.5;

    /** One run of the given number of days: the plume thins out over reachKm and leans towards the bearing (degrees). */
    static void write(File f, LocalDateTime start, int days, boolean backward, double lat, double lon, double reachKm, double bearing) throws IOException {
        double lat1 = Math.floor(lat) - 20, lon1 = Math.floor(lon) - 20;
        try (DataOutputStream o = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(f)))) {
            rec(o, text("DEMO"), start.getYear() % 100, start.getMonthValue(), start.getDayOfMonth(), start.getHour(), 0, 1, 1);
            rec(o, start.getYear() % 100, start.getMonthValue(), start.getDayOfMonth(), start.getHour(), (float) lat, (float) lon, 100f, 0);
            rec(o, CELLS, CELLS, (float) STEP, (float) STEP, (float) lat1, (float) lon1);
            rec(o, 1, 100);
            rec(o, 1, text("TEST"));
            ByteBuffer b = ByteBuffer.allocate(CELLS * CELLS * 8);
            int n = 0;
            double ux = Math.sin(Math.toRadians(bearing)), uy = Math.cos(Math.toRadians(bearing));
            for (int j = 0; j < CELLS; j++)
                for (int i = 0; i < CELLS; i++) {
                    double y = (lat1 + j * STEP - lat) * 111, x = (lon1 + i * STEP - lon) * 111 * Math.cos(Math.toRadians(lat)), r = Math.hypot(x, y);
                    double v = Math.exp(-r / reachKm) * (1.2 + (r == 0 ? 0 : (x * ux + y * uy) / r));
                    if (v < 1e-3) continue;
                    b.putShort((short) (i + 1)).putShort((short) (j + 1)).putFloat((float) (v * 1e-12));
                    n++;
                }
            byte[] cells = new byte[n * 8];
            System.arraycopy(b.array(), 0, cells, 0, cells.length);
            for (int d = 0; d < days; d++) {
                time(o, backward ? start.minusDays(d) : start.plusDays(d));
                time(o, backward ? start.minusDays(d + 1) : start.plusDays(d + 1));
                rec(o, text("TEST"), 100, n, cells);
            }
        }
    }

    private static byte[] text(String s) { return s.getBytes(StandardCharsets.US_ASCII); }

    private static void time(DataOutputStream o, LocalDateTime t) throws IOException {
        rec(o, t.getYear() % 100, t.getMonthValue(), t.getDayOfMonth(), t.getHour(), 0, 0);
    }

    /** A Fortran record: length, values (4 bytes each, or raw bytes), length. */
    private static void rec(DataOutputStream o, Object... values) throws IOException {
        ByteArrayOutputStream a = new ByteArrayOutputStream();
        DataOutputStream d = new DataOutputStream(a);
        for (Object v : values)
            if (v instanceof byte[]) d.write((byte[]) v);
            else if (v instanceof Float) d.writeFloat((Float) v);
            else d.writeInt((Integer) v);
        o.writeInt(a.size()); a.writeTo(o); o.writeInt(a.size());
    }
}
