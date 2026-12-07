package com.dxmaster.vpnking;

import android.Manifest;
import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.audiofx.LoudnessEnhancer;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class MainActivity extends Activity {
    static final String HOME = "https://www.instagram.com/";
    static final String LOGIN = "https://www.instagram.com/accounts/login/";
    static final int RED = 0xFFFF1744;
    static final int BLUE = 0xFF2979FF;

    static final String UA_MOBILE = "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36";
    static final String UA_DESKTOP = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";

    // সাউন্ড বুস্ট (মিলিবেল). 1000 = ~10dB. বেশি দিলে সাউন্ড ফাটতে পারে
    static final int BOOST_MB = 2000;

    // জুম লক খুলে দেওয়া (Instagram জুম বন্ধ করে রাখে)
    static final String JS_VIEWPORT =
            "(function(){"
                    + "var D=/X11/.test(navigator.userAgent);"
                    + "var C=D?'width=1100, minimum-scale=0.05, maximum-scale=10, user-scalable=yes'"
                    + ":'width=device-width, initial-scale=1, minimum-scale=0.1, maximum-scale=10, user-scalable=yes';"
                    + "function f(){"
                    + "var m=document.querySelector('meta[name=viewport]');"
                    + "if(!m){m=document.createElement('meta');m.name='viewport';"
                    + "(document.head||document.documentElement).appendChild(m);}"
                    + "if(m.content!==C)m.content=C;}"
                    + "f();"
                    + "new MutationObserver(f).observe(document.documentElement,"
                    + "{childList:true,subtree:true,attributes:true,attributeFilter:['content']});"
                    + "})();\n";

    WebView w;
    String js = "";
    ValueAnimator neon;
    AudioManager am;
    LoudnessEnhancer boost;
    int oldMode = AudioManager.MODE_NORMAL;
    boolean oldSpeaker = false;
    boolean audioSet = false;
    boolean desktop = true; // অ্যাপ খুললেই ডেস্কটপ মোড
    float pageZoom = 1.0f;  // পেজ জুম (১.০ = স্বাভাবিক, ০.৫ = অর্ধেক ছোট)
    Button modeBtn;
    PermissionRequest pendingReq;

    int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    Button neonButton(String text, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(12);
        b.setTextColor(Color.WHITE);
        b.setTypeface(null, Typeface.BOLD);
        b.setAllCaps(false);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(10), 0, dp(10), 0);
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xFFB0002A, 0xFF1A44C8});
        bg.setCornerRadius(dp(12));
        bg.setStroke(dp(1), 0x88FFFFFF);
        b.setBackground(bg);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, dp(36));
        p.leftMargin = dp(5);
        b.setLayoutParams(p);
        b.setOnClickListener(l);
        return b;
    }

    // ভাসমান জুম বাটন (− / +)
    Button zoomButton(String text, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(20);
        b.setTextColor(Color.WHITE);
        b.setTypeface(null, Typeface.BOLD);
        b.setAllCaps(false);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setPadding(0, 0, 0, 0);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(0xCC1A44C8);
        bg.setStroke(dp(2), 0xFFFF1744);
        b.setBackground(bg);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(48), dp(48));
        p.topMargin = dp(8);
        b.setLayoutParams(p);
        b.setOnClickListener(l);
        return b;
    }

    // পেজ ছোট/বড় করা (CSS zoom, Instagram আটকাতে পারে না)
    void applyZoom() {
        if (w == null) return;
        String z = String.valueOf(pageZoom);
        w.evaluateJavascript("(function(){"
                + "window.__dxZ=" + z + ";"
                + "if(document.documentElement)document.documentElement.style.zoom=window.__dxZ;"
                + "if(!window.__dxZi){window.__dxZi=setInterval(function(){"
                + "if(document.documentElement)document.documentElement.style.zoom=window.__dxZ;},700);}"
                + "})();", null);
    }

    void zoom(float factor) {
        pageZoom = Math.max(0.15f, Math.min(3f, pageZoom * factor));
        applyZoom();
        Toast.makeText(this, "জুম " + Math.round(pageZoom * 100) + "%", Toast.LENGTH_SHORT).show();
    }

    String readAsset(String name, boolean base64) {
        try {
            InputStream is = getAssets().open(name);
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) > 0) o.write(buf, 0, n);
            is.close();
            if (base64) return Base64.encodeToString(o.toByteArray(), Base64.NO_WRAP);
            return o.toString("UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    // ডেস্কটপ / মোবাইল মোড
    void applyMode() {
        WebSettings s = w.getSettings();
        s.setSupportZoom(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(desktop);
        w.setInitialScale(0);
        if (desktop) {
            s.setUserAgentString(UA_DESKTOP);
            s.setLayoutAlgorithm(WebSettings.LayoutAlgorithm.NORMAL);
            if (modeBtn != null) modeBtn.setText("🖥 ON");
        } else {
            s.setUserAgentString(UA_MOBILE);
            if (modeBtn != null) modeBtn.setText("📱");
        }
    }

    void toggleMode() {
        desktop = !desktop;
        pageZoom = desktop ? 1.0f : 0.6f;
        applyMode();
        Toast.makeText(this, desktop ? "ডেস্কটপ মোড চালু" : "ডেস্কটপ মোড বন্ধ", Toast.LENGTH_SHORT).show();
        w.reload();
    }

    // হেডফোন লাগানো আছে কি না
    boolean headsetOn() {
        try {
            for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                int t = d.getType();
                if (t == AudioDeviceInfo.TYPE_WIRED_HEADSET
                        || t == AudioDeviceInfo.TYPE_WIRED_HEADPHONES
                        || t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
                        || t == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                        || t == AudioDeviceInfo.TYPE_USB_HEADSET) return true;
            }
        } catch (Exception e) {
            // ignore
        }
        return false;
    }

    // কলের জন্য অডিও মোড চালু + সর্বোচ্চ ভলিউম + বুস্ট
    void startCallAudio() {
        try {
            if (am == null) return;
            if (!audioSet) {
                oldMode = am.getMode();
                oldSpeaker = am.isSpeakerphoneOn();
                audioSet = true;
            }
            am.setMode(AudioManager.MODE_IN_COMMUNICATION);
            am.setSpeakerphoneOn(!headsetOn());
            am.setMicrophoneMute(false);

            am.setStreamVolume(AudioManager.STREAM_VOICE_CALL,
                    am.getStreamMaxVolume(AudioManager.STREAM_VOICE_CALL), 0);
            am.setStreamVolume(AudioManager.STREAM_MUSIC,
                    am.getStreamMaxVolume(AudioManager.STREAM_MUSIC), 0);
        } catch (Exception e) {
            // ignore
        }
        startBoost();
    }

    void startBoost() {
        try {
            if (boost == null) {
                boost = new LoudnessEnhancer(0);
            }
            boost.setTargetGain(BOOST_MB);
            boost.setEnabled(true);
        } catch (Exception e) {
            // কিছু ফোনে সাপোর্ট নেই, ignore
        }
    }

    void stopBoost() {
        try {
            if (boost != null) {
                boost.setEnabled(false);
                boost.release();
            }
        } catch (Exception e) {
            // ignore
        }
        boost = null;
    }

    void stopCallAudio() {
        try {
            if (am != null && audioSet) {
                am.setSpeakerphoneOn(oldSpeaker);
                am.setMode(oldMode);
                audioSet = false;
            }
        } catch (Exception e) {
            // ignore
        }
        stopBoost();
    }

    boolean hasPerm(String p) {
        return checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED;
    }

    void askPermissions() {
        List<String> need = new ArrayList<>();
        if (!hasPerm(Manifest.permission.RECORD_AUDIO)) need.add(Manifest.permission.RECORD_AUDIO);
        if (!hasPerm(Manifest.permission.CAMERA)) need.add(Manifest.permission.CAMERA);
        if (Build.VERSION.SDK_INT >= 31 && !hasPerm("android.permission.BLUETOOTH_CONNECT")) {
            need.add("android.permission.BLUETOOTH_CONNECT");
        }
        if (Build.VERSION.SDK_INT >= 33 && !hasPerm("android.permission.POST_NOTIFICATIONS")) {
            need.add("android.permission.POST_NOTIFICATIONS");
        }
        if (!need.isEmpty()) {
            requestPermissions(need.toArray(new String[0]), 1);
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (pendingReq != null) {
            final PermissionRequest r = pendingReq;
            pendingReq = null;
            r.grant(r.getResources());
            startCallAudio();
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        setVolumeControlStream(AudioManager.STREAM_VOICE_CALL);

        askPermissions();

        String logo64 = readAsset("logo.png", true);
        js = JS_VIEWPORT
                + "window.__DX_LOGO='data:image/png;base64," + logo64 + "';\n"
                + readAsset("inject.js", false);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF05050F);
        root.setFitsSystemWindows(true);

        // ---------- উপরের নিয়ন বার ----------
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(8), dp(6), dp(8), dp(6));
        bar.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xFF2A0008, 0xFF07071A, 0xFF001540}));

        final ImageView iv = new ImageView(this);
        try {
            Bitmap bmp = BitmapFactory.decodeStream(getAssets().open("logo.png"));
            iv.setImageBitmap(bmp);
        } catch (Exception e) {
            // logo missing: ignore
        }
        final GradientDrawable ring = new GradientDrawable();
        ring.setShape(GradientDrawable.OVAL);
        ring.setStroke(dp(2), RED);
        iv.setBackground(ring);
        iv.setPadding(dp(2), dp(2), dp(2), dp(2));
        iv.setLayoutParams(new LinearLayout.LayoutParams(dp(44), dp(44)));
        bar.addView(iv);

        final TextView title = new TextView(this);
        title.setText("👑 DX MASTER VPN KING 👑");
        title.setTextSize(12);
        title.setTypeface(null, Typeface.BOLD);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, -2, 1f);
        tp.leftMargin = dp(8);
        title.setLayoutParams(tp);
        bar.addView(title);

        bar.addView(neonButton("🔑", v -> w.loadUrl(LOGIN)));
        bar.addView(neonButton("🏠", v -> w.loadUrl(HOME)));
        modeBtn = neonButton("🖥 ON", v -> toggleMode());
        bar.addView(modeBtn);
        bar.addView(neonButton("🔄", v -> w.reload()));
        root.addView(bar);

        final View strip = new View(this);
        root.addView(strip, new LinearLayout.LayoutParams(-1, dp(3)));

        final ArgbEvaluator ev = new ArgbEvaluator();
        neon = ValueAnimator.ofFloat(0f, 1f);
        neon.setDuration(800);
        neon.setRepeatCount(ValueAnimator.INFINITE);
        neon.setRepeatMode(ValueAnimator.REVERSE);
        neon.addUpdateListener(a -> {
            float f = (Float) a.getAnimatedValue();
            int c = (Integer) ev.evaluate(f, RED, BLUE);
            strip.setBackgroundColor(c);
            title.setTextColor(c);
            ring.setStroke(dp(2), c);
            iv.invalidate();
        });
        neon.start();

        // ---------- WebView + ভাসমান জুম বাটন ----------
        w = new WebView(this);
        FrameLayout frame = new FrameLayout(this);
        frame.addView(w, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout zoomBox = new LinearLayout(this);
        zoomBox.setOrientation(LinearLayout.VERTICAL);
        zoomBox.addView(zoomButton("+", v -> zoom(1.2f)));
        zoomBox.addView(zoomButton("−", v -> zoom(0.8f)));
        FrameLayout.LayoutParams zp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        zp.rightMargin = dp(10);
        zp.bottomMargin = dp(90);
        frame.addView(zoomBox, zp);

        root.addView(frame, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(root);

        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        s.setSupportMultipleWindows(false);
        s.setAllowFileAccess(false);
        applyMode();
        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(w, true);

        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(w, js, Collections.singleton("*"));
        }

        w.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageStarted(WebView v, String u, Bitmap f) {
                v.evaluateJavascript(js, null);
                applyZoom();
            }

            @Override
            public void onPageFinished(WebView v, String u) {
                v.evaluateJavascript(js, null);
                applyZoom();
            }
        });

        w.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onPermissionRequest(final PermissionRequest r) {
                runOnUiThread(() -> {
                    boolean ok = hasPerm(Manifest.permission.RECORD_AUDIO)
                            && hasPerm(Manifest.permission.CAMERA);
                    if (ok) {
                        r.grant(r.getResources());
                        startCallAudio();
                    } else {
                        pendingReq = r;
                        askPermissions();
                    }
                });
            }

            @Override
            public void onPermissionRequestCanceled(PermissionRequest r) {
                runOnUiThread(() -> stopCallAudio());
            }
        });

        w.loadUrl(LOGIN);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (w != null) w.onResume();
    }

    @Override
    public void onBackPressed() {
        if (w != null && w.canGoBack()) w.goBack();
        else super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        if (neon != null) neon.cancel();
        stopCallAudio();
        if (w != null) w.destroy();
        super.onDestroy();
    }
}
