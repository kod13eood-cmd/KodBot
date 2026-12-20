package com.kodbot.companion

import android.app.DatePickerDialog
import android.app.TimePickerDialog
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private enum class PlanSegment(val label: String) {
    UPCOMING("Upcoming"),
    CALENDAR("Calendar"),
    HISTORY("History"),
}

private enum class RunFilter(val label: String) {
    ALL("All"),
    FAILED("Failed"),
    RUNNING("Running"),
    COMPLETED("Completed"),
}

private val intervalPresets = listOf(5, 10, 15, 30, 60, 120, 240)
private val durationPresets = listOf(15, 30, 60, 120)

private fun localeFor(language: AppLanguage): Locale =
    if (language == AppLanguage.BG) Locale("bg", "BG") else Locale.US

private fun formatDateTime(at: Long, language: AppLanguage, pattern: String = "d MMM, HH:mm"): String =
    SimpleDateFormat(pattern, localeFor(language)).format(Date(at))

private fun formatTime(at: Long, pattern: String = "HH:mm"): String =
    SimpleDateFormat(pattern, Locale.US).format(Date(at))

private fun startOfMonth(at: Long): Long =
    Calendar.getInstance().apply {
        timeInMillis = at
        set(Calendar.DAY_OF_MONTH, 1)
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

private fun addMonths(at: Long, months: Int): Long =
    Calendar.getInstance().apply {
        timeInMillis = at
        add(Calendar.MONTH, months)
    }.timeInMillis

private fun dayOfWeek(at: Long): Int =
    Calendar.getInstance().apply { timeInMillis = at }.get(Calendar.DAY_OF_WEEK) - 1

private fun dayOfMonth(at: Long): Int =
    Calendar.getInstance().apply { timeInMillis = at }.get(Calendar.DAY_OF_MONTH)

private fun mondayOffset(at: Long): Int = (dayOfWeek(at) + 6) % 7

private fun isSameDay(a: Long, b: Long): Boolean = startOfDay(a) == startOfDay(b)

private fun nextRunLabel(routine: RoutineRecord, language: AppLanguage): String {
    val at = routine.nextRunAt
    if (at == null) return AppStrings.t(language, "No next run")
    val today = startOfDay(System.currentTimeMillis())
    val day = startOfDay(at)
    val whenText = when (day) {
        today -> AppStrings.t(language, "Today")
        addDays(today, 1) -> AppStrings.t(language, "Tomorrow")
        else -> SimpleDateFormat("d MMM", localeFor(language)).format(Date(at))
    }
    return "$whenText · ${formatTime(at)}"
}

@Composable
private fun runStatusColor(status: String): Color = when (status) {
    "failed", "missed" -> kbErrorAccent()
    "waiting" -> kbWarningAccent()
    "completed" -> MaterialTheme.colorScheme.primary
    "running", "queued" -> kbInfoAccent()
    else -> kbNeutralAccent()
}

private fun routineRunOnLabel(runOn: String): String = if (runOn == "cloud") "Cloud VM" else "CREW setup"

@Composable
private fun PlanSegmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(top = 8.dp),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)),
    ) {
        Row(modifier = Modifier.padding(3.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            options.forEachIndexed { index, option ->
                val active = index == selected
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(9.dp))
                        .background(if (active) MaterialTheme.colorScheme.surface else Color.Transparent)
                        .clickable { onSelect(index) }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        tr(option),
                        fontSize = 12.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlanScreen(
    connection: CompanionConnection,
    chats: List<ConversationRecord>,
    refreshTick: Int,
) {
    val scope = rememberCoroutineScope()
    val language = LocalAppLanguage.current
    val botChats = remember(chats) { chats.filter { it.kind == "bot" } }
    var routines by remember { mutableStateOf<List<RoutineRecord>>(emptyList()) }
    var runs by remember { mutableStateOf<List<RoutineRunRecord>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf(false) }
    var actionError by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableStateOf(0) }
    var segment by rememberSaveable { mutableStateOf(PlanSegment.UPCOMING) }
    var editorDraft by remember { mutableStateOf<RoutineDraft?>(null) }
    var detailRun by remember { mutableStateOf<RoutineRunRecord?>(null) }
    var busyId by remember { mutableStateOf<String?>(null) }

    fun refresh() {
        reloadKey += 1
    }

    LaunchedEffect(connection.baseUrl, reloadKey, refreshTick) {
        if (routines.isEmpty()) loading = true
        try {
            val response = CompanionApi(connection).routines()
            routines = response.routines
            runs = response.runs
            loadError = false
        } catch (_: Exception) {
            loadError = true
            actionError = "Couldn't load schedules."
        } finally {
            loading = false
        }
    }

    fun toggleRoutine(routine: RoutineRecord) {
        if (busyId != null) return
        busyId = routine.id
        actionError = null
        scope.launch {
            try {
                CompanionApi(connection).patchRoutine(
                    routine.id,
                    JSONObject().put("enabled", !routine.enabled),
                )
                refresh()
            } catch (_: Exception) {
                actionError = "Couldn't update that schedule."
            } finally {
                busyId = null
            }
        }
    }

    val activeCount = routines.count { it.enabled }
    val pausedCount = routines.count { !it.enabled }
    val topBar = @Composable {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(tr("Plan"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(
                    tr("Active") + ": $activeCount · " + tr("Paused") + ": $pausedCount",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = { refresh() }) {
                Icon(Icons.Filled.Refresh, contentDescription = tr("Refresh"), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(
                onClick = {
                    actionError = null
                    editorDraft = RoutineDraft(
                        botId = botChats.firstOrNull()?.id.orEmpty(),
                        schedule = RoutineSchedule.Daily("09:00", (0..6).toList()),
                    )
                },
                enabled = botChats.isNotEmpty(),
            ) {
                Icon(Icons.Filled.Add, contentDescription = tr("New schedule"), tint = MaterialTheme.colorScheme.primary)
            }
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(modifier = Modifier.fillMaxSize()) {
            topBar()
            PlanSegmented(
                options = PlanSegment.entries.map { it.label },
                selected = segment.ordinal,
                onSelect = { segment = PlanSegment.entries[it] },
            )
            if (actionError != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(top = 8.dp),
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
            when {
                loading && routines.isEmpty() -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
                loadError && routines.isEmpty() -> PlanEmptyState(
                    icon = Icons.Filled.Warning,
                    title = "Couldn't load schedules.",
                    body = "Check the connection and try again.",
                    actionLabel = "Try again",
                    onAction = { refresh() },
                )
                segment == PlanSegment.UPCOMING -> UpcomingTab(
                    routines = routines,
                    runs = runs,
                    bots = botChats,
                    language = language,
                    busyId = busyId,
                    onToggle = ::toggleRoutine,
                    onEdit = { routine ->
                        actionError = null
                        editorDraft = routineDraft(routine)
                    },
                    onNew = {
                        actionError = null
                        editorDraft = RoutineDraft(
                            botId = botChats.firstOrNull()?.id.orEmpty(),
                            schedule = RoutineSchedule.Daily("09:00", (0..6).toList()),
                        )
                    },
                )
                segment == PlanSegment.CALENDAR -> CalendarTab(
                    routines = routines,
                    runs = runs,
                    bots = botChats,
                    language = language,
                    busyId = busyId,
                    onToggle = ::toggleRoutine,
                    onEdit = { routine -> editorDraft = routineDraft(routine) },
                    onRun = { detailRun = it },
                )
                else -> HistoryTab(
                    runs = runs,
                    bots = botChats,
                    language = language,
                    onRun = { detailRun = it },
                )
            }
        }
    }

    editorDraft?.let { draft ->
        RoutineEditorSheet(
            connection = connection,
            initial = draft,
            bots = botChats,
            onClose = { editorDraft = null },
            onChanged = { refresh() },
            onRun = {
                editorDraft = null
                refresh()
                segment = PlanSegment.HISTORY
            },
        )
    }

    detailRun?.let { run ->
        RunDetailSheet(
            connection = connection,
            run = run,
            bots = botChats,
            routine = routines.firstOrNull { it.id == run.routineId },
            language = language,
            onClose = { detailRun = null },
            onChanged = { refresh() },
            onRan = {
                detailRun = null
                refresh()
                segment = PlanSegment.HISTORY
            },
        )
    }
}

@Composable
private fun PlanEmptyState(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    body: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(modifier = Modifier.size(54.dp), shape = RoundedCornerShape(17.dp), color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            }
        }
        Spacer(Modifier.height(13.dp))
        Text(tr(title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(5.dp))
        Text(
            tr(body),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(12.dp))
            Button(onClick = onAction) { Text(tr(actionLabel)) }
        }
    }
}

@Composable
private fun WeekStrip(routines: List<RoutineRecord>, runs: List<RoutineRunRecord>, language: AppLanguage) {
    val today = startOfDay(System.currentTimeMillis())
    val weekStart = addDays(today, -mondayOffset(today))
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(top = 10.dp),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            for (offset in 0 until 7) {
                val day = addDays(weekStart, offset)
                val hasItems = routinesOnDay(routines, day).isNotEmpty() || runsOnDay(runs, day).isNotEmpty()
                val isToday = day == today
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(11.dp))
                        .background(if (isToday) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else Color.Transparent)
                        .padding(vertical = 5.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        weekdayShort(dayOfWeek(day), language),
                        fontSize = 9.sp,
                        color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                    )
                    Text(
                        dayOfMonth(day).toString(),
                        fontSize = 12.sp,
                        fontWeight = if (isToday) FontWeight.Bold else FontWeight.Medium,
                        color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    )
                    Box(
                        modifier = Modifier
                            .size(4.dp)
                            .clip(CircleShape)
                            .background(if (hasItems) (if (isToday) MaterialTheme.colorScheme.primary else kbInfoAccent()) else Color.Transparent),
                    )
                }
            }
        }
    }
}

@Composable
private fun UpcomingTab(
    routines: List<RoutineRecord>,
    runs: List<RoutineRunRecord>,
    bots: List<ConversationRecord>,
    language: AppLanguage,
    busyId: String?,
    onToggle: (RoutineRecord) -> Unit,
    onEdit: (RoutineRecord) -> Unit,
    onNew: () -> Unit,
) {
    val today = startOfDay(System.currentTimeMillis())
    val active = remember(routines) {
        routines.filter { it.enabled }.sortedWith(compareBy<RoutineRecord> { it.nextRunAt ?: Long.MAX_VALUE }.thenBy { it.name.lowercase() })
    }
    val paused = remember(routines) { pausedRoutines(routines) }
    val todayRoutines = active.filter { it.nextRunAt != null && startOfDay(it.nextRunAt) == today }
    val tomorrowRoutines = active.filter { it.nextRunAt != null && startOfDay(it.nextRunAt) == addDays(today, 1) }
    val laterRoutines = active.filterNot { it in todayRoutines || it in tomorrowRoutines }
    val botById = remember(bots) { bots.associateBy { it.id } }

    if (routines.isEmpty()) {
        PlanEmptyState(
            icon = Icons.Filled.DateRange,
            title = "No schedules yet",
            body = "Create a schedule and the bot will run it on time.",
            actionLabel = "New schedule",
            onAction = onNew,
        )
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "week") { WeekStrip(routines, runs, language) }
        if (todayRoutines.isNotEmpty()) {
            item(key = "h-today") { Box(Modifier.padding(horizontal = 16.dp)) { MobileSectionHeader("Today", todayRoutines.size) } }
            items(todayRoutines, key = { "today:${it.id}" }) { routine ->
                Box(Modifier.padding(horizontal = 14.dp)) {
                    RoutineCard(routine, botById[routine.botId], language, busyId == routine.id, onToggle, onEdit)
                }
            }
        }
        if (tomorrowRoutines.isNotEmpty()) {
            item(key = "h-tomorrow") { Box(Modifier.padding(horizontal = 16.dp)) { MobileSectionHeader("Tomorrow", tomorrowRoutines.size) } }
            items(tomorrowRoutines, key = { "tomorrow:${it.id}" }) { routine ->
                Box(Modifier.padding(horizontal = 14.dp)) {
                    RoutineCard(routine, botById[routine.botId], language, busyId == routine.id, onToggle, onEdit)
                }
            }
        }
        if (laterRoutines.isNotEmpty()) {
            item(key = "h-later") { Box(Modifier.padding(horizontal = 16.dp)) { MobileSectionHeader("Upcoming", laterRoutines.size) } }
            items(laterRoutines, key = { "later:${it.id}" }) { routine ->
                Box(Modifier.padding(horizontal = 14.dp)) {
                    RoutineCard(routine, botById[routine.botId], language, busyId == routine.id, onToggle, onEdit)
                }
            }
        }
        if (paused.isNotEmpty()) {
            item(key = "h-paused") { Box(Modifier.padding(horizontal = 16.dp)) { MobileSectionHeader("Paused", paused.size) } }
            items(paused, key = { "paused:${it.id}" }) { routine ->
                Box(Modifier.padding(horizontal = 14.dp)) {
                    RoutineCard(routine, botById[routine.botId], language, busyId == routine.id, onToggle, onEdit)
                }
            }
        }
    }
}

