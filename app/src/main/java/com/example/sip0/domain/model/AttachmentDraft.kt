package com.example.sip0.domain.model

import android.net.Uri

data class AttachmentDraft(
    val uri: Uri,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val durationMs: Long? = null,
    val width: Int? = null,
    val height: Int? = null
)
