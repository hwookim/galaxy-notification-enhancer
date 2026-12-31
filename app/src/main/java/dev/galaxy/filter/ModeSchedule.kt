package dev.galaxy.filter

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZonedDateTime

const val SLEEP_ID = "sleep"

data class QuietMode(
    val id: String = SLEEP_ID,
    val name: String = "수면",
    val scheduled: Boolean = false,
    val days: Set<DayOfWeek> = DayOfWeek.entries.toSet(),
    val start: LocalTime = LocalTime.of(23, 0),
    val end: LocalTime = LocalTime.of(7, 0)
) {
    fun valid() = name.isNotBlank() && id.isNotBlank() && (!scheduled || (days.isNotEmpty() && start != end))

    fun overlaps(other: QuietMode): Boolean {
        if (!scheduled || !other.scheduled) return false
        fun LocalTime.minutes() = hour * 60 + minute
        fun QuietMode.ranges() = days.map {
            val from = it.ordinal * 1440 + start.minutes()
            from until from + (end.minutes() - start.minutes() + 1440) % 1440
        }
        return ranges().any { a -> other.ranges().any { b ->
            listOf(-10080, 0, 10080).any { offset ->
                a.first <= b.last + offset && b.first + offset <= a.last
            }
        } }
    }
}

data class ModeWindow(val id: String, val start: Long, val end: Long) {
    val token get() = "$id:$start"
}

fun windows(modes: List<QuietMode>, now: ZonedDateTime): List<ModeWindow> = buildList {
    for (mode in modes.filter { it.scheduled && it.valid() }) {
        for (offset in -1L..7L) {
            val date = now.toLocalDate().plusDays(offset)
            if (date.dayOfWeek !in mode.days) continue
            val until = if (mode.end < mode.start) date.plusDays(1) else date
            val start = date.atTime(mode.start).atZone(now.zone).toInstant().toEpochMilli()
            val end = until.atTime(mode.end).atZone(now.zone).toInstant().toEpochMilli()
            if (start < end) add(ModeWindow(mode.id, start, end))
        }
    }
}

fun encodeModes(modes: List<QuietMode>) = JSONArray(modes.map {
    JSONObject().put("id", it.id).put("name", it.name).put("scheduled", it.scheduled)
        .put("days", JSONArray(it.days.map { day -> day.value }))
        .put("start", it.start.toString()).put("end", it.end.toString())
}).toString()

fun decodeModes(data: String?): List<QuietMode> {
    val rows = runCatching { JSONArray(data ?: "[]") }.getOrNull() ?: return listOf(QuietMode())
    val modes = (0 until rows.length()).mapNotNull { i ->
        runCatching {
            val row = rows.getJSONObject(i)
            val days = row.getJSONArray("days")
            QuietMode(row.getString("id"), row.getString("name"), row.getBoolean("scheduled"),
                (0 until days.length()).map { DayOfWeek.of(days.getInt(it)) }.toSet(),
                LocalTime.parse(row.getString("start")), LocalTime.parse(row.getString("end")))
        }.getOrNull()?.takeIf { it.valid() }
    }.distinctBy { it.id }
    return if (modes.any { it.id == SLEEP_ID }) modes else listOf(QuietMode()) + modes
}

private const val TRANSITION = "dev.galaxy.filter.MODE_TRANSITION"

class ModeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            TRANSITION, Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_MY_PACKAGE_REPLACED,
            "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED" ->
                (context.applicationContext as FilterApp).scheduler.sync(intent.action == Intent.ACTION_BOOT_COMPLETED)
        }
    }
}

class ModeScheduler(private val app: FilterApp) {
    private val alarms = app.getSystemService(AlarmManager::class.java)
    private val alarm = PendingIntent.getBroadcast(app, 0, Intent(app, ModeReceiver::class.java).setAction(TRANSITION),
        PendingIntent.FLAG_IMMUTABLE)
    private val prefs = app.getSharedPreferences("schedule", Context.MODE_PRIVATE)

    fun stopManually() {
        val now = ZonedDateTime.now()
        val instant = now.toInstant().toEpochMilli()
        val current = windows(app.store.modes, now).firstOrNull { instant in it.start until it.end }
        prefs.edit().putString("skip", current?.token).apply()
        app.sleep.stop()
    }

    fun sync(boot: Boolean = false) {
        val now = ZonedDateTime.now()
        val time = now.toInstant().toEpochMilli()
        val slots = windows(app.store.modes, now)
        val current = slots.firstOrNull { time in it.start until it.end }
        val next = slots.flatMap { listOf(it.start, it.end) }.filter { it > time }.minOrNull()
        val mode = app.sleep
        mode.refresh()
        val target = current?.takeUnless { it.token == prefs.getString("skip", null) }
        // A reboot can leave a registered DND rule without its active condition.
        if (mode.automatic && (target == null || (boot && !app.store.sleeping))) mode.stop()
        if (target != null && (!mode.configured || mode.automatic)) {
            if (mode.configured && app.store.activeMode != target.id) mode.switchAutomatic(target.id)
            if (!mode.configured) mode.start(target.id, automatic = true)
        }
        // Listener binding and DND state changes may lag boot or the alarm callback.
        val retry = (target != null && !mode.configured) || (mode.automatic && target == null)
        val due = if (retry) minOf(time + 300_000L, next ?: Long.MAX_VALUE) else next
        if (due == null) {
            alarms.cancel(alarm)
            return
        }
        if (Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()) {
            try {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, due, alarm)
                return
            } catch (_: SecurityException) {
                // Permission may have been revoked since the check.
            }
        }
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, due, alarm)
    }
}