@Composable
private fun RoutineCard(
    routine: RoutineRecord,
    bot: ConversationRecord?,
    language: AppLanguage,
    busy: Boolean,
    onToggle: (RoutineRecord) -> Unit,
    onEdit: (RoutineRecord) -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(enabled = !busy) { onEdit(routine) },
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (routine.enabled) MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)
            else kbWarningAccent().copy(alpha = 0.22f),
        ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Surface(
                modifier = Modifier.size(36.dp),
                shape = RoundedCornerShape(11.dp),
                color = if (routine.runOn == "cloud") kbInfoAccent().copy(alpha = 0.14f) else MaterialTheme.colorScheme.primary.copy(alpha = 0.13f),
            ) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Filled.DateRange,
                        contentDescription = null,
                        tint = if (routine.runOn == "cloud") kbInfoAccent() else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(17.dp),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text(
                    routine.name,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    modifier = Modifier.padding(top = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (bot != null) {
                        BotAvatar(color = bot.color, name = bot.name, size = 16.dp, role = bot.role, shape = bot.mascotShape)
                        Spacer(Modifier.width(5.dp))
                    }
                    Text(
                        (bot?.name ?: tr("Unknown bot")) + " · " + scheduleLabel(routine.schedule, language),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    (if (routine.enabled) nextRunLabel(routine, language) else tr("Paused")) +
                        " · " + tr(routineRunOnLabel(routine.runOn)),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                    modifier = Modifier.padding(top = 4.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (busy) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.primary)
            } else {
                Switch(
                    checked = routine.enabled,
                    onCheckedChange = { onToggle(routine) },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                        checkedTrackColor = MaterialTheme.colorScheme.primary,
                        uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        uncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant,
                    ),
                )
            }
        }
    }
}

