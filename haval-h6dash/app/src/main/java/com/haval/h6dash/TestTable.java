package com.haval.h6dash;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** The Test tab's rows, read from the generated TestFns table. */
final class TestTable {
    private TestTable() {}

    static final char SETTING = 'S', HVAC = 'H', KEY = 'K', VENDOR = 'V';
    static final char WRITE = 'W', READ = 'R', BLOCKED = 'B';

    static final class Row {
        final char kind, mode;
        final int id;
        final String group, label, note, key;
        final int[] vals; final String[] names;
        final int lo, hi, step;
        final int[] writeVals;
        /** Vendor signals: the property's area. */
        final int area;

        Row(String spec) {
            String[] f = spec.split("\\|", -1);
            kind = f[0].charAt(0);
            id = Integer.parseInt(f[1]);
            group = f[2]; label = f[3]; mode = f[4].charAt(0);
            List<Integer> v = new ArrayList<Integer>(); List<String> n = new ArrayList<String>();
            if (!f[5].isEmpty()) for (String p : f[5].split(",")) {
                int eq = p.indexOf('=');
                v.add(Integer.parseInt(p.substring(0, eq))); n.add(p.substring(eq + 1));
            }
            vals = new int[v.size()]; names = n.toArray(new String[0]);
            for (int i = 0; i < vals.length; i++) vals[i] = v.get(i);
            if (!f[6].isEmpty()) {
                String[] r = f[6].split("\\.\\.|/");
                lo = Integer.parseInt(r[0]); hi = Integer.parseInt(r[1]); step = Integer.parseInt(r[2]);
            } else { lo = 0; hi = -1; step = 1; }
            note = f[7];
            area = kind == VENDOR ? Integer.parseInt(f[8]) : 0;
            if (kind == KEY) { key = f[8]; writeVals = null; }
            else if (kind == VENDOR) { key = null; writeVals = null; }
            else {
                key = null;
                if (f[8].isEmpty()) writeVals = null;
                else {
                    String[] w = f[8].split(",");
                    writeVals = new int[w.length];
                    for (int i = 0; i < w.length; i++) writeVals[i] = Integer.parseInt(w[i]);
                }
            }
        }

        boolean ranged() { return hi >= lo; }

        /** The value's name from the car's library, or the number. */
        String name(int v) {
            for (int i = 0; i < vals.length; i++) if (vals[i] == v) return names[i];
            if (kind == HVAC && (id == 16 || id == 17) && v >= 160 && v <= 320) return (v / 10) + "." + (v % 10) + " °C";
            return Integer.toString(v);
        }

        /** The values the Test tab offers as buttons (steppers are separate). */
        int[] buttons() {
            if (mode != WRITE || ranged()) return new int[0];
            return writeVals != null ? writeVals : vals;
        }

        /** Whether the Test tab may send v. */
        boolean writable(int v) {
            if (mode != WRITE) return false;
            if (ranged()) return v >= lo && v <= hi && (v - lo) % step == 0;
            for (int b : buttons()) if (b == v) return true;
            return false;
        }

        String id() {
            if (kind == VENDOR) return String.format(java.util.Locale.US, "0x%08x", id) + (area != 0 ? " area " + area : "");
            return kind == KEY ? key : (kind == HVAC ? "climate " : "fn ") + id;
        }
    }

    static final List<Row> ROWS;
    static {
        List<Row> r = new ArrayList<Row>();
        for (String s : TestFns.ROWS) r.add(new Row(s));
        ROWS = Collections.unmodifiableList(r);
    }

    static Row find(char kind, int id) {
        for (Row r : ROWS) if (r.kind == kind && r.id == id && kind != KEY) return r;   // vendor ids are unique too
        return null;
    }

    static Row key(String key) {
        for (Row r : ROWS) if (r.kind == KEY && r.key.equals(key)) return r;
        return null;
    }
}
