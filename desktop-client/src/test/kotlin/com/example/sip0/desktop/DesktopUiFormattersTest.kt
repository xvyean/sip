package com.example.sip0.desktop

import com.example.sip0.messaging.contract.GroupCallProductState
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test

class DesktopUiFormattersTest {
    @Test
    fun desktopAvatarInitialUsesFallback() {
        assertEquals("群", desktopAvatarInitial("群聊"))
        assertEquals("B", desktopAvatarInitial(" bob "))
        assertEquals("?", desktopAvatarInitial(""))
    }

    @Test
    fun desktopMessageStatusIsLocalized() {
        assertEquals("发送中", desktopMessageStatusLabel("PENDING"))
        assertEquals("上传中", desktopMessageStatusLabel("UPLOADING"))
        assertEquals("已发送", desktopMessageStatusLabel("SENT"))
        assertEquals("已送达", desktopMessageStatusLabel("DELIVERED"))
        assertEquals("已读", desktopMessageStatusLabel("READ"))
        assertEquals("失败", desktopMessageStatusLabel("FAILED"))
        assertEquals("CUSTOM", desktopMessageStatusLabel("CUSTOM"))
    }

    @Test
    fun desktopShortTimeUsesLocalHourMinute() {
        assertEquals("08:30", desktopShortMessageTime(1_767_256_200_000L, "UTC"))
        assertEquals("", desktopShortMessageTime(0L, "UTC"))
    }

    @Test
    fun desktopCallStateLabelsAreLocalized() {
        assertEquals("空闲", desktopCallStateLabel("IDLE"))
        assertEquals("正在呼叫", desktopCallStateLabel("TRYING"))
        assertEquals("对方振铃中", desktopCallStateLabel("RINGING"))
        assertEquals("通话中", desktopCallStateLabel("ESTABLISHED"))
        assertEquals("UNKNOWN", desktopCallStateLabel("UNKNOWN"))
    }

    @Test
    fun desktopCallStatusLabelsAreLocalized() {
        assertEquals("SIP 已就绪", desktopCallStatusLabel("SIP ready"))
        assertEquals("正在呼叫", desktopCallStatusLabel("Calling..."))
        assertEquals("正在发起视频通话", desktopCallStatusLabel("Starting video call..."))
        assertEquals("收到群视频邀请", desktopCallStatusLabel("Incoming group call"))
        assertEquals("群视频通话中", desktopCallStatusLabel("Group video active"))
        assertEquals("群通话失败：network", desktopCallStatusLabel("Group call failed: network"))
        assertEquals("自定义状态", desktopCallStatusLabel("自定义状态"))
    }

    @Test
    fun desktopGroupVideoPlaceholdersAreLocalized() {
        assertEquals(
            "群视频启动失败",
            desktopGroupVideoPlaceholderLabel(
                hasError = true,
                isStarting = false,
                hasPeer = true,
                isRemoteReady = true
            )
        )
        assertEquals(
            "群视频启动中",
            desktopGroupVideoPlaceholderLabel(
                hasError = false,
                isStarting = true,
                hasPeer = true,
                isRemoteReady = true
            )
        )
        assertEquals(
            "等待其他成员加入",
            desktopGroupVideoPlaceholderLabel(
                hasError = false,
                isStarting = false,
                hasPeer = false,
                isRemoteReady = true
            )
        )
        assertEquals(
            "等待对方视频",
            desktopGroupVideoPlaceholderLabel(
                hasError = false,
                isStarting = false,
                hasPeer = true,
                isRemoteReady = false
            )
        )
        assertEquals(
            "群视频通话中",
            desktopGroupVideoPlaceholderLabel(
                hasError = false,
                isStarting = false,
                hasPeer = true,
                isRemoteReady = true
            )
        )
    }

    @Test
    fun desktopGroupCallEntryLabelsDescribeJoinableAndInCallStates() {
        assertEquals("群视频通话正在进行", desktopGroupCallEntryTitle(inCall = false))
        assertEquals("你已在群视频通话中", desktopGroupCallEntryTitle(inCall = true))
        assertEquals("2 人已加入，4 人受邀", desktopGroupCallEntrySubtitle(joinedCount = 2, participantCount = 4))
    }

