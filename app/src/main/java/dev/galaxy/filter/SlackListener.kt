package dev.galaxy.filter

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

// Keep the component name so upgrades retain notification access.
class SlackListener : NotificationListenerService() {
    private val reminders get() = (application as FilterApp).reminders

    override fun onListenerConnected() = reminders.connect(this)
    override fun onListenerDisconnected() = reminders.disconnect(this)

    override fun onDestroy() {
        reminders.disconnect(this)
        super.onDestroy()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (sbn.packageName == SourceApp.SLACK.packageName && reminders.rules.isNotEmpty()) {
            reminders.refresh(sbn.key)
        }
    }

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
        if (app == SourceApp.SLACK && reminders.rules.isNotEmpty()) reminders.refresh()
    }
}
