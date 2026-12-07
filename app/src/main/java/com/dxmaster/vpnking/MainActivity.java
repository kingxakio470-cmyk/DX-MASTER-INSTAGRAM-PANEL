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

    // জুম: ডেস্কটপ মোডে পেজ কত % ছোট দেখাবে (বেশি ছোট চাইলে 20, বড় চাইলে 40)
    static final int DESKTOP_SCALE = 30;

    WebView w;
    String js = "";
    ValueAnimator neon;
    AudioManager am;
    int oldMode = AudioManager.MODE_NORMAL;
    boolean oldSpeaker = false;
    boolean audioSet = false;
    boolean desktop = true; // অ্যাপ খুললেই ডেস্কটপ মোড
    Button modeBtn;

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
        if (desktop) {
            s.setUserAgentString(UA_DESKTOP);
            s.setLayoutAlgorithm(WebSettings.LayoutAlgorithm.NORMAL);
            s.setUseWideViewPort(true);
            s.setLoadWithOverviewMode(true);
            s.setSupportZoom(true);
            s.setBuiltInZoomControls(true);
            s.setDisplayZoomControls(false);
            w.setInitialScale(DESKTOP_SCALE);
            if (modeBtn != null) modeBtn.setText("🖥 ON");
        } else {
            s.setUserAgentString(UA_MOBILE);
            s.setUseWideViewPort(false);
            s.setLoadWithOverviewMode(false);
            s.setBuiltInZoomControls(false);
            w.setInitialScale(0);
            if (modeBtn != null) modeBtn.setText("📱");
        }
    }

    void toggleMode() {
        desktop = !desktop;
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

    // কলের জন্য অডিও মোড চালু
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
            int max = am.getStreamMaxVolume(AudioManager.STREAM_VOICE_CALL);
            int cur = am.getStreamVolume(AudioManager.STREAM_VOICE_CALL);
            if (cur < max * 2 / 3) {
                am.setStreamVolume(AudioManager.STREAM_VOICE_CALL, max * 2 / 3, 0);
            }
        } catch (Exception e) {
            // ignore
        }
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
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        setVolumeControlStream(AudioManager.STREAM_VOICE_CALL);

        // মাইক + ক্যামেরা (+ ব্লুটুথ) পারমিশন
        List<String> perms = new ArrayList<>();
        perms.add(Manifest.permission.RECORD_AUDIO);
        perms.add(Manifest.permission.CAMERA);
        if (Build.VERSION.SDK_INT >= 31) {
            perms.add("android.permission.BLUETOOTH_CONNECT");
        }
        List<String> need = new ArrayList<>();
        for (String p : perms) {
            if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) need.add(p);
        }
        if (!need.isEmpty()) {
            requestPermissions(need.toArray(new String[0]), 1);
        }

        String logo64 = readAsset("logo.png", true);
        js = "window.__DX_LOGO='data:image/png;base64," + logo64 + "';\n" + readAsset("inject.js", false);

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

        // ---------- WebView ----------
        w = new WebView(this);
        root.addView(w, new LinearLayout.LayoutParams(-1, 0, 1f));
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
            }

            @Override
            public void onPageFinished(WebView v, String u) {
                v.evaluateJavascript(js, null);
            }
        });

        w.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onPermissionRequest(final PermissionRequest r) {
                runOnUiThread(() -> {
                    r.grant(r.getResources());
                    startCallAudio();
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
