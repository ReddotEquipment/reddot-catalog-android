package com.reddot.cataloglive;

import android.app.Activity;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.ConsoleMessage;
import android.webkit.WebChromeClient;
import android.webkit.WebView;
import java.io.IOException;
import java.io.InputStream;
import java.util.Scanner;

/** Runs bundled assertions in the fixture WebView only. No remote debugging or URL loading. */
final class ParityCheck {
    private static final String TAG = "ReddotCheck";

    static void run(Activity activity, String check) {
        if (!check.equals("save") && !check.equals("read") && !check.equals("remove")) return;
        WebView web = findWebView(activity.findViewById(android.R.id.content));
        if (web == null) {
            Log.e(TAG, "FAIL: catalog WebView missing");
            return;
        }
        try (InputStream input = activity.getAssets().open("fixtures/check.js");
                Scanner scanner = new Scanner(input, "UTF-8")) {
            String script = scanner.useDelimiter("\\A").next();
            web.setWebChromeClient(new WebChromeClient() {
                @Override public boolean onConsoleMessage(ConsoleMessage message) {
                    Log.i(TAG, message.message());
                    return true;
                }
            });
            web.post(new Runnable() {
                @Override public void run() {
                    if (activity.isFinishing() || activity.isDestroyed()) return;
                    web.evaluateJavascript("typeof window.catalogUpdate === 'function'", ready -> {
                        if ("true".equals(ready)) web.evaluateJavascript(script + "('" + check + "')", null);
                        else web.postDelayed(this, 100);
                    });
                }
            });
        } catch (IOException e) {
            Log.e(TAG, "FAIL: Could not read fixture script", e);
        }
    }

    private static WebView findWebView(View view) {
        if (view instanceof WebView) return (WebView) view;
        if (view instanceof ViewGroup) {
            ViewGroup parent = (ViewGroup) view;
            for (int i = 0; i < parent.getChildCount(); i++) {
                WebView web = findWebView(parent.getChildAt(i));
                if (web != null) return web;
            }
        }
        return null;
    }

    private ParityCheck() {}
}