@Composable
private fun CalendarTab(
    routines: List<RoutineRecord>,
    runs: List<RoutineRunRecord>,
    bots: List<ConversationRecord>,
    language: AppLanguage,
    busyId: String?,
    onToggle: (RoutineRecord) -> Unit,
    onEdit: (RoutineRecord) -> Unit,
    onRun: (RoutineRunRecord) -> Unit,
) {
    val today = startOfDay(System.currentTimeMillis())
    var monthOffset by rememberSaveable { mutableStateOf(0) }
    var selectedDay by rememberSaveable { mutableStateOf(today) }
    val month = remember(monthOffset) { addMonths(startOfMonth(today), monthOffset) }
    val gridStart = remember(month) { addDays(month, -mondayOffset(month)) }
    val botById = remember(bots) { bots.associateBy { it.id } }
    val dayRoutines = routinesOnDay(routines, selectedDay)
    val dayRuns = runsOnDay(runs, selectedDay)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "month-header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { monthOffset -= 1 }) {
                    Icon(Icons.Filled.KeyboardArrowLeft, contentDescription = tr("Previous month"), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(
                    SimpleDateFormat("LLLL yyyy", localeFor(language)).format(Date(month)).replaceFirstChar { it.titlecase(localeFor(language)) },
                    modifier = Modifier.weight(1f),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                )
                IconButton(onClick = { monthOffset += 1 }) {
                    Icon(Icons.Filled.KeyboardArrowRight, contentDescription = tr("Next month"), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item(key = "weekday-labels") {
            Row(modifier = Modifier.fillMaxWidth()) {
                for (index in 0 until 7) {
                    Text(
                        weekdayShort((index + 1) % 7, language),
                        modifier = Modifier.weight(1f),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    )
                }
            }
        }
        item(key = "month-grid") {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (week in 0 until 6) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (weekday in 0 until 7) {
                            val day = addDays(gridStart, week * 7 + weekday)
                            val inMonth = Calendar.getInstance().apply { timeInMillis = day }.get(Calendar.MONTH) ==
                                Calendar.getInstance().apply { timeInMillis = month }.get(Calendar.MONTH)
                            val selected = day == selectedDay
                            val isToday = day == today
                            val hasRoutine = routinesOnDay(routines, day).isNotEmpty()
                            val hasRun = runsOnDay(runs, day).isNotEmpty()
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        when {
                                            selected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
                                            isToday -> MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
                                            else -> MaterialTheme.colorScheme.surface
                                        },
                                    )
                                    .clickable { selectedDay = day }
                                    .padding(vertical = 5.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        dayOfMonth(day).toString(),
                                        fontSize = 12.sp,
                                        fontWeight = if (selected || isToday) FontWeight.Bold else FontWeight.Normal,
                                        color = when {
                                            !inMonth -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                            selected || isToday -> MaterialTheme.colorScheme.primary
                                            else -> MaterialTheme.colorScheme.onSurface
                                        },
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.height(5.dp)) {
                                        if (hasRoutine && inMonth) {
                                            Box(Modifier.size(4.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
                                        }
                                        if (hasRun && inMonth) {
                                            Box(Modifier.size(4.dp).clip(CircleShape).background(kbInfoAccent()))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        item(key = "selected-header") {
            Column(modifier = Modifier.padding(top = 4.dp)) {
                Text(
                    formatDateTime(selectedDay, language, "EEEE, d MMMM"),
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                )
                Text(
                    tr("Schedule") + " · ${dayRoutines.size} · " + tr("Runs") + " · ${dayRuns.size}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (dayRoutines.isEmpty() && dayRuns.isEmpty()) {
            item(key = "empty-day") {
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    shape = RoundedCornerShape(15.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)),
                ) {
                    Text(
                        tr("Nothing scheduled for this day"),
                        modifier = Modifier.padding(16.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
        items(dayRoutines, key = { "cal-r:${it.id}" }) { routine ->
            RoutineCard(routine, botById[routine.botId], language, busyId == routine.id, onToggle, onEdit)
        }
        items(dayRuns, key = { "cal-run:${it.id}" }) { run ->
            RunCard(run, botById[run.botId], language, onClick = { onRun(run) })
        }
    }
}

@Composable
private fun HistoryTab(
    runs: List<RoutineRunRecord>,
    bots: List<ConversationRecord>,
    language: AppLanguage,
    onRun: (RoutineRunRecord) -> Unit,
) {
    var filter by rememberSaveable { mutableStateOf(RunFilter.ALL) }
    val sorted = remember(runs) { sortRunsNewest(runs) }
    val botById = remember(bots) { bots.associateBy { it.id } }
    val filtered = remember(sorted, filter) {
        when (filter) {
            RunFilter.ALL -> sorted
            RunFilter.FAILED -> sorted.filter { it.status == "failed" || it.status == "missed" }
            RunFilter.RUNNING -> sorted.filter { it.status in setOf("queued", "running", "waiting") }
            RunFilter.COMPLETED -> sorted.filter { it.status == "completed" }
        }
    }
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 14.dp)
                .padding(top = 9.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            RunFilter.entries.forEach { option ->
                val count = when (option) {
                    RunFilter.ALL -> sorted.size
                    RunFilter.FAILED -> sorted.count { it.status == "failed" || it.status == "missed" }
                    RunFilter.RUNNING -> sorted.count { it.status in setOf("queued", "running", "waiting") }
                    RunFilter.COMPLETED -> sorted.count { it.status == "completed" }
                }
                MobileFilterChip(option.label, filter == option, { filter = option }, count)
            }
        }
        if (filtered.isEmpty()) {
            PlanEmptyState(
                icon = Icons.Filled.Refresh,
                title = "No runs yet",
                body = "Scheduled and manual runs will appear here.",
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                items(filtered.take(150), key = { it.id }) { run ->
                    RunCard(run, botById[run.botId], language, onClick = { onRun(run) })
                }
                item(key = "history-bottom") { Spacer(Modifier.height(20.dp)) }
            }
        }
    }
}

@Composable
private fun RunCard(
    run: RoutineRunRecord,
    bot: ConversationRecord?,
    language: AppLanguage,
    onClick: () -> Unit,
) {
    val tone = runStatusColor(run.status)
    Surface(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp)).clickable(onClick = onClick),
        shape = RoundedCornerShape(15.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 11.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Surface(modifier = Modifier.size(32.dp), shape = RoundedCornerShape(10.dp), color = tone.copy(alpha = 0.14f)) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        if (run.status == "completed") Icons.Filled.Check else Icons.Filled.Refresh,
                        contentDescription = null,
                        tint = tone,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        run.routineName,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Surface(shape = RoundedCornerShape(50), color = tone.copy(alpha = 0.14f)) {
                        Text(
                            statusLabel(run.status, language),
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = tone,
                        )
                    }
                }
                val botName = bot?.name ?: tr("Unknown bot")
                Text(
                    "$botName · " + formatDateTime(run.scheduledFor, language),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val preview = run.error ?: run.output
                if (!preview.isNullOrBlank()) {
                    Text(
                        preview.replace(Regex("\\s+"), " "),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (run.error != null) kbErrorAccent() else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun WeekdayChips(selected: Set<Int>, language: AppLanguage, onToggle: (Int) -> Unit) {
    val order = listOf(1, 2, 3, 4, 5, 6, 0)
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        order.forEach { day ->
            val active = day in selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(31.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.15f) else MaterialTheme.colorScheme.surfaceVariant)
                    .clickable { onToggle(day) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    weekdayShort(day, language),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RoutineEditorSheet(
    connection: CompanionConnection,
    initial: RoutineDraft,
    bots: List<ConversationRecord>,
    onClose: () -> Unit,
    onChanged: () -> Unit,
    onRun: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val language = LocalAppLanguage.current
    val existing = initial.id != null
    var name by remember(initial) { mutableStateOf(initial.name) }
    var prompt by remember(initial) { mutableStateOf(initial.prompt) }
    var botId by remember(initial) { mutableStateOf(initial.botId) }
    var runOn by remember(initial) { mutableStateOf(initial.runOn) }
    var scheduleKind by remember(initial) {
        mutableStateOf(
            when (initial.schedule) {
                is RoutineSchedule.Once -> "once"
                is RoutineSchedule.Daily -> "daily"
                is RoutineSchedule.Interval -> "interval"
            },
        )
    }
    var dailyTime by remember(initial) { mutableStateOf((initial.schedule as? RoutineSchedule.Daily)?.time ?: "09:00") }
    var weekdays by remember(initial) {
        mutableStateOf(
            when (val schedule = initial.schedule) {
                is RoutineSchedule.Daily -> schedule.weekdays.toSet()
                is RoutineSchedule.Interval -> schedule.weekdays.toSet()
                else -> (0..6).toSet()
            },
        )
    }
    var onceAt by remember(initial) {
        mutableLongStateOf((initial.schedule as? RoutineSchedule.Once)?.at ?: (System.currentTimeMillis() + 3_600_000L))
    }
    var everyMinutes by remember(initial) { mutableStateOf((initial.schedule as? RoutineSchedule.Interval)?.everyMinutes ?: 15) }
    var startTime by remember(initial) { mutableStateOf((initial.schedule as? RoutineSchedule.Interval)?.startTime) }
    var endTime by remember(initial) { mutableStateOf((initial.schedule as? RoutineSchedule.Interval)?.endTime) }
    var durationMinutes by remember(initial) { mutableStateOf(initial.durationMinutes) }
    var enabled by remember(initial) { mutableStateOf(initial.enabled) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }

    fun toggleDay(day: Int) {
        weekdays = if (day in weekdays) {
            if (weekdays.size <= 1) weekdays else weekdays - day
        } else weekdays + day
    }

    fun buildDraft(): RoutineDraft? {
        val cleanName = name.trim()
        val cleanPrompt = prompt.trim()
        if (cleanName.isEmpty()) {
            error = "Give the schedule a name."
            return null
        }
        if (cleanPrompt.isEmpty()) {
            error = "Tell the bot what to do."
            return null
        }
        if (botId.isBlank() || bots.none { it.id == botId }) {
            error = "Choose a bot."
            return null
        }
        if (weekdays.isEmpty() && scheduleKind != "once") {
            error = "Choose at least one day."
            return null
        }
        val schedule = when (scheduleKind) {
            "once" -> {
                if (onceAt <= System.currentTimeMillis()) {
                    error = "Choose a future date and time."
                    return null
                }
                RoutineSchedule.Once(onceAt)
            }
            "interval" -> {
                if (everyMinutes < 5) {
                    error = "The interval must be at least 5 minutes."
                    return null
                }
                if ((startTime == null) != (endTime == null)) {
                    error = "Choose both a start and an end time, or neither."
                    return null
                }
                if (startTime != null && endTime != null && endTime!! <= startTime!!) {
                    error = "The time window must end after it starts."
                    return null
                }
                RoutineSchedule.Interval(everyMinutes, startTime, endTime, weekdays.toList().sorted())
            }
            else -> RoutineSchedule.Daily(dailyTime, weekdays.toList().sorted())
        }
        error = null
        return RoutineDraft(
            id = initial.id,
            name = cleanName,
            prompt = cleanPrompt,
            botId = botId,
            workerBotId = initial.workerBotId,
            runOn = runOn,
            schedule = schedule,
            durationMinutes = durationMinutes,
            enabled = if (existing) enabled else true,
        )
    }

    fun save(runAfter: Boolean) {
        if (busy) return
        val draft = buildDraft() ?: return
        busy = true
        scope.launch {
            try {
                val api = CompanionApi(connection)
                val saved = if (draft.id == null) api.createRoutine(draft) else api.updateRoutine(draft.id, draft)
                onChanged()
                if (runAfter) {
                    api.runRoutine(saved.id)
                    onChanged()
                    onRun()
                } else {
                    onClose()
                }
            } catch (_: Exception) {
                error = if (draft.id == null) "Couldn't save that schedule." else "Couldn't update that schedule."
            } finally {
                busy = false
            }
        }
    }

    fun runExisting() {
        if (busy) return
        val draft = buildDraft()
        if (draft?.id == null) {
            save(runAfter = true)
            return
        }
        busy = true
        scope.launch {
            try {
                val api = CompanionApi(connection)
                val saved = api.updateRoutine(draft.id, draft)
                api.runRoutine(saved.id)
                onChanged()
                onRun()
            } catch (_: Exception) {
                error = "Couldn't run that schedule."
            } finally {
                busy = false
            }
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
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        tr(if (existing) "Edit schedule" else "New schedule"),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        tr("Give a CREW scheduled work with a calendar you can trust."),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (existing) {
                    IconButton(onClick = { confirmDelete = true }, enabled = !busy) {
                        Icon(Icons.Filled.Delete, contentDescription = tr("Delete"), tint = kbErrorAccent())
                    }
                }
                IconButton(onClick = onClose, enabled = !busy) {
                    Icon(Icons.Filled.Close, contentDescription = tr("Close"), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(tr("Schedule name")) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                enabled = !busy,
            )
            OutlinedTextField(
                value = prompt,
                onValueChange = { prompt = it },
                label = { Text(tr("Instructions")) },
                minLines = 3,
                maxLines = 6,
                modifier = Modifier.fillMaxWidth(),
                enabled = !busy,
            )

            Text(tr("Bot"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                bots.forEach { bot ->
                    val selected = bot.id == botId
                    Surface(
                        modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable(enabled = !busy) { botId = bot.id },
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(1.dp, if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BotAvatar(color = bot.color, name = bot.name, size = 22.dp, role = bot.role, shape = bot.mascotShape)
                            Spacer(Modifier.width(6.dp))
                            Text(bot.name, fontSize = 12.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
                        }
                    }
                }
            }

            Text(tr("Runs on"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            PlanSegmented(
                options = listOf("CREW setup", "Cloud VM"),
                selected = if (runOn == "cloud") 1 else 0,
                onSelect = { runOn = if (it == 1) "cloud" else "crew" },
            )
            Spacer(Modifier.height(2.dp))
            Text(tr("Schedule"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            PlanSegmented(
                options = listOf("Once", "Every day", "Interval"),
                selected = when (scheduleKind) {
                    "once" -> 0
                    "daily" -> 1
                    else -> 2
                },
                onSelect = { index ->
                    scheduleKind = when (index) {
                        0 -> "once"
                        1 -> "daily"
                        else -> "interval"
                    }
                },
            )
            Spacer(Modifier.height(2.dp))

            when (scheduleKind) {
                "once" -> {
                    val calendar = Calendar.getInstance().apply { timeInMillis = onceAt }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                DatePickerDialog(
                                    context,
                                    { _, year, month, day ->
                                        val next = Calendar.getInstance().apply {
                                            timeInMillis = onceAt
                                            set(Calendar.YEAR, year)
                                            set(Calendar.MONTH, month)
                                            set(Calendar.DAY_OF_MONTH, day)
                                        }
                                        onceAt = next.timeInMillis
                                    },
                                    calendar.get(Calendar.YEAR),
                                    calendar.get(Calendar.MONTH),
                                    calendar.get(Calendar.DAY_OF_MONTH),
                                ).show()
                            },
                            modifier = Modifier.weight(1f),
                            enabled = !busy,
                        ) { Text(SimpleDateFormat("d MMM yyyy", localeFor(language)).format(Date(onceAt))) }
                        OutlinedButton(
                            onClick = {
                                TimePickerDialog(
                                    context,
                                    { _, hour, minute ->
                                        val next = Calendar.getInstance().apply {
                                            timeInMillis = onceAt
                                            set(Calendar.HOUR_OF_DAY, hour)
                                            set(Calendar.MINUTE, minute)
                                            set(Calendar.SECOND, 0)
                                        }
                                        onceAt = next.timeInMillis
                                    },
                                    calendar.get(Calendar.HOUR_OF_DAY),
                                    calendar.get(Calendar.MINUTE),
                                    true,
                                ).show()
                            },
                            modifier = Modifier.weight(1f),
                            enabled = !busy,
                        ) { Text(formatTime(onceAt)) }
                    }
                }
                "daily" -> {
                    OutlinedButton(
                        onClick = {
                            val parts = dailyTime.split(":").mapNotNull { it.toIntOrNull() }
                            TimePickerDialog(
                                context,
                                { _, hour, minute ->
                                    dailyTime = String.format(Locale.US, "%02d:%02d", hour, minute)
                                },
                                parts.getOrNull(0) ?: 9,
                                parts.getOrNull(1) ?: 0,
                                true,
                            ).show()
                        },
                        enabled = !busy,
                    ) { Text(dailyTime) }
                    WeekdayChips(weekdays, language) { if (!busy) toggleDay(it) }
                }
                else -> {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        intervalPresets.forEach { value ->
                            MobileFilterChip(
                                label = AppStrings.t(language, "Every {count} min").replace("{count}", value.toString()),
                                selected = everyMinutes == value,
                                onClick = { if (!busy) everyMinutes = value },
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        if (startTime == null) {
                            OutlinedButton(onClick = { startTime = "09:00"; endTime = "18:00" }, enabled = !busy) {
                                Text(tr("Add time window"))
                            }
                        } else {
                            OutlinedButton(
                                onClick = {
                                    val parts = startTime!!.split(":").mapNotNull { it.toIntOrNull() }
                                    TimePickerDialog(
                                        context,
                                        { _, hour, minute -> startTime = String.format(Locale.US, "%02d:%02d", hour, minute) },
                                        parts.getOrNull(0) ?: 9,
                                        parts.getOrNull(1) ?: 0,
                                        true,
                                    ).show()
                                },
                                enabled = !busy,
                            ) { Text(startTime!!) }
                            Text("–", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            OutlinedButton(
                                onClick = {
                                    val parts = endTime!!.split(":").mapNotNull { it.toIntOrNull() }
                                    TimePickerDialog(
                                        context,
                                        { _, hour, minute -> endTime = String.format(Locale.US, "%02d:%02d", hour, minute) },
                                        parts.getOrNull(0) ?: 18,
                                        parts.getOrNull(1) ?: 0,
                                        true,
                                    ).show()
                                },
                                enabled = !busy,
                            ) { Text(endTime!!) }
                            TextButton(onClick = { startTime = null; endTime = null }, enabled = !busy) { Text(tr("Clear")) }
                        }
                    }
                    WeekdayChips(weekdays, language) { if (!busy) toggleDay(it) }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                durationPresets.forEach { value ->
                    MobileFilterChip(
                        label = AppStrings.t(language, "{count} min").replace("{count}", value.toString()),
                        selected = durationMinutes == value,
                        onClick = { if (!busy) durationMinutes = value },
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Active"), modifier = Modifier.weight(1f), fontSize = 13.sp)
                Switch(
                    checked = enabled,
                    onCheckedChange = { if (!busy && existing) enabled = it },
                    enabled = existing && !busy,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                        checkedTrackColor = MaterialTheme.colorScheme.primary,
                    ),
                )
            }

            error?.let {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = kbErrorSurface(),
                    border = BorderStroke(1.dp, kbErrorAccent().copy(alpha = 0.3f)),
                ) {
                    Text(
                        tr(it),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        color = kbErrorOnSurface(),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { runExisting() },
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                ) { Text(tr("Run now")) }
                Button(
                    onClick = { save(runAfter = false) },
                    enabled = !busy && bots.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                ) {
                    if (busy) CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                    else Text(tr(if (existing) "Save changes" else "Create schedule"))
                }
            }
        }
    }

    if (confirmDelete && initial.id != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(tr("Delete this schedule?")) },
            text = { Text(tr("Delete this schedule? Future runs will stop. Past runs stay in History.")) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        if (busy) return@TextButton
                        busy = true
                        scope.launch {
                            try {
                                CompanionApi(connection).deleteRoutine(initial.id)
                                onChanged()
                                onClose()
                            } catch (_: Exception) {
                                error = "Couldn't delete that schedule."
                            } finally {
                                busy = false
                            }
                        }
                    },
                ) { Text(tr("Delete"), color = kbErrorAccent()) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(tr("Cancel")) } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RunDetailSheet(
    connection: CompanionConnection,
    run: RoutineRunRecord,
    bots: List<ConversationRecord>,
    routine: RoutineRecord?,
    language: AppLanguage,
    onClose: () -> Unit,
    onChanged: () -> Unit,
    onRan: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val bot = bots.firstOrNull { it.id == run.botId }
    LaunchedEffect(run.id) {
        if (run.isUnseenFailure()) {
            runCatching { CompanionApi(connection).markRoutineRunSeen(run.id) }
            onChanged()
        }
    }
    ModalBottomSheet(
        onDismissRequest = onClose,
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
                Surface(
                    modifier = Modifier.size(36.dp),
                    shape = RoundedCornerShape(11.dp),
                    color = runStatusColor(run.status).copy(alpha = 0.14f),
                ) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            if (run.status == "completed") Icons.Filled.Check else Icons.Filled.Refresh,
                            contentDescription = null,
                            tint = runStatusColor(run.status),
                            modifier = Modifier.size(17.dp),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    Text(run.routineName, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium)
                    Text(
                        (bot?.name ?: tr("Unknown bot")) + " · " + tr(routineRunOnLabel(run.runOn)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Surface(shape = RoundedCornerShape(50), color = runStatusColor(run.status).copy(alpha = 0.14f)) {
                    Text(
                        statusLabel(run.status, language),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = runStatusColor(run.status),
                    )
                }
                IconButton(onClick = onClose, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Filled.Close, contentDescription = tr("Close"), tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(17.dp))
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                RunMetaLine("Scheduled", formatDateTime(run.scheduledFor, language))
                run.startedAt?.let { RunMetaLine("Started", formatDateTime(it, language)) }
                run.finishedAt?.let { RunMetaLine("Finished", formatDateTime(it, language)) }
                run.durationMinutes?.let { RunMetaLine("Duration", AppStrings.t(language, "{count} min").replace("{count}", it.toString())) }
                run.cost?.let { RunMetaLine("Cost", String.format(Locale.US, "$%.4f", it)) }
            }
            if (run.error != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(13.dp),
                    color = kbErrorSurface(),
                    border = BorderStroke(1.dp, kbErrorAccent().copy(alpha = 0.3f)),
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(tr("Error"), style = MaterialTheme.typography.labelSmall, color = kbErrorAccent(), fontWeight = FontWeight.SemiBold)
                        Text(run.error, style = MaterialTheme.typography.bodySmall, color = kbErrorOnSurface(), modifier = Modifier.padding(top = 3.dp))
                    }
                }
            }
            if (!run.output.isNullOrBlank()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(13.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)),
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(tr("Output"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.SemiBold)
                        Text(
                            run.output,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(top = 3.dp),
                        )
                    }
                }
            }
            if (run.prompt != null) {
                Text(
                    run.prompt,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            error?.let { Text(tr(it), color = kbErrorAccent(), style = MaterialTheme.typography.bodySmall) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                if (run.status in setOf("queued", "running", "waiting")) {
                    OutlinedButton(
                        onClick = {
                            if (busy) return@OutlinedButton
                            busy = true
                            error = null
                            scope.launch {
                                try {
                                    CompanionApi(connection).cancelRoutineRun(run.id)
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
                if (routine != null) {
                    Button(
                        onClick = {
                            if (busy) return@Button
                            busy = true
                            error = null
                            scope.launch {
                                try {
                                    CompanionApi(connection).runRoutine(routine.id)
                                    onChanged()
                                    onRan()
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
private fun RunMetaLine(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(tr(label), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
    }
}
