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
fun EditSheet(store: FilterStore, rule: Rule?, initialApp: SourceApp, close: () -> Unit) {
    var input by remember { mutableStateOf(rule?.name.orEmpty()) }
    var app by remember { mutableStateOf(initialApp) }
    val github = app == SourceApp.GITHUB
    val name = if (github) githubHandle(input) else input.trim().ifEmpty { null }
    val duplicate = name != null && store.rules.any { it != rule && it.app == app && matches(it.name, name) }
    val invalid = input.isNotBlank() && name == null
    Sheet(if (rule == null) "발신인 추가" else "발신인 수정", close) {
        if (rule == null) SourcePicker(app, false) { app = it ?: initialApp }
        else Text(app.label)
        OutlinedTextField(input, { input = it }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(if (github) "GitHub 계정" else "표시 이름") },
            placeholder = { if (github) Text("@username") }, isError = duplicate || invalid)
        if (invalid) Text("GitHub 계정 이름을 확인하세요", color = MaterialTheme.colorScheme.error)
        if (duplicate) Text("이미 등록된 이름입니다", color = MaterialTheme.colorScheme.error)
        Action("저장", name != null && !duplicate) {
            store.update(rule, Rule(requireNotNull(name), rule?.enabled ?: true, app))
            close()
        }
        if (rule != null) TextButton({ store.update(rule, null); close() }) {
            Text("목록에서 삭제", color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
fun DetailSheet(store: FilterStore, event: Event, close: () -> Unit, manageChannel: (String) -> Unit, repeatFor: (String) -> Unit) {
    val names = event.senders.names
    val time = Instant.ofEpochMilli(event.time).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("MM.dd HH:mm:ss"))
    val status = if (event.blocked) "차단 요청" else event.status
    Sheet(when (names.size) {
        0 -> "알 수 없음"
        1 -> names.first()
        else -> "발신인 ${names.size}명"
    }, close) {
        Text("${event.senders.app.label} · $time · $status")
        Text("${event.senders.source} · ${event.verdict.label}", color = MaterialTheme.colorScheme.onSurfaceVariant)
        event.senders.channel?.let { channel ->
            TextButton({ manageChannel(channel) }) {
                Text(if (channel in store.channels) "$channel 차단 설정" else "$channel 차단하기")
            }
        }
        names.forEach { name ->
            val old = senderRule(store.rules, name, event.senders.app)
            if (names.size > 1) Text(name, fontWeight = FontWeight.Bold)
            Action(when (old?.enabled) {
                true -> "차단 끄기"
                false -> "차단 켜기"
                null -> "차단 목록에 추가"
            }) {
                store.update(old, old?.copy(enabled = !old.enabled) ?: Rule(name, app = event.senders.app))
                close()
            }
            if (event.senders.app == SourceApp.SLACK) {
                TextButton({ repeatFor(name) }) { Text("반복 알림 설정") }
            }
        }
    }
}

@Composable
fun GroupSheet(store: FilterStore, close: () -> Unit) {
    var names by remember { mutableStateOf(store.groups) }
    var input by remember { mutableStateOf("") }
    val handle = groupHandle(input)
    val valid = handle != null && handle !in names
    Sheet("그룹 멘션", close) {
        Text("등록한 @그룹으로 시작하는 그룹 대화 알림을 차단합니다. 같은 이름의 사용자를 그룹으로 오인할 수 있습니다. 본문은 저장하지 않습니다.",
            style = MaterialTheme.typography.bodyMedium)
        names.sorted().forEach { name ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("@$name", Modifier.weight(1f))
                TextButton({ names = names - name }) { Text("삭제") }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(input, { input = it }, Modifier.weight(1f), singleLine = true,
                label = { Text("그룹 핸들") }, placeholder = { Text("@team") },
                isError = input.isNotBlank() && !valid)
            TextButton({
                if (handle != null) names = names + handle
                input = ""
            }, enabled = valid) { Text("추가") }
        }
        if (input.isNotBlank() && !valid) {
            Text(if (handle == null) "전체 멘션을 제외한 그룹 핸들을 입력하세요" else "이미 등록한 그룹입니다",
                color = MaterialTheme.colorScheme.error)
        }
        Action("저장", input.isBlank() || valid) {
            store.saveGroups(if (handle != null) names + handle else names)
            close()
        }
    }
}

@Composable
fun ChannelSheet(saved: Map<String, Boolean>, selected: String?, close: () -> Unit,
                 save: (Map<String, Boolean>) -> Unit) {
    var rules by remember { mutableStateOf(saved) }
    var input by remember { mutableStateOf(selected?.takeUnless { it in saved }.orEmpty()) }
    val channel = channelName(input)
    val valid = channel != null && channel !in rules
    Sheet("Slack 채널 차단", close) {
        Text("모든 워크스페이스에서 같은 이름의 채널을 차단합니다. 개인 멘션과 반복 알림도 포함됩니다.",
            style = MaterialTheme.typography.bodyMedium)
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(input, { input = it }, Modifier.weight(1f), singleLine = true,
                label = { Text("채널 이름") }, placeholder = { Text("#general") },
                isError = input.isNotBlank() && !valid)
            TextButton({
                if (channel != null) rules = rules + (channel to true)
                input = ""
            }, enabled = valid) { Text("추가") }
        }
        if (input.isNotBlank() && !valid) {
            Text(if (channel == null) "채널 이름을 확인하세요" else "이미 등록한 채널입니다",
                color = MaterialTheme.colorScheme.error)
        }
        rules.keys.sortedBy { it != selected }.forEach { name ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, Modifier.weight(1f))
                RuleSwitch(Rule(name, rules.getValue(name))) { rules = rules + (name to it) }
                TextButton({ rules = rules - name }) { Text("삭제") }
            }
        }
        Action("저장", input.isBlank() || valid) {
            save(if (channel == null) rules else rules + (channel to true))
        }
    }
}
