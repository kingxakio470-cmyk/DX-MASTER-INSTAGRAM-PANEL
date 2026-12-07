package com.dxmaster.vpnking;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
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
    private static final String HOME = "https://www.instagram.com/";
    private static final String LOGIN = "https://www.instagram.com/accounts/login/";
    private static final int RED = 0xFFFF1744;
    private static final int BLUE = 0xFF2979FF;
    private static final int REQUEST_MEDIA = 41;

    private static final String UA_MOBILE =
            "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36";

    private static final String UA_DESKTOP =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";

    private WebView webView;
    private Button modeButton;
    private String injectedJs = "";
    private boolean desktopMode = false;
    private float pageZoom = 1.0f;
    private PermissionRequest pendingWebPermission;

    private AudioManager audioManager;
    private int previousAudioMode = AudioManager.MODE_NORMAL;
    private boolean previousSpeakerState = false;
    private boolean audioRoutingActive = false;

    private AudioFocusRequest focusRequest;
    private final Handler keeper = new Handler(Looper.getMainLooper());

    private final AudioManager.OnAudioFocusChangeListener focusListener =
            change -> {
                // ফোকাস হারালেও কিছু করব না, সাউন্ড চালু থাকবে
            };

    // প্রতি ২ সেকেন্ডে অডিও মোড ঠিক আছে কিনা দেখে
    private final Runnable keepAlive = new Runnable() {
        @Override
        public void run() {
            if (audioRoutingActive && audioManager != null) {
                try {
                    if (audioManager.getMode() != AudioManager.MODE_IN_COMMUNICATION) {
                        audioManager.setMode(AudioManager.MODE_IN_COMMUNICATION);
                    }
                    routeToBestDevice();
                } catch (Exception ignored) {
                }
                keeper.postDelayed(this, 2000);
            }
        }
    };

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private Button makeButton(String label, View.OnClickListener listener) {
        Button button = new Button(this);
        button.setText(label);
        button.setTextSize(12);
        button.setTextColor(Color.WHITE);
        button.setTypeface(null, Typeface.BOLD);
        button.setAllCaps(false);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(dp(9), 0, dp(9), 0);

        GradientDrawable background = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xFFB0002A, 0xFF1A44C8});

        background.setCornerRadius(dp(12));
        background.setStroke(dp(1), 0x88FFFFFF);
        button.setBackground(background);

        LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(-2, dp(38));

        params.leftMargin = dp(4);
        button.setLayoutParams(params);
        button.setOnClickListener(listener);

        return button;
    }

    private Button makeZoomButton(String label, View.OnClickListener listener) {
        Button button = new Button(this);
        button.setText(label);
        button.setTextSize(20);
        button.setTextColor(Color.WHITE);
        button.setTypeface(null, Typeface.BOLD);
        button.setAllCaps(false);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(0, 0, 0, 0);

        GradientDrawable background = new GradientDrawable();
        background.setShape(GradientDrawable.OVAL);
        background.setColor(0xCC1A44C8);
        background.setStroke(dp(2), RED);
        button.setBackground(background);

        LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(dp(46), dp(46));

        params.topMargin = dp(7);
        button.setLayoutParams(params);
        button.setOnClickListener(listener);

        return button;
    }

    private String readAsset(String name, boolean asBase64) {
        try (InputStream input = getAssets().open(name);
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {

            byte[] buffer = new byte[8192];
            int count;

            while ((count = input.read(buffer)) != -1) {
                output.write(buffer, 0, count);
            }

            return asBase64
                    ? Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP)
                    : output.toString("UTF-8");

        } catch (Exception error) {
            return "";
        }
    }

    private void applyPageZoom() {
        if (webView == null) return;

        String zoom = String.valueOf(pageZoom);

        webView.evaluateJavascript(
                "(function(){if(document.documentElement)document.documentElement.style.zoom='" + zoom + "';})();",
                null);
    }

    private void changeZoom(float factor) {
        pageZoom = Math.max(0.5f, Math.min(2.0f, pageZoom * factor));

        applyPageZoom();

        Toast.makeText(
                this,
                "জুম " + Math.round(pageZoom * 100) + "%",
                Toast.LENGTH_SHORT
        ).show();
    }

    private void applyBrowserMode() {
        if (webView == null) return;

        WebSettings settings = webView.getSettings();

        settings.setSupportZoom(true);
        settings.setBuiltInZoomControls(true);
        settings.setDisplayZoomControls(false);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(desktopMode);

        settings.setUserAgentString(
                desktopMode ? UA_DESKTOP : UA_MOBILE
        );

        if (modeButton != null) {
            modeButton.setText(desktopMode ? "🖥" : "📱");
        }
    }

    private void toggleBrowserMode() {
        desktopMode = !desktopMode;
        pageZoom = desktopMode ? 0.85f : 1.0f;

        applyBrowserMode();
        webView.reload();

        Toast.makeText(
                this,
                desktopMode ? "ডেস্কটপ মোড চালু" : "মোবাইল মোড চালু",
                Toast.LENGTH_SHORT
        ).show();
    }

    // ================= পারমিশন =================

    private boolean hasPermission(String permission) {
        return Build.VERSION.SDK_INT < 23 ||
                checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestAndroidPermissionsFor(PermissionRequest request) {
        List<String> needed = new ArrayList<>();

        for (String resource : request.getResources()) {

            if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(resource)
                    && !hasPermission(Manifest.permission.RECORD_AUDIO)) {
                needed.add(Manifest.permission.RECORD_AUDIO);
            }

            if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(resource)
                    && !hasPermission(Manifest.permission.CAMERA)) {
                needed.add(Manifest.permission.CAMERA);
            }
        }

        if (needed.isEmpty()) {
            grantAllowedWebResources(request);
        } else {
            pendingWebPermission = request;

            requestPermissions(
                    needed.toArray(new String[0]),
                    REQUEST_MEDIA
            );
        }
    }

    private void grantAllowedWebResources(PermissionRequest request) {
        if (request == null) return;

        List<String> allowed = new ArrayList<>();

        for (String resource : request.getResources()) {

            if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(resource)
                    && hasPermission(Manifest.permission.RECORD_AUDIO)) {
                allowed.add(resource);
            }

            if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(resource)
                    && hasPermission(Manifest.permission.CAMERA)) {
                allowed.add(resource);
            }
        }

        if (!allowed.isEmpty()) {
            request.grant(allowed.toArray(new String[0]));
            startCallAudioRouting();
        } else {
            request.deny();
        }
    }

    @Override
    public void onRequestPermissionsResult(
            int requestCode,
            String[] permissions,
            int[] grantResults) {

        super.onRequestPermissionsResult(
                requestCode,
                permissions,
                grantResults
        );

        if (requestCode == REQUEST_MEDIA && pendingWebPermission != null) {
            PermissionRequest request = pendingWebPermission;
            pendingWebPermission = null;

            grantAllowedWebResources(request);
        }
    }

    // ================= কলের অডিও =================

    private boolean isHeadsetType(int type) {
        return type == AudioDeviceInfo.TYPE_WIRED_HEADSET
                || type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES
                || type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
                || type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                || (Build.VERSION.SDK_INT >= 26
                && type == AudioDeviceInfo.TYPE_USB_HEADSET)
                || (Build.VERSION.SDK_INT >= 31
                && type == AudioDeviceInfo.TYPE_BLE_HEADSET);
    }

    private boolean hasHeadsetConnected() {
        if (audioManager == null) return false;

        try {
            for (AudioDeviceInfo device :
                    audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                if (isHeadsetType(device.getType())) {
                    return true;
                }
            }
        } catch (Exception ignored) {
        }

        return false;
    }

    // হেডফোন থাকলে হেডফোন, না থাকলে স্পিকার
    private void routeToBestDevice() {
        if (audioManager == null) return;

        try {
            if (Build.VERSION.SDK_INT >= 31) {
                AudioDeviceInfo headset = null;
                AudioDeviceInfo speaker = null;

                for (AudioDeviceInfo device :
                        audioManager.getAvailableCommunicationDevices()) {

                    int type = device.getType();

                    if (isHeadsetType(type) && headset == null) {
                        headset = device;
                    }

                    if (type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) {
                        speaker = device;
                    }
                }

                AudioDeviceInfo target = headset != null ? headset : speaker;

                if (target != null) {
                    audioManager.setCommunicationDevice(target);
                }
            } else {
                boolean speakerWanted = !hasHeadsetConnected();

                if (audioManager.isSpeakerphoneOn() != speakerWanted) {
                    audioManager.setSpeakerphoneOn(speakerWanted);
                }
            }
        } catch (Exception ignored) {
        }
    }

    private void requestCallAudioFocus() {
        if (audioManager == null) return;

        try {
            if (Build.VERSION.SDK_INT >= 26) {
                if (focusRequest == null) {
                    focusRequest = new AudioFocusRequest.Builder(
                            AudioManager.AUDIOFOCUS_GAIN)
                            .setAudioAttributes(
                                    new AudioAttributes.Builder()
                                            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                            .build())
                            .setOnAudioFocusChangeListener(focusListener)
                            .build();
                }

                audioManager.requestAudioFocus(focusRequest);
            } else {
                audioManager.requestAudioFocus(
                        focusListener,
                        AudioManager.STREAM_VOICE_CALL,
                        AudioManager.AUDIOFOCUS_GAIN);
            }
        } catch (Exception ignored) {
        }
    }

    private void abandonCallAudioFocus() {
        if (audioManager == null) return;

        try {
            if (Build.VERSION.SDK_INT >= 26) {
                if (focusRequest != null) {
                    audioManager.abandonAudioFocusRequest(focusRequest);
                }
            } else {
                audioManager.abandonAudioFocus(focusListener);
            }
        } catch (Exception ignored) {
        }
    }

    private void startCallAudioRouting() {
        if (audioManager == null) return;

        try {
            if (!audioRoutingActive) {
                previousAudioMode = audioManager.getMode();
                previousSpeakerState = audioManager.isSpeakerphoneOn();
                audioRoutingActive = true;

                keeper.removeCallbacks(keepAlive);
                keeper.postDelayed(keepAlive, 2000);
            }

            requestCallAudioFocus();

            audioManager.setMode(AudioManager.MODE_IN_COMMUNICATION);
            routeToBestDevice();

            // কলের সময় ভলিউম বাটন কলের ভলিউম বদলাবে
            setVolumeControlStream(AudioManager.STREAM_VOICE_CALL);

        } catch (Exception ignored) {
        }
    }

    private void stopCallAudioRouting() {
        if (audioManager == null || !audioRoutingActive) return;

        audioRoutingActive = false;
        keeper.removeCallbacks(keepAlive);

        try {
            if (Build.VERSION.SDK_INT >= 31) {
                audioManager.clearCommunicationDevice();
            } else {
                audioManager.setSpeakerphoneOn(previousSpeakerState);
            }

            audioManager.setMode(previousAudioMode);
        } catch (Exception ignored) {
        }

        abandonCallAudioFocus();
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
    }

    // ================= অ্যাপ শুরু =================

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        getWindow().addFlags(
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        );

        audioManager = (AudioManager)
                getSystemService(Context.AUDIO_SERVICE);

        setVolumeControlStream(AudioManager.STREAM_MUSIC);

        String logo64 = readAsset("logo.png", true);

        // আগে অডিও হুক (dx_audio.js), তারপর বাকি প্যানেল (inject.js)
        injectedJs =
                "window.__DX_LOGO='data:image/png;base64," + logo64 + "';\n"
                        + readAsset("dx_audio.js", false) + "\n;\n"
                        + readAsset("inject.js", false);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF05050F);
        root.setFitsSystemWindows(true);

        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(8), dp(6), dp(8), dp(6));

        topBar.setBackground(
                new GradientDrawable(
                        GradientDrawable.Orientation.LEFT_RIGHT,
                        new int[]{0xFF2A0008, 0xFF07071A, 0xFF001540}
                )
        );

        ImageView logo = new ImageView(this);

        try (InputStream input = getAssets().open("logo.png")) {
            Bitmap bitmap = BitmapFactory.decodeStream(input);
            logo.setImageBitmap(bitmap);
        } catch (Exception ignored) {
        }

        GradientDrawable logoRing = new GradientDrawable();
        logoRing.setShape(GradientDrawable.OVAL);
        logoRing.setColor(Color.TRANSPARENT);
        logoRing.setStroke(dp(2), RED);

        logo.setBackground(logoRing);
        logo.setPadding(dp(2), dp(2), dp(2), dp(2));

        topBar.addView(
                logo,
                new LinearLayout.LayoutParams(dp(44), dp(44))
        );

        TextView title = new TextView(this);
        title.setText("👑 DX MASTER VPN KING 👑");
        title.setTextSize(12);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(Color.WHITE);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);

        LinearLayout.LayoutParams titleParams =
                new LinearLayout.LayoutParams(0, -2, 1f);

        titleParams.leftMargin = dp(8);
        topBar.addView(title, titleParams);

        topBar.addView(makeButton("🔑", v -> webView.loadUrl(LOGIN)));
        topBar.addView(makeButton("🏠", v -> webView.loadUrl(HOME)));

        modeButton = makeButton("📱", v -> toggleBrowserMode());
        topBar.addView(modeButton);

        topBar.addView(makeButton("🔄", v -> webView.reload()));

        root.addView(topBar);

        View accent = new View(this);
        accent.setBackgroundColor(RED);

        root.addView(
                accent,
                new LinearLayout.LayoutParams(-1, dp(3))
        );

        webView = new WebView(this);

        FrameLayout webFrame = new FrameLayout(this);
        webFrame.addView(
                webView,
                new FrameLayout.LayoutParams(-1, -1)
        );

        LinearLayout zoomControls = new LinearLayout(this);
        zoomControls.setOrientation(LinearLayout.VERTICAL);

        zoomControls.addView(
                makeZoomButton("+", v -> changeZoom(1.15f))
        );

        zoomControls.addView(
                makeZoomButton("−", v -> changeZoom(0.87f))
        );

        FrameLayout.LayoutParams zoomParams =
                new FrameLayout.LayoutParams(
                        -2,
                        -2,
                        Gravity.BOTTOM | Gravity.END
                );

        zoomParams.rightMargin = dp(10);
        zoomParams.bottomMargin = dp(85);

        webFrame.addView(zoomControls, zoomParams);

        root.addView(
                webFrame,
                new LinearLayout.LayoutParams(-1, 0, 1f)
        );

        setContentView(root);

        WebSettings settings = webView.getSettings();

        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(true);
        settings.setSupportMultipleWindows(false);
        settings.setAllowFileAccess(false);
        settings.setLoadsImagesAutomatically(true);

        applyBrowserMode();

        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(webView, true);

        if (WebViewFeature.isFeatureSupported(
                WebViewFeature.DOCUMENT_START_SCRIPT)) {

            WebViewCompat.addDocumentStartJavaScript(
                    webView,
                    injectedJs,
                    Collections.singleton("https://www.instagram.com")
            );
        }

        webView.setWebViewClient(new WebViewClient() {

            @Override
            public void onPageStarted(
                    WebView view,
                    String url,
                    Bitmap favicon) {

                super.onPageStarted(view, url, favicon);

                if (url != null
                        && url.startsWith("https://www.instagram.com/")) {
                    view.evaluateJavascript(injectedJs, null);
                }
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);

                if (url != null
                        && url.startsWith("https://www.instagram.com/")) {
                    view.evaluateJavascript(injectedJs, null);
                    applyPageZoom();
                }
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {

            @Override
            public void onPermissionRequest(PermissionRequest request) {
                runOnUiThread(() -> {

                    String origin = request.getOrigin() == null
                            ? ""
                            : request.getOrigin().toString();

                    if (!origin.startsWith(
                            "https://www.instagram.com")) {
                        request.deny();
                        return;
                    }

                    requestAndroidPermissionsFor(request);
                });
            }

            @Override
            public void onPermissionRequestCanceled(
                    PermissionRequest request) {

                runOnUiThread(() -> {
                    if (pendingWebPermission == request) {
                        pendingWebPermission = null;
                    }
                });
            }
        });

        webView.loadUrl(LOGIN);
    }

    @Override
    protected void onResume() {
        super.onResume();

        if (webView != null) {
            webView.onResume();
        }

        if (audioRoutingActive) {
            startCallAudioRouting();
        }
    }

    @Override
    protected void onPause() {
        // কল চলার সময় WebView থামালে সাউন্ড বন্ধ হয়ে যায়, তাই থামানো হচ্ছে না
        if (webView != null && !audioRoutingActive) {
            webView.onPause();
        }

        super.onPause();
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        stopCallAudioRouting();
        keeper.removeCallbacksAndMessages(null);

        if (webView != null) {
            webView.stopLoading();
            webView.loadUrl("about:blank");
            webView.destroy();
            webView = null;
        }

        super.onDestroy();
    }
}
