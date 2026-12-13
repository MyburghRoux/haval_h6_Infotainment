package com.haval.h6dash;

import android.content.SharedPreferences;

/**
 * User-assignable signals. The H6 exposes coolant, boost, intake air, gearbox
 * temperature and battery voltage somewhere in its vendor properties, but those
 * ids are not mapped yet. Any row on the All data page can be assigned to one of
 * these slots (value * factor + offset). Stored in SharedPreferences.
 */
final class Slots {
    static final String[] KEYS = {"coolant", "oil", "intake", "gearbox", "boost", "battv"};
    static final String[] LABELS = {"Coolant", "Engine oil", "Intake air", "Gearbox", "Boost", "Battery voltage"};
    static final String[] UNITS = {"°C", "°C", "°C", "°C", "bar", "V"};

    /** One assignment: source is "p" (car property id+area) or "f" (vendor function id). */
    static final class Map {
        final String src; final int id, area; final double factor, offset;
        Map(String src, int id, int area, double factor, double offset) {
            this.src = src; this.id = id; this.area = area; this.factor = factor; this.offset = offset;
        }
        String encode() { return src + ":" + id + ":" + area + ":" + factor + ":" + offset; }
        static Map decode(String s) {
            if (s == null) return null;
            try {
                String[] p = s.split(":");
                return new Map(p[0], Integer.parseInt(p[1]), Integer.parseInt(p[2]),
                        Double.parseDouble(p[3]), Double.parseDouble(p[4]));
            } catch (Throwable t) { return null; }
        }
        String describe() {
            String base = "p".equals(src) ? (CarBridge.nameFor(id) + (area != 0 ? " area " + area : ""))
                    : ("vendor function " + id);
            String f = "";
            if (factor != 1) f += " × " + trim(factor);
            if (offset != 0) f += (offset > 0 ? " + " : " − ") + trim(Math.abs(offset));
            return base + f;
        }
    }

    static String trim(double d) {
        if (d == Math.rint(d)) return String.valueOf((long) d);
        return String.valueOf(d);
    }

    static Map get(SharedPreferences sp, int slot) { return Map.decode(sp.getString("slot." + KEYS[slot], null)); }
    static void set(SharedPreferences sp, int slot, Map m) {
        if (m == null) sp.edit().remove("slot." + KEYS[slot]).apply();
        else sp.edit().putString("slot." + KEYS[slot], m.encode()).apply();
    }
}
