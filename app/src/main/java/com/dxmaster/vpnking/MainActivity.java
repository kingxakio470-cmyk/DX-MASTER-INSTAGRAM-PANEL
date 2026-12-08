
package com.dxmaster.vpnking;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.webkit.CookieManager;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public class MainActivity extends Activity {

    private static final String TAG = "DX";
    private static final String HOME = "https://www.instagram.com/";
    private static final int REQ_ZIP = 42;
    private static final int REQ_FILE = 43;

    private static final long MAX_ZIP_BYTES = 40L * 1024L * 1024L;
    private static final int MAX_ZIP_FILES = 800;
    private static final int MAX_EXTENSIONS = 10;

    private WebView webView;
    private Button modeButton;
    private Button extensionButton;
    private TextView statusText;

    private boolean desktopMode = false;
    private float pageZoom = 1.0f;

    private SharedPreferences preferences;
    private File extensionsRoot;

    private ValueCallback<Uri[]> fileChooserCallback;
    private PermissionRequest pendingPermissionRequest;

    private final List<String> extensionScripts = new ArrayList<>();

    private void showToast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        preferences = getSharedPreferences(
                "dx_master_settings", MODE_PRIVATE);

        extensionsRoot = new File(getFilesDir(), "extensions");

        if (!extensionsRoot.exists()) {
            extensionsRoot.mkdirs();
        }

        webView = findViewById(R.id.web_view);
        modeButton = findViewById(R.id.mode_button);
        extensionButton = findViewById(R.id.extension_button);
        statusText = findViewById(R.id.status_text);

        setupWebView();

        modeButton.setOnClickListener(v -> toggleBrowserMode());

        extensionButton.setOnClickListener(v -> showExtensionMenu());

        findViewById(R.id.zoom_in_button)
                .setOnClickListener(v -> changeZoom(1.10f));

        findViewById(R.id.zoom_out_button)
                .setOnClickListener(v -> changeZoom(0.90f));

        updateExtensionButton();
        loadHome();
    }

    private void setupWebView() {

        WebSettings settings = webView.getSettings();

        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(true);
        settings.setSupportZoom(true);
        settings.setBuiltInZoomControls(true);
        settings.setDisplayZoomControls(false);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(false);
        settings.setMediaPlaybackRequiresUserGesture(true);

        CookieManager.getInstance().setAcceptCookie(true);

        if (android.os.Build.VERSION.SDK_INT >= 21) {
            CookieManager.getInstance()
                    .setAcceptThirdPartyCookies(webView, true);
        }

        webView.setWebViewClient(new WebViewClient() {

            @Override
            public void onPageStarted(
                    WebView view, String url,
                    android.graphics.Bitmap favicon) {

                statusText.setText("লোড হচ্ছে...");
            }

            @Override
            public void onPageFinished(WebView view, String url) {

                statusText.setText("চালু আছে");
                applyPageZoom();
                runExtensionScripts();
            }

            @Override
            public boolean shouldOverrideUrlLoading(
                    WebView view, String url) {

                return false;
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {

            @Override
            public void onProgressChanged(
                    WebView view, int progress) {

                statusText.setText(
                        progress >= 100
                                ? "চালু আছে"
                                : "লোড হচ্ছে " + progress + "%"
                );
            }

            @Override
            public void onPermissionRequest(
                    PermissionRequest request) {

                pendingPermissionRequest = request;

                runOnUiThread(() ->
                        new AlertDialog.Builder(MainActivity.this)
                                .setTitle("ওয়েবসাইটের অনুমতি")
                                .setMessage(
                                        "ওয়েবসাইটটি ক্যামেরা বা মাইক্রোফোন ব্যবহার করতে চাইছে। অনুমতি দেবেন?"
                                )
                                .setPositiveButton("অনুমতি দিন",
                                        (dialog, which) -> {

                                            if (pendingPermissionRequest == request) {
                                                request.grant(request.getResources());
                                                pendingPermissionRequest = null;
                                            }
                                        })
                                .setNegativeButton("না",
                                        (dialog, which) -> {

                                            request.deny();

                                            if (pendingPermissionRequest == request) {
                                                pendingPermissionRequest = null;
                                            }
                                        })
                                .setOnCancelListener(dialog -> {

                                    request.deny();

                                    if (pendingPermissionRequest == request) {
                                        pendingPermissionRequest = null;
                                    }
                                })
                                .show()
                );
            }

            @Override
            public boolean onShowFileChooser(
                    WebView view,
                    ValueCallback<Uri[]> callback,
                    FileChooserParams params) {

                if (fileChooserCallback != null) {
                    fileChooserCallback.onReceiveValue(null);
                }

                fileChooserCallback = callback;

                try {
                    Intent intent = params.createIntent();
                    startActivityForResult(intent, REQ_FILE);
                } catch (Exception e) {

                    fileChooserCallback = null;
                    callback.onReceiveValue(null);

                    showToast("ফাইল পিকার খোলা যায়নি");
                    return false;
                }

                return true;
            }
        });
    }

    private void loadHome() {
        if (webView != null) {
            webView.loadUrl(HOME);
        }
    }

    private void toggleBrowserMode() {

        desktopMode = !desktopMode;

        WebSettings settings = webView.getSettings();

        String mobileUA =
                "Mozilla/5.0 (Linux; Android 13; Mobile) "
                + "AppleWebKit/537.36 Chrome/124.0.0.0 "
                + "Mobile Safari/537.36";

        String desktopUA =
                "Mozilla/5.0 (X11; Linux x86_64) "
                + "AppleWebKit/537.36 Chrome/124.0.0.0 "
                + "Safari/537.36";

        settings.setUserAgentString(
                desktopMode ? desktopUA : mobileUA);

        settings.setLoadWithOverviewMode(desktopMode);

        modeButton.setText(
                desktopMode ? "🖥 ডেস্কটপ" : "📱 মোবাইল");

        pageZoom = desktopMode ? 0.85f : 1.0f;

        webView.reload();

        showToast(
                desktopMode
                        ? "ডেস্কটপ মোড চালু"
                        : "মোবাইল মোড চালু"
        );
    }

    private void changeZoom(float factor) {

        pageZoom = Math.max(
                0.5f,
                Math.min(2.0f, pageZoom * factor)
        );

        applyPageZoom();

        showToast("জুম " + Math.round(pageZoom * 100) + "%");
    }

    private void applyPageZoom() {

        if (webView == null) return;

        String script =
                "(function(){if(document.documentElement){"
                + "document.documentElement.style.zoom='"
                + pageZoom + "';}})();";

        webView.evaluateJavascript(script, null);
    }

    private JSONArray getExtensionList() {

        try {
            return new JSONArray(
                    preferences.getString("extension_list", "[]"));
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    private void saveExtensionList(JSONArray list) {

        preferences.edit()
                .putString("extension_list", list.toString())
                .apply();
    }

    private void updateExtensionButton() {

        int enabled = 0;

        JSONArray list = getExtensionList();

        for (int i = 0; i < list.length(); i++) {

            JSONObject item = list.optJSONObject(i);

            if (item != null &&
                    item.optBoolean("enabled", true)) {
                enabled++;
            }
        }

        extensionButton.setText(
                enabled > 0
                        ? "🧩 Extension " + enabled
                        : "🧩 Extension"
        );
    }

    private void showExtensionMenu() {

        JSONArray list = getExtensionList();

        List<String> labels = new ArrayList<>();
        List<String> ids = new ArrayList<>();

        labels.add("➕ নতুন ZIP যোগ করুন");
        ids.add("");

        for (int i = 0; i < list.length(); i++) {

            JSONObject item = list.optJSONObject(i);

            if (item == null) continue;

            String id = item.optString("id", "");
            String name = item.optString("name", "Extension");

            boolean enabled =
                    item.optBoolean("enabled", true);

            labels.add(
                    (enabled ? "✅ " : "⏸ ") + name);

            ids.add(id);
        }

        new AlertDialog.Builder(this)
                .setTitle("DX Extension")
                .setItems(labels.toArray(new String[0]),
                        (dialog, which) -> {

                            if (which == 0) {
                                pickZip();
                            } else {
                                showExtensionActions(ids.get(which));
                            }
                        })
                .setNegativeButton("বন্ধ", null)
                .show();
    }

    private void showExtensionActions(String id) {

        JSONArray list = getExtensionList();

        JSONObject target = null;

        for (int i = 0; i < list.length(); i++) {

            JSONObject item = list.optJSONObject(i);

            if (item != null &&
                    id.equals(item.optString("id"))) {

                target = item;
                break;
            }
        }

        if (target == null) return;

        final boolean enabled =
                target.optBoolean("enabled", true);

        String[] actions = {
                enabled ? "⏸ বন্ধ করুন" : "▶ চালু করুন",
                "🗑 মুছে ফেলুন"
        };

        new AlertDialog.Builder(this)
                .setTitle(target.optString("name", "Extension"))
                .setItems(actions, (dialog, which) -> {

                    if (which == 0) {
                        setExtensionEnabled(id, !enabled);
                    } else {
                        confirmDeleteExtension(id);
                    }
                })
                .setNegativeButton("ফিরে যান", null)
                .show();
    }

    private void setExtensionEnabled(
            String id, boolean enabled) {

        JSONArray list = getExtensionList();

        for (int i = 0; i < list.length(); i++) {

            JSONObject item = list.optJSONObject(i);

            if (item != null &&
                    id.equals(item.optString("id"))) {

                try {
                    item.put("enabled", enabled);
                } catch (Exception ignored) {
                }
            }
        }

        saveExtensionList(list);
        updateExtensionButton();

        webView.reload();

        showToast(
                enabled
                        ? "Extension চালু হয়েছে"
                        : "Extension বন্ধ হয়েছে"
        );
    }

    private void confirmDeleteExtension(String id) {

        new AlertDialog.Builder(this)
                .setTitle("Extension মুছে ফেলবেন?")
                .setMessage("এই Extension এবং এর ফাইল মুছে যাবে।")
                .setPositiveButton("মুছুন", (dialog, which) -> {

                    JSONArray old = getExtensionList();
                    JSONArray updated = new JSONArray();

                    for (int i = 0; i < old.length(); i++) {

                        JSONObject item = old.optJSONObject(i);

                        if (item != null &&
                                !id.equals(item.optString("id"))) {

                            updated.put(item);
                        }
                    }

                    saveExtensionList(updated);

                    deleteRecursive(
                            new File(extensionsRoot, id));

                    updateExtensionButton();
                    webView.reload();

                    showToast("Extension মুছে ফেলা হয়েছে");
                })
                .setNegativeButton("বাতিল", null)
                .show();
    }

    private void pickZip() {

        if (getExtensionList().length() >= MAX_EXTENSIONS) {

            showToast(
                    "সর্বোচ্চ " + MAX_EXTENSIONS
                    + "টি Extension রাখা যাবে"
            );

            return;
        }

        Intent intent =
                new Intent(Intent.ACTION_OPEN_DOCUMENT);

        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");

        intent.putExtra(
                Intent.EXTRA_MIME_TYPES,
                new String[]{
                        "application/zip",
                        "application/x-zip-compressed",
                        "application/octet-stream"
                }
        );

        try {
            startActivityForResult(intent, REQ_ZIP);
        } catch (ActivityNotFoundException e) {
            showToast("ফাইল পিকার পাওয়া যায়নি");
        }
    }

    private void installZip(Uri uri) {

        new Thread(() -> {

            String error = null;
            JSONObject newItem = null;

            File temp = new File(
                    getFilesDir(), "dx_extension_temp");

            try {

                deleteRecursive(temp);

                if (!temp.mkdirs() && !temp.isDirectory()) {
                    throw new Exception(
                            "Temporary folder তৈরি করা যায়নি");
                }

                unzipSafely(uri, temp);

                File base = findManifestFolder(temp);

                if (base == null) {
                    throw new Exception(
                            "ZIP-এ manifest.json পাওয়া যায়নি");
                }

                JSONObject manifest = new JSONObject(
                        readText(new File(base, "manifest.json")));

                List<String> scripts =
                        readScriptNames(base, manifest);

                if (scripts.isEmpty()) {
                    throw new Exception(
                            "manifest-এ JavaScript ফাইল নেই");
                }

                String id = "dx_" + System.currentTimeMillis();

                File destination =
                        new File(extensionsRoot, id);

                if (!base.renameTo(destination)) {
                    copyDirectory(base, destination);
                }

                newItem = new JSONObject();

                newItem.put("id", id);
                newItem.put(
                        "name",
                        manifest.optString("name", "DX Extension"));
                newItem.put(
                        "version",
                        manifest.optString("version", ""));
                newItem.put("enabled", true);

            } catch (Exception e) {

                error = e.getMessage() == null
                        ? "ZIP ইনস্টল করা যায়নি"
                        : e.getMessage();

                Log.e(TAG, "ZIP install failed", e);

            } finally {
                deleteRecursive(temp);
            }

            final String finalError = error;
            final JSONObject finalItem = newItem;

            runOnUiThread(() -> {

                if (finalError != null) {
                    showToast(finalError);
                    return;
                }

                JSONArray list = getExtensionList();

                list.put(finalItem);

                saveExtensionList(list);
                updateExtensionButton();

                webView.reload();

                showToast("ZIP Extension ইনস্টল হয়েছে");
            });

        }).start();
    }

    private void unzipSafely(
            Uri uri, File destination) throws Exception {

        long total = 0;
        int count = 0;

        InputStream raw =
                getContentResolver().openInputStream(uri);

        if (raw == null) {
            throw new Exception("ZIP ফাইল খোলা যায়নি");
        }

        try (ZipInputStream zip =
                     new ZipInputStream(raw)) {

            ZipEntry entry;
            byte[] buffer = new byte[8192];

            while ((entry = zip.getNextEntry()) != null) {

                if (++count > MAX_ZIP_FILES) {
                    throw new Exception(
                            "ZIP-এ অতিরিক্ত ফাইল রয়েছে");
                }

                String name =
                        entry.getName().replace('\\', '/');

                if (name.startsWith("/") ||
                        name.contains("../") ||
                        name.equals("..")) {

                    throw new Exception(
                            "ZIP-এ অনিরাপদ ফাইল পাথ রয়েছে");
                }

                File output = new File(destination, name);

                String rootPath =
                        destination.getCanonicalPath()
                        + File.separator;

                if (!output.getCanonicalPath()
                        .startsWith(rootPath)) {

                    throw new Exception(
                            "ZIP path নিরাপদ নয়");
                }

                if (entry.isDirectory()) {

                    if (!output.mkdirs() &&
                            !output.isDirectory()) {

                        throw new Exception(
                                "ফোল্ডার তৈরি করা যায়নি");
                    }

                } else {

                    File parent = output.getParentFile();

                    if (parent != null &&
                            !parent.exists() &&
                            !parent.mkdirs()) {

                        throw new Exception(
                                "ফোল্ডার তৈরি করা যায়নি");
                    }

                    try (OutputStream out =
                                 new FileOutputStream(output)) {

                        int read;

                        while ((read = zip.read(buffer)) != -1) {

                            total += read;

                            if (total > MAX_ZIP_BYTES) {
                                throw new Exception(
                                        "ZIP-এর সাইজ 40 MB-এর বেশি");
                            }

                            out.write(buffer, 0, read);
                        }
                    }
                }

                zip.closeEntry();
            }
        }
    }

    private File findManifestFolder(File root) {

        if (new File(root, "manifest.json").isFile()) {
            return root;
        }

        File[] children = root.listFiles();

        if (children != null) {

            for (File child : children) {

                if (child.isDirectory() &&
                        new File(child, "manifest.json").isFile()) {

                    return child;
                }
            }
        }

        return null;
    }

    private List<String> readScriptNames(
            File folder, JSONObject manifest) {

        List<String> names = new ArrayList<>();

        JSONArray scripts =
                manifest.optJSONArray("scripts");

        if (scripts != null) {

            for (int i = 0; i < scripts.length(); i++) {

                String name = scripts.optString(i, "");

                if (!name.isEmpty()) names.add(name);
            }

        } else {

            JSONArray contentScripts =
                    manifest.optJSONArray("content_scripts");

            if (contentScripts != null) {

                for (int i = 0; i < contentScripts.length(); i++) {

                    JSONObject item =
                            contentScripts.optJSONObject(i);

                    if (item == null) continue;

                    JSONArray js = item.optJSONArray("js");

                    if (js == null) continue;

                    for (int j = 0; j < js.length(); j++) {

                        String name = js.optString(j, "");

                        if (!name.isEmpty()) names.add(name);
                    }
                }
            }
        }

        if (names.isEmpty()) {

            if (new File(folder, "main.js").isFile()) {
                names.add("main.js");

            } else if (new File(folder, "index.js").isFile()) {
                names.add("index.js");
            }
        }

        return names;
    }

    private void runExtensionScripts() {

        if (webView == null) return;

        extensionScripts.clear();

        String core = readAsset("dx_core.js");

        if (!core.isEmpty()) {
            extensionScripts.add(core);
        }

        JSONArray list = getExtensionList();

        for (int i = 0; i < list.length(); i++) {

            JSONObject item = list.optJSONObject(i);

            if (item == null ||
                    !item.optBoolean("enabled", true)) {
                continue;
            }

            String id = item.optString("id", "");

            if (!id.matches("[A-Za-z0-9_-]{1,64}")) {
                continue;
            }

            File folder =
                    new File(extensionsRoot, id);

            if (!folder.isDirectory()) continue;

            try {

                JSONObject manifest = new JSONObject(
                        readText(new File(folder, "manifest.json")));

                for (String relative :
                        readScriptNames(folder, manifest)) {

                    File script = new File(folder, relative);

                    String canonicalRoot =
                            folder.getCanonicalPath()
                            + File.separator;

                    if (!script.getCanonicalPath()
                            .startsWith(canonicalRoot) ||
                            !script.isFile()) {
                        continue;
                    }

                    JSONObject metadata = new JSONObject();

                    metadata.put("id", id);
                    metadata.put(
                            "name",
                            item.optString("name", "Extension"));
                    metadata.put(
                            "version",
                            item.optString("version", ""));
                    metadata.put(
                            "base",
                            "/__dx__/" + id + "/");

                    String wrapped =
                            "(function(DX_EXT){try{\n"
                            + readText(script)
                            + "\n}catch(e){console.error('[DX EXT]',DX_EXT.name,e);}})("
                            + metadata.toString() + ");";

                    extensionScripts.add(wrapped);
                }

            } catch (Exception e) {
                Log.e(TAG,
                        "Extension script error: " + id, e);
            }
        }

        for (String script : extensionScripts) {
            webView.evaluateJavascript(script, null);
        }
    }

    private String readAsset(String name) {

        try (InputStream input =
                     getAssets().open(name)) {

            return readText(input);

        } catch (Exception e) {

            Log.w(TAG, "Asset not found: " + name, e);
            return "";
        }
    }

    private String readText(File file) throws Exception {

        try (InputStream input =
                     new FileInputStream(file)) {

            return readText(input);
        }
    }

    private String readText(InputStream input)
            throws Exception {

        ByteArrayOutputStream output =
                new ByteArrayOutputStream();

        byte[] buffer = new byte[8192];

        int count;

        while ((count = input.read(buffer)) != -1) {
            output.write(buffer, 0, count);
        }

        return output.toString("UTF-8");
    }

    private void copyDirectory(
            File source, File destination) throws Exception {

        if (source.isDirectory()) {

            if (!destination.exists() &&
                    !destination.mkdirs()) {

                throw new Exception(
                        "Extension folder তৈরি করা যায়নি");
            }

            File[] children = source.listFiles();

            if (children != null) {

                for (File child : children) {

                    copyDirectory(
                            child,
                            new File(destination, child.getName()));
                }
            }

        } else {

            try (InputStream in =
                         new FileInputStream(source);
                 OutputStream out =
                         new FileOutputStream(destination)) {

                byte[] buffer = new byte[8192];

                int count;

                while ((count = in.read(buffer)) != -1) {
                    out.write(buffer, 0, count);
                }
            }
        }
    }

    private void deleteRecursive(File file) {

        if (file == null || !file.exists()) return;

        if (file.isDirectory()) {

            File[] children = file.listFiles();

            if (children != null) {

                for (File child : children) {
                    deleteRecursive(child);
                }
            }
        }

        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }

    @Override
    protected void onActivityResult(
            int requestCode,
            int resultCode,
            Intent data) {

        super.onActivityResult(
                requestCode, resultCode, data);

        if (requestCode == REQ_ZIP) {

            if (resultCode == RESULT_OK &&
                    data != null &&
                    data.getData() != null) {

                installZip(data.getData());
            }

        } else if (requestCode == REQ_FILE) {

            if (fileChooserCallback != null) {

                Uri[] results = null;

                if (resultCode == RESULT_OK &&
                        data != null &&
                        data.getData() != null) {

                    results = new Uri[]{data.getData()};
                }

                fileChooserCallback.onReceiveValue(results);
                fileChooserCallback = null;
            }
        }
    }

    @Override
    public void onBackPressed() {

        if (webView != null &&
                webView.canGoBack()) {

            webView.goBack();

        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {

        if (fileChooserCallback != null) {
            fileChooserCallback.onReceiveValue(null);
            fileChooserCallback = null;
        }

        if (pendingPermissionRequest != null) {

            try {
                pendingPermissionRequest.deny();
            } catch (Exception ignored) {
            }

            pendingPermissionRequest = null;
        }

        if (webView != null) {

            webView.stopLoading();
            webView.destroy();
            webView = null;
        }

        super.onDestroy();
    }
}
