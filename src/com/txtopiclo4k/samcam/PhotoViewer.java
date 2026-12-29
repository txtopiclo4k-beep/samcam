package com.txtopiclo4k.samcam;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Handler;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.MediaController;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;

public class PhotoViewer {
    private final Activity act;
    private final PhotoStore store;
    private final ExecutorService bg;
    private final Handler main;
    private final Runnable onClosed;
    private final float d;

    private final FrameLayout overlay;
    private final ImageView imageView;
    private final VideoView videoView;
    private final TextView counter;
    private final LinearLayout topBar;
    private final LinearLayout bottomBar;

    private final List<File> photos = new ArrayList<>();
    private int index = 0;
    private boolean showing = false;
    private int loadToken = 0;
    private Bitmap currentBitmap;

    public PhotoViewer(Activity activity, FrameLayout root, PhotoStore photoStore,
                       ExecutorService executor, Handler mainHandler, Runnable onClosedCallback) {
        act = activity;
        store = photoStore;
        bg = executor;
        main = mainHandler;
        onClosed = onClosedCallback;
        d = act.getResources().getDisplayMetrics().density;

        overlay = new FrameLayout(act);
        overlay.setBackgroundColor(Color.BLACK);
        overlay.setClickable(true);
        overlay.setVisibility(View.GONE);
        FrameLayout.LayoutParams olp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT);
        root.addView(overlay, olp);

