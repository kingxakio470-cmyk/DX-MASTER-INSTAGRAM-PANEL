package com.dxmaster.vpnking;

import android.Manifest;
import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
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

import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.Collections;

public class MainActivity extends Activity {
    static final String HOME = "https://www.instagram.com/";
    static final String LOGIN = "https://www.instagram.com/accounts/login/";
    static final int RED = 0xFFFF1744;
    static final int BLUE = 0xFF2979FF;

    WebView w;
    String js = "";
    ValueAnimator neon;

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

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1);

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
        GradientDrawable ring = new GradientDrawable();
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

        bar.addView(neonButton("🔑 Login", v -> w.loadUrl(LOGIN)));
        bar.addView(neonButton("🏠", v -> w.loadUrl(HOME)));
        bar.addView(neonButton("🔄", v -> w.reload()));
        root.addView(bar);

        // লাল-নীল জ্বলজ্বলে লাইন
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
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setUserAgentString("Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36");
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
                runOnUiThread(() -> r.grant(r.getResources()));
            }
        });
        w.loadUrl(LOGIN);
    }

    @Override
    public void onBackPressed() {
        if (w != null && w.canGoBack()) w.goBack();
        else super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        if (neon != null) neon.cancel();
        super.onDestroy();
    }
}
