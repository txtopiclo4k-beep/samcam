package com.txtopiclo4k.samcam;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

public class ImageProcessor {

    public static float[] identity() {
        return new float[]{
                1, 0, 0, 0, 0,
                0, 1, 0, 0, 0,
                0, 0, 1, 0, 0,
                0, 0, 0, 1, 0
        };
    }

    public static float[] mul(float[] a, float[] b) {
        float[] r = new float[20];
        for (int i = 0; i < 4; i++) {
            for (int j = 0; j < 5; j++) {
                float s = (j == 4) ? a[i * 5 + 4] : 0f;
                for (int k = 0; k < 4; k++) {
                    s += a[i * 5 + k] * b[k * 5 + j];
                }
                r[i * 5 + j] = s;
            }
        }
        return r;
    }

    public static float[] buildMatrix(FilterSettings fs) {
        float[] m = identity();

        float t = fs.temperature / 100f;
        if (Math.abs(t) > 0.0001f) {
            float[] temp = identity();
            temp[4] = 0.11f * t;
            temp[9] = 0.015f * t;
            temp[14] = -0.11f * t;
            m = mul(temp, m);
        }

        float sat = 1f + fs.saturation / 100f;
        if (sat < 0f) sat = 0f;
        if (sat > 2.2f) sat = 2.2f;
        if (Math.abs(sat - 1f) > 0.0001f) {
            float lr = 0.213f, lg = 0.715f, lb = 0.072f;
            float[] s = identity();
            s[0] = lr + sat * (1f - lr);
            s[1] = lg - lg * sat;
            s[2] = lb - lb * sat;
            s[5] = lr - lr * sat;
            s[6] = lg + sat * (1f - lg);
            s[7] = lb - lb * sat;
            s[10] = lr - lr * sat;
            s[11] = lg - lg * sat;
            s[12] = lb + sat * (1f - lb);
            m = mul(s, m);
        }

        float con = 1f + 0.8f * fs.contrast / 100f;
        if (con < 0.2f) con = 0.2f;
        if (con > 1.9f) con = 1.9f;
        if (Math.abs(con - 1f) > 0.0001f) {
            float[] c = identity();
            c[0] = con;
            c[6] = con;
            c[12] = con;
            float off = 0.5f * (1f - con);
            c[4] = off;
            c[9] = off;
            c[14] = off;
            m = mul(c, m);
        }

        float br = fs.brightness / 100f;
        if (Math.abs(br) > 0.0001f) {
            float gain = 1f + 0.5f * br;
            float[] b = identity();
            b[0] = gain;
            b[6] = gain;
            b[12] = gain;
            b[4] = 0.07f * br;
            b[9] = 0.07f * br;
            b[14] = 0.07f * br;
            m = mul(b, m);
        }
        return m;
    }

    public static float sharpStrength(FilterSettings fs) {
        return fs.sharpness / 100f * 1.25f;
    }

    public static float detailStrength(FilterSettings fs) {
        return fs.detail / 100f * 1.1f;
    }

    private static float clamp(float v) {
        return v < 0f ? 0f : (v > 1f ? 1f : v);
    }

    private static int toByte(float v) {
        int i = (int) (v * 255f + 0.5f);
        return i < 0 ? 0 : (i > 255 ? 255 : i);
    }

    public static Bitmap applyEffects(Bitmap bmp, FilterSettings fs) {
        int w = bmp.getWidth();
        int h = bmp.getHeight();
        int n = w * h;
        int[] src = new int[n];
        bmp.getPixels(src, 0, w, 0, 0, w, h);

        float[] m = buildMatrix(fs);
        float ks = sharpStrength(fs);
        float kd = detailStrength(fs);
        boolean doSharp = Math.abs(ks) > 0.001f || Math.abs(kd) > 0.001f;
        int[] dst = doSharp ? new int[n] : src;

        for (int y = 0; y < h; y++) {
            int row = y * w;
            int rowU = (y > 0 ? y - 1 : 0) * w;
            int rowD = (y < h - 1 ? y + 1 : h - 1) * w;
            int rowU4 = (y > 3 ? y - 4 : 0) * w;
            int rowD4 = (y < h - 4 ? y + 4 : h - 1) * w;
            for (int x = 0; x < w; x++) {
                int p = src[row + x];
                float r = ((p >> 16) & 255) * (1f / 255f);
                float g = ((p >> 8) & 255) * (1f / 255f);
                float b = (p & 255) * (1f / 255f);

                if (doSharp) {
                    int xl = x > 0 ? x - 1 : 0;
                    int xr = x < w - 1 ? x + 1 : w - 1;
                    int xl4 = x > 3 ? x - 4 : 0;
                    int xr4 = x < w - 4 ? x + 4 : w - 1;

                    float n1r = (((src[row + xl] >> 16) & 255) + ((src[row + xr] >> 16) & 255)
                            + ((src[rowU + x] >> 16) & 255) + ((src[rowD + x] >> 16) & 255)) * (0.25f / 255f);
                    float n1g = (((src[row + xl] >> 8) & 255) + ((src[row + xr] >> 8) & 255)
                            + ((src[rowU + x] >> 8) & 255) + ((src[rowD + x] >> 8) & 255)) * (0.25f / 255f);
                    float n1b = ((src[row + xl] & 255) + (src[row + xr] & 255)
                            + (src[rowU + x] & 255) + (src[rowD + x] & 255)) * (0.25f / 255f);

                    float n4r = (((src[row + xl4] >> 16) & 255) + ((src[row + xr4] >> 16) & 255)
                            + ((src[rowU4 + x] >> 16) & 255) + ((src[rowD4 + x] >> 16) & 255)) * (0.25f / 255f);
                    float n4g = (((src[row + xl4] >> 8) & 255) + ((src[row + xr4] >> 8) & 255)
                            + ((src[rowU4 + x] >> 8) & 255) + ((src[rowD4 + x] >> 8) & 255)) * (0.25f / 255f);
                    float n4b = ((src[row + xl4] & 255) + (src[row + xr4] & 255)
                            + (src[rowU4 + x] & 255) + (src[rowD4 + x] & 255)) * (0.25f / 255f);

                    r = clamp(r + ks * (r - n1r) + kd * (r - n4r));
                    g = clamp(g + ks * (g - n1g) + kd * (g - n4g));
                    b = clamp(b + ks * (b - n1b) + kd * (b - n4b));
                }

                float R = m[0] * r + m[1] * g + m[2] * b + m[3] + m[4];
                float G = m[5] * r + m[6] * g + m[7] * b + m[8] + m[9];
                float B = m[10] * r + m[11] * g + m[12] * b + m[13] + m[14];
                int o = 0xFF000000 | (toByte(R) << 16) | (toByte(G) << 8) | toByte(B);
                dst[row + x] = o;
            }
        }

        if (doSharp) {
            bmp.setPixels(dst, 0, w, 0, 0, w, h);
        }
        return bmp;
    }

