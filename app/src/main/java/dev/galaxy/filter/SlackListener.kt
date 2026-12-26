package dev.galaxy.filter

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

// Keep the component name so upgrades retain notification access.
class SlackListener : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val app = SourceApp.entries.find { it.packageName == sbn.packageName } ?: return
        if (SenderExtractor.isSummary(sbn.notification)) return
        val store = (application as FilterApp).store
        val senders = when (app) {
            SourceApp.SLACK -> SenderExtractor.read(sbn.notification, if (store.enabled) store.groups else emptySet())
            SourceApp.GITHUB -> GitHubSender.read(sbn.notification)
        }
        var verdict = decide(store.enabled, store.rules, senders, sbn.isClearable)
        if (verdict.blocked) {
            try {
                cancelNotification(sbn.key)
            } catch (_: SecurityException) {
                verdict = Verdict.ERROR
            }
        }
        store.record(Event(System.currentTimeMillis(), senders, verdict))
    }
}
