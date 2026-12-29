package com.txtopiclo4k.samcam;

import android.app.Activity;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import android.provider.Settings;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;

public class UpdateManager {
    private static final String API = "https://api.github.com/repos/txtopiclo4k-beep/samcam/releases/latest";
    private static final String UA = "SamCam-Android";

    public static class ReleaseInfo {
        public String tag = "";
        public String notes = "";
        public String apkUrl = "";
        public long size = 0;
    }

    public static ReleaseInfo fetchLatest() throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(API).openConnection();
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(8000);
        conn.setRequestProperty("Accept", "application/vnd.github+json");
        conn.setRequestProperty("User-Agent", UA);
        int code = conn.getResponseCode();
        if (code != 200) {
            conn.disconnect();
            throw new IOException("HTTP " + code);
        }
        InputStream in = conn.getInputStream();
        String body = readAll(in);
        in.close();
        conn.disconnect();

        JSONObject root = new JSONObject(body);
        ReleaseInfo info = new ReleaseInfo();
        info.tag = root.optString("tag_name", "");
        info.notes = root.optString("body", "");
        JSONArray assets = root.optJSONArray("assets");
        if (assets != null) {
            for (int i = 0; i < assets.length(); i++) {
                JSONObject a = assets.optJSONObject(i);
                if (a == null) continue;
                String name = a.optString("name", "");
                if (name.toLowerCase(Locale.US).endsWith(".apk")) {
                    info.apkUrl = a.optString("browser_download_url", "");
                    info.size = a.optLong("size", 0);
                    break;
                }
            }
        }
        return info;
    }

    private static String readAll(InputStream in) throws IOException {
        StringBuilder sb = new StringBuilder();
        byte[] buf = new byte[8192];
        int r;
        while ((r = in.read(buf)) > 0) sb.append(new String(buf, 0, r, "UTF-8"));
        return sb.toString();
    }

    public static int compareVersions(String a, String b) {
        String[] pa = a.replaceAll("[^0-9.]", "").split("\\.");
        String[] pb = b.replaceAll("[^0-9.]", "").split("\\.");
        int n = Math.max(pa.length, pb.length);
        for (int i = 0; i < n; i++) {
            int va = 0, vb = 0;
            try {
                if (i < pa.length && !pa[i].isEmpty()) va = Integer.parseInt(pa[i]);
            } catch (Exception ignored) {
            }
            try {
                if (i < pb.length && !pb[i].isEmpty()) vb = Integer.parseInt(pb[i]);
            } catch (Exception ignored) {
            }
            if (va > vb) return 1;
            if (va < vb) return -1;
        }
        return 0;
    }

    public static boolean isNewer(String latestTag, String currentVersion) {
        return compareVersions(latestTag, currentVersion) > 0;
    }

    public static File downloadApk(Context ctx, String url, String tag) throws Exception {
        File out = new File(ctx.getCacheDir(), "samcam-" + tag.replaceAll("[^0-9A-Za-z.]", "_") + ".apk");
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(20000);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", UA);
        int code = conn.getResponseCode();
        if (code != 200) {
            conn.disconnect();
            throw new IOException("HTTP " + code);
        }
        InputStream in = conn.getInputStream();
        FileOutputStream fos = new FileOutputStream(out);
        try {
            byte[] buf = new byte[65536];
            int r;
            while ((r = in.read(buf)) > 0) fos.write(buf, 0, r);
            fos.flush();
        } finally {
            try {
                in.close();
            } catch (Exception ignored) {
            }
            try {
                fos.close();
            } catch (Exception ignored) {
            }
            conn.disconnect();
        }
        if (out.length() < 10000) throw new IOException("Файл повреждён");
        return out;
    }

    private static Uri copyToDownloads(Context ctx, File apk) throws IOException {
        ContentResolver cr = ctx.getContentResolver();
        ContentValues cv = new ContentValues();
        cv.put(MediaStore.MediaColumns.DISPLAY_NAME, "SamCam-update.apk");
        cv.put(MediaStore.MediaColumns.MIME_TYPE, "application/vnd.android.package-archive");
        cv.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
        cv.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
        if (uri == null) throw new IOException("Не удалось создать файл");
        InputStream in = new FileInputStream(apk);
        OutputStream out = cr.openOutputStream(uri);
        if (out == null) throw new IOException("Нет потока");
        try {
            byte[] buf = new byte[65536];
            int r;
            while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
            out.flush();
        } finally {
            try {
                in.close();
            } catch (Exception ignored) {
            }
            try {
                out.close();
            } catch (Exception ignored) {
            }
        }
        ContentValues done = new ContentValues();
        done.put(MediaStore.MediaColumns.IS_PENDING, 0);
        cr.update(uri, done, null, null);
        return uri;
    }

    public static void installApk(Activity act, File apk) throws IOException {
        Uri uri = copyToDownloads(act, apk);
        if (!act.getPackageManager().canRequestPackageInstalls()) {
            Intent settings = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + act.getPackageName()));
            act.startActivity(settings);
            android.widget.Toast.makeText(act, "Разрешите установку из этого источника и нажмите «Обновить» ещё раз",
                    android.widget.Toast.LENGTH_LONG).show();
            return;
        }
        Intent view = new Intent(Intent.ACTION_VIEW);
        view.setDataAndType(uri, "application/vnd.android.package-archive");
        view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        view.setClipData(ClipData.newRawUri("apk", uri));
        act.startActivity(view);
    }
}
