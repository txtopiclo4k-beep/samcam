package com.txtopiclo4k.samcam;

import android.content.Context;
import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CameraMetadata;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.TotalCaptureResult;
import android.hardware.camera2.params.MeteringRectangle;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.CamcorderProfile;
import android.media.Image;
import android.media.ImageReader;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Log;
import android.util.Range;
import android.util.Size;
import android.view.Surface;

import java.io.File;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

public class CameraController {
    private static final String TAG = "SamCamCam";
    public static final int FLASH_OFF = 0;
    public static final int FLASH_AUTO = 1;
    public static final int FLASH_ON = 2;

    public static final int VIDEO_NORMAL = 0;
    public static final int VIDEO_TIMELAPSE = 1;
    public static final int VIDEO_SLOW = 2;
    public static final int VIDEO_FAST = 3;

    public static class CameraInfo {
        public boolean front;
        public int sensorOrientation;
        public float minZoom;
        public float maxZoom;
        public int previewWidth;
        public int previewHeight;
        public int jpegWidth;
        public int jpegHeight;
        public boolean hasFlash;
    }

    public interface Listener {
        void onCameraOpened(CameraInfo info);
        void onCameraError(String message);
        void onPhotoCaptured(byte[] jpeg);
        void onCaptureError(String message);
        void onFocusResult(boolean success);
        void onRecordingStarted();
        void onVideoRecorded(File file, int mode);
        void onVideoError(String message);
    }

    private final Context ctx;
    private final CameraManager manager;
    private final HandlerThread thread;
    private final Handler handler;
    private final Handler mainHandler;
    private final Listener listener;
    private final AtomicBoolean recordingActive = new AtomicBoolean(false);

    private CameraDevice device;
    private CameraCaptureSession session;
    private ImageReader reader;
    private Surface previewSurface;
    private SurfaceTexture surfaceTexture;
    private String cameraId;
    private CameraCharacteristics chars;
    private CameraInfo info;
    private int flashMode = FLASH_OFF;
    private float zoom = 1f;
    private float lastSentZoom = -1f;
    private boolean front = false;
    private boolean opening = false;

    private MediaRecorder recorder;
    private Surface recorderSurface;
    private File outputFile;
    private int videoMode = VIDEO_NORMAL;
    private long recordStartTime;

    private boolean afDone = true;
    private Runnable focusTimeout;
    private Runnable revertFocusRunnable;

    public CameraController(Context context, Listener l) {
        ctx = context.getApplicationContext();
        manager = (CameraManager) ctx.getSystemService(Context.CAMERA_SERVICE);
        thread = new HandlerThread("SamCamCamera");
        thread.start();
        handler = new Handler(thread.getLooper());
        mainHandler = new Handler(ctx.getMainLooper());
        listener = l;
    }

    public void start(boolean useFront, SurfaceTexture st) {
        front = useFront;
        surfaceTexture = st;
        handler.post(new Runnable() {
            @Override
            public void run() {
                openInternal();
            }
        });
    }

    public void stop() {
        handler.post(new Runnable() {
            @Override
            public void run() {
                closeInternal();
            }
        });
    }

    public void shutdown() {
        handler.post(new Runnable() {
            @Override
            public void run() {
                closeInternal();
                thread.quitSafely();
            }
        });
    }

    public void setZoom(float ratio) {
        zoom = Math.max(1f, ratio);
        handler.post(new Runnable() {
            @Override
            public void run() {
                applyZoomInternal();
            }
        });
    }

    public void setFlashMode(int mode) {
        flashMode = mode;
    }

    public void capture(final float zoomRatio) {
        handler.post(new Runnable() {
            @Override
            public void run() {
                captureInternal(zoomRatio);
            }
        });
    }

    public void focusAt(final float sensorX, final float sensorY) {
        handler.post(new Runnable() {
            @Override
            public void run() {
                focusInternal(sensorX, sensorY);
            }
        });
    }

    public void startVideo(final File out, final int mode, final boolean withAudio, final float zoomRatio) {
        handler.post(new Runnable() {
            @Override
            public void run() {
                startVideoInternal(out, mode, withAudio, zoomRatio);
            }
        });
    }

    public void stopVideo() {
        handler.post(new Runnable() {
            @Override
            public void run() {
                stopVideoInternal();
            }
        });
    }

