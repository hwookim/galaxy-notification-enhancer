package dev.galaxy.filter

import android.content.Context
import android.os.SystemClock
import java.security.MessageDigest

// Called only for posted notifications. Scanning active notifications for reminders
// must never start a window, consume a return marker or snooze a notification.
internal class NotificationTiming(context: Context) {
    private data class Window(val until: Long, var first: String?)
    private val windows = mutableMapOf<SampleRule, Window>()
    private val returns = context.getSharedPreferences("pendingSnoozes", Context.MODE_PRIVATE)

    fun reset() = windows.clear()
    fun retain(rules: List<SampleRule>) = windows.keys.retainAll(rules.toSet())

    fun removed(key: String) {
        windows.values.forEach { if (it.first == key) it.first = null }
    }

    // The system may repost a snoozed notification after a listener restart.
    // Keep a one-shot marker independent of edits, without storing the raw key.
    private fun marker(key: String) = android.util.Base64.encodeToString(
        MessageDigest.getInstance("SHA-256").digest(key.toByteArray()), android.util.Base64.NO_WRAP)

    fun apply(decision: Decision, key: String, now: Long, elapsed: Long = SystemClock.elapsedRealtime(),
              snooze: (Long) -> Unit): Verdict {
        val pending = returns.all
        val id = if (pending.isNotEmpty() || decision.timing?.action == RuleAction.BATCH) marker(key) else null
        val returning = id != null && pending.containsKey(id)
        if (returning) returns.edit().remove(id).apply()
        val rule = decision.timing ?: return decision.verdict
        if (returning) return Verdict.DELIVERED

        val window = windows[rule]?.takeIf { elapsed < it.until }
        val deadline = window?.until ?: (elapsed + rule.minutes * 60_000L)
        if (rule.action == RuleAction.COOLDOWN) {
            if (window == null) windows[rule] = Window(deadline, key)
            // Cancelling an in-place update would also delete the first message.
            return if (window == null || window.first == key) decision.verdict else Verdict.COOLDOWN
        }
        if (rule.action != RuleAction.BATCH) return decision.verdict

        val edit = returns.edit()
        val stale = pending.filterValues { it is Long && it < now - 86_400_000L }
        stale.keys.forEach { edit.remove(it) }
        if (pending.size - stale.size >= 500) return Verdict.DEFER_ERROR
        val delay = deadline - elapsed
        // Persist before handing off to Android so process death cannot loop a repost.
        if (!edit.putLong(requireNotNull(id), now + delay).commit()) return Verdict.DEFER_ERROR
        return try {
            snooze(delay)
            windows[rule] = Window(deadline, null)
            Verdict.DEFERRED
        } catch (_: SecurityException) {
            returns.edit().remove(id).apply()
            Verdict.DEFER_ERROR
        }
    }
}
