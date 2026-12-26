package com.haval.h6dash;

import android.graphics.Canvas;
import android.view.View;

/** One tab. Canvas pages draw in design units; view pages return an overlay view. */
abstract class Page {
    final String name;
    Page(String name) { this.name = name; }
    void draw(Canvas c, Draw d, Car car) {}
    /** Tap in design units. Return true if handled. */
    boolean tap(float x, float y) { return false; }
    /** A finger sliding (page units): true from dragStart takes the gesture (no tap at the end). */
    boolean dragStart(float x, float y) { return false; }
    void dragMove(float x, float y) {}
    void dragEnd(float x, float y) {}
    /** Build (or return) the overlay view for view-based pages; ui carries the screen scale. */
    View view(Ui ui) { return null; }
    /** True for pages built from views (camera, lists); false for canvas pages. */
    boolean hasView() { return false; }
    /** A button in the header, top right, for this tab (null: none), whether it is lit, and its tap. */
    /** True while the page shows something that moves on its own (DashView keeps redrawing). */
    boolean animating() { return false; }
    /** The part of the page the map shows through (page units), or null. */
    android.graphics.RectF mapHole() { return null; }
    /** The page shows the road alerts itself, so the header leaves out all but the urgent ones. */
    boolean showsAlerts() { return false; }
    String headerButton() { return null; }
    boolean headerLit() { return false; }
    void headerTap() {}
    void onShow() {}
    void onHide() {}
    void onData() {}
}
