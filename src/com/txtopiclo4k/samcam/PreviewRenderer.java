package com.txtopiclo4k.samcam;

import android.graphics.Bitmap;
import android.graphics.SurfaceTexture;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

public class PreviewRenderer implements GLSurfaceView.Renderer {

    public interface Listener {
        void onPreviewSurface(SurfaceTexture st);
        void onFrameCaptured(Bitmap frame);
    }

    private static final String VERT =
            "attribute vec4 aPos;\n" +
            "attribute vec2 aTex;\n" +
            "uniform mat4 uSt;\n" +
            "varying vec2 vTex;\n" +
            "void main() {\n" +
            "  gl_Position = aPos;\n" +
            "  vTex = (uSt * vec4(aTex, 0.0, 1.0)).xy;\n" +
            "}\n";

    private static final String FRAG =
            "#extension GL_OES_EGL_image_external : require\n" +
            "precision mediump float;\n" +
            "varying vec2 vTex;\n" +
            "uniform samplerExternalOES sTex;\n" +
            "uniform mat4 uCM;\n" +
            "uniform vec4 uOff;\n" +
            "uniform vec2 uTexel;\n" +
            "uniform float uSharp;\n" +
            "uniform float uDetail;\n" +
            "void main() {\n" +
            "  vec3 c = texture2D(sTex, vTex).rgb;\n" +
            "  if (uSharp != 0.0 || uDetail != 0.0) {\n" +
            "    vec3 n1 = texture2D(sTex, vTex + vec2(uTexel.x, 0.0)).rgb\n" +
            "            + texture2D(sTex, vTex - vec2(uTexel.x, 0.0)).rgb\n" +
            "            + texture2D(sTex, vTex + vec2(0.0, uTexel.y)).rgb\n" +
            "            + texture2D(sTex, vTex - vec2(0.0, uTexel.y)).rgb;\n" +
            "    n1 *= 0.25;\n" +
            "    vec2 d2 = uTexel * 2.5;\n" +
            "    vec3 n2 = texture2D(sTex, vTex + vec2(d2.x, 0.0)).rgb\n" +
            "            + texture2D(sTex, vTex - vec2(d2.x, 0.0)).rgb\n" +
            "            + texture2D(sTex, vTex + vec2(0.0, d2.y)).rgb\n" +
            "            + texture2D(sTex, vTex - vec2(0.0, d2.y)).rgb;\n" +
            "    n2 *= 0.25;\n" +
            "    c += uSharp * (c - n1) + uDetail * (c - n2);\n" +
            "  }\n" +
            "  vec3 col = (uCM * vec4(c, 1.0)).rgb + uOff.rgb;\n" +
            "  gl_FragColor = vec4(clamp(col, 0.0, 1.0), 1.0);\n" +
            "}\n";

    private final Listener listener;
    private volatile GLSurfaceView view;
    private final FloatBuffer posBuf;
    private final FloatBuffer texBuf;
    private final float[] texCoords = new float[8];

    private int program;
    private int texId;
    private int aPosLoc, aTexLoc, uStLoc, uCMLoc, uOffLoc, uTexelLoc, uSharpLoc, uDetailLoc;

    private final Object lock = new Object();
    private SurfaceTexture surfaceTexture;
    private boolean frameAvailable;
    private final float[] stMatrix = new float[16];
    private final float[] cmCol = new float[16];
    private final float[] offVec = new float[4];
    private float sharp, detail;

    private int viewW = 1080, viewH = 1920;
    private int bufW = 1920, bufH = 1080;
    private int rotation = 90;
    private boolean mirror = false;
    private float extraZoom = 1f;
    private float targetAspect = 0f;
    private boolean coordsDirty = true;
    private boolean hasImage;
    private boolean captureRequested;

    public PreviewRenderer(Listener l) {
        listener = l;
        posBuf = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        posBuf.put(new float[]{-1, -1, 1, -1, -1, 1, 1, 1}).position(0);
        texBuf = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        updateColorMatrix(ImageProcessor.identity(), 0f, 0f);
    }

    public void setView(GLSurfaceView v) {
        view = v;
    }

    public SurfaceTexture getSurfaceTexture() {
        synchronized (lock) {
            return surfaceTexture;
        }
    }

    public void updateColorMatrix(float[] m, float sharp, float detail) {
        synchronized (lock) {
            cmCol[0] = m[0];
            cmCol[1] = m[5];
            cmCol[2] = m[10];
            cmCol[3] = m[15];
            cmCol[4] = m[1];
            cmCol[5] = m[6];
            cmCol[6] = m[11];
            cmCol[7] = m[16];
            cmCol[8] = m[2];
            cmCol[9] = m[7];
            cmCol[10] = m[12];
            cmCol[11] = m[17];
            cmCol[12] = m[3];
            cmCol[13] = m[8];
            cmCol[14] = m[13];
            cmCol[15] = m[18];
            offVec[0] = m[4];
            offVec[1] = m[9];
            offVec[2] = m[14];
            offVec[3] = 0f;
            this.sharp = sharp;
            this.detail = detail;
        }
    }

