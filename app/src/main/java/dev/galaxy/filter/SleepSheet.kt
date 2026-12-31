package dev.galaxy.filter

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay

private fun openAppNotifications(context: android.content.Context) {
    runCatching {
        context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
    }
}

@Composable
fun SleepSheet(store: FilterStore, reminders: Reminders, access: Boolean, settings: () -> Unit, close: () -> Unit) {
    val context = LocalContext.current
    val mode = (context.applicationContext as FilterApp).sleep
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        mode.refresh()
        if (!it) openAppNotifications(context)
    }
    fun open(intent: Intent) {
        runCatching { context.startActivity(intent) }.onFailure {
            context.startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }
    LaunchedEffect(mode.policyAccess) {
        if (mode.policyAccess) mode.prepareChannel()
    }
    LaunchedEffect(mode.configured) {
        if (mode.configured) {
            delay(1500)
            reminders.refresh()
        }
    }
    Sheet("수면 모드", close) {
        if (mode.configured) {
            Action("수면 모드 끄기") { mode.stop() }
            if (!store.sleeping) Text("시스템에서 활성 상태를 확인할 수 없어요. 껐다가 다시 켜 주세요.")
        }
        Text("전화와 알람은 허용하고 다른 알림은 무음으로 남겨요. 일반 규칙은 잠시 쉬어요.")
        val exceptions = store.sampleRules.filter { it.mode.includes(true) && it.enabled && (store.captureAll || it.direct) }
        Text("수면 예외 · ${exceptions.size}개", style = MaterialTheme.typography.titleMedium)
        exceptions.forEach { rule ->
            val condition = rule.conditions.joinToString(" · ") {
                if (it.field == RuleField.SENDER || it.field == RuleField.CONVERSATION) it.value else it.field.label
            }.ifEmpty { "앱 전체" }
            Text("${rule.appLabel} · $condition · ${rule.description}",
                Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyMedium)
        }
        Text("내 규칙에서 허용 또는 반복을 선택하고 적용 모드를 수면이나 항상으로 지정하세요.",
            style = MaterialTheme.typography.bodySmall)
        Text("보이스톡은 Android가 통화로 인식해야 울려요. 다른 통화 앱이나 기존 방해 금지 예외도 울릴 수 있어요.",
            style = MaterialTheme.typography.bodySmall)
        if (!access) Action("알림 접근 허용") { settings() }
        else if (!reminders.connected) Text("알림 서비스 연결을 기다리는 중이에요.")
        if (!mode.policyAccess) Action("방해 금지 접근 허용") {
            open(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
        } else {
            val manager = context.getSystemService(android.app.NotificationManager::class.java)
            if (!manager.areNotificationsEnabled()) {
                Action("알림 표시 허용") {
                    if (Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    else openAppNotifications(context)
                }
            }
            if (!mode.channelReady) Text("수면 예외 채널의 알림 소리와 방해 금지 예외를 허용하세요.")
            TextButton({ open(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                .putExtra(Settings.EXTRA_CHANNEL_ID, SLEEP_CHANNEL)) }) { Text("수면 예외 채널 설정") }
            if (!mode.configured) {
                Action("수면 모드 켜기", access && reminders.connected && mode.channelReady) { mode.start() }
            } else if (store.sleeping) {
                Action("수면 예외 테스트") { reminders.testSleep() }
                Text("잠들기 전에 잠금 화면에서 실제 소리와 진동을 확인하세요.", style = MaterialTheme.typography.bodySmall)
            }
        }
        mode.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        TextButton({ open(Intent(Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS)) }) { Text("시스템 방해 금지 설정") }
    }
}
