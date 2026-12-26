package dev.galaxy.filter

import android.app.Notification

private val login = Regex("""[A-Za-z0-9](?:[A-Za-z0-9-]{0,37}[A-Za-z0-9])?(?:\[bot\])?""")

fun githubHandle(input: String): String? {
    val value = input.trim().removePrefix("@")
    return if (login.matches(value) && "--" !in value) "@$value" else null
}

object GitHubSender {
    // Only trust the actor position in known GitHub Mobile title templates.
    private val action = Regex(
        """^(@\S+)\s+(?:wrote a review comment on|commented on|reviewed|approved|""" +
            """requested changes on|requested your review (?:on|of)|mentioned you in|""" +
            """assigned you to|opened|closed|merged|reopened|replied to)\s+\S""",
        RegexOption.IGNORE_CASE
    )

    fun read(notification: Notification): Senders {
        val unknown = Senders(emptyList(), true, "계정 식별 실패", app = SourceApp.GITHUB)
        return try {
            val extras = notification.extras
            if (SenderExtractor.isSummary(notification) || notification.number > 1 ||
                extras.containsKey(Notification.EXTRA_MESSAGES) ||
                extras.containsKey(Notification.EXTRA_TEXT_LINES)) return unknown
            val titles = listOfNotNull(
                extras.getCharSequence(Notification.EXTRA_TITLE),
                extras.getCharSequence(Notification.EXTRA_TITLE_BIG)
            ).map { it.toString().trim() }.filter { it.isNotEmpty() }
            val actors = titles.map { title ->
                if (title.count { it == '@' } != 1) return unknown
                val actor = action.find(title)?.groupValues?.get(1) ?: return unknown
                githubHandle(actor) ?: return unknown
            }
            val name = actors.distinctBy { it.lowercase() }.singleOrNull() ?: return unknown
            Senders(listOf(name), false, "알림 제목", app = SourceApp.GITHUB)
        } catch (_: RuntimeException) {
            unknown
        }
    }
}
