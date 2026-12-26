package dev.galaxy.filter

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class MainActivity : ComponentActivity() {
    private var access by mutableStateOf(false)

    override fun onResume() {
        super.onResume()
        access = getSystemService(NotificationManager::class.java)
            .isNotificationListenerAccessGranted(ComponentName(this, SlackListener::class.java))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(
                primary = Color(0xFF00685B), primaryContainer = Color(0xFFB6F3DF),
                onPrimaryContainer = Color(0xFF00392F), background = Color(0xFFF5F8F7),
                surface = Color.White, secondaryContainer = Color(0xFFCEF1E6)
            )) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Dashboard((application as FilterApp).store, access) {
                        startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                    }
                }
            }
        }
    }
}

private val timestamp = DateTimeFormatter.ofPattern("MM.dd  HH:mm:ss")
private val tabs = listOf("홈", "발신인", "알림 기록")

@Composable
private fun Dashboard(store: FilterStore, access: Boolean, settings: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var filter by rememberSaveable { mutableIntStateOf(0) }
    var editing by remember { mutableStateOf<Rule?>(null) }
    var clearing by remember { mutableStateOf(false) }
    var today by remember { mutableStateOf(LocalDate.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            today = LocalDate.now()
            delay(15000)
        }
    }
    Column(Modifier.fillMaxSize().systemBarsPadding()) {
        Text("Slack 알림 필터", Modifier.padding(20.dp),
            style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        TabRow(selectedTabIndex = tab) {
            tabs.forEachIndexed { index, title ->
                Tab(tab == index, { tab = index }, text = { Text(title) })
            }
        }
        key(tab, filter) {
            LazyColumn(contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (tab) {
                    0 -> {
                        item {
                            Card(colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                                Column(Modifier.padding(20.dp)) {
                                    Toggle("전체 필터링", store.enabled, store::toggle)
                                    Spacer(Modifier.height(16.dp))
                                    Text("오늘 차단 요청")
                                    Text("${store.total(today)}건", style = MaterialTheme.typography.displaySmall)
                                }
                            }
                        }
                        item {
                            Text(if (access) "알림 접근 허용됨" else "알림 접근 권한이 필요합니다",
                                fontWeight = FontWeight.Bold)
                            Text("알림 접근을 허용하면 기기의 모든 알림을 읽을 수 있습니다. 이 앱은 Slack 발신인을 확인해 차단 대상 알림만 삭제 요청합니다.")
                            Text("본문은 저장하지 않습니다. 필터를 꺼도 발신인과 판정 기록은 최근 200건까지 기기에 남습니다. 감지를 중단하려면 알림 접근을 해제하세요.")
                            Text("알림이 게시된 뒤 삭제하므로 소리나 진동이 먼저 발생할 수 있습니다.")
                            OutlinedButton(settings) { Text("알림 접근 설정 열기") }
                        }
                        item { Text("차단 대상", style = MaterialTheme.typography.titleMedium) }
                        val active = store.rules.filter { it.enabled }
                        if (active.isEmpty()) item { Text("활성화된 발신인이 없습니다.") }
                        items(active) { Text(it.name) }
                        item { TextButton({ tab = 1 }) { Text("발신인 관리 →") } }
                    }
                    1 -> {
                        item { Button({ editing = Rule("") }) { Text("＋ 발신인 추가") } }
                        items(store.rules) { rule ->
                            Card {
                                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                                    Toggle(rule.name, rule.enabled) { store.update(rule, rule.copy(enabled = it)) }
                                    TextButton({ editing = rule }) { Text("수정 및 삭제") }
                                }
                            }
                        }
                    }
                    else -> {
                        item {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf("전체", "허용", "차단").forEachIndexed { index, label ->
                                    FilterChip(filter == index, { filter = index }, { Text(label) })
                                }
                                Spacer(Modifier.weight(1f))
                                TextButton({ clearing = true }) { Text("기록 삭제") }
                            }
                            Text("최근 200건 · 차단은 삭제 요청 기준입니다.")
                        }
                        val visible = store.events.filter { filter == 0 || it.blocked == (filter == 2) }
                        if (visible.isEmpty()) item { Text("표시할 알림이 없습니다.") }
                        items(visible) { event ->
                            EventCard(event, store)
                        }
                    }
                }
            }
        }
    }
    editing?.let { rule -> RuleDialog(store, rule) { editing = null } }
    if (clearing) AlertDialog(
        onDismissRequest = { clearing = false },
        title = { Text("전체 기록과 오늘 집계를 지울까요?") },
        confirmButton = { TextButton({ store.clear(); clearing = false }) { Text("삭제") } },
        dismissButton = { TextButton({ clearing = false }) { Text("취소") } }
    )
}

@Composable
private fun Toggle(label: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Switch(checked, change)
    }
}

@Composable
private fun EventCard(event: Event, store: FilterStore) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            val time = Instant.ofEpochMilli(event.time).atZone(ZoneId.systemDefault()).format(timestamp)
            val status = if (event.blocked) "차단" else "허용"
            Text("$time   ·   $status", fontWeight = FontWeight.Bold)
            Text("${event.senders.source}  ·  ${event.verdict.label}", style = MaterialTheme.typography.bodySmall)
            event.senders.names.forEach { name ->
                val rule = store.rules.find { matches(it.name, name) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(name, Modifier.weight(1f))
                    if (rule?.enabled != true) TextButton({
                        store.update(rule, rule?.copy(enabled = true) ?: Rule(name))
                    }) { Text(if (rule == null) "차단 추가" else "차단 켜기") }
                }
            }
        }
    }
}

@Composable
private fun RuleDialog(store: FilterStore, rule: Rule, close: () -> Unit) {
    val old = rule.takeIf { it.name.isNotEmpty() }
    var input by remember { mutableStateOf(rule.name) }
    val duplicate = store.rules.any { it != old && matches(it.name, input) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(if (old == null) "발신인 추가" else "발신인 수정") },
        text = {
            Column {
                OutlinedTextField(input, { input = it }, singleLine = true, label = { Text("표시 이름") },
                    isError = duplicate, supportingText = {
                        Text(if (duplicate) "이미 등록된 이름입니다." else "대소문자와 앞뒤 공백은 무시합니다.")
                    })
                if (old != null) TextButton({ store.update(old, null); close() }) {
                    Text("발신인 삭제", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton({ store.update(old, rule.copy(name = input.trim())); close() },
                enabled = input.isNotBlank() && !duplicate) { Text("저장") }
        },
        dismissButton = { TextButton(close) { Text("취소") } }
    )
}
