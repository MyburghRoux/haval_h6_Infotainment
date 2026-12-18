package com.haval.h6dash;

import android.content.ComponentName;
import android.content.Context;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.util.List;

/**
 * What the car is playing, for the header: title and artist from whichever media session publishes
 * them (Bluetooth audio does, through com.android.bluetooth), or from CarPlay through the car's own
 * aptiv.media library (CarPlay doesn't publish a media session). Reads the sessions every two seconds; needs MEDIA_CONTENT_CONTROL, which the system
 * uid has. Only reads; nothing is sent to the player.
 */
final class NowPlaying {
    static final long POLL_MS = 2000;

    volatile String title, artist, album, source;
    volatile boolean playing;
    /** Track length and position in ms (-1 unknown), position as of posAt; album art when the source sends it. */
    volatile long durMs = -1, posMs = -1, posAt;
    volatile android.graphics.Bitmap art;

    private final Context ctx;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable changed;
    private MediaSessionManager msm;
    private volatile MediaController shownController;   // the Bluetooth (or other) session on screen, for next / previous
    private boolean running, warned;

    NowPlaying(Context ctx, Runnable changed) { this.ctx = ctx.getApplicationContext(); this.changed = changed; }

    void start() { if (running) return; running = true; connectIpod(); ui.post(poll); }

    // ---- CarPlay / iPod: the car's aptiv.media library (shared library aptiv.core), as the car's media
    // screen uses it. Its IPodManager answers getId3Info() and getPlaybackStatus() (1 = playing).
    private Object aptivMedia, ipod;
    private boolean ipodTried;

    private void connectIpod() {
        if (ipodTried) return;
        ipodTried = true;
        try {
            final Class<?> am = Class.forName("aptiv.media.AptivMedia");
            Class<?> cb = Class.forName("aptiv.media.AptivMedia$AptivMediaConnectionCallback");
            Object listener = java.lang.reflect.Proxy.newProxyInstance(cb.getClassLoader(), new Class<?>[]{cb},
                    new java.lang.reflect.InvocationHandler() {
                        public Object invoke(Object proxy, java.lang.reflect.Method m, Object[] args) {
                            String n = m.getName();
                            if (n.equals("onConnected")) {
                                try { ipod = am.getMethod("getIPodManager").invoke(aptivMedia); Log.i(Pal.TAG, "now playing: CarPlay / iPod source ready"); }
                                catch (Throwable t) { Log.w(Pal.TAG, "now playing: iPod manager: " + t); }
                            } else if (n.startsWith("onDisconnected") || n.startsWith("onServiceDisconnected")) ipod = null;
                            else if (n.equals("hashCode")) return System.identityHashCode(proxy);
                            else if (n.equals("equals")) return proxy == args[0];
                            else if (n.equals("toString")) return "NowPlaying.AptivMediaCallback";
                            return null;
                        }
                    });
            aptivMedia = am.getConstructor(Context.class, cb).newInstance(ctx, listener);
            am.getMethod("connect").invoke(aptivMedia);
        } catch (Throwable t) { Log.i(Pal.TAG, "now playing: no CarPlay source (" + t + ")"); }
    }

    /** CarPlay / iPod now: {title, artist, album, playing "1"/"0", durMs, posMs}, or null; art goes to ipodArt. */
    private android.graphics.Bitmap ipodArt;
    private String[] ipodNow() {
        Object m = ipod;
        if (m == null) return null;
        try {
            Class<?> mk = m.getClass();
            Object id3 = mk.getMethod("getId3Info").invoke(m);
            if (id3 == null) return null;
            Class<?> ik = id3.getClass();
            String t = (String) ik.getMethod("getTitle").invoke(id3);
            String a = (String) ik.getMethod("getArtist").invoke(id3);
            String al = null;
            try { al = (String) ik.getMethod("getAlbum").invoke(id3); } catch (Throwable ignore) {}
            if (t == null || t.trim().isEmpty()) return null;
            int st = (Integer) mk.getMethod("getPlaybackStatus").invoke(m);
            long dur = -1, pos = -1;
            try {
                dur = (Integer) mk.getMethod("getPlaybackDuration").invoke(m);
                pos = (Integer) mk.getMethod("getPlaybackElapsedTime").invoke(m);
                if (dur > 0 && dur < 20000) { dur *= 1000; pos *= 1000; }   // seconds, not ms (no song is under 20 ms)
            } catch (Throwable ignore) {}
            try { ipodArt = (android.graphics.Bitmap) mk.getMethod("getArtwork").invoke(m); } catch (Throwable ignore) { ipodArt = null; }
            return new String[]{t, a, al, st == 1 ? "1" : "0", String.valueOf(dur), String.valueOf(pos)};
        } catch (Throwable t) { return null; }
    }

    // ---- controls: next, previous, play / pause on whatever is showing. CarPlay takes a press and a
    // release (playControl(code, 1) then (code, 0)), as the car's own media screen sends them;
    // codes 3 play / pause, 4 next, 5 previous (com.gwmv3.media IosMediaPresenter).
    static final int CP_PLAY_PAUSE = 3, CP_NEXT = 4, CP_PREVIOUS = 5;

