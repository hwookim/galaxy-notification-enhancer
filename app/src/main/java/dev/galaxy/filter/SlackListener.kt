package dev.galaxy.filter

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

// Keep the component name so upgrades retain notification access.
class SlackListener : NotificationListenerService() {
    private val reminders get() = (application as FilterApp).reminders
    private val store get() = (application as FilterApp).store

    override fun onListenerConnected() = reminders.connect(this)
    override fun onListenerDisconnected() = reminders.disconnect(this)

    override fun onDestroy() {
        reminders.disconnect(this)
        super.onDestroy()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        store.timing.removed(sbn.key)
        if (reminders.watches(sbn.packageName)) reminders.refresh(sbn.key)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName) return
        if (!store.captureAll && sbn.packageName != SourceApp.SLACK.packageName &&
            sbn.packageName != SourceApp.GITHUB.packageName) return
        val facts = extractFacts(this, sbn, if (store.enabled) store.groups else emptySet()) ?: return
        if (!store.captureAll && facts.profileSerial != null) return
        val decision = store.evaluate(facts, sbn.isClearable, reminders.rules)
        val now = System.currentTimeMillis()
        var verdict = store.timing.apply(decision, sbn.key, now) { delay ->
            snoozeNotification(sbn.key, delay)
        }
        if (verdict.blocked) {
            try {
                cancelNotification(sbn.key)
            } catch (_: SecurityException) {
                verdict = Verdict.ERROR
            }
        }
        store.record(Event(now, facts.senders, verdict, facts.takeIf { store.captureAll }))
        if (reminders.watches(sbn.packageName)) reminders.refresh()
    }
}
