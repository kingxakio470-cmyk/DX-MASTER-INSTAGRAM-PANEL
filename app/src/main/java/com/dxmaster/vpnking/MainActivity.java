package com.dxmaster.vpnking;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioAttributes;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.MimeTypeMap;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.webkit.ScriptHandler;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * DX MASTER VPN KING
 * Instagram WebView + Extension (ZIP) সিস্টেম।
 *
 *  - একসাথে একাধিক ZIP রাখা যায়
 *  - ZIP নিজে থেকে কখনো মুছে যায় না (শুধু আপনি 🗑 দিলে)
 *  - কলের সময় Foreground Service মাইক চালু রাখে
 *  - assets/dx_core.js প্রতিটি ZIP-এর আগে চলে
 */
public class MainActivity extends Activity {

    private static final String TAG = "DX";

    private static final String HOME = "https://www.instagram.com/";
    private static final String LOGIN = "https://www.instagram.com/accounts/login/";
    private static final String ASSET_PREFIX = "/__dx__/";

    private static final int RED = 0xFFFF1744;

    private static final int REQ_MEDIA = 41;
    private static final int REQ_ZIP = 42;
    private static final int REQ_FILE = 43;
    private static final int REQ_NOTIF = 44;

    private static final long MAX_ZIP_TOTAL = 40L * 1024 * 1024;
    private static final int MAX_ZIP_FILES = 800;
    private static final int MAX_EXTENSIONS = 10;

