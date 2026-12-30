package dev.galaxy.filter

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val blue = Color(0xFF395BEC)
private val clock = DateTimeFormatter.ofPattern("HH:mm")

@Composable
fun SourcePicker(selected: SourceApp?, includeAll: Boolean, select: (SourceApp?) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val apps = listOf(SourceApp.SLACK, SourceApp.GITHUB)
        val options = if (includeAll) listOf(null) + apps else apps
        options.forEach { app ->
            FilterChip(selected == app, { select(app) }, {
                Text(app?.label ?: "전체", Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }, modifier = Modifier.weight(1f), shape = CircleShape)
        }
    }
}

@Composable
private fun Track(checked: Boolean, large: Boolean = false) {
    val track = when {
        large -> Color.White.copy(alpha = if (checked) 1f else .35f)
        checked -> blue
        else -> MaterialTheme.colorScheme.outline
    }
    Box(Modifier.size(if (large) 49.dp else 44.dp, if (large) 29.dp else 26.dp)
        .background(track, CircleShape).padding(3.dp),
        contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart) {
        Box(Modifier.fillMaxHeight().aspectRatio(1f)
            .background(if (large && checked) blue else Color.White, CircleShape))
    }
}

@Composable
fun Master(store: FilterStore, access: Boolean, today: LocalDate, settings: () -> Unit) {
    val active = store.enabled && access
    val action = if (access) Modifier.toggleable(active, role = Role.Switch, onValueChange = store::toggle)
        else Modifier.clickable(onClick = settings)
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
        .background(if (active) blue else Color(0xFF555E74)).drawBehind {
            listOf(Offset(size.width - 75.dp.toPx(), -27.dp.toPx()),
                Offset(size.width + 5.dp.toPx(), 48.dp.toPx())).forEach {
                drawCircle(Color.White.copy(.07f), 110.dp.toPx(), it, style = Stroke(1.dp.toPx()))
                drawCircle(Color.White.copy(.03f), 124.dp.toPx(), it, style = Stroke(28.dp.toPx()))
            }
        }.then(action).padding(horizontal = 21.dp, vertical = 19.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(when { !access -> "알림 접근 필요"; active -> "필터링 사용 중"; else -> "필터링 꺼짐" },
                color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Text(if (access) "오늘 ${store.total(today)}건 차단 요청" else "눌러서 권한 설정",
                Modifier.padding(top = 3.dp), color = Color.White, fontSize = 14.sp)
        }
        if (access) Track(active, true) else Text("〉", color = Color.White)
    }
}

@Composable
fun RuleSwitch(rule: Rule, toggle: (Boolean) -> Unit) {
    Box(Modifier.padding(end = 10.dp).size(56.dp)
        .semantics { contentDescription = "${rule.name} 차단" }
        .toggleable(rule.enabled, role = Role.Switch, onValueChange = toggle),
        contentAlignment = Alignment.Center) { Track(rule.enabled) }
}

@Composable
fun Heading(title: String, action: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = 10.dp).heightIn(min = 52.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        action()
    }
}

@Composable
fun Empty(label: String) {
    Box(Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
    }
}

@Composable
fun ListRow(index: Int, count: Int, click: (() -> Unit)? = null, content: @Composable RowScope.() -> Unit) {
    val top = if (index == 0) 22.dp else 0.dp
    val bottom = if (index == count - 1) 22.dp else 0.dp
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(top, top, bottom, bottom))
        .background(colors.surface).drawBehind {
            if (index > 0) drawLine(colors.surfaceVariant, Offset(61.dp.toPx(), 0f),
                Offset(size.width - 16.dp.toPx(), 0f), 1.dp.toPx())
        }.then(if (click == null) Modifier else Modifier.clickable(onClick = click)),
        verticalAlignment = Alignment.CenterVertically, content = content)
}

@Composable
fun Sender(name: String, app: SourceApp, modifier: Modifier, compact: Boolean = false, channel: String? = null,
           appLabel: String = app.label) {
    Row(modifier.heightIn(min = if (compact) 57.dp else 62.dp).padding(start = 17.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val logo = if (app == SourceApp.OTHER) null else if (app == SourceApp.GITHUB) R.drawable.github else when (baseName(name).lowercase()) {
            "github" -> R.drawable.github
            "linear" -> R.drawable.linear
            "jira" -> R.drawable.jira
            else -> null
        }
        if (logo != null) Image(painterResource(logo), null, Modifier.size(32.dp))
        else {
            val tint = listOf(Color(0xFFDCE9FF), Color(0xFFD5F3E6), Color(0xFFF6DFF0))[name.hashCode().mod(3)]
            Box(Modifier.size(32.dp).background(tint, CircleShape), contentAlignment = Alignment.Center) {
                Text(name.substring(0, name.offsetByCodePoints(0, 1)), color = Color(0xFF384668),
                    fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Column {
            Text(name, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
            Text(channel?.let { "$appLabel · $it" } ?: appLabel, maxLines = 1,
                overflow = TextOverflow.Ellipsis, fontSize = 12.sp, lineHeight = 16.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun RowScope.EventRow(event: Event) {
    val colors = MaterialTheme.colorScheme
    val names = event.senders.names
    val title = if (names.size > 1) "${names.first()} 외 ${names.size - 1}명"
        else names.firstOrNull() ?: event.facts?.values?.get(RuleField.TITLE)?.firstOrNull()
            ?: event.facts?.values?.get(RuleField.CONVERSATION)?.firstOrNull()
            ?: if (event.facts != null) "알림" else "알 수 없음"
    Sender(title, event.senders.app, Modifier.weight(1f), compact = true, channel = event.senders.channel,
        appLabel = event.facts?.appLabel ?: event.senders.app.label)
    Text(Instant.ofEpochMilli(event.time).atZone(ZoneId.systemDefault()).format(clock),
        fontSize = 13.sp, color = colors.onSurfaceVariant)
    Text(if (event.blocked) "차단" else if (event.verdict == Verdict.REPEAT) "반복" else "허용",
        Modifier.padding(start = 12.dp, end = 17.dp)
            .background(if (event.blocked) colors.errorContainer else colors.background, CircleShape)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        fontSize = 12.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold,
        color = if (event.blocked) colors.onErrorContainer else colors.onSurfaceVariant)
}

@Composable
fun RowScope.SampleRow(rule: SampleRule, canPost: Boolean, edit: () -> Unit, toggle: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.weight(1f).testTag("sample-rule-${rule.id}").clickable(onClick = edit)
        .padding(start = 16.dp, end = 6.dp, top = 13.dp, bottom = 13.dp)) {
        val action = when (rule.action) {
            RuleAction.REPEAT -> "${rule.minutes}분마다 반복" + if (canPost) "" else " · 권한 필요"
            else -> rule.action.label
        }
        Text("${rule.appLabel} · $action", fontWeight = FontWeight.SemiBold,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(rule.conditions.joinToString(" · ") { "${it.field.label} ${it.mode.label} ‘${it.value}’" }
            .ifEmpty { "이 앱의 모든 알림" }, modifier = Modifier.padding(top = 3.dp),
            color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    Switch(rule.enabled, toggle, Modifier.padding(end = 12.dp).semantics {
        contentDescription = "${rule.appLabel} ${rule.action.label} 규칙"
    })
}
