package com.example.sip0.monitor

import com.example.sip0.domain.model.MessageType

fun MessageType.displayLabel(): String {
    return when (this) {
        MessageType.TEXT -> "\u6587\u672c"
        MessageType.AUDIO -> "\u8bed\u97f3"
        MessageType.VIDEO -> "\u89c6\u9891"
        MessageType.FILE -> "\u6587\u4ef6"
    }
}

fun MessageMonitorSnapshot.sentTotalLabel(): String = "\u53d1\u9001 $totalSent"

fun MessageMonitorSnapshot.receivedTotalLabel(): String = "\u63a5\u6536 $totalReceived"
