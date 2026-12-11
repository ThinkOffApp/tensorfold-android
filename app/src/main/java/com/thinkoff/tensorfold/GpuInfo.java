package com.thinkoff.tensorfold;

import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES20;

/**
 * The GPU's name and driver build, read once from a throwaway 1x1 OpenGL ES context. On Adreno the GL version string
 * carries the driver build (for example "OpenGL ES 3.2 V@0800.42"), which is what tells two phones with the same chip
 * apart. Used only for the log line of the GPU self-check, so a tester's logcat shows which driver gave which answer.
 */
final class GpuInfo {
    private GpuInfo() {}

    private static String cached;

    static synchronized String describe() {
        if (cached == null) cached = read();
        return cached;
    }

    private static String read() {
        EGLDisplay display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        if (display == EGL14.EGL_NO_DISPLAY) return "no EGL display";
        int[] version = new int[2];
        if (!EGL14.eglInitialize(display, version, 0, version, 1)) return "EGL init failed";
        EGLContext context = EGL14.EGL_NO_CONTEXT;
        EGLSurface surface = EGL14.EGL_NO_SURFACE;
        try {
            int[] want = {
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_NONE
            };
            EGLConfig[] configs = new EGLConfig[1];
            int[] count = new int[1];
            if (!EGL14.eglChooseConfig(display, want, 0, configs, 0, 1, count, 0) || count[0] == 0) return "no EGL config";
            context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT,
                    new int[] {EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
            if (context == EGL14.EGL_NO_CONTEXT) return "no GL context";
            surface = EGL14.eglCreatePbufferSurface(display, configs[0],
                    new int[] {EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE}, 0);
            if (surface == EGL14.EGL_NO_SURFACE) return "no GL surface";
            if (!EGL14.eglMakeCurrent(display, surface, surface, context)) return "GL context not current";
            return GLES20.glGetString(GLES20.GL_VENDOR) + " " + GLES20.glGetString(GLES20.GL_RENDERER)
                    + ", " + GLES20.glGetString(GLES20.GL_VERSION);
        } catch (RuntimeException e) {
            return "GPU info failed: " + e.getMessage();
        } finally {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
            if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface);
            if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context);
            EGL14.eglTerminate(display);
        }
    }
}
