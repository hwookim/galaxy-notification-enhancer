package dev.galaxy.filter

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sheet(title: String, close: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp)
            .padding(bottom = 16.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            content()
            TextButton(close, Modifier.fillMaxWidth()) { Text("취소") }
        }
    }
}

@Composable
fun Action(label: String, enabled: Boolean = true, perform: () -> Unit) {
    Button(perform, Modifier.fillMaxWidth().heightIn(min = 50.dp), enabled = enabled) { Text(label) }
}

@Composable
fun EditSheet(store: FilterStore, rule: Rule?, close: () -> Unit) {
    var input by remember { mutableStateOf(rule?.name.orEmpty()) }
    val duplicate = store.rules.any { it != rule && matches(it.name, input) }
    Sheet(if (rule == null) "발신인 추가" else "발신인 수정", close) {
        OutlinedTextField(input, { input = it }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("표시 이름") }, isError = duplicate)
        if (duplicate) Text("이미 등록된 이름입니다", color = MaterialTheme.colorScheme.error)
        Action("저장", input.isNotBlank() && !duplicate) {
            store.update(rule, Rule(input.trim(), rule?.enabled ?: true))
            close()
        }
        if (rule != null) TextButton({ store.update(rule, null); close() }) {
            Text("목록에서 삭제", color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
fun DetailSheet(store: FilterStore, event: Event, close: () -> Unit) {
    val names = event.senders.names
    val time = Instant.ofEpochMilli(event.time).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("MM.dd HH:mm:ss"))
    val status = if (event.blocked) "차단 요청" else "허용"
    Sheet(when (names.size) {
        0 -> "알 수 없음"
        1 -> names.first()
        else -> "발신인 ${names.size}명"
    }, close) {
        Text("$time · $status")
        Text("${event.senders.source} · ${event.verdict.label}", color = MaterialTheme.colorScheme.onSurfaceVariant)
        names.forEach { name ->
            val old = store.rules.find { matches(it.name, name) }
            if (names.size > 1) Text(name, fontWeight = FontWeight.Bold)
            Action(when (old?.enabled) {
                true -> "차단 끄기"
                false -> "차단 켜기"
                null -> "차단 목록에 추가"
            }) {
                store.update(old, old?.copy(enabled = !old.enabled) ?: Rule(name))
                close()
            }
        }
    }
}
