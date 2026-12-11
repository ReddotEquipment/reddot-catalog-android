package com.reddot.cataloglive;

import android.util.Log;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;

/** Separate emulator-only app with the production repository, parser and WebView. */
public final class FixtureActivity extends MainActivity {
    private int refresh;

    @Override void scheduleUpdates() {
        // The ordinary parser fixtures only read bundled HTML.
    }

    @Override CatalogRepository createRepository() {
        return new CatalogRepository(this, this::fixture);
    }

    private Document fixture(String url) throws IOException {
        String fixture;
        switch (URI.create(url).getPath()) {
            case "/products":
                refresh++;
                Log.i(PublicSite.LOG, "Fixture refresh " + refresh);
                if (refresh == 3) throw new IOException("HTTP 403 " + url);
                fixture = refresh == 1 ? "navigation-initial.html" : "navigation-expanded.html";
                break;
            case "/":
                throw new IOException("HTTP 403 " + url);
            case "/lithium-pallet-trucks/":
                fixture = refresh == 1 ? "pallet-initial.html" : "pallet-expanded.html";
                break;
            case "/lithium-pallet-trucks/2/":
                if (refresh == 6) throw new IOException("Request timed out " + url);
                fixture = refresh == 4 ? "empty-list.html" : refresh == 5 ? "changed-list.html" : "pallet-page-2.html";
                break;
            case "/reach-trucks":
                fixture = "reach-trucks.html";
                break;
            default:
                throw new IOException("No HTML fixture for " + url);
        }
        Log.i(PublicSite.LOG, "Fixture HTTP 200 " + url + " " + fixture);
        try (InputStream input = getAssets().open("fixtures/" + fixture)) {
            return Jsoup.parse(input, "UTF-8", url);
        }
    }
}