    private static int readExifOrientation(byte[] jpeg) {
        try {
            ExifInterface exif = new ExifInterface(new ByteArrayInputStream(jpeg));
            int o = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            if (o < 1 || o > 8) return 1;
            return o;
        } catch (Throwable t) {
            return 1;
        }
    }

    private static Bitmap transform(Bitmap bmp, Matrix mx) {
        Bitmap t = Bitmap.createBitmap(bmp, 0, 0, bmp.getWidth(), bmp.getHeight(), mx, true);
        if (t != bmp) {
            bmp.recycle();
            return t;
        }
        return bmp;
    }

    public static Bitmap processJpeg(byte[] jpeg, int rotateCw, boolean mirror, float extraZoom,
                                     float targetAspect, FilterSettings fs) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, bounds);
        int sample = 1;
        long area = (long) bounds.outWidth * bounds.outHeight;
        while (area / ((long) sample * sample) > 16000000L) {
            sample *= 2;
        }
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap bmp = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, opts);
        if (bmp == null) throw new IllegalStateException("Не удалось декодировать снимок");

        int exif = readExifOrientation(jpeg);
        Matrix mx = new Matrix();
        if (exif == 1) {
            int rot = ((rotateCw % 360) + 360) % 360;
            if (rot != 0) mx.postRotate(rot);
            if (mirror) mx.postScale(-1f, 1f);
        } else {
            switch (exif) {
                case 2:
                    mx.setScale(-1f, 1f);
                    break;
                case 3:
                    mx.setRotate(180f);
                    break;
                case 4:
                    mx.setScale(1f, -1f);
                    break;
                case 5:
                    mx.setRotate(90f);
                    mx.postScale(-1f, 1f);
                    break;
                case 6:
                    mx.setRotate(90f);
                    break;
                case 7:
                    mx.setRotate(270f);
                    mx.postScale(-1f, 1f);
                    break;
                case 8:
                    mx.setRotate(270f);
                    break;
                default:
                    break;
            }
            boolean exifFlipped = exif == 2 || exif == 4 || exif == 5 || exif == 7;
            if (mirror && !exifFlipped) mx.postScale(-1f, 1f);
        }
        if (!mx.isIdentity()) bmp = transform(bmp, mx);

        if (targetAspect > 0.05f) {
            int w = bmp.getWidth();
            int h = bmp.getHeight();
            float cur = w / (float) h;
            if (Math.abs(cur - targetAspect) > 0.01f) {
                int cw, ch;
                if (cur > targetAspect) {
                    ch = h;
                    cw = Math.max(16, Math.round(h * targetAspect));
                } else {
                    cw = w;
                    ch = Math.max(16, Math.round(w / targetAspect));
                }
                int x0 = (w - cw) / 2;
                int y0 = (h - ch) / 2;
                Bitmap crop = Bitmap.createBitmap(bmp, x0, y0, cw, ch);
                if (crop != bmp) bmp.recycle();
                bmp = crop;
            }
        }

        if (extraZoom > 1.02f) {
            int w = bmp.getWidth();
            int h = bmp.getHeight();
            int cw = Math.max(16, Math.round(w / extraZoom));
            int ch = Math.max(16, Math.round(h / extraZoom));
            int x0 = (w - cw) / 2;
            int y0 = (h - ch) / 2;
            Bitmap crop = Bitmap.createBitmap(bmp, x0, y0, cw, ch);
            Bitmap scaled = Bitmap.createScaledBitmap(crop, w, h, true);
            if (scaled != crop) crop.recycle();
            if (scaled != bmp) bmp.recycle();
            bmp = scaled;
        }

        return applyEffects(bmp, fs);
    }

    public static void saveJpeg(Bitmap bmp, File out, int quality) throws IOException {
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
}