    public void setCameraTransform(int rotationDeg, boolean mirror, int bufW, int bufH) {
        synchronized (lock) {
            this.rotation = ((rotationDeg % 360) + 360) % 360;
            this.mirror = mirror;
            if (bufW > 0 && bufH > 0) {
                this.bufW = bufW;
                this.bufH = bufH;
            }
            coordsDirty = true;
        }
    }

    public void setExtraZoom(float z) {
        synchronized (lock) {
            float nz = Math.max(1f, z);
            if (Math.abs(nz - extraZoom) > 0.0005f) {
                extraZoom = nz;
                coordsDirty = true;
            }
        }
    }

    public void setTargetAspect(float aspect) {
        synchronized (lock) {
            if (Math.abs(aspect - targetAspect) > 0.0005f) {
                targetAspect = aspect;
                coordsDirty = true;
            }
        }
    }

    public void requestFrameCapture() {
        synchronized (lock) {
            captureRequested = true;
        }
        GLSurfaceView v = view;
        if (v != null) v.requestRender();
    }

    public void screenToBuffer(float nx, float ny, float[] out) {
        synchronized (lock) {
            mapNdcToBufferLocked(nx, ny, out);
        }
    }

    private void mapNdcToBufferLocked(float px, float py, float[] out) {
        int r = rotation;
        float av = viewW / (float) viewH;
        float au = (r == 90 || r == 270) ? (bufH / (float) bufW) : (bufW / (float) bufH);
        float cropW = 1f, cropH = 1f;
        float visAspect = au;
        if (targetAspect > 0.05f) {
            if (targetAspect < au) cropW = targetAspect / au;
            else if (targetAspect > au) cropH = au / targetAspect;
            visAspect = targetAspect;
        }
        float sx, sy;
        if (av <= visAspect) {
            sx = px * av / visAspect;
            sy = py;
        } else {
            sx = px;
            sy = py * visAspect / av;
        }
        sx *= cropW;
        sy *= cropH;
        if (mirror) sx = -sx;
        float bx, by;
        if (r == 90) {
            bx = -sy;
            by = sx;
        } else if (r == 270) {
            bx = sy;
            by = -sx;
        } else if (r == 180) {
            bx = -sx;
            by = -sy;
        } else {
            bx = sx;
            by = sy;
        }
        bx /= extraZoom;
        by /= extraZoom;
        out[0] = bx;
        out[1] = by;
    }

