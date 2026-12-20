package com.kodbot.companion

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect

@Composable
fun SettingsScreen(
    connection: CompanionConnection,
    chats: List<ConversationRecord>,
    engines: List<EngineRecord>,
    theme: AppTheme,
    onThemeChange: (AppTheme) -> Unit,
    developerMode: Boolean,
    onDeveloperModeChange: (Boolean) -> Unit,
    showHiddenBots: Boolean,
    showGroups: Boolean,
    desktopMode: Boolean,
    onDesktopModeChange: (Boolean) -> Unit,
    busy: Boolean,
    message: String?,
    error: String?,
    showBack: Boolean = true,
    onBack: () -> Unit,
    onTestServer: (String) -> Unit,
    onSaveServerAddress: (String) -> Unit,
    onRefreshEngines: () -> Unit,
    onShowHiddenBots: (Boolean) -> Unit,
    onShowGroups: (Boolean) -> Unit,
    onSelectModel: (ConversationRecord, EngineRecord, ModelOptionRecord) -> Unit,
    onSetAutoModel: (ConversationRecord, Boolean, List<ModelSelectionRecord>) -> Unit,
    onSetEconomyModel: (ConversationRecord, Boolean) -> Unit,
    onLanguageChange: (AppLanguage) -> Unit,
    onCreateTeam: (ConversationRecord, String) -> Unit,
    onJoinTeam: (ConversationRecord, String) -> Unit,
    onLeaveTeam: (ConversationRecord, String) -> Unit,
    onTransferTeam: (String, String) -> Unit,
    onDisconnect: () -> Unit,
    updateState: UpdateUiState,
    appVersion: String,
    onCheckForUpdates: () -> Unit,
    onInstallUpdate: () -> Unit,
    onDownloadApk: () -> Unit,
) {
    val context = LocalContext.current
    val language = LocalAppLanguage.current
    var address by rememberSaveable(connection.baseUrl) { mutableStateOf(connection.baseUrl) }
    var modelBotKey by rememberSaveable { mutableStateOf<String?>(null) }
    var teamBotKey by rememberSaveable { mutableStateOf<String?>(null) }
    var poolBotKey by rememberSaveable { mutableStateOf<String?>(null) }
    var knowledgeOpen by rememberSaveable { mutableStateOf(false) }
    var page by rememberSaveable { mutableStateOf(SettingsPage.HOME) }
    var query by rememberSaveable { mutableStateOf("") }
    var notificationsEnabled by remember { mutableStateOf(notificationsAllowed(context)) }
    var about by remember { mutableStateOf<AboutRecord?>(null) }
    var aboutLoading by remember { mutableStateOf(false) }
    var aboutError by remember { mutableStateOf<String?>(null) }
    var aboutReload by remember { mutableStateOf(0) }

    val bots = chats.filter { it.kind == "bot" }
    val modelBot = bots.firstOrNull { it.key == modelBotKey }
    val teamBot = bots.firstOrNull { it.key == teamBotKey }
    val poolBot = bots.firstOrNull { it.key == poolBotKey }
    val teamGroups = bots
        .filter { !it.teamId.isNullOrBlank() }
        .groupBy { it.teamId.orEmpty() }
        .map { (id, members) -> TeamSummary(id, members.first().teamName.orEmpty(), members) }
        .sortedBy { it.name.lowercase() }

    BackHandler(enabled = page != SettingsPage.HOME) {
        page = SettingsPage.HOME
        query = ""
    }

    LaunchedEffect(page) {
        if (page == SettingsPage.NOTIFICATIONS) {
            notificationsEnabled = notificationsAllowed(context)
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (page == SettingsPage.NOTIFICATIONS) {
            notificationsEnabled = notificationsAllowed(context)
        }
    }

    LaunchedEffect(page, aboutReload, connection.baseUrl) {
        if (page == SettingsPage.VOICE || page == SettingsPage.ABOUT) {
            aboutLoading = about == null
            aboutError = null
            try {
                about = CompanionApi(connection).about()
            } catch (_: Exception) {
                aboutError = "Couldn't load server info."
            } finally {
                aboutLoading = false
            }
        }
    }

    val title = when (page) {
        SettingsPage.HOME -> tr("Settings")
        SettingsPage.CONNECTION -> tr("Connection")
        SettingsPage.PREFERENCES -> tr("Preferences")
        SettingsPage.NOTIFICATIONS -> tr("Notifications")
        SettingsPage.MODELS -> tr("Models & engines")
        SettingsPage.TEAMS -> tr("Teams")
        SettingsPage.KNOWLEDGE -> tr("Knowledge")
        SettingsPage.VOICE -> tr("Voice & microphone")
        SettingsPage.USAGE -> tr("Usage & limits")
        SettingsPage.UPDATES -> tr("Updates")
        SettingsPage.ABOUT -> tr("About KodBot")
    }
    val subtitle = when (page) {
        SettingsPage.HOME -> "KodBot $appVersion · Android"
        SettingsPage.CONNECTION -> tr("Computer address and paired phone")
        SettingsPage.PREFERENCES -> tr("Language, theme and display")
        SettingsPage.NOTIFICATIONS -> tr("Approvals, questions and schedules")
        SettingsPage.MODELS -> tr("Auto, economy mode and per-bot models")
        SettingsPage.TEAMS -> tr("Membership and leadership")
        SettingsPage.KNOWLEDGE -> tr("Global and team books")
        SettingsPage.VOICE -> tr("Dictation, voice notes and speech")
        SettingsPage.USAGE -> tr("This month, today and caps")
        SettingsPage.UPDATES -> tr("KodBot app version and updates")
        SettingsPage.ABOUT -> tr("Version, host and speech info")
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp).padding(top = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (page != SettingsPage.HOME) {
                    IconButton(onClick = {
                        page = SettingsPage.HOME
                        query = ""
                    }) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = tr("Back"),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else if (showBack) {
                    TextButton(onClick = onBack) { Text(tr("‹ Back")) }
                }
                Column(modifier = Modifier.weight(1f).padding(start = if (page == SettingsPage.HOME) 6.dp else 2.dp)) {
                    Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (error != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = kbErrorSurface(),
                    border = BorderStroke(1.dp, kbErrorAccent().copy(alpha = 0.3f)),
                ) {
                    Text(
                        tr(error),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        color = kbErrorOnSurface(),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            if (message != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = kbSuccessSurface(),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                ) {
                    Text(
                        tr(message),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        color = kbSuccessOnSurface(),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            when (page) {
                SettingsPage.HOME -> SettingsHome(
                    connection = connection,
                    chats = chats,
                    bots = bots,
                    engines = engines,
                    teamGroups = teamGroups,
                    language = language,
                    theme = theme,
                    notificationsEnabled = notificationsEnabled,
                    query = query,
                    onQueryChange = { query = it },
                    appVersion = appVersion,
                    updateAvailable = updateState.info != null,
                    onOpenPage = { target ->
                        query = ""
                        page = target
                    },
                    onDisconnect = onDisconnect,
                )

                SettingsPage.CONNECTION -> ConnectionSettingsPage(
                    connection = connection,
                    engines = engines,
                    address = address,
                    onAddressChange = { address = it },
                    busy = busy,
                    onTestServer = { onTestServer(address) },
                    onSaveServerAddress = { onSaveServerAddress(address) },
                    onDisconnect = onDisconnect,
                )

                SettingsPage.PREFERENCES -> PreferencesSettingsPage(
                    language = language,
                    theme = theme,
                    developerMode = developerMode,
                    desktopMode = desktopMode,
                    showHiddenBots = showHiddenBots,
                    showGroups = showGroups,
                    busy = busy,
                    onLanguageChange = onLanguageChange,
                    onThemeChange = onThemeChange,
                    onDeveloperModeChange = onDeveloperModeChange,
                    onDesktopModeChange = onDesktopModeChange,
                    onShowHiddenBots = onShowHiddenBots,
                    onShowGroups = onShowGroups,
                )

                SettingsPage.NOTIFICATIONS -> NotificationsSettingsPage(
                    enabled = notificationsEnabled,
                    onOpenSystemSettings = { openNotificationSettings(context) },
                )

                SettingsPage.MODELS -> ModelsSettingsPage(
                    bots = bots,
                    engines = engines,
                    busy = busy,
                    onRefreshEngines = onRefreshEngines,
                    onChooseModel = { modelBotKey = it.key },
                    onOpenPool = { poolBotKey = it.key },
                    onSetAutoModel = onSetAutoModel,
                    onSetEconomyModel = onSetEconomyModel,
                )

                SettingsPage.TEAMS -> TeamsSettingsPage(
                    bots = bots,
                    teamGroups = teamGroups,
                    busy = busy,
                    onManageBot = { teamBotKey = it.key },
                )

                SettingsPage.KNOWLEDGE -> KnowledgeSettingsPage(
                    busy = busy,
                    teamCount = teamGroups.size,
                    onEdit = { knowledgeOpen = true },
                )

                SettingsPage.VOICE -> VoiceSettingsPage(
                    about = about,
                    loading = aboutLoading && about == null,
                    error = aboutError,
                    onRetry = { aboutReload += 1 },
                    onRefresh = { aboutReload += 1 },
                )

                SettingsPage.USAGE -> UsageSettingsPage(
                    connection = connection,
                    bots = bots,
                )

                SettingsPage.UPDATES -> UpdatesSettingsPage(
                    updateState = updateState,
                    appVersion = appVersion,
                    busy = busy,
                    onCheckForUpdates = onCheckForUpdates,
                    onInstallUpdate = onInstallUpdate,
                    onDownloadApk = onDownloadApk,
                )

                SettingsPage.ABOUT -> AboutSettingsPage(
                    connection = connection,
                    appVersion = appVersion,
                    about = about,
                    loading = aboutLoading && about == null,
                    error = aboutError,
                    onRetry = { aboutReload += 1 },
                )
            }
        }
    }

    if (knowledgeOpen) {
        KnowledgeDialog(connection = connection, onClose = { knowledgeOpen = false })
    }

    val selectedModelBot = modelBot
    if (selectedModelBot != null) {
        ModelChoiceDialog(
            bot = selectedModelBot,
            engines = engines,
            onDismiss = { modelBotKey = null },
            onSelect = { engine, model ->
                onSelectModel(selectedModelBot, engine, model)
                modelBotKey = null
            },
        )
    }

    val selectedTeamBot = teamBot
    if (selectedTeamBot != null) {
        BotTeamDialog(
            bot = selectedTeamBot,
            bots = bots,
            busy = busy,
            onDismiss = { teamBotKey = null },
            onCreate = { name ->
                onCreateTeam(selectedTeamBot, name)
                teamBotKey = null
            },
            onJoin = { teamId ->
                onJoinTeam(selectedTeamBot, teamId)
                teamBotKey = null
            },
            onLeave = { teamId ->
                onLeaveTeam(selectedTeamBot, teamId)
                teamBotKey = null
            },
            onTransfer = { teamId, leaderId ->
                onTransferTeam(teamId, leaderId)
                teamBotKey = null
            },
        )
    }

    val selectedPoolBot = poolBot
    if (selectedPoolBot != null) {
        AutoModelPoolDialog(
            bot = selectedPoolBot,
            engines = engines,
            onDismiss = { poolBotKey = null },
            onSave = { autoModel, pool ->
                onSetAutoModel(selectedPoolBot, autoModel, pool)
                poolBotKey = null
            },
        )
    }
}

private fun notificationsAllowed(context: Context): Boolean {
    val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
    return manager?.areNotificationsEnabled() == true
}

private fun openNotificationSettings(context: Context) {
    val intents = listOf(
        Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(AndroidSettings.EXTRA_APP_PACKAGE, context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        },
        Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        },
    )
    for (intent in intents) {
        if (runCatching { context.startActivity(intent) }.isSuccess) return
    }
}

@Composable
private fun SettingsHome(
    connection: CompanionConnection,
    chats: List<ConversationRecord>,
    bots: List<ConversationRecord>,
    engines: List<EngineRecord>,
    teamGroups: List<TeamSummary>,
    language: AppLanguage,
    theme: AppTheme,
    notificationsEnabled: Boolean,
    query: String,
    onQueryChange: (String) -> Unit,
    appVersion: String,
    updateAvailable: Boolean,
    onOpenPage: (SettingsPage) -> Unit,
    onDisconnect: () -> Unit,
) {
    val mint = MaterialTheme.colorScheme.primary
    val blue = MaterialTheme.colorScheme.tertiary
    val amber = kbWarningAccent()
    val neutral = MaterialTheme.colorScheme.onSurfaceVariant
    val red = MaterialTheme.colorScheme.error
    Column(modifier = Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 2.dp),
            placeholder = { Text(tr("Search settings…")) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
            trailingIcon = if (query.isNotEmpty()) {
                {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(Icons.Filled.Close, contentDescription = tr("Clear search"), modifier = Modifier.size(18.dp))
                    }
                }
            } else null,
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
        )
        if (query.isNotBlank()) {
            val results = remember(query, language) { searchSettings(query, language) }
            if (results.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(28.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Surface(modifier = Modifier.size(52.dp), shape = RoundedCornerShape(17.dp), color = mint.copy(alpha = 0.12f)) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Icon(Icons.Filled.Search, contentDescription = null, tint = mint)
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(tr("Nothing matches “{query}”").replace("{query}", query.trim()), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        tr("Try a setting, engine, theme, team or usage."),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    items(results, key = { it.id }) { entry ->
                        SettingsGroup {
                            SettingsRow(
                                icon = settingsPageIcon(entry.page),
                                tint = mint,
                                title = tr(entry.titleKey),
                                subtitle = tr(entry.sectionKey) + " · " + tr(entry.subtitleKey),
                                onClick = { onOpenPage(entry.page) },
                                divider = false,
                            )
                        }
                    }
                    item(key = "search-bottom") { Spacer(Modifier.height(20.dp)) }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                item(key = "connection-header") {
                    ConnectionHeaderCard(connection, engines) { onOpenPage(SettingsPage.CONNECTION) }
                }
                item(key = "section-basics") { SettingsSectionLabel("Basics") }
                item(key = "group-basics") {
                    SettingsGroup {
                        SettingsRow(
                            icon = Icons.Filled.Edit,
                            tint = blue,
                            title = tr("Language"),
                            subtitle = tr("Interface language"),
                            value = if (language == AppLanguage.BG) "Български" else "English",
                            onClick = { onOpenPage(SettingsPage.PREFERENCES) },
                        )
                        SettingsRow(
                            icon = Icons.Filled.Star,
                            tint = amber,
                            title = tr("Theme"),
                            subtitle = tr("Dark, light, or system"),
                            value = tr(theme.label),
                            onClick = { onOpenPage(SettingsPage.PREFERENCES) },
                        )
                        SettingsRow(
                            icon = Icons.Filled.Notifications,
                            tint = blue,
                            title = tr("Notifications"),
                            subtitle = tr("Approvals, questions and schedules"),
                            value = if (notificationsEnabled) tr("On") else tr("Off"),
                            onClick = { onOpenPage(SettingsPage.NOTIFICATIONS) },
                            divider = false,
                        )
                    }
                }
                item(key = "section-work") { SettingsSectionLabel("Work") }
                item(key = "group-work") {
                    SettingsGroup {
                        SettingsRow(
                            icon = Icons.Filled.Build,
                            tint = mint,
                            title = tr("Models & engines"),
                            subtitle = tr("${engines.count { it.ready }} of ${engines.size} engines ready"),
                            onClick = { onOpenPage(SettingsPage.MODELS) },
                        )
                        SettingsRow(
                            icon = Icons.Filled.Person,
                            tint = blue,
                            title = tr("Teams"),
                            subtitle = tr("Membership and leadership"),
                            value = teamGroups.size.takeIf { it > 0 }?.toString(),
                            onClick = { onOpenPage(SettingsPage.TEAMS) },
                        )
                        SettingsRow(
                            icon = Icons.Filled.List,
                            tint = amber,
                            title = tr("Knowledge"),
                            subtitle = tr("Global and team books"),
                            onClick = { onOpenPage(SettingsPage.KNOWLEDGE) },
                        )
                        SettingsRow(
                            icon = Icons.Filled.Call,
                            tint = blue,
                            title = tr("Voice & microphone"),
                            subtitle = tr("Dictation, voice notes and speech"),
                            onClick = { onOpenPage(SettingsPage.VOICE) },
                            divider = false,
                        )
                    }
                }
                item(key = "section-usage") { SettingsSectionLabel("Usage") }
                item(key = "group-usage") {
                    SettingsGroup {
                        SettingsRow(
                            icon = Icons.Filled.Info,
                            tint = mint,
                            title = tr("Usage & limits"),
                            subtitle = tr("This month, today and caps"),
                            onClick = { onOpenPage(SettingsPage.USAGE) },
                            divider = false,
                        )
                    }
                }
                item(key = "section-app") { SettingsSectionLabel("App") }
                item(key = "group-app") {
                    SettingsGroup {
                        SettingsRow(
                            icon = Icons.Filled.Refresh,
                            tint = blue,
                            title = tr("Updates"),
                            subtitle = tr("KodBot app version and updates"),
                            value = if (updateAvailable) tr("Available") else appVersion,
                            onClick = { onOpenPage(SettingsPage.UPDATES) },
                        )
                        SettingsRow(
                            icon = Icons.Filled.Info,
                            tint = neutral,
                            title = tr("About KodBot"),
                            subtitle = tr("Version, host and speech info"),
                            value = appVersion,
                            onClick = { onOpenPage(SettingsPage.ABOUT) },
                        )
                        SettingsRow(
                            icon = Icons.AutoMirrored.Filled.ExitToApp,
                            tint = red,
                            title = tr("Disconnect this phone"),
                            subtitle = tr("Remove the saved credential from this phone"),
                            destructive = true,
                            onClick = onDisconnect,
                            divider = false,
                        )
                    }
                }
            }
        }
    }
}

private fun settingsPageIcon(page: SettingsPage): ImageVector = when (page) {
    SettingsPage.CONNECTION -> Icons.Filled.Settings
    SettingsPage.PREFERENCES -> Icons.Filled.Star
    SettingsPage.NOTIFICATIONS -> Icons.Filled.Notifications
    SettingsPage.MODELS -> Icons.Filled.Build
    SettingsPage.TEAMS -> Icons.Filled.Person
    SettingsPage.KNOWLEDGE -> Icons.Filled.List
    SettingsPage.VOICE -> Icons.Filled.Call
    SettingsPage.USAGE -> Icons.Filled.Info
    SettingsPage.UPDATES -> Icons.Filled.Refresh
    SettingsPage.ABOUT -> Icons.Filled.Info
    SettingsPage.HOME -> Icons.Filled.Settings
}

@Composable
private fun ConnectionHeaderCard(
    connection: CompanionConnection,
    engines: List<EngineRecord>,
    onClick: () -> Unit,
) {
    val ready = engines.count { it.ready }
    Surface(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 4.dp).clip(RoundedCornerShape(18.dp)).clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                modifier = Modifier.size(38.dp),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
            ) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Settings, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(19.dp))
                }
            }
            Column(modifier = Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text(
                    tr("Connected to ${connection.serverName}"),
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    modifier = Modifier.padding(top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
                    Spacer(Modifier.width(5.dp))
                    Text(
                        tr("Active connection") + " · " + tr("${ready} of ${engines.size} engines ready"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Icon(
                Icons.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun SettingsSectionLabel(title: String) {
    Text(
        tr(title).uppercase(),
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.9.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
        modifier = Modifier.padding(start = 4.dp, top = 10.dp, bottom = 3.dp),
    )
}

@Composable
private fun SettingsGroup(content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) { content() }
    }
}

@Composable
private fun SettingsRow(
    icon: ImageVector,
    tint: Color,
    title: String,
    subtitle: String? = null,
    value: String? = null,
    destructive: Boolean = false,
    divider: Boolean = true,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                modifier = Modifier.size(34.dp),
                shape = RoundedCornerShape(11.dp),
                color = tint.copy(alpha = 0.14f),
            ) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(17.dp))
                }
            }
            Column(modifier = Modifier.weight(1f).padding(start = 10.dp)) {
                Text(
                    title,
                    fontWeight = FontWeight.Medium,
                    fontSize = 14.sp,
                    color = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle != null) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (!value.isNullOrBlank()) {
                Text(
                    value,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier.padding(start = 6.dp),
                )
            }
            Icon(
                Icons.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.size(16.dp),
            )
        }
        if (divider) {
            HorizontalDivider(
                modifier = Modifier.padding(start = 56.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
            )
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    description: String? = null,
    content: @Composable () -> Unit = {},
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                if (!description.isNullOrBlank()) {
                    Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            content()
        }
    }
}

@Composable
private fun SettingsInfoRow(label: String, value: String, valueColor: Color = MaterialTheme.colorScheme.onSurface) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.Top) {
        Text(tr(label), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = valueColor,
            modifier = Modifier.weight(1.3f),
            textAlign = androidx.compose.ui.text.style.TextAlign.End,
        )
    }
}

@Composable
private fun SettingsErrorCard(message: String, onRetry: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = kbErrorSurface(),
        border = BorderStroke(1.dp, kbErrorAccent().copy(alpha = 0.3f)),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(tr(message), color = kbErrorOnSurface(), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            TextButton(onClick = onRetry) { Text(tr("Try again")) }
        }
    }
}

