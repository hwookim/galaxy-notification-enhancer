package dev.galaxy.filter

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

class SlackListener : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName != "com.Slack" || SenderExtractor.isSummary(sbn.notification)) return
        val store = (application as FilterApp).store
        val senders = SenderExtractor.read(sbn.notification, if (store.enabled) store.groups else emptySet())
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
