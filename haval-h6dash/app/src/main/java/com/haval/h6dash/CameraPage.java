package com.haval.h6dash;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;
import android.util.Size;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * "Camera": lists the cameras Android exposes on this unit and previews one on
 * request. Safety: the preview only runs while this tab is open and closes the
 * moment reverse is selected, so the car's own reversing camera always wins.
 */
final class CameraPage extends Page {
    private final Context ctx;
    private final Car car;
    private final Launcher launcher;
    private View root;
    private Ui ui;
    private LinearLayout list;
    private TextView status, hint;
    private TextureView tex;
    private volatile CameraDevice device;
    private volatile CameraCaptureSession session;
    private HandlerThread thread;
    private Handler bg;
    private volatile String openId;      // read on the camera thread
    private volatile CameraDevice waitingDevice;   // opened before the preview surface existed
    private volatile Size waitingSize;
    private final List<TextView> camButtons = new ArrayList<TextView>();
    private final List<String> camIds = new ArrayList<String>();
    private volatile boolean shown;

    CameraPage(Context ctx, Car car, Launcher launcher) {
        super("Camera"); this.ctx = ctx; this.car = car; this.launcher = launcher;
    }

    @Override boolean hasView() { return true; }

    @Override View view(Ui u) {
        if (root != null && ui != null && ui.same(u)) return root;
        ui = u;
        LinearLayout r = u.row();
        r.setGravity(Gravity.TOP);

        LinearLayout left = u.card("CAMERAS");
        left.setLayoutParams(new LinearLayout.LayoutParams(u.px(420), Ui.MATCH));
        list = u.col();
        list.setPadding(0, u.px(18), 0, 0);
        left.addView(list, new LinearLayout.LayoutParams(Ui.MATCH, 0, 1f));
        status = u.text("", 15, Pal.DIM, Draw.MED);
        status.setLineSpacing(0, 1.15f);
        left.addView(status, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        left.addView(u.gap(1, 14));
        TextView dvr = u.button("Open dashcam", false);
        dvr.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { launcher.openDashcam(); } });
        left.addView(dvr, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));

        FrameLayout frame = new FrameLayout(ctx);
        frame.setBackground(u.box(Pal.VIDEO, Pal.EDGE, 24, 1));
        frame.setPadding(u.px(6), u.px(6), u.px(6), u.px(6));
        tex = new TextureView(ctx);
        tex.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h) {
                final CameraDevice d = waitingDevice;
                final Size sz = waitingSize;
                waitingDevice = null;
                if (d != null && d == device && bg != null) bg.post(new Runnable() { public void run() { startPreview(d, sz); } });
            }
            public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h) {}
            public boolean onSurfaceTextureDestroyed(SurfaceTexture st) { return true; }
            public void onSurfaceTextureUpdated(SurfaceTexture st) {}
        });
        frame.addView(tex, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        hint = u.text("Pick a camera on the right to preview it.\nThe preview closes when you leave this tab or select reverse.", 19, Pal.DIM, Draw.MED);
        hint.setGravity(Gravity.CENTER);
        hint.setLineSpacing(0, 1.3f);
        frame.addView(hint, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        // Right-hand drive: preview on the left, camera list on the driver's side (right).
        r.addView(frame, new LinearLayout.LayoutParams(0, Ui.MATCH, 1f));
        r.addView(u.gap(16, 1));
        r.addView(left);
        root = r;
        return r;
    }

    @Override void onShow() {
        shown = true;
        listCameras();
    }

    @Override void onHide() {
        shown = false;
        close("Preview closed.");
    }

    @Override void onData() {
        if (device != null && car.gearSel == 2) close("Preview closed for the reversing camera.");
    }

    private void listCameras() {
        if (list == null) return;
        list.removeAllViews(); camButtons.clear(); camIds.clear();
        String[] ids = null;
        CameraManager cm = null;
        try {
            cm = (CameraManager) ctx.getSystemService(Context.CAMERA_SERVICE);
            ids = cm == null ? null : cm.getCameraIdList();
        } catch (Throwable t) {
            Log.w(Pal.TAG, "camera list: " + t);
        }
        if (ids == null || ids.length == 0) {
            status.setText("This unit doesn't share any cameras with apps. The 360 and reversing views run in the car's own system.");
            hint.setText("No cameras available to apps on this unit.");
            hint.setVisibility(View.VISIBLE);
            tex.setVisibility(View.INVISIBLE); // nothing to preview, keep the frame dark
            return;
        }
        if (tex.getVisibility() != View.VISIBLE) {
            tex.setVisibility(View.VISIBLE);
        }
        Arrays.sort(ids);
        for (final String id : ids) {
            String desc = "Camera " + id;
            try {
                CameraCharacteristics ch = cm.getCameraCharacteristics(id);
                Integer facing = ch.get(CameraCharacteristics.LENS_FACING);
                Size sz = best(ch);
                String f = facing == null ? "" : facing == CameraCharacteristics.LENS_FACING_EXTERNAL ? "external"
                        : facing == CameraCharacteristics.LENS_FACING_FRONT ? "front" : "back";
                desc += (f.isEmpty() ? "" : " · " + f) + (sz != null ? " · " + sz.getWidth() + "×" + sz.getHeight() : "");
            } catch (Throwable ignore) { }
            TextView b = ui.button(desc, false);
            b.setGravity(Gravity.CENTER_VERTICAL);
            b.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                if (id.equals(openId)) close("Preview closed."); else open(id);
            }});
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP);
            lp.bottomMargin = ui.px(10);
            list.addView(b, lp);
            camButtons.add(b); camIds.add(id);
        }
        status.setText(ids.length + (ids.length == 1 ? " camera" : " cameras") + " found. Tap one to preview, tap again to stop.");
    }

    private static Size best(CameraCharacteristics ch) {
        StreamConfigurationMap m = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        if (m == null) return null;
        Size[] sizes = m.getOutputSizes(SurfaceTexture.class);
        if (sizes == null || sizes.length == 0) return null;
        Size best = sizes[0];
        long target = 1280L * 720L, bd = Long.MAX_VALUE;
        for (Size s : sizes) {
            long d = Math.abs((long) s.getWidth() * s.getHeight() - target);
            if (d < bd) { bd = d; best = s; }
        }
        return best;
    }

    private void mark() {
        for (int i = 0; i < camButtons.size(); i++) {
            boolean on = camIds.get(i).equals(openId);
            TextView b = camButtons.get(i);
            b.setBackground(on ? ui.box(Pal.AMB_FILL, Pal.AMB, 16, 1.5f) : ui.box(Pal.CARD2, Pal.EDGE, 16, 1));
            b.setTextColor(on ? Pal.AMB2 : Pal.TEXT);
        }
    }

    private void open(final String id) {
        close(null);
        if (car.gearSel == 2) { status.setText("Reverse is selected, so the car's own camera has the screen."); return; }
        if (!shown) return;
        if (thread == null) { thread = new HandlerThread("h6dash-cam"); thread.start(); bg = new Handler(thread.getLooper()); }
        openId = id;
        mark();
        status.setText("Opening camera " + id + "…");
        hint.setVisibility(View.GONE);
        try {
            final CameraManager cm = (CameraManager) ctx.getSystemService(Context.CAMERA_SERVICE);
            final Size sz = best(cm.getCameraCharacteristics(id));
            cm.openCamera(id, new CameraDevice.StateCallback() {
                public void onOpened(CameraDevice d) {
                    if (!shown || !id.equals(openId)) { d.close(); return; }
                    // Reverse picked while the camera was still opening: hand it straight back to the car.
                    if (car.gearSel == 2) {
                        d.close();
                        if (root != null) root.post(new Runnable() { public void run() { close("Preview closed for the reversing camera."); } });
                        return;
                    }
                    device = d;
                    startPreview(d, sz);
                }
                public void onDisconnected(CameraDevice d) { d.close(); post("Camera " + id + " was taken by the system."); }
                public void onError(CameraDevice d, int e) { d.close(); post("Camera " + id + " couldn't open (error " + e + ")."); }
            }, bg);
        } catch (Throwable t) {
            openId = null; mark();
            status.setText("Camera " + id + " couldn't open: " + CarBridge.why(t));
            hint.setVisibility(View.VISIBLE);
        }
    }

    private void startPreview(final CameraDevice d, Size sz) {
        try {
            SurfaceTexture st = tex.getSurfaceTexture();
            if (st == null) {
                waitingDevice = d; waitingSize = sz;
                st = tex.getSurfaceTexture();               // it may have arrived just now
                if (st == null) { post("Waiting for the preview area…"); return; }
                waitingDevice = null;
            }
            if (sz != null) st.setDefaultBufferSize(sz.getWidth(), sz.getHeight());
            final Surface surface = new Surface(st);
            final CaptureRequest.Builder rb = d.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            rb.addTarget(surface);
            d.createCaptureSession(java.util.Collections.singletonList(surface), new CameraCaptureSession.StateCallback() {
                public void onConfigured(CameraCaptureSession s) {
                    if (device == null || car.gearSel == 2) { s.close(); return; }
                    session = s;
                    try { s.setRepeatingRequest(rb.build(), null, bg); post("Previewing camera " + d.getId() + "."); }
                    catch (Throwable t) { post("Preview failed: " + CarBridge.why(t)); }
                }
                public void onConfigureFailed(CameraCaptureSession s) { post("Preview couldn't start on this camera."); }
            }, bg);
        } catch (Throwable t) {
            post("Preview failed: " + CarBridge.why(t));
        }
    }

    private void post(final String msg) {
        if (root == null) return;
        root.post(new Runnable() { public void run() { if (status != null) status.setText(msg); } });
    }

    private void close(String msg) {
        try { if (session != null) session.close(); } catch (Throwable ignore) {}
        try { if (device != null) device.close(); } catch (Throwable ignore) {}
        session = null; device = null; waitingDevice = null;
        boolean had = openId != null;
        openId = null;
        if (list != null) mark();
        if (hint != null) hint.setVisibility(View.VISIBLE);
        if (msg != null && had && status != null) status.setText(msg);
    }
}
