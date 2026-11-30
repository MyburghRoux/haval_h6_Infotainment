package com.haval.probe;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Minimal, dependency-free UI (no AndroidX/AppCompat) for maximum build
 * reliability on an unknown toolchain. Shows the probe report on-screen;
 * identical output goes to logcat (tag HavalProbe).
 */
public class MainActivity extends Activity {

    private TextView log;
    private final StringBuilder buf = new StringBuilder();

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#0c0507"));
        int pad = (int) (12 * getResources().getDisplayMetrics().density);
        root.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText("HAVAL H6 · vehicle probe (Step 1, read-only)");
        title.setTextColor(Color.parseColor("#e23c5b"));
        title.setTextSize(18);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        Button rerun = new Button(this);
        rerun.setText("Re-run probe");
        rerun.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { runProbe(); }
        });
        root.addView(rerun);

        ScrollView sv = new ScrollView(this);
        log = new TextView(this);
        log.setTextColor(Color.parseColor("#f6edee"));
        log.setTextSize(12);
        log.setTypeface(Typeface.MONOSPACE);
        log.setTextIsSelectable(true);
        sv.addView(log);
        root.addView(sv, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        runProbe();
    }

    private void runProbe() {
        buf.setLength(0);
        log.setText("running…\n");
        new Thread(new Runnable() {
            public void run() {
                CarProbe probe = new CarProbe(getApplicationContext(), new CarProbe.Sink() {
                    public void line(final String s) {
                        buf.append(s).append('\n');
                        runOnUiThread(new Runnable() {
                            public void run() { log.setText(buf.toString()); }
                        });
                    }
                });
                try { probe.run(); } catch (Throwable t) {
                    final String err = "FATAL: " + t;
                    runOnUiThread(new Runnable() { public void run() { log.append("\n" + err); } });
                }
            }
        }).start();
    }
}
