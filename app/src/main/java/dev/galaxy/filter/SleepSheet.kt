package dev.galaxy.filter

import android.Manifest
import android.content.Intent
import android.os.Build
import android.net.Uri
import java.util.UUID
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
    val app = context.applicationContext as FilterApp
    val mode = app.sleep
    var selected by remember { mutableStateOf(if (mode.configured) store.activeMode else SLEEP_ID) }
    var editing by remember { mutableStateOf<QuietMode?>(null) }
    val ready = access && reminders.connected && mode.policyAccess && mode.channelReady
    val profile = store.modes.firstOrNull { it.id == selected } ?: store.modes.first()
    editing?.let {
        ModeEditor(it, store, ready, { editing = null }) { id ->
            selected = id
            editing = null
        }
        return
    }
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
    Sheet("모드 관리", close) {
        if (mode.configured) {
            Action("${store.modeName(store.activeMode)} 모드 끄기") { app.scheduler.stopManually() }
            if (mode.automatic) Text("직접 끄면 이번 예약은 건너뛰어요.")
            else Text("직접 켠 모드는 직접 끌 때까지 유지돼요.")
            if (!store.sleeping) Text("시스템에서 활성 상태를 확인할 수 없어요. 껐다가 다시 켜 주세요.")
        }
        store.modes.forEach { item ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                TextButton({ selected = item.id }, Modifier.weight(1f)) {
                    Column(Modifier.fillMaxWidth()) {
                        Text((if (item.id == selected) "✓ " else "") + item.name)
                        Text(item.scheduleLabel, style = MaterialTheme.typography.bodySmall)
                    }
                }
                TextButton({ editing = item }) { Text("설정") }
            }
        }
        TextButton({ editing = QuietMode(id = UUID.randomUUID().toString(), name = "") }) { Text("모드 추가") }
        if (Build.VERSION.SDK_INT >= 31 && !reminders.exactAllowed) {
            TextButton({ open(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                Uri.parse("package:${context.packageName}"))) }) { Text("정확한 알람 허용 · 예약 지연 줄이기") }
        }
        Text("전화와 알람은 허용하고 다른 알림은 무음으로 남겨요. 일반 규칙은 잠시 쉬어요.")
        val exceptions = store.sampleRules.filter { it.appliesTo(profile.id) && it.enabled && (store.captureAll || it.direct) }
        Text("${profile.name} 예외 · ${exceptions.size}개", style = MaterialTheme.typography.titleMedium)
        exceptions.forEach { rule ->
            val condition = rule.conditions.joinToString(" · ") {
                if (it.field == RuleField.SENDER || it.field == RuleField.CONVERSATION) it.value else it.field.label
            }.ifEmpty { "앱 전체" }
            Text("${rule.appLabel} · $condition · ${rule.description}",
                Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyMedium)
        }
        Text("내 규칙에서 허용 또는 반복을 선택하고 적용할 모드를 고르세요. 항상은 모든 모드에 적용돼요.",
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
                Action("${profile.name} 모드 켜기", ready) { mode.start(profile.id) }
            } else if (store.sleeping) {
                Action("수면 예외 테스트") { reminders.testSleep() }
                Text("잠금 화면에서 실제 소리와 진동을 확인하세요.", style = MaterialTheme.typography.bodySmall)
            }
        }
        mode.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        TextButton({ open(Intent(Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS)) }) { Text("시스템 방해 금지 설정") }
    }
}
