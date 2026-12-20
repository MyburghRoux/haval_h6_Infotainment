package com.haval.h6dash;

/**
 * Colours and shared constants: the "Ambient Red" look chosen on 2026-12-17, from the car itself.
 * Day is the cream headliner with the paint's red and dark trim for the rail; night is the black
 * trim with cream text and red like the ambient lighting (headlights on, or tap the clock). Warnings stay amber so they never read as the accent; real danger is a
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
    static int SILVER, RAIL, RAIL_EDGE, RAIL_TEXT, RAIL_DIM, RAIL_SEL, OK_FILL;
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
            // Day: Concept B's cream (the headliner) with the paint's red, on Concept A's layout.
            BG = 0xFFEFE6D4; BG_TOP = BG;   // flat, as on the boards
            AMB = 0xFFB00E26; AMB2 = 0xFFA30D22; AMB_FILL = 0xFFF6DDE0; AMB_ROW = 0xFFF3E3DF; AMB_LO = 0xFFE2B3B9; GLOW = 0xFFF2C9CE;
            WARN = 0xFFB26A00; WARN2 = 0xFF8A5200; WARN_ROW = 0xFFF6E7C8; HOT_ROW = 0xFFF6D9D0;
            TEXT = 0xFF141416; DIM = 0xFF665F52; FAINT = 0xFF857D6C;   // FAINT 3.8:1 on the card (docs/UX.md)
            CARD = 0xFFFBF7EE; CARD2 = 0xFFEAE2D1; CARD_ALT = 0xFFF4EEE2; EDGE = 0xFFDDD4C1; TRACK = 0xFFDDD4C1;
            TABBAR = 0xFF141416; INSET = 0xFFF1EADB; VIDEO = 0xFF000000;
            GREEN = 0xFF1D6B43; BLUE = 0xFF6E747C; RED = 0xFFC43D1C;
            BODY1 = 0xFFD3CAB7; BODY2 = 0xFFE2D9C6; BODY_EDGE = 0xFF8A8478; GLASS = 0xFFB9B09C; WHEEL = 0xFF2A2A2E;
            SILVER = 0xFF4E535A; RAIL = 0xFF141416; RAIL_EDGE = 0xFFB00E26;
            RAIL_TEXT = 0xFFFBF7EE; RAIL_DIM = 0xFFB9B2A3; RAIL_SEL = 0xFF2A1014; OK_FILL = 0xFFDDEFE3;
        } else {
            BG = 0xFF000000; BG_TOP = BG;
            AMB = 0xFFC81F33; AMB2 = 0xFFE85A66; AMB_FILL = 0xFF16080B; AMB_ROW = 0xFF12070A; AMB_LO = 0xFF6E0C18; GLOW = 0xFF280C11;
            WARN = 0xFFE0952F; WARN2 = 0xFFF0B055; WARN_ROW = 0xFF1A1309; HOT_ROW = 0xFF1E0A08;
            TEXT = 0xFFD9D2C3; DIM = 0xFF80868C; FAINT = 0xFF62666C;   // FAINT 3.4:1 on the card
            CARD = 0xFF0A0A0B; CARD2 = 0xFF121214; CARD_ALT = 0xFF070708; EDGE = 0xFF1A1A1D; TRACK = 0xFF1A1A1D;
            TABBAR = 0xFF000000; INSET = 0xFF060607; VIDEO = 0xFF000000;
            GREEN = 0xFF33A06A; BLUE = 0xFF9EA3A9; RED = 0xFFE8502F;
            BODY1 = 0xFF18191C; BODY2 = 0xFF111214; BODY_EDGE = 0xFF2E3034; GLASS = 0xFF050506; WHEEL = 0xFF030304;
            SILVER = 0xFF9EA3A9; RAIL = 0xFF000000; RAIL_EDGE = 0xFF6E0C18;
            RAIL_TEXT = 0xFFD9D2C3; RAIL_DIM = 0xFF80868C; RAIL_SEL = 0xFF12070A; OK_FILL = 0xFF0C2418;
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
    // Concept B layout (driver's choice, 2026-12-17), day and night: header on top, the navigation
    // bar along the bottom, pages across the full width between them, in screen design units.
    static final float CX0 = 32f, CY0 = 80f, CX1 = 1888f, CY1 = 612f;
    static final float HEAD = 76f, RAIL_Y = 642f, RAIL_X = W, HAVAL_X = 1732f;
    static final float PS = 1f, PTY = 0f;
}
