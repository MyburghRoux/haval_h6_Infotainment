package com.haval.h6dash;

import android.media.AudioManager;
import android.media.ToneGenerator;

/**
 * The warning beep (potholes ahead, too steep). Driver, 2026-12-20: "a bit quiet". It was a short tone on
 * the notification stream (5 of 7 on this head unit) at 90 %; now the alarm stream (6 of 7, meant for
 * warnings), the tone at full volume, and a longer double beep that carries over music and road noise.
 */
final class Beep {
    private Beep() {}
    private static ToneGenerator tone;

    static synchronized void warn() {
        try {
            if (tone == null) tone = new ToneGenerator(AudioManager.STREAM_ALARM, ToneGenerator.MAX_VOLUME);
            tone.startTone(ToneGenerator.TONE_PROP_BEEP2, 450);
        } catch (Throwable t) { L.w("beep: " + t); tone = null; }
    }
}
