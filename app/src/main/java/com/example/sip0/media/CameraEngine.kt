package com.example.sip0.media

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.util.Range
import android.view.Surface
import android.view.WindowManager

internal object CameraSwitchPolicy {
    fun oppositeFacing(currentFacing: Int): Int {
        return if (currentFacing == CameraCharacteristics.LENS_FACING_FRONT) {
            CameraCharacteristics.LENS_FACING_BACK
        } else {
            CameraCharacteristics.LENS_FACING_FRONT
        }
    }

    fun nextFacing(currentFacing: Int, availableFacings: Set<Int>): Int? {
        val targetFacing = oppositeFacing(currentFacing)
        return targetFacing.takeIf { it in availableFacings }
    }
}

internal object CameraOrientationPolicy {
    fun encodeRotationDegrees(
        sensorOrientation: Int,
        deviceRotationDegrees: Int,
        facing: Int
    ): Int {
        val sensor = normalizeDegrees(sensorOrientation)
        val device = normalizeDegrees(deviceRotationDegrees)
        return if (facing == CameraCharacteristics.LENS_FACING_FRONT) {
            normalizeDegrees(sensor + device)
        } else {
            normalizeDegrees(sensor - device)
        }
    }

    private fun normalizeDegrees(degrees: Int): Int {
        return ((degrees % 360) + 360) % 360
    }
}

internal object CameraCaptureTemplatePolicy {
    fun videoCallTemplate(): Int = CameraDevice.TEMPLATE_PREVIEW
}

class CameraEngine(private val context: Context) {

    companion object {
        private const val TAG = "CameraEngine"
        const val VIDEO_FPS = VideoEncoder.FPS
    }

    interface Listener {
        fun onCameraOpened()
        fun onCameraError(error: String)
    }

    private data class CameraRuntime(
        val thread: HandlerThread,
        val handler: Handler
    )

    var listener: Listener? = null

    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var cameraRuntime: CameraRuntime? = null

    private var currentFacing = CameraCharacteristics.LENS_FACING_FRONT
    @Volatile
    private var isRunning = false
    @Volatile
    private var captureSessionGeneration = 0

    fun isFrontCamera(): Boolean = currentFacing == CameraCharacteristics.LENS_FACING_FRONT

    fun getSensorOrientation(): Int {
        val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val cameraId = findCameraId(cameraManager, currentFacing) ?: return 0
        val characteristics = cameraManager.getCameraCharacteristics(cameraId)
        return characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0
    }

    fun getEncodeRotationDegrees(deviceRotationDegrees: Int): Int {
        return CameraOrientationPolicy.encodeRotationDegrees(
            sensorOrientation = getSensorOrientation(),
            deviceRotationDegrees = deviceRotationDegrees,
            facing = currentFacing
        )
    }

    fun getEncodeRotationDegrees(): Int {
        return getEncodeRotationDegrees(displayRotationDegrees())
    }

    @SuppressLint("MissingPermission")
    fun start(previewSurface: Surface?, targetSurface: Surface) {
        if (isRunning) {
            Log.w(TAG, "Camera already running")
            return
        }
        Log.i(
            TAG,
            "Starting camera previewSurface=${previewSurface != null} previewValid=${previewSurface?.isValid} targetValid=${targetSurface.isValid}"
        )

        val thread = HandlerThread("camera-thread").also { it.start() }
        val runtime = CameraRuntime(thread, Handler(thread.looper))
        cameraRuntime = runtime

        val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val cameraId = findCameraId(cameraManager, currentFacing)
        if (cameraId == null) {
            Log.e(TAG, "No camera found with facing=$currentFacing")
            listener?.onCameraError("No camera found")
            shutdownCameraThread(runtime)
            return
        }

        Log.i(
            TAG,
            "Opening camera: $cameraId (facing=$currentFacing, sensor=${getSensorOrientation()})"
        )

        cameraManager.openCamera(cameraId, object : CameraDevice.StateCallback() {
            override fun onOpened(camera: CameraDevice) {
                if (cameraRuntime !== runtime) {
                    Log.i(TAG, "Closing stale camera open callback")
                    camera.close()
                    return
                }
                cameraDevice = camera
                isRunning = true
                createCaptureSession(camera, previewSurface, targetSurface, runtime)
            }

            override fun onDisconnected(camera: CameraDevice) {
                if (cameraDevice !== camera) {
                    Log.i(TAG, "Closing stale disconnected camera")
                    camera.close()
                    return
                }
                Log.w(TAG, "Camera disconnected")
                listener?.onCameraError("Camera disconnected")
                stop()
            }

            override fun onError(camera: CameraDevice, error: Int) {
                if (cameraDevice !== camera) {
                    Log.i(TAG, "Closing stale camera error callback")
                    camera.close()
                    return
                }
                Log.e(TAG, "Camera error: $error")
                listener?.onCameraError("Camera error: $error")
                stop()
            }

            override fun onClosed(camera: CameraDevice) {
                Log.i(TAG, "Camera closed")
                shutdownCameraThread(runtime)
            }
        }, runtime.handler)
    }

