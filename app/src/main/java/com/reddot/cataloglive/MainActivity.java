package com.reddot.cataloglive;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.view.WindowInsets;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.Toast;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONException;
import org.json.JSONObject;

public class MainActivity extends Activity {
    private static final String HOST = "appassets.androidplatform.net";
    private static final String HOME = "https://" + HOST + "/assets/index.html";
    private static final ExecutorService CONTENT_IO = Executors.newFixedThreadPool(2);
    private static final Object[] CACHE_LOCKS = new Object[16];
    static {
        for (int i = 0; i < CACHE_LOCKS.length; i++) CACHE_LOCKS[i] = new Object();
    }

    private final Set<String> active = ConcurrentHashMap.newKeySet();
    private WebView web;
    private CatalogRepository repository;
    private MediaCache media;
    private boolean openedBefore;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        repository = createRepository();
        media = new MediaCache(getCacheDir());
        web = new WebView(this);
        web.setBackgroundColor(Color.rgb(248, 247, 244));
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.getSettings().setAllowFileAccess(false);
        web.getSettings().setAllowContentAccess(false);
        web.getSettings().setBlockNetworkLoads(true);
        web.addJavascriptInterface(new Bridge(), "ReddotAndroid");
        web.setWebViewClient(new WebViewClient() {
            @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                String path = uri.getPath();
                if (!"https".equals(uri.getScheme()) || !HOST.equals(uri.getHost()) || path == null) {
                    return unavailable();
                }
                if ("/media".equals(path) && !request.isForMainFrame()) return imageResponse(uri);
                if (!path.startsWith("/assets/")) return unavailable();
                String relative = path.substring("/assets/".length());
                switch (relative) {
                    case "index.html": return asset(relative, "text/html", "UTF-8");
                    case "app.js": return asset(relative, "application/javascript", "UTF-8");
                    case "styles.css": return asset(relative, "text/css", "UTF-8");
                    case "media/reddot-logo.png": return asset(relative, "image/png", null);
                    default: return unavailable();
                }
            }

            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                if (!request.isForMainFrame()) return true;
                Uri uri = request.getUrl();
                if ("https".equals(uri.getScheme()) && HOST.equals(uri.getHost())
                        && "/assets/index.html".equals(uri.getPath())) return false;
                if (request.hasGesture()) openLink(uri);
                return true;
            }
        });
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.rgb(248, 247, 244));
        root.addView(web, new FrameLayout.LayoutParams(-1, -1));
        applyInsets(root);
        setContentView(root);
        if (state == null || web.restoreState(state) == null) web.loadUrl(HOME);
    }

    @Override protected void onStart() {
        super.onStart();
        if (openedBefore) web.evaluateJavascript("window.catalogReopen && window.catalogReopen()", null);
        openedBefore = true;
    }

    CatalogRepository createRepository() {
        return new CatalogRepository(getFilesDir(), PublicSite::html);
    }

    private WebResourceResponse asset(String path, String mime, String charset) {
        try {
            return new WebResourceResponse(mime, charset, getAssets().open(path));
        } catch (IOException missing) {
            return unavailable();
        }
    }

    private WebResourceResponse imageResponse(Uri uri) {
        String source = uri.getQueryParameter("source");
        if (source == null || source.length() > 2000) return unavailable();
        try {
            File image = media.get(source, false);
            return new WebResourceResponse(MediaCache.imageType(image.getName()), null, 200, "OK",
                    Collections.singletonMap("Cache-Control", "no-store"), new FileInputStream(image));
        } catch (IOException failed) {
            Log.d(PublicSite.LOG, "Image unavailable " + source + ": " + failed.getMessage());
            return unavailable();
        }
    }

    private static WebResourceResponse unavailable() {
        return new WebResourceResponse("text/plain", "UTF-8", 503, "Unavailable",
                Collections.singletonMap("Cache-Control", "no-store"), new ByteArrayInputStream(new byte[0]));
    }

    public final class Bridge {
        @JavascriptInterface public String saved() {
            return getSharedPreferences("catalog-favorites", MODE_PRIVATE).getString("records", "[]");
        }

        @JavascriptInterface public boolean save(String records) {
            return getSharedPreferences("catalog-favorites", MODE_PRIVATE).edit()
                    .putString("records", records).commit();
        }

        @JavascriptInterface public void read(String key) {
            if (!CatalogRepository.validKey(key) || !active.add(key)) return;
            CONTENT_IO.execute(() -> {
                synchronized (CACHE_LOCKS[(key.hashCode() & Integer.MAX_VALUE) % CACHE_LOCKS.length]) {
                    JSONObject previous = repository.cached(key);
                    publish(key, previous, true, "");
                    try {
                        CatalogRepository.Update update = repository.refresh(key, previous);
                        publish(key, update.data, false, update.warning);
                    } catch (IOException | JSONException failed) {
                        String message = failed.getMessage();
                        Log.w(PublicSite.LOG, key + " refresh failed: " + message);
                        publish(key, previous, false, message == null ? "The refresh failed." : message);
                    } finally {
                        active.remove(key);
                    }
                }
            });
        }

        @JavascriptInterface public void brochure(String url) {
            if (url == null || url.length() > 2000 || !PublicSite.mediaHost(PublicSite.resolve(PublicSite.ORIGIN, url))) return;
            runOnUiThread(() -> {
                if (!isFinishing() && !isDestroyed()) {
                    startActivity(new Intent(MainActivity.this, BrochureActivity.class).putExtra("brochure", url));
                }
            });
        }
    }

    private void publish(String key, JSONObject data, boolean loading, String error) {
        String script = "window.catalogUpdate && window.catalogUpdate(" + js(key) + ",JSON.parse("
                + js(data == null ? "null" : data.toString()) + ")," + loading + "," + js(error) + ")";
        runOnUiThread(() -> {
            if (!isFinishing() && !isDestroyed()) web.evaluateJavascript(script, null);
        });
    }

    private static String js(String value) {
        return JSONObject.quote(value).replace("\u2028", "\\u2028").replace("\u2029", "\\u2029");
    }

    private void openLink(Uri uri) {
        boolean email = "mailto".equals(uri.getScheme());
        if (!email && !"https".equals(uri.getScheme())) return;
        try {
            startActivity(new Intent(email ? Intent.ACTION_SENDTO : Intent.ACTION_VIEW, uri));
        } catch (ActivityNotFoundException unavailable) {
            Toast.makeText(this, email ? "Email info@reddotequipment.com" : "No browser is available.",
                    Toast.LENGTH_LONG).show();
        }
    }

    static void applyInsets(View view) {
        view.setOnApplyWindowInsetsListener((v, insets) -> {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                int keyboard = insets.getInsets(WindowInsets.Type.ime()).bottom;
                v.setPadding(bars.left, bars.top, bars.right, Math.max(bars.bottom, keyboard));
                return WindowInsets.CONSUMED;
            }
            android.graphics.Rect legacy = new android.graphics.Rect(
                    insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            v.setPadding(legacy.left, legacy.top, legacy.right, legacy.bottom);
            return insets.consumeSystemWindowInsets();
        });
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        web.saveState(out);
        super.onSaveInstanceState(out);
    }

    @Override @SuppressWarnings("deprecation") public void onBackPressed() {
        web.evaluateJavascript("window.catalogBack && window.catalogBack()", handled -> {
            if (!"true".equals(handled)) finish();
        });
    }

    @Override protected void onDestroy() {
        ((FrameLayout) web.getParent()).removeView(web);
        web.destroy();
        super.onDestroy();
    }
}