    @Test
    fun desktopGroupCallEntryLabelsFollowProductState() {
        assertEquals("收到群视频邀请", desktopGroupCallEntryTitle(GroupCallProductState.INCOMING_INVITE))
        assertEquals("群视频通话正在进行", desktopGroupCallEntryTitle(GroupCallProductState.INVITE_DISMISSED_BUT_ACTIVE))
        assertEquals("群视频通话正在进行", desktopGroupCallEntryTitle(GroupCallProductState.JOINABLE_FROM_CHAT))
        assertEquals("你已在群视频通话中", desktopGroupCallEntryTitle(GroupCallProductState.IN_CALL))
        assertEquals("你已在群视频通话中", desktopGroupCallEntryTitle(GroupCallProductState.MINIMIZED))
        assertEquals("群视频通话连接异常", desktopGroupCallEntryTitle(GroupCallProductState.DEGRADED))

        assertEquals("接听", desktopGroupCallEntryActionLabel(GroupCallProductState.INCOMING_INVITE))
        assertEquals("加入", desktopGroupCallEntryActionLabel(GroupCallProductState.INVITE_DISMISSED_BUT_ACTIVE))
        assertEquals("加入", desktopGroupCallEntryActionLabel(GroupCallProductState.JOINABLE_FROM_CHAT))
        assertEquals("查看", desktopGroupCallEntryActionLabel(GroupCallProductState.IN_CALL))
        assertEquals("查看", desktopGroupCallEntryActionLabel(GroupCallProductState.MINIMIZED))
        assertEquals("查看", desktopGroupCallEntryActionLabel(GroupCallProductState.DEGRADED))
    }

    @Test
    fun desktopGroupParticipantStatusLabelsCoverWechatStyleStates() {
        assertEquals("已邀请", desktopGroupParticipantStatusLabel("INVITED"))
        assertEquals("响铃中", desktopGroupParticipantStatusLabel("RINGING"))
        assertEquals("已加入 · 麦克风开 · 摄像头关", desktopGroupParticipantStatusLabel("JOINED", micEnabled = true, cameraEnabled = false))
        assertEquals("已拒绝", desktopGroupParticipantStatusLabel("DECLINED"))
        assertEquals(desktopGroupParticipantStatusLabel("DECLINED"), desktopGroupParticipantStatusLabel("REJECTED"))
        assertEquals("稍后处理", desktopGroupParticipantStatusLabel("IGNORED"))
        assertEquals("已离开", desktopGroupParticipantStatusLabel("LEFT"))
        assertEquals("连接中断", desktopGroupParticipantStatusLabel("DISCONNECTED"))
    }

    @Test
    fun desktopGroupCallMemberSummaryCountsWechatStyleStates() {
        assertEquals(
            "2 人已加入 · 1 人响铃 · 1 人待加入 · 1 人已拒绝 · 1 人稍后",
            desktopGroupCallMemberSummary(
                listOf("JOINED", "RINGING", "INVITED", "DECLINED", "IGNORED", "JOINED")
            )
        )
        assertEquals(
            desktopGroupCallMemberSummary(listOf("DECLINED")),
            desktopGroupCallMemberSummary(listOf("REJECTED"))
        )
        assertEquals("暂无成员", desktopGroupCallMemberSummary(emptyList()))
    }

    @Test
    fun desktopGroupCallMemberSummaryShowsMissedAndFailedInsteadOfInvitedFallback() {
        assertFalse(desktopGroupCallMemberSummary(listOf("MISSED", "FAILED")).contains("\u53d7\u9080"))
    }

    @Test
    fun desktopGroupCallEntrySubtitleCanUseSharedMemberStateSummary() {
        assertEquals(
            desktopGroupCallEntrySubtitle(joinedCount = 2, participantCount = 3),
            desktopGroupCallEntrySubtitle(listOf("joined", "JOINED", "INVITED"))
        )
    }

    @Test
    fun desktopGroupCallMissingInviteCountOnlyIncludesTerminalOrDismissedStates() {
        assertEquals(
            6,
            desktopGroupCallMissingInviteCount(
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
    fun desktopGroupCallMemberRowLabelIncludesNameStateAndMedia() {
        assertEquals(
            "Alice · 已加入 · 已静音 · 摄像头关",
            desktopGroupCallMemberRowLabel(
                displayName = "Alice",
                state = "JOINED",
                micEnabled = false,
                cameraEnabled = false
            )
        )
        assertEquals(
            "Bob · 已邀请",
            desktopGroupCallMemberRowLabel(
                displayName = "Bob",
                state = "INVITED",
                micEnabled = true,
                cameraEnabled = true
            )
        )
    }
}