    private String findCameraId(boolean wantFront) {
        try {
            String fallback = null;
            for (String id : manager.getCameraIdList()) {
                CameraCharacteristics c = manager.getCameraCharacteristics(id);
                Integer facing = c.get(CameraCharacteristics.LENS_FACING);
                if (facing == null) continue;
                if (wantFront && facing == CameraCharacteristics.LENS_FACING_FRONT) return id;
                if (!wantFront && facing == CameraCharacteristics.LENS_FACING_BACK) return id;
                if (fallback == null) fallback = id;
            }
            return fallback;
        } catch (Exception e) {
            return null;
        }
    }

    private Size choosePreviewSize(StreamConfigurationMap map) {
        Size[] sizes = map.getOutputSizes(SurfaceTexture.class);
        if (sizes == null || sizes.length == 0) return null;
        Size best = null;
        long bestScore = Long.MAX_VALUE;
        Size biggest = sizes[0];
        for (Size s : sizes) {
            if ((long) s.getWidth() * s.getHeight() > (long) biggest.getWidth() * biggest.getHeight()) {
                biggest = s;
            }
            float asp = s.getWidth() / (float) s.getHeight();
            if (asp < 1.3f && asp > 0.77f) asp = 1f / asp;
            if (asp < 1.6f || asp > 1.9f) continue;
            long area = (long) s.getWidth() * s.getHeight();
            if (area > 2100000L) continue;
            long diff = Math.abs(area - 2073600L);
            if (diff < bestScore) {
                bestScore = diff;
                best = s;
            }
        }
        return best != null ? best : biggest;
    }

    private Size chooseJpegSize(StreamConfigurationMap map) {
        Size[] sizes = map.getOutputSizes(ImageFormat.JPEG);
        if (sizes == null || sizes.length == 0) return null;
        Size best = null;
        long bestArea = -1;
        Size smallest = sizes[0];
        for (Size s : sizes) {
            long area = (long) s.getWidth() * s.getHeight();
            if (area < (long) smallest.getWidth() * smallest.getHeight()) smallest = s;
            if (area <= 16000000L && area > bestArea) {
                bestArea = area;
                best = s;
            }
        }
        return best != null ? best : smallest;
    }

