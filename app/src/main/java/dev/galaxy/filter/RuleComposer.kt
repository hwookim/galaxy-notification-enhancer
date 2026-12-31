package dev.galaxy.filter

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
fun RuleComposer(store: FilterStore, reminders: Reminders, facts: NotificationFacts?,
                 existing: SampleRule?, close: () -> Unit, direct: Boolean = false, event: Event? = null) {
    val base = remember(facts, existing) {
        existing ?: facts?.let { SampleRule(it.packageName, it.appLabel, emptyList(), RuleAction.BLOCK,
            profileSerial = it.profileSerial, direct = direct) }
    } ?: return
    val candidates = remember(base, facts) {
        facts?.values ?: base.conditions.associate { it.field to listOf(it.value) }
    }
    val selected = remember(base) {
        mutableStateMapOf<RuleField, Condition>().apply {
            base.conditions.forEach { put(it.field, it) }
        }
    }
    val candidateIndexes = remember(base) { mutableStateMapOf<RuleField, Int>() }
    var appOnly by remember(base) { mutableStateOf(existing?.conditions?.isEmpty() == true) }
    var action by remember(base) { mutableStateOf(base.action) }
    var modeId by remember(base) { mutableStateOf(base.modeId) }
    var staged by remember(base) { mutableStateOf(base.escalation != null) }
    var vibration by remember(base) { mutableStateOf((base.escalation?.vibration ?: base.minutes + 2).toString()) }
    var alarm by remember(base) { mutableStateOf((base.escalation?.alarm ?: base.minutes + 7).toString()) }
    var after by remember(base) { mutableStateOf((base.escalation?.interval ?: 2).toString()) }
    var mode by remember(base) { mutableStateOf(base.mode) }
    var minutes by remember(base) { mutableStateOf(base.minutes.toString()) }
    var deleting by remember(base) { mutableStateOf(false) }
    val interval = if (action.timed) minutes.toIntOrNull() else base.minutes
    val slack = base.packageName == SourceApp.SLACK.packageName
    var field by remember(base) { mutableStateOf(base.conditions.firstOrNull()?.field
        ?: candidates.keys.firstOrNull() ?: RuleField.SENDER) }
    var value by remember(base, field) { mutableStateOf(candidates[field]?.firstOrNull().orEmpty()) }
    val normalized = when (field) {
        RuleField.CONVERSATION -> channelName(value)
        RuleField.GROUP -> groupHandle(value)?.let { "@$it" }
        else -> if (slack) value.trim() else githubHandle(value)
    }
    val conditions = if (base.direct) listOf(Condition(field, MatchMode.EXACT, normalized.orEmpty()))
        else if (appOnly) emptyList() else RuleField.entries.mapNotNull { selected[it] }
        .map { it.copy(value = it.value.trim()) }
    val supportsSleep = action == RuleAction.ALLOW || action == RuleAction.REPEAT
    val rule = base.copy(conditions = conditions, action = action, minutes = interval ?: 0,
        mode = if (supportsSleep) mode else RuleMode.NORMAL,
        modeId = if (supportsSleep && mode == RuleMode.SLEEP) modeId else SLEEP_ID,
        escalation = if (action == RuleAction.REPEAT && staged)
            Escalation(vibration.toIntOrNull() ?: 0, alarm.toIntOrNull() ?: 0, after.toIntOrNull() ?: 0) else null)
    val ready = rule.valid() && (appOnly || conditions.isNotEmpty())
    val duplicate = ready && store.sampleRules.any { it.id != base.id && it.sameCriteria(rule) }
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography

    Sheet(if (existing == null) "새 규칙" else "규칙 수정", close) {
        Column(Modifier.fillMaxWidth()) {
            Text(base.appLabel, style = type.titleMedium, fontWeight = FontWeight.Bold)
            if (base.appLabel != base.packageName) Text(base.packageName, style = type.bodySmall,
                color = colors.onSurfaceVariant)
        }
        if (event != null) {
            val time = java.time.Instant.ofEpochMilli(event.time).atZone(java.time.ZoneId.systemDefault())
                .format(java.time.format.DateTimeFormatter.ofPattern("MM.dd HH:mm:ss"))
            Hint("$time · ${event.senders.source} · ${event.verdict.label}")
        }
        if (base.direct) {
            Hint("기본 규칙 · 모든 앱 분석을 꺼도 적용돼요.")
            if (slack) Options(listOf(RuleField.SENDER, RuleField.CONVERSATION, RuleField.GROUP),
                field, "field", { it.label }) { field = it }
            candidates[field].orEmpty().takeIf { it.size > 1 }?.forEach { name ->
                TextButton({ value = name }) { Text(name) }
            }
            OutlinedTextField(value, { value = it }, Modifier.fillMaxWidth().testTag("direct-value"),
                label = { Text(if (slack) field.label else "GitHub 계정") },
                singleLine = true, isError = value.isNotBlank() && normalized.isNullOrBlank())
            when (field) {
                RuleField.GROUP -> Hint("본인이 속한 @그룹을 입력하세요. 다른 멘션이 섞이면 적용하지 않아요.")
                RuleField.CONVERSATION -> Hint("모든 워크스페이스에서 같은 #채널명에 적용해요.")
                else -> Unit
            }
        } else {
            Choice("app-only", appOnly, { appOnly = it }) { Text("이 앱의 모든 알림") }
            if (!appOnly) {
                Text(when {
                    candidates.isEmpty() -> "조건으로 쓸 정보가 없어요. 앱 전체를 선택하거나 다른 알림을 열어 주세요."
                    existing != null -> "선택한 조건을 모두 만족할 때 적용해요."
                    else -> "이 알림에서 조건을 골라 보세요. 선택한 조건을 모두 만족할 때 적용해요."
                }, Modifier.fillMaxWidth(), style = type.bodyMedium)
                for (field in RuleField.entries) {
                    val values = candidates[field] ?: continue
                    key(field) {
                        ConditionPicker(field, values, selected[field], candidateIndexes[field] ?: 0,
                            { candidateIndexes[field] = it }) {
                            if (it == null) selected.remove(field) else selected[field] = it
                        }
                    }
                }
            }
            if (slack && !appOnly && RuleField.GROUP !in candidates) {
                val group = selected[RuleField.GROUP]
                Choice("add-group", group != null, {
                    if (it) selected[RuleField.GROUP] = Condition(RuleField.GROUP, MatchMode.EXACT, "")
                    else selected.remove(RuleField.GROUP)
                }) { Text("그룹 멘션") }
                if (group != null) OutlinedTextField(group.value, {
                    selected[RuleField.GROUP] = group.copy(value = it)
                }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("그룹 핸들") },
                    isError = groupHandle(group.value) == null)
            }
        }
        HorizontalDivider()
        Text("동작", Modifier.fillMaxWidth(), style = type.titleMedium)
        RuleAction.entries.chunked(3).forEach { row ->
            Options(row, action, "action", { it.label }) { action = it }
        }
        if (supportsSleep) {
            Text("적용 모드", Modifier.fillMaxWidth(), style = type.labelLarge)
            Options(RuleMode.entries, mode, "scope", { if (it == RuleMode.SLEEP && store.modes.size > 1) "모드 선택" else it.label }) { mode = it; modeId = SLEEP_ID }
            if (mode == RuleMode.SLEEP && store.modes.size > 1) {
                Hint("적용할 방해 금지 모드")
                store.modes.forEach { profile ->
                    Choice("profile-${profile.id}", modeId == profile.id, { modeId = profile.id }) {
                        Text(profile.name)
                    }
                }
            }
            if (mode != RuleMode.NORMAL) Hint("선택한 모드에서 새 알림이 오면 바로 알려요.")
        }
        when (action) {
            RuleAction.BLOCK -> Hint(if (store.enabled)
                "삭제할 수 있는 알림만 지워요. 소리나 진동이 먼저 발생할 수 있어요."
            else "현재 필터링이 꺼져 있어요. 홈에서 필터링을 켜면 차단을 시작해요.")
            RuleAction.ALLOW -> Hint("다른 규칙보다 먼저 적용해요. 이 알림은 차단하지 않고 반복도 멈춰요.")
            RuleAction.REPEAT, RuleAction.COOLDOWN, RuleAction.BATCH -> {
                OutlinedTextField(minutes, { input ->
                    if (input.length <= 2 && input.all(Char::isDigit)) minutes = input
                }, Modifier.fillMaxWidth().testTag("repeat-minutes"), singleLine = true,
                    label = { Text(if (action == RuleAction.REPEAT && staged) "첫 재알림 (1~60분 후)" else "${action.label} 간격 (1~60분)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    isError = interval == null || interval !in 1..60)
                if (action == RuleAction.REPEAT) {
                    Hint("원본 알림이 남아 있는 동안 반복해요. 허용이 우선해요.")
                    Choice("staged", staged, {
                        if (it && base.escalation == null) {
                            val first = minutes.toIntOrNull() ?: 3
                            vibration = (first + 2).toString()
                            alarm = (first + 7).toString()
                        }
                        staged = it
                    }) { Text("단계별 반복") }
                    if (staged) {
                        Hint("원본 감지 시점부터 계산해요. 알람음은 기기의 알림 음량을 사용해요.")
                        StepInput("긴 진동 (분 후)", vibration) { vibration = it }
                        StepInput("알람음 (분 후)", alarm) { alarm = it }
                        StepInput("이후 알람음 간격 (분)", after) { after = it }
                        if (rule.escalation?.valid(rule.minutes) != true)
                            Hint("첫 재알림 → 진동 → 알람음 순으로 180분 이내, 이후 간격은 1~60분으로 입력하세요.")
                        Row {
                            TextButton({ reminders.testStep(AlertLevel.VIBRATE) }) { Text("진동 테스트") }
                            TextButton({ reminders.testStep(AlertLevel.ALARM) }) { Text("알람음 테스트") }
                        }
                    }
                    ReminderControls(reminders)
                } else {
                    Hint(if (action == RuleAction.COOLDOWN)
                        "첫 알림은 남기고 설정한 시간 동안 이 규칙에 맞는 다른 알림은 삭제해요. 첫 알림의 갱신은 유지해요."
                    else "첫 알림부터 설정한 시간만큼 모아 원본을 각각 다시 표시해요. 원본 앱이 취소하면 돌아오지 않아요.")
                    Hint(if (store.enabled) "소리나 진동이 먼저 날 수 있어요. 반복 규칙이 우선해요."
                        else "홈에서 필터링을 켜면 적용돼요.")
                }
            }
        }
        if (ready) {
            val summary = rule.conditions.joinToString(" · ") {
                "${it.field.label} ${it.mode.label} ‘${it.value.take(32)}${if (it.value.length > 32) "…" else ""}’"
            }.ifEmpty { "다른 조건 없이 앱 전체에 적용해요." }
            Column(Modifier.fillMaxWidth().background(colors.surfaceVariant, RoundedCornerShape(14.dp))
                .padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                val result = rule.description
                Text("${base.appLabel} · $result", fontWeight = FontWeight.Bold)
                Text(summary, style = type.bodyMedium, maxLines = 5, overflow = TextOverflow.Ellipsis)
                if (!base.enabled) Text("저장해도 규칙은 꺼진 상태로 유지돼요.", style = type.bodySmall)
                if (facts != null && facts.values.isNotEmpty()) {
                    val matches = if (rule.directBlock && field == RuleField.SENDER)
                        facts.senders.names.isNotEmpty() && !facts.senders.incomplete &&
                            facts.senders.names.all { senderRule(listOf(Rule(value, app = facts.senders.app)), it, facts.senders.app) != null }
                    else rule.copy(enabled = true).matches(facts)
                    Text(if (matches) "선택한 알림과 일치해요." else "선택한 알림과 일치하지 않아요.",
                        color = if (matches) colors.primary else colors.onSurfaceVariant, style = type.bodySmall)
                }
            }
        }
        if (duplicate) Text("같은 조건의 규칙이 있어요. 기존 규칙을 수정해 주세요.", color = colors.error)
        Hint("선택한 조건의 문구는 기기에 저장돼요. 인증번호 등 민감한 정보는 빼 주세요.")
        Action(if (existing == null) "규칙 저장" else "변경 저장", ready && !duplicate) {
            store.saveRule(rule)
            close()
        }
        if (existing != null) TextButton({ deleting = true }) { Text("규칙 삭제", color = colors.error) }
    }
    if (deleting) AlertDialog(
        onDismissRequest = { deleting = false },
        title = { Text("이 규칙을 삭제할까요?") },
        confirmButton = { TextButton({ store.deleteRule(base.id); close() }) { Text("삭제", color = colors.error) } },
        dismissButton = { TextButton({ deleting = false }) { Text("취소") } }
    )
}

@Composable
private fun ConditionPicker(field: RuleField, values: List<String>, selected: Condition?,
                            index: Int, selectIndex: (Int) -> Unit, change: (Condition?) -> Unit) {
    var expanded by remember(values) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (field == RuleField.GROUP) Hint("첫 멘션이 실제 사용자 그룹인지 확인하세요. 개인 이름과 구분할 수 없어요.")
        Text(field.label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        values.forEachIndexed { i, value ->
            if (expanded || i < 3 || i == index) {
                Choice("candidate-${field.name}-$i", selected != null && i == index, { checked ->
                    selectIndex(i)
                    change(when {
                        !checked -> null
                        value.length > 500 -> Condition(field, MatchMode.CONTAINS, "")
                        else -> Condition(field, MatchMode.EXACT, value)
                    })
                }) {
                    Text(value, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (values.size > 3) TextButton({ expanded = !expanded }) {
            Text(if (expanded) "접기" else "전체 ${values.size}개 보기")
        }
        if (selected != null) {
            if (field != RuleField.GROUP) Options(MatchMode.entries, selected.mode, "mode-${field.name}", { it.label }) {
                change(selected.copy(mode = it))
            }
            OutlinedTextField(selected.value, {
                if (it.length <= 500) change(selected.copy(value = it))
            }, Modifier.fillMaxWidth().testTag("value-${field.name}"), maxLines = 4,
                label = { Text("${field.label} 조건") }, isError = selected.value.isBlank())
            if (selected.value.isBlank()) Hint("조건으로 쓸 문구를 500자 이내로 입력하세요.")
            if (selected.mode == MatchMode.EXCLUDES) Hint("이 항목이 있고 입력한 문구가 없을 때 적용해요.")
        }
    }
}

@Composable
private fun Choice(tag: String, checked: Boolean, change: (Boolean) -> Unit, content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
        .background(if (checked) colors.primary.copy(alpha = .10f) else colors.surfaceVariant.copy(alpha = .55f))
        .testTag(tag).toggleable(checked, role = Role.Checkbox, onValueChange = change)
        .heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Checkbox(checked, null)
        content()
    }
}

@Composable
private fun <T : Enum<T>> Options(options: List<T>, current: T, tag: String, label: (T) -> String,
                                   select: (T) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().selectableGroup().background(colors.surfaceVariant, RoundedCornerShape(12.dp))
        .padding(3.dp)) {
        options.forEach { option ->
            val selected = current == option
            Box(Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                .background(if (selected) colors.primary else Color.Transparent)
                .testTag("$tag-${option.name}").selectable(selected, role = Role.RadioButton) { select(option) }
                .heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                Text(label(option), color = if (selected) colors.onPrimary else colors.onSurfaceVariant,
                    textAlign = TextAlign.Center, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun StepInput(label: String, value: String, change: (String) -> Unit) {
    OutlinedTextField(value, { if (it.length <= 3 && it.all(Char::isDigit)) change(it) },
        Modifier.fillMaxWidth(), singleLine = true, label = { Text(label) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
}
