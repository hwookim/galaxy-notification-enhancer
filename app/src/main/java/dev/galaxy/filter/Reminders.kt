package dev.galaxy.filter

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.StatusBarNotification
import androidx.compose.runtime.*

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
    private val notifications = app.getSystemService(NotificationManager::class.java)
    private val alarms = app.getSystemService(AlarmManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val tick = Runnable { refresh() }
    private val wake = PendingIntent.getBroadcast(app, 0, Intent(app, ReminderReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE)
    private val queue = ReminderQueue()
    private val relays = mutableMapOf<String, Int>()
    private var nextRelay = -100
    var connected by mutableStateOf(false)
        private set
    private var listener: SlackListener? = null
    var postAllowed by mutableStateOf(false)
        private set
    var exactAllowed by mutableStateOf(false)
        private set

    init {
        // Notifications can survive a process restart, unlike the in-memory queue.
        notifications.activeNotifications.filter { it.notification.channelId == REMINDER_CHANNEL || it.notification.channelId == SLEEP_CHANNEL || it.notification.channelId?.startsWith("step_") == true }
            .forEach { notifications.cancel(it.id) }
        notifications.createNotificationChannel(NotificationChannel(
            REMINDER_CHANNEL, "반복 알림", NotificationManager.IMPORTANCE_HIGH
        ).apply { enableVibration(true) })
    }

    fun connect(service: SlackListener) {
        listener = service
        connected = true
        app.scheduler.sync()
        refresh()
    }

    fun disconnect(service: SlackListener) {
        if (listener !== service) return
        listener = null
        connected = false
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

    private fun watchesRule(rule: SampleRule) =
        (if (store.sleeping) rule.appliesTo(store.activeMode) else rule.mode.includes(false)) && (store.captureAll || rule.direct) && rule.enabled && rule.action == RuleAction.REPEAT

    fun watches(pkg: String) = store.sampleRules.any { it.packageName == pkg && watchesRule(it) }

    // Check the live notifications again before every alert, including
    // after Doze or a delayed alarm. Never persist text, keys or PendingIntents.
    fun refresh(removed: String? = null) {
        if (app.sleep.configured) app.sleep.refresh()
        if (!store.sleeping) {
            relays.values.forEach { notifications.cancel(it) }
            relays.clear()
        }
        postAllowed = canPost()
        exactAllowed = canScheduleExact()
        val hasRules = store.sampleRules.any(::watchesRule)
        val active = if (listener != null && hasRules && (if (store.sleeping) app.sleep.channelReady else postAllowed)) {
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
            if (store.sleeping && sbn.postTime < app.sleep.started) continue
            if (sbn.key == removed || !watches(sbn.packageName)) continue
            val facts = extractFacts(app, sbn, if (store.enabled) store.groups else emptySet()) ?: continue
            val rule = store.evaluate(facts, sbn.isClearable).reminder ?: continue
            pending[sbn.key] = rule
            targets[sbn.key] = sbn.notification.contentIntent
        }
        val now = SystemClock.elapsedRealtime()
        queue.reconcile(pending, now) { notifications.cancel(it) }
        queue.fire(now) { key, id, rule -> post(id, rule, targets[key]) }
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

    fun removeRelay(key: String) {
        relays.remove(key)?.let { notifications.cancel(it) }
    }

    fun relay(sbn: StatusBarNotification, label: String) {
        if (!store.sleeping || sbn.postTime < app.sleep.started) return
        val id = relays.getOrPut(sbn.key) { nextRelay-- }
        post(id, null, sbn.notification.contentIntent, label)
    }

    private fun stepChannel(level: AlertLevel, quiet: Boolean): String {
        val id = "step_${level.name}_$quiet"
        val existing = notifications.getNotificationChannel(id)
        if (existing == null || (quiet && !existing.canBypassDnd())) {
            val label = if (level == AlertLevel.ALARM) "알람음" else "긴 진동"
            val channel = NotificationChannel(id, "$label · ${if (quiet) "모드" else "일반"}",
                NotificationManager.IMPORTANCE_HIGH).apply {
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 700, 250, 700, 250, 900)
                if (level == AlertLevel.ALARM) {
                    setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
                        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build())
                } else setSound(null, null)
                if (quiet && notifications.isNotificationPolicyAccessGranted) setBypassDnd(true)
            }
            notifications.createNotificationChannel(channel)
        }
        return if (quiet && notifications.getNotificationChannel(id)?.canBypassDnd() != true)
            SLEEP_CHANNEL else id
    }

    fun testStep(level: AlertLevel) {
        post(3, null, null, "단계별 반복 테스트", level)
    }

    fun testSleep() = post(2, null, null, "수면 예외 테스트")

    fun test() = post(TEST_ID, null, null)

    private fun post(id: Int, rule: ReminderRule?, target: PendingIntent?, relay: String? = null, testLevel: AlertLevel? = null) {
        if (Build.VERSION.SDK_INT >= 33 &&
            app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val level = testLevel ?: rule?.level ?: AlertLevel.NORMAL
        val quiet = if (testLevel != null) store.sleeping else relay != null || rule?.sleep == true
        val base = if (quiet) SLEEP_CHANNEL else REMINDER_CHANNEL
        val channel = if (level == AlertLevel.NORMAL) base else
            runCatching { stepChannel(level, quiet) }.getOrDefault(base)
        // Replace a previous stage explicitly so Android uses the new channel.
        if (level != AlertLevel.NORMAL) notifications.cancel(id)
        val builder = Notification.Builder(app, channel)
            .setSmallIcon(R.drawable.filter_bell)
            .setContentTitle(relay ?: rule?.name ?: "반복 알림 테스트")
            .setContentText(if (rule == null && id >= 0) "소리와 진동을 확인하세요." else "확인할 알림이 남아 있습니다.")
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
        target?.let { builder.setContentIntent(it) }
        if (rule == null) builder.setTimeoutAfter(30_000)
        else {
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