    void next() { control(CP_NEXT); }
    void previous() { control(CP_PREVIOUS); }
    void playPause() { control(CP_PLAY_PAUSE); }

    private void control(final int code) {
        final boolean cp = "CarPlay".equals(source);
        final Object m = ipod;
        final MediaController mc = shownController;
        new Thread(new Runnable() { public void run() {
            try {
                if (cp && m != null) {
                    java.lang.reflect.Method pc = m.getClass().getMethod("playControl", int.class, int.class);
                    pc.invoke(m, code, 1);
                    try { Thread.sleep(80); } catch (InterruptedException ignore) {}
                    pc.invoke(m, code, 0);
                } else if (mc != null) {
                    MediaController.TransportControls tc = mc.getTransportControls();
                    if (code == CP_NEXT) tc.skipToNext();
                    else if (code == CP_PREVIOUS) tc.skipToPrevious();
                    else if (playing) tc.pause(); else tc.play();
                } else return;
                Log.i(Pal.TAG, "now playing: " + (code == CP_NEXT ? "next" : code == CP_PREVIOUS ? "previous" : "play / pause") + " on " + source);
                ui.removeCallbacks(poll);
                ui.postDelayed(poll, 400);   // show the new song soon
            } catch (Throwable t) { Log.w(Pal.TAG, "now playing: control " + code + ": " + t); }
        }}).start();
    }

    void stop() { running = false; ui.removeCallbacks(poll); }

    /** The song's title for the header, or null when nothing has one. */
    String line() {
        String t = title;
        return t == null || t.isEmpty() ? null : t;
    }

    /** Where the song is now, in ms (moves on between reads while playing), or -1. */
    long positionNow() {
        long p = posMs;
        if (p < 0) return -1;
        if (playing) p += System.currentTimeMillis() - posAt;
        long d = durMs;
        return d > 0 ? Math.min(p, d) : p;
    }

    private final Runnable poll = new Runnable() { public void run() {
        if (!running) return;
        try { read(); } catch (Throwable t) {
            if (!warned) { warned = true; Log.w(Pal.TAG, "now playing: " + t); }
        }
        ui.postDelayed(this, POLL_MS);
    }};

    private void read() {
        if (msm == null) msm = (MediaSessionManager) ctx.getSystemService(Context.MEDIA_SESSION_SERVICE);
        if (msm == null) return;
        List<MediaController> list = msm.getActiveSessions((ComponentName) null);
        MediaController best = null;
        int bestRank = -1;
        for (MediaController m : list) {
            MediaMetadata md = m.getMetadata();
            String t = md == null ? null : md.getString(MediaMetadata.METADATA_KEY_TITLE);
            if (t == null || t.trim().isEmpty()) continue;
            PlaybackState ps = m.getPlaybackState();
            int st = ps == null ? 0 : ps.getState();
            int rank = st == PlaybackState.STATE_PLAYING ? 2 : st == PlaybackState.STATE_PAUSED ? 1 : 0;
            if (rank > bestRank) { best = m; bestRank = rank; }
        }
        String t = null, a = null, al = null, src = null;
        boolean pl = false;
        long dur = -1, pos = -1;
        android.graphics.Bitmap bm = null;
        String[] cp = ipodNow();
        if (cp != null && (bestRank < 2 || "1".equals(cp[3]))) {   // CarPlay, unless only it is paused while another plays
            t = cp[0]; a = cp[1]; al = cp[2]; src = "CarPlay"; pl = "1".equals(cp[3]);
            dur = Long.parseLong(cp[4]); pos = Long.parseLong(cp[5]); bm = ipodArt;
        } else if (best != null) {
            MediaMetadata md = best.getMetadata();
            t = md.getString(MediaMetadata.METADATA_KEY_TITLE);
            a = md.getString(MediaMetadata.METADATA_KEY_ARTIST);
            if (a == null || a.isEmpty()) a = md.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST);
            al = md.getString(MediaMetadata.METADATA_KEY_ALBUM);
            dur = md.getLong(MediaMetadata.METADATA_KEY_DURATION);
            if (dur <= 0) dur = -1;
            PlaybackState ps = best.getPlaybackState();
            if (ps != null && ps.getPosition() >= 0) pos = ps.getPosition();
            bm = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
            if (bm == null) bm = md.getBitmap(MediaMetadata.METADATA_KEY_ART);
            String pk = best.getPackageName();
            src = "com.android.bluetooth".equals(pk) ? "Bluetooth" : pk;
            pl = bestRank == 2;
        }
        album = al; durMs = dur; posMs = pos; posAt = System.currentTimeMillis(); art = bm;
        shownController = "CarPlay".equals(src) ? null : best;
        boolean diff = !eq(t, title) || !eq(a, artist) || pl != playing;
        title = t; artist = a; source = src; playing = pl;
        if (diff) {
            Log.i(Pal.TAG, "now playing: " + (t == null ? "nothing" : "\"" + t + "\" by " + a + " from " + src + (pl ? "" : " (paused)")));
            if (changed != null) changed.run();
        }
    }

    private static boolean eq(String a, String b) { return a == null ? b == null : a.equals(b); }
}