    private void openInternal() {
        closeInternal();
        if (surfaceTexture == null || manager == null) {
            postError("Камера недоступна");
            return;
        }
        opening = true;
        try {
            cameraId = findCameraId(front);
            if (cameraId == null) {
                opening = false;
                postError("Камера не найдена");
                return;
            }
            chars = manager.getCameraCharacteristics(cameraId);
            StreamConfigurationMap map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            if (map == null) {
                opening = false;
                postError("Камера не поддерживается");
                return;
            }
            Size ps = choosePreviewSize(map);
            Size js = chooseJpegSize(map);
            if (ps == null || js == null) {
                opening = false;
                postError("Нет подходящего размера кадра");
                return;
            }
            surfaceTexture.setDefaultBufferSize(ps.getWidth(), ps.getHeight());
            previewSurface = new Surface(surfaceTexture);

            CameraInfo ci = new CameraInfo();
            Integer facing = chars.get(CameraCharacteristics.LENS_FACING);
            ci.front = facing != null && facing == CameraCharacteristics.LENS_FACING_FRONT;
            Integer so = chars.get(CameraCharacteristics.SENSOR_ORIENTATION);
            ci.sensorOrientation = so != null ? so : 90;
            float minZ = 1f, maxZ = 1f;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Range<Float> range = chars.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE);
                if (range != null) {
                    minZ = range.getLower();
                    maxZ = range.getUpper();
                }
            }
            if (maxZ <= 1f) {
                Float dz = chars.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM);
                if (dz != null) maxZ = dz;
            }
            if (minZ < 1f) minZ = 1f;
            if (maxZ < 1f) maxZ = 1f;
            Boolean fl = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
            ci.hasFlash = fl != null && fl;
            ci.minZoom = minZ;
            ci.maxZoom = maxZ;
            ci.previewWidth = ps.getWidth();
            ci.previewHeight = ps.getHeight();
            ci.jpegWidth = js.getWidth();
            ci.jpegHeight = js.getHeight();
            info = ci;
            lastSentZoom = -1f;

            reader = ImageReader.newInstance(js.getWidth(), js.getHeight(), ImageFormat.JPEG, 2);
            reader.setOnImageAvailableListener(new ImageReader.OnImageAvailableListener() {
                @Override
                public void onImageAvailable(ImageReader r) {
                    Image img = null;
                    try {
                        img = r.acquireLatestImage();
                        if (img == null) return;
                        ByteBuffer buf = img.getPlanes()[0].getBuffer();
                        byte[] data = new byte[buf.remaining()];
                        buf.get(data);
                        final byte[] out = data;
                        mainHandler.post(new Runnable() {
                            @Override
                            public void run() {
                                listener.onPhotoCaptured(out);
                            }
                        });
                    } catch (Exception e) {
                        postCaptureError("Не удалось получить снимок");
                    } finally {
                        if (img != null) {
                            try {
                                img.close();
                            } catch (Exception ignored) {
                            }
                        }
                    }
                }
            }, handler);

            manager.openCamera(cameraId, new CameraDevice.StateCallback() {
                @Override
                public void onOpened(CameraDevice camera) {
                    device = camera;
                    opening = false;
                    createSession();
                }

                @Override
                public void onDisconnected(CameraDevice camera) {
                    opening = false;
                    try {
                        camera.close();
                    } catch (Exception ignored) {
                    }
                    if (device == camera) device = null;
                    postError("Камера отключена");
                }

                @Override
                public void onError(CameraDevice camera, int error) {
                    opening = false;
                    try {
                        camera.close();
                    } catch (Exception ignored) {
                    }
                    if (device == camera) device = null;
                    postError("Ошибка камеры (" + error + ")");
                }
            }, handler);
        } catch (CameraAccessException e) {
            opening = false;
            postError("Нет доступа к камере");
        } catch (SecurityException e) {
            opening = false;
            postError("Разрешите доступ к камере");
        } catch (Exception e) {
            opening = false;
            postError("Ошибка запуска камеры");
        }
    }

    private float clampZoom(float z) {
        float lo = info != null ? info.minZoom : 1f;
        float hi = info != null ? info.maxZoom : 1f;
        if (z < lo) z = lo;
        if (z > hi) z = hi;
        return z;
    }

    private void applyZoomToRequest(CaptureRequest.Builder b, float z) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            b.set(CaptureRequest.CONTROL_ZOOM_RATIO, clampZoom(z));
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R && info != null) {
            try {
                Rect sensor = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
                if (sensor != null) {
                    float zz = clampZoom(z);
                    int cw = Math.round(sensor.width() / zz);
                    int ch = Math.round(sensor.height() / zz);
                    int cx = sensor.left + (sensor.width() - cw) / 2;
                    int cy = sensor.top + (sensor.height() - ch) / 2;
                    b.set(CaptureRequest.SCALER_CROP_REGION, new Rect(cx, cy, cx + cw, cy + ch));
                }
            } catch (Exception ignored) {
            }
        }
    }

    private CaptureRequest.Builder buildPreviewRequest() throws CameraAccessException {
        CaptureRequest.Builder b = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
        b.addTarget(previewSurface);
        b.set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO);
        b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
        b.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON);
        b.set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_OFF);
        applyZoomToRequest(b, zoom);
        return b;
    }

    private void createSession() {
        try {
            if (device == null || reader == null || previewSurface == null) return;
            if (recordingActive.get()) return;
            Surface readerSurface = reader.getSurface();
            List<Surface> targets = new ArrayList<>();
            targets.add(previewSurface);
            targets.add(readerSurface);
            device.createCaptureSession(targets, new CameraCaptureSession.StateCallback() {
                @Override
                public void onConfigured(CameraCaptureSession s) {
                    if (device == null) {
                        try {
                            s.close();
                        } catch (Exception ignored) {
                        }
                        return;
                    }
                    session = s;
                    try {
                        lastSentZoom = clampZoom(zoom);
                        session.setRepeatingRequest(buildPreviewRequest().build(), null, handler);
                    } catch (Exception e) {
                        postError("Не удалось запустить предпросмотр");
                        return;
                    }
                    if (info != null) {
                        final CameraInfo ci = info;
                        mainHandler.post(new Runnable() {
                            @Override
                            public void run() {
                                listener.onCameraOpened(ci);
                            }
                        });
                    }
                }

                @Override
                public void onConfigureFailed(CameraCaptureSession s) {
                    postError("Не удалось настроить камеру");
                }
            }, handler);
        } catch (Exception e) {
            postError("Ошибка создания сессии камеры");
        }
    }

    private void applyZoomInternal() {
        if (session == null || device == null || info == null) return;
        if (recordingActive.get()) return;
        float z = clampZoom(zoom);
        if (Math.abs(z - lastSentZoom) < 0.002f) return;
        try {
            lastSentZoom = z;
            session.setRepeatingRequest(buildPreviewRequest().build(), null, handler);
        } catch (Exception e) {
            Log.w(TAG, "zoom update failed", e);
        }
    }

    private void focusInternal(float sensorX, float sensorY) {
        if (session == null || device == null || chars == null || previewSurface == null) {
            postFocusResult(false);
            return;
        }
        if (recordingActive.get()) return;
        try {
            Rect active = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
            if (active == null) {
                postFocusResult(false);
                return;
            }
            int mw = Math.max(64, active.width() / 9);
            int mh = Math.max(64, active.height() / 9);
            int minX = active.left + mw / 2;
            int maxX = active.right - mw / 2;
            int minY = active.top + mh / 2;
            int maxY = active.bottom - mh / 2;
            int cx = Math.max(minX, Math.min(maxX, Math.round(sensorX)));
            int cy = Math.max(minY, Math.min(maxY, Math.round(sensorY)));
            Rect region = new Rect(cx - mw / 2, cy - mh / 2, cx + mw / 2, cy + mh / 2);
            MeteringRectangle mr = new MeteringRectangle(region, 1000);

            CaptureRequest.Builder b = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            b.addTarget(previewSurface);
            b.set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO);
            b.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON);
            b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_AUTO);
            b.set(CaptureRequest.CONTROL_AF_REGIONS, new MeteringRectangle[]{mr});
            b.set(CaptureRequest.CONTROL_AE_REGIONS, new MeteringRectangle[]{mr});
            b.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_START);
            applyZoomToRequest(b, zoom);

            afDone = false;
            if (focusTimeout != null) handler.removeCallbacks(focusTimeout);
            if (revertFocusRunnable != null) handler.removeCallbacks(revertFocusRunnable);

            focusTimeout = new Runnable() {
                @Override
                public void run() {
                    if (!afDone) {
                        afDone = true;
                        postFocusResult(false);
                        scheduleRevertFocus();
                    }
                }
            };
            handler.postDelayed(focusTimeout, 1800);

            session.capture(b.build(), new CameraCaptureSession.CaptureCallback() {
                @Override
                public void onCaptureCompleted(CameraCaptureSession s, CaptureRequest request, TotalCaptureResult result) {
                    Integer af = result.get(CaptureResult.CONTROL_AF_STATE);
                    if (!afDone && af != null && (af == CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED
                            || af == CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED)) {
                        afDone = true;
                        if (focusTimeout != null) handler.removeCallbacks(focusTimeout);
                        postFocusResult(af == CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED);
                        scheduleRevertFocus();
                    }
                }
            }, handler);
        } catch (Exception e) {
            postFocusResult(false);
        }
    }

    private void scheduleRevertFocus() {
        if (revertFocusRunnable != null) handler.removeCallbacks(revertFocusRunnable);
        revertFocusRunnable = new Runnable() {
            @Override
            public void run() {
                if (session == null || device == null || previewSurface == null) return;
                if (recordingActive.get()) return;
                try {
                    lastSentZoom = -1f;
                    session.setRepeatingRequest(buildPreviewRequest().build(), null, handler);
                } catch (Exception ignored) {
                }
            }
        };
        handler.postDelayed(revertFocusRunnable, 1600);
    }

    private void captureInternal(final float zoomRatio) {
        if (session == null || device == null || reader == null || previewSurface == null) {
            postCaptureError("Камера ещё не готова");
            return;
        }
        if (recordingActive.get()) {
            postCaptureError("Идёт запись видео");
            return;
        }
        try {
            CaptureRequest.Builder b = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
            b.addTarget(reader.getSurface());
            b.set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO);
            b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
            b.set(CaptureRequest.CONTROL_AE_ANTIBANDING_MODE, CaptureRequest.CONTROL_AE_ANTIBANDING_MODE_AUTO);
            if (flashMode == FLASH_ON) {
                b.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON_ALWAYS_FLASH);
                b.set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_SINGLE);
            } else if (flashMode == FLASH_AUTO) {
                b.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON_AUTO_FLASH);
                b.set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_SINGLE);
            } else {
                b.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON);
                b.set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_OFF);
            }
            b.set(CaptureRequest.JPEG_QUALITY, (byte) 98);
            applyZoomToRequest(b, zoomRatio);
            session.capture(b.build(), new CameraCaptureSession.CaptureCallback() {
                @Override
                public void onCaptureFailed(CameraCaptureSession s, CaptureRequest request, android.hardware.camera2.CaptureFailure failure) {
                    postCaptureError("Снимок не удался");
                }

                @Override
                public void onCaptureCompleted(CameraCaptureSession s, CaptureRequest request, TotalCaptureResult result) {
                }
            }, handler);
        } catch (Exception e) {
            postCaptureError("Ошибка съёмки");
        }
    }

    private void startVideoInternal(final File out, final int mode, final boolean withAudio, final float zoomRatio) {
        closeVideoResources();
        if (device == null || previewSurface == null || reader == null) {
            postVideoError("Камера не готова");
            return;
        }
        if (session != null) {
            try {
                session.close();
            } catch (Exception ignored) {
            }
            session = null;
        }
        try {
            MediaRecorder rec = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                    ? new MediaRecorder(ctx) : new MediaRecorder();
            recorder = rec;
            if (withAudio) {
                rec.setAudioSource(MediaRecorder.AudioSource.CAMCORDER);
                rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            }
            rec.setVideoSource(MediaRecorder.VideoSource.SURFACE);
            rec.setVideoEncoder(MediaRecorder.VideoEncoder.H264);
            rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);

            CamcorderProfile prof = null;
            try {
                int cid = Integer.parseInt(cameraId);
                if (CamcorderProfile.hasProfile(cid, CamcorderProfile.QUALITY_1080P)) {
                    prof = CamcorderProfile.get(cid, CamcorderProfile.QUALITY_1080P);
                } else if (CamcorderProfile.hasProfile(cid, CamcorderProfile.QUALITY_720P)) {
                    prof = CamcorderProfile.get(cid, CamcorderProfile.QUALITY_720P);
                } else if (CamcorderProfile.hasProfile(cid, CamcorderProfile.QUALITY_HIGH)) {
                    prof = CamcorderProfile.get(cid, CamcorderProfile.QUALITY_HIGH);
                }
            } catch (Exception ignored) {
            }
            if (prof != null) {
                rec.setVideoFrameRate(profInt(prof, "videoFrameRate", 30));
                rec.setVideoEncodingBitRate(Math.max(profInt(prof, "videoBitRate", 14000000), 14000000));
                rec.setVideoSize(profInt(prof, "videoWidth", 1920), profInt(prof, "videoHeight", 1080));
                int vc = profInt(prof, "videoCodec", 0);
                if (vc != 0) rec.setVideoEncoder(vc);
                if (withAudio) {
                    int abr = profInt(prof, "audioBitRate", 0);
                    int asr = profInt(prof, "audioSampleRate", 0);
                    int ach = profInt(prof, "audioChannels", 0);
                    int ac = profInt(prof, "audioCodec", 0);
                    rec.setAudioEncodingBitRate(abr > 0 ? abr : 192000);
                    rec.setAudioSamplingRate(asr > 0 ? asr : 48000);
                    rec.setAudioChannels(ach > 0 ? ach : 2);
                    if (ac != 0) rec.setAudioEncoder(ac);
                }
            } else {
                rec.setVideoFrameRate(30);
                rec.setVideoSize(1920, 1080);
                rec.setVideoEncodingBitRate(14000000);
            }
            if (mode == VIDEO_TIMELAPSE) rec.setCaptureRate(1f);
            rec.setOrientationHint(info != null ? info.sensorOrientation : 90);
            rec.setOutputFile(out.getAbsolutePath());
            rec.prepare();

            recorderSurface = rec.getSurface();
            final Surface recSurf = recorderSurface;
            List<Surface> targets = new ArrayList<>();
            targets.add(previewSurface);
            targets.add(recSurf);
            outputFile = out;
            videoMode = mode;

            device.createCaptureSession(targets, new CameraCaptureSession.StateCallback() {
                @Override
                public void onConfigured(CameraCaptureSession s) {
                    if (device == null) {
                        try {
                            s.close();
                        } catch (Exception ignored) {
                        }
                        failVideoStart();
                        return;
                    }
                    session = s;
                    try {
                        CaptureRequest.Builder b = device.createCaptureRequest(CameraDevice.TEMPLATE_RECORD);
                        b.addTarget(previewSurface);
                        b.addTarget(recSurf);
                        b.set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO);
                        b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO);
                        b.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON);
                        applyZoomToRequest(b, zoomRatio);
                        lastSentZoom = clampZoom(zoomRatio);
                        s.setRepeatingRequest(b.build(), null, handler);
                        rec.start();
                        recordingActive.set(true);
                        recordStartTime = SystemClock.elapsedRealtime();
                        mainHandler.post(new Runnable() {
                            @Override
                            public void run() {
                                listener.onRecordingStarted();
                            }
                        });
                    } catch (Exception e) {
                        failVideoStart();
                    }
                }

                @Override
                public void onConfigureFailed(CameraCaptureSession s) {
                    failVideoStart();
                }
            }, handler);
        } catch (Exception e) {
            failVideoStart();
        }
    }

    private void failVideoStart() {
        closeVideoResources();
        if (outputFile != null) {
            try {
                outputFile.delete();
            } catch (Exception ignored) {
            }
        }
        recordingActive.set(false);
        if (device != null) createSession();
        postVideoError("Не удалось начать запись");
    }

    private void stopVideoInternal() {
        if (recorder == null && !recordingActive.get()) return;
        boolean ok = true;
        try {
            if (recorder != null) recorder.stop();
        } catch (Exception e) {
            ok = false;
        }
        long dur = SystemClock.elapsedRealtime() - recordStartTime;
        try {
            if (recorder != null) {
                recorder.reset();
                recorder.release();
            }
        } catch (Exception ignored) {
        }
        recorder = null;
        try {
            if (recorderSurface != null) recorderSurface.release();
        } catch (Exception ignored) {
        }
        recorderSurface = null;
        recordingActive.set(false);
        File f = outputFile;
        int mode = videoMode;
        outputFile = null;
        if (f != null && (!ok || dur < 800)) {
            try {
                f.delete();
            } catch (Exception ignored) {
            }
            if (device != null) createSession();
            postVideoError("Слишком короткая запись");
            return;
        }
        if (device != null) createSession();
        if (f != null) {
            final File ff = f;
            final int fm = mode;
            mainHandler.post(new Runnable() {
                @Override
                public void run() {
                    listener.onVideoRecorded(ff, fm);
                }
            });
        }
    }

    private void closeVideoResources() {
        try {
            if (recorder != null) {
                recorder.reset();
                recorder.release();
            }
        } catch (Exception ignored) {
        }
        recorder = null;
        try {
            if (recorderSurface != null) recorderSurface.release();
        } catch (Exception ignored) {
        }
        recorderSurface = null;
        recordingActive.set(false);
    }

    private void closeInternal() {
        opening = false;
        if (focusTimeout != null) handler.removeCallbacks(focusTimeout);
        if (revertFocusRunnable != null) handler.removeCallbacks(revertFocusRunnable);
        closeVideoResources();
        if (session != null) {
            try {
                session.close();
            } catch (Exception ignored) {
            }
            session = null;
        }
        if (device != null) {
            try {
                device.close();
            } catch (Exception ignored) {
            }
            device = null;
        }
        if (reader != null) {
            try {
                reader.close();
            } catch (Exception ignored) {
            }
            reader = null;
        }
        if (previewSurface != null) {
            try {
                previewSurface.release();
            } catch (Exception ignored) {
            }
            previewSurface = null;
        }
    }

    private void postError(final String msg) {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                listener.onCameraError(msg);
            }
        });
    }

    private void postCaptureError(final String msg) {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                listener.onCaptureError(msg);
            }
        });
    }

    private static int profInt(Object obj, String name, int def) {
        try {
            java.lang.reflect.Field f = obj.getClass().getField(name);
            return f.getInt(obj);
        } catch (Throwable t) {
            return def;
        }
    }

    private void postFocusResult(final boolean success) {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                listener.onFocusResult(success);
            }
        });
    }

    private void postVideoError(final String msg) {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                listener.onVideoError(msg);
            }
        });
    }
}
