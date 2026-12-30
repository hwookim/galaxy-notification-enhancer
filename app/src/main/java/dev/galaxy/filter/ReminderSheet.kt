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
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext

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
