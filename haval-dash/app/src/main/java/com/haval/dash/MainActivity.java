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
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.InputStream;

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
    // Served from a fake HTTPS host that we fully intercept, so every request
    // (incl. ES-module scripts) runs through our handler and gets a correct
    // Content-Type. Loading over file:// instead lets the WebView serve
    // subresources itself with an empty MIME, which Chrome 66 rejects.
    private static final String HOST = "haval.dash";
    private static final String URL = "https://" + HOST + "/index.html";

    private WebView web;

    private static boolean sSuffixSet = false;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);

        // Give this process its own WebView data dir so a lingering WebView
        // process from a previous launch can't hold the lock (crbug/558377).
        if (!sSuffixSet) {
            try {
                WebView.setDataDirectorySuffix("dash_" + android.os.Process.myPid());
            } catch (Throwable t) {
                Log.w(TAG, "setDataDirectorySuffix: " + t);
            }
            sSuffixSet = true;
        }

        // Keep the screen awake while the dash is up.
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        web = new WebView(this);
        web.setBackgroundColor(Color.parseColor("#0c0507"));

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(true);
        // Kiosk display: let the viewport equal the real 1920x720 screen (density
        // is 1.0) instead of a zoomed virtual viewport, so the app's fit-to-window
        // math (window.innerWidth/Height) gets the true pixel size.
        s.setLoadWithOverviewMode(false);
        s.setUseWideViewPort(false);
        s.setCacheMode(WebSettings.LOAD_NO_CACHE);
        s.setMediaPlaybackRequiresUserGesture(false);
        // App is served from the intercepted https://haval.dash host, not file://,
        // so no file-URL access is needed (and enabling it would let the WebView
        // serve subresources itself, bypassing our MIME handler).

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
            // The Android-9 WebView (Chrome 66) rejects ES-module scripts loaded
            // over file:// because file:// yields an empty MIME type. Serve our
            // bundled assets ourselves with the correct Content-Type.
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest req) {
                if (!HOST.equals(req.getUrl().getHost())) return null;
                String path = req.getUrl().getPath();  // e.g. /assets/index-xxx.js
                if (path == null || path.equals("/") || path.isEmpty()) path = "/index.html";
                String asset = "web" + path;           // -> web/assets/index-xxx.js
                try {
                    InputStream in = getAssets().open(asset);
                    WebResourceResponse r = new WebResourceResponse(mimeOf(asset), null, in);
                    java.util.Map<String,String> hdrs = new java.util.HashMap<>();
                    hdrs.put("Access-Control-Allow-Origin", "*");
                    hdrs.put("Cache-Control", "no-store");
                    r.setResponseHeaders(hdrs);
                    return r;
                } catch (Exception e) {
                    Log.e(TAG, "asset miss: " + asset + " (" + e + ")");
                    return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found",
                            new java.util.HashMap<String,String>(),
                            new java.io.ByteArrayInputStream(new byte[0]));
                }
            }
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

    private static String mimeOf(String path) {
        String p = path.toLowerCase();
        if (p.endsWith(".js") || p.endsWith(".mjs")) return "text/javascript";
        if (p.endsWith(".css"))  return "text/css";
        if (p.endsWith(".html") || p.endsWith(".htm")) return "text/html";
        if (p.endsWith(".json")) return "application/json";
        if (p.endsWith(".svg"))  return "image/svg+xml";
        if (p.endsWith(".png"))  return "image/png";
        if (p.endsWith(".jpg") || p.endsWith(".jpeg")) return "image/jpeg";
        if (p.endsWith(".webp")) return "image/webp";
        if (p.endsWith(".gif"))  return "image/gif";
        if (p.endsWith(".ico"))  return "image/x-icon";
        if (p.endsWith(".woff2")) return "font/woff2";
        if (p.endsWith(".woff"))  return "font/woff";
        if (p.endsWith(".ttf"))   return "font/ttf";
        return "application/octet-stream";
    }

    /** Minimal JS-callable surface. Step 3 extends this with car read/write. */
    public static class Dash {
        @JavascriptInterface public String ping() { return "haval-dash step2 ok"; }
        @JavascriptInterface public String ua() { return Build.FINGERPRINT; }
    }
}
