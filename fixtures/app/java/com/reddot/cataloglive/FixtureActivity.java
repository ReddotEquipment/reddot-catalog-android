package com.reddot.cataloglive;

import android.graphics.Paint;
import android.graphics.pdf.PdfDocument;
import android.os.Bundle;
import android.util.Log;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.UnknownHostException;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;

/** Separate emulator-only app with the production repository, parser and WebView. */
public final class FixtureActivity extends MainActivity {
    private static final String BROCHURE = PublicSite.ORIGIN + "/manuals/fx100.pdf";
    private int refresh;
    private String scenario;

    @Override public void onCreate(Bundle state) {
        scenario = getIntent().getStringExtra("scenario");
        super.onCreate(state);
        if ("parity".equals(scenario) || "offline".equals(scenario)) {
            String check = getIntent().getStringExtra("check");
            if (check != null) ParityCheck.run(this, check);
        }
    }

    @Override void scheduleUpdates() {
        // The ordinary parser fixtures only read bundled HTML.
    }

    @Override CatalogRepository createRepository() {
        return new CatalogRepository(this, this::fixture);
    }

    private Document fixture(String url) throws IOException {
        if ("offline".equals(scenario)) {
            // Deliberately discard the viewer's evictable copy. Only the persistent download can work.
            if (url.endsWith("/products")) {
                File temp = brochureCache();
                if (temp.exists() && !temp.delete()) throw new IOException("Could not clear temporary PDF");
            }
            throw new UnknownHostException("Unable to resolve host " + PublicSite.HOST);
        }
        String fixture;
        switch (URI.create(url).getPath()) {
            case "/products":
                if ("parity".equals(scenario)) {
                    if (refresh == 0) seedBrochure();
                    refresh = 2;
                    fixture = "navigation-expanded.html";
                    break;
                }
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
            case "/lithium-pallet-trucks/fx100.html":
                fixture = "fx100.html";
                break;
            case "/lithium-pallet-trucks/fx200.html":
                fixture = "fx200.html";
                break;
            default:
                throw new IOException("No HTML fixture for " + url);
        }
        Log.i(PublicSite.LOG, "Fixture HTTP 200 " + url + " " + fixture);
        try (InputStream input = getAssets().open("fixtures/" + fixture)) {
            return Jsoup.parse(input, "UTF-8", url);
        }
    }

    private File brochureCache() throws IOException {
        return new File(getCacheDir(), "public-media-v1/" + MediaCache.brochureKey(BROCHURE) + ".pdf");
    }

    // This APK has no INTERNET permission. Exercise real PDF validation and storage using
    // a generated document at the same cache key as an already viewed online brochure.
    private void seedBrochure() throws IOException {
        new BrochureLibrary(this).remove(BROCHURE); // Reset only this fixture if a prior run stopped.
        File file = brochureCache();
        File folder = file.getParentFile();
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("Cannot seed brochure");
        PdfDocument pdf = new PdfDocument();
        try (FileOutputStream output = new FileOutputStream(file)) {
            Paint paint = new Paint();
            paint.setTextSize(24);
            for (int i = 1; i <= 2; i++) {
                PdfDocument.Page page = pdf.startPage(new PdfDocument.PageInfo.Builder(420, 595, i).create());
                page.getCanvas().drawText("FX100 manual, page " + i, 24, 64, paint);
                pdf.finishPage(page);
            }
            pdf.writeTo(output);
        } finally {
            pdf.close();
        }
    }
}
