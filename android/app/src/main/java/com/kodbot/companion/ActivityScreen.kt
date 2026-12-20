package com.kodbot.companion

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
private fun activityTone(status: String): Color = when (activityGroup(status)) {
    "attention" -> kbErrorAccent()
    "running" -> kbInfoAccent()
    else -> when (status) {
        "completed" -> MaterialTheme.colorScheme.primary
        else -> kbNeutralAccent()
    }
}

private fun activityIcon(item: ActivityItem): ImageVector = when {
    item.status == "completed" -> Icons.Filled.Check
    activityGroup(item.status) == "attention" -> Icons.Filled.Warning
    item.kind == ActivityKind.LIVE -> Icons.Filled.PlayArrow
    item.kind == ActivityKind.DELEGATION -> Icons.Filled.Share
    else -> Icons.Filled.DateRange
}

private fun activityWhen(at: Long?, language: AppLanguage): String {
    if (at == null || at <= 0L) return ""
    val today = startOfDay(System.currentTimeMillis())
    val day = startOfDay(at)
    val locale = if (language == AppLanguage.BG) Locale("bg", "BG") else Locale.US
    val time = SimpleDateFormat("HH:mm", Locale.US).format(Date(at))
    return when (day) {
        today -> AppStrings.t(language, "Today") + " · " + time
        addDays(today, -1) -> AppStrings.t(language, "Yesterday") + " · " + time
        else -> SimpleDateFormat("d MMM, HH:mm", locale).format(Date(at))
    }
}