        imageView = new ImageView(act);
        imageView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        imageView.setBackgroundColor(Color.BLACK);
        overlay.addView(imageView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        videoView = new VideoView(act);
        videoView.setBackgroundColor(Color.BLACK);
        videoView.setVisibility(View.GONE);
        overlay.addView(videoView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        topBar = new LinearLayout(act);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        int pad = dp(14);
        topBar.setPadding(pad, dp(12), pad, pad);
        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        tlp.gravity = Gravity.TOP;
        overlay.addView(topBar, tlp);

        TextView back = pillButton("‹", 0x99141414, 0x33FFFFFF, 22f, dp(44), dp(44), true);
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                close();
            }
        });
        topBar.addView(back);

        topBar.addView(new View(act), new LinearLayout.LayoutParams(0, 1, 1f));

        counter = new TextView(act);
        counter.setTextColor(Color.WHITE);
        counter.setTextSize(14f);
        counter.setGravity(Gravity.CENTER);
        counter.setPadding(dp(14), dp(8), dp(14), dp(8));
        counter.setBackground(rounded(0x99141414, 0x33FFFFFF, dp(18)));
        topBar.addView(counter);

        bottomBar = new LinearLayout(act);
        bottomBar.setOrientation(LinearLayout.HORIZONTAL);
        bottomBar.setGravity(Gravity.CENTER);
        bottomBar.setPadding(pad, dp(10), pad, dp(22));
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        blp.gravity = Gravity.BOTTOM;
        overlay.addView(bottomBar, blp);

        TextView shareBtn = pillButton("Поделиться", 0xCC1A1D22, 0x33FFFFFF, 14f, 0, dp(44), false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(44));
        lp.setMargins(dp(4), 0, dp(4), 0);
        bottomBar.addView(shareBtn, lp);
        shareBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                shareCurrent();
            }
        });

        TextView saveBtn = pillButton("Сохранить", 0xFF4C9AFF, 0x00FFFFFF, 14f, 0, dp(44), false);
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(44));
        lp2.setMargins(dp(4), 0, dp(4), 0);
        bottomBar.addView(saveBtn, lp2);
        saveBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveCurrent();
            }
        });

        TextView delBtn = pillButton("Удалить", 0xCC1A1D22, 0x33FFFFFF, 14f, 0, dp(44), false);
        LinearLayout.LayoutParams lp3 = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(44));
        lp3.setMargins(dp(4), 0, dp(4), 0);
        bottomBar.addView(delBtn, lp3);
        delBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirmDelete();
            }
        });

        final GestureDetector gd = new GestureDetector(act, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                return true;
            }

            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                if (e1 == null || e2 == null) return false;
                float dx = e2.getX() - e1.getX();
                float dy = Math.abs(e2.getY() - e1.getY());
                if (Math.abs(dx) > d * 60 && Math.abs(dx) > dy && Math.abs(vx) > d * 120) {
                    if (dx < 0) next();
                    else prev();
                    return true;
                }
                return false;
            }

            @Override
            public boolean onSingleTapConfirmed(MotionEvent e) {
                toggleChrome();
                return true;
            }
        });
        View.OnTouchListener tl = new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                return gd.onTouchEvent(event);
            }
        };
        imageView.setOnTouchListener(tl);
        videoView.setOnTouchListener(tl);
    }

    private int dp(float v) {
        return (int) (v * d + 0.5f);
    }

    private GradientDrawable rounded(int fill, int stroke, int radius) {
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.RECTANGLE);
        gd.setColor(fill);
        gd.setCornerRadius(radius);
        gd.setStroke(Math.max(1, dp(1)), stroke);
        return gd;
    }

    private TextView pillButton(String text, int fill, int stroke, float textSp, int w, int h, boolean circle) {
        TextView tv = new TextView(act);
        tv.setText(text);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(textSp);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(14), 0, dp(14), 0);
        if (circle) {
            GradientDrawable gd = new GradientDrawable();
            gd.setShape(GradientDrawable.OVAL);
            gd.setColor(fill);
            gd.setStroke(Math.max(1, dp(1)), stroke);
            tv.setBackground(gd);
        } else {
            tv.setBackground(rounded(fill, stroke, dp(22)));
        }
        if (w > 0 || h > 0) {
            ViewGroup.LayoutParams lp = tv.getLayoutParams();
            if (lp == null) lp = new ViewGroup.LayoutParams(
                    w > 0 ? w : ViewGroup.LayoutParams.WRAP_CONTENT,
                    h > 0 ? h : ViewGroup.LayoutParams.WRAP_CONTENT);
            if (circle) {
                lp.width = w;
                lp.height = h;
            }
            tv.setLayoutParams(lp);
        }
        tv.setClickable(true);
        return tv;
    }

    public boolean isShowing() {
        return showing;
    }

    public void show(List<File> list, int idx) {
        photos.clear();
        photos.addAll(list);
        if (photos.isEmpty()) return;
        index = Math.max(0, Math.min(idx, photos.size() - 1));
        showing = true;
        overlay.animate().cancel();
        overlay.setVisibility(View.VISIBLE);
        overlay.setAlpha(0f);
        overlay.setScaleX(0.95f);
        overlay.setScaleY(0.95f);
        overlay.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(220).start();
        setChromeVisible(true);
        displayCurrent();
    }

    public void close() {
        if (!showing) return;
        showing = false;
        loadToken++;
        try {
            videoView.stopPlayback();
        } catch (Exception ignored) {
        }
        videoView.setVisibility(View.GONE);
        overlay.animate().cancel();
        overlay.animate().alpha(0f).scaleX(0.96f).scaleY(0.96f).setDuration(160)
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        if (!showing) {
                            overlay.setVisibility(View.GONE);
                            imageView.setImageDrawable(null);
                            if (currentBitmap != null) {
                                try {
                                    currentBitmap.recycle();
                                } catch (Exception ignored) {
                                }
                                currentBitmap = null;
                            }
                        }
                    }
                }).start();
        if (onClosed != null) onClosed.run();
    }

    private void setChromeVisible(boolean visible) {
        int v = visible ? View.VISIBLE : View.GONE;
        topBar.setVisibility(v);
        bottomBar.setVisibility(v);
    }

    private void toggleChrome() {
        boolean show = topBar.getVisibility() != View.VISIBLE;
        if (show) {
            topBar.setVisibility(View.VISIBLE);
            bottomBar.setVisibility(View.VISIBLE);
            topBar.setAlpha(0f);
            bottomBar.setAlpha(0f);
            topBar.animate().alpha(1f).setDuration(170).start();
            bottomBar.animate().alpha(1f).setDuration(170).start();
        } else {
            topBar.animate().alpha(0f).setDuration(150).withEndAction(new Runnable() {
                @Override
                public void run() {
                    if (!showing) return;
                    if (topBar.getAlpha() < 0.1f) topBar.setVisibility(View.GONE);
                }
            }).start();
            bottomBar.animate().alpha(0f).setDuration(150).withEndAction(new Runnable() {
                @Override
                public void run() {
                    if (!showing) return;
                    if (bottomBar.getAlpha() < 0.1f) bottomBar.setVisibility(View.GONE);
                }
            }).start();
        }
    }

    private void displayCurrent() {
        if (photos.isEmpty()) {
            close();
            return;
        }
        if (index < 0) index = 0;
        if (index >= photos.size()) index = photos.size() - 1;
        counter.setText((index + 1) + " / " + photos.size());
        File f = photos.get(index);
        if (PhotoStore.isVideo(f)) {
            showVideo(f);
        } else {
            stopVideo();
            loadCurrentImage(f);
        }
    }

    private void stopVideo() {
        try {
            videoView.stopPlayback();
        } catch (Exception ignored) {
        }
        videoView.setVisibility(View.GONE);
        imageView.setVisibility(View.VISIBLE);
    }

    private void showVideo(final File f) {
        loadToken++;
        imageView.setVisibility(View.GONE);
        videoView.setVisibility(View.VISIBLE);
        try {
            videoView.stopPlayback();
        } catch (Exception ignored) {
        }
        MediaController mc = new MediaController(act);
        mc.setAnchorView(videoView);
        videoView.setMediaController(mc);
        videoView.setVideoPath(f.getAbsolutePath());
        videoView.setOnPreparedListener(new android.media.MediaPlayer.OnPreparedListener() {
            @Override
            public void onPrepared(android.media.MediaPlayer mp) {
                mp.setLooping(false);
                videoView.start();
            }
        });
        videoView.setOnErrorListener(new android.media.MediaPlayer.OnErrorListener() {
            @Override
            public boolean onError(android.media.MediaPlayer mp, int what, int extra) {
                Toast.makeText(act, "Не удалось воспроизвести видео", Toast.LENGTH_SHORT).show();
                return true;
            }
        });
    }

    private void next() {
        if (index < photos.size() - 1) {
            index++;
            displayCurrent();
        }
    }

    private void prev() {
        if (index > 0) {
            index--;
            displayCurrent();
        }
    }

    private void loadCurrentImage(final File f) {
        final int token = ++loadToken;
        bg.execute(new Runnable() {
            @Override
            public void run() {
                Bitmap bmp = null;
                try {
                    BitmapFactory.Options bounds = new BitmapFactory.Options();
                    bounds.inJustDecodeBounds = true;
                    BitmapFactory.decodeFile(f.getAbsolutePath(), bounds);
                    int sample = 1;
                    int maxSide = Math.max(bounds.outWidth, bounds.outHeight);
                    while (maxSide / (sample * 2) >= 1400) sample *= 2;
                    BitmapFactory.Options opts = new BitmapFactory.Options();
                    opts.inSampleSize = sample;
                    opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
                    bmp = BitmapFactory.decodeFile(f.getAbsolutePath(), opts);
                } catch (Throwable ignored) {
                }
                final Bitmap result = bmp;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (token != loadToken || !showing) {
                            if (result != null) result.recycle();
                            return;
                        }
                        Bitmap old = currentBitmap;
                        currentBitmap = result;
                        if (result != null) imageView.setImageBitmap(result);
                        else imageView.setImageDrawable(null);
                        imageView.setVisibility(View.VISIBLE);
                        if (old != null && old != result) {
                            try {
                                old.recycle();
                            } catch (Exception ignored) {
                            }
                        }
                    }
                });
            }
        });
    }

    private void saveCurrent() {
        if (photos.isEmpty()) return;
        final File f = photos.get(index);
        if (store.isInGallery(f)) {
            Toast.makeText(act, "Уже сохранено в Галерею", Toast.LENGTH_SHORT).show();
            return;
        }
        bg.execute(new Runnable() {
            @Override
            public void run() {
                final Uri u = store.saveToGallery(f);
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        String kind = PhotoStore.isVideo(f) ? "видео" : "снимок";
                        Toast.makeText(act, u != null ? "Сохранено в Галерею · SamCam" : "Не удалось сохранить " + kind,
                                Toast.LENGTH_SHORT).show();
                    }
                });
            }
        });
    }

    private void shareCurrent() {
        if (photos.isEmpty()) return;
        final File f = photos.get(index);
        bg.execute(new Runnable() {
            @Override
            public void run() {
                final Uri u = store.ensureInGallery(f);
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (u == null) {
                            Toast.makeText(act, "Не удалось подготовить файл", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        try {
                            Intent send = new Intent(Intent.ACTION_SEND);
                            send.setType(PhotoStore.mimeOf(f));
                            send.putExtra(Intent.EXTRA_STREAM, u);
                            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                            act.startActivity(Intent.createChooser(send, "Поделиться"));
                        } catch (Exception e) {
                            Toast.makeText(act, "Нет приложений для отправки", Toast.LENGTH_SHORT).show();
                        }
                    }
                });
            }
        });
    }

    private void confirmDelete() {
        if (photos.isEmpty()) return;
        final File f = photos.get(index);
        boolean video = PhotoStore.isVideo(f);
        String msg = store.isInGallery(f)
                ? (video ? "Видео будет удалено из приложения и из Галереи." : "Снимок будет удалён из приложения и из Галереи.")
                : (video ? "Видео будет удалено из приложения." : "Снимок будет удалён из приложения.");
        new AlertDialog.Builder(act)
                .setTitle(video ? "Удалить видео?" : "Удалить снимок?")
                .setMessage(msg)
                .setPositiveButton("Удалить", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        doDelete(f);
                    }
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void doDelete(final File f) {
        final boolean wasVideo = PhotoStore.isVideo(f);
        if (wasVideo) stopVideo();
        bg.execute(new Runnable() {
            @Override
            public void run() {
                store.delete(f);
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        int i = photos.indexOf(f);
                        if (i >= 0) photos.remove(i);
                        if (photos.isEmpty()) {
                            close();
                        } else {
                            if (index >= photos.size()) index = photos.size() - 1;
                            displayCurrent();
                        }
                        Toast.makeText(act, wasVideo ? "Видео удалено" : "Удалено", Toast.LENGTH_SHORT).show();
                    }
                });
            }
        });
    }
}
