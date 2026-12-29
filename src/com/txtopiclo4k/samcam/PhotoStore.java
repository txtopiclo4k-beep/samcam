package com.txtopiclo4k.samcam;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class PhotoStore {
    private final Context ctx;
    private final File dir;
    private final SharedPreferences prefs;

    public PhotoStore(Context c) {
        ctx = c.getApplicationContext();
        File base = ctx.getExternalFilesDir(Environment.DIRECTORY_PICTURES);
        if (base == null) base = new File(ctx.getFilesDir(), "Pictures");
        dir = new File(base, "SamCam");
        if (!dir.exists()) dir.mkdirs();
        prefs = ctx.getSharedPreferences("photos", Context.MODE_PRIVATE);
    }

    public File dir() {
        return dir;
    }

    public List<File> list() {
        List<File> out = new ArrayList<>();
        File[] files = dir.listFiles();
        if (files != null) {
            for (File f : files) {
                if (!f.isFile()) continue;
                String n = f.getName().toLowerCase(Locale.US);
                if (n.endsWith(".jpg") || n.endsWith(".mp4")) out.add(f);
            }
        }
        Collections.sort(out, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return Long.compare(b.lastModified(), a.lastModified());
            }
        });
        return out;
    }

    public File newPhotoFile() {
        String name = "IMG_" + new SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(new Date()) + ".jpg";
        return new File(dir, name);
    }

    public File newVideoFile() {
        String name = "VID_" + new SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(new Date()) + ".mp4";
        return new File(dir, name);
    }

    public static boolean isVideo(File f) {
        return f != null && f.getName().toLowerCase(Locale.US).endsWith(".mp4");
    }

    public static String mimeOf(File f) {
        return isVideo(f) ? "video/mp4" : "image/jpeg";
    }

    public void saveBitmap(Bitmap bmp, File out, int quality) throws IOException {
        File parent = out.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        FileOutputStream fos = new FileOutputStream(out);
        try {
            if (!bmp.compress(Bitmap.CompressFormat.JPEG, quality, fos)) {
                throw new IOException("Ошибка сжатия JPEG");
            }
        } finally {
            try {
                fos.close();
            } catch (IOException ignored) {
            }
        }
    }

    private Uri buildGalleryUri(File f, boolean pending) {
        ContentResolver cr = ctx.getContentResolver();
        ContentValues cv = new ContentValues();
        boolean video = isVideo(f);
        cv.put(MediaStore.MediaColumns.DISPLAY_NAME, f.getName());
        cv.put(MediaStore.MediaColumns.MIME_TYPE, mimeOf(f));
        cv.put(MediaStore.MediaColumns.RELATIVE_PATH,
                (video ? Environment.DIRECTORY_MOVIES : Environment.DIRECTORY_PICTURES) + "/SamCam");
        cv.put(MediaStore.MediaColumns.DATE_ADDED, System.currentTimeMillis() / 1000);
        if (pending) cv.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri collection = video ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                : MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
        return cr.insert(collection, cv);
    }

    public Uri saveToGallery(File f) {
        ContentResolver cr = ctx.getContentResolver();
        Uri saved = getSavedUri(f);
        if (saved != null && canOpen(saved)) return saved;
        Uri uri = buildGalleryUri(f, true);
        if (uri == null) return null;
        InputStream in = null;
        OutputStream out = null;
        try {
            in = new FileInputStream(f);
            out = cr.openOutputStream(uri);
            if (out == null) throw new IOException("Нет потока");
            byte[] buf = new byte[65536];
            int r;
            while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
            out.flush();
            ContentValues done = new ContentValues();
            done.put(MediaStore.MediaColumns.IS_PENDING, 0);
            cr.update(uri, done, null, null);
            prefs.edit().putString("uri:" + f.getName(), uri.toString()).apply();
            return uri;
        } catch (Exception e) {
            try {
                cr.delete(uri, null, null);
            } catch (Exception ignored) {
            }
            return null;
        } finally {
            try {
                if (in != null) in.close();
            } catch (IOException ignored) {
            }
            try {
                if (out != null) out.close();
            } catch (IOException ignored) {
            }
        }
    }

    private boolean canOpen(Uri uri) {
        try {
            InputStream in = ctx.getContentResolver().openInputStream(uri);
            if (in != null) {
                in.close();
                return true;
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    public Uri getSavedUri(File f) {
        String s = prefs.getString("uri:" + f.getName(), null);
        if (s == null) return null;
        try {
            return Uri.parse(s);
        } catch (Exception e) {
            return null;
        }
    }

    public Uri ensureInGallery(File f) {
        Uri u = getSavedUri(f);
        if (u != null && canOpen(u)) return u;
        return saveToGallery(f);
    }

    public boolean isInGallery(File f) {
        Uri u = getSavedUri(f);
        return u != null && canOpen(u);
    }

    public void delete(File f) {
        Uri u = getSavedUri(f);
        if (u != null) {
            try {
                ctx.getContentResolver().delete(u, null, null);
            } catch (Exception ignored) {
            }
        }
        prefs.edit().remove("uri:" + f.getName()).apply();
        if (f.exists()) f.delete();
    }
}
