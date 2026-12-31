package dev.galaxy.filter

import android.app.TimePickerDialog
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import java.time.DayOfWeek
import java.time.LocalTime

private val weekdayLabels = listOf("월", "화", "수", "목", "금", "토", "일")
val QuietMode.scheduleLabel get() = if (!scheduled) "수동" else
    (if (days.size == 7) "매일" else days.sorted().joinToString("") { weekdayLabels[it.ordinal] }) +
        "  $start – " + (if (end < start) "다음 날 " else "") + end

@Composable
private fun ClockButton(label: String, value: LocalTime, select: (LocalTime) -> Unit) {
    val context = LocalContext.current
    OutlinedButton({
        TimePickerDialog(context, { _, h, m -> select(LocalTime.of(h, m)) },
            value.hour, value.minute, true).show()
    }) { Text("$label $value") }
}

@Composable
fun ModeEditor(original: QuietMode, store: FilterStore, ready: Boolean,
               close: () -> Unit, done: (String) -> Unit) {
    val app = LocalContext.current.applicationContext as FilterApp
    var mode by remember(original) { mutableStateOf(original) }
    var deleting by remember { mutableStateOf(false) }
    val creating = store.modes.none { it.id == mode.id }
    val current = mode.copy(name = mode.name.trim())
    val linked = store.sampleRules.any { it.modeId == mode.id }
    val active = app.sleep.configured && store.activeMode == mode.id
    val others = store.modes.filter { it.id != mode.id }
    val overlap = others.find { current.overlaps(it) }
    val error = when {
        current.name.isBlank() -> "모드 이름을 입력하세요."
        current.name in listOf("일반", "항상") || others.any { current.name.equals(it.name, true) } -> "이미 사용하는 이름이에요."
        !current.valid() -> "시작 요일과 서로 다른 시작·종료 시간을 선택하세요."
        overlap != null -> "${overlap.name} 모드와 시간이 겹쳐요."
        mode.scheduled && !ready && !original.scheduled -> "모드 관리에서 권한과 예외 채널을 먼저 확인하세요."
        else -> null
    }
    Sheet(if (creating) "모드 추가" else "모드 설정", close) {
        if (mode.id != SLEEP_ID) OutlinedTextField(mode.name, {
            if (it.length <= 20) mode = mode.copy(name = it)
        }, Modifier.fillMaxWidth().testTag("mode-name"), singleLine = true, label = { Text("모드 이름") })
        else Text("수면")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("자동 실행", Modifier.weight(1f))
            Switch(mode.scheduled, { mode = mode.copy(scheduled = it) }, Modifier.testTag("auto-mode"))
        }
        if (mode.scheduled) {
            Text("시작 요일", Modifier.fillMaxWidth())
            DayOfWeek.entries.chunked(4).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { day ->
                        val on = day in mode.days
                        FilterChip(on, {
                            mode = mode.copy(days = if (on) mode.days - day else mode.days + day)
                        }, { Text(weekdayLabels[day.ordinal]) }, Modifier.weight(1f))
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ClockButton("시작", mode.start) { mode = mode.copy(start = it) }
                ClockButton("종료", mode.end) { mode = mode.copy(end = it) }
            }
            Text(mode.scheduleLabel)
            Text("현재 시간이 예약에 포함되면 저장 즉시 시작해요. 수동 모드가 우선이에요.",
                style = MaterialTheme.typography.bodySmall)
        }
        if (error != null) Text(error, color = MaterialTheme.colorScheme.error)
        Action("모드 저장", error == null) {
            store.saveMode(current)
            app.scheduler.sync()
            done(current.id)
        }
        if (!creating && mode.id != SLEEP_ID) {
            if (active || linked) Text("삭제하려면 모드를 끄고 연결된 규칙을 다른 모드로 옮겨 주세요.",
                style = MaterialTheme.typography.bodySmall)
            TextButton({ deleting = true }, enabled = !active && !linked) { Text("모드 삭제") }
        }
    }
    if (deleting) AlertDialog(onDismissRequest = { deleting = false },
        title = { Text("${original.name} 모드를 삭제할까요?") },
        confirmButton = { TextButton({
            store.deleteMode(original.id)
            app.scheduler.sync()
            done(SLEEP_ID)
        }, enabled = !active && !linked) { Text("삭제") } },
        dismissButton = { TextButton({ deleting = false }) { Text("취소") } })
}
