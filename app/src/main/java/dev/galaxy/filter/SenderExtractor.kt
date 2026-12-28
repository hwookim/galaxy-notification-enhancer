package dev.galaxy.filter

import android.app.Notification
import android.app.Notification.MessagingStyle.Message

object SenderExtractor {
    const val SUMMARY = "그룹 요약"

    fun isSummary(notification: Notification) = notification.flags and Notification.FLAG_GROUP_SUMMARY != 0

    // A summary may cover children that are absent from its own message array.
    fun read(notification: Notification, groups: Set<String> = emptySet()): Senders {
        if (isSummary(notification))
            return Senders(emptyList(), true, SUMMARY)
        return try {
            val extras = notification.extras
            @Suppress("DEPRECATION")
            val raw = extras.getParcelableArray(Notification.EXTRA_MESSAGES)
                ?: return Senders(emptyList(), true, when {
                    extras.containsKey(Notification.EXTRA_TEXT_LINES) -> "여러 줄 알림"
                    extras.containsKey(Notification.EXTRA_BIG_TEXT) -> "긴 텍스트 알림"
                    else -> "메시지 배열 없음"
                })
            val messages = Message.getMessagesFromBundleArray(raw)
            val names = messages.mapNotNull {
                it.senderPerson?.name?.toString()?.trim()?.takeIf(String::isNotEmpty)
            }
            val incomplete = raw.isEmpty() || names.size != raw.size
            val group = extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION)
            // Never infer a channel from message text, sender names or a DM title.
            val channel = if (group) extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)
                ?.toString()?.trim()?.takeIf { it.startsWith("#") }?.let(::channelName) else null
            val groupOnly = !incomplete && groups.isNotEmpty() && group &&
                messages.all { onlyRegisteredGroup(it.text, groups) }
            Senders(names.distinctBy { it.lowercase() }, incomplete, "MessagingStyle · ${raw.size}건", groupOnly, channel = channel)
        } catch (_: RuntimeException) {
            Senders(emptyList(), true, "형식 오류")
        }
    }
}
