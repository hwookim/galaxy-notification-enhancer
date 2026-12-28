package dev.galaxy.filter

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.StatusBarNotification
import androidx.compose.runtime.*
import org.json.JSONArray
import org.json.JSONObject

const val REMINDER_CHANNEL = "slack_reminders"
private const val STOP = "dev.galaxy.filter.STOP"
private const val TEST_ID = 1

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val reminders = (context.applicationContext as FilterApp).reminders
        if (intent.action == STOP) reminders.silence(intent.getIntExtra("id", -1))
        else reminders.refresh()
    }
}

class Reminders(private val app: FilterApp, private val store: FilterStore) {
    private val prefs = app.getSharedPreferences("reminders", Context.MODE_PRIVATE)
    private val notifications = app.getSystemService(NotificationManager::class.java)
    private val alarms = app.getSystemService(AlarmManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val tick = Runnable { refresh() }
    private val wake = PendingIntent.getBroadcast(app, 0, Intent(app, ReminderReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE)
    private val queue = ReminderQueue()
    private var listener: SlackListener? = null
    var rules by mutableStateOf(JSONArray(prefs.getString("rules", "[]")).let { rows ->
        List(rows.length()) { i ->
            val row = rows.getJSONObject(i)
            ReminderRule(row.getString("name"), row.getInt("minutes"), row.getBoolean("enabled"))
        }
    })
        private set

    var postAllowed by mutableStateOf(false)
        private set
    var exactAllowed by mutableStateOf(false)
        private set

    init {
        // Notifications can survive a process restart, unlike the in-memory queue.
        notifications.activeNotifications.filter { it.notification.channelId == REMINDER_CHANNEL }
            .forEach { notifications.cancel(it.id) }
        notifications.createNotificationChannel(NotificationChannel(
            REMINDER_CHANNEL, "Slack 반복 알림", NotificationManager.IMPORTANCE_HIGH
        ).apply { enableVibration(true) })
    }

    fun update(old: ReminderRule?, new: ReminderRule?) {
        val next = rules.toMutableList()
        if (old != null) next.remove(old)
        if (new != null) next.add(new)
        rules = next
        val data = JSONArray(next.map {
            JSONObject().put("name", it.name).put("minutes", it.minutes).put("enabled", it.enabled)
        })
        prefs.edit().putString("rules", data.toString()).apply()
        refresh()
    }

    fun connect(service: SlackListener) {
        listener = service
        refresh()
    }

    fun disconnect(service: SlackListener) {
        if (listener !== service) return
        listener = null
        refresh()
    }

    private fun canPost() = notifications.areNotificationsEnabled() &&
        notifications.getNotificationChannel(REMINDER_CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE

    private fun canScheduleExact() = Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()

    fun silence(id: Int) {
        queue.silence(id)
        notifications.cancel(id)
        schedule()
    }

    // Check the live Slack notifications again before every alert, including
    // after Doze or a delayed alarm. Never persist text, keys or PendingIntents.
    fun refresh(removed: String? = null) {
        postAllowed = canPost()
        exactAllowed = canScheduleExact()
        val active = if (listener != null && rules.any { it.enabled } && postAllowed) {
            try {
                listener?.activeNotifications.orEmpty()
            } catch (_: SecurityException) {
                emptyArray()
            }
        } else emptyArray()
        sync(active, removed)
    }

    private fun sync(active: Array<out StatusBarNotification>, removed: String? = null) {
        val pending = mutableMapOf<String, ReminderRule>()
        val targets = mutableMapOf<String, PendingIntent?>()
        for (sbn in active) {
            if (sbn.packageName != SourceApp.SLACK.packageName || sbn.key == removed ||
                SenderExtractor.isSummary(sbn.notification)) continue
            val senders = SenderExtractor.read(sbn.notification, if (store.enabled) store.groups else emptySet())
            val verdict = decide(store.enabled, store.rules, senders, sbn.isClearable)
            val rule = reminderFor(senders, verdict, rules) ?: continue
            pending[sbn.key] = rule
            targets[sbn.key] = sbn.notification.contentIntent
        }
        val now = SystemClock.elapsedRealtime()
        queue.reconcile(pending, now) { notifications.cancel(it) }
        queue.fire(now) { key, id, rule -> post(id, rule.name, targets[key]) }
        schedule()
    }

    private fun schedule() {
        handler.removeCallbacks(tick)
        alarms.cancel(wake)
        val due = queue.next ?: return
        // A handler also covers short intervals while the device is awake.
        handler.postDelayed(tick, (due - SystemClock.elapsedRealtime()).coerceAtLeast(0L))
        if (canScheduleExact()) {
            try {
                alarms.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, due, wake)
                return
            } catch (_: SecurityException) {
                // Permission may have changed since the check.
            }
        }
        alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, due, wake)
    }

    fun test() = post(TEST_ID, null, null)

    private fun post(id: Int, name: String?, target: PendingIntent?) {
        if (Build.VERSION.SDK_INT >= 33 &&
            app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val builder = Notification.Builder(app, REMINDER_CHANNEL)
            .setSmallIcon(R.drawable.filter_bell)
            .setContentTitle(if (name == null) "Slack 반복 알림 테스트" else "Slack · $name")
            .setContentText(if (name == null) "소리와 진동을 확인하세요." else "Slack 알림이 남아 있습니다.")
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
        if (name == null) builder.setTimeoutAfter(15_000)
        else {
            target?.let { builder.setContentIntent(it) }
            val stop = PendingIntent.getBroadcast(app, id,
                Intent(app, ReminderReceiver::class.java).setAction(STOP).putExtra("id", id),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            builder.addAction(Notification.Action.Builder(null, "이번 반복 중지", stop).build())
        }
        try {
            notifications.notify(id, builder.build())
        } catch (_: SecurityException) {
            postAllowed = false
        }
    }
}
