package com.example.sip0.media

import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.EGLExt
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.Matrix
import android.util.Log
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Renders Camera2 frames from an OES SurfaceTexture into the encoder input surface.
 * Rotation and mirroring are controlled explicitly so the outgoing video can stay upright.
 */
class GlFrameRenderer {

    companion object {
        private const val TAG = "GlFrameRenderer"

        private const val VERTEX_SHADER = """
            uniform mat4 uMVPMatrix;
            uniform mat4 uTexMatrix;
            attribute vec4 aPosition;
            attribute vec4 aTextureCoord;
            varying vec2 vTextureCoord;
            void main() {
                gl_Position = uMVPMatrix * aPosition;
                vTextureCoord = (uTexMatrix * aTextureCoord).xy;
            }
        """

        private const val FRAGMENT_SHADER = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            varying vec2 vTextureCoord;
            uniform samplerExternalOES sTexture;
            void main() {
                gl_FragColor = texture2D(sTexture, vTextureCoord);
            }
        """

        private val QUAD_VERTICES = floatArrayOf(
            -1f, -1f,
            1f, -1f,
            -1f, 1f,
            1f, 1f
        )

        private val TEX_COORDS = floatArrayOf(
            0f, 0f,
            1f, 0f,
            0f, 1f,
            1f, 1f
        )
    }

    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE

    private var program = 0
    private var oesTextureId = 0
    private var surfaceTexture: SurfaceTexture? = null

    private var aPositionLoc = 0
    private var aTextureCoordLoc = 0
    private var uMvpMatrixLoc = 0
    private var uTexMatrixLoc = 0

    private lateinit var vertexBuffer: FloatBuffer
    private lateinit var texCoordBuffer: FloatBuffer

    private val mvpMatrix = FloatArray(16)
    private val texMatrix = FloatArray(16)
    private val matrixLock = Object()

    private val running = AtomicBoolean(false)
    private var renderThread: Thread? = null
    private val frameLock = Object()
    private val latestFramePolicy = LatestFrameRenderPolicy()
    private var lastLoggedDroppedStaleFrames = 0L
    private var renderedFrameCount = 0L

    private var outputWidth = 0
    private var outputHeight = 0
    @Volatile
    private var currentRotationDegrees = 0
    @Volatile
    private var currentMirrorHorizontally = false

    fun start(
        encoderSurface: Surface,
        rotationDegrees: Int,
        mirrorHorizontally: Boolean = false,
        outputWidth: Int,
        outputHeight: Int
    ): SurfaceTexture {
        this.outputWidth = outputWidth
        this.outputHeight = outputHeight
        renderedFrameCount = 0L
        lastLoggedDroppedStaleFrames = 0L
        running.set(true)

        val latch = CountDownLatch(1)
        var resultTexture: SurfaceTexture? = null

        renderThread = Thread({
            try {
                initEgl(encoderSurface)
                initGl(rotationDegrees, mirrorHorizontally)

                val cameraTexture = SurfaceTexture(oesTextureId)
                cameraTexture.setOnFrameAvailableListener {
                    synchronized(frameLock) {
                        latestFramePolicy.onFrameAvailable()
                        frameLock.notifyAll()
                    }
                }
                surfaceTexture = cameraTexture
                updateInputBufferSize(rotationDegrees)
                resultTexture = cameraTexture
                latch.countDown()

                renderLoop()
            } catch (e: Exception) {
                Log.e(TAG, "Render thread error: ${e.message}", e)
                latch.countDown()
            } finally {
                releaseEgl()
            }
        }, "gl-frame-renderer")
        renderThread!!.start()

        latch.await(3, TimeUnit.SECONDS)
        return resultTexture ?: throw IllegalStateException("Failed to create SurfaceTexture")
    }

    fun stop() {
        running.set(false)
        synchronized(frameLock) {
            frameLock.notifyAll()
        }
        renderThread?.join(3000)
        renderThread = null
        surfaceTexture?.release()
        surfaceTexture = null
        renderedFrameCount = 0L
        Log.i(TAG, "GlFrameRenderer stopped")
    }

    fun setRotationDegrees(
        rotationDegrees: Int,
        mirrorHorizontally: Boolean = currentMirrorHorizontally
    ) {
        if (!running.get()) return

        val normalizedRotation = normalizeRotation(rotationDegrees)
        if (normalizedRotation == currentRotationDegrees &&
            mirrorHorizontally == currentMirrorHorizontally
        ) {
            return
        }

        updateMvpMatrix(normalizedRotation, mirrorHorizontally)
        updateInputBufferSize(normalizedRotation)

        synchronized(frameLock) {
            latestFramePolicy.onFrameAvailable()
            frameLock.notifyAll()
        }
    }

    private fun initEgl(surface: Surface) {
        eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        if (eglDisplay == EGL14.EGL_NO_DISPLAY) error("eglGetDisplay failed")

        val version = IntArray(2)
        if (!EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) {
            error("eglInitialize failed")
        }

        val attribList = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
            EGL14.EGL_NONE
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val numConfigs = IntArray(1)
        if (!EGL14.eglChooseConfig(
                eglDisplay,
                attribList,
                0,
                configs,
                0,
                1,
                numConfigs,
                0
            ) || numConfigs[0] == 0
        ) {
            error("eglChooseConfig failed")
        }
        val config = configs[0]!!

        val contextAttribs = intArrayOf(
            EGL14.EGL_CONTEXT_CLIENT_VERSION, 2,
            EGL14.EGL_NONE
        )
        eglContext = EGL14.eglCreateContext(
            eglDisplay,
            config,
            EGL14.EGL_NO_CONTEXT,
            contextAttribs,
            0
        )
        if (eglContext == EGL14.EGL_NO_CONTEXT) error("eglCreateContext failed")

        eglSurface = EGL14.eglCreateWindowSurface(
            eglDisplay,
            config,
            surface,
            intArrayOf(EGL14.EGL_NONE),
            0
        )
        if (eglSurface == EGL14.EGL_NO_SURFACE) error("eglCreateWindowSurface failed")

        if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) {
            error("eglMakeCurrent failed")
        }

        Log.i(TAG, "EGL initialized")
    }

    private fun releaseEgl() {
        if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(
                eglDisplay,
                EGL14.EGL_NO_SURFACE,
                EGL14.EGL_NO_SURFACE,
                EGL14.EGL_NO_CONTEXT
            )
            if (eglSurface != EGL14.EGL_NO_SURFACE) {
                EGL14.eglDestroySurface(eglDisplay, eglSurface)
            }
            if (eglContext != EGL14.EGL_NO_CONTEXT) {
                EGL14.eglDestroyContext(eglDisplay, eglContext)
            }
            EGL14.eglTerminate(eglDisplay)
        }
        eglDisplay = EGL14.EGL_NO_DISPLAY
        eglContext = EGL14.EGL_NO_CONTEXT
        eglSurface = EGL14.EGL_NO_SURFACE
    }

    private fun initGl(rotationDegrees: Int, mirrorHorizontally: Boolean) {
        program = createProgram(VERTEX_SHADER, FRAGMENT_SHADER)
        aPositionLoc = GLES20.glGetAttribLocation(program, "aPosition")
        aTextureCoordLoc = GLES20.glGetAttribLocation(program, "aTextureCoord")
        uMvpMatrixLoc = GLES20.glGetUniformLocation(program, "uMVPMatrix")
        uTexMatrixLoc = GLES20.glGetUniformLocation(program, "uTexMatrix")

        val textureIds = IntArray(1)
        GLES20.glGenTextures(1, textureIds, 0)
        oesTextureId = textureIds[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTextureId)
        GLES20.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            GLES20.GL_TEXTURE_MIN_FILTER,
            GLES20.GL_LINEAR
        )
        GLES20.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            GLES20.GL_TEXTURE_MAG_FILTER,
            GLES20.GL_LINEAR
        )
        GLES20.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            GLES20.GL_TEXTURE_WRAP_S,
            GLES20.GL_CLAMP_TO_EDGE
        )
        GLES20.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            GLES20.GL_TEXTURE_WRAP_T,
            GLES20.GL_CLAMP_TO_EDGE
        )

        vertexBuffer = createFloatBuffer(QUAD_VERTICES)
        texCoordBuffer = createFloatBuffer(TEX_COORDS)

        updateMvpMatrix(rotationDegrees, mirrorHorizontally)
        Log.i(TAG, "GL initialized")
    }

    private fun renderLoop() {
        while (running.get()) {
            val framesToDrain = synchronized(frameLock) {
                while (latestFramePolicy.pendingFrames <= 0L && running.get()) {
                    try {
                        frameLock.wait(100)
                    } catch (_: InterruptedException) {
                        break
                    }
                }
                latestFramePolicy.consumeForRender()
            }

            if (!running.get()) break
            if (framesToDrain <= 0) continue

            val currentSurfaceTexture = surfaceTexture ?: break
            try {
                repeat(framesToDrain) {
                    currentSurfaceTexture.updateTexImage()
                }
                logDroppedStaleFramesIfNeeded()
                currentSurfaceTexture.getTransformMatrix(texMatrix)
                drawFrame()
                val encoderPresentationTimeNanos = EncoderPresentationTimePolicy.presentationTimeNanos()
                logCameraTimestampDeltaIfNeeded(
                    cameraTimestampNanos = currentSurfaceTexture.timestamp,
                    encoderPresentationTimeNanos = encoderPresentationTimeNanos
                )
                EGLExt.eglPresentationTimeANDROID(
                    eglDisplay,
                    eglSurface,
                    encoderPresentationTimeNanos
                )
                EGL14.eglSwapBuffers(eglDisplay, eglSurface)
            } catch (e: Exception) {
                if (running.get()) {
                    Log.w(TAG, "Render error: ${e.message}")
                }
            }
        }
    }

    private fun logCameraTimestampDeltaIfNeeded(
        cameraTimestampNanos: Long,
        encoderPresentationTimeNanos: Long
    ) {
        renderedFrameCount += 1L
        if (renderedFrameCount <= 5L || renderedFrameCount % 60L == 0L) {
            val cameraToEncoderDeltaMs = if (cameraTimestampNanos > 0L) {
                (encoderPresentationTimeNanos - cameraTimestampNanos) / 1_000_000.0
            } else {
                -1.0
            }
            Log.i(
                TAG,
                "GL rendered camera frame count=$renderedFrameCount " +
                    "encoderPtsSource=renderClock cameraToEncoderDeltaMs=${"%.1f".format(cameraToEncoderDeltaMs)}"
            )
        }
    }

    private fun logDroppedStaleFramesIfNeeded() {
        val dropped = latestFramePolicy.droppedStaleFrames
        if (dropped - lastLoggedDroppedStaleFrames >= 30L) {
            lastLoggedDroppedStaleFrames = dropped
            Log.i(
                TAG,
                "GL latest-frame render droppedStaleFrames=$dropped renderedFrames=${latestFramePolicy.renderedFrames}"
            )
        }
    }

    private fun drawFrame() {
        GLES20.glViewport(0, 0, outputWidth, outputHeight)
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)

        GLES20.glUseProgram(program)

        GLES20.glEnableVertexAttribArray(aPositionLoc)
        GLES20.glVertexAttribPointer(aPositionLoc, 2, GLES20.GL_FLOAT, false, 0, vertexBuffer)

        GLES20.glEnableVertexAttribArray(aTextureCoordLoc)
        GLES20.glVertexAttribPointer(
            aTextureCoordLoc,
            2,
            GLES20.GL_FLOAT,
            false,
            0,
            texCoordBuffer
        )

        synchronized(matrixLock) {
            GLES20.glUniformMatrix4fv(uMvpMatrixLoc, 1, false, mvpMatrix, 0)
        }
        GLES20.glUniformMatrix4fv(uTexMatrixLoc, 1, false, texMatrix, 0)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTextureId)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

        GLES20.glDisableVertexAttribArray(aPositionLoc)
        GLES20.glDisableVertexAttribArray(aTextureCoordLoc)
    }

    private fun createProgram(vertexSource: String, fragmentSource: String): Int {
        val vertexShader = loadShader(GLES20.GL_VERTEX_SHADER, vertexSource)
        val fragmentShader = loadShader(GLES20.GL_FRAGMENT_SHADER, fragmentSource)
        val programId = GLES20.glCreateProgram()
        GLES20.glAttachShader(programId, vertexShader)
        GLES20.glAttachShader(programId, fragmentShader)
        GLES20.glLinkProgram(programId)

        val status = IntArray(1)
        GLES20.glGetProgramiv(programId, GLES20.GL_LINK_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES20.glGetProgramInfoLog(programId)
            GLES20.glDeleteProgram(programId)
            error("Program link failed: $log")
        }
        return programId
    }

    private fun loadShader(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)

        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES20.glGetShaderInfoLog(shader)
            GLES20.glDeleteShader(shader)
            error("Shader compile failed: $log")
        }
        return shader
    }

    private fun createFloatBuffer(data: FloatArray): FloatBuffer {
        val byteBuffer = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder())
        return byteBuffer.asFloatBuffer().apply {
            put(data)
            position(0)
        }
    }

    private fun updateMvpMatrix(rotationDegrees: Int, mirrorHorizontally: Boolean) {
        synchronized(matrixLock) {
            Matrix.setIdentityM(mvpMatrix, 0)
            Matrix.rotateM(
                mvpMatrix,
                0,
                GlFrameTransformPolicy.mvpRotationDegrees(rotationDegrees),
                0f,
                0f,
                1f
            )
            if (mirrorHorizontally) {
                Matrix.scaleM(mvpMatrix, 0, -1f, 1f, 1f)
            }
            currentRotationDegrees = rotationDegrees
            currentMirrorHorizontally = mirrorHorizontally
        }
        Log.i(TAG, "Updated rotation=$rotationDegrees°, mirror=$mirrorHorizontally")
    }

    private fun updateInputBufferSize(rotationDegrees: Int) {
        val cameraTexture = surfaceTexture ?: return
        if (rotationDegrees == 90 || rotationDegrees == 270) {
            cameraTexture.setDefaultBufferSize(outputHeight, outputWidth)
        } else {
            cameraTexture.setDefaultBufferSize(outputWidth, outputHeight)
        }
    }

    private fun normalizeRotation(rotationDegrees: Int): Int {
        return ((rotationDegrees % 360) + 360) % 360
    }
}

internal object GlFrameTransformPolicy {
    fun mvpRotationDegrees(rotationDegrees: Int): Float {
        return 0f
    }
}

internal object EncoderPresentationTimePolicy {
    fun presentationTimeNanos(nowNanos: Long = System.nanoTime()): Long {
        return nowNanos
    }
}

internal class LatestFrameRenderPolicy {
    private val lock = Object()
    private var pending = 0L
    private var dropped = 0L
    private var rendered = 0L

    val pendingFrames: Long
        get() = synchronized(lock) { pending }

    val droppedStaleFrames: Long
        get() = synchronized(lock) { dropped }

    val renderedFrames: Long
        get() = synchronized(lock) { rendered }

    fun onFrameAvailable() {
        synchronized(lock) {
            pending += 1L
        }
    }

    fun consumeForRender(): Int {
        synchronized(lock) {
            if (pending <= 0L) return 0
            if (pending > 1L) {
                dropped += pending - 1L
            }
            val framesToDrain = pending.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            pending = 0L
            rendered += 1L
            return framesToDrain
        }
    }
}
