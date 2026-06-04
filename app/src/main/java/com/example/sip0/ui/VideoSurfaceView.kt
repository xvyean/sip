package com.example.sip0.ui

import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.util.Log
import android.view.Surface
import android.view.TextureView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.example.sip0.media.VideoEncoder

/**
 * How a video frame is mapped into the [VideoSurface] view bounds.
 *
 * [FIT] keeps the whole frame visible and letterboxes any leftover space (no cropping).
 * [FILL] scales the frame up so it covers the view, cropping the overflow (no black bars).
 */
enum class VideoScaleMode {
    FIT,
    FILL
}

internal data class VideoSurfaceBufferSize(
    val width: Int,
    val height: Int
)

internal object VideoSurfaceBufferPolicy {
    fun defaultBufferSize(
        contentWidth: Int,
        contentHeight: Int,
        viewWidth: Int = contentWidth,
        viewHeight: Int = contentHeight
    ): VideoSurfaceBufferSize {
        return if (contentWidth > 0 && contentHeight > 0) {
            VideoSurfaceBufferSize(contentWidth, contentHeight)
        } else {
            VideoSurfaceBufferSize(viewWidth.coerceAtLeast(1), viewHeight.coerceAtLeast(1))
        }
    }
}

/**
 * Compose wrapper around a TextureView used for local preview and remote video playback.
 * The view keeps the encoded video aspect ratio so portrait video is not stretched flat.
 */
@Composable
fun VideoSurface(
    modifier: Modifier = Modifier,
    contentWidth: Int = VideoEncoder.WIDTH,
    contentHeight: Int = VideoEncoder.HEIGHT,
    rotationDegrees: Float = 0f,
    scaleMode: VideoScaleMode = VideoScaleMode.FIT,
    onSurfaceAvailable: (Surface) -> Unit,
    onSurfaceDestroyed: () -> Unit = {}
) {
    val tag = "VideoSurface"
    val context = LocalContext.current
    var surfaceRef by remember { mutableStateOf<Surface?>(null) }

    AndroidView(
        modifier = modifier,
        factory = {
            TextureView(context).also { textureView ->
                textureView.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(
                        surfaceTexture: SurfaceTexture,
                        width: Int,
                        height: Int
                    ) {
                        val bufferSize = VideoSurfaceBufferPolicy.defaultBufferSize(
                            contentWidth = contentWidth,
                            contentHeight = contentHeight,
                            viewWidth = width,
                            viewHeight = height
                        )
                        surfaceTexture.setDefaultBufferSize(bufferSize.width, bufferSize.height)
                        Log.i(
                            tag,
                            "Surface available view=${width}x$height buffer=${bufferSize.width}x${bufferSize.height} rotation=$rotationDegrees"
                        )
                        applyVideoTransform(
                            textureView = textureView,
                            viewWidth = width,
                            viewHeight = height,
                            contentWidth = contentWidth,
                            contentHeight = contentHeight,
                            rotationDegrees = rotationDegrees,
                            scaleMode = scaleMode
                        )
                        val surface = Surface(surfaceTexture)
                        surfaceRef = surface
                        onSurfaceAvailable(surface)
                    }

                    override fun onSurfaceTextureSizeChanged(
                        surfaceTexture: SurfaceTexture,
                        width: Int,
                        height: Int
                    ) {
                        val bufferSize = VideoSurfaceBufferPolicy.defaultBufferSize(
                            contentWidth = contentWidth,
                            contentHeight = contentHeight,
                            viewWidth = width,
                            viewHeight = height
                        )
                        surfaceTexture.setDefaultBufferSize(bufferSize.width, bufferSize.height)
                        Log.i(
                            tag,
                            "Surface size changed view=${width}x$height buffer=${bufferSize.width}x${bufferSize.height} rotation=$rotationDegrees"
                        )
                        applyVideoTransform(
                            textureView = textureView,
                            viewWidth = width,
                            viewHeight = height,
                            contentWidth = contentWidth,
                            contentHeight = contentHeight,
                            rotationDegrees = rotationDegrees,
                            scaleMode = scaleMode
                        )
                    }

                    override fun onSurfaceTextureDestroyed(surfaceTexture: SurfaceTexture): Boolean {
                        Log.i(tag, "Surface destroyed")
                        surfaceRef?.release()
                        surfaceRef = null
                        onSurfaceDestroyed()
                        return true
                    }

                    override fun onSurfaceTextureUpdated(surfaceTexture: SurfaceTexture) = Unit
                }
            }
        },
        update = { textureView ->
            applyVideoTransform(
                textureView = textureView,
                viewWidth = textureView.width,
                viewHeight = textureView.height,
                contentWidth = contentWidth,
                contentHeight = contentHeight,
                rotationDegrees = rotationDegrees,
                scaleMode = scaleMode
            )
        }
    )

    DisposableEffect(Unit) {
        onDispose {
            surfaceRef?.release()
            if (surfaceRef != null) {
                onSurfaceDestroyed()
            }
            surfaceRef = null
        }
    }
}

private fun applyVideoTransform(
    textureView: TextureView,
    viewWidth: Int,
    viewHeight: Int,
    contentWidth: Int,
    contentHeight: Int,
    rotationDegrees: Float,
    scaleMode: VideoScaleMode = VideoScaleMode.FIT
) {
    if (viewWidth <= 0 || viewHeight <= 0 || contentWidth <= 0 || contentHeight <= 0) {
        return
    }

    val normalizedRotation = ((rotationDegrees % 360f) + 360f) % 360f
    val swapsAxes = normalizedRotation == 90f || normalizedRotation == 270f
    val displayWidth = if (swapsAxes) contentHeight.toFloat() else contentWidth.toFloat()
    val displayHeight = if (swapsAxes) contentWidth.toFloat() else contentHeight.toFloat()

    val viewAspect = viewWidth.toFloat() / viewHeight.toFloat()
    val contentAspect = displayWidth / displayHeight

    val scaleX: Float
    val scaleY: Float
    when (scaleMode) {
        VideoScaleMode.FIT -> {
            // Shrink the longer axis so the whole frame is visible (letterbox).
            if (contentAspect > viewAspect) {
                scaleX = 1f
                scaleY = viewAspect / contentAspect
            } else {
                scaleX = contentAspect / viewAspect
                scaleY = 1f
            }
        }
        VideoScaleMode.FILL -> {
            // Grow the shorter axis so the frame covers the view (crop the overflow).
            if (contentAspect > viewAspect) {
                scaleX = contentAspect / viewAspect
                scaleY = 1f
            } else {
                scaleX = 1f
                scaleY = viewAspect / contentAspect
            }
        }
    }

    val centerX = viewWidth / 2f
    val centerY = viewHeight / 2f
    val transform = Matrix()
    if (normalizedRotation != 0f) {
        transform.postRotate(normalizedRotation, centerX, centerY)
    }
    transform.postScale(scaleX, scaleY, centerX, centerY)
    textureView.setTransform(transform)
}