private fun activityChatTarget(item: ActivityItem): Triple<String?, String?, String?>? {
    return when (item.kind) {
        ActivityKind.LIVE -> when {
            item.channelId != null -> Triple(null, item.channelId, item.threadId)
            item.botId.isNotBlank() -> Triple(item.botId, null, item.threadId)
            else -> null
        }
        ActivityKind.DELEGATION -> when {
            item.channelId != null -> Triple(null, item.channelId, item.threadId)
            item.threadId != null && item.botId.isNotBlank() -> Triple(item.botId, null, item.threadId)
            item.sourceBotId != null -> Triple(item.sourceBotId, null, item.sourceThreadId)
            else -> null
        }
        ActivityKind.ROUTINE, ActivityKind.WEBHOOK ->
            if (item.threadId != null && item.botId.isNotBlank()) Triple(item.botId, null, item.threadId) else null
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActivityScreen(
    connection: CompanionConnection,
    chats: List<ConversationRecord>,
    refreshTick: Int,
    onAttentionCount: (Int) -> Unit,
    onOpenChat: (botId: String?, groupId: String?, threadId: String?) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val language = LocalAppLanguage.current
    var jobs by remember { mutableStateOf<List<DelegationJobRecord>>(emptyList()) }
    var runs by remember { mutableStateOf<List<RoutineRunRecord>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf(false) }
    var actionError by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableStateOf(0) }
    var filter by rememberSaveable { mutableStateOf(ActivityFilter.ALL) }
    var detailItem by remember { mutableStateOf<ActivityItem?>(null) }

    fun refresh() {
        reloadKey += 1
    }

    LaunchedEffect(connection.baseUrl, reloadKey, refreshTick) {
        if (jobs.isEmpty() && runs.isEmpty()) loading = true
        try {
            val api = CompanionApi(connection)
            val routines = api.routines()
            val delegations = api.jobs()
            runs = routines.runs
            jobs = delegations
            loadError = false
        } catch (_: Exception) {
            loadError = true
            actionError = "Couldn't load activity."
        } finally {
            loading = false
        }
    }

    val items = remember(jobs, runs, chats) { buildActivityItems(jobs, runs, chats) }
    val counts = remember(items) { activityCounts(items) }
    val filtered = remember(items, filter) { filterActivityItems(items, filter) }
    val attentionItems = remember(items) { items.filter { activityGroup(it.status) == "attention" } }

    LaunchedEffect(attentionItems.size) { onAttentionCount(attentionItems.size) }

    fun markSeen(item: ActivityItem) {
        val runId = item.runId ?: return
        scope.launch {
            try {
                CompanionApi(connection).markRoutineRunSeen(runId)
                refresh()
            } catch (_: Exception) {
                actionError = "Couldn't update that run."
            }
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(tr("Activity"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text(
                        tr("Scheduled and delegated work, and what needs you."),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = { refresh() }) {
                    Icon(Icons.Filled.Refresh, contentDescription = tr("Refresh"), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            if (actionError != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(top = 6.dp),
                    shape = RoundedCornerShape(13.dp),
                    color = kbErrorSurface(),
                    border = BorderStroke(1.dp, kbErrorAccent().copy(alpha = 0.3f)),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            tr(actionError!!),
                            color = kbErrorOnSurface(),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { actionError = null }) { Text(tr("Close")) }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                ActivityStat("Needs attention", counts[ActivityFilter.ATTENTION] ?: 0, kbWarningAccent(), Modifier.weight(1f))
                ActivityStat("Running", counts[ActivityFilter.RUNNING] ?: 0, kbInfoAccent(), Modifier.weight(1f))
                ActivityStat("Done", counts[ActivityFilter.DONE] ?: 0, MaterialTheme.colorScheme.primary, Modifier.weight(1f))
            }

            if (attentionItems.isNotEmpty()) {
                val first = attentionItems.first()
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(top = 9.dp),
                    shape = RoundedCornerShape(16.dp),
                    color = kbWarningSurface(),
                    border = BorderStroke(1.dp, kbWarningAccent().copy(alpha = 0.28f)),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(modifier = Modifier.size(30.dp), shape = RoundedCornerShape(10.dp), color = kbWarningAccent().copy(alpha = 0.14f)) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Icon(Icons.Filled.Warning, contentDescription = null, tint = kbWarningAccent(), modifier = Modifier.size(15.dp))
                            }
                        }
                        Column(modifier = Modifier.weight(1f).padding(horizontal = 9.dp)) {
                            Text(
                                first.title,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                (if (first.error != null) first.error else statusLabel(first.status, language)) + " · " + first.botName,
                                style = MaterialTheme.typography.bodySmall,
                                color = kbWarningOnSurface(),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        TextButton(onClick = { detailItem = first }) {
                            Text(tr("Open"), color = kbWarningAccent(), fontWeight = FontWeight.SemiBold)
                        }
                        if (first.isRoutineRun && first.isUnseenFailure) {
                            IconButton(onClick = { markSeen(first) }, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.Filled.Close, contentDescription = tr("Dismiss"), tint = kbWarningOnSurface(), modifier = Modifier.size(15.dp))
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp)
                    .padding(top = 9.dp, bottom = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                ActivityFilter.entries.forEach { option ->
                    MobileFilterChip(option.label, filter == option, { filter = option }, counts[option])
                }
            }

            when {
                loading && items.isEmpty() -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
                loadError && items.isEmpty() -> Column(
                    modifier = Modifier.fillMaxSize().padding(28.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Surface(modifier = Modifier.size(54.dp), shape = RoundedCornerShape(17.dp), color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Icon(Icons.Filled.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                    Spacer(Modifier.height(13.dp))
                    Text(tr("Couldn't load activity."), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(5.dp))
                    Text(
                        tr("Check the connection and try again."),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { refresh() }) { Text(tr("Try again")) }
                }
                filtered.isEmpty() -> Column(
                    modifier = Modifier.fillMaxSize().padding(28.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Surface(modifier = Modifier.size(54.dp), shape = RoundedCornerShape(17.dp), color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                    Spacer(Modifier.height(13.dp))
                    Text(
                        tr(if (items.isEmpty()) "No background work here." else "Nothing matches these filters"),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(5.dp))
                    Text(
                        tr(if (items.isEmpty()) "Scheduled runs, webhooks, delegations, and live turns will appear here." else "Open Settings to show hidden bots or group chats."),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                }
                else -> {
                    val rows = remember(filtered, filter) {
                        buildList<ActivityRow> {
                            if (filter == ActivityFilter.ALL) {
                                listOf(
                                    "attention" to "Needs attention",
                                    "running" to "Running",
                                    "done" to "Done",
                                ).forEach { (group, title) ->
                                    val groupItems = filtered.filter { activityGroup(it.status) == group }
                                    if (groupItems.isNotEmpty()) {
                                        add(ActivityRow.Header("$group:$title", title, groupItems.size))
                                        groupItems.forEach { add(ActivityRow.Item(it)) }
                                    }
                                }
                            } else {
                                if (filtered.isNotEmpty()) {
                                    val title = when (filter) {
                                        ActivityFilter.ALL -> "All"
                                        ActivityFilter.ATTENTION -> "Needs attention"
                                        ActivityFilter.RUNNING -> "Running"
                                        ActivityFilter.DONE -> "Done"
                                    }
                                    add(ActivityRow.Header("filter:${filter.name}", title, filtered.size))
                                    filtered.forEach { add(ActivityRow.Item(it)) }
                                }
                            }
                        }
                    }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        items(
                            rows,
                            key = {
                                when (it) {
                                    is ActivityRow.Header -> "h:${it.key}"
                                    is ActivityRow.Item -> it.item.id
                                }
                            },
                        ) { row ->
                            when (row) {
                                is ActivityRow.Header -> MobileSectionHeader(row.title, row.count)
                                is ActivityRow.Item -> ActivityCard(row.item, language) { detailItem = row.item }
                            }
                        }
                        item(key = "activity-bottom") { Spacer(Modifier.height(20.dp)) }
                    }
                }
            }
        }
    }

    detailItem?.let { item ->
        ActivityDetailSheet(
            connection = connection,
            item = item,
            language = language,
            onClose = { detailItem = null },
            onChanged = { refresh() },
            onOpenChat = { target ->
                detailItem = null
                onOpenChat(target.first, target.second, target.third)
            },
        )
    }
}

private sealed interface ActivityRow {
    data class Header(val key: String, val title: String, val count: Int) : ActivityRow
    data class Item(val item: ActivityItem) : ActivityRow
}

@Composable
private fun ActivityStat(label: String, count: Int, tone: Color, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(13.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)),
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(count.toString(), fontSize = 17.sp, fontWeight = FontWeight.Bold, color = tone, lineHeight = 19.sp)
            Text(
                tr(label),
                fontSize = 9.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@Composable
private fun ActivityCard(item: ActivityItem, language: AppLanguage, onClick: () -> Unit) {
    val tone = activityTone(item.status)
    val attention = activityGroup(item.status) == "attention"
    Surface(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp)).clickable(onClick = onClick),
        shape = RoundedCornerShape(15.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (attention) tone.copy(alpha = 0.36f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f),
        ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 11.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Surface(modifier = Modifier.size(32.dp), shape = RoundedCornerShape(10.dp), color = tone.copy(alpha = 0.14f)) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(activityIcon(item), contentDescription = null, tint = tone, modifier = Modifier.size(15.dp))
                }
            }
            Column(modifier = Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        item.title.ifBlank { activityKindLabel(item.kind, language) },
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Surface(shape = RoundedCornerShape(50), color = tone.copy(alpha = 0.14f)) {
                        Text(
                            statusLabel(item.status, language),
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = tone,
                        )
                    }
                }
                val kindLabel = activityKindLabel(item.kind, language)
                val botLabel = if (item.kind == ActivityKind.DELEGATION && item.sourceBotName != null) {
                    "${item.sourceBotName} → ${tr(item.botName)}"
                } else if (item.botName.isNotBlank()) {
                    tr(item.botName)
                } else ""
                val whenText = activityWhen(item.finishedAt ?: item.startedAt ?: item.scheduledFor ?: item.createdAt, language)
                val meta = listOf(kindLabel, botLabel, whenText).filter { it.isNotBlank() }.joinToString(" · ")
                Text(
                    meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val detail = item.detail
                if (!detail.isNullOrBlank()) {
                    Text(
                        detail.replace(Regex("\\s+"), " "),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (item.error != null) kbErrorAccent() else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.82f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ActivityDetailSheet(
    connection: CompanionConnection,
    item: ActivityItem,
    language: AppLanguage,
    onClose: () -> Unit,
    onChanged: () -> Unit,
    onOpenChat: (Triple<String?, String?, String?>) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val tone = activityTone(item.status)
    val chatTarget = remember(item) { activityChatTarget(item) }

    LaunchedEffect(item.id) {
        if (item.isRoutineRun && item.isUnseenFailure && item.runId != null) {
            runCatching { CompanionApi(connection).markRoutineRunSeen(item.runId) }
            onChanged()
        }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!busy) onClose() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.Top) {
                Surface(modifier = Modifier.size(36.dp), shape = RoundedCornerShape(11.dp), color = tone.copy(alpha = 0.14f)) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(activityIcon(item), contentDescription = null, tint = tone, modifier = Modifier.size(17.dp))
                    }
                }
                Column(modifier = Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    Text(item.title, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium)
                    Text(
                        activityKindLabel(item.kind, language) + " · " +
                            (if (item.kind == ActivityKind.DELEGATION && item.sourceBotName != null) {
                                "${item.sourceBotName} → ${tr(item.botName)}"
                            } else tr(item.botName)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Surface(shape = RoundedCornerShape(50), color = tone.copy(alpha = 0.14f)) {
                    Text(
                        statusLabel(item.status, language),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = tone,
                    )
                }
                IconButton(onClick = onClose, modifier = Modifier.size(30.dp), enabled = !busy) {
                    Icon(Icons.Filled.Close, contentDescription = tr("Close"), tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(17.dp))
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                item.scheduledFor?.let { ActivityMetaLine("Scheduled", activityWhen(it, language)) }
                item.startedAt?.let { ActivityMetaLine("Started", activityWhen(it, language)) }
                item.finishedAt?.let { ActivityMetaLine("Finished", activityWhen(it, language)) }
            }

            if (item.error != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(13.dp),
                    color = kbErrorSurface(),
                    border = BorderStroke(1.dp, kbErrorAccent().copy(alpha = 0.3f)),
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(tr("Error"), style = MaterialTheme.typography.labelSmall, color = kbErrorAccent(), fontWeight = FontWeight.SemiBold)
                        Text(item.error, style = MaterialTheme.typography.bodySmall, color = kbErrorOnSurface(), modifier = Modifier.padding(top = 3.dp))
                    }
                }
            }
            if (!item.result.isNullOrBlank()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(13.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)),
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(tr("Output"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.SemiBold)
                        Text(item.result, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(top = 3.dp))
                    }
                }
            }
            if (!item.message.isNullOrBlank()) {
                Text(
                    item.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!item.reason.isNullOrBlank()) {
                Text(
                    tr("Reason") + ": " + item.reason,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            error?.let { Text(tr(it), color = kbErrorAccent(), style = MaterialTheme.typography.bodySmall) }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                if (chatTarget != null) {
                    OutlinedButton(
                        onClick = { onOpenChat(chatTarget) },
                        enabled = !busy,
                        modifier = Modifier.weight(1f),
                    ) { Text(tr("Open chat")) }
                }
                if (item.isRoutineRun && item.runId != null && item.status in setOf("queued", "running", "waiting")) {
                    OutlinedButton(
                        onClick = {
                            if (busy) return@OutlinedButton
                            busy = true
                            error = null
                            scope.launch {
                                try {
                                    CompanionApi(connection).cancelRoutineRun(item.runId)
                                    onChanged()
                                    onClose()
                                } catch (_: Exception) {
                                    error = "Couldn't cancel that run."
                                } finally {
                                    busy = false
                                }
                            }
                        },
                        enabled = !busy,
                        modifier = Modifier.weight(1f),
                    ) { Text(tr("Cancel run")) }
                }
                if (item.routineId != null && item.status !in setOf("queued", "running", "waiting")) {
                    Button(
                        onClick = {
                            if (busy) return@Button
                            busy = true
                            error = null
                            scope.launch {
                                try {
                                    CompanionApi(connection).runRoutine(item.routineId!!)
                                    onChanged()
                                    onClose()
                                } catch (_: Exception) {
                                    error = "Couldn't run that schedule."
                                } finally {
                                    busy = false
                                }
                            }
                        },
                        enabled = !busy,
                        modifier = Modifier.weight(1f),
                    ) { Text(tr("Run again")) }
                }
            }
        }
    }
}

@Composable
private fun ActivityMetaLine(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(tr(label), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
    }
}
