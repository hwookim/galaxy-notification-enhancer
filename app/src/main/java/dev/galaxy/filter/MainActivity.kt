package dev.galaxy.filter

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class MainActivity : ComponentActivity() {
    private var access by mutableStateOf(false)

    override fun onResume() {
        super.onResume()
        (application as FilterApp).scheduler.sync()
        (application as FilterApp).reminders.refresh()
        access = getSystemService(NotificationManager::class.java)
            .isNotificationListenerAccessGranted(ComponentName(this, SlackListener::class.java))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (android.os.Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false)
        else window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        val prefs = getSharedPreferences("appearance", MODE_PRIVATE)
        setContent {
            var theme by remember { mutableStateOf(prefs.getString("theme", null) ?: "시스템 설정") }
            val dark = if (theme == "시스템 설정") isSystemInDarkTheme() else theme == "다크 모드"
            LaunchedEffect(dark) {
                val bars = if (dark) SystemBarStyle.dark(0) else SystemBarStyle.light(0, 0)
                enableEdgeToEdge(bars, bars)
            }
            MaterialTheme(colorScheme = if (dark) Night else Day) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Dashboard((application as FilterApp).store, (application as FilterApp).reminders, access, theme, {
                        theme = it
                        prefs.edit().putString("theme", it).apply()
                    }) { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
                }
            }
        }
    }
}

private val Day = lightColorScheme(
    primary = Color(0xFF3358DD), background = Color(0xFFF3F4F8), surface = Color.White,
    onSurface = Color(0xFF1C1E28), onSurfaceVariant = Color(0xFF646974),
    surfaceVariant = Color(0xFFEDEEF3), outline = Color(0xFFC4C7D1),
    errorContainer = Color(0xFFFFF0EF), onErrorContainer = Color(0xFFB34347)
)
private val Night = darkColorScheme(
    primary = Color(0xFF96AFFF), background = Color(0xFF101114), surface = Color(0xFF1E2026),
    onSurface = Color(0xFFF4F5FA), onSurfaceVariant = Color(0xFFADB1BE),
    surfaceVariant = Color(0xFF30323B), outline = Color(0xFF565964),
    errorContainer = Color(0xFF40282D), onErrorContainer = Color(0xFFFFA6A6)
)

private sealed interface Panel {
    data object Sleep : Panel
    data object New : Panel
    data object About : Panel
    data class ComposeRule(val facts: NotificationFacts? = null, val rule: SampleRule? = null, val direct: Boolean = false, val event: Event? = null) : Panel
    data object Capture : Panel
    data object Access : Panel
    data object Clear : Panel
    data object Theme : Panel
}