    fun stop() {
        isRunning = false
        captureSessionGeneration += 1
        val runtime = cameraRuntime
        cameraRuntime = null

        try {
            captureSession?.stopRepeating()
        } catch (_: Exception) {
        }
        try {
            captureSession?.close()
        } catch (_: Exception) {
        }
        captureSession = null

        val device = cameraDevice
        cameraDevice = null
        if (device != null) {
            try {
                device.close()
            } catch (_: Exception) {
                shutdownCameraThread(runtime)
            }
        } else {
            shutdownCameraThread(runtime)
        }

        Log.i(TAG, "Camera stopped")
    }

    fun switchCamera(previewSurface: Surface?, targetSurface: Surface) {
        val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val targetFacing = CameraSwitchPolicy.nextFacing(currentFacing, availableFacings(cameraManager))
        if (targetFacing == null) {
            val message = "No camera found with facing=${CameraSwitchPolicy.oppositeFacing(currentFacing)}"
            Log.w(TAG, message)
            listener?.onCameraError(message)
            return
        }
        currentFacing = targetFacing
        stop()
        start(previewSurface, targetSurface)
    }

    fun attachPreviewSurface(previewSurface: Surface, targetSurface: Surface) {
        val camera = cameraDevice ?: return
        if (!isRunning) return
        Log.i(
            TAG,
            "Reconfiguring capture session to attach preview surface previewValid=${previewSurface.isValid} targetValid=${targetSurface.isValid}"
        )
        try {
            captureSession?.stopRepeating()
        } catch (_: Exception) {
        }
        try {
            captureSession?.close()
        } catch (_: Exception) {
        }
        captureSession = null
        val runtime = cameraRuntime ?: return
        createCaptureSession(camera, previewSurface, targetSurface, runtime)
    }

    private fun createCaptureSession(
        camera: CameraDevice,
        previewSurface: Surface?,
        targetSurface: Surface,
        runtime: CameraRuntime
    ) {
        val generation = captureSessionGeneration + 1
        captureSessionGeneration = generation
        val surfaces = mutableListOf(targetSurface)
        previewSurface?.let { surfaces.add(it) }
        Log.i(
            TAG,
            "Creating capture session generation=$generation surfaces=${surfaces.size} hasPreview=${previewSurface != null}"
        )

        camera.createCaptureSession(surfaces, object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(session: CameraCaptureSession) {
                if (isStaleSession(camera, generation)) {
                    Log.i(TAG, "Ignoring stale capture session callback")
                    try {
                        session.close()
                    } catch (_: Exception) {
                    }
                    return
                }
                captureSession = session

                val template = CameraCaptureTemplatePolicy.videoCallTemplate()
                val builder = camera.createCaptureRequest(template).apply {
                    addTarget(targetSurface)
                    previewSurface?.let { addTarget(it) }
                    set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, Range(VIDEO_FPS, VIDEO_FPS))
                    set(
                        CaptureRequest.CONTROL_AF_MODE,
                        CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO
                    )
                }

                try {
                    if (isStaleSession(camera, generation)) {
                        Log.i(TAG, "Ignoring stale capture session before repeating request")
                        try {
                            session.close()
                        } catch (_: Exception) {
                        }
                        return
                    }
                    session.setRepeatingRequest(builder.build(), null, runtime.handler)
                    Log.i(
                        TAG,
                        "Camera capture session started generation=$generation template=$template hasPreview=${previewSurface != null}"
                    )
                    listener?.onCameraOpened()
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to start camera repeating request", e)
                    listener?.onCameraError(
                        e.message ?: "Failed to start camera repeating request"
                    )
                }
            }

            override fun onConfigureFailed(session: CameraCaptureSession) {
                if (isStaleSession(camera, generation)) {
                    Log.i(TAG, "Ignoring stale capture session failure callback")
                    try {
                        session.close()
                    } catch (_: Exception) {
                    }
                    return
                }
                Log.e(TAG, "Capture session configuration failed")
                listener?.onCameraError("Capture session configuration failed")
            }
        }, runtime.handler)
    }

    private fun isStaleSession(camera: CameraDevice, generation: Int): Boolean {
        return !isRunning || cameraDevice !== camera || generation != captureSessionGeneration
    }

    private fun shutdownCameraThread(runtime: CameraRuntime?) {
        runtime?.thread?.quitSafely()
        if (cameraRuntime === runtime) {
            cameraRuntime = null
        }
    }

    private fun findCameraId(manager: CameraManager, facing: Int): String? {
        for (id in manager.cameraIdList) {
            val characteristics = manager.getCameraCharacteristics(id)
            if (characteristics.get(CameraCharacteristics.LENS_FACING) == facing) {
                return id
            }
        }
        return null
    }

    private fun availableFacings(manager: CameraManager): Set<Int> {
        return manager.cameraIdList.mapNotNull { id ->
            manager.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING)
        }.toSet()
    }

    private fun displayRotationDegrees(): Int {
        val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
            ?: return 0
        return when (windowManager.defaultDisplay.rotation) {
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }
    }
}
