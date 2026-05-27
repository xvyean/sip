package com.example.sip0.messaging.contract

fun directConversationIdFor(userA: String, userB: String): String {
    return listOf(userA, userB).sorted().joinToString(separator = ":", prefix = "dm:")
}

fun groupConversationIdFor(groupId: String): String {
    return "group:$groupId"
}
