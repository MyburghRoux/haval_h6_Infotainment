package com.haval.h6dash;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Stops asking the car for a value it keeps not having. The car logs an error for every such
 * request (about 3 a second on the first drive, all for values this H6 doesn't offer), so after
 * LIMIT misses in a row the key is left alone for PAUSE_MS, then tried once; a hit clears it.
 */
final class Backoff {
    static final int LIMIT = 10;
    static final long PAUSE_MS = 60000;

    private final Map<Long, Integer> misses = new ConcurrentHashMap<Long, Integer>();
    private final Map<Long, Long> until = new ConcurrentHashMap<Long, Long>();

    static long key(int id, int area) { return ((long) id << 32) | (area & 0xFFFFFFFFL); }

    boolean skip(long k, long now) {
        Long u = until.get(k);
        return u != null && now < u;
    }

    void miss(long k, long now) {
        Integer n = misses.get(k);
        int c = n == null ? 1 : n + 1;
        if (c >= LIMIT) { until.put(k, now + PAUSE_MS); c = LIMIT - 1; }   // one more miss after the pause re-pauses
        misses.put(k, c);
    }

    /** Leave it alone for PAUSE_MS straight away (it answered too slowly). */
    void pause(long k, long now) { until.put(k, now + PAUSE_MS); }

    void hit(long k) {
        if (misses.remove(k) != null) until.remove(k);
    }

    void clear() { misses.clear(); until.clear(); }

    /** Keys currently left alone, for the report. */
    int paused(long now) {
        int n = 0;
        for (Long u : until.values()) if (now < u) n++;
        return n;
    }
}