@Composable
private fun Dashboard(store: FilterStore, reminders: Reminders, access: Boolean, theme: String,
                      setTheme: (String) -> Unit, settings: () -> Unit) {
    var history by rememberSaveable { mutableStateOf(false) }
    var filter by rememberSaveable { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf(false) }
    var panel by remember { mutableStateOf<Panel?>(null) }
    var today by remember { mutableStateOf(LocalDate.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            today = LocalDate.now()
            delay(15000)
        }
    }
    val homeState = rememberLazyListState()
    BackHandler(history) { history = false }
    val details: (Event) -> Unit = { event ->
        val sender = event.senders
        val facts = event.facts ?: NotificationFacts(sender.app.packageName, sender.app.label,
            buildMap {
                if (sender.names.isNotEmpty()) put(RuleField.SENDER, sender.names)
                sender.channel?.let { put(RuleField.CONVERSATION, listOf(it)) }
            }, sender)
        panel = Panel.ComposeRule(facts = facts, direct = event.facts == null, event = event)
    }
    Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 520.dp).fillMaxSize().padding(horizontal = 16.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 72.dp), verticalAlignment = Alignment.CenterVertically) {
                if (history) IconButton({ history = false }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "뒤로")
                } else Icon(Icons.Default.Notifications, null, Modifier.padding(end = 10.dp), tint = MaterialTheme.colorScheme.primary)
                Text(if (history) "알림 기록" else "알림 관리", Modifier.weight(1f),
                    fontSize = 23.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp)
                Box {
                    IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, "더보기") }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem({ Text("알림 분석 설정") }, { menu = false; panel = Panel.Capture })
                        DropdownMenuItem({ Text("알림 접근 설정") }, { menu = false; panel = Panel.Access })
                        DropdownMenuItem({ Text("화면 모드") }, { menu = false; panel = Panel.Theme })
                        DropdownMenuItem({ Text("앱 정보") }, { menu = false; panel = Panel.About })
                        if (history) DropdownMenuItem({ Text("기록 삭제") }, {
                            menu = false; panel = Panel.Clear
                        })
                    }
                }
            }
            if (history) {
                History(store.events, today, filter, { filter = it }, details)
            } else {
                LazyColumn(state = homeState, contentPadding = PaddingValues(bottom = 24.dp)) {
                    item {
                        if (!store.sleeping) Master(store, access, today) { panel = Panel.Access }
                        TextButton({ panel = Panel.Sleep }, Modifier.fillMaxWidth()) {
                            Text(if (store.sleeping) "${store.modeName(store.activeMode)} 모드 · 켜짐  〉" else "수면 모드 · 모드 관리  〉")
                        }
                        if (!store.captureAll) {
                            OutlinedButton({ panel = Panel.Capture }, Modifier.fillMaxWidth().padding(top = 10.dp)) {
                                Text("모든 앱에서 규칙 만들기")
                            }
                        }
                        Heading("최근 알림") {
                            TextButton({ filter = 0; history = true }) { Text("전체 보기  〉") }
                        }
                        if (store.captureAll && store.events.isNotEmpty()) {
                            Text("분석할 알림을 눌러 조건과 동작을 선택하세요.",
                                Modifier.padding(start = 8.dp, bottom = 10.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (store.events.isEmpty()) item {
                        Empty(if (access) "새 알림이 오면 여기에 표시돼요" else "알림 접근을 허용해 주세요")
                    }
                    eventRows(store.events.take(5), details)
                    item {
                        Heading("내 규칙 · ${store.sampleRules.size}") {
                            IconButton({ panel = Panel.New }) {
                                Icon(Icons.Default.Add, "규칙 추가", tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                    if (store.sampleRules.isEmpty()) item { Empty("최근 알림이나 + 버튼으로 규칙을 추가하세요") }
                    itemsIndexed(store.sampleRules, key = { _, rule -> rule.id }) { index, rule ->
                        ListRow(index, store.sampleRules.size) {
                            SampleRow(rule, reminders.postAllowed, store.captureAll, store.modeName(rule.modeId),
                                { panel = Panel.ComposeRule(rule = rule) }) {
                                store.saveRule(rule.copy(enabled = it))
                            }
                        }
                    }
                }
            }
        }
    }
    val close = { panel = null }
    when (val current = panel) {
        is Panel.ComposeRule -> RuleComposer(store, reminders, current.facts, current.rule, close, current.direct, current.event)
        Panel.Capture -> Sheet("알림 분석 설정", close) {
            Text("알림 접근을 허용하면 백그라운드에서 다른 앱의 알림을 읽고, 선택한 조건에 따라 삭제하거나 잠시 미루거나 반복해서 알려요.")
            Text("제목·본문 등 최근 50건의 조건 후보는 메모리에만 남아요. 민감한 내용이 포함될 수 있어요. 직접 저장한 규칙과 기존 Slack·GitHub 기록은 기기에 보관하며 외부로 보내지 않아요.")
            if (store.captureAll) {
                Text("끄면 임시 내용을 지우고 알림 분석으로 만든 규칙을 중지해요. 직접 입력하거나 이전한 기본 규칙은 계속 적용돼요.")
                Action("분석 끄기") { store.capture(false); close() }
            } else {
                Action("동의하고 분석 켜기") {
                    store.capture(true)
                    close()
                    if (!access) settings()
                }
            }
        }
        Panel.Sleep -> SleepSheet(store, reminders, access, settings, close)
        Panel.New -> Sheet("규칙 추가", close) {
            Text("최근 알림을 누르면 다른 앱도 설정할 수 있어요.")
            for (app in listOf(SourceApp.SLACK, SourceApp.GITHUB)) {
                Action(app.label) {
                    panel = Panel.ComposeRule(NotificationFacts(app.packageName, app.label, emptyMap(),
                        Senders(emptyList(), true, "직접 입력", app = app)), direct = true)
                }
            }
        }
        Panel.About -> Sheet("앱 정보", close) {
            val context = androidx.compose.ui.platform.LocalContext.current
            @Suppress("DEPRECATION")
            val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName
            Text("Notification Enhancer · v$version")
            Text("모든 알림은 기기 안에서 처리합니다. 인터넷 권한을 사용하지 않습니다.")
        }
        Panel.Theme -> Sheet("화면 모드", close) {
            listOf("시스템 설정", "라이트 모드", "다크 모드").forEach {
                TextButton({ setTheme(it); close() }, Modifier.fillMaxWidth()) {
                    if (it == theme) Icon(Icons.Default.Check, "선택됨")
                    Text(it)
                }
            }
        }
        Panel.Access -> Sheet("알림 접근 설정", close) {
            Text("기기의 모든 알림을 백그라운드에서 읽을 수 있는 권한이에요. 차단은 알림이 도착한 뒤 요청하므로 소리나 진동이 먼저 발생할 수 있어요.")
            Text(if (store.captureAll) "모든 앱에서 조건을 분석해요. 최근 50건의 원문은 메모리에만 두고, 직접 저장한 규칙은 기기에 남아요."
                else "현재 Slack과 GitHub만 처리해요. 다른 앱을 사용하려면 홈에서 모든 앱 알림 분석을 켜세요.")
            Text("필터를 꺼도 반복과 기록은 계속돼요. Slack·GitHub 발신인, Slack 채널명과 판정은 최대 200건까지 기기에 저장해요. 감지를 중단하려면 권한을 해제하세요.")
            Action("설정 열기") { close(); settings() }
        }
        Panel.Clear -> Sheet("전체 기록과 오늘 집계를 지울까요?", close) {
            Action("전체 삭제") { store.clear(); close() }
        }
        null -> Unit
    }
}

private fun LazyListScope.eventRows(events: List<Event>, details: (Event) -> Unit) {
    itemsIndexed(events) { index, event ->
        ListRow(index, events.size, { details(event) }) { EventRow(event) }
    }
}

@Composable
private fun History(events: List<Event>, today: LocalDate, filter: Int,
                    select: (Int) -> Unit, details: (Event) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.background(colors.surfaceVariant, CircleShape).padding(4.dp)) {
        listOf("전체", "차단", "허용", "미룸").forEachIndexed { index, label ->
            val selected = index == filter
            TextButton({ select(index) }, Modifier.weight(1f),
                colors = ButtonDefaults.textButtonColors(
                    containerColor = if (selected) colors.surface else Color.Transparent,
                    contentColor = if (selected) colors.primary else colors.onSurfaceVariant
                )) { Text(label) }
        }
    }
    val groups = events.filter {
        when (filter) {
            1 -> it.blocked
            2 -> !it.blocked && it.verdict != Verdict.DEFERRED
            3 -> it.verdict == Verdict.DEFERRED
            else -> true
        }
    }
        .groupBy { Instant.ofEpochMilli(it.time).atZone(ZoneId.systemDefault()).toLocalDate() }
    key(filter) {
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            if (groups.isEmpty()) item { Empty("표시할 알림이 없습니다") }
            groups.forEach { (date, rows) ->
                item {
                    Heading(when (date) {
                        today -> "오늘"
                        today.minusDays(1) -> "어제"
                        else -> date.format(DateTimeFormatter.ofPattern("yyyy.MM.dd"))
                    })
                }
                eventRows(rows, details)
            }
        }
    }
}
