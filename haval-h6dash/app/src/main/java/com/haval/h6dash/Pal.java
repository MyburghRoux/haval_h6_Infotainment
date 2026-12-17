package com.haval.h6dash;

/**
 * Colours and shared constants: the "Ambient Red" look chosen on 2026-12-17, from the car itself.
 * Black trim for the background, the paint's red for the accent (like the ambient lighting),
 * silver for detail, the cream headliner for text. Two strengths: normal, and a dimmer one for
 * night (tap the clock). Warnings stay amber so they never read as the accent; real danger is a
 * brighter orange-red. Colours are read on every frame, so apply() takes effect on the next draw.
 * The names (AMB = accent) are kept from the first look so the pages need no renaming.
 */
final class Pal {
    private Pal() {}
    static int BG, BG_TOP, AMB, AMB2, AMB_FILL, AMB_ROW, AMB_LO, GLOW;
    static int WARN, WARN2, WARN_ROW, HOT_ROW;
    static int TEXT, DIM, FAINT, CARD, CARD2, CARD_ALT, EDGE, TRACK, TABBAR, INSET, VIDEO;
    static int GREEN, BLUE, RED, BODY1, BODY2, BODY_EDGE, GLASS, WHEEL;
    /** Silver (rims) for bars and detail; RAIL for the navigation strip and its red edge. */
    static int SILVER, RAIL, RAIL_EDGE;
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
            BG = 0xFF0B0B0C; BG_TOP = 0xFF161013;
            AMB = 0xFFE0243A; AMB2 = 0xFFFF6B78; AMB_FILL = 0xFF200D11; AMB_ROW = 0xFF1C0C10; AMB_LO = 0xFF8E1020; GLOW = 0xFF3A1218;
            WARN = 0xFFF2A33A; WARN2 = 0xFFFFC46B; WARN_ROW = 0xFF241B0E; HOT_ROW = 0xFF2A1210;
            TEXT = 0xFFF1EADB; DIM = 0xFF9AA0A6; FAINT = 0xFF5C6068;
            CARD = 0xFF141416; CARD2 = 0xFF1D1D20; CARD_ALT = 0xFF111113; EDGE = 0xFF26262A; TRACK = 0xFF26262A;
            TABBAR = 0xFF070708; INSET = 0xFF0E0E10; VIDEO = 0xFF000000;
            GREEN = 0xFF3FB97A; BLUE = 0xFFC9CDD2; RED = 0xFFFF5A3C;
            BODY1 = 0xFF2A2B30; BODY2 = 0xFF1E1F23; BODY_EDGE = 0xFF4A4C52; GLASS = 0xFF0E0F12; WHEEL = 0xFF08080A;
            SILVER = 0xFFC9CDD2; RAIL = 0xFF070708; RAIL_EDGE = 0xFF8E1020;
        } else {
            BG = 0xFF000000; BG_TOP = 0xFF0A0607;
            AMB = 0xFFC81F33; AMB2 = 0xFFE85A66; AMB_FILL = 0xFF16080B; AMB_ROW = 0xFF12070A; AMB_LO = 0xFF6E0C18; GLOW = 0xFF280C11;
            WARN = 0xFFE0952F; WARN2 = 0xFFF0B055; WARN_ROW = 0xFF1A1309; HOT_ROW = 0xFF1E0A08;
            TEXT = 0xFFD9D2C3; DIM = 0xFF80868C; FAINT = 0xFF464A50;
            CARD = 0xFF0A0A0B; CARD2 = 0xFF121214; CARD_ALT = 0xFF070708; EDGE = 0xFF1A1A1D; TRACK = 0xFF1A1A1D;
            TABBAR = 0xFF000000; INSET = 0xFF060607; VIDEO = 0xFF000000;
            GREEN = 0xFF33A06A; BLUE = 0xFF9EA3A9; RED = 0xFFE8502F;
            BODY1 = 0xFF18191C; BODY2 = 0xFF111214; BODY_EDGE = 0xFF2E3034; GLASS = 0xFF050506; WHEEL = 0xFF030304;
            SILVER = 0xFF9EA3A9; RAIL = 0xFF000000; RAIL_EDGE = 0xFF6E0C18;
        }
        return true;
    }

    static final String TAG = "H6Dash";
    /** The design canvas. Everything is laid out in these units and scaled to the screen. */
    static final float W = 1920f, H = 720f;
    /**
     * Pages draw in "page units": cards from x 40 to 1880 and y 80 to CY1. DashView fits that onto
     * the screen left of the navigation rail and under the header: screen = page * PS + (0, PTY).
     */
    static final float CX0 = 40f, CY0 = 80f, CX1 = 1880f, CY1 = 738f;
    /** Header height and the rail's left edge, in design units. */
    static final float HEAD = 76f, RAIL_X = 1808f;
    static final float PS = RAIL_X / W, PTY = 84f - CY0 * PS;
}
