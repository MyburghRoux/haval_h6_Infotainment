package com.haval.h6dash;

/**
 * Colours and shared constants. Two palettes: the "Tiles" day look from the chosen design, and
 * a night look from concept D (black background for the OLED screen, ice-blue accent, dimmer
 * text). Warnings (cold engine, low fuel, tyres, reverse) stay amber in both, so they still read
 * as warnings at night. Colours are read on every frame, so apply() takes effect on the next draw.
 */
final class Pal {
    private Pal() {}
    static int BG, BG_TOP, AMB, AMB2, AMB_FILL, AMB_ROW, AMB_LO, GLOW;
    static int WARN, WARN2, WARN_ROW, HOT_ROW;
    static int TEXT, DIM, FAINT, CARD, CARD2, CARD_ALT, EDGE, TRACK, TABBAR, INSET, VIDEO;
    static int GREEN, BLUE, RED, BODY1, BODY2, BODY_EDGE, GLASS, WHEEL;
    /** True while the night palette is in use. */
    static boolean night;
    /** Goes up by one each time the palette changes, so view pages know to rebuild. */
    static int gen;

    static { apply(false); }

    /** Switch palettes. Returns true if anything changed. */
    static synchronized boolean apply(boolean toNight) {
        if (gen > 0 && toNight == night) return false;
        night = toNight;
        gen++;
        if (!toNight) {
            BG = 0xFF0D0E11; BG_TOP = 0xFF1C1F27;
            AMB = 0xFFF2A33A; AMB2 = 0xFFFFC46B; AMB_FILL = 0xFF2A2115; AMB_ROW = 0xFF241B0E; AMB_LO = 0xFFA8661C; GLOW = 0xFF3A2A10;
            WARN = 0xFFF2A33A; WARN2 = 0xFFFFC46B; WARN_ROW = 0xFF241B0E; HOT_ROW = 0xFF2A1414;
            TEXT = 0xFFF2F3F5; DIM = 0xFF8B9099; FAINT = 0xFF4A4F58;
            CARD = 0xFF16181D; CARD2 = 0xFF1B1E24; CARD_ALT = 0xFF131519; EDGE = 0xFF24272E; TRACK = 0xFF23262D;
            TABBAR = 0xFF121418; INSET = 0xFF121418; VIDEO = 0xFF08090B;
            GREEN = 0xFF3ECF8E; BLUE = 0xFF5AA9FF; RED = 0xFFFF5D5D;
            BODY1 = 0xFF262932; BODY2 = 0xFF1C1F26; BODY_EDGE = 0xFF3A3E48; GLASS = 0xFF0F1115; WHEEL = 0xFF0B0C0F;
        } else {
            BG = 0xFF000000; BG_TOP = 0xFF04111A;
            AMB = 0xFF5BC0EB; AMB2 = 0xFF9ADCF7; AMB_FILL = 0xFF071822; AMB_ROW = 0xFF06141C; AMB_LO = 0xFF235E7A; GLOW = 0xFF0B2B3B;
            WARN = 0xFFE0952F; WARN2 = 0xFFF0B055; WARN_ROW = 0xFF1A1309; HOT_ROW = 0xFF1E0A0A;
            TEXT = 0xFFE3EAF0; DIM = 0xFF6C747F; FAINT = 0xFF363C44;
            CARD = 0xFF06080B; CARD2 = 0xFF0A0D11; CARD_ALT = 0xFF030405; EDGE = 0xFF141920; TRACK = 0xFF141920;
            TABBAR = 0xFF040507; INSET = 0xFF040507; VIDEO = 0xFF000000;
            GREEN = 0xFF33AD77; BLUE = 0xFF3A6CA6; RED = 0xFFE25252;
            BODY1 = 0xFF15181E; BODY2 = 0xFF0E1015; BODY_EDGE = 0xFF262A33; GLASS = 0xFF050608; WHEEL = 0xFF030405;
        }
        return true;
    }

    static final String TAG = "H6Dash";
    /** The design canvas. Everything is laid out in these units and scaled to the screen. */
    static final float W = 1920f, H = 720f;
    /** Content area between the top bar and the tab bar, in design units. */
    static final float CX0 = 40f, CY0 = 80f, CX1 = 1880f, CY1 = 624f;
}
