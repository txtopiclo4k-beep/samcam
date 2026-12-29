package com.txtopiclo4k.samcam;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.SurfaceTexture;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.opengl.GLSurfaceView;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final int REQ_CAMERA = 1001;
    private static final int FLASH_OFF = 0;
    private static final int FLASH_AUTO = 1;
    private static final int FLASH_ON = 2;
    private static final int WHITE = Color.WHITE;
    private static final int ACCENT = 0xFF4C9AFF;
    private static final int GLASS = 0x99141418;
    private static final int STROKE = 0x33FFFFFF;

    private final Handler main = new Handler(Looper.getMainLooper());
    private ExecutorService bg;
    private SharedPreferences prefs;
    private PhotoStore store;
    private PhotoViewer viewer;
    private float density;

    private FrameLayout root;
    private GLSurfaceView glView;
    private PreviewRenderer renderer;
    private CameraController cam;

    private GridOverlay gridView;
    private ZoomBar zoomBar;
    private ShutterButton shutter;
    private ImageView thumbBtn;
    private TextView flashChip;
    private TextView timerChip;
    private TextView processingView;
    private TextView countdownView;
    private TextView toastView;
    private TextView tvTimer;
    private View flashScreen;
    private FrameLayout scrim;
    private LinearLayout adjustPanel;
    private LinearLayout settingsPanel;
    private LinearLayout filterStripContainer;
    private Switch swGrid;
    private Switch swMirror;
    private Switch swSave;

    private final SeekBar[] sliders = new SeekBar[6];
    private final TextView[] sliderValues = new TextView[6];
    private final List<View> chipCircles = new ArrayList<>();
    private final List<ZoomPreset> zoomPresets = new ArrayList<>();

    private boolean settingSliders = false;
    private boolean hasPermission = false;
    private boolean isFront = false;
    private float currentZoom = 1f;
    private float deviceMinZoom = 1f;
    private float deviceMaxZoom = 1f;
    private CameraController.CameraInfo cameraInfo;
    private int flashMode = FLASH_OFF;
    private boolean mirrorFront = true;
    private boolean gridOn = false;
    private int timerSeconds = 0;
    private boolean saveGallery = true;
    private boolean busy = false;
    private boolean cameraRunning = false;
    private boolean counting = false;
    private int countdownLeft = 0;
    private Runnable toastHide;

    private final FilterSettings current = new FilterSettings();
    private final List<FilterSettings> builtIns = FilterPresets.builtIn();
    private final List<FilterSettings> customs = new ArrayList<>();
    private final List<FilterSettings> allFilters = new ArrayList<>();

    private FilterSettings pendingSettings;
    private float pendingZoom = 1f;
    private boolean pendingFront = false;
    private boolean pendingMirror = true;
    private int pendingRotation = 90;

    private static class ZoomPreset {
        float zoom;
        TextView view;

        ZoomPreset(float z, TextView v) {
            zoom = z;
            view = v;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        density = getResources().getDisplayMetrics().density;
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(0x99000000);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        prefs = getSharedPreferences("samcam", MODE_PRIVATE);
        store = new PhotoStore(this);
        bg = Executors.newSingleThreadExecutor();
        loadPrefs();
        hasPermission = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;

        buildUi();
        setupCamera();
        updateFlashUi(false);
        updateTimerUi();
        syncSlidersFromCurrent();
        applyFilterLive();
        updateThumbnail();

        if (!hasPermission) requestCameraPermission();
    }

    private void loadPrefs() {
        gridOn = prefs.getBoolean("grid", false);
        mirrorFront = prefs.getBoolean("mirror", true);
        saveGallery = prefs.getBoolean("save_gallery", true);
        timerSeconds = prefs.getInt("timer", 0);
        customs.clear();
        customs.addAll(FilterPresets.decode(prefs.getString("custom_filters", "")));
        current.copyFrom(builtIns.get(0));
    }

    private int dp(float v) {
        return (int) (v * density + 0.5f);
    }

    private GradientDrawable rectDrawable(int fill, int stroke, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setColor(fill);
        g.setCornerRadius(dp(radiusDp));
        if (stroke != 0) g.setStroke(Math.max(1, dp(1)), stroke);
        return g;
    }

    private GradientDrawable circleDrawable(int fill, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(fill);
        if (stroke != 0) g.setStroke(Math.max(1, dp(1)), stroke);
        return g;
    }

    private TextView makePill(String text, int fill, int stroke, float textSp, int padH, int padV) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(WHITE);
        tv.setTextSize(textSp);
        tv.setGravity(Gravity.CENTER);
        tv.setIncludeFontPadding(false);
        tv.setPadding(dp(padH), dp(padV), dp(padH), dp(padV));
        tv.setBackground(rectDrawable(fill, stroke, 24));
        tv.setClickable(true);
        return tv;
    }

    private TextView makeCircle(String glyph, int sizeDp, float textSp) {
        TextView tv = new TextView(this);
        tv.setText(glyph);
        tv.setTextColor(WHITE);
        tv.setTextSize(textSp);
        tv.setGravity(Gravity.CENTER);
        tv.setIncludeFontPadding(false);
        tv.setBackground(circleDrawable(GLASS, STROKE));
        tv.setClickable(true);
        tv.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        return tv;
    }

    private LinearLayout.LayoutParams llp(int w, int h, float weight) {
        return new LinearLayout.LayoutParams(w, h, weight);
    }

    private LinearLayout.LayoutParams llp(int w, int h) {
        return new LinearLayout.LayoutParams(w, h);
    }

    private LinearLayout.LayoutParams llpMargins(int w, int h, float weight, int l, int t, int r, int b) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, h, weight);
        lp.setMargins(dp(l), dp(t), dp(r), dp(b));
        return lp;
    }

    private void buildUi() {
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        setContentView(root);

        glView = new GLSurfaceView(this);
        glView.setEGLContextClientVersion(2);
        glView.setEGLConfigChooser(8, 8, 8, 8, 16, 0);
        glView.setPreserveEGLContextOnPause(true);
        renderer = new PreviewRenderer(new PreviewRenderer.Listener() {
            @Override
            public void onPreviewSurface(SurfaceTexture st) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        onPreviewSurfaceReady();
                    }
                });
            }
        });
        renderer.setView(glView);
        glView.setRenderer(renderer);
        glView.setRenderMode(GLSurfaceView.RENDERMODE_WHEN_DIRTY);
        root.addView(glView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        gridView = new GridOverlay(this);
        gridView.setShow(gridOn);
        root.addView(gridView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        buildTopBar();
        buildBottomControls();

        processingView = makePill("Обработка…", 0xCC101318, 0x55FFFFFF, 14f, 18, 10);
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        plp.gravity = Gravity.CENTER;
        processingView.setVisibility(View.GONE);
        root.addView(processingView, plp);

        countdownView = new TextView(this);
        countdownView.setTextColor(WHITE);
        countdownView.setTextSize(96f);
        countdownView.setGravity(Gravity.CENTER);
        countdownView.setShadowLayer(dp(14), 0, dp(3), 0xAA000000);
        countdownView.setVisibility(View.GONE);
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        clp.gravity = Gravity.CENTER;
        root.addView(countdownView, clp);

        toastView = makePill("", 0xCC101318, 0x44FFFFFF, 13f, 16, 8);
        FrameLayout.LayoutParams tolp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        tolp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        tolp.topMargin = dp(66);
        toastView.setVisibility(View.GONE);
        root.addView(toastView, tolp);

        flashScreen = new View(this);
        flashScreen.setBackgroundColor(Color.WHITE);
        flashScreen.setAlpha(0f);
        flashScreen.setVisibility(View.GONE);
        root.addView(flashScreen, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        scrim = new FrameLayout(this);
        scrim.setBackgroundColor(0x88000000);
        scrim.setClickable(true);
        scrim.setVisibility(View.GONE);
        scrim.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closePanels();
            }
        });
        root.addView(scrim, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        adjustPanel = buildAdjustPanel();
        addPanel(adjustPanel);
        settingsPanel = buildSettingsPanel();
        addPanel(settingsPanel);

        viewer = new PhotoViewer(this, root, store, bg, main, new Runnable() {
            @Override
            public void run() {
                updateThumbnail();
            }
        });
    }

    private void addPanel(LinearLayout panel) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        lp.setMargins(dp(10), 0, dp(10), dp(12));
        panel.setVisibility(View.GONE);
        root.addView(panel, lp);
    }

    private void buildTopBar() {
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(14), dp(10), dp(14), 0);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.TOP;
        root.addView(topBar, lp);

        flashChip = makePill("⚡ Выкл", GLASS, STROKE, 13f, 14, 8);
        flashChip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                flashMode = (flashMode + 1) % 3;
                updateFlashUi(true);
                if (cam != null) cam.setFlashMode(flashMode);
            }
        });
        topBar.addView(flashChip);

        timerChip = makePill("⏱ 3 с", 0xCC2F6FD0, 0x00000000, 13f, 12, 8);
        timerChip.setVisibility(View.GONE);
        topBar.addView(timerChip, llpMargins(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT,
                0f, 8, 0, 0, 0));

        topBar.addView(new View(this), llp(0, 1, 1f));

        TextView settingsBtn = makeCircle("⚙", 44, 20f);
        settingsBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showPanel(settingsPanel);
            }
        });
        topBar.addView(settingsBtn);
    }

    private void buildBottomControls() {
        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setGravity(Gravity.CENTER_HORIZONTAL);
        bottom.setPadding(dp(8), 0, dp(8), dp(14));
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        blp.gravity = Gravity.BOTTOM;
        root.addView(bottom, blp);

        LinearLayout presetRow = new LinearLayout(this);
        presetRow.setOrientation(LinearLayout.HORIZONTAL);
        presetRow.setGravity(Gravity.CENTER);
        float[] zooms = {1f, 2f, 3f, 10f, 30f, 50f};
        for (float z : zooms) {
            TextView b = makeCircle(ZoomBar.formatZoom(z), 42, 12f);
            b.setTypeface(null, Typeface.BOLD);
            final float fz = z;
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    setZoom(fz, true);
                }
            });
            presetRow.addView(b, llpMargins(dp(42), dp(42), 0f, 4, 0, 4, 2));
            zoomPresets.add(new ZoomPreset(z, b));
        }
        bottom.addView(presetRow);

        zoomBar = new ZoomBar(this);
        zoomBar.setListener(new ZoomBar.Listener() {
            @Override
            public void onZoom(float zoom, boolean fromUser) {
                if (fromUser) {
                    currentZoom = ZoomBar.clamp(zoom);
                    applyZoom();
                }
            }
        });
        bottom.addView(zoomBar, llpMargins(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(58), 0f, 14, 0, 14, 0));

        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setFillViewport(false);
        filterStripContainer = new LinearLayout(this);
        filterStripContainer.setOrientation(LinearLayout.HORIZONTAL);
        filterStripContainer.setGravity(Gravity.CENTER_VERTICAL);
        filterStripContainer.setPadding(dp(8), dp(2), dp(8), dp(2));
        hsv.addView(filterStripContainer);
        bottom.addView(hsv, llpMargins(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT,
                0f, 0, 4, 0, 0));
        rebuildFilterChips();

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER_VERTICAL);

        FrameLayout leftWrap = new FrameLayout(this);
        actions.addView(leftWrap, llp(0, dp(84), 1f));

        TextView flip = makeCircle("⇄", 46, 20f);
        FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(dp(46), dp(46));
        flp.gravity = Gravity.START | Gravity.CENTER_VERTICAL;
        flp.leftMargin = dp(10);
        leftWrap.addView(flip, flp);
        flip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                switchCamera();
            }
        });

        shutter = new ShutterButton(this);
        actions.addView(shutter, llp(dp(84), dp(84)));
        shutter.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onShutter();
            }
        });

        FrameLayout rightWrap = new FrameLayout(this);
        actions.addView(rightWrap, llp(0, dp(84), 1f));

        TextView tune = makeCircle("≡", 46, 22f);
        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(dp(46), dp(46));
        tlp.gravity = Gravity.START | Gravity.CENTER_VERTICAL;
        tlp.leftMargin = dp(6);
        rightWrap.addView(tune, tlp);
        tune.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openAdjustPanel();
            }
        });

        thumbBtn = new ImageView(this);
        thumbBtn.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumbBtn.setBackground(circleDrawable(GLASS, 0x55FFFFFF));
        thumbBtn.setClipToOutline(true);
        thumbBtn.setOutlineProvider(ViewOutlineProvider.BACKGROUND);
        FrameLayout.LayoutParams thlp = new FrameLayout.LayoutParams(dp(52), dp(52));
        thlp.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
        thlp.rightMargin = dp(8);
        rightWrap.addView(thumbBtn, thlp);
        thumbBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openViewerFromThumb();
            }
        });

        bottom.addView(actions, llpMargins(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(84), 0f, 0, 2, 0, 0));
    }

    private void rebuildFilterChips() {
        if (filterStripContainer == null) return;
        allFilters.clear();
        allFilters.addAll(builtIns);
        allFilters.addAll(customs);
        filterStripContainer.removeAllViews();
        chipCircles.clear();

        for (final FilterSettings f : allFilters) {
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.HORIZONTAL);
            item.setGravity(Gravity.CENTER_HORIZONTAL);
            LinearLayout inner = new LinearLayout(this);
            inner.setOrientation(LinearLayout.VERTICAL);
            inner.setGravity(Gravity.CENTER_HORIZONTAL);

            TextView sw = new TextView(this);
            GradientDrawable g = new GradientDrawable(
                    GradientDrawable.Orientation.LEFT_RIGHT, new int[]{f.colorA, f.colorB});
            g.setShape(GradientDrawable.OVAL);
            g.setStroke(dp(2), 0x66FFFFFF);
            sw.setBackground(g);
            inner.addView(sw, llp(dp(52), dp(52), 0f));

            TextView name = new TextView(this);
            name.setText(f.name);
            name.setTextColor(0xE6FFFFFF);
            name.setTextSize(10.5f);
            name.setGravity(Gravity.CENTER);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            name.setPadding(dp(2), dp(3), dp(2), 0);
            inner.addView(name, llp(dp(62), LinearLayout.LayoutParams.WRAP_CONTENT, 0f));

            item.addView(inner);
            item.setClickable(true);
            item.setPadding(dp(3), 0, dp(3), 0);
            item.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    selectFilter(f);
                }
            });
            if (f.custom) {
                item.setOnLongClickListener(new View.OnLongClickListener() {
                    @Override
                    public boolean onLongClick(View v) {
                        confirmDeleteFilter(f);
                        return true;
                    }
                });
            }
            filterStripContainer.addView(item);
            chipCircles.add(sw);
        }

        LinearLayout addItem = new LinearLayout(this);
        addItem.setOrientation(LinearLayout.HORIZONTAL);
        addItem.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout inner = new LinearLayout(this);
        inner.setOrientation(LinearLayout.VERTICAL);
        inner.setGravity(Gravity.CENTER_HORIZONTAL);

        TextView plus = new TextView(this);
        plus.setText("＋");
        plus.setTextColor(WHITE);
        plus.setTextSize(22f);
        plus.setGravity(Gravity.CENTER);
        plus.setIncludeFontPadding(false);
        plus.setBackground(circleDrawable(GLASS, 0x66FFFFFF));
        inner.addView(plus, llp(dp(52), dp(52), 0f));

        TextView plusLabel = new TextView(this);
        plusLabel.setText("Свой");
        plusLabel.setTextColor(0xE6FFFFFF);
        plusLabel.setTextSize(10.5f);
        plusLabel.setGravity(Gravity.CENTER);
        plusLabel.setPadding(dp(2), dp(3), dp(2), 0);
        inner.addView(plusLabel, llp(dp(62), LinearLayout.LayoutParams.WRAP_CONTENT, 0f));

        addItem.addView(inner);
        addItem.setClickable(true);
        addItem.setPadding(dp(3), 0, dp(3), 0);
        addItem.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openAdjustPanel();
            }
        });
        filterStripContainer.addView(addItem);

        refreshChipSelection();
    }

    private void refreshChipSelection() {
        for (int i = 0; i < chipCircles.size() && i < allFilters.size(); i++) {
            FilterSettings f = allFilters.get(i);
            boolean sel = f.name.equals(current.name) && f.sameParams(current);
            View c = chipCircles.get(i);
            if (c.getBackground() instanceof GradientDrawable) {
                GradientDrawable g = (GradientDrawable) c.getBackground();
                g.setStroke(dp(sel ? 3 : 2), sel ? WHITE : 0x66FFFFFF);
            }
            c.setScaleX(sel ? 1.08f : 1f);
            c.setScaleY(sel ? 1.08f : 1f);
        }
    }

    private void selectFilter(FilterSettings f) {
        current.copyFrom(f);
        syncSlidersFromCurrent();
        applyFilterLive();
        refreshChipSelection();
    }

    private void confirmDeleteFilter(final FilterSettings f) {
        new AlertDialog.Builder(this)
                .setTitle("Удалить фильтр «" + f.name + "»?")
                .setPositiveButton("Удалить", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        for (int i = customs.size() - 1; i >= 0; i--) {
                            if (customs.get(i).name.equals(f.name)) customs.remove(i);
                        }
                        saveCustoms();
                        if (current.name.equals(f.name)) {
                            current.copyFrom(builtIns.get(0));
                            syncSlidersFromCurrent();
                            applyFilterLive();
                        }
                        rebuildFilterChips();
                        showToastMsg("Фильтр удалён");
                    }
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void saveCustoms() {
        prefs.edit().putString("custom_filters", FilterPresets.encode(customs)).apply();
    }

    private void showSaveFilterDialog() {
        final EditText et = new EditText(this);
        et.setInputType(InputType.TYPE_CLASS_TEXT);
        et.setSingleLine(true);
        et.setHint("Название фильтра");
        et.setTextColor(WHITE);
        et.setHintTextColor(0x80FFFFFF);
        if (current.custom) et.setText(current.name);
        int pad = dp(16);
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(pad, dp(6), pad, 0);
        wrap.addView(et, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));

        new AlertDialog.Builder(this)
                .setTitle("Сохранить свой фильтр")
                .setView(wrap)
                .setPositiveButton("Сохранить", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String nm = et.getText().toString().trim();
                        if (nm.isEmpty()) nm = "Мой фильтр";
                        FilterSettings nf = current.copy();
                        nf.name = nm;
                        nf.custom = true;
                        nf.colorA = 0xFF9B7BFF;
                        nf.colorB = 0xFF4B2E9E;
                        boolean replaced = false;
                        for (int i = 0; i < customs.size(); i++) {
                            if (customs.get(i).name.equalsIgnoreCase(nm)) {
                                customs.set(i, nf);
                                replaced = true;
                                break;
                            }
                        }
                        if (!replaced) customs.add(nf);
                        saveCustoms();
                        current.copyFrom(nf);
                        rebuildFilterChips();
                        refreshChipSelection();
                        showToastMsg(replaced ? "Фильтр обновлён" : "Фильтр сохранён");
                    }
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private LinearLayout buildAdjustPanel() {
        LinearLayout p = new LinearLayout(this);
        p.setOrientation(LinearLayout.VERTICAL);
        p.setPadding(dp(18), dp(18), dp(18), dp(18));
        p.setBackground(rectDrawable(0xF014161A, STROKE, 26));
        p.setClickable(true);

        TextView title = new TextView(this);
        title.setText("Настройки изображения");
        title.setTextColor(WHITE);
        title.setTextSize(17f);
        title.setTypeface(null, Typeface.BOLD);
        title.setPadding(0, 0, 0, dp(8));
        p.addView(title);

        final String[] labels = {"Яркость", "Контраст", "Насыщенность", "Резкость", "Детализация", "Теплота"};
        for (int i = 0; i < labels.length; i++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);

            TextView lab = new TextView(this);
            lab.setText(labels[i]);
            lab.setTextColor(0xE6FFFFFF);
            lab.setTextSize(13f);
            row.addView(lab, llp(dp(102), LinearLayout.LayoutParams.WRAP_CONTENT, 0f));

            final SeekBar sb = new SeekBar(this);
            sb.setMax(200);
            sb.setProgress(100);
            sb.setPadding(0, 0, 0, 0);
            row.addView(sb, llp(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            final TextView val = new TextView(this);
            val.setText("0");
            val.setTextColor(0xB3FFFFFF);
            val.setTextSize(12f);
            val.setGravity(Gravity.END);
            row.addView(val, llp(dp(42), LinearLayout.LayoutParams.WRAP_CONTENT, 0f));

            final int idx = i;
            sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                    if (settingSliders) return;
                    int v = progress - 100;
                    val.setText(v > 0 ? "+" + v : String.valueOf(v));
                    setField(idx, v);
                    applyFilterLive();
                    refreshChipSelection();
                }

                @Override
                public void onStartTrackingTouch(SeekBar seekBar) {
                }

                @Override
                public void onStopTrackingTouch(SeekBar seekBar) {
                }
            });

            sliders[i] = sb;
            sliderValues[i] = val;
            p.addView(row, llpMargins(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT,
                    0f, 0, 2, 0, 2));
        }

        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setGravity(Gravity.CENTER_VERTICAL);

        TextView reset = makePill("Сброс", GLASS, STROKE, 13f, 14, 9);
        reset.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                current.copyFrom(builtIns.get(0));
                syncSlidersFromCurrent();
                applyFilterLive();
                refreshChipSelection();
            }
        });
        btns.addView(reset);

        TextView save = makePill("Сохранить фильтр", ACCENT, 0, 13f, 14, 9);
        save.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showSaveFilterDialog();
            }
        });
        btns.addView(save, llpMargins(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT,
                1f, 8, 0, 8, 0));

        TextView done = makePill("Готово", GLASS, STROKE, 13f, 14, 9);
        done.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closePanels();
            }
        });
        btns.addView(done);

        p.addView(btns, llpMargins(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT,
                0f, 0, 8, 0, 0));
        return p;
    }

    private LinearLayout buildSettingsPanel() {
        LinearLayout p = new LinearLayout(this);
        p.setOrientation(LinearLayout.VERTICAL);
        p.setPadding(dp(18), dp(18), dp(18), dp(18));
        p.setBackground(rectDrawable(0xF014161A, STROKE, 26));
        p.setClickable(true);

        TextView title = new TextView(this);
        title.setText("Настройки съёмки");
        title.setTextColor(WHITE);
        title.setTextSize(17f);
        title.setTypeface(null, Typeface.BOLD);
        title.setPadding(0, 0, 0, dp(10));
        p.addView(title);

        swGrid = new Switch(this);
        swGrid.setChecked(gridOn);
        swGrid.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton buttonView, boolean isChecked) {
                gridOn = isChecked;
                gridView.setShow(isChecked);
                prefs.edit().putBoolean("grid", isChecked).apply();
            }
        });
        p.addView(buildSettingRow("Сетка 3×3", swGrid));

        tvTimer = makePill("Выкл", GLASS, STROKE, 13f, 14, 7);
        tvTimer.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                cycleTimer();
            }
        });
        LinearLayout timerRow = buildSettingRow("Таймер", tvTimer);
        timerRow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                cycleTimer();
            }
        });
        p.addView(timerRow, llpMargins(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT,
                0f, 0, 4, 0, 4));

        swMirror = new Switch(this);
        swMirror.setChecked(mirrorFront);
        swMirror.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton buttonView, boolean isChecked) {
                mirrorFront = isChecked;
                prefs.edit().putBoolean("mirror", isChecked).apply();
                if (cameraInfo != null) {
                    renderer.setCameraTransform(cameraInfo.sensorOrientation,
                            isFront && mirrorFront, cameraInfo.previewWidth, cameraInfo.previewHeight);
                    glView.requestRender();
                }
            }
        });
        p.addView(buildSettingRow("Зеркалить фронтальную", swMirror));

        swSave = new Switch(this);
        swSave.setChecked(saveGallery);
        swSave.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton buttonView, boolean isChecked) {
                saveGallery = isChecked;
                prefs.edit().putBoolean("save_gallery", isChecked).apply();
            }
        });
        p.addView(buildSettingRow("Сохранять в Галерею", swSave));

        TextView hint = new TextView(this);
        hint.setText("Снимки хранятся в приложении. Кнопка «Сохранить» в просмотрщике копирует снимок в Галерею.");
        hint.setTextColor(0x99FFFFFF);
        hint.setTextSize(12f);
        hint.setPadding(0, dp(8), 0, dp(10));
        p.addView(hint);

        TextView done = makePill("Готово", ACCENT, 0, 14f, 24, 10);
        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setGravity(Gravity.CENTER);
        buttons.addView(done);
        done.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closePanels();
            }
        });
        p.addView(buttons, llp(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0f));

        updateTimerUi();
        return p;
    }

    private LinearLayout buildSettingRow(String label, View control) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(6), 0, dp(6));
        row.setClickable(true);
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(0xE6FFFFFF);
        t.setTextSize(15f);
        row.addView(t, llp(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(control);
        return row;
    }

    private void cycleTimer() {
        timerSeconds = timerSeconds == 0 ? 3 : (timerSeconds == 3 ? 10 : 0);
        prefs.edit().putInt("timer", timerSeconds).apply();
        updateTimerUi();
    }

    private void updateTimerUi() {
        if (timerChip != null) {
            if (timerSeconds > 0) {
                timerChip.setText("⏱ " + timerSeconds + " с");
                timerChip.setVisibility(View.VISIBLE);
            } else {
                timerChip.setVisibility(View.GONE);
            }
        }
        if (tvTimer != null) tvTimer.setText(timerSeconds == 0 ? "Выкл" : timerSeconds + " с");
    }

    private void updateFlashUi(boolean announce) {
        if (flashChip == null) return;
        String label;
        if (flashMode == FLASH_OFF) label = "⚡ Выкл";
        else if (flashMode == FLASH_AUTO) label = "⚡ Авто";
        else label = "⚡ Вкл";
        flashChip.setText(label);
        flashChip.setBackground(rectDrawable(flashMode == FLASH_OFF ? GLASS : 0xCC2F6FD0, STROKE, 24));
        if (announce) showToastMsg("Вспышка: " + (flashMode == FLASH_OFF ? "выкл" : flashMode == FLASH_AUTO ? "авто" : "вкл"));
    }

    private void showPanel(LinearLayout panel) {
        scrim.setVisibility(View.VISIBLE);
        adjustPanel.setVisibility(panel == adjustPanel ? View.VISIBLE : View.GONE);
        settingsPanel.setVisibility(panel == settingsPanel ? View.VISIBLE : View.GONE);
        panel.setTranslationY(dp(24));
        panel.animate().translationY(0f).setDuration(180).start();
    }

    private void openAdjustPanel() {
        showPanel(adjustPanel);
        syncSlidersFromCurrent();
        refreshChipSelection();
    }

    private void closePanels() {
        scrim.setVisibility(View.GONE);
        adjustPanel.setVisibility(View.GONE);
        settingsPanel.setVisibility(View.GONE);
    }

    private void setField(int idx, int v) {
        switch (idx) {
            case 0:
                current.brightness = v;
                break;
            case 1:
                current.contrast = v;
                break;
            case 2:
                current.saturation = v;
                break;
            case 3:
                current.sharpness = v;
                break;
            case 4:
                current.detail = v;
                break;
            case 5:
                current.temperature = v;
                break;
        }
    }

    private int getField(int idx) {
        switch (idx) {
            case 0:
                return current.brightness;
            case 1:
                return current.contrast;
            case 2:
                return current.saturation;
            case 3:
                return current.sharpness;
            case 4:
                return current.detail;
            default:
                return current.temperature;
        }
    }

    private void syncSlidersFromCurrent() {
        if (sliders[0] == null) return;
        settingSliders = true;
        for (int i = 0; i < sliders.length; i++) {
            int v = getField(i);
            sliders[i].setProgress(v + 100);
            sliderValues[i].setText(v > 0 ? "+" + v : String.valueOf(v));
        }
        settingSliders = false;
    }

    private void applyFilterLive() {
        if (renderer == null) return;
        float[] m = ImageProcessor.buildMatrix(current);
        renderer.updateColorMatrix(m, ImageProcessor.sharpStrength(current), ImageProcessor.detailStrength(current));
        if (glView != null) glView.requestRender();
    }

    private void setupCamera() {
        cam = new CameraController(this, new CameraController.Listener() {
            @Override
            public void onCameraOpened(CameraController.CameraInfo info) {
                cameraInfo = info;
                isFront = info.front;
                deviceMinZoom = info.minZoom;
                deviceMaxZoom = Math.max(1f, info.maxZoom);
                renderer.setCameraTransform(info.sensorOrientation, isFront && mirrorFront,
                        info.previewWidth, info.previewHeight);
                applyFilterLive();
                applyZoom();
                cam.setFlashMode(flashMode);
                glView.requestRender();
            }

            @Override
            public void onCameraError(String message) {
                cameraInfo = null;
                showToastMsg(message);
            }

            @Override
            public void onPhotoCaptured(byte[] jpeg) {
                handleCaptured(jpeg);
            }

            @Override
            public void onCaptureError(String message) {
                busy = false;
                if (processingView != null) processingView.setVisibility(View.GONE);
                showToastMsg(message);
            }
        });
    }

    private void startCameraIfReady() {
        if (!hasPermission || renderer == null || cam == null) return;
        SurfaceTexture st = renderer.getSurfaceTexture();
        if (st == null) return;
        applyFilterLive();
        cameraRunning = true;
        cam.start(isFront, st);
    }

    private void onPreviewSurfaceReady() {
        cameraRunning = false;
        startCameraIfReady();
    }

    private void switchCamera() {
        if (!hasPermission) {
            requestCameraPermission();
            return;
        }
        if (busy) {
            showToastMsg("Подождите, идёт обработка снимка");
            return;
        }
        isFront = !isFront;
        cameraInfo = null;
        startCameraIfReady();
        showToastMsg(isFront ? "Фронтальная камера" : "Основная камера");
    }

    private void setZoom(float z, boolean announce) {
        currentZoom = ZoomBar.clamp(z);
        zoomBar.setZoom(currentZoom);
        applyZoom();
    }

    private void applyZoom() {
        float dev = Math.min(Math.max(currentZoom, deviceMinZoom), Math.max(deviceMinZoom, deviceMaxZoom));
        if (dev < 1f) dev = 1f;
        if (cam != null) cam.setZoom(dev);
        float extra = currentZoom > deviceMaxZoom ? currentZoom / deviceMaxZoom : 1f;
        if (renderer != null) {
            renderer.setExtraZoom(extra);
            if (glView != null) glView.requestRender();
        }
        updateZoomPresetSelection();
    }

    private void updateZoomPresetSelection() {
        for (ZoomPreset p : zoomPresets) {
            boolean sel = Math.abs(currentZoom - p.zoom) / p.zoom < 0.07f;
            p.view.setBackground(circleDrawable(sel ? ACCENT : GLASS, sel ? 0 : STROKE));
        }
    }

    private void onShutter() {
        if (viewer != null && viewer.isShowing()) return;
        if (!hasPermission) {
            requestCameraPermission();
            return;
        }
        if (busy) return;
        if (counting) {
            cancelCountdown();
            return;
        }
        if (cameraInfo == null) {
            showToastMsg("Камера запускается…");
            return;
        }
        if (timerSeconds > 0) startCountdown();
        else takePhotoNow();
    }

    private void startCountdown() {
        counting = true;
        countdownLeft = timerSeconds;
        countdownView.setText(String.valueOf(countdownLeft));
        countdownView.setVisibility(View.VISIBLE);
        main.postDelayed(countdownTick, 1000);
    }

    private final Runnable countdownTick = new Runnable() {
        @Override
        public void run() {
            if (!counting) return;
            countdownLeft--;
            if (countdownLeft <= 0) {
                counting = false;
                countdownView.setVisibility(View.GONE);
                takePhotoNow();
            } else {
                countdownView.setText(String.valueOf(countdownLeft));
                main.postDelayed(this, 1000);
            }
        }
    };

    private void cancelCountdown() {
        counting = false;
        main.removeCallbacks(countdownTick);
        countdownView.setVisibility(View.GONE);
    }

    private void takePhotoNow() {
        if (busy || cameraInfo == null) return;
        busy = true;
        pendingSettings = current.copy();
        pendingZoom = currentZoom;
        pendingFront = isFront;
        pendingMirror = mirrorFront;
        pendingRotation = cameraInfo.sensorOrientation;
        processingView.setVisibility(View.VISIBLE);
        float dev = Math.min(Math.max(pendingZoom, deviceMinZoom), Math.max(deviceMinZoom, deviceMaxZoom));
        if (dev < 1f) dev = 1f;
        cam.capture(dev);
        animateFlash();
    }

    private void animateFlash() {
        flashScreen.animate().cancel();
        flashScreen.setVisibility(View.VISIBLE);
        flashScreen.setAlpha(0.85f);
        flashScreen.animate().alpha(0f).setDuration(240).withEndAction(new Runnable() {
            @Override
            public void run() {
                flashScreen.setVisibility(View.GONE);
            }
        }).start();
    }

    private void handleCaptured(final byte[] jpeg) {
        if (!busy) return;
        final FilterSettings fs = pendingSettings != null ? pendingSettings : current.copy();
        final float zoomAtShot = pendingZoom;
        final boolean frontAtShot = pendingFront;
        final boolean mirrorAtShot = pendingMirror;
        final int rot = pendingRotation;
        final float devMax = deviceMaxZoom;
        final boolean saveGal = saveGallery;

        bg.execute(new Runnable() {
            @Override
            public void run() {
                File result = null;
                try {
                    float extra = zoomAtShot > devMax ? zoomAtShot / Math.max(1f, devMax) : 1f;
                    Bitmap bmp = ImageProcessor.processJpeg(jpeg, rot, frontAtShot && mirrorAtShot, extra, fs);
                    File out = store.newPhotoFile();
                    store.saveBitmap(bmp, out, 94);
                    bmp.recycle();
                    result = out;
                    if (saveGal) store.saveToGallery(out);
                } catch (Throwable t) {
                    result = null;
                }
                final File f = result;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        onPhotoProcessed(f);
                    }
                });
            }
        });
    }

    private void onPhotoProcessed(File f) {
        busy = false;
        if (processingView != null) processingView.setVisibility(View.GONE);
        if (f == null) {
            showToastMsg("Не удалось сохранить снимок");
            return;
        }
        updateThumbnail();
        List<File> photos = store.list();
        int idx = photos.indexOf(f);
        if (idx < 0) idx = 0;
        if (viewer != null) viewer.show(photos, idx);
    }

    private void openViewerFromThumb() {
        List<File> photos = store.list();
        if (photos.isEmpty()) {
            showToastMsg("Снимков пока нет");
            return;
        }
        if (viewer != null) viewer.show(photos, 0);
    }

    private Bitmap decodeThumb(File f) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getAbsolutePath(), bounds);
            int sample = 1;
            int maxSide = Math.max(bounds.outWidth, bounds.outHeight);
            while (maxSide / (sample * 2) >= 160) sample *= 2;
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            return BitmapFactory.decodeFile(f.getAbsolutePath(), opts);
        } catch (Throwable t) {
            return null;
        }
    }

    private void updateThumbnail() {
        if (bg == null || bg.isShutdown()) return;
        bg.execute(new Runnable() {
            @Override
            public void run() {
                List<File> photos = store.list();
                final Bitmap bmp = photos.isEmpty() ? null : decodeThumb(photos.get(0));
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (thumbBtn == null) return;
                        if (bmp != null) thumbBtn.setImageBitmap(bmp);
                        else thumbBtn.setImageDrawable(null);
                        thumbBtn.setBackground(circleDrawable(GLASS, 0x55FFFFFF));
                    }
                });
            }
        });
    }

    private void showToastMsg(String msg) {
        if (toastView == null) return;
        toastView.setText(msg);
        toastView.setVisibility(View.VISIBLE);
        toastView.animate().cancel();
        toastView.setAlpha(1f);
        if (toastHide != null) main.removeCallbacks(toastHide);
        toastHide = new Runnable() {
            @Override
            public void run() {
                toastView.animate().alpha(0f).setDuration(250).withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        toastView.setVisibility(View.GONE);
                    }
                }).start();
            }
        };
        main.postDelayed(toastHide, 1700);
    }

    private void requestCameraPermission() {
        requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQ_CAMERA) return;
        boolean ok = grantResults != null && grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED;
        hasPermission = ok;
        if (ok) {
            SurfaceTexture st = renderer != null ? renderer.getSurfaceTexture() : null;
            if (st != null) onPreviewSurfaceReady();
        } else {
            showToastMsg("Нужен доступ к камере — нажмите на затвор");
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (glView != null) glView.onResume();
        main.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (isFinishing() || cam == null || renderer == null) return;
                if (hasPermission && !cameraRunning) startCameraIfReady();
            }
        }, 120);
    }

    @Override
    protected void onPause() {
        if (counting) cancelCountdown();
        cameraInfo = null;
        cameraRunning = false;
        if (cam != null) cam.stop();
        if (glView != null) glView.onPause();
        super.onPause();
    }

    @Override
    public void onBackPressed() {
        if (viewer != null && viewer.isShowing()) {
            viewer.close();
            return;
        }
        if (scrim != null && scrim.getVisibility() == View.VISIBLE) {
            closePanels();
            return;
        }
        if (counting) {
            cancelCountdown();
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        main.removeCallbacksAndMessages(null);
        if (viewer != null) viewer.close();
        if (cam != null) cam.shutdown();
        if (bg != null) bg.shutdown();
        super.onDestroy();
    }
}