@Composable
private fun ChoiceButtons(
    options: List<Pair<String, Boolean>>,
    enabled: Boolean,
    onSelect: (Int) -> Unit,
) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEachIndexed { index, (label, selected) ->
            if (selected) {
                Button(
                    onClick = { onSelect(index) },
                    enabled = enabled,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 9.dp),
                ) {
                    Text(label, maxLines = 1, fontSize = 13.sp, overflow = TextOverflow.Ellipsis)
                }
            } else {
                OutlinedButton(
                    onClick = { onSelect(index) },
                    enabled = enabled,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 9.dp),
                ) {
                    Text(label, maxLines = 1, fontSize = 13.sp, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun ConnectionSettingsPage(
    connection: CompanionConnection,
    engines: List<EngineRecord>,
    address: String,
    onAddressChange: (String) -> Unit,
    busy: Boolean,
    onTestServer: () -> Unit,
    onSaveServerAddress: () -> Unit,
    onDisconnect: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SettingsSectionCard(
            title = tr("Computer"),
            description = tr("Computer: ${connection.serverName}"),
        ) {
            OutlinedTextField(
                value = address,
                onValueChange = onAddressChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(tr("Server address")) },
                placeholder = { Text(tr("host-or-ip:8810")) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onTestServer,
                    enabled = !busy && address.isNotBlank(),
                    modifier = Modifier.weight(1f),
                ) { Text(tr("Test server")) }
                Button(
                    onClick = onSaveServerAddress,
                    enabled = !busy && address.isNotBlank(),
                    modifier = Modifier.weight(1f),
                ) {
                    if (busy) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    else Text(tr("Save address"))
                }
            }
            Text(
                tr("Use the LAN address on trusted Wi-Fi or a Tailscale name when away. Saving changes this phone only; it doesn't expose new ports on the computer."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        SettingsSectionCard(title = tr("Connection details")) {
            SettingsInfoRow("Server", connection.serverName)
            SettingsInfoRow("Address", connection.baseUrl)
            SettingsInfoRow(
                "Engines",
                tr("${engines.count { it.ready }} of ${engines.size} engines ready"),
            )
            SettingsInfoRow(
                "Connection type",
                if (connection.kind == "session") tr("Hosted account") else tr("Local Companion"),
            )
        }

        SettingsSectionCard(
            title = tr("This phone"),
            description = tr("Unpairing removes the saved credential from this phone. You can pair again with a QR code or six-digit code."),
        ) {
            OutlinedButton(
                onClick = onDisconnect,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) {
                Text(tr("Disconnect this phone"))
            }
            Text(
                tr("This removes the saved credential from this phone. If the phone is lost, also revoke it in KodBot → Settings → Companion."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PreferencesSettingsPage(
    language: AppLanguage,
    theme: AppTheme,
    developerMode: Boolean,
    desktopMode: Boolean,
    showHiddenBots: Boolean,
    showGroups: Boolean,
    busy: Boolean,
    onLanguageChange: (AppLanguage) -> Unit,
    onThemeChange: (AppTheme) -> Unit,
    onDeveloperModeChange: (Boolean) -> Unit,
    onDesktopModeChange: (Boolean) -> Unit,
    onShowHiddenBots: (Boolean) -> Unit,
    onShowGroups: (Boolean) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SettingsSectionCard(
            title = tr("Language"),
            description = tr("Choose the language for the app. Changes apply immediately."),
        ) {
            ChoiceButtons(
                options = listOf(
                    "English" to (language == AppLanguage.EN),
                    "Български" to (language == AppLanguage.BG),
                ),
                enabled = !busy,
                onSelect = { index -> onLanguageChange(if (index == 0) AppLanguage.EN else AppLanguage.BG) },
            )
        }

        SettingsSectionCard(
            title = tr("Theme"),
            description = tr("Dark, light, or system"),
        ) {
            ChoiceButtons(
                options = AppTheme.entries.map { tr(it.label) to (theme == it) },
                enabled = true,
                onSelect = { index -> onThemeChange(AppTheme.entries[index]) },
            )
        }

        SettingsSectionCard(title = tr("Interface")) {
            SettingSwitch(
                title = "Developer mode",
                subtitle = "Show token usage, thinking, and raw tool commands in chat.",
                checked = developerMode,
                onCheckedChange = onDeveloperModeChange,
            )
        }

        SettingsSectionCard(title = tr("Display")) {
            SettingSwitch(
                title = "Desktop mode (web view)",
                subtitle = "Use the full web interface while native notifications keep running. System back returns to the native app.",
                checked = desktopMode,
                onCheckedChange = onDesktopModeChange,
            )
        }

        SettingsSectionCard(title = tr("What to show")) {
            SettingSwitch(
                title = "Show hidden bots",
                subtitle = "Include bots hidden on the desktop.",
                checked = showHiddenBots,
                onCheckedChange = onShowHiddenBots,
            )
            SettingSwitch(
                title = "Show group chats",
                subtitle = "Include rooms and group conversations in the chat list.",
                checked = showGroups,
                onCheckedChange = onShowGroups,
            )
        }
    }
}

@Composable
private fun NotificationsSettingsPage(
    enabled: Boolean,
    onOpenSystemSettings: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SettingsSectionCard(
            title = if (enabled) tr("Notifications are on") else tr("Notifications are off"),
            description = tr("KodBot notifies you about approvals, questions, scheduled runs and finished work."),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error),
                )
                Spacer(Modifier.width(7.dp))
                Text(
                    if (enabled) tr("Allowed on this phone") else tr("Blocked on this phone"),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                )
            }
            Button(onClick = onOpenSystemSettings, modifier = Modifier.fillMaxWidth()) {
                Text(tr("Open notification settings"))
            }
            Text(
                tr("If notifications are blocked, allow them for KodBot in Android settings."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        SettingsSectionCard(title = tr("What sends a notification")) {
            Text(tr("Approvals and questions that need you"), style = MaterialTheme.typography.bodyMedium)
            Text(tr("Scheduled runs that finish or fail"), style = MaterialTheme.typography.bodyMedium)
            Text(tr("Messages and reports from bots"), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun ModelsSettingsPage(
    bots: List<ConversationRecord>,
    engines: List<EngineRecord>,
    busy: Boolean,
    onRefreshEngines: () -> Unit,
    onChooseModel: (ConversationRecord) -> Unit,
    onOpenPool: (ConversationRecord) -> Unit,
    onSetAutoModel: (ConversationRecord, Boolean, List<ModelSelectionRecord>) -> Unit,
    onSetEconomyModel: (ConversationRecord, Boolean) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(tr("Engines"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    tr("${engines.count { it.ready }} of ${engines.size} engines ready"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = onRefreshEngines, enabled = !busy) {
                if (busy) CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                else Text(tr("Refresh"))
            }
        }
        Text(
            tr("API keys and engine sign-in stay on the Linux computer."),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (engines.isEmpty()) {
            SettingsSectionCard(title = tr("Engines")) {
                Text(
                    tr("No ready model catalog is available. Check the server connection or sign in to an engine on the computer."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            SettingsGroup {
                engines.forEachIndexed { index, engine ->
                    val ready = engine.ready
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            modifier = Modifier.size(34.dp),
                            shape = RoundedCornerShape(11.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = if (ready) 0.14f else 0.06f),
                        ) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Filled.Build,
                                    contentDescription = null,
                                    tint = if (ready) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(17.dp),
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f).padding(start = 10.dp)) {
                            Text(engineLabel(engine), fontWeight = FontWeight.Medium, fontSize = 14.sp)
                            Text(
                                if (ready) tr("Ready") + " · " + tr("${engine.models.size} models")
                                else engine.reason ?: tr("Not available"),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            if (ready) tr("Ready") else tr("Offline"),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (ready) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        )
                    }
                    if (index < engines.lastIndex) {
                        HorizontalDivider(
                            modifier = Modifier.padding(start = 56.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                        )
                    }
                }
            }
        }

        Text(
            tr("Choose a model for a bot. Auto routing uses only the models in its pool; an empty pool stays on the current engine. API keys and engine sign-in stay on the Linux computer."),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (bots.isEmpty()) {
            Text(tr("No bots available."), color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            bots.forEach { bot ->
                val selection = bot.modelSelection
                val engine = engines.firstOrNull { it.instanceId == selection?.instanceId }
                val selectedModel = engine?.models?.firstOrNull { it.id == selection?.model }?.label
                    ?: selection?.model.orEmpty()
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            BotAvatar(color = bot.color, name = bot.name, size = 30.dp, role = bot.role, shape = bot.mascotShape)
                            Column(modifier = Modifier.weight(1f).padding(start = 10.dp)) {
                                Text(bot.name, fontWeight = FontWeight.Medium)
                                Text(
                                    if (selection == null) tr("No model selected")
                                    else "${engine?.let(::engineLabel) ?: selection.instanceId} · $selectedModel",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            TextButton(
                                onClick = { onChooseModel(bot) },
                                enabled = !busy && engines.any { it.ready && it.models.isNotEmpty() },
                            ) { Text(tr("Choose")) }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(start = 40.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(tr("Auto"), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                                Text(
                                    when {
                                        !bot.autoModel -> tr("Off")
                                        bot.autoModelPool.isEmpty() -> tr("On · current engine only")
                                        else -> tr("On · ${bot.autoModelPool.size} models")
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = bot.autoModel,
                                onCheckedChange = { onSetAutoModel(bot, it, bot.autoModelPool) },
                                enabled = !busy,
                            )
                            TextButton(onClick = { onOpenPool(bot) }, enabled = !busy) { Text(tr("Pool")) }
                        }
                        if (bot.autoModel) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(start = 40.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(tr("Economy"), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                                    Text(
                                        tr("Short questions use a faster or free model. Code and the screen stay on a strong one."),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Switch(
                                    checked = bot.economyModel,
                                    onCheckedChange = { onSetEconomyModel(bot, it) },
                                    enabled = !busy,
                                )
                            }
                        }
                    }
                }
            }
        }
        if (engines.any { !it.ready }) {
            Text(
                tr("Some engines need setup on the computer before they can be selected."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun TeamsSettingsPage(
    bots: List<ConversationRecord>,
    teamGroups: List<TeamSummary>,
    busy: Boolean,
    onManageBot: (ConversationRecord) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SettingsSectionCard(
            title = tr("Teams"),
            description = tr("${teamGroups.size} teams · ${bots.count { it.teamId != null }} of ${bots.size} bots grouped"),
        ) {
            Text(
                tr("A bot belongs to one team. Only an ungrouped bot can create a team; the creator leads it, and the leader must hand over leadership before leaving."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (bots.isEmpty()) {
            Text(tr("No bots available."), color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            SettingsGroup {
                bots.forEachIndexed { index, bot ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BotAvatar(color = bot.color, name = bot.name, size = 30.dp, role = bot.role, shape = bot.mascotShape)
                        Column(modifier = Modifier.weight(1f).padding(start = 10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(bot.name, fontWeight = FontWeight.Medium)
                                if (bot.teamIsLeader) {
                                    Text(
                                        tr("  leader"),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                            Text(
                                bot.teamName ?: tr("Not in a team"),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        TextButton(
                            onClick = { onManageBot(bot) },
                            enabled = !busy,
                        ) { Text(tr(if (bot.teamId == null) "Join" else "Manage")) }
                    }
                    if (index < bots.lastIndex) {
                        HorizontalDivider(
                            modifier = Modifier.padding(start = 56.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun KnowledgeSettingsPage(
    busy: Boolean,
    teamCount: Int,
    onEdit: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SettingsSectionCard(
            title = tr("Shared knowledge"),
            description = tr("Who you are, the mission, projects, skills, and team notes every bot can use."),
        ) {
            Text(
                tr("Global is visible to every bot. Keep client-sensitive material in a team book or a topic."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                tr("$teamCount team books"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = onEdit, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text(tr("Edit knowledge"))
            }
        }
    }
}

@Composable
private fun VoiceSettingsPage(
    about: AboutRecord?,
    loading: Boolean,
    error: String?,
    onRetry: () -> Unit,
    onRefresh: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (loading) {
            Box(modifier = Modifier.fillMaxWidth().padding(vertical = 30.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }
        }
        if (error != null) SettingsErrorCard(message = error, onRetry = onRetry)
        about?.let { info ->
            val speech = info.speech
            SettingsSectionCard(
                title = tr("Speech on the computer"),
                description = tr("Dictation and voice notes use the computer's speech setup."),
            ) {
                SettingsInfoRow(
                    "Speech to text",
                    speech.stt.ifBlank { tr("Default") } + " · " + if (speech.sttInstalled) tr("Installed") else tr("Not installed"),
                    valueColor = if (speech.sttInstalled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                )
                SettingsInfoRow(
                    "Text to speech",
                    speech.tts.ifBlank { tr("Default") } + " · " + if (speech.ttsReady) tr("Ready") else tr("Not configured"),
                    valueColor = if (speech.ttsReady) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                )
                if (speech.voice.isNotBlank()) SettingsInfoRow("Voice", speech.voice)
                SettingsInfoRow("Language", speech.language)
                TextButton(onClick = onRefresh) { Text(tr("Refresh")) }
            }
            SettingsSectionCard(
                title = tr("On this phone"),
                description = tr("Hold the mic for dictation or record a voice note. Configure speech on the computer; this phone only records and plays audio."),
            ) {}
        }
    }
}

@Composable
private fun UsageSettingsPage(
    connection: CompanionConnection,
    bots: List<ConversationRecord>,
) {
    var selectedBotId by rememberSaveable { mutableStateOf<String?>(null) }
    var usage by remember { mutableStateOf<UsageCapsRecord?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableStateOf(0) }

    LaunchedEffect(connection.baseUrl, selectedBotId, reloadKey) {
        loading = true
        error = null
        usage = null
        try {
            usage = CompanionApi(connection).usageCaps(selectedBotId)
        } catch (_: Exception) {
            error = "Couldn't load usage."
        } finally {
            loading = false
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            MobileFilterChip(
                label = "All bots",
                selected = selectedBotId == null,
                onClick = { selectedBotId = null },
            )
            bots.forEach { bot ->
                MobileFilterChip(
                    label = bot.name,
                    selected = selectedBotId == bot.id,
                    onClick = { selectedBotId = bot.id },
                )
            }
        }
        if (error != null) SettingsErrorCard(message = error!!, onRetry = { reloadKey += 1 })
        if (loading && usage == null) {
            Box(modifier = Modifier.fillMaxWidth().padding(vertical = 30.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }
        }
        usage?.let { data ->
            val selectedBot = bots.firstOrNull { it.id == selectedBotId }
            UsageWindowCard(
                title = tr("This month"),
                subtitle = tr("All bots and rooms"),
                window = data.appMonth,
                tokenCap = data.appCaps.monthlyTokenCap,
                costCap = data.appCaps.monthlyCostCapUsd,
                tokenCapLabel = tr("Monthly token cap"),
                costCapLabel = tr("Monthly cost cap"),
            )
            if (selectedBot != null && data.botToday != null && data.botCaps != null) {
                UsageWindowCard(
                    title = selectedBot.name,
                    subtitle = tr("Today for this bot"),
                    window = data.botToday,
                    tokenCap = data.botCaps.dailyTokenCap,
                    costCap = data.botCaps.dailyCostCapUsd,
                    tokenCapLabel = tr("Daily token cap"),
                    costCapLabel = tr("Daily cost cap"),
                )
            } else if (selectedBot == null && bots.isNotEmpty()) {
                Text(
                    tr("Select a bot to see its daily usage and caps."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                tr("Caps are optional and read-only on the phone. The running turn always finishes; the next one is refused. Edit caps on the computer."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (loading) {
                LinearProgressDots()
            }
        }
    }
}

@Composable
private fun LinearProgressDots() {
    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun UsageWindowCard(
    title: String,
    subtitle: String,
    window: UsageWindowRecord,
    tokenCap: Long,
    costCap: Double,
    tokenCapLabel: String,
    costCapLabel: String,
) {
    SettingsSectionCard(title = title, description = subtitle) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            UsageStat(tr("Tokens"), formatTokenCount(window.tokens), Modifier.weight(1f))
            UsageStat(tr("Cost"), formatUsd(window.costUsd), Modifier.weight(1f))
            UsageStat(tr("Turns"), window.turns.toString(), Modifier.weight(1f))
        }
        CapProgressRow(
            label = tokenCapLabel,
            usedText = formatTokenCount(window.tokens),
            capText = if (tokenCap > 0L) formatTokenCount(tokenCap) else null,
            fraction = capFraction(window.tokens, tokenCap),
        )
        CapProgressRow(
            label = costCapLabel,
            usedText = formatUsd(window.costUsd),
            capText = if (costCap > 0.0) formatUsd(costCap) else null,
            fraction = capFraction(window.costUsd, costCap),
        )
    }
}

@Composable
private fun UsageStat(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(13.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)),
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(value, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface, lineHeight = 18.sp)
            Text(
                label,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@Composable
private fun CapProgressRow(
    label: String,
    usedText: String,
    capText: String?,
    fraction: Float?,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(top = 2.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Text(
                if (capText == null) tr("No cap set") else "$usedText / $capText",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (fraction != null) {
            val tone = if (fraction >= 0.9f) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
            Box(
                modifier = Modifier
                    .padding(top = 5.dp)
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(50))
                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction.coerceIn(0f, 1f))
                        .height(6.dp)
                        .clip(RoundedCornerShape(50))
                        .background(tone),
                )
            }
        }
    }
}

@Composable
private fun UpdatesSettingsPage(
    updateState: UpdateUiState,
    appVersion: String,
    busy: Boolean,
    onCheckForUpdates: () -> Unit,
    onInstallUpdate: () -> Unit,
    onDownloadApk: () -> Unit,
) {
    val update = updateState.info
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SettingsSectionCard(
            title = tr("App updates"),
            description = tr("Installed version $appVersion."),
        ) {
            val status = when {
                updateState.checking -> "Checking for updates…"
                updateState.downloading -> "Downloading KodBot ${update?.versionName.orEmpty()}…"
                update != null -> "KodBot ${update.versionName} is available."
                updateState.message != null -> updateState.message.orEmpty()
                else -> "Installed version $appVersion."
            }
            Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            update?.notes?.takeIf(String::isNotBlank)?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            updateState.error?.let {
                Text(tr(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            Button(
                onClick = if (update != null) onInstallUpdate else onCheckForUpdates,
                enabled = !updateState.checking && !updateState.downloading && !busy,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (updateState.checking || updateState.downloading) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Text(tr(if (update != null) "Download and install" else "Check for updates"))
                }
            }
            TextButton(
                onClick = onDownloadApk,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(tr("Download APK directly")) }
            Text(
                tr("Use this if Check for updates can't reach the update server."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun AboutSettingsPage(
    connection: CompanionConnection,
    appVersion: String,
    about: AboutRecord?,
    loading: Boolean,
    error: String?,
    onRetry: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (loading) {
            Box(modifier = Modifier.fillMaxWidth().padding(vertical = 30.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }
        }
        if (error != null) SettingsErrorCard(message = error, onRetry = onRetry)
        about?.let { info ->
            SettingsSectionCard(title = tr("Server"), description = "KodBot ${info.version}") {
                SettingsInfoRow("App", info.app)
                SettingsInfoRow("Version", info.version)
                SettingsInfoRow("Node", info.node.ifBlank { "—" })
                SettingsInfoRow(
                    "Platform",
                    listOf(info.platform, info.arch).filter(String::isNotBlank).joinToString(" ").ifBlank { "—" },
                )
                TextButton(onClick = onRetry) { Text(tr("Refresh")) }
            }
        }
        SettingsSectionCard(title = tr("This phone")) {
            SettingsInfoRow("App", "KodBot $appVersion · Android")
            SettingsInfoRow("Connected to", connection.serverName)
            SettingsInfoRow("Address", connection.baseUrl)
            SettingsInfoRow(
                "Connection type",
                if (connection.kind == "session") tr("Hosted account") else tr("Local Companion"),
            )
        }
        Text(
            tr("API keys, engine sign-in and host settings stay on the computer."),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private data class TeamSummary(
    val id: String,
    val name: String,
    val members: List<ConversationRecord>,
) {
    val leader: ConversationRecord? get() = members.firstOrNull { it.teamIsLeader }
}

@Composable
private fun SettingSwitch(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(tr(title), fontWeight = FontWeight.Medium)
            Text(tr(subtitle), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun ModelChoiceDialog(
    bot: ConversationRecord,
    engines: List<EngineRecord>,
    onDismiss: () -> Unit,
    onSelect: (EngineRecord, ModelOptionRecord) -> Unit,
) {
    var query by rememberSaveable(bot.key) { mutableStateOf("") }
    val needle = query.trim().lowercase()
    val ready = engines
        .filter { it.ready && it.models.isNotEmpty() }
        .map { engine ->
            engine to engine.models.filter { model ->
                needle.isEmpty() ||
                    "${model.label} ${model.id} ${model.group.orEmpty()} ${engineLabel(engine)}".lowercase().contains(needle)
            }
        }
        .filter { (_, models) -> models.isNotEmpty() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Choose a model for ${bot.name}")) },
        text = {
            if (ready.isEmpty()) {
                Text(tr("No ready model catalog is available. Check the server connection or sign in to an engine on the computer."))
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(tr("Search models")) },
                        singleLine = true,
                    )
                    LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp)) {
                        for ((engine, filtered) in ready) {
                            item(key = "engine:${engine.instanceId}") {
                                Text(
                                    engineLabel(engine),
                                    modifier = Modifier.padding(top = 10.dp, bottom = 2.dp),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            for ((group, models) in filtered.groupBy { it.group.orEmpty() }) {
                                if (group.isNotBlank()) {
                                    item(key = "group:${engine.instanceId}:$group") {
                                        Text(tr("$group · ${models.size}"),
                                            modifier = Modifier.padding(top = 4.dp, bottom = 1.dp, start = 4.dp),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                items(models, key = { "${engine.instanceId}:${it.id}" }) { model ->
                                    val selection = bot.modelSelection
                                    val selected = selection != null &&
                                        selection.instanceId == engine.instanceId &&
                                        selection.model == model.id
                                    TextButton(
                                        onClick = { onSelect(engine, model) },
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    model.label,
                                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                                )
                                                if (model.group != null || model.free || model.custom) {
                                                    Text(
                                                        listOfNotNull(
                                                            model.group,
                                                            if (model.free) "Free" else null,
                                                            if (model.custom) "Custom" else null,
                                                        ).joinToString(" · "),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                }
                                            }
                                            ModelCapabilityBadges(model)
                                            if (selected) Text(tr("  ✓"), color = MaterialTheme.colorScheme.primary)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("Close")) } },
    )
}

@Composable
private fun BotTeamDialog(
    bot: ConversationRecord,
    bots: List<ConversationRecord>,
    busy: Boolean,
    onDismiss: () -> Unit,
    onCreate: (String) -> Unit,
    onJoin: (String) -> Unit,
    onLeave: (String) -> Unit,
    onTransfer: (String, String) -> Unit,
) {
    var newTeamName by rememberSaveable(bot.key) { mutableStateOf("") }
    var confirmLeave by rememberSaveable(bot.key) { mutableStateOf(false) }
    val teams = bots
        .filter { !it.teamId.isNullOrBlank() }
        .groupBy { it.teamId.orEmpty() }
        .map { (id, members) -> TeamSummary(id, members.first().teamName.orEmpty(), members) }
        .sortedBy { it.name.lowercase() }
    val current = teams.firstOrNull { it.id == bot.teamId }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Team for ${bot.name}")) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                if (current != null) {
                    Text(current.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(tr("Leader: ${current.leader?.name ?: "unknown"}"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(tr("Members: ${current.members.joinToString { it.name }}"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (bot.teamIsLeader) {
                        Text(tr("Hand leadership to another member before leaving."),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        current.members.filter { it.id != bot.id }.forEach { member ->
                            OutlinedButton(
                                onClick = { onTransfer(current.id, member.id) },
                                enabled = !busy,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(tr("Make ${member.name} leader"))
                            }
                        }
                    } else if (confirmLeave) {
                        Text(tr("Leave ${current.name}?"), fontWeight = FontWeight.Medium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { confirmLeave = false }, enabled = !busy) { Text(tr("Cancel")) }
                            Button(onClick = { onLeave(current.id) }, enabled = !busy) { Text(tr("Leave team")) }
                        }
                    } else {
                        OutlinedButton(
                            onClick = { confirmLeave = true },
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(tr("Leave team"))
                        }
                    }
                } else {
                    Text(tr("Join a team"), fontWeight = FontWeight.SemiBold)
                    val joinable = teams.filter { team -> team.members.none { it.id == bot.id } }
                    if (joinable.isEmpty()) {
                        Text(tr("No other teams yet. Create one below."),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        joinable.forEach { team ->
                            OutlinedButton(
                                onClick = { onJoin(team.id) },
                                enabled = !busy,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalAlignment = Alignment.Start,
                                ) {
                                    Text(team.name)
                                    Text(tr("${team.members.size} bots · leader ${team.leader?.name ?: "unknown"}"),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                    Text(tr("Create a new team"), fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
                    OutlinedTextField(
                        value = newTeamName,
                        onValueChange = { newTeamName = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(tr("Team name")) },
                        singleLine = true,
                    )
                    Button(
                        onClick = { onCreate(newTeamName.trim()) },
                        enabled = !busy && newTeamName.trim().isNotEmpty(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(tr("Create team"))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("Close")) } },
    )
}

@Composable
private fun AutoModelPoolDialog(
    bot: ConversationRecord,
    engines: List<EngineRecord>,
    onDismiss: () -> Unit,
    onSave: (Boolean, List<ModelSelectionRecord>) -> Unit,
) {
    var query by rememberSaveable(bot.key) { mutableStateOf("") }
    var selected by remember(bot.key) {
        mutableStateOf(bot.autoModelPool.map { "${it.instanceId}\u0000${it.model}" }.toSet())
    }
    val needle = query.trim().lowercase()
    val available = engines.filter { it.ready && it.models.isNotEmpty() }
    val ready = available
        .map { engine ->
            engine to engine.models.filter { model ->
                needle.isEmpty() ||
                    "${model.label} ${model.id} ${model.group.orEmpty()} ${engineLabel(engine)}".lowercase().contains(needle)
            }
        }
        .filter { (_, models) -> models.isNotEmpty() }

    fun toggle(key: String) {
        selected = if (key in selected) selected - key else selected + key
    }

    // The saved pool must include every checked model, not only the rows that
    // happen to match the current search string.
    val chosen = available.flatMap { engine ->
        engine.models
            .filter { "${engine.instanceId}\u0000${it.id}" in selected }
            .map { ModelSelectionRecord(engine.instanceId, it.id, null) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Auto model pool for ${bot.name}")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(tr("Auto may route only to the models selected here. An empty pool keeps Auto inside the current engine."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(tr("Search models")) },
                    singleLine = true,
                )
                if (ready.isEmpty()) {
                    Text(tr("No ready model catalog is available. Check the computer connection or sign in to an engine."),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 340.dp)) {
                        for ((engine, models) in ready) {
                            item(key = "pool-engine:${engine.instanceId}") {
                                Text(
                                    engineLabel(engine),
                                    modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            items(models, key = { "pool:${engine.instanceId}:${it.id}" }) { model ->
                                val key = "${engine.instanceId}\u0000${model.id}"
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { toggle(key) }
                                        .padding(vertical = 1.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Checkbox(
                                        checked = key in selected,
                                        onCheckedChange = { toggle(key) },
                                    )
                                    Text(
                                        model.label,
                                        modifier = Modifier.weight(1f),
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                    ModelCapabilityBadges(model)
                                }
                            }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { onSave(true, emptyList()) }) { Text(tr("Use current engine only")) }
                    TextButton(onClick = { onSave(false, bot.autoModelPool) }) { Text(tr("Turn off Auto")) }
                }
                Text(tr("${chosen.size} selected"),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(true, chosen) },
                enabled = available.isNotEmpty(),
            ) { Text(tr("Save pool")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel")) } },
    )
}
