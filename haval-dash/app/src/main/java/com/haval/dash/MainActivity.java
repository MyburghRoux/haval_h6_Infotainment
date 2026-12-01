package com.haval.dash;

import android.app.Activity;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.view.WindowManager;
import android.webkit.ConsoleMessage;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

/**
 * Step 2 — "UI on glass". A fullscreen WebView that loads the burgundy POC
 * dashboard bundled in assets (file:///android_asset/web/index.html).
 *
 * No AndroidX, no car access: this step only proves the real UI renders on the
 * head unit. The JS->car bridge (read/write CarProperties) lands in Step 3;
 * the `Dash` interface below is a stub that proves the JS channel works.
 */
public class MainActivity extends Activity {

    private static final String TAG = "HavalDash";
    private static final String URL = "file:///android_asset/web/index.html";

    private WebView web;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);

        // Keep the screen awake while the dash is up.
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        web = new WebView(this);
        web.setBackgroundColor(Color.parseColor("#0c0507"));

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setCacheMode(WebSettings.LOAD_NO_CACHE);
        s.setMediaPlaybackRequiresUserGesture(false);
        // The bundle is a single local JS/CSS pair; allow file-origin XHR too.
        s.setAllowFileAccessFromFileURLs(true);
        s.setAllowUniversalAccessFromFileURLs(true);

        // Inspectable via chrome://inspect on this userdebug build.
        WebView.setWebContentsDebuggingEnabled(true);

        // Pipe JS console + load errors to logcat (adb logcat -s HavalDash).
        web.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onConsoleMessage(ConsoleMessage m) {
                Log.i(TAG, "console: " + m.message()
                        + " @" + m.sourceId() + ":" + m.lineNumber());
                return true;
            }
        });
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                return false; // keep all navigation in-app
            }
            @Override public void onReceivedError(WebView v, WebResourceRequest req, WebResourceError err) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    Log.e(TAG, "load error " + err.getErrorCode() + " " + err.getDescription()
                            + " url=" + req.getUrl());
                }
            }
            @Override public void onPageFinished(WebView v, String url) {
                Log.i(TAG, "page loaded: " + url);
            }
        });

        // JS bridge stub — proves the channel. window.Dash.ping() / .ua().
        web.addJavascriptInterface(new Dash(), "Dash");

        setContentView(web);
        Log.i(TAG, "loading " + URL + "  (UA=" + s.getUserAgentString() + ")");
        web.loadUrl(URL);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) goImmersive();
    }

    private void goImmersive() {
        web.setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    /** Minimal JS-callable surface. Step 3 extends this with car read/write. */
    public static class Dash {
        @JavascriptInterface public String ping() { return "haval-dash step2 ok"; }
        @JavascriptInterface public String ua() { return Build.FINGERPRINT; }
    }
}