    @Override
    public void onSurfaceCreated(GL10 gl, EGLConfig config) {
        GLES20.glClearColor(0f, 0f, 0f, 1f);
        program = buildProgram();
        aPosLoc = GLES20.glGetAttribLocation(program, "aPos");
        aTexLoc = GLES20.glGetAttribLocation(program, "aTex");
        uStLoc = GLES20.glGetUniformLocation(program, "uSt");
        uCMLoc = GLES20.glGetUniformLocation(program, "uCM");
        uOffLoc = GLES20.glGetUniformLocation(program, "uOff");
        uTexelLoc = GLES20.glGetUniformLocation(program, "uTexel");
        uSharpLoc = GLES20.glGetUniformLocation(program, "uSharp");
        uDetailLoc = GLES20.glGetUniformLocation(program, "uDetail");

        int[] tex = new int[1];
        GLES20.glGenTextures(1, tex, 0);
        texId = tex[0];
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texId);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);

        final SurfaceTexture st = new SurfaceTexture(texId);
        st.setOnFrameAvailableListener(new SurfaceTexture.OnFrameAvailableListener() {
            @Override
            public void onFrameAvailable(SurfaceTexture surfaceTexture) {
                synchronized (lock) {
                    frameAvailable = true;
                }
                GLSurfaceView v = view;
                if (v != null) v.requestRender();
            }
        });
        synchronized (lock) {
            surfaceTexture = st;
            hasImage = false;
            frameAvailable = false;
            coordsDirty = true;
        }
        if (listener != null) listener.onPreviewSurface(st);
    }

    @Override
    public void onSurfaceChanged(GL10 gl, int width, int height) {
        viewW = Math.max(1, width);
        viewH = Math.max(1, height);
        GLES20.glViewport(0, 0, viewW, viewH);
        synchronized (lock) {
            coordsDirty = true;
        }
    }

    private float[] outs = new float[2];

    private void computeTexCoordsLocked() {
        float[] p = {-1, -1, 1, -1, -1, 1, 1, 1};
        for (int i = 0; i < 4; i++) {
            mapNdcToBufferLocked(p[i * 2], p[i * 2 + 1], outs);
            texCoords[i * 2] = outs[0] * 0.5f + 0.5f;
            texCoords[i * 2 + 1] = outs[1] * 0.5f + 0.5f;
        }
        coordsDirty = false;
    }

    @Override
    public void onDrawFrame(GL10 gl) {
        boolean available;
        synchronized (lock) {
            available = frameAvailable;
            frameAvailable = false;
            if (available && surfaceTexture != null) {
                try {
                    surfaceTexture.updateTexImage();
                    surfaceTexture.getTransformMatrix(stMatrix);
                    hasImage = true;
                } catch (Exception e) {
                    available = false;
                }
            }
        }
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
        if (!available || !hasImage) return;

        synchronized (lock) {
            if (coordsDirty) computeTexCoordsLocked();
            texBuf.put(texCoords).position(0);
        }
        GLES20.glUseProgram(program);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texId);
        int sTexLoc = GLES20.glGetUniformLocation(program, "sTex");
        GLES20.glUniform1i(sTexLoc, 0);
        GLES20.glUniformMatrix4fv(uStLoc, 1, false, stMatrix, 0);
        synchronized (lock) {
            GLES20.glUniformMatrix4fv(uCMLoc, 1, false, cmCol, 0);
            GLES20.glUniform4fv(uOffLoc, 1, offVec, 0);
            float tx = 1f / Math.max(1, bufW);
            float ty = 1f / Math.max(1, bufH);
            GLES20.glUniform2f(uTexelLoc, tx, ty);
            GLES20.glUniform1f(uSharpLoc, sharp);
            GLES20.glUniform1f(uDetailLoc, detail);
        }

        posBuf.position(0);
        GLES20.glVertexAttribPointer(aPosLoc, 2, GLES20.GL_FLOAT, false, 8, posBuf);
        GLES20.glEnableVertexAttribArray(aPosLoc);
        texBuf.position(0);
        GLES20.glVertexAttribPointer(aTexLoc, 2, GLES20.GL_FLOAT, false, 8, texBuf);
        GLES20.glEnableVertexAttribArray(aTexLoc);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        GLES20.glDisableVertexAttribArray(aPosLoc);
        GLES20.glDisableVertexAttribArray(aTexLoc);

        boolean grab;
        synchronized (lock) {
            grab = captureRequested;
            captureRequested = false;
        }
        if (grab) captureFramebuffer();
    }

    private void captureFramebuffer() {
        int w = viewW;
        int h = viewH;
        try {
            int count = w * h;
            ByteBuffer bb = ByteBuffer.allocateDirect(count * 4).order(ByteOrder.nativeOrder());
            GLES20.glReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, bb);
            byte[] bytes = new byte[count * 4];
            bb.position(0);
            bb.get(bytes);
            int[] pixels = new int[count];
            for (int y = 0; y < h; y++) {
                int srcRow = (h - 1 - y) * w * 4;
                int dstRow = y * w;
                for (int x = 0; x < w; x++) {
                    int o = srcRow + x * 4;
                    int r = bytes[o] & 255;
                    int g = bytes[o + 1] & 255;
                    int b = bytes[o + 2] & 255;
                    int a = bytes[o + 3] & 255;
                    pixels[dstRow + x] = (a << 24) | (r << 16) | (g << 8) | b;
                }
            }
            Bitmap bmp = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888);
            if (listener != null) listener.onFrameCaptured(bmp);
        } catch (Throwable ignored) {
        }
    }

    private static int compile(int type, String src) {
        int sh = GLES20.glCreateShader(type);
        GLES20.glShaderSource(sh, src);
        GLES20.glCompileShader(sh);
        IntBuffer ok = IntBuffer.allocate(1);
        GLES20.glGetShaderiv(sh, GLES20.GL_COMPILE_STATUS, ok);
        if (ok.get(0) == 0) {
            String log = GLES20.glGetShaderInfoLog(sh);
            GLES20.glDeleteShader(sh);
            throw new RuntimeException("Shader error: " + log);
        }
        return sh;
    }

    private static int buildProgram() {
        int v = compile(GLES20.GL_VERTEX_SHADER, VERT);
        int f = compile(GLES20.GL_FRAGMENT_SHADER, FRAG);
        int p = GLES20.glCreateProgram();
        GLES20.glAttachShader(p, v);
        GLES20.glAttachShader(p, f);
        GLES20.glLinkProgram(p);
        IntBuffer ok = IntBuffer.allocate(1);
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok);
        if (ok.get(0) == 0) {
            String log = GLES20.glGetProgramInfoLog(p);
            GLES20.glDeleteProgram(p);
            throw new RuntimeException("Program error: " + log);
        }
        return p;
    }
}
