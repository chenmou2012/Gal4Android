package com.gal4mac.android;

import android.app.Activity;
import android.app.Instrumentation;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES20;
import android.os.Bundle;

import com.winlator.renderer.Texture;

import java.nio.ByteBuffer;

/** GPU regression checks, run on a device with :app:connectedDebugAndroidTest. */
public final class RenderingInstrumentation extends Instrumentation {
    @Override
    public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        start();
    }

    @Override
    public void onStart() {
        Bundle result = new Bundle();
        EGLDisplay display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        EGLContext context = EGL14.EGL_NO_CONTEXT;
        EGLSurface surface = EGL14.EGL_NO_SURFACE;
        Texture texture = new Texture(null);
        int resultCode = Activity.RESULT_CANCELED;
        try {
            require(EGL14.eglInitialize(display, new int[2], 0, new int[2], 0), "EGL initialization");
            EGLConfig[] configs = new EGLConfig[1];
            int[] count = new int[1];
            require(EGL14.eglChooseConfig(display, new int[]{
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_NONE
            }, 0, configs, 0, 1, count, 0) && count[0] > 0, "EGL configuration");
            context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT,
                new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
            surface = EGL14.eglCreatePbufferSurface(display, configs[0],
                new int[]{EGL14.EGL_WIDTH, 1280, EGL14.EGL_HEIGHT, 720, EGL14.EGL_NONE}, 0);
            require(EGL14.eglMakeCurrent(display, surface, surface, context), "EGL context");

            // The second copy must update the existing texture, including its last pixel.
            copyAndCheck(texture, (short)16, (short)16, 1, 0, 0);
            int firstId = texture.getTextureId();
            copyAndCheck(texture, (short)16, (short)16, 0, 1, 0);
            require(texture.getTextureId() == firstId, "texture reuse");
            // Growing and shrinking must both redefine the backing storage.
            copyAndCheck(texture, (short)64, (short)32, 0, 0, 1);
            copyAndCheck(texture, (short)8, (short)4, 1, 1, 0);
            // A destroyed texture can be recreated with the previous dimensions.
            texture.destroy();
            copyAndCheck(texture, (short)8, (short)4, 1, 0, 1);
            result.putString("stream", "Rendering checks passed: initial copy, repeated copy, grow/shrink, destroy/recreate.\n");

            // Compare the old per-frame storage definition with the reused storage.
            benchmark(texture, false, 30);
            benchmark(texture, true, 30);
            result.putDouble("redefine_240_frames_ms", benchmark(texture, false, 240));
            result.putDouble("reuse_240_frames_ms", benchmark(texture, true, 240));
            require(GLES20.glGetError() == GLES20.GL_NO_ERROR, "GPU benchmark");
            resultCode = Activity.RESULT_OK;
        }
        catch (Throwable error) {
            result.putString("stream", "Rendering checks failed: " + error + "\n");
            result.putString("failure", error.toString());
        }
        finally {
            if (context != EGL14.EGL_NO_CONTEXT) texture.destroy();
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
            if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface);
            if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context);
            EGL14.eglTerminate(display);
        }
        finish(resultCode, result);
    }

    private static void copyAndCheck(Texture texture, short width, short height, int r, int g, int b) {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
        GLES20.glClearColor(r, g, b, 1);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
        texture.copyFromReadBuffer(width, height);

        int[] framebuffer = new int[1];
        GLES20.glGenFramebuffers(1, framebuffer, 0);
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, framebuffer[0]);
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0,
            GLES20.GL_TEXTURE_2D, texture.getTextureId(), 0);
        try {
            require(GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) == GLES20.GL_FRAMEBUFFER_COMPLETE,
                "copied texture framebuffer");
            ByteBuffer pixel = ByteBuffer.allocateDirect(4);
            GLES20.glReadPixels(width - 1, height - 1, 1, 1, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixel);
            require((pixel.get(0) & 255) == r * 255 && (pixel.get(1) & 255) == g * 255 &&
                (pixel.get(2) & 255) == b * 255 && (pixel.get(3) & 255) == 255, "copied pixel color");
            require(GLES20.glGetError() == GLES20.GL_NO_ERROR, "texture copy");
        }
        finally {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
            GLES20.glDeleteFramebuffers(1, framebuffer, 0);
        }
    }

    private static double benchmark(Texture texture, boolean reuse, int frames) {
        // Preallocate outside the measured section for both paths.
        texture.copyFromReadBuffer((short)1280, (short)720);
        GLES20.glFinish();
        long start = System.nanoTime();
        for (int i = 0; i < frames; i++) {
            GLES20.glClearColor((i & 1), 0, 0, 1);
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
            if (reuse) texture.copyFromReadBuffer((short)1280, (short)720);
            else {
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture.getTextureId());
                GLES20.glCopyTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, 0, 0, 1280, 720, 0);
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
                GLES20.glFlush();
            }
        }
        GLES20.glFinish();
        return (System.nanoTime() - start) / 1_000_000.0;
    }

    private static void require(boolean condition, String operation) {
        if (!condition) throw new AssertionError(operation);
    }
}
