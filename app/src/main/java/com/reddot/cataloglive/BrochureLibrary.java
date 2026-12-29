package com.reddot.cataloglive;

import android.content.Context;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import android.util.AtomicFile;
import android.util.Log;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Explicit downloads survive cache eviction. The PDF itself commits each library entry. */
final class BrochureLibrary {
    private final File folder;
    private final MediaCache cache;

    BrochureLibrary(Context context) {
        folder = new File(context.getNoBackupFilesDir(), "brochures-v1");
        cache = new MediaCache(context.getCacheDir());
    }

    File open(String url) throws IOException {
        String key = MediaCache.brochureKey(url);
        synchronized (MediaCache.lock(key)) {
            File saved = new File(new File(folder, key), "manual.pdf");
            return saved.isFile() ? saved : cache.get(url, true);
        }
    }

    void discardPreview(String url) throws IOException {
        cache.discardPreview(MediaCache.brochureKey(url));
    }

    void save(String url, String model) throws IOException, JSONException {
        String key = MediaCache.brochureKey(url);
        if (model == null || model.trim().isEmpty() || model.length() > 240) {
            throw new IOException("Invalid brochure model");
        }
        synchronized (MediaCache.lock(key)) {
            File directory = new File(folder, key);
            File saved = new File(directory, "manual.pdf");
            if (saved.isFile()) return;
            File preview = cache.get(url, true);
            // A PDF header alone is insufficient: a truncated or encrypted file may not open.
            try (ParcelFileDescriptor descriptor = ParcelFileDescriptor.open(preview, ParcelFileDescriptor.MODE_READ_ONLY);
                 PdfRenderer renderer = new PdfRenderer(descriptor);
                 PdfRenderer.Page page = renderer.openPage(0)) {
                if (page.getWidth() <= 0 || page.getHeight() <= 0) throw new IOException("Invalid PDF page");
            } catch (IOException | RuntimeException invalid) {
                cache.discardPreview(key);
                throw invalid;
            }
            if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("Cannot create PDF folder");
            JSONObject info = new JSONObject().put("url", url).put("model", model.trim());
            File metadata = new File(directory, "info.json");
            try (FileOutputStream output = new FileOutputStream(metadata)) {
                output.write(info.toString().getBytes(StandardCharsets.UTF_8));
            }
            // Both locations are private internal storage. Publish only the complete, validated file.
            if (!preview.renameTo(saved)) {
                metadata.delete();
                directory.delete();
                throw new IOException("Cannot save brochure");
            }
        }
    }

    void remove(String url) throws IOException {
        String key = MediaCache.brochureKey(url);
        synchronized (MediaCache.lock(key)) {
            cache.discardPreview(key);
            File directory = new File(folder, key);
            File saved = new File(directory, "manual.pdf");
            if (saved.exists() && !saved.delete()) throw new IOException("Cannot delete brochure");
            new File(directory, "info.json").delete();
            directory.delete();
        }
    }

    JSONArray list() throws IOException {
        JSONArray entries = new JSONArray();
        if (!folder.exists()) return entries;
        File[] directories = folder.listFiles();
        if (directories == null) throw new IOException("Cannot list brochures");
        Arrays.sort(directories, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        for (File directory : directories) {
            File saved = new File(directory, "manual.pdf");
            if (!saved.isFile()) continue;
            try {
                byte[] metadata = new AtomicFile(new File(directory, "info.json")).readFully();
                JSONObject info = new JSONObject(new String(metadata, StandardCharsets.UTF_8));
                if (!directory.getName().equals(MediaCache.brochureKey(info.getString("url")))) continue;
                entries.put(info.put("size", saved.length()));
            } catch (IOException | JSONException invalid) {
                Log.w(PublicSite.LOG, "Skipping unreadable brochure metadata", invalid);
            }
        }
        return entries;
    }
}
