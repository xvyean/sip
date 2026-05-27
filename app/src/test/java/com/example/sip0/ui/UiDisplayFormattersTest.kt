package com.example.sip0.ui

import com.example.sip0.domain.model.MessageStatus
import com.example.sip0.messaging.contract.GroupCallProductState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class UiDisplayFormattersTest {
    @Test
    fun avatarInitialUsesUppercaseFallback() {
        assertEquals("张", avatarInitial("张三"))
        assertEquals("A", avatarInitial(" alice "))
        assertEquals("?", avatarInitial(""))
    }

    @Test
    fun messageStatusIsLocalized() {
        assertEquals("发送中", messageStatusLabel(MessageStatus.PENDING))
        assertEquals("上传中", messageStatusLabel(MessageStatus.UPLOADING))
        assertEquals("已发送", messageStatusLabel(MessageStatus.SENT))
        assertEquals("已送达", messageStatusLabel(MessageStatus.DELIVERED))
        assertEquals("已读", messageStatusLabel(MessageStatus.READ))
        assertEquals("失败", messageStatusLabel(MessageStatus.FAILED))
    }

    @Test
    fun shortMessageTimeUsesLocalHourMinute() {
        assertEquals("08:30", shortMessageTime(1_767_256_200_000L, "UTC"))
        assertEquals("", shortMessageTime(0L, "UTC"))
    }

    @Test
    fun pipOffsetUsesSafeAreaForEachCorner() {
        val safeArea = PipSafeArea(start = 16, top = 24, end = 16, bottom = 120)

        assertEquals(PipPoint(16, 24), pipOffsetForCorner(PipCorner.TopStart, 400, 800, 100, 140, safeArea))
        assertEquals(PipPoint(284, 24), pipOffsetForCorner(PipCorner.TopEnd, 400, 800, 100, 140, safeArea))
        assertEquals(PipPoint(16, 540), pipOffsetForCorner(PipCorner.BottomStart, 400, 800, 100, 140, safeArea))
        assertEquals(PipPoint(284, 540), pipOffsetForCorner(PipCorner.BottomEnd, 400, 800, 100, 140, safeArea))
    }

    @Test
    fun nearestPipCornerSnapsByDraggedPreviewCenter() {
        val safeArea = PipSafeArea(start = 16, top = 24, end = 16, bottom = 120)

        assertEquals(PipCorner.TopStart, nearestPipCorner(20, 30, 400, 800, 100, 140, safeArea))
        assertEquals(PipCorner.TopEnd, nearestPipCorner(280, 30, 400, 800, 100, 140, safeArea))
        assertEquals(PipCorner.BottomStart, nearestPipCorner(20, 560, 400, 800, 100, 140, safeArea))
        assertEquals(PipCorner.BottomEnd, nearestPipCorner(280, 560, 400, 800, 100, 140, safeArea))
    }

    @Test
    fun callStatusLabelLocalizesKnownStatuses() {
        assertEquals("未登录", callStatusLabel("Not logged in"))
        assertEquals("正在呼叫", callStatusLabel("Calling"))
        assertEquals("正在连接", callStatusLabel("Starting video"))
        assertEquals("通话中", callStatusLabel("In call"))
        assertEquals("视频通话中", callStatusLabel("Video call active"))
        assertEquals("通话已结束", callStatusLabel("Call ended"))
        assertEquals("通话失败：network", callStatusLabel("Call failed: network"))
        assertEquals("自定义状态", callStatusLabel("自定义状态"))
    }

    @Test
    fun groupCallEntryLabelsDescribeJoinableAndInCallStates() {
        assertEquals("群视频通话正在进行", groupCallEntryTitle(inCall = false))
        assertEquals("你已在群视频通话中", groupCallEntryTitle(inCall = true))
        assertEquals("2 人已加入，4 人受邀", groupCallEntrySubtitle(joinedCount = 2, participantCount = 4))
    }

    @Test
    fun groupCallEntryLabelsFollowProductState() {
        assertEquals("收到群视频邀请", groupCallEntryTitle(GroupCallProductState.INCOMING_INVITE))
        assertEquals("群视频通话正在进行", groupCallEntryTitle(GroupCallProductState.INVITE_DISMISSED_BUT_ACTIVE))
        assertEquals("群视频通话正在进行", groupCallEntryTitle(GroupCallProductState.JOINABLE_FROM_CHAT))
        assertEquals("你已在群视频通话中", groupCallEntryTitle(GroupCallProductState.IN_CALL))
        assertEquals("你已在群视频通话中", groupCallEntryTitle(GroupCallProductState.MINIMIZED))
        assertEquals("群视频通话连接异常", groupCallEntryTitle(GroupCallProductState.DEGRADED))

        assertEquals("接听", groupCallEntryActionLabel(GroupCallProductState.INCOMING_INVITE))
        assertEquals("加入", groupCallEntryActionLabel(GroupCallProductState.INVITE_DISMISSED_BUT_ACTIVE))
        assertEquals("加入", groupCallEntryActionLabel(GroupCallProductState.JOINABLE_FROM_CHAT))
        assertEquals("查看", groupCallEntryActionLabel(GroupCallProductState.IN_CALL))
        assertEquals("查看", groupCallEntryActionLabel(GroupCallProductState.MINIMIZED))
        assertEquals("查看", groupCallEntryActionLabel(GroupCallProductState.DEGRADED))
    }

    @Test
    fun groupParticipantStatusLabelsCoverWechatStyleStates() {
        assertEquals("已邀请", groupParticipantStatusLabel("INVITED"))
        assertEquals("响铃中", groupParticipantStatusLabel("RINGING"))
        assertEquals("已加入 · 麦克风开 · 摄像头关", groupParticipantStatusLabel("JOINED", micEnabled = true, cameraEnabled = false))
        assertEquals("已拒绝", groupParticipantStatusLabel("DECLINED"))
        assertEquals(groupParticipantStatusLabel("DECLINED"), groupParticipantStatusLabel("REJECTED"))
        assertEquals("稍后处理", groupParticipantStatusLabel("IGNORED"))
        assertEquals("已离开", groupParticipantStatusLabel("LEFT"))
        assertEquals("连接中断", groupParticipantStatusLabel("DISCONNECTED"))
    }

    @Test
    fun groupCallMemberSummaryCountsWechatStyleStates() {
        assertEquals(
            "2 人已加入 · 1 人响铃 · 1 人待加入 · 1 人已拒绝 · 1 人稍后",
            groupCallMemberSummary(
                listOf("JOINED", "RINGING", "INVITED", "DECLINED", "IGNORED", "JOINED")
            )
        )
        assertEquals(
            groupCallMemberSummary(listOf("DECLINED")),
            groupCallMemberSummary(listOf("REJECTED"))
        )
        assertEquals("暂无成员", groupCallMemberSummary(emptyList()))
    }

    @Test
    fun groupCallMemberSummaryShowsMissedAndFailedInsteadOfInvitedFallback() {
        assertFalse(groupCallMemberSummary(listOf("MISSED", "FAILED")).contains("\u53d7\u9080"))
    }

    @Test
    fun groupCallEntrySubtitleCanUseSharedMemberStateSummary() {
        assertEquals(
            groupCallEntrySubtitle(joinedCount = 2, participantCount = 3),
            groupCallEntrySubtitle(listOf("joined", "JOINED", "INVITED"))
        )
    }

    @Test
    fun groupCallMissingInviteCountOnlyIncludesTerminalOrDismissedStates() {
        assertEquals(
            6,
            groupCallMissingInviteCount(
                listOf(
                    "JOINED",
                    "INVITED",
                    "RINGING",
                    "DECLINED",
                    "IGNORED",
                    "LEFT",
                    "DISCONNECTED",
                    "MISSED",
                    "FAILED"
                )
            )
        )
    }

    @Test
    fun groupCallMemberRowLabelIncludesNameStateAndMedia() {
        assertEquals(
            "Alice · 已加入 · 已静音 · 摄像头关",
            groupCallMemberRowLabel(
                displayName = "Alice",
                state = "JOINED",
                micEnabled = false,
                cameraEnabled = false
            )
        )
        assertEquals(
            "Bob · 已邀请",
            groupCallMemberRowLabel(
                displayName = "Bob",
                state = "INVITED",
                micEnabled = true,
                cameraEnabled = true
            )
        )
    }
}
