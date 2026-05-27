package com.example.sip0.domain.model

enum class FriendStatus {
    ACTIVE,
    BLOCKED
}

enum class FriendRequestDirection {
    INCOMING,
    OUTGOING
}

enum class FriendRequestStatus {
    PENDING,
    ACCEPTED,
    REJECTED
}

enum class MessageType {
    TEXT,
    AUDIO,
    VIDEO,
    FILE
}

enum class MessageDirection {
    INCOMING,
    OUTGOING
}

enum class MessageStatus {
    PENDING,
    UPLOADING,
    SENT,
    DELIVERED,
    READ,
    FAILED
}

enum class AttachmentTransferStatus {
    LOCAL_ONLY,
    UPLOADING,
    REMOTE,
    DOWNLOADING,
    FAILED
}
