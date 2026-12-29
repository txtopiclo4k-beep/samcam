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
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;
import android.util.Size;
import android.view.Surface;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class CameraController {
    private static final String TAG = "SamCamCam";
    public static final int FLASH_OFF = 0;
    public static final int FLASH_AUTO = 1;
    public static final int FLASH_ON = 2;

    public static class CameraInfo {
        public boolean front;
        public int sensorOrientation;
        public float minZoom;
        public float maxZoom;
        public int previewWidth;
        public int previewHeight;
        public int jpegWidth;
        public int jpegHeight;
    }

    public interface Listener {
        void onCameraOpened(CameraInfo info);
        void onCameraError(String message);
        void onPhotoCaptured(byte[] jpeg);
        void onCaptureError(String message);
    }

    private final Context ctx;
    private final CameraManager manager;
    private final HandlerThread thread;
    private final Handler handler;
    private final Handler mainHandler;
    private final Listener listener;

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
    private boolean closed = true;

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
            if (area <= 13500000L && area > bestArea) {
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
                android.util.Range<Float> range = chars.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE);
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
                    closed = false;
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

    private void applyZoomToRequest(CaptureRequest.Builder b) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            b.set(CaptureRequest.CONTROL_ZOOM_RATIO, clampZoom(zoom));
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R && info != null) {
            try {
                Rect sensor = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
                if (sensor != null) {
                    float z = clampZoom(zoom);
                    int cw = Math.round(sensor.width() / z);
                    int ch = Math.round(sensor.height() / z);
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
        applyZoomToRequest(b);
        return b;
    }

    private void createSession() {
        try {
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
        float z = clampZoom(zoom);
        if (Math.abs(z - lastSentZoom) < 0.002f) return;
        try {
            lastSentZoom = z;
            session.setRepeatingRequest(buildPreviewRequest().build(), null, handler);
        } catch (Exception e) {
            Log.w(TAG, "zoom update failed", e);
        }
    }

    private void captureInternal(final float zoomRatio) {
        if (session == null || device == null || reader == null || previewSurface == null) {
            postCaptureError("Камера ещё не готова");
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
            b.set(CaptureRequest.JPEG_QUALITY, (byte) 96);
            float z = clampZoom(zoomRatio);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                b.set(CaptureRequest.CONTROL_ZOOM_RATIO, z);
            }
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R && info != null) {
                try {
                    Rect sensor = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
                    if (sensor != null) {
                        int cw = Math.round(sensor.width() / z);
                        int ch = Math.round(sensor.height() / z);
                        int cx = sensor.left + (sensor.width() - cw) / 2;
                        int cy = sensor.top + (sensor.height() - ch) / 2;
                        b.set(CaptureRequest.SCALER_CROP_REGION, new Rect(cx, cy, cx + cw, cy + ch));
                    }
                } catch (Exception ignored) {
                }
            }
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

    private void closeInternal() {
        opening = false;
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
        closed = true;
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
}
