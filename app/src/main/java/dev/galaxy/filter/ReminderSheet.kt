package dev.galaxy.filter

import android.Manifest
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

@Composable
fun ReminderSheet(reminders: Reminders, access: Boolean, initialName: String?,
                  accessSettings: () -> Unit, close: () -> Unit) {
    var selected by remember { mutableStateOf(reminders.rules.find { matches(it.name, initialName.orEmpty()) }) }
    var name by remember { mutableStateOf(initialName.orEmpty()) }
    var minutes by remember { mutableStateOf((selected?.minutes ?: 5).toString()) }
    val interval = minutes.toIntOrNull()
    val duplicate = reminders.rules.any { it != selected && matches(it.name, name) }

    Sheet("Slack 반복 알림", close) {
        Text("원본 알림이 남아 있으면 다시 알려요. 알림을 지우면 멈춥니다.",
            style = MaterialTheme.typography.bodyMedium)
        if (!access) OutlinedButton(accessSettings) { Text("알림 접근 허용하기") }
        ReminderControls(reminders)
        reminders.rules.forEach { rule ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton({
                    selected = rule
                    name = rule.name
                    minutes = rule.minutes.toString()
                }, Modifier.weight(1f)) { Text("${rule.name} · ${rule.minutes}분마다") }
                Switch(rule.enabled, {
                    val updated = rule.copy(enabled = it)
                    if (selected == rule) selected = updated
                    reminders.update(rule, updated)
                })
            }
        }
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("Slack 표시 이름") }, isError = duplicate)
        if (duplicate) Text("이미 등록된 이름입니다", color = MaterialTheme.colorScheme.error)
        OutlinedTextField(minutes, { input ->
            if (input.length <= 2 && input.all(Char::isDigit)) minutes = input
        }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("반복 간격 (1~60분)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            isError = interval == null || interval !in 1..60)
        Text("필터링 스위치와 별도로 작동합니다. 절전 모드에서 늦어지거나 방해금지 모드에서 무음일 수 있어요.",
            style = MaterialTheme.typography.bodySmall)
        Action(if (selected == null) "반복 알림 추가" else "변경 저장",
            name.isNotBlank() && !duplicate && interval != null && interval in 1..60) {
            reminders.update(selected, ReminderRule(name.trim(), requireNotNull(interval), selected?.enabled ?: true))
            close()
        }
        selected?.let { old ->
            TextButton({ reminders.update(old, null); close() }) {
                Text("반복 알림 삭제", color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
fun ReminderControls(reminders: Reminders) {
    val context = LocalContext.current
    val pkg = Uri.parse("package:${context.packageName}")
    fun open(intent: Intent) {
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg))
        }
    }

    fun channel() = open(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        .putExtra(Settings.EXTRA_CHANNEL_ID, REMINDER_CHANNEL))

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        reminders.refresh()
        if (!it) open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
    }

    if (!reminders.postAllowed) {
        Action("반복 알림 허용하기") {
            if (Build.VERSION.SDK_INT >= 33 && !context.getSystemService(NotificationManager::class.java)
                    .areNotificationsEnabled()) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            else channel()
        }
    } else {
        Row {
            TextButton({ reminders.test() }) { Text("테스트 알림") }
            TextButton({ channel() }) { Text("소리·진동 설정") }
        }
    }
    if (Build.VERSION.SDK_INT >= 31 && !reminders.exactAllowed) {
        TextButton({ open(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkg)) }) {
            Text("정확한 알람 허용 · 지연 줄이기")
        }
    }
}
