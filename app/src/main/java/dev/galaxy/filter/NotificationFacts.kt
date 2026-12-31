package dev.galaxy.filter

import android.app.Notification
import android.app.Notification.MessagingStyle.Message
import android.content.Context
import android.content.pm.PackageManager
import android.service.notification.StatusBarNotification

data class NotificationFacts(
    val packageName: String,
    val appLabel: String,
    val values: Map<RuleField, List<String>>,
    val senders: Senders,
    val profileSerial: Long? = null,
    val latestSender: String? = null
)

private const val MAX_ITEMS = 25
private const val MAX_FIELD_CHARS = 10_240

@Suppress("DEPRECATION")
private fun Context.labelFor(pkg: String): String = try {
    packageManager.getApplicationInfo(pkg, 0).loadLabel(packageManager)
        .toString().lineSequence().first().trim().take(80).ifEmpty { pkg }
} catch (_: PackageManager.NameNotFoundException) {
    pkg
} catch (_: RuntimeException) {
    pkg
}

fun extractFacts(context: Context, sbn: StatusBarNotification, groups: Set<String>): NotificationFacts? {
    val pkg = sbn.packageName
    val n = sbn.notification
    if (pkg.isNullOrBlank() || pkg == context.packageName || pkg == "dev.galaxy.filter" ||
        pkg == "dev.galaxy.filter.debug" || SenderExtractor.isSummary(n)) return null
    val app = SourceApp.entries.find { it.packageName == pkg } ?: SourceApp.OTHER
    val profile = if (sbn.user == android.os.Process.myUserHandle()) null else {
        val serial = try {
            context.getSystemService(android.os.UserManager::class.java).getSerialNumberForUser(sbn.user)
        } catch (_: SecurityException) { return null }
        if (serial < 0) return null
        serial
    }
    val label = if (app == SourceApp.OTHER) context.labelFor(pkg) else app.label
    var latest: String? = null
    fun facts(values: Map<RuleField, List<String>>, senders: Senders): NotificationFacts {
        if (profile == null) return NotificationFacts(pkg, label, values, senders, latestSender = latest)
        return NotificationFacts(pkg, "$label · 다른 프로필", values,
            senders.copy(app = SourceApp.OTHER, groupOnly = false, channel = null), profile, latest)
    }
    val values = linkedMapOf<RuleField, List<String>>()

    // Dropping part of a value or group would change exact and negative matches.
    fun add(field: RuleField, vararg raw: CharSequence?) {
        if (raw.size > MAX_ITEMS || raw.sumOf { it?.length ?: 0 } > MAX_FIELD_CHARS) return
        val entries = raw.mapNotNull { it?.toString()?.trim()?.takeIf(String::isNotEmpty) }.distinct()
        if (entries.isNotEmpty()) values[field] = entries
    }

    add(RuleField.CHANNEL, n.channelId)
    add(RuleField.CATEGORY, n.category)
    val unknown = Senders(emptyList(), true, "형식 오류", app = app)
    try {
        val extras = n.extras ?: return facts(values, unknown)
        @Suppress("DEPRECATION")
        val raw = extras.getParcelableArray(Notification.EXTRA_MESSAGES)
        if (raw != null && raw.size > MAX_ITEMS) return facts(values, unknown)
        val senders = when (app) {
            SourceApp.GITHUB -> GitHubSender.read(n)
            SourceApp.SLACK -> SenderExtractor.read(n, groups)
            SourceApp.OTHER -> SenderExtractor.read(n).copy(app = app, channel = null)
        }.takeUnless { it.names.any { name -> name.length > 500 } } ?: unknown
        if (!senders.incomplete) add(RuleField.SENDER, *senders.names.toTypedArray())
        add(RuleField.CONVERSATION, extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE))
        add(RuleField.SUBTEXT, extras.getCharSequence(Notification.EXTRA_SUB_TEXT))
        if (raw != null) {
            // MessagingStyle includes older messages and generated title/text summaries.
            val messages = Message.getMessagesFromBundleArray(raw)
            if (messages.size == raw.size && (messages.size == 1 || !senders.incomplete)) {
                latest = messages.lastOrNull()?.senderPerson?.name?.toString()?.trim()?.takeIf {
                    it.isNotEmpty() && it.length <= 500 && !senders.incomplete
                }
                add(RuleField.TEXT, messages.lastOrNull()?.text)
                if (app == SourceApp.SLACK && !senders.incomplete &&
                    extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION)) {
                    val handles = messages.mapNotNull { leadingHandle(it.text)?.let { name -> "@$name" } }
                    if (handles.size == messages.size) add(RuleField.GROUP, *handles.toTypedArray())
                }
            }
        } else {
            fun expanded(big: String, normal: String) = extras.getCharSequence(big)
                ?.takeIf { it.isNotBlank() } ?: extras.getCharSequence(normal)
            add(RuleField.TITLE, expanded(Notification.EXTRA_TITLE_BIG, Notification.EXTRA_TITLE))
            val lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            if (lines.isNullOrEmpty()) add(RuleField.TEXT, expanded(Notification.EXTRA_BIG_TEXT, Notification.EXTRA_TEXT))
            else if (lines.size <= MAX_ITEMS) add(RuleField.TEXT, *lines)
        }
        return facts(values, senders)
    } catch (_: RuntimeException) {
        return facts(emptyMap(), unknown)
    }
}
