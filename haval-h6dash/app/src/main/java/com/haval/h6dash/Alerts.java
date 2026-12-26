package com.haval.h6dash;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * What the ALERTS card on Home shows (driver, 2026-12-26, in place of "This drive"): the car's warnings, a pothole
 * ahead, windows closing by themselves, and every automation at work, with the time left where it has one. Most
 * important first. Only reads; the question about a felt jolt is RoadWatch's (asking()).
 */
final class Alerts {
    private Alerts() {}
    static final int RED = 0, WARN = 1, INFO = 2, GOOD = 3;
    /** How long an automation's result stays. */
    static final long DONE_MS = 15000;

    static final class Item {
        final int kind; final String text, sub;
        /** When its timer ends and how long it runs in all (0: no timer). */
        long until, total;
        /** Shown on the right in place of a timer ("120 m"), or null. */
        String right;
        Runnable tap;
        Item(int kind, String text, String sub) { this.kind = kind; this.text = text; this.sub = sub; }
        Item timer(long until, long total) { this.until = until; this.total = total; return this; }
    }

    static String left(long ms) {
        long s = Math.max(0, (ms + 999) / 1000);
        return s < 60 ? s + " s" : String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }

    static List<Item> now(final Car c, long now) {
        List<Item> l = new ArrayList<Item>();
        if (c.demo) {
            Item p = new Item(WARN, "Pothole ahead", "Hit 3 times"); p.right = "120 m"; l.add(p);
            l.add(new Item(INFO, "Arrive cool: 16 °C, fan 6", "Then your own settings come back").timer(now + 72000 - now % 30000, 120000));
            return l;
        }
        final RoadWatch rw = RoadWatch.get(c.context());
        Runnable tapped = new Runnable() { public void run() { rw.alertTapped(c); } };
        String a = rw.alert;
        if (a != null && rw.alertUrgent) {
            int cut = a.indexOf(" · ");
            Item i = new Item(RED, cut < 0 ? a : a.substring(0, cut), (cut < 0 ? "" : cap(a.substring(cut + 3)) + " · ") + (cut < 0 ? "Tap to hide" : "tap to hide"));
            i.tap = tapped; l.add(i);
        }
        long leave = Auto.leaveAt;
        if (leave > now) {
            Item i = new Item(WARN, "Closing windows and sunroof", "Tap to keep them open").timer(leave, Auto.LEAVE_MS);
            i.tap = new Runnable() { public void run() { Auto.leaveCancel(); } };
            l.add(i);
        }
        RoadWatch.Pothole q = rw.ahead; double m = rw.aheadM;
        if (q != null && !Double.isNaN(m)) {
            Item i = new Item(WARN, q.name() + " ahead", q.bump ? "Slow down" : q.hits > 1 ? "Hit " + q.hits + " times" : q.hits == 1 ? "Hit once" : "You added it");
            i.right = Math.round(m / 10) * 10 + " m"; l.add(i);
        }
        if (a != null && rw.alertTapSwitches) {
            int cut = a.indexOf(": ");
            Item i = new Item(WARN, cut < 0 ? a : a.substring(0, cut), cut < 0 ? "" : cap(a.substring(cut + 2)));
            i.tap = tapped; l.add(i);
        }
        TyreWatch tw = TyreWatch.get(c.context());
        String ty = tw.worst();
        if (ty != null) {
            int cut = ty.indexOf(": ");
            l.add(new Item(tw.anyFast() ? RED : WARN, cut < 0 ? ty : ty.substring(0, cut), cut < 0 ? "Tyre pressure" : cap(ty.substring(cut + 2))));
        }
        // what an automation just did, then what is still going on
        Controls k = c.controls;
        if (k.autoAt != 0 && now - k.autoAt < DONE_MS)
            l.add(new Item(k.autoOk > 0 ? GOOD : k.autoOk < 0 ? WARN : INFO, k.autoWhat, k.autoState));
        Auto.atWork(l, c, now);
        ClimateAuto.atWork(l, now);
        SoundAuto.atWork(l);
        return l;
    }

    private static String cap(String s) { return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1); }
}
