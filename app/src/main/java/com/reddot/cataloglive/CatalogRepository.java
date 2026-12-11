package com.reddot.cataloglive;

import android.util.AtomicFile;
import android.util.Log;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

final class CatalogRepository {
    static final String CATALOG = "catalog";
    static final String NEWS = "news";
    static final String COMPANY = "company";
    static final String PRODUCT_PREFIX = "product|";
    static final String ARTICLE_PREFIX = "article|";
    private final SiteParser.Pages pages;
    private final File folder;

    CatalogRepository(File files, SiteParser.Pages pages) {
        folder = new File(files, "web-content-v1");
        this.pages = pages;
    }

    static final class Update {
        final JSONObject data;
        final String warning;

        Update(JSONObject data, String warning) {
            this.data = data;
            this.warning = warning;
        }
    }

    static boolean validKey(String key) {
        if (key == null || key.length() > 500) return false;
        if (key.equals(CATALOG) || key.equals(NEWS) || key.equals(COMPANY)) return true;
        if (key.startsWith(PRODUCT_PREFIX)) return SiteParser.isProduct(key.substring(PRODUCT_PREFIX.length()));
        return key.startsWith(ARTICLE_PREFIX) && SiteParser.isNews(key.substring(ARTICLE_PREFIX.length()));
    }

    JSONObject cached(String key) {
        try {
            return new JSONObject(new String(cache(key).readFully(), StandardCharsets.UTF_8));
        } catch (IOException | JSONException missing) {
            return null;
        }
    }

    Update refresh(String key, JSONObject previous) throws IOException, JSONException {
        JSONObject data;
        String warning = "";
        switch (key) {
            case CATALOG:
                Update result = catalog(previous);
                data = result.data;
                warning = result.warning;
                break;
            case NEWS:
                SiteParser.Listing news = SiteParser.listing(pages, PublicSite.ORIGIN + "/newslist-1", true);
                Log.i(PublicSite.LOG, "News pages=" + news.pages + " articles=" + news.items.length());
                data = new JSONObject().put("items", news.items).put("pages", news.pages);
                break;
            case COMPANY:
                data = SiteParser.company(pages.read(PublicSite.ORIGIN + "/company-profile"));
                break;
            default:
                if (key.startsWith(PRODUCT_PREFIX)) {
                    String url = key.substring(PRODUCT_PREFIX.length());
                    data = SiteParser.product(pages.read(url));
                    Log.i(PublicSite.LOG, "Product " + data.getString("model") + " specs=" + data.getJSONArray("specs").length()
                            + " photos=" + data.getJSONArray("photos").length() + " pdfs=" + data.getJSONArray("pdfs").length());
                } else {
                    data = SiteParser.article(pages.read(key.substring(ARTICLE_PREFIX.length())));
                    Log.i(PublicSite.LOG, "Article loaded: " + data.getString("title"));
                }
        }
        try {
            write(key, data);
        } catch (IOException failed) {
            Log.w(PublicSite.LOG, "Could not write cached data: " + key, failed);
            warning = warning.isEmpty() ? "Could not save this update for offline use." : warning;
        }
        return new Update(data, warning);
    }

    private Update catalog(JSONObject previous) throws IOException, JSONException {
        String directory = PublicSite.ORIGIN + "/products";
        LinkedHashMap<String, String> categories;
        try {
            categories = SiteParser.categories(pages.read(directory));
        } catch (IOException failed) {
            Log.w(PublicSite.LOG, failed.getMessage());
            // The same menu is independently published on the homepage.
            categories = SiteParser.categories(pages.read(PublicSite.ORIGIN + "/"));
        }
        Map<String, JSONObject> old = new HashMap<>();
        JSONArray oldGroups = previous == null ? null : previous.optJSONArray("groups");
        if (oldGroups != null) {
            for (int i = 0; i < oldGroups.length(); i++) {
                JSONObject group = oldGroups.getJSONObject(i);
                old.put(group.getString("id"), group);
            }
        }
        JSONArray groups = new JSONArray();
        String firstFailure = "";
        int successful = 0;
        for (Map.Entry<String, String> category : categories.entrySet()) {
            String key = category.getKey();
            String url = PublicSite.ORIGIN + key;
            JSONObject group = new JSONObject().put("id", key).put("title", category.getValue());
            try {
                SiteParser.Listing list = SiteParser.listing(pages, url, false);
                group.put("items", list.items);
                successful++;
                Log.i(PublicSite.LOG, "Category " + key + " pages=" + list.pages + " products=" + list.items.length());
            } catch (IOException failed) {
                Log.w(PublicSite.LOG, failed.getMessage());
                if (firstFailure.isEmpty()) firstFailure = failed.getMessage();
                JSONObject prior = old.get(key);
                group.put("items", prior == null ? new JSONArray() : prior.getJSONArray("items"));
                group.put("unavailable", prior == null);
            }
            groups.put(group);
        }
        if (successful == 0) throw new IOException(firstFailure);
        return new Update(new JSONObject().put("groups", groups), firstFailure);
    }

    private AtomicFile cache(String key) {
        return new AtomicFile(new File(folder, digest(key) + ".json"));
    }

    private void write(String key, JSONObject data) throws IOException {
        AtomicFile file = cache(key);
        FileOutputStream output = file.startWrite();
        try {
            output.write(data.toString().getBytes(StandardCharsets.UTF_8));
            file.finishWrite(output);
        } catch (IOException failed) {
            file.failWrite(output);
            throw failed;
        }
    }

    static String digest(String key) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte b : hash) hex.append(Character.forDigit((b >>> 4) & 15, 16)).append(Character.forDigit(b & 15, 16));
            return hex.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }
}
