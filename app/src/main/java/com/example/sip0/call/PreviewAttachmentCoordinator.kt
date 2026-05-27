package com.example.sip0.call

internal class PreviewAttachmentCoordinator<T> {
    private var sessionReady = false
    private var attachedPreview: T? = null
    private var pendingPreview: T? = null

    @Synchronized
    fun onVideoStart(initialPreview: T?) {
        sessionReady = false
        attachedPreview = initialPreview
        pendingPreview = null
    }

    @Synchronized
    fun onPreviewAvailable(preview: T): T? {
        if (!sessionReady) {
            pendingPreview = preview
            return null
        }
        if (attachedPreview == preview) {
            return null
        }

        attachedPreview = preview
        sessionReady = false
        return preview
    }

    @Synchronized
    fun onSessionReady(): T? {
        val previewToAttach = pendingPreview
        pendingPreview = null

        if (previewToAttach == null || previewToAttach == attachedPreview) {
            sessionReady = true
            return null
        }

        attachedPreview = previewToAttach
        sessionReady = false
        return previewToAttach
    }

    @Synchronized
    fun onStop() {
        sessionReady = false
        attachedPreview = null
        pendingPreview = null
    }
}