    private static final String UA_MOBILE =
            "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) "
                    + "Chrome/124.0.0.0 Mobile Safari/537.36";
    private static final String UA_DESKTOP =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) "
                    + "Chrome/124.0.0.0 Safari/537.36";

    // ---------- UI ----------
    private WebView webView;
    private Button modeButton;
    private Button extButton;
    private boolean desktopMode = false;
    private float pageZoom = 1.0f;

    // ---------- Permission / file chooser ----------
    private PermissionRequest pendingWebPermission;
    private ValueCallback<Uri[]> fileCallback;

    // ---------- Extension ----------
    private SharedPreferences prefs;
    private File extRoot;
    private final List<String> allScripts = new ArrayList<>();
    private final List<ScriptHandler> handlers = new ArrayList<>();
    private boolean useDocStart = false;

    // ---------- Audio ----------
    private AudioManager audioManager;
    private AudioFocusRequest focusRequest;
    private AudioDeviceCallback deviceCallback;
    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean audioActive = false;
    private boolean serviceStarted = false;
    private int prevMode = AudioManager.MODE_NORMAL;
    private boolean prevSpeaker = false;

    private final AudioManager.OnAudioFocusChangeListener focusListener = change -> { };

    // =====================================================================
    //  Helpers
    // =====================================================================

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private Button makeButton(String label, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(12);
        b.setTextColor(Color.WHITE);
        b.setTypeface(null, Typeface.BOLD);
        b.setAllCaps(false);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(9), 0, dp(9), 0);

        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xFFB0002A, 0xFF1A44C8});
        bg.setCornerRadius(dp(12));
        bg.setStroke(dp(1), 0x88FFFFFF);
        b.setBackground(bg);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(38));
        lp.leftMargin = dp(4);
        b.setLayoutParams(lp);
        b.setOnClickListener(l);
        return b;
    }

    private Button makeZoomButton(String label, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(20);
        b.setTextColor(Color.WHITE);
        b.setTypeface(null, Typeface.BOLD);
        b.setAllCaps(false);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(0, 0, 0, 0);

        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(0xCC1A44C8);
        bg.setStroke(dp(2), RED);
        b.setBackground(bg);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(46), dp(46));
        lp.topMargin = dp(7);
        b.setLayoutParams(lp);
        b.setOnClickListener(l);
        return b;
    }

    private boolean isInstagramHost(String host) {
        if (host == null) return false;
        return host.equals("instagram.com") || host.endsWith(".instagram.com")
                || host.equals("facebook.com") || host.endsWith(".facebook.com")
                || host.endsWith(".cdninstagram.com") || host.endsWith(".fbcdn.net");
    }

    private String readStream(InputStream in) throws Exception {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            return out.toString("UTF-8");
        }
    }

    private String readAsset(String name) {
        try (InputStream in = getAssets().open(name)) {
            return readStream(in);
        } catch (Exception e) {
            Log.e(TAG, "asset " + name, e);
            return "";
        }
    }

    private String readFile(File f) {
        try (InputStream in = new FileInputStream(f)) {
            return readStream(in);
        } catch (Exception e) {
            Log.e(TAG, "readFile " + f, e);
            return "";
        }
    }

    private void deleteRecursive(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) for (File k : kids) deleteRecursive(k);
        }
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    // =====================================================================
    //  Zoom / Browser mode
    // =====================================================================

    private void applyPageZoom() {
        if (webView == null) return;
        webView.evaluateJavascript(
                "(function(){if(document.documentElement)document.documentElement.style.zoom='"
                        + pageZoom + "';})();", null);
    }

    private void changeZoom(float factor) {
        pageZoom = Math.max(0.5f, Math.min(2.0f, pageZoom * factor));
        applyPageZoom();
        toast("জুম " + Math.round(pageZoom * 100) + "%");
    }

    private void applyBrowserMode() {
        if (webView == null) return;
        WebSettings s = webView.getSettings();
        s.setSupportZoom(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(desktopMode);
        s.setUserAgentString(desktopMode ? UA_DESKTOP : UA_MOBILE);
        if (modeButton != null) modeButton.setText(desktopMode ? "🖥" : "📱");
    }

    private void toggleBrowserMode() {
        desktopMode = !desktopMode;
        pageZoom = desktopMode ? 0.85f : 1.0f;
        applyBrowserMode();
        webView.reload();
        toast(desktopMode ? "ডেস্কটপ মোড চালু" : "মোবাইল মোড চালু");
    }

    // =====================================================================
    //  Extension রেজিস্ট্রি (prefs-এ সেভ থাকে, নিজে থেকে কখনো মুছে না)
    // =====================================================================

    private JSONArray loadList() {
        try {
            return new JSONArray(prefs.getString("ext_list", "[]"));
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    private void saveList(JSONArray a) {
        prefs.edit().putString("ext_list", a.toString()).apply();
    }

    private int enabledCount() {
        JSONArray a = loadList();
        int n = 0;
        for (int i = 0; i < a.length(); i++) {
            if (a.optJSONObject(i) != null && a.optJSONObject(i).optBoolean("enabled", true)) n++;
        }
        return n;
    }

    private File extDir(String id) {
        return new File(extRoot, id);
    }

    private boolean validId(String id) {
        return id != null && id.matches("[A-Za-z0-9_-]{1,64}");
    }

    private String wrapScript(String code, JSONObject meta) {
        return "(function(DX_EXT){try{\n" + code + "\n}catch(e){console.error('[DX EXT]',DX_EXT.name,e);}})("
                + meta.toString() + ");";
    }

    /** একটি Extension-এর manifest থেকে স্ক্রিপ্ট ফাইলের তালিকা। */
    private List<String> scriptFiles(File dir) {
        List<String> files = new ArrayList<>();
        try {
            JSONObject m = new JSONObject(readFile(new File(dir, "manifest.json")));
            JSONArray arr = m.optJSONArray("scripts");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) files.add(arr.getString(i));
            } else {
                JSONArray cs = m.optJSONArray("content_scripts");
                if (cs != null) {
                    for (int i = 0; i < cs.length(); i++) {
                        JSONArray js = cs.getJSONObject(i).optJSONArray("js");
                        if (js == null) continue;
                        for (int j = 0; j < js.length(); j++) files.add(js.getString(j));
                    }
                }
            }
            if (files.isEmpty()) {
                if (new File(dir, "main.js").isFile()) files.add("main.js");
                else if (new File(dir, "index.js").isFile()) files.add("index.js");
            }
        } catch (Exception e) {
            Log.e(TAG, "manifest", e);
        }
        return files;
    }

    private void rebuildScripts() {
        allScripts.clear();

        String core = readAsset("dx_core.js");
        if (!core.isEmpty()) allScripts.add(core);

        JSONArray list = loadList();
        for (int i = 0; i < list.length(); i++) {
            JSONObject e = list.optJSONObject(i);
            if (e == null || !e.optBoolean("enabled", true)) continue;

            String id = e.optString("id");
            if (!validId(id)) continue;
            File dir = extDir(id);
            if (!dir.isDirectory()) continue;

            try {
                JSONObject meta = new JSONObject();
                meta.put("id", id);
                meta.put("name", e.optString("name", "Extension"));
                meta.put("version", e.optString("version", ""));
                meta.put("base", ASSET_PREFIX + id + "/");

                String baseCanon = dir.getCanonicalPath() + File.separator;
                for (String rel : scriptFiles(dir)) {
                    File f = new File(dir, rel);
                    if (!f.getCanonicalPath().startsWith(baseCanon) || !f.isFile()) continue;
                    allScripts.add(wrapScript(readFile(f), meta));
                }
            } catch (Exception ex) {
                Log.e(TAG, "rebuild " + id, ex);
            }
        }
    }

    private void removeHandlers() {
        for (ScriptHandler h : handlers) {
            try { h.remove(); } catch (Exception ignored) { }
        }
        handlers.clear();
    }

    /** সব চালু Extension পেজ লোডের শুরুতেই (WebRTC হুকের আগে) চালানোর ব্যবস্থা। */
    private void applyExtensions(boolean reload) {
        removeHandlers();
        rebuildScripts();

        if (useDocStart) {
            Set<String> origins = new HashSet<>();
            origins.add("https://*.instagram.com");
            origins.add("https://instagram.com");
            for (String js : allScripts) {
                try {
                    handlers.add(WebViewCompat.addDocumentStartJavaScript(webView, js, origins));
                } catch (Exception e) {
                    Log.e(TAG, "addDocumentStartJavaScript", e);
                }
            }
        }

        updateExtButton();
        if (reload && webView != null) webView.reload();
    }

    private void updateExtButton() {
        if (extButton == null) return;
        int n = enabledCount();
        extButton.setText(n > 0 ? "🧩" + n : "🧩");
    }

    // ---------- মেনু ----------

    private void showExtensionMenu() {
        final JSONArray list = loadList();
        final List<String> items = new ArrayList<>();
        final List<String> ids = new ArrayList<>();

        items.add("➕ নতুন ZIP যোগ করুন");
        ids.add(null);

        for (int i = 0; i < list.length(); i++) {
            JSONObject e = list.optJSONObject(i);
            if (e == null) continue;
            String v = e.optString("version", "");
            items.add((e.optBoolean("enabled", true) ? "✅ " : "⏸ ")
                    + e.optString("name", "Extension") + (v.isEmpty() ? "" : "  v" + v));
            ids.add(e.optString("id"));
        }

        new AlertDialog.Builder(this)
                .setTitle("🧩 Extension (" + (items.size() - 1) + ")")
                .setItems(items.toArray(new String[0]), (d, which) -> {
                    if (which == 0) pickZip();
                    else showExtensionActions(ids.get(which));
                })
                .setNegativeButton("বন্ধ", null)
                .show();
    }

    private void showExtensionActions(final String id) {
        final JSONArray list = loadList();
        JSONObject target = null;
        for (int i = 0; i < list.length(); i++) {
            JSONObject e = list.optJSONObject(i);
            if (e != null && id.equals(e.optString("id"))) target = e;
        }
        if (target == null) return;

        final boolean enabled = target.optBoolean("enabled", true);
        String[] items = {enabled ? "⏸ বন্ধ করুন" : "▶ চালু করুন", "🗑 মুছে ফেলুন"};

        new AlertDialog.Builder(this)
                .setTitle(target.optString("name", "Extension"))
                .setItems(items, (d, which) -> {
                    if (which == 0) {
                        setEnabled(id, !enabled);
                    } else {
                        confirmDelete(id);
                    }
                })
                .setNegativeButton("ফিরে যান", null)
                .show();
    }

    private void setEnabled(String id, boolean on) {
        JSONArray list = loadList();
        for (int i = 0; i < list.length(); i++) {
            JSONObject e = list.optJSONObject(i);
            if (e != null && id.equals(e.optString("id"))) {
                try { e.put("enabled", on); } catch (Exception ignored) { }
            }
        }
        saveList(list);
        applyExtensions(true);
        toast(on ? "চালু হয়েছে" : "বন্ধ হয়েছে");
    }

    private void confirmDelete(final String id) {
        new AlertDialog.Builder(this)
                .setTitle("মুছে ফেলবেন?")
                .setMessage("এই Extension স্থায়ীভাবে মুছে যাবে।")
                .setPositiveButton("হ্যাঁ, মুছুন", (d, w) -> {
                    JSONArray list = loadList();
                    JSONArray next = new JSONArray();
                    for (int i = 0; i < list.length(); i++) {
                        JSONObject e = list.optJSONObject(i);
                        if (e != null && !id.equals(e.optString("id"))) next.put(e);
                    }
                    saveList(next);
                    if (validId(id)) deleteRecursive(extDir(id));
                    applyExtensions(true);
                    toast("🗑 মুছে ফেলা হয়েছে");
                })
                .setNegativeButton("না", null)
                .show();
    }

    // ---------- ZIP ইনস্টল ----------

    private void pickZip() {
        if (loadList().length() >= MAX_EXTENSIONS) {
            toast("সর্বোচ্চ " + MAX_EXTENSIONS + "টি Extension রাখা যাবে");
            return;
        }
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                "application/zip", "application/x-zip-compressed",
                "application/octet-stream", "application/x-zip"});
        try {
            startActivityForResult(i, REQ_ZIP);
        } catch (ActivityNotFoundException e) {
            toast("ফাইল পিকার পাওয়া যায়নি");
        }
    }

    private File findManifestBase(File root) {
        if (new File(root, "manifest.json").isFile()) return root;
        File[] kids = root.listFiles();
        if (kids != null) {
            for (File k : kids) {
                if (k.isDirectory() && new File(k, "manifest.json").isFile()) return k;
            }
        }
        return null;
    }

    private void installZip(final Uri uri) {
        toast("ZIP লোড হচ্ছে...");
        new Thread(() -> {
            String error = null;
            JSONObject entry = null;
            File tmp = new File(getFilesDir(), "ext_tmp");

            try {
                deleteRecursive(tmp);
                tmp.mkdirs();
                unzipSafe(uri, tmp);

                File base = findManifestBase(tmp);
                if (base == null) throw new Exception("ZIP-এ manifest.json পাওয়া যায়নি");

                JSONObject m = new JSONObject(readFile(new File(base, "manifest.json")));
                if (scriptFiles(base).isEmpty()) throw new Exception("manifest-এ কোনো script নেই");

                String id = "e" + System.currentTimeMillis();
                File dest = extDir(id);
                if (!base.renameTo(dest)) throw new Exception("ফাইল সরানো যায়নি");

                entry = new JSONObject();
                entry.put("id", id);
                entry.put("name", m.optString("name", "Extension"));
                entry.put("version", m.optString("version", ""));
                entry.put("enabled", true);
            } catch (Exception e) {
                Log.e(TAG, "installZip", e);
                error = e.getMessage() == null ? "ZIP পড়া যায়নি" : e.getMessage();
            } finally {
                deleteRecursive(tmp);
            }

            final String err = error;
            final JSONObject added = entry;
            runOnUiThread(() -> {
                if (err != null || added == null) {
                    toast("❌ " + err);
                    return;
                }
                JSONArray list = loadList();
                list.put(added);
                saveList(list);
                applyExtensions(true);
                toast("✅ " + added.optString("name") + " যোগ হয়েছে");
            });
        }, "dx-zip").start();
    }

    /** Zip-slip ও সাইজ লিমিট সহ নিরাপদ আনজিপ। */
    private void unzipSafe(Uri uri, File dest) throws Exception {
        String destCanon = dest.getCanonicalPath() + File.separator;
        long total = 0;
        int count = 0;

        try (InputStream raw = getContentResolver().openInputStream(uri)) {
            if (raw == null) throw new Exception("ফাইল খোলা যায়নি");
            try (ZipInputStream zin = new ZipInputStream(raw)) {
                ZipEntry e;
                byte[] buf = new byte[16384];
                while ((e = zin.getNextEntry()) != null) {
                    if (++count > MAX_ZIP_FILES) throw new Exception("ZIP-এ ফাইল অনেক বেশি");
                    if (e.getName().startsWith("__MACOSX")) continue;

                    File out = new File(dest, e.getName());
                    if (!out.getCanonicalPath().startsWith(destCanon)) continue; // zip-slip

                    if (e.isDirectory()) {
                        out.mkdirs();
                        continue;
                    }
                    File parent = out.getParentFile();
                    if (parent != null) parent.mkdirs();

                    try (OutputStream fos = new FileOutputStream(out)) {
                        int n;
                        while ((n = zin.read(buf)) != -1) {
                            total += n;
                            if (total > MAX_ZIP_TOTAL) throw new Exception("ZIP অনেক বড়");
                            fos.write(buf, 0, n);
                        }
                    }
                }
            }
        }
    }

    // ---------- ZIP-এর ভিতরের ফাইল পেজে সার্ভ করা ----------

    private WebResourceResponse serveExtFile(String path) {
        Map<String, String> headers = new HashMap<>();
        headers.put("Access-Control-Allow-Origin", "*");
        headers.put("Cache-Control", "no-cache");
        try {
            String rest = path.substring(ASSET_PREFIX.length());
            int slash = rest.indexOf('/');
            if (slash > 0) {
                String id = rest.substring(0, slash);
                String rel = rest.substring(slash + 1);
                if (validId(id) && !rel.isEmpty()) {
                    File dir = extDir(id);
                    File f = new File(dir, rel);
                    if (f.isFile() && f.getCanonicalPath().startsWith(dir.getCanonicalPath() + File.separator)) {
                        String ext = MimeTypeMap.getFileExtensionFromUrl(f.getName());
                        String mime = "application/octet-stream";
                        if ("js".equals(ext) || "mjs".equals(ext)) mime = "application/javascript";
                        else if ("json".equals(ext)) mime = "application/json";
                        else if (ext != null && !ext.isEmpty()) {
                            String m = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
                            if (m != null) mime = m;
                        }
                        return new WebResourceResponse(mime, "UTF-8", 200, "OK", headers,
                                new FileInputStream(f));
                    }
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "serveExtFile", e);
        }
        return new WebResourceResponse("text/plain", "UTF-8", 404, "Not Found", headers,
                new ByteArrayInputStream(new byte[0]));
    }

    // =====================================================================
    //  Permissions (মাইক / ক্যামেরা)
    // =====================================================================

    private boolean hasPermission(String p) {
        return Build.VERSION.SDK_INT < 23
                || checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED;
    }

    private void handleWebPermission(PermissionRequest request) {
        List<String> needed = new ArrayList<>();

        for (String r : request.getResources()) {
            if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(r)) {
                if (!hasPermission(Manifest.permission.RECORD_AUDIO))
                    needed.add(Manifest.permission.RECORD_AUDIO);
                if (Build.VERSION.SDK_INT >= 31
                        && !hasPermission(Manifest.permission.BLUETOOTH_CONNECT))
                    needed.add(Manifest.permission.BLUETOOTH_CONNECT);
            }
            if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(r)
                    && !hasPermission(Manifest.permission.CAMERA)) {
                needed.add(Manifest.permission.CAMERA);
            }
        }

        if (needed.isEmpty()) {
            grantWebResources(request);
        } else {
            if (pendingWebPermission != null) pendingWebPermission.deny();
            pendingWebPermission = request;
            requestPermissions(needed.toArray(new String[0]), REQ_MEDIA);
        }
    }

    private void grantWebResources(PermissionRequest request) {
        List<String> allowed = new ArrayList<>();
        for (String r : request.getResources()) {
            if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(r)
                    && hasPermission(Manifest.permission.RECORD_AUDIO)) allowed.add(r);
            if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(r)
                    && hasPermission(Manifest.permission.CAMERA)) allowed.add(r);
        }
        if (allowed.isEmpty()) {
            request.deny();
            return;
        }
        request.grant(allowed.toArray(new String[0]));
        if (allowed.contains(PermissionRequest.RESOURCE_AUDIO_CAPTURE)) {
            startCallService();
            startCallAudio();
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code == REQ_MEDIA && pendingWebPermission != null) {
            PermissionRequest r = pendingWebPermission;
            pendingWebPermission = null;
            grantWebResources(r);
        }
    }

    // =====================================================================
    //  কল সার্ভিস (ব্যাকগ্রাউন্ডে/স্ক্রিন লকে মাইক চালু রাখে)
    // =====================================================================

    private void startCallService() {
        if (serviceStarted) return;
        try {
            Intent i = new Intent(this, CallService.class);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(i);
            else startService(i);
            serviceStarted = true;
        } catch (Exception e) {
            Log.e(TAG, "startCallService", e);
        }
    }

    private void stopCallService() {
        if (!serviceStarted) return;
        try {
            stopService(new Intent(this, CallService.class));
        } catch (Exception ignored) { }
        serviceStarted = false;
    }

    // =====================================================================
    //  কলের অডিও (কোনো পোলিং নেই)
    // =====================================================================

    /** A2DP ইচ্ছা করেই বাদ (ওটা শুধু মিউজিকের জন্য)। */
    private boolean isCallHeadset(int type) {
        if (type == AudioDeviceInfo.TYPE_WIRED_HEADSET
                || type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES
                || type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) return true;
        if (Build.VERSION.SDK_INT >= 26 && type == AudioDeviceInfo.TYPE_USB_HEADSET) return true;
        if (Build.VERSION.SDK_INT >= 31 && type == AudioDeviceInfo.TYPE_BLE_HEADSET) return true;
        return false;
    }

    private void routeAudio() {
        if (audioManager == null || !audioActive) return;
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                AudioDeviceInfo headset = null, speaker = null;
                for (AudioDeviceInfo d : audioManager.getAvailableCommunicationDevices()) {
                    if (isCallHeadset(d.getType()) && headset == null) headset = d;
                    if (d.getType() == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) speaker = d;
                }
                AudioDeviceInfo target = headset != null ? headset : speaker;
                AudioDeviceInfo cur = audioManager.getCommunicationDevice();
                if (target != null && (cur == null || cur.getId() != target.getId())) {
                    audioManager.setCommunicationDevice(target);
                }
            } else {
                boolean headset = false, sco = false;
                for (AudioDeviceInfo d : audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                    if (isCallHeadset(d.getType())) headset = true;
                    if (d.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) sco = true;
                }
                if (sco) {
                    audioManager.startBluetoothSco();
                    audioManager.setBluetoothScoOn(true);
                } else {
                    audioManager.setBluetoothScoOn(false);
                }
                boolean wantSpeaker = !headset;
                if (audioManager.isSpeakerphoneOn() != wantSpeaker) {
                    audioManager.setSpeakerphoneOn(wantSpeaker);
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "routeAudio", e);
        }
    }

    private void requestAudioFocus() {
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                if (focusRequest == null) {
                    focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                            .setAudioAttributes(new AudioAttributes.Builder()
                                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                    .build())
                            .setOnAudioFocusChangeListener(focusListener)
                            .build();
                }
                audioManager.requestAudioFocus(focusRequest);
            } else {
                audioManager.requestAudioFocus(focusListener,
                        AudioManager.STREAM_VOICE_CALL, AudioManager.AUDIOFOCUS_GAIN);
            }
        } catch (Exception e) {
            Log.e(TAG, "audioFocus", e);
        }
    }

    private void startCallAudio() {
        if (audioManager == null || audioActive) return;
        try {
            prevMode = audioManager.getMode();
            prevSpeaker = audioManager.isSpeakerphoneOn();
            audioActive = true;

            requestAudioFocus();
            audioManager.setMode(AudioManager.MODE_IN_COMMUNICATION);
            setVolumeControlStream(AudioManager.STREAM_VOICE_CALL);
            routeAudio();

            deviceCallback = new AudioDeviceCallback() {
                @Override public void onAudioDevicesAdded(AudioDeviceInfo[] a) { routeAudio(); }
                @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] r) { routeAudio(); }
            };
            audioManager.registerAudioDeviceCallback(deviceCallback, main);
        } catch (Exception e) {
            Log.e(TAG, "startCallAudio", e);
        }
    }

    private void stopCallAudio() {
        if (audioManager == null || !audioActive) return;
        audioActive = false;
        try {
            if (deviceCallback != null) {
                audioManager.unregisterAudioDeviceCallback(deviceCallback);
                deviceCallback = null;
            }
            if (Build.VERSION.SDK_INT >= 31) {
                audioManager.clearCommunicationDevice();
            } else {
                audioManager.setBluetoothScoOn(false);
                audioManager.stopBluetoothSco();
                audioManager.setSpeakerphoneOn(prevSpeaker);
            }
            audioManager.setMode(prevMode);
        } catch (Exception e) {
            Log.e(TAG, "stopCallAudio", e);
        }
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                if (focusRequest != null) audioManager.abandonAudioFocusRequest(focusRequest);
            } else {
                audioManager.abandonAudioFocus(focusListener);
            }
        } catch (Exception ignored) { }
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
    }

    // =====================================================================
    //  Lifecycle
    // =====================================================================

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        prefs = getSharedPreferences("dx_master", MODE_PRIVATE);
        extRoot = new File(getFilesDir(), "extensions");
        //noinspection ResultOfMethodCallIgnored
        extRoot.mkdirs();

        setVolumeControlStream(AudioManager.STREAM_MUSIC);

        if (Build.VERSION.SDK_INT >= 33 && !hasPermission(Manifest.permission.POST_NOTIFICATIONS)) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF);
        }

        // ---------- Layout ----------
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF05050F);
        root.setFitsSystemWindows(true);

        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(8), dp(6), dp(8), dp(6));
        topBar.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xFF2A0008, 0xFF07071A, 0xFF001540}));

        ImageView logo = new ImageView(this);
        try (InputStream in = getAssets().open("logo.png")) {
            logo.setImageBitmap(BitmapFactory.decodeStream(in));
        } catch (Exception ignored) { }
        GradientDrawable ring = new GradientDrawable();
        ring.setShape(GradientDrawable.OVAL);
        ring.setColor(Color.TRANSPARENT);
        ring.setStroke(dp(2), RED);
        logo.setBackground(ring);
        logo.setPadding(dp(2), dp(2), dp(2), dp(2));
        topBar.addView(logo, new LinearLayout.LayoutParams(dp(44), dp(44)));

        TextView title = new TextView(this);
        title.setText("👑 DX MASTER VPN KING 👑");
        title.setTextSize(12);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(Color.WHITE);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, -2, 1f);
        tp.leftMargin = dp(8);
        topBar.addView(title, tp);

        topBar.addView(makeButton("🔑", v -> webView.loadUrl(LOGIN)));
        topBar.addView(makeButton("🏠", v -> webView.loadUrl(HOME)));

        extButton = makeButton("🧩", v -> showExtensionMenu());
        topBar.addView(extButton);

        modeButton = makeButton("📱", v -> toggleBrowserMode());
        topBar.addView(modeButton);

        topBar.addView(makeButton("🔄", v -> webView.reload()));
        root.addView(topBar);

        View accent = new View(this);
        accent.setBackgroundColor(RED);
        root.addView(accent, new LinearLayout.LayoutParams(-1, dp(3)));

        webView = new WebView(this);
        FrameLayout webFrame = new FrameLayout(this);
        webFrame.addView(webView, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout zoomControls = new LinearLayout(this);
        zoomControls.setOrientation(LinearLayout.VERTICAL);
        zoomControls.addView(makeZoomButton("+", v -> changeZoom(1.15f)));
        zoomControls.addView(makeZoomButton("−", v -> changeZoom(0.87f)));

        FrameLayout.LayoutParams zp =
                new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        zp.rightMargin = dp(10);
        zp.bottomMargin = dp(85);
        webFrame.addView(zoomControls, zp);

        root.addView(webFrame, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(root);

        // ---------- WebView ----------
        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        s.setSupportMultipleWindows(false);
        s.setAllowFileAccess(false);
        s.setLoadsImagesAutomatically(true);
        applyBrowserMode();

        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(webView, true);

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
                Uri u = req.getUrl();
                String scheme = u.getScheme();
                if ("http".equals(scheme) || "https".equals(scheme)) {
                    if (isInstagramHost(u.getHost())) return false;
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, u));
                    } catch (Exception ignored) { }
                }
                return true;
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest req) {
                Uri u = req.getUrl();
                String p = u.getPath();
                if (p != null && p.startsWith(ASSET_PREFIX) && isInstagramHost(u.getHost())) {
                    return serveExtFile(p);
                }
                return null;
            }

            @Override
            public void onPageStarted(WebView v, String url, Bitmap favicon) {
                super.onPageStarted(v, url, favicon);
                // পুরনো WebView-এ (DOCUMENT_START_SCRIPT নেই) ব্যাকআপ হিসেবে এখানে চলবে
                if (!useDocStart && url != null && isInstagramHost(Uri.parse(url).getHost())) {
                    for (String js : allScripts) v.evaluateJavascript(js, null);
                }
            }

            @Override
            public void onPageFinished(WebView v, String url) {
                super.onPageFinished(v, url);
                applyPageZoom();
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onPermissionRequest(final PermissionRequest request) {
                runOnUiThread(() -> handleWebPermission(request));
            }

            @Override
            public void onPermissionRequestCanceled(PermissionRequest request) {
                if (pendingWebPermission == request) pendingWebPermission = null;
            }

            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb,
                                             FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = cb;
                try {
                    startActivityForResult(params.createIntent(), REQ_FILE);
                } catch (Exception e) {
                    fileCallback = null;
                    return false;
                }
                return true;
            }
        });

        useDocStart = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT);
        applyExtensions(false);

        webView.loadUrl(HOME);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);

        if (req == REQ_ZIP) {
            if (res == RESULT_OK && data != null && data.getData() != null) {
                installZip(data.getData());
            }
        } else if (req == REQ_FILE) {
            if (fileCallback != null) {
                Uri[] result = (res == RESULT_OK && data != null)
                        ? WebChromeClient.FileChooserParams.parseResult(res, data) : null;
                fileCallback.onReceiveValue(result);
                fileCallback = null;
            }
        }
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) webView.goBack();
        else super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        stopCallAudio();
        stopCallService();
        removeHandlers();
        if (webView != null) {
            webView.stopLoading();
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }
}
