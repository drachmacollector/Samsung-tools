package com.drachmacollector.screenrecorder.record

import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLExt
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.Surface
import com.drachmacollector.screenrecorder.area.Area
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.CountDownLatch

/**
 * Receives the screen on [input] and draws it onto the video encoder 30 times a second. Android only
 * sends a picture when the screen changes, so the last one is repeated to keep the video smooth.
 */
class GlRenderer(
    private val output: Surface,
    private val outputSize: VideoSize,
    private val sourceWidth: Int,
    private val sourceHeight: Int,
    area: Area,
    private val clock: RecordingClock,
    private val onError: (Exception) -> Unit,
) {
    private val thread = HandlerThread("screen-renderer").apply { start() }
    private val handler = Handler(thread.looper)

    private var display = EGL14.EGL_NO_DISPLAY
    private var context = EGL14.EGL_NO_CONTEXT
    private var eglSurface = EGL14.EGL_NO_SURFACE
    private var texture: SurfaceTexture? = null
    private var program = 0
    private val textureMatrix = FloatArray(16)
    private val corners = floats(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
    private val textureCorners = floats(*area.textureCorners(sourceWidth, sourceHeight))

    private var newPicture = false
    private var hasPicture = false
    private var startTime = 0L
    private var frame = 0L
    private var stopped = false

    lateinit var input: Surface
        private set

    init {
        try {
            runAndWait(::setUp)
        } catch (e: Exception) {
            stop()
            throw e
        }
    }

    fun start() {
        handler.post {
            startTime = SystemClock.uptimeMillis()
            tick()
        }
    }

    /** Records a different part of the screen from the next frame on. The size must stay the same. */
    fun moveTo(area: Area) {
        handler.post { textureCorners.apply { put(area.textureCorners(sourceWidth, sourceHeight)).rewind() } }
    }

    /** Stops drawing. No more frames reach the encoder once this returns. */
    fun stop() {
        if (!thread.isAlive) return
        runAndWait {
            stopped = true
            handler.removeCallbacksAndMessages(null)
            tearDown()
        }
        thread.quitSafely()
    }

    private fun tick() {
        if (stopped) return
        try {
            drawFrame()
        } catch (e: Exception) {
            stopped = true
            onError(e)
            return
        }
        frame++
        val now = SystemClock.uptimeMillis()
        var due = startTime + frame * 1000 / VideoEncoder.FRAME_RATE
        // Skip frames instead of rushing to catch up after a slow moment.
        while (due < now) due = startTime + ++frame * 1000 / VideoEncoder.FRAME_RATE
        handler.postAtTime(::tick, due)
    }

    private fun drawFrame() {
        val source = texture ?: return
        if (newPicture) {
            newPicture = false
            source.updateTexImage()
            source.getTransformMatrix(textureMatrix)
            hasPicture = true
        }
        if (!hasPicture) return
        val time = clock.nextFrame() ?: return

        GLES20.glViewport(0, 0, outputSize.width, outputSize.height)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "matrix"), 1, false, textureMatrix, 0)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        EGLExt.eglPresentationTimeANDROID(display, eglSurface, time)
        check(EGL14.eglSwapBuffers(display, eglSurface)) { "Could not draw a frame: ${EGL14.eglGetError()}" }
    }

    private fun setUp() {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        check(EGL14.eglInitialize(display, version, 0, version, 1)) { "Graphics could not start" }

        val configs = arrayOfNulls<EGLConfig>(1)
        val found = IntArray(1)
        val wanted = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGLExt.EGL_RECORDABLE_ANDROID, 1,
            EGL14.EGL_NONE,
        )
        check(EGL14.eglChooseConfig(display, wanted, 0, configs, 0, 1, found, 0) && found[0] > 0) { "No graphics setup for video" }

        context = EGL14.eglCreateContext(
            display, configs[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0,
        )
        eglSurface = EGL14.eglCreateWindowSurface(display, configs[0], output, intArrayOf(EGL14.EGL_NONE), 0)
        check(EGL14.eglMakeCurrent(display, eglSurface, eglSurface, context)) { "Graphics could not use the encoder" }

        program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, compile(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER))
        GLES20.glAttachShader(program, compile(GLES20.GL_FRAGMENT_SHADER, FRAGMENT_SHADER))
        GLES20.glLinkProgram(program)
        val linked = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linked, 0)
        check(linked[0] != 0) { GLES20.glGetProgramInfoLog(program) }
        GLES20.glUseProgram(program)
        attribute("position", corners)
        attribute("corner", textureCorners)

        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, ids[0])
        for (filter in listOf(GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_TEXTURE_MAG_FILTER)) {
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, filter, GLES20.GL_LINEAR)
        }
        for (wrap in listOf(GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_TEXTURE_WRAP_T)) {
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, wrap, GLES20.GL_CLAMP_TO_EDGE)
        }
        texture = SurfaceTexture(ids[0]).apply {
            setDefaultBufferSize(sourceWidth, sourceHeight)
            setOnFrameAvailableListener({ newPicture = true }, handler)
            input = Surface(this)
        }
    }

    private fun tearDown() {
        if (::input.isInitialized) input.release()
        texture?.release()
        texture = null
        if (display != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, eglSurface)
            if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
            EGL14.eglReleaseThread()
            display = EGL14.EGL_NO_DISPLAY
        }
    }

    private fun attribute(name: String, values: FloatBuffer) {
        val location = GLES20.glGetAttribLocation(program, name)
        GLES20.glEnableVertexAttribArray(location)
        GLES20.glVertexAttribPointer(location, 2, GLES20.GL_FLOAT, false, 0, values)
    }

    private fun compile(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val ok = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, ok, 0)
        check(ok[0] != 0) { GLES20.glGetShaderInfoLog(shader) }
        return shader
    }

    private fun runAndWait(block: () -> Unit) {
        val done = CountDownLatch(1)
        var problem: Exception? = null
        handler.post {
            try {
                block()
            } catch (e: Exception) {
                problem = e
            } finally {
                done.countDown()
            }
        }
        done.await()
        problem?.let { throw it }
    }

    private fun floats(vararg values: Float): FloatBuffer =
        ByteBuffer.allocateDirect(values.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(values).rewind() }

    private companion object {
        const val VERTEX_SHADER = """
            uniform mat4 matrix;
            attribute vec4 position;
            attribute vec4 corner;
            varying vec2 point;
            void main() {
                gl_Position = position;
                point = (matrix * vec4(corner.xy, 0.0, 1.0)).xy;
            }"""

        const val FRAGMENT_SHADER = """
#extension GL_OES_EGL_image_external : require
            precision highp float;
            uniform samplerExternalOES screen;
            varying vec2 point;
            void main() { gl_FragColor = vec4(texture2D(screen, point).rgb, 1.0); }"""
    }
}
