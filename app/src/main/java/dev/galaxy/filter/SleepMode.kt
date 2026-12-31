package dev.galaxy.filter

import android.app.AutomaticZenRule
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Build
import android.service.notification.Condition
import android.service.notification.ZenPolicy
import androidx.compose.runtime.*

const val SLEEP_CHANNEL = "sleep_exceptions"

internal fun sleepPolicy(): ZenPolicy = ZenPolicy.Builder().disallowAllSounds()
    .allowCalls(ZenPolicy.PEOPLE_TYPE_ANYONE).allowAlarms(true)
    .showInNotificationList(true).apply {
        if (Build.VERSION.SDK_INT >= 35) allowPriorityChannels(true)
    }.build()

class SleepMode(private val app: FilterApp) {
    private val manager = app.getSystemService(NotificationManager::class.java)
    private val prefs = app.getSharedPreferences("sleep", Context.MODE_PRIVATE)
    private val uri = Uri.parse("condition://${app.packageName}/sleep")
    private val activity = ComponentName(app, MainActivity::class.java)
    private val title = "Notification Enhancer · 모드"
    val automatic get() = configured && prefs.getBoolean("auto", false)
    var policyAccess by mutableStateOf(false)
        private set
    var channelReady by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var configured by mutableStateOf(prefs.contains("id"))
        private set
    val started get() = prefs.getLong("since", Long.MAX_VALUE)

    // Only manage our own rule. Never restore a snapshot over another mode.
    private fun ownRule() = manager.automaticZenRules.entries.firstOrNull {
        it.value.conditionId == uri && it.value.configurationActivity == activity &&
            (!configured || it.key == prefs.getString("id", null))
    }

    fun prepareChannel() {
        if (!manager.isNotificationPolicyAccessGranted) return
        runCatching {
            manager.createNotificationChannel(NotificationChannel(SLEEP_CHANNEL, "수면 예외",
                NotificationManager.IMPORTANCE_HIGH).apply {
                enableVibration(true)
                setBypassDnd(true)
            })
        }
        refresh()
    }

    fun refresh() {
        policyAccess = manager.isNotificationPolicyAccessGranted
        val channel = manager.getNotificationChannel(SLEEP_CHANNEL)
        channelReady = manager.areNotificationsEnabled() && channel != null && channel.canBypassDnd() &&
            channel.importance >= NotificationManager.IMPORTANCE_DEFAULT && channel.sound != null
        if (!policyAccess || !configured) {
            app.store.sleeping = false
            return
        }
        try {
            app.store.activeMode = prefs.getString("profile", null) ?: SLEEP_ID
            val rule = ownRule()
            val priority = manager.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_PRIORITY
            val active = rule != null && rule.value.isEnabled && priority &&
                (Build.VERSION.SDK_INT < 35 || manager.getAutomaticZenRuleState(rule.key) == Condition.STATE_TRUE)
            app.store.sleeping = active
            if (rule == null) forget()
        } catch (_: RuntimeException) {
            app.store.sleeping = false
            error = "방해 금지 설정에서 앱의 규칙을 확인하세요."
        }
    }

    fun switchAutomatic(profile: String) {
        if (!automatic) return
        app.store.activeMode = profile
        prefs.edit().putString("profile", profile).putLong("since", System.currentTimeMillis()).apply()
        app.reminders.refresh()
    }

    fun start(profile: String = SLEEP_ID, automatic: Boolean = false) {
        refresh()
        if (!policyAccess || !channelReady || configured || !app.reminders.connected) return
        if (manager.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL) {
            error = "다른 방해 금지 모드가 켜져 있어요. 먼저 해당 모드를 확인하세요."
            return
        }
        try {
            app.store.activeMode = profile
            val id = ownRule()?.key ?: manager.addAutomaticZenRule(AutomaticZenRule(
                title, null, activity, uri, sleepPolicy(), NotificationManager.INTERRUPTION_FILTER_PRIORITY, true))
            prefs.edit().putString("id", id).putString("profile", profile).putBoolean("auto", automatic)
                .putLong("since", System.currentTimeMillis()).apply()
            configured = true
            manager.setAutomaticZenRuleState(id, Condition(uri, title, Condition.STATE_TRUE))
            error = null
            app.store.timing.reset()
            app.reminders.refresh()
        } catch (_: RuntimeException) {
            stop()
            error = "모드를 시작하지 못했어요. 방해 금지 설정을 확인하세요."
        }
    }

    private fun forget() {
        configured = false
        prefs.edit().clear().apply()
        app.store.sleeping = false
    }

    fun stop() {
        try {
            val rule = ownRule()
            if (rule != null && !manager.removeAutomaticZenRule(rule.key)) {
                error = "방해 금지 설정에서 앱의 규칙을 꺼 주세요."
                return
            }
            forget()
            error = null
        } catch (_: RuntimeException) {
            error = "방해 금지 접근을 다시 허용하거나 시스템에서 앱의 방해 금지 규칙을 꺼 주세요."
        }
        app.reminders.refresh()
    }
}
