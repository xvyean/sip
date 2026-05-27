package com.example.sip0.data.local

import androidx.room.TypeConverter
import com.example.sip0.domain.model.AttachmentTransferStatus
import com.example.sip0.domain.model.FriendRequestDirection
import com.example.sip0.domain.model.FriendRequestStatus
import com.example.sip0.domain.model.FriendStatus
import com.example.sip0.domain.model.MessageDirection
import com.example.sip0.domain.model.MessageStatus
import com.example.sip0.domain.model.MessageType

class ChatTypeConverters {

    @TypeConverter
    fun fromFriendStatus(value: FriendStatus?): String? = value?.name

    @TypeConverter
    fun toFriendStatus(value: String?): FriendStatus? = value?.let(FriendStatus::valueOf)

    @TypeConverter
    fun fromFriendRequestDirection(value: FriendRequestDirection?): String? = value?.name

    @TypeConverter
    fun toFriendRequestDirection(value: String?): FriendRequestDirection? =
        value?.let(FriendRequestDirection::valueOf)

    @TypeConverter
    fun fromFriendRequestStatus(value: FriendRequestStatus?): String? = value?.name

    @TypeConverter
    fun toFriendRequestStatus(value: String?): FriendRequestStatus? =
        value?.let(FriendRequestStatus::valueOf)

    @TypeConverter
    fun fromMessageType(value: MessageType?): String? = value?.name

    @TypeConverter
    fun toMessageType(value: String?): MessageType? = value?.let(MessageType::valueOf)

    @TypeConverter
    fun fromMessageDirection(value: MessageDirection?): String? = value?.name

    @TypeConverter
    fun toMessageDirection(value: String?): MessageDirection? =
        value?.let(MessageDirection::valueOf)

    @TypeConverter
    fun fromMessageStatus(value: MessageStatus?): String? = value?.name

    @TypeConverter
    fun toMessageStatus(value: String?): MessageStatus? = value?.let(MessageStatus::valueOf)

    @TypeConverter
    fun fromAttachmentTransferStatus(value: AttachmentTransferStatus?): String? = value?.name

    @TypeConverter
    fun toAttachmentTransferStatus(value: String?): AttachmentTransferStatus? =
        value?.let(AttachmentTransferStatus::valueOf)
}
