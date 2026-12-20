package com.kodbot.companion

import android.Manifest
import android.content.Context
import android.content.SharedPreferences
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.net.URI

class MainActivity : ComponentActivity() {
    private lateinit var connectionStore: ConnectionStore
    private lateinit var displayPreferences: SharedPreferences
    private var connection by mutableStateOf<CompanionConnection?>(null)
    private var chats by mutableStateOf<List<ConversationRecord>>(emptyList())
    private var activeChatKey by mutableStateOf<String?>(null)
    private var pendingThreadId: String? = null
    private var activeTab by mutableStateOf(MobileTab.CHATS)
    private var focusMessageId by mutableStateOf<String?>(null)
    private var planRevision by mutableStateOf(0)
    private var activityRevision by mutableStateOf(0)
    private var activityAttention by mutableStateOf(0)
    private var attentionRefreshJob: Job? = null
    private var attentionCheckedFor: String? = null
    private var desktopMode by mutableStateOf(false)
    private var desktopTarget by mutableStateOf<DesktopMode.DesktopTarget?>(null)
    private var desktopSuggestionDismissed by mutableStateOf(false)
    private var appLanguage by mutableStateOf(AppLanguage.EN)
    private var appTheme by mutableStateOf(AppTheme.SYSTEM)
    private var showHiddenBots by mutableStateOf(false)
    private var showGroups by mutableStateOf(true)
    private var developerMode by mutableStateOf(false)
    private val developerReasoning = mutableStateMapOf<String, String>()
    private var engines by mutableStateOf<List<EngineRecord>>(emptyList())
    private var settingsBusy by mutableStateOf(false)
    private var settingsMessage by mutableStateOf<String?>(null)
    private var settingsError by mutableStateOf<String?>(null)
    private var pairingInvite by mutableStateOf<PairingInvite?>(null)
    private var actionError by mutableStateOf<String?>(null)
    private var loading by mutableStateOf(false)
    private var refreshJob: Job? = null
    private var refreshQueued = false
    private var updateState by mutableStateOf(UpdateUiState())
    private val appVersionName: String
        get() = runCatching {
            packageManager.getPackageInfo(packageName, 0).versionName ?: "?"
        }.getOrDefault("?")
    private val installedVersionCode: Long
        get() = runCatching {
            val info = packageManager.getPackageInfo(packageName, 0)
            if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
        }.getOrDefault(0L)

    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
    private val qrScanner = registerForActivityResult(ScanContract()) { result ->
        result.contents?.let(::handleScannedQr)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        connectionStore = ConnectionStore(this)
        displayPreferences = getSharedPreferences("kodbot.mobile.display", MODE_PRIVATE)
        appLanguage = LanguageStore.load(this)
        appTheme = ThemeStore.load(this)
        showHiddenBots = displayPreferences.getBoolean("showHiddenBots", false)
        showGroups = displayPreferences.getBoolean("showGroups", true)
        developerMode = DeveloperModeStore.load(this)
        desktopMode = displayPreferences.getBoolean("desktopMode", false)
        desktopSuggestionDismissed = displayPreferences.getBoolean("desktopSuggestionDismissed", false)
        connection = try {
            connectionStore.load()
        } catch (_: Exception) {
            actionError = "Couldn't unlock the saved connection. Disconnect and pair again."
            null
        }
        handleIntent(intent)
        CompanionStreamService.ensureChannels(this)

        setContent {
            val darkTheme = when (appTheme) {
                AppTheme.SYSTEM -> isSystemInDarkTheme()
                AppTheme.DARK -> true
                AppTheme.LIGHT -> false
            }
            val view = LocalView.current
            SideEffect {
                window.statusBarColor = if (darkTheme) 0xFF101312.toInt() else 0xFFF5F7F5.toInt()
                window.navigationBarColor = if (darkTheme) 0xFF101312.toInt() else 0xFFF5F7F5.toInt()
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !darkTheme
                controller.isAppearanceLightNavigationBars = !darkTheme
            }
            val activeThreadId = chats.firstOrNull { it.key == activeChatKey }?.threadId
            val activeDeveloperReasoning = activeThreadId?.let { developerReasoning[it] }.orEmpty()
            CompositionLocalProvider(
                LocalAppLanguage provides appLanguage,
                LocalKodBotDark provides darkTheme,
            ) {
            MaterialTheme(
                colorScheme = if (darkTheme) kodBotDarkColorScheme() else kodBotLightColorScheme(),
            ) {
                KodBotScreen(
                    connection = connection,
                    chats = chats,
                    activeChatKey = activeChatKey,
                    activeTab = activeTab,
                    focusMessageId = focusMessageId,
                    planRefreshTick = planRevision,
                    activityRefreshTick = activityRevision,
                    activityAttention = activityAttention,
                    desktopMode = desktopMode,
                    desktopTarget = desktopTarget,
                    desktopSuggestionDismissed = desktopSuggestionDismissed,
                    showHiddenBots = showHiddenBots,
                    showGroups = showGroups,
                    engines = engines,
                    settingsBusy = settingsBusy,
                    settingsMessage = settingsMessage,
                    settingsError = settingsError,
                    pairingInvite = pairingInvite,
                    error = actionError,
                    loading = loading,
                    updateState = updateState,
                    appVersion = appVersionName,
                    onLanguageChange = ::setLanguage,
                    theme = appTheme,
                    onThemeChange = ::setTheme,
                    onCheckForUpdates = { checkForUpdates(manual = true) },
                    onInstallUpdate = ::installUpdate,
                    onDownloadApk = ::downloadApk,
                    onDismissError = { actionError = null },
                    onPair = ::pair,
                    onScanQr = ::scanPairingQr,
                    onLogin = ::login,
                    onSelectChat = ::selectChat,
                    onBackToFleet = { activeChatKey = null },
                    onSelectTab = ::selectTab,
                    onOpenSearchHit = ::openSearchHit,
                    onOpenActivityChat = ::openActivityChat,
                    onActivityAttention = { activityAttention = it },
                    onFocusMessageHandled = { focusMessageId = null },
                    onDesktopModeChange = ::changeDesktopMode,
                    onDismissDesktopSuggestion = ::dismissDesktopSuggestion,
                    onExitDesktopMode = { changeDesktopMode(false) },
                    onDesktopTargetHandled = { desktopTarget = null },
                    onRefresh = ::refreshFleet,
                    onRefreshEngines = ::refreshEngines,
                    onTestServer = ::testServer,
                    onSaveServerAddress = ::saveServerAddress,
                    onShowHiddenBots = ::updateShowHiddenBots,
                    onShowGroups = ::updateShowGroups,
                    developerMode = developerMode,
                    developerReasoning = activeDeveloperReasoning,
                    onDeveloperModeChange = ::updateDeveloperMode,
                    onCreateBot = ::createBot,
                    onSend = ::send,
                    onSendNow = ::sendNow,
                    onRespond = ::respond,
                    onInterrupt = ::interrupt,
                    onTranscribe = { file ->
                        val saved = connection
                            ?: throw java.io.IOException("Pair this phone with a computer first.")
                        CompanionApi(saved).transcribe(file)
                    },
                    onSelectModel = ::selectModel,
                    onSetAutoModel = ::setAutoModel,
                    onSetEconomyModel = ::setEconomyModel,
                    onCreateTeam = ::createTeam,
                    onOpenReport = ::openReport,
                    onJoinTeam = ::joinTeam,
                    onLeaveTeam = ::leaveTeam,
                    onTransferTeam = ::transferTeam,
                    onSetBotPinned = ::setBotPinned,
                    onSetBotChief = ::setBotChief,
                    onMarkBotUnread = ::markBotUnread,
                    onUpdateBotProfile = ::updateBotProfile,
                    onDuplicateBot = ::duplicateBot,
                    onArchiveBot = ::archiveBot,
                    onDeleteBot = ::deleteBot,
                    onDisconnect = ::disconnect,
                )
            }
            }
        }

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                CompanionSignals.frames.collect { frame -> handleFrame(frame) }
            }
        }
        // SSE is the fast path, not the only path. A dropped frame or a
        // half-open socket must not leave a finished turn looking active
        // forever, so reconcile with the computer while the app is visible.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    delay(10_000)
                    refreshFleet()
                }
            }
        }
        lifecycleScope.launch { checkForUpdates(manual = false) }
        if (connection != null) refreshEngines()
    }

    override fun onStart() {
        super.onStart()
        if (connection != null) {
            CompanionStreamService.start(this)
            // Frames published while the UI was stopped are deliberately
            // dropped, and a frame can also land while a fetch is in flight.
            // Refreshing here makes the visible fleet match the computer
            // again after a resume.
            refreshFleet()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        PairingInvite.parse(intent?.dataString)?.let { invite ->
            if (connection == null) {
                pairingInvite = invite
                // A token link is a finished handoff — redeem it immediately
                // instead of making the user tap the button on a screen that
                // already has everything it needs.
                if (invite.credential.startsWith("omb_pair_")) pair(invite.address, invite.credential)
            } else {
                actionError = "Disconnect this phone before pairing it with another computer."
            }
        }
        val threadId = intent?.getStringExtra(CompanionStreamService.EXTRA_THREAD_ID)
        val botId = intent?.getStringExtra(CompanionStreamService.EXTRA_BOT_ID)
        if (desktopMode && (!botId.isNullOrBlank() || !threadId.isNullOrBlank())) {
            desktopTarget = DesktopMode.DesktopTarget(
                botId = botId?.takeIf(String::isNotBlank),
                threadId = threadId?.takeIf(String::isNotBlank),
                nonce = System.nanoTime(),
            )
        }
        if (!threadId.isNullOrBlank()) {
            chats.firstOrNull { it.threadId == threadId }?.let { activeChatKey = it.key }
                ?: run { pendingThreadId = threadId }
        } else {
            botId?.let { id ->
                chats.firstOrNull { it.kind == "bot" && it.id == id }?.let { activeChatKey = it.key }
            }
        }
    }

    private fun scanPairingQr() {
        qrScanner.launch(
            ScanOptions()
                .setCaptureActivity(KodBotCaptureActivity::class.java)
                .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                .setPrompt("Center the QR shown in KodBot → Settings → Companion")
                .setBeepEnabled(true)
                .setOrientationLocked(true),
        )
    }

    private fun handleScannedQr(contents: String) {
        val invite = PairingInvite.parse(contents)
        when {
            invite == null -> actionError = "That isn't a KodBot pairing QR. Scan the one shown in KodBot → Settings → Companion."
            connection != null -> actionError = "Disconnect this phone before pairing it with another computer."
            else -> {
                actionError = null
                pairingInvite = invite
                if (invite.credential.startsWith("omb_pair_")) pair(invite.address, invite.credential)
            }
        }
    }

    private fun login(address: String, email: String, password: String) {
        lifecycleScope.launch {
            loading = true
            actionError = null
            try {
                val signedIn = CompanionApi.login(address, email, password)
                connectionStore.save(signedIn)
                connection = signedIn
                pairingInvite = null
                activeChatKey = null
                CompanionStreamService.start(this@MainActivity)
                refreshFleet()
                refreshEngines()
            } catch (error: Exception) {
                actionError = error.message ?: "Couldn't sign in to that server."
            } finally {
                loading = false
            }
        }
    }

    private fun pair(address: String, credential: String) {
        lifecycleScope.launch {
            loading = true
            actionError = null
            try {
                val paired = CompanionApi.pair(
                    address,
                    credential,
                    "Android Companion",
                    pairingInvite?.hosts.orEmpty(),
                )
                connectionStore.save(paired)
                connection = paired
                pairingInvite = null
                activeChatKey = null
                CompanionStreamService.start(this@MainActivity)
                refreshFleet()
                refreshEngines()
            } catch (error: Exception) {
                actionError = error.message ?: "Couldn't pair with that computer."
            } finally {
                loading = false
            }
        }
    }

    private fun refreshFleet() {
        val saved = connection ?: return
        if (refreshJob?.isActive == true) {
            // A stream burst can arrive while the current fetch is running.
            // Remember it and fetch again instead of dropping the event that
            // usually carries the settled "idle" state and the final reply.
            refreshQueued = true
            return
        }
        refreshJob = lifecycleScope.launch {
            do {
                refreshQueued = false
                try {
                    chats = CompanionApi(saved).fleet()
                    if (attentionCheckedFor != saved.baseUrl) {
                        attentionCheckedFor = saved.baseUrl
                        refreshActivityAttention()
                    }
                    pendingThreadId?.let { threadId ->
                        chats.firstOrNull { it.threadId == threadId }?.let {
                            activeChatKey = it.key
                            pendingThreadId = null
                        }
                    }
                    if (activeChatKey != null && chats.none { it.key == activeChatKey }) activeChatKey = null
                    actionError = null
                } catch (error: Exception) {
                    if (saved.kind == "session" && error.message?.contains("HTTP 401") == true) {
                        CompanionStreamService.stop(this@MainActivity)
                        connectionStore.clear()
                        connection = null
                        chats = emptyList()
                        activeChatKey = null
                        pendingThreadId = null
                        actionError = "Your session expired. Sign in again."
                    } else {
                        actionError = error.message ?: "Couldn't load the bots from the computer."
                    }
                }
                // Coalesce the tail of a burst without polling continuously.
                if (refreshQueued) delay(250)
            } while (refreshQueued)
        }
    }

    private fun selectTab(tab: MobileTab) {
        activeTab = tab
        settingsMessage = null
        settingsError = null
        if (tab == MobileTab.SETTINGS) refreshEngines()
    }

    private fun setTheme(theme: AppTheme) {
        appTheme = theme
        ThemeStore.save(this, theme)
    }

    private fun changeDesktopMode(enabled: Boolean) {
        desktopMode = enabled
        desktopSuggestionDismissed = true
        displayPreferences.edit()
            .putBoolean("desktopMode", enabled)
            .putBoolean("desktopSuggestionDismissed", true)
            .apply()
    }

    private fun dismissDesktopSuggestion() {
        desktopSuggestionDismissed = true
        displayPreferences.edit().putBoolean("desktopSuggestionDismissed", true).apply()
    }

    private fun refreshEngines() {
        val saved = connection ?: return
        lifecycleScope.launch {
            settingsBusy = true
            settingsError = null
            try {
                engines = CompanionApi(saved).instances()
            } catch (error: Exception) {
                settingsError = error.message ?: "Couldn't load the server's model catalog."
            } finally {
                settingsBusy = false
            }
        }
    }

    private fun connectionAt(address: String): CompanionConnection {
        val saved = connection ?: throw IllegalStateException("This phone isn't paired.")
        val port = runCatching { URI(saved.baseUrl).port }.getOrNull()?.takeIf { it > 0 } ?: 8810
        return saved.copy(baseUrl = CompanionAddress.normalize(address, port))
    }

    private fun testServer(address: String) {
        lifecycleScope.launch {
            settingsBusy = true
            settingsError = null
            settingsMessage = null
            try {
                val check = CompanionApi(connectionAt(address)).testServer()
                engines = check.engines
                settingsMessage = "Connected to ${check.serverName}; ${check.readyEngines} of ${check.engines.size} engines ready."
            } catch (error: Exception) {
                settingsError = error.message ?: "Couldn't reach the KodBot server."
            } finally {
                settingsBusy = false
            }
        }
    }

    private fun saveServerAddress(address: String) {
        lifecycleScope.launch {
            settingsBusy = true
            settingsError = null
            settingsMessage = null
            try {
                val updated = connectionAt(address)
                val check = CompanionApi(updated).testServer()
                connectionStore.save(updated)
                connection = updated
                engines = check.engines
                CompanionStreamService.stop(this@MainActivity)
                CompanionStreamService.start(this@MainActivity)
                refreshFleet()
                settingsMessage = "Address saved; connected to ${check.serverName}."
            } catch (error: Exception) {
                settingsError = error.message ?: "Couldn't connect to that address; the saved connection was kept."
            } finally {
                settingsBusy = false
            }
        }
    }

    private fun updateShowHiddenBots(show: Boolean) {
        showHiddenBots = show
        displayPreferences.edit().putBoolean("showHiddenBots", show).apply()
    }

    private fun updateShowGroups(show: Boolean) {
        showGroups = show
        displayPreferences.edit().putBoolean("showGroups", show).apply()
    }

    private fun updateDeveloperMode(enabled: Boolean) {
        developerMode = enabled
        if (!enabled) developerReasoning.clear()
        DeveloperModeStore.save(this, enabled)
    }

    private fun selectModel(chat: ConversationRecord, engine: EngineRecord, model: ModelOptionRecord) {
        if (chat.kind != "bot") return
        val saved = connection ?: return
        lifecycleScope.launch {
            settingsBusy = true
            settingsError = null
            settingsMessage = null
            try {
                CompanionApi(saved).selectModel(chat.id, engine.instanceId, model.id)
                refreshFleet()
                settingsMessage = "${chat.name} will use ${engine.displayName} · ${model.label}."
            } catch (error: Exception) {
                settingsError = error.message ?: "Couldn't change this bot's model."
            } finally {
                settingsBusy = false
            }
        }
    }

    private fun setLanguage(language: AppLanguage) {
        appLanguage = language
        LanguageStore.save(this, language)
        CompanionStreamService.ensureChannels(this)
    }

    private fun setEconomyModel(chat: ConversationRecord, enabled: Boolean) {
        if (chat.kind != "bot") return
        val saved = connection ?: return
        lifecycleScope.launch {
            settingsBusy = true
            settingsError = null
            settingsMessage = null
            try {
                CompanionApi(saved).setEconomyModel(chat.id, enabled)
                refreshFleet()
                settingsMessage = if (enabled) {
                    "${chat.name} uses a faster model for short questions."
                } else {
                    "${chat.name} keeps the strongest model for short questions."
                }
            } catch (error: Exception) {
                settingsError = error.message ?: "Couldn't change economy mode."
            } finally {
                settingsBusy = false
            }
        }
    }

    private fun setAutoModel(chat: ConversationRecord, enabled: Boolean, pool: List<ModelSelectionRecord>) {
        if (chat.kind != "bot") return
        val saved = connection ?: return
        lifecycleScope.launch {
            settingsBusy = true
            settingsError = null
            settingsMessage = null
            try {
                CompanionApi(saved).setAutoModel(chat.id, enabled, pool)
                refreshFleet()
                settingsMessage = when {
                    !enabled -> "Auto routing is off for ${chat.name}."
                    pool.isEmpty() -> "${chat.name} will auto-route within its current engine."
                    else -> "${chat.name} will auto-route between ${pool.size} selected models."
                }
            } catch (error: Exception) {
                settingsError = error.message ?: "Couldn't change auto routing."
            } finally {
                settingsBusy = false
            }
        }
    }

    private fun createTeam(chat: ConversationRecord, name: String) {
        if (chat.kind != "bot" || name.isBlank()) return
        val saved = connection ?: return
        lifecycleScope.launch {
            settingsBusy = true
            settingsError = null
            settingsMessage = null
            actionError = null
            try {
                CompanionApi(saved).createTeam(name.trim(), chat.id)
                refreshFleet()
                settingsMessage = "${chat.name} leads the new team ${name.trim()}."
            } catch (error: Exception) {
                settingsError = error.message ?: "Couldn't create the team."
                actionError = settingsError
            } finally {
                settingsBusy = false
            }
        }
    }

    private fun joinTeam(chat: ConversationRecord, teamId: String) {
        if (chat.kind != "bot") return
        val saved = connection ?: return
        lifecycleScope.launch {
            settingsBusy = true
            settingsError = null
            settingsMessage = null
            try {
                CompanionApi(saved).joinTeam(teamId, chat.id)
                refreshFleet()
                settingsMessage = "${chat.name} joined the team."
            } catch (error: Exception) {
                settingsError = error.message ?: "Couldn't join the team."
            } finally {
                settingsBusy = false
            }
        }
    }

    private fun leaveTeam(chat: ConversationRecord, teamId: String) {
        if (chat.kind != "bot") return
        val saved = connection ?: return
        lifecycleScope.launch {
            settingsBusy = true
            settingsError = null
            settingsMessage = null
            actionError = null
            try {
                CompanionApi(saved).leaveTeam(teamId, chat.id)
                refreshFleet()
                settingsMessage = "${chat.name} left the team."
            } catch (error: Exception) {
                settingsError = error.message ?: "Couldn't leave the team."
                actionError = settingsError
            } finally {
                settingsBusy = false
            }
        }
    }

    private fun transferTeam(teamId: String, leaderId: String) {
        val saved = connection ?: return
        lifecycleScope.launch {
            settingsBusy = true
            settingsError = null
            settingsMessage = null
            try {
                CompanionApi(saved).setTeamLeader(teamId, leaderId)
                refreshFleet()
                settingsMessage = "Team leadership transferred."
            } catch (error: Exception) {
                settingsError = error.message ?: "Couldn't transfer leadership."
            } finally {
                settingsBusy = false
            }
        }
    }

    private fun createBot() {
        val saved = connection ?: return
        lifecycleScope.launch {
            loading = true
            actionError = null
            try {
                val chat = CompanionApi(saved).createBot()
                chats = chats + chat
                activeChatKey = chat.key
                activeTab = MobileTab.CHATS
                focusMessageId = null
            } catch (error: Exception) {
                actionError = error.message ?: "Couldn't create a bot."
            } finally {
                loading = false
            }
        }
    }

    private fun selectChat(chat: ConversationRecord) {
        activeChatKey = chat.key
        activeTab = MobileTab.CHATS
        focusMessageId = null
        val saved = connection ?: return
        lifecycleScope.launch {
            try {
                CompanionApi(saved).markRead(chat)
                refreshFleet()
            } catch (_: Exception) {
                // Opening a chat should work even if marking it read fails.
            }
        }
    }

    /** "See full run" on an automation summary: point the worker bot at the
     * task that produced it, then open that conversation. Back returns to the
     * fleet, where the owner's main chat is one tap away. */
    private fun openReport(link: MessageLinkRecord) {
        val saved = connection ?: return
        lifecycleScope.launch {
            loading = true
            actionError = null
            try {
                val api = CompanionApi(saved)
                api.switchTask(link.botId, link.threadId)
                chats = api.fleet()
                activeChatKey = "bot:${link.botId}"
                activeTab = MobileTab.CHATS
                focusMessageId = null
            } catch (error: Exception) {
                actionError = error.message ?: "Couldn't open that run."
            } finally {
                loading = false
            }
        }
    }

    private fun openSearchHit(hit: SearchHitRecord) {
        val saved = connection ?: return
        lifecycleScope.launch {
            loading = true
            actionError = null
            try {
                val api = CompanionApi(saved)
                if (hit.botId != null) {
                    api.switchTask(hit.botId, hit.threadId)
                    if (!hit.onActivePath) api.setActiveBranch(hit.botId, hit.messageId)
                    chats = api.fleet()
                    activeChatKey = "bot:${hit.botId}"
                } else if (hit.groupId != null) {
                    chats = api.fleet()
                    activeChatKey = "group:${hit.groupId}"
                }
                activeTab = MobileTab.CHATS
                focusMessageId = hit.messageId
            } catch (error: Exception) {
                actionError = error.message ?: "Couldn't open that search result."
            } finally {
                loading = false
            }
        }
    }

    private fun refreshActivityAttention() {
        val saved = connection ?: return
        if (attentionRefreshJob?.isActive == true) return
        attentionRefreshJob = lifecycleScope.launch {
            delay(250)
            try {
                val api = CompanionApi(saved)
                val runs = api.routines().runs
                val jobs = api.jobs()
                if (connection?.baseUrl == saved.baseUrl) {
                    val items = buildActivityItems(jobs, runs, chats)
                    activityAttention = activityCounts(items)[ActivityFilter.ATTENTION] ?: 0
                }
            } catch (_: Exception) {
                // Background badge refresh is best-effort; Activity reloads on open.
            }
        }
    }

    private fun openActivityChat(botId: String?, groupId: String?, threadId: String?) {
        val saved = connection ?: return
        lifecycleScope.launch {
            loading = true
            actionError = null
            try {
                val api = CompanionApi(saved)
                if (groupId != null) {
                    chats = api.fleet()
                    val chat = chats.firstOrNull { it.kind == "group" && it.id == groupId }
                    if (chat != null) selectChat(chat) else {
                        activeChatKey = "group:$groupId"
                        activeTab = MobileTab.CHATS
                        focusMessageId = null
                    }
                } else if (botId != null) {
                    if (threadId != null) api.switchTask(botId, threadId)
                    chats = api.fleet()
                    val chat = chats.firstOrNull { it.kind == "bot" && it.id == botId }
                    if (chat != null) selectChat(chat) else {
                        activeChatKey = "bot:$botId"
                        activeTab = MobileTab.CHATS
                        focusMessageId = null
                    }
                }
            } catch (error: Exception) {
                actionError = error.message ?: "Couldn't open that conversation."
            } finally {
                loading = false
            }
        }
    }

    private fun sendNow(chat: ConversationRecord, message: TranscriptMessage, done: (Boolean) -> Unit) {
        if (chat.kind != "bot" || message.role != "user" || !message.queued) {
            done(false)
            return
        }
        val saved = connection ?: run {
            done(false)
            return
        }
        lifecycleScope.launch {
            try {
                CompanionApi(saved).steer(chat.id, message.text)
                refreshFleet()
                done(true)
            } catch (error: Exception) {
                actionError = error.message ?: "Couldn't send now."
                done(false)
            }
        }
    }

    private fun send(
        chat: ConversationRecord,
        text: String,
        attachments: List<PendingAttachment>,
        done: (Boolean) -> Unit,
    ) {
        val saved = connection ?: run {
            done(false)
            return
        }
        lifecycleScope.launch {
            loading = true
            actionError = null
            var sent = false
            try {
                val api = CompanionApi(saved)
                val uploaded = attachments.map { attachment ->
                    try {
                        api.upload(attachment, contentResolver)
                    } catch (error: Exception) {
                        throw java.io.IOException(
                            "Couldn't attach ${attachment.name}: ${error.message ?: "upload failed"}",
                        )
                    }
                }
                api.send(chat, composeMessage(text, uploaded))
                refreshFleet()
                sent = true
            } catch (error: Exception) {
                actionError = error.message ?: "Couldn't send the message."
            } finally {
                loading = false
                done(sent)
            }
        }
    }

    private fun respond(chat: ConversationRecord, card: ApprovalCard, answer: String) {
        val saved = connection ?: return
        lifecycleScope.launch {
            loading = true
            actionError = null
            try {
                CompanionApi(saved).respond(chat.threadId, card, answer)
                refreshFleet()
            } catch (error: Exception) {
                actionError = error.message ?: "Couldn't answer that request."
            } finally {
                loading = false
            }
        }
    }

    private fun interrupt(chat: ConversationRecord) {
        val saved = connection ?: return
        lifecycleScope.launch {
            loading = true
            actionError = null
            try {
                CompanionApi(saved).interrupt(chat)
                refreshFleet()
            } catch (error: Exception) {
                actionError = error.message ?: "Couldn't stop the agent."
            } finally {
                loading = false
            }
        }
    }

    private fun patchBotProfileOrReport(
        chat: ConversationRecord,
        patch: JSONObject,
        fallback: String,
        onSuccess: () -> Unit = {},
    ) {
        val saved = connection ?: return
        lifecycleScope.launch {
            actionError = null
            try {
                CompanionApi(saved).patchBotProfile(chat.id, patch)
                onSuccess()
                refreshFleet()
            } catch (error: Exception) {
                actionError = error.message ?: fallback
            }
        }
    }

    private fun setBotPinned(chat: ConversationRecord, pinned: Boolean) {
        patchBotProfileOrReport(chat, JSONObject().put("pinned", pinned), "Couldn't update the bot.")
    }

    private fun setBotChief(chat: ConversationRecord, enabled: Boolean) {
        patchBotProfileOrReport(chat, JSONObject().put("chiefOfStaff", enabled), "Couldn't update the bot.")
    }

    private fun markBotUnread(chat: ConversationRecord) {
        patchBotProfileOrReport(chat, JSONObject().put("unread", true), "Couldn't mark the bot as unread.")
    }

    private fun updateBotProfile(chat: ConversationRecord, draft: BotProfileDraft) {
        patchBotProfileOrReport(chat, draft.toJson(), "Couldn't update the bot.")
    }

    private fun archiveBot(chat: ConversationRecord) {
        patchBotProfileOrReport(chat, JSONObject().put("hidden", true), "Couldn't archive the bot.") {
            if (activeChatKey == chat.key) activeChatKey = null
        }
    }

    private fun duplicateBot(chat: ConversationRecord) {
        val saved = connection ?: return
        lifecycleScope.launch {
            actionError = null
            try {
                val copy = CompanionApi(saved).duplicateBot(chat.id)
                chats = listOf(copy) + chats.filterNot { it.key == copy.key }
                activeChatKey = copy.key
                activeTab = MobileTab.CHATS
                focusMessageId = null
                refreshFleet()
            } catch (error: Exception) {
                actionError = error.message ?: "Couldn't duplicate the bot."
            }
        }
    }

    private fun deleteBot(chat: ConversationRecord) {
        val saved = connection ?: return
        lifecycleScope.launch {
            actionError = null
            try {
                CompanionApi(saved).deleteBot(chat.id)
                if (activeChatKey == chat.key) activeChatKey = null
                chats = chats.filterNot { it.key == chat.key }
                refreshFleet()
            } catch (error: Exception) {
                actionError = error.message ?: "Couldn't delete the bot."
            }
        }
    }

    private fun checkForUpdates(manual: Boolean) {
        if (updateState.checking || updateState.downloading) return
        updateState = updateState.copy(checking = true, error = null, message = null)
        lifecycleScope.launch {
            updateState = try {
                val latest = AppUpdateChecker.latest(
                    installedVersionCode,
                    connection?.baseUrl,
                    connection?.token,
                )
                if (latest != null) {
                    updateState.copy(info = latest, checking = false, error = null)
                } else {
                    updateState.copy(
                        info = null,
                        checking = false,
                        error = null,
                        message = if (manual) "You're on the latest version (${appVersionName})." else null,
                    )
                }
            } catch (error: Exception) {
                updateState.copy(
                    checking = false,
                    error = if (manual) (error.message ?: "Couldn't check for updates.") else null,
                )
            }
        }
    }

    private fun installUpdate() {
        val update = updateState.info ?: return
        if (updateState.downloading) return
        updateState = updateState.copy(downloading = true, error = null)
        lifecycleScope.launch {
            try {
                val apk = AppUpdateChecker.download(this@MainActivity, update)
                AppUpdateChecker.install(this@MainActivity, apk)
                updateState = updateState.copy(downloading = false, error = null)
            } catch (error: Exception) {
                updateState = updateState.copy(
                    downloading = false,
                    error = error.message ?: "Couldn't download the update.",
                )
            }
        }
    }

    private fun downloadApk() {
        val saved = connection ?: return
        val uri = runCatching { java.net.URI(saved.baseUrl) }.getOrNull() ?: return
        val url = java.net.URI("http", null, uri.host, 8799, "/api/android/apk", null, null).toString()
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }

    private fun disconnect() {
        CompanionStreamService.stop(this)
        android.webkit.CookieManager.getInstance().removeAllCookies(null)
        android.webkit.CookieManager.getInstance().flush()
        connectionStore.clear()
        connection = null
        chats = emptyList()
        activeChatKey = null
        pendingThreadId = null
        developerReasoning.clear()
        pairingInvite = null
        activeTab = MobileTab.CHATS
        focusMessageId = null
        actionError = null
    }

    private fun handleFrame(frame: JSONObject) {
        when (frame.optString("kind")) {
            "hello" -> if (!frame.optBoolean("resumed")) refreshFleet()
            "message" -> {
                val message = frame.optJSONObject("message")
                if (message?.optString("role") == "user") {
                    val threadId = frame.optString("threadId")
                    if (threadId.isNotBlank()) developerReasoning.remove(threadId)
                }
                refreshFleet()
            }
            "message.patch", "bot", "bot.deleted", "group", "group.deleted", "notify" -> refreshFleet()
            "routine", "routine.run", "routine.deleted", "job" -> {
                planRevision += 1
                activityRevision += 1
                refreshActivityAttention()
            }
            "runtime" -> handleRuntimeFrame(frame)
            "unauthorized" -> {
                val wasSession = connection?.kind == "session"
                CompanionStreamService.stop(this)
                connectionStore.clear()
                connection = null
                chats = emptyList()
                activeChatKey = null
                pendingThreadId = null
                developerReasoning.clear()
                actionError = if (wasSession) {
                    "Your session expired. Sign in again."
                } else {
                    "This phone was unpaired on the computer. Pair it again in KodBot Settings → Companion."
                }
            }
        }
    }

    private fun handleRuntimeFrame(frame: JSONObject) {
        val event = frame.optJSONObject("event") ?: return
        val threadId = event.optString("threadId")
        if (threadId.isBlank()) return
        when (event.optString("type")) {
            "content.delta" -> {
                if (!developerMode) return
                if (event.optString("streamKind") != "reasoning_text") return
                val delta = event.optString("delta")
                if (delta.isEmpty()) return
                developerReasoning[threadId] = appendDeveloperReasoning(
                    developerReasoning[threadId].orEmpty(),
                    delta,
                )
            }
            "turn.completed", "runtime.error" -> developerReasoning.remove(threadId)
        }
    }
}

data class UpdateUiState(
    val info: AppUpdate? = null,
    val checking: Boolean = false,
    val downloading: Boolean = false,
    val error: String? = null,
    val message: String? = null,
)

@Composable
private fun KodBotScreen(
    connection: CompanionConnection?,
    chats: List<ConversationRecord>,
    activeChatKey: String?,
    activeTab: MobileTab,
    focusMessageId: String?,
    planRefreshTick: Int,
    activityRefreshTick: Int,
    activityAttention: Int,
    developerMode: Boolean,
    developerReasoning: String,
    onDeveloperModeChange: (Boolean) -> Unit,
    desktopMode: Boolean,
    desktopTarget: DesktopMode.DesktopTarget?,
    desktopSuggestionDismissed: Boolean,
    showHiddenBots: Boolean,
    showGroups: Boolean,
    engines: List<EngineRecord>,
    settingsBusy: Boolean,
    settingsMessage: String?,
    settingsError: String?,
    pairingInvite: PairingInvite?,
    error: String?,
    loading: Boolean,
    updateState: UpdateUiState,
    appVersion: String,
    onCheckForUpdates: () -> Unit,
    onInstallUpdate: () -> Unit,
    onDownloadApk: () -> Unit,
    onDismissError: () -> Unit,
    onPair: (String, String) -> Unit,
    onScanQr: () -> Unit,
    onLogin: (String, String, String) -> Unit,
    onSelectChat: (ConversationRecord) -> Unit,
    onBackToFleet: () -> Unit,
    onSelectTab: (MobileTab) -> Unit,
    onOpenSearchHit: (SearchHitRecord) -> Unit,
    onOpenActivityChat: (String?, String?, String?) -> Unit,
    onActivityAttention: (Int) -> Unit,
    onFocusMessageHandled: () -> Unit,
    onDesktopModeChange: (Boolean) -> Unit,
    onDismissDesktopSuggestion: () -> Unit,
    onExitDesktopMode: () -> Unit,
    onDesktopTargetHandled: () -> Unit,
    onRefresh: () -> Unit,
    onRefreshEngines: () -> Unit,
    onTestServer: (String) -> Unit,
    onSaveServerAddress: (String) -> Unit,
    onShowHiddenBots: (Boolean) -> Unit,
    onShowGroups: (Boolean) -> Unit,
    onCreateBot: () -> Unit,
    onSend: (ConversationRecord, String, List<PendingAttachment>, (Boolean) -> Unit) -> Unit,
    onSendNow: (ConversationRecord, TranscriptMessage, (Boolean) -> Unit) -> Unit,
    onRespond: (ConversationRecord, ApprovalCard, String) -> Unit,
    onInterrupt: (ConversationRecord) -> Unit,
    onTranscribe: suspend (File) -> String,
    onSelectModel: (ConversationRecord, EngineRecord, ModelOptionRecord) -> Unit,
    onSetAutoModel: (ConversationRecord, Boolean, List<ModelSelectionRecord>) -> Unit,
    onSetEconomyModel: (ConversationRecord, Boolean) -> Unit,
    onLanguageChange: (AppLanguage) -> Unit,
    theme: AppTheme,
    onThemeChange: (AppTheme) -> Unit,
    onCreateTeam: (ConversationRecord, String) -> Unit,
    onOpenReport: (MessageLinkRecord) -> Unit,
    onJoinTeam: (ConversationRecord, String) -> Unit,
    onLeaveTeam: (ConversationRecord, String) -> Unit,
    onTransferTeam: (String, String) -> Unit,
    onSetBotPinned: (ConversationRecord, Boolean) -> Unit,
    onSetBotChief: (ConversationRecord, Boolean) -> Unit,
    onMarkBotUnread: (ConversationRecord) -> Unit,
    onUpdateBotProfile: (ConversationRecord, BotProfileDraft) -> Unit,
    onDuplicateBot: (ConversationRecord) -> Unit,
    onArchiveBot: (ConversationRecord) -> Unit,
    onDeleteBot: (ConversationRecord) -> Unit,
    onDisconnect: () -> Unit,
) {
    var confirmDisconnect by rememberSaveable { mutableStateOf(false) }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    val activeChat = chats.firstOrNull { it.key == activeChatKey }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(modifier = Modifier.fillMaxSize().imePadding()) {
            if (error != null) {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    colors = CardDefaults.cardColors(containerColor = kbErrorSurface()),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(tr(error), modifier = Modifier.weight(1f), color = kbErrorOnSurface())
                        TextButton(onClick = onDismissError) { Text(tr("Dismiss")) }
                    }
                }
            }

            if (connection == null) {
                PairingScreen(
                    invite = pairingInvite,
                    loading = loading,
                    onPair = onPair,
                    onScanQr = onScanQr,
                    onLogin = onLogin,
                )
            } else if (desktopMode) {
                WebDesktopScreen(
                    connection = connection,
                    target = desktopTarget,
                    onTargetHandled = onDesktopTargetHandled,
                    onExit = onExitDesktopMode,
                )
            } else {
                val activeConnection = connection
                val chatsContent: @Composable (String?) -> Unit = { selected ->
                    ChatsScreen(
                        connection = activeConnection,
                        chats = chats,
                        showHiddenBots = showHiddenBots,
                        showGroups = showGroups,
                        loading = loading,
                        selectedChatKey = selected,
                        onSelectChat = onSelectChat,
                        onRefresh = onRefresh,
                        onSearch = { searchOpen = true },
                        onCreateBot = onCreateBot,
                        updateState = updateState,
                        onInstallUpdate = onInstallUpdate,
                    )
                }
                val chatContent: @Composable (ConversationRecord, Boolean) -> Unit = { chat, compact ->
                    ChatScreen(
                        chat = chat,
                        connection = activeConnection,
                        engines = engines,
                        visibleBotCount = chats.count { it.kind == "bot" && !it.hidden },
                        developerMode = developerMode,
                        developerReasoning = developerReasoning,
                        compact = compact,
                        loading = loading,
                        focusMessageId = focusMessageId,
                        onFocusMessageHandled = onFocusMessageHandled,
                        onBack = onBackToFleet,
                        onSend = onSend,
                        onSendNow = onSendNow,
                        onRespond = onRespond,
                        onInterrupt = onInterrupt,
                        onTranscribe = onTranscribe,
                        onOpenLink = onOpenReport,
                        onRefresh = onRefresh,
                        onCreateTeam = onCreateTeam,
                        onLeaveTeam = onLeaveTeam,
                        onSetBotPinned = onSetBotPinned,
                        onSetBotChief = onSetBotChief,
                        onMarkBotUnread = onMarkBotUnread,
                        onUpdateBotProfile = onUpdateBotProfile,
                        onDuplicateBot = onDuplicateBot,
                        onArchiveBot = onArchiveBot,
                        onDeleteBot = onDeleteBot,
                    )
                }
                val settingsContent: @Composable () -> Unit = {
                    SettingsScreen(
                        connection = activeConnection,
                        chats = chats,
                        engines = engines,
                        showHiddenBots = showHiddenBots,
                        showGroups = showGroups,
                        desktopMode = desktopMode,
                        onDesktopModeChange = onDesktopModeChange,
                        busy = settingsBusy,
                        message = settingsMessage,
                        error = settingsError,
                        showBack = false,
                        onBack = { onSelectTab(MobileTab.CHATS) },
                        onTestServer = onTestServer,
                        onSaveServerAddress = onSaveServerAddress,
                        onRefreshEngines = onRefreshEngines,
                        onShowHiddenBots = onShowHiddenBots,
                        onShowGroups = onShowGroups,
                        onSelectModel = onSelectModel,
                        onSetAutoModel = onSetAutoModel,
                        onSetEconomyModel = onSetEconomyModel,
                        onLanguageChange = onLanguageChange,
                        theme = theme,
                        onThemeChange = onThemeChange,
                        developerMode = developerMode,
                        onDeveloperModeChange = onDeveloperModeChange,
                        onCreateTeam = onCreateTeam,
                        onJoinTeam = onJoinTeam,
                        onLeaveTeam = onLeaveTeam,
                        onTransferTeam = onTransferTeam,
                        onDisconnect = { confirmDisconnect = true },
                        updateState = updateState,
                        appVersion = appVersion,
                        onCheckForUpdates = onCheckForUpdates,
                        onInstallUpdate = onInstallUpdate,
                        onDownloadApk = onDownloadApk,
                    )
                }
                val tabContent: @Composable () -> Unit = {
                    when (activeTab) {
                        MobileTab.CHATS -> chatsContent(null)
                        MobileTab.PLAN -> PlanScreen(
                            connection = activeConnection,
                            chats = chats,
                            refreshTick = planRefreshTick,
                        )
                        MobileTab.ACTIVITY -> ActivityScreen(
                            connection = activeConnection,
                            chats = chats,
                            refreshTick = activityRefreshTick,
                            onAttentionCount = onActivityAttention,
                            onOpenChat = onOpenActivityChat,
                        )
                        MobileTab.SETTINGS -> settingsContent()
                    }
                }

                val attentionBadge = activityAttention + chatsNeedingAttention(chats).size
                if (searchOpen) {
                    SearchScreen(
                        connection = activeConnection,
                        chats = chats,
                        onClose = { searchOpen = false },
                        onOpenHit = { hit ->
                            searchOpen = false
                            onOpenSearchHit(hit)
                        },
                        onSelectChat = { chat ->
                            searchOpen = false
                            onSelectChat(chat)
                        },
                    )
                } else {
                    BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        val paneWidthDp = maxWidth.value
                        val twoPane = TabletLayout.isTwoPane(paneWidthDp)
                        BackHandler(enabled = activeTab != MobileTab.CHATS || (!twoPane && activeChatKey != null)) {
                            when {
                                activeTab != MobileTab.CHATS -> onSelectTab(MobileTab.CHATS)
                                !twoPane && activeChatKey != null -> onBackToFleet()
                            }
                        }
                        if (twoPane && activeTab == MobileTab.CHATS) {
                            Column(modifier = Modifier.fillMaxSize()) {
                                val fleetWidth = TabletLayout.fleetPaneWidthDp(paneWidthDp).dp
                                Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                    Box(modifier = Modifier.width(fleetWidth).fillMaxHeight()) {
                                        chatsContent(activeChatKey)
                                    }
                                    Box(
                                        modifier = Modifier
                                            .fillMaxHeight()
                                            .width(1.dp)
                                            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                                    )
                                    Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                                        if (activeChat != null) chatContent(activeChat, false) else TabletEmptyState()
                                    }
                                }
                                MobileBottomBar(active = activeTab, onSelect = onSelectTab, activityBadge = attentionBadge)
                            }
                        } else if (activeTab == MobileTab.CHATS && activeChat != null) {
                            chatContent(activeChat, true)
                        } else {
                            Column(modifier = Modifier.fillMaxSize()) {
                                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                    tabContent()
                                }
                                MobileBottomBar(active = activeTab, onSelect = onSelectTab, activityBadge = attentionBadge)
                            }
                        }
                    }
                }
            }
        }
    }

    val configuration = LocalConfiguration.current
    if (!desktopMode &&
        !desktopSuggestionDismissed &&
        connection != null &&
        activeTab == MobileTab.CHATS &&
        !searchOpen &&
        configuration.screenWidthDp >= 600
    ) {
        AlertDialog(
            onDismissRequest = onDismissDesktopSuggestion,
            title = { Text(tr("Try Desktop mode?")) },
            text = {
                Text(tr("This tablet can show the same web interface as the browser, with the Android notification service still running in the background. You can switch back at any time with the system back gesture."),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onDismissDesktopSuggestion()
                    onDesktopModeChange(true)
                }) { Text(tr("Try it")) }
            },
            dismissButton = {
                TextButton(onClick = onDismissDesktopSuggestion) { Text(tr("Not now")) }
            },
        )
    }

    if (confirmDisconnect) {
        AlertDialog(
            onDismissRequest = { confirmDisconnect = false },
            title = { Text(tr("Disconnect this phone?")) },
            text = {
                Text(tr("This removes the saved credential from this phone. If the phone is lost, also revoke it in KodBot → Settings → Companion."))
            },
            confirmButton = {
                TextButton(onClick = { confirmDisconnect = false; onDisconnect() }) { Text(tr("Disconnect")) }
            },
            dismissButton = { TextButton(onClick = { confirmDisconnect = false }) { Text(tr("Cancel")) } },
        )
    }
}

@Composable
private fun PairingScreen(
    invite: PairingInvite?,
    loading: Boolean,
    onPair: (String, String) -> Unit,
    onScanQr: () -> Unit,
    onLogin: (String, String, String) -> Unit,
) {
    var server by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var address by rememberSaveable(invite?.address) { mutableStateOf(invite?.address.orEmpty()) }
    var credential by rememberSaveable(invite?.credential) { mutableStateOf(invite?.credential.orEmpty()) }
    val canLogin = server.isNotBlank() && email.isNotBlank() && password.isNotBlank()
    val canPair = address.isNotBlank() && credential.isNotBlank()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.Start,
    ) {
        Text(tr("KodBot"), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
        Text(tr("Sign in or pair this phone"), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.size(10.dp))
        Text(tr("Your agents keep running on the KodBot server. Sign in with your account, or pair this phone with a local Companion."),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.size(22.dp))

        Text(tr("Hosted account"), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.size(8.dp))
        OutlinedTextField(
            value = server,
            onValueChange = { server = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(tr("Server address")) },
            placeholder = { Text(tr("https://kodbot.example.com")) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
        )
        Spacer(Modifier.size(10.dp))
        OutlinedTextField(
            value = email,
            onValueChange = { email = it.trim() },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(tr("Email")) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
        )
        Spacer(Modifier.size(10.dp))
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(tr("Password")) },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (canLogin && !loading) onLogin(server, email, password) }),
        )
        Spacer(Modifier.size(12.dp))
        Button(
            onClick = { onLogin(server, email, password) },
            modifier = Modifier.fillMaxWidth(),
            enabled = canLogin && !loading,
        ) {
            if (loading) CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            else Text(tr("Sign in"))
        }

        Spacer(Modifier.size(26.dp))
        Text(tr("Local Companion"), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.size(6.dp))
        Text(tr("Pair directly with a KodBot computer on your LAN or Tailscale network."),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.size(12.dp))
        OutlinedButton(
            onClick = onScanQr,
            modifier = Modifier.fillMaxWidth(),
            enabled = !loading,
        ) {
            Text(tr(if (invite == null) "Scan pairing QR" else "Scan a different QR"))
        }
        Spacer(Modifier.size(12.dp))
        invite?.computerName?.takeIf(String::isNotBlank)?.let {
            Text(tr("Pair with $it"), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.size(8.dp))
        }
        OutlinedTextField(
            value = address,
            onValueChange = { address = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(tr("Companion address")) },
            placeholder = { Text(tr("192.168.1.42:8810")) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
        )
        Spacer(Modifier.size(10.dp))
        if (invite?.credential?.startsWith("omb_pair_") == true) {
            Text(tr("A one-time pairing invitation is ready. Confirm to pair with this computer."), color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            OutlinedTextField(
                value = credential,
                onValueChange = { credential = it.filter(Char::isDigit).take(6) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(tr("Six-digit pairing code")) },
                placeholder = { Text(tr("123456")) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
            )
        }
        Spacer(Modifier.size(12.dp))
        Button(
            onClick = { onPair(address, credential) },
            modifier = Modifier.fillMaxWidth(),
            enabled = canPair && !loading,
        ) {
            if (loading) CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            else Text(tr("Pair with computer"))
        }
        Spacer(Modifier.size(14.dp))
        Text(tr("On Linux: KodBot → Settings → Companion → Set up a phone. Use the shown LAN address on trusted Wi-Fi, or a Tailscale address when away."),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private sealed interface FleetRow {
    data class Header(val key: String, val title: String, val count: Int) : FleetRow
    data class Chat(val chat: ConversationRecord) : FleetRow
}

@Composable
private fun FleetChatCard(
    chat: ConversationRecord,
    selected: Boolean,
    onSelectChat: (ConversationRecord) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable { onSelectChat(chat) },
        colors = CardDefaults.cardColors(
            containerColor = if (selected) MaterialTheme.colorScheme.surfaceVariant
            else MaterialTheme.colorScheme.surface,
        ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (chat.kind == "group") {
                Surface(modifier = Modifier.size(38.dp), shape = CircleShape, color = MaterialTheme.colorScheme.primary) {
                    BoxCenter {
                        Text(tr("G"), color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.Bold)
                    }
                }
            } else {
                BotAvatar(color = chat.color, name = chat.name, size = 44.dp, role = chat.role, shape = chat.mascotShape)
            }
            Column(modifier = Modifier.weight(1f).padding(start = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        chat.name,
                        modifier = Modifier.weight(1f, fill = false),
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (chat.teamIsLeader) {
                        Text(tr("  leader"),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                val preview = chat.messages.lastOrNull()?.let { message ->
                    when (message.kind) {
                        "options" -> if (message.card?.pending == true) "Waiting on you" else message.card?.title.orEmpty()
                        "activity" -> message.toolName.ifBlank { "Working" }
                        else -> message.text
                    }
                }.orEmpty()
                Text(
                    when {
                        chat.busy && chat.kind == "group" -> tr("Group working") + " · " + preview
                        chat.busy -> tr("Working") + " · " + preview
                        chat.kind == "group" -> tr("${chat.memberCount} bots") + " · " + preview
                        preview.isBlank() -> tr("Start a conversation")
                        else -> preview
                    },
                    maxLines = 1,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (chat.busy) {
                WorkingBadge()
                if (chat.unreadBadge) Spacer(Modifier.width(8.dp))
            }
            if (chat.unreadBadge) Surface(modifier = Modifier.size(9.dp), shape = CircleShape, color = MaterialTheme.colorScheme.primary) {}
        }
    }
}

@Composable
private fun FleetScreen(
    connection: CompanionConnection,
    chats: List<ConversationRecord>,
    showHiddenBots: Boolean,
    showGroups: Boolean,
    loading: Boolean,
    selectedChatKey: String? = null,
    onSelectChat: (ConversationRecord) -> Unit,
    onRefresh: () -> Unit,
    onSettings: () -> Unit,
    onCreateBot: () -> Unit,
    updateState: UpdateUiState,
    onInstallUpdate: () -> Unit,
) {
    val visibleChats = chats.filter { chat ->
        (chat.kind != "group" || showGroups) && (chat.kind != "bot" || showHiddenBots || !chat.hidden)
    }
    val workingCount = visibleChats.count { it.busy }
    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(tr("KodBot"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(tr("Connected to ${connection.serverName}"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (workingCount > 0) {
                    Row(
                        modifier = Modifier.padding(top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        WorkingDots(dotSize = 5.dp)
                        Spacer(Modifier.width(7.dp))
                        Text(
                            tr(if (workingCount == 1) "1 working now" else "$workingCount working now"),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
            IconButton(onClick = onCreateBot, enabled = !loading) {
                Icon(Icons.Filled.Add, contentDescription = tr("New bot"))
            }
            IconButton(onClick = onRefresh, enabled = !loading) {
                Icon(Icons.Filled.Refresh, contentDescription = tr("Refresh"))
            }
            IconButton(onClick = onSettings) {
                Icon(Icons.Filled.Settings, contentDescription = tr("Settings"))
            }
        }
        updateState.info?.let { update ->
            Card(
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(tr("KodBot ${update.versionName} is available"),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            if (update.notes.isNotBlank()) {
                                Text(
                                    update.notes,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (updateState.downloading) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Button(onClick = onInstallUpdate) { Text(tr("Update")) }
                        }
                    }
                    updateState.error?.let {
                        Text(
                            tr(it),
                            modifier = Modifier.padding(top = 6.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
        if (visibleChats.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    tr(when {
                        loading -> "Loading chats…"
                        chats.isEmpty() -> "No bots or groups yet"
                        else -> "Nothing matches these filters"
                    }),
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    tr(if (chats.isEmpty()) "Create a bot to start a task on the Linux computer."
                    else "Open Settings to show hidden bots or group chats."),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            val sortedChats = visibleChats.sortedWith(
                compareByDescending<ConversationRecord> { it.unreadBadge }.thenByDescending { it.busy },
            )
            val rooms = sortedChats.filter { it.kind == "group" }
            val bots = sortedChats.filter { it.kind == "bot" }
            val namedTeams = bots
                .filter { !it.teamName.isNullOrBlank() }
                .groupBy { it.teamName.orEmpty() }
                .toSortedMap()
            val ungrouped = bots.filter { it.teamName.isNullOrBlank() }
            val rows = buildList<FleetRow> {
                if (rooms.isNotEmpty()) {
                    add(FleetRow.Header("rooms", "Rooms", rooms.size))
                    rooms.forEach { add(FleetRow.Chat(it)) }
                }
                namedTeams.forEach { (name, members) ->
                    add(FleetRow.Header("team:$name", name, members.size))
                    members.forEach { add(FleetRow.Chat(it)) }
                }
                if (ungrouped.isNotEmpty()) {
                    val title = when {
                        namedTeams.isNotEmpty() -> "Other bots"
                        rooms.isNotEmpty() -> "Bots"
                        else -> null
                    }
                    if (title != null) add(FleetRow.Header("ungrouped", title, ungrouped.size))
                    ungrouped.forEach { add(FleetRow.Chat(it)) }
                }
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(
                    rows,
                    key = {
                        when (it) {
                            is FleetRow.Header -> "header:${it.key}"
                            is FleetRow.Chat -> it.chat.key
                        }
                    },
                ) { row ->
                    when (row) {
                        is FleetRow.Header -> Row(
                            modifier = Modifier.fillMaxWidth().padding(start = 4.dp, top = 10.dp, bottom = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                tr(row.title),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                row.count.toString(),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                            )
                        }
                        is FleetRow.Chat -> FleetChatCard(
                            chat = row.chat,
                            selected = row.chat.key == selectedChatKey,
                            onSelectChat = onSelectChat,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TabletEmptyState() {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(tr("Select a bot or room"),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
        )
        Text(tr("The conversation will open here."),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun ChatScreen(
    chat: ConversationRecord,
    connection: CompanionConnection,
    engines: List<EngineRecord>,
    visibleBotCount: Int,
    developerMode: Boolean,
    developerReasoning: String,
    compact: Boolean = true,
    loading: Boolean,
    focusMessageId: String? = null,
    onFocusMessageHandled: () -> Unit = {},
    onBack: () -> Unit,
    onSend: (ConversationRecord, String, List<PendingAttachment>, (Boolean) -> Unit) -> Unit,
    onSendNow: (ConversationRecord, TranscriptMessage, (Boolean) -> Unit) -> Unit,
    onRespond: (ConversationRecord, ApprovalCard, String) -> Unit,
    onInterrupt: (ConversationRecord) -> Unit,
    onTranscribe: suspend (File) -> String,
    onOpenLink: (MessageLinkRecord) -> Unit,
    onRefresh: () -> Unit,
    onCreateTeam: (ConversationRecord, String) -> Unit,
    onLeaveTeam: (ConversationRecord, String) -> Unit,
    onSetBotPinned: (ConversationRecord, Boolean) -> Unit,
    onSetBotChief: (ConversationRecord, Boolean) -> Unit,
    onMarkBotUnread: (ConversationRecord) -> Unit,
    onUpdateBotProfile: (ConversationRecord, BotProfileDraft) -> Unit,
    onDuplicateBot: (ConversationRecord) -> Unit,
    onArchiveBot: (ConversationRecord) -> Unit,
    onDeleteBot: (ConversationRecord) -> Unit,
) {
    var draft by rememberSaveable(chat.key) { mutableStateOf("") }
    var pagesOpen by remember(chat.key) { mutableStateOf(false) }
    var tasksOpen by remember(chat.key) { mutableStateOf(false) }
    var botMenuOpen by remember(chat.key) { mutableStateOf(false) }
    var inChatSearchOpen by remember(chat.key) { mutableStateOf(false) }
    var profileOpen by remember(chat.key) { mutableStateOf(false) }
    var createTeamOpen by remember(chat.key) { mutableStateOf(false) }
    var deleteBotOpen by remember(chat.key) { mutableStateOf(false) }
    var newTeamName by rememberSaveable(chat.key) { mutableStateOf("") }
    var localFocusMessageId by remember(chat.key) { mutableStateOf<String?>(null) }
    var pageViewer by remember(chat.key) { mutableStateOf<PageArtifactRecord?>(null) }
    var attachments by rememberSaveable(chat.key) { mutableStateOf(emptyList<PendingAttachment>()) }
    var sending by rememberSaveable(chat.key) { mutableStateOf(false) }
    var attachmentError by rememberSaveable(chat.key) { mutableStateOf<String?>(null) }
    var choosingAttachment by rememberSaveable(chat.key) { mutableStateOf(false) }
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val copiedLabel = tr("Copied")
    val copyFailedLabel = tr("Copy failed")
    val scope = rememberCoroutineScope()
    val recorder = remember { VoiceRecorder(context) }
    var micGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var recording by remember { mutableStateOf(false) }
    var transcribing by remember { mutableStateOf(false) }
    var micError by remember { mutableStateOf<String?>(null) }
    val voiceNoteRecorder = remember { VoiceRecorder(context) }
    var voiceNoteRecording by remember { mutableStateOf(false) }
    var voiceNoteProcessing by remember { mutableStateOf(false) }
    var voiceNoteFile by remember { mutableStateOf<File?>(null) }
    var voiceNoteTranscript by remember { mutableStateOf<String?>(null) }
    var voiceNotePlaying by remember { mutableStateOf(false) }
    var voiceNoteError by remember { mutableStateOf<String?>(null) }
    var voiceNotePlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    var transcribingSeconds by remember { mutableStateOf(0) }
    LaunchedEffect(transcribing, voiceNoteProcessing) {
        if (!transcribing && !voiceNoteProcessing) {
            transcribingSeconds = 0
            return@LaunchedEffect
        }
        val startedAt = System.currentTimeMillis()
        while (true) {
            transcribingSeconds = ((System.currentTimeMillis() - startedAt) / 1000).toInt()
            delay(1000)
        }
    }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        micGranted = granted
        micError = if (granted) null else "Microphone permission is needed for voice input."
    }
    DisposableEffect(Unit) {
        onDispose {
            recorder.cancel()
            voiceNoteRecorder.cancel()
            voiceNotePlayer?.release()
        }
    }
    val acceptPicked: (List<Uri>) -> Unit = { uris ->
        if (uris.isNotEmpty()) {
            val accepted = mutableListOf<PendingAttachment>()
            val rejected = mutableListOf<String>()
            for (uri in uris) {
                val picked = runCatching { attachmentFromUri(context, uri) }.getOrNull()
                when {
                    picked == null -> rejected += "a selected file"
                    picked.size > CompanionApi.MAX_ATTACHMENT_BYTES -> rejected += picked.name
                    else -> accepted += picked
                }
            }
            if (accepted.isNotEmpty()) {
                attachments = attachments + accepted
                attachmentError = null
            }
            if (rejected.isNotEmpty()) {
                attachmentError = "Couldn't attach ${rejected.distinct().joinToString(", ")}. " +
                    "Files must be 30 MB or smaller."
            }
        }
    }
    val pickDocuments = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { acceptPicked(it) }
    val pickPdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { acceptPicked(it) }
    val pickImages = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) { acceptPicked(it) }
    val language = LocalAppLanguage.current
    val listState = rememberLazyListState()
    val visibleMessages = remember(chat.messages, developerMode) {
        chat.messages.filter { shouldShowActivityMessage(it, developerMode) }
    }
    val timelineRows = remember(visibleMessages, language, chat.busy) {
        chatTimelineRows(visibleMessages, language, chat.busy)
    }
    var highlightedMessageId by remember(chat.key) { mutableStateOf<String?>(null) }
    val targetFocusId = focusMessageId ?: localFocusMessageId
    val targetFocusIndex = if (targetFocusId.isNullOrBlank()) -1 else {
        timelineRows.indexOfFirst { it is ChatTimelineRow.Message && it.message.id == targetFocusId }
    }
    val lastTimelineKey = when (val last = timelineRows.lastOrNull()) {
        is ChatTimelineRow.Message -> last.message.id
        is ChatTimelineRow.Date -> "date:${last.key}"
        ChatTimelineRow.Working -> "working"
        null -> null
    }
    LaunchedEffect(lastTimelineKey, chat.busy) {
        if (targetFocusId == null && timelineRows.isNotEmpty()) {
            listState.animateScrollToItem(timelineRows.lastIndex)
        }
    }
    val hasDeveloperReasoning = developerMode && chat.busy && developerReasoning.isNotBlank()
    LaunchedEffect(hasDeveloperReasoning) {
        if (hasDeveloperReasoning && targetFocusId == null) {
            runCatching { listState.animateScrollToItem(timelineRows.size) }
        }
    }
    LaunchedEffect(targetFocusId, targetFocusIndex, timelineRows.size) {
        if (!targetFocusId.isNullOrBlank() && targetFocusIndex >= 0) {
            highlightedMessageId = targetFocusId
            listState.scrollToItem(targetFocusIndex)
            if (focusMessageId != null) onFocusMessageHandled() else localFocusMessageId = null
        }
    }
    LaunchedEffect(highlightedMessageId) {
        val id = highlightedMessageId ?: return@LaunchedEffect
        delay(2600)
        if (highlightedMessageId == id) highlightedMessageId = null
    }

    val cleanupVoiceNote: () -> Unit = {
        voiceNotePlayer?.release()
        voiceNotePlayer = null
        voiceNotePlaying = false
        voiceNoteFile?.delete()
        voiceNoteFile = null
        voiceNoteTranscript = null
        voiceNoteError = null
        voiceNoteProcessing = false
        voiceNoteRecording = false
    }
    val canSend =
        (draft.isNotBlank() || attachments.isNotEmpty()) &&
            !loading && !sending
    // Upload first, then send. The draft and its chips stay put until the
    // host confirms, so a failed upload can be retried without retyping.
    val submit: () -> Unit = {
        if (canSend) {
            sending = true
            attachmentError = null
            val voiceText = voiceNoteTranscript?.takeIf { it.isNotBlank() }?.let { "🎤 $it" }
                ?: if (voiceNoteFile != null) "🎤 Voice note" else null
            val outgoing = listOf(draft.trim(), voiceText)
                .filterNotNull()
                .filter { it.isNotBlank() }
                .joinToString("\n\n")
            onSend(chat, outgoing, attachments) { sent ->
                sending = false
                if (sent) {
                    draft = ""
                    attachments = emptyList()
                    cleanupVoiceNote()
                }
            }
        }
    }

    fun startVoice(): Boolean {
        if (!micGranted) {
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
            return false
        }
        if (recording || transcribing) return false
        micError = null
        return try {
            recorder.start()
            recording = true
            true
        } catch (error: Exception) {
            recorder.cancel()
            micError = error.message ?: "Couldn't start the microphone."
            false
        }
    }

    fun stopVoice() {
        if (!recording) return
        recording = false
        val file = recorder.stop()
        if (file == null) {
            micError = "Nothing was recorded. Hold the mic while you speak."
            return
        }
        transcribing = true
        scope.launch {
            try {
                val transcript = onTranscribe(file)
                if (transcript.isNotBlank()) {
                    draft = if (draft.isBlank()) transcript else draft.trimEnd() + " " + transcript
                    micError = null
                } else {
                    micError = "The recording didn't contain speech."
                }
            } catch (error: Exception) {
                micError = error.message ?: "Couldn't transcribe the recording."
            } finally {
                file.delete()
                transcribing = false
            }
        }
    }

    fun removeVoiceNote() {
        voiceNoteRecorder.cancel()
        cleanupVoiceNote()
        attachments = attachments.filterNot { it.audio }
    }

    fun startVoiceNote(): Boolean {
        if (!micGranted) {
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
            return false
        }
        if (recording || transcribing || voiceNoteRecording || voiceNoteProcessing) return false
        micError = null
        voiceNoteError = null
        removeVoiceNote()
        return try {
            voiceNoteRecorder.start()
            voiceNoteRecording = true
            true
        } catch (error: Exception) {
            voiceNoteRecorder.cancel()
            voiceNoteError = error.message ?: "Couldn't start the voice note recorder."
            false
        }
    }

    fun stopVoiceNote() {
        if (!voiceNoteRecording) return
        voiceNoteRecording = false
        val file = voiceNoteRecorder.stop()
        if (file == null) {
            voiceNoteError = "Nothing was recorded. Try again."
            return
        }
        voiceNoteFile = file
        voiceNoteProcessing = true
        attachments = attachments + PendingAttachment(
            uri = Uri.fromFile(file).toString(),
            name = file.name,
            size = file.length(),
            mimeType = "audio/mp4",
            audio = true,
        )
        scope.launch {
            try {
                val transcript = onTranscribe(file)
                voiceNoteTranscript = transcript.takeIf { it.isNotBlank() }
                if (voiceNoteTranscript == null) {
                    voiceNoteError = "Voice note attached; no speech was recognized."
                }
            } catch (error: Exception) {
                voiceNoteError = "Voice note attached, but transcription failed: " +
                    (error.message ?: "unknown error")
            } finally {
                voiceNoteProcessing = false
            }
        }
    }

    fun toggleVoiceNotePlayback() {
        val file = voiceNoteFile ?: return
        try {
            if (voiceNotePlayer?.isPlaying == true) {
                voiceNotePlayer?.pause()
                voiceNotePlaying = false
                return
            }
            val player = voiceNotePlayer ?: MediaPlayer().apply {
                setDataSource(file.absolutePath)
                setOnCompletionListener { voiceNotePlaying = false }
                prepare()
            }.also { voiceNotePlayer = it }
            player.start()
            voiceNotePlaying = true
        } catch (error: Exception) {
            voiceNoteError = "Couldn't play the voice note: ${error.message ?: "unknown error"}"
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        val modelSubtitle = chatModelSubtitle(chat, engines).let { if (it == "Agent") tr("Agent") else it }
        val menuState = botMenuState(chat, engines, visibleBotCount)
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (compact) {
                IconButton(onClick = onBack, modifier = Modifier.size(36.dp)) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = tr("Back"),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (chat.kind == "group") {
                Surface(modifier = Modifier.size(34.dp), shape = RoundedCornerShape(11.dp), color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)) {
                    BoxCenter {
                        Text(tr("#"), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                    }
                }
            } else {
                BotAvatar(color = chat.color, name = chat.name, size = 34.dp, role = chat.role, shape = chat.mascotShape)
            }
            Column(modifier = Modifier.weight(1f).padding(start = 9.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        chat.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (chat.chiefOfStaff) {
                        Text(
                            " ★",
                            color = MaterialTheme.colorScheme.primary,
                            fontSize = 12.sp,
                        )
                    }
                    if (chat.pinned) {
                        Text(" 📌", fontSize = 11.sp)
                    }
                }
                Row(
                    modifier = Modifier.padding(top = 1.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        when {
                            chat.busy && modelSubtitle.isNotBlank() -> tr("Working") + " · " + modelSubtitle
                            chat.busy -> tr("Working")
                            chat.kind == "group" -> tr("${chat.memberCount} bots")
                            modelSubtitle.isNotBlank() -> modelSubtitle
                            else -> tr("Agent")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(onClick = { inChatSearchOpen = true }, modifier = Modifier.size(38.dp)) {
                Icon(
                    Icons.Filled.Search,
                    contentDescription = tr("Search in chat"),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
            Box {
                IconButton(onClick = { botMenuOpen = true }, modifier = Modifier.size(38.dp)) {
                    Icon(
                        Icons.Filled.MoreVert,
                        contentDescription = tr("Bot menu"),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                DropdownMenu(
                    expanded = botMenuOpen,
                    onDismissRequest = { botMenuOpen = false },
                ) {
                    if (chat.kind == "bot") {
                        BotMenuItem("Tasks") {
                            botMenuOpen = false
                            tasksOpen = true
                        }
                        BotMenuItem("Pages") {
                            botMenuOpen = false
                            pagesOpen = true
                        }
                        BotMenuItem("Search in chat") {
                            botMenuOpen = false
                            inChatSearchOpen = true
                        }
                        BotMenuDivider()
                        BotMenuItem(menuState.pinLabel) {
                            botMenuOpen = false
                            onSetBotPinned(chat, menuState.pinTarget)
                        }
                        BotMenuItem(
                            label = menuState.chiefLabel,
                            enabled = menuState.chiefEnabled,
                            hint = menuState.chiefHint,
                        ) {
                            botMenuOpen = false
                            onSetBotChief(chat, !chat.chiefOfStaff)
                        }
                        BotMenuItem(
                            label = menuState.teamLabel,
                            enabled = menuState.teamEnabled,
                            hint = menuState.teamHint,
                        ) {
                            botMenuOpen = false
                            if (chat.teamId == null) {
                                newTeamName = "${chat.name}'s team"
                                createTeamOpen = true
                            } else {
                                chat.teamId?.let { teamId -> onLeaveTeam(chat, teamId) }
                            }
                        }
                        BotMenuItem("Mark as Unread") {
                            botMenuOpen = false
                            onMarkBotUnread(chat)
                        }
                        BotMenuDivider()
                        BotMenuItem("Edit Profile") {
                            botMenuOpen = false
                            profileOpen = true
                        }
                        BotMenuItem("Duplicate") {
                            botMenuOpen = false
                            onDuplicateBot(chat)
                        }
                        BotMenuDivider()
                        BotMenuItem("Copy conversation ID") {
                            botMenuOpen = false
                            runCatching { clipboard.setText(AnnotatedString(chat.threadId)) }
                                .onSuccess { Toast.makeText(context, copiedLabel, Toast.LENGTH_SHORT).show() }
                                .onFailure { Toast.makeText(context, copyFailedLabel, Toast.LENGTH_SHORT).show() }
                        }
                        BotMenuDivider()
                        BotMenuItem(
                            label = "Archive",
                            enabled = menuState.archiveEnabled,
                            hint = menuState.archiveHint,
                        ) {
                            botMenuOpen = false
                            onArchiveBot(chat)
                        }
                        BotMenuItem("Delete", danger = true) {
                            botMenuOpen = false
                            deleteBotOpen = true
                        }
                    } else {
                        BotMenuItem("Search in chat") {
                            botMenuOpen = false
                            inChatSearchOpen = true
                        }
                    }
                }
            }
            if (chat.busy) {
                WorkingStopButton(
                    enabled = !loading,
                    onClick = { onInterrupt(chat) },
                )
            }
        }
        if (chat.kind == "bot") {
            val activeTasks = remember(chat.tasks) { chat.tasks.filterNot { it.archived } }
            val currentTask = activeTasks.firstOrNull { it.threadId == chat.threadId } ?: activeTasks.firstOrNull()
            if (currentTask != null) {
                Surface(
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 6.dp)
                        .clip(RoundedCornerShape(50))
                        .clickable { tasksOpen = true },
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Filled.List,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(13.dp),
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            currentTask.title.ifBlank { tr("Task") },
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Text(
                            " · " + tr("${activeTasks.size} tasks") +
                                if (currentTask.unread) " · " + tr("New") else "",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                        Spacer(Modifier.width(3.dp))
                        Icon(
                            Icons.Filled.KeyboardArrowDown,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }
        }
        if (developerMode && chat.kind == "bot") {
            val currentTask = remember(chat.tasks, chat.threadId) {
                chat.tasks.firstOrNull { it.threadId == chat.threadId }
            }
            DeveloperUsageStrip(usage = currentTask?.usage, cwd = currentTask?.cwd)
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (chat.messages.isEmpty() && !chat.busy) {
                item(key = "empty-chat") {
                    Text(tr("Send a task to ${chat.name}."), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            items(
                timelineRows,
                key = { row ->
                    when (row) {
                        is ChatTimelineRow.Date -> "date:${row.key}"
                        is ChatTimelineRow.Message -> row.message.id
                        ChatTimelineRow.Working -> "kodbot-working-indicator"
                    }
                },
            ) { row ->
                when (row) {
                    is ChatTimelineRow.Date -> ChatDateSeparator(row.label)
                    is ChatTimelineRow.Message -> MessageItem(
                        chat = chat,
                        message = row.message,
                        connection = connection,
                        busy = chat.busy,
                        developerMode = developerMode,
                        highlighted = row.message.id == highlightedMessageId,
                        onSendNow = { done -> onSendNow(chat, row.message, done) },
                        onRespond = { card, answer -> onRespond(chat, card, answer) },
                        onOpenLink = onOpenLink,
                        onOpenPage = { pageViewer = it },
                    )
                    ChatTimelineRow.Working -> WorkingBubble(group = chat.kind == "group")
                }
            }
            if (hasDeveloperReasoning) {
                item(key = "developer-thinking") {
                    DeveloperReasoningCard(developerReasoning)
                }
            }
        }
        if (transcribing || voiceNoteProcessing) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Column {
                    Text(
                        tr(if (transcribing) "Transcribing your voice…" else "Transcribing your voice note…"),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(tr("${transcribingSeconds}s · This can take a minute on CPU."),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (voiceNoteRecording || voiceNoteProcessing || voiceNoteFile != null) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                when {
                    voiceNoteRecording -> Text(tr("● Recording voice note…"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    voiceNoteFile != null -> {
                        TextButton(onClick = { toggleVoiceNotePlayback() }) {
                            Text(if (voiceNotePlaying) "⏸" else "▶")
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(tr("Voice note"), style = MaterialTheme.typography.bodySmall)
                            Text(
                                when {
                                    voiceNoteProcessing -> tr("Transcribing…")
                                    voiceNoteTranscript != null -> voiceNoteTranscript!!
                                    else -> tr("No transcript")
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        TextButton(onClick = { removeVoiceNote() }) { Text(tr("✕")) }
                    }
                    else -> {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Text(tr("Transcribing voice note…"), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        if (attachments.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                attachments.filterNot { it.audio }.forEach { attachment ->
                    AttachmentChip(
                        attachment = attachment,
                        enabled = !sending,
                        onRemove = {
                            attachments = attachments.filterNot { it.uri == attachment.uri }
                        },
                    )
                }
            }
        }
        attachmentError?.let { message ->
            Text(
                tr(message),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
            )
        }
        micError?.let { message ->
            Text(
                tr(message),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
            )
        }
        voiceNoteError?.let { message ->
            Text(
                tr(message),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            IconButton(
                onClick = { choosingAttachment = true },
                enabled = !loading && !sending,
                modifier = Modifier
                    .padding(bottom = 4.dp)
                    .semantics { contentDescription = "Attach a file" },
            ) {
                Text(tr("📎"), fontSize = 20.sp)
            }
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text(tr("Message ${chat.name}")) },
                maxLines = 5,
                enabled = !sending,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { submit() }),
            )
            // Voice actions sit above Send: the composer stays narrow on a
            // phone, and a row of four controls squeezed the text field.
            Column(
                modifier = Modifier.padding(bottom = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .background(
                                if (voiceNoteRecording) Color(0x33FF5252) else Color.Transparent,
                                CircleShape,
                            )
                            .clickable(
                                enabled = !sending && !voiceNoteProcessing && !recording && !transcribing,
                            ) {
                                if (voiceNoteRecording) stopVoiceNote() else startVoiceNote()
                            }
                            .semantics {
                                contentDescription =
                                    if (voiceNoteRecording) "Stop voice note" else "Record voice note"
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (voiceNoteProcessing) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Text(if (voiceNoteRecording) "⏹" else "🎵", fontSize = 19.sp)
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .background(if (recording) Color(0x33FF5252) else Color.Transparent, CircleShape)
                            .pointerInput(Unit) {
                                detectTapGestures(
                                    onPress = {
                                        if (!micGranted) {
                                            micPermission.launch(Manifest.permission.RECORD_AUDIO)
                                            return@detectTapGestures
                                        }
                                        if (transcribing || recording || voiceNoteRecording || voiceNoteProcessing) return@detectTapGestures
                                        if (startVoice()) {
                                            tryAwaitRelease()
                                            stopVoice()
                                        }
                                    },
                                )
                            }
                            .semantics {
                                contentDescription = if (recording) "Stop recording" else "Hold to talk"
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (transcribing) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Text(if (recording) "⏹" else "🎙", fontSize = 19.sp)
                        }
                    }
                }
                Button(
                    onClick = submit,
                    enabled = canSend,
                ) {
                    if (sending) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Text(tr("Send"))
                    }
                }
            }
        }
    }

    if (choosingAttachment) {
        AlertDialog(
            onDismissRequest = { choosingAttachment = false },
            title = { Text(tr("Attach to message")) },
            text = {
                Column {
                    TextButton(
                        onClick = {
                            choosingAttachment = false
                            pickImages.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(tr("🖼  Photo or image")) }
                    TextButton(
                        onClick = {
                            choosingAttachment = false
                            pickPdf.launch(arrayOf("application/pdf"))
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(tr("📄  PDF")) }
                    TextButton(
                        onClick = {
                            choosingAttachment = false
                            pickDocuments.launch(arrayOf("*/*"))
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(tr("📎  Any file")) }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { choosingAttachment = false }) { Text(tr("Cancel")) }
            },
        )
    }
    if (tasksOpen) {
        TasksDialog(
            connection = connection,
            chat = chat,
            onClose = { tasksOpen = false },
            onChanged = onRefresh,
        )
    }
    if (pagesOpen) {
        PagesDialog(
            connection = connection,
            botId = chat.id,
            onClose = { pagesOpen = false },
            onOpen = { page ->
                pagesOpen = false
                pageViewer = PageArtifactRecord(chat.id, page.name, page.title, page.bytes, page.updatedAt)
            },
        )
    }
    if (inChatSearchOpen) {
        ChatSearchDialog(
            chat = chat,
            developerMode = developerMode,
            onClose = { inChatSearchOpen = false },
            onOpenMessage = { messageId ->
                inChatSearchOpen = false
                localFocusMessageId = messageId
            },
        )
    }
    if (profileOpen) {
        BotProfileDialog(
            chat = chat,
            onDismiss = { profileOpen = false },
            onSave = { draft ->
                profileOpen = false
                onUpdateBotProfile(chat, draft)
            },
        )
    }
    if (createTeamOpen) {
        AlertDialog(
            onDismissRequest = { createTeamOpen = false },
            title = { Text(tr("Create team")) },
            text = {
                OutlinedTextField(
                    value = newTeamName,
                    onValueChange = { newTeamName = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(tr("Team name")) },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val name = newTeamName.trim()
                        if (name.isNotEmpty()) {
                            createTeamOpen = false
                            onCreateTeam(chat, name)
                        }
                    },
                    enabled = newTeamName.trim().isNotEmpty(),
                ) { Text(tr("Create team")) }
            },
            dismissButton = {
                TextButton(onClick = { createTeamOpen = false }) { Text(tr("Cancel")) }
            },
        )
    }
    if (deleteBotOpen) {
        AlertDialog(
            onDismissRequest = { deleteBotOpen = false },
            title = { Text(tr("Delete ${chat.name}?")) },
            text = { Text(tr("This deletes the bot, every task transcript, and its workspace. This can't be undone.")) },
            confirmButton = {
                TextButton(onClick = {
                    deleteBotOpen = false
                    onDeleteBot(chat)
                }) { Text(tr("Delete"), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deleteBotOpen = false }) { Text(tr("Cancel")) }
            },
        )
    }
    pageViewer?.let { page ->
        PageViewer(connection = connection, page = page, onClose = { pageViewer = null })
    }
}

/** Read the display name, byte size, and MIME type a document provider
 * exposes. Providers are allowed to omit any of them; the fallbacks keep the
 * chip useful without pretending a guessed size is real. */
private fun attachmentFromUri(context: Context, uri: Uri): PendingAttachment {
    val resolver = context.contentResolver
    var name = "attachment"
    var size = 0L
    resolver.query(
        uri,
        arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
        null,
        null,
        null,
    )?.use { cursor ->
        if (cursor.moveToFirst()) {
            val nameColumn = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (nameColumn >= 0) {
                cursor.getString(nameColumn)?.takeIf(String::isNotBlank)?.let { name = it }
            }
            val sizeColumn = cursor.getColumnIndex(OpenableColumns.SIZE)
            if (sizeColumn >= 0 && !cursor.isNull(sizeColumn)) {
                size = cursor.getLong(sizeColumn).coerceAtLeast(0L)
            }
        }
    }
    return PendingAttachment(
        uri = uri.toString(),
        name = name,
        size = size,
        mimeType = resolver.getType(uri) ?: "application/octet-stream",
    )
}

@Composable
private fun AttachmentChip(
    attachment: PendingAttachment,
    enabled: Boolean,
    onRemove: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.widthIn(max = 210.dp)) {
                Text(
                    attachment.name,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    formatAttachmentSize(attachment.size),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            IconButton(
                onClick = onRemove,
                enabled = enabled,
                modifier = Modifier.size(30.dp),
            ) {
                Icon(
                    Icons.Filled.Close,
                    contentDescription = tr("Remove ${attachment.name}"),
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

private fun formatAttachmentSize(bytes: Long): String = when {
    bytes <= 0 -> "Size unknown"
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> String.format(java.util.Locale.US, "%.1f KB", bytes / 1024.0)
    else -> String.format(java.util.Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
}

@Composable
private fun WorkingStopButton(enabled: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.primary.copy(alpha = if (enabled) 0.16f else 0.08f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WorkingDots(
                color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primary.copy(alpha = 0.4f),
                dotSize = 5.dp,
            )
            Spacer(Modifier.width(7.dp))
            Text(tr("Stop"),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primary.copy(alpha = 0.4f),
            )
        }
    }
}

@Composable
private fun WorkingBadge() {
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WorkingDots(dotSize = 5.dp)
            Spacer(Modifier.width(7.dp))
            Text(tr("Working"),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun WorkingBubble(group: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Start,
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 15.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WorkingDots()
                Spacer(Modifier.width(9.dp))
                Text(
                    if (group) "Group working…" else "Working…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun BotMenuDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(vertical = 4.dp),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
    )
}

@Composable
private fun BotMenuItem(
    label: String,
    enabled: Boolean = true,
    danger: Boolean = false,
    hint: String? = null,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        text = {
            Column {
                Text(
                    tr(label),
                    color = if (danger) MaterialTheme.colorScheme.error else Color.Unspecified,
                )
                if (!enabled && !hint.isNullOrBlank()) {
                    Text(
                        tr(hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                    )
                }
            }
        },
        enabled = enabled,
        onClick = onClick,
    )
}

@Composable
private fun BotProfileDialog(
    chat: ConversationRecord,
    onDismiss: () -> Unit,
    onSave: (BotProfileDraft) -> Unit,
) {
    var name by rememberSaveable(chat.key) { mutableStateOf(chat.name) }
    var title by rememberSaveable(chat.key) { mutableStateOf(chat.title) }
    var description by rememberSaveable(chat.key) { mutableStateOf(chat.description) }
    var color by rememberSaveable(chat.key) { mutableStateOf(chat.color) }
    var role by rememberSaveable(chat.key) { mutableStateOf(chat.role) }
    var mascotShape by rememberSaveable(chat.key) { mutableStateOf(chat.mascotShape) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        tr("Edit Profile"),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = tr("Close"))
                    }
                }
                Column(
                    modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BotAvatar(
                            color = color,
                            name = name.ifBlank { chat.name.ifBlank { "?" } },
                            size = 64.dp,
                            role = role,
                            shape = mascotShape,
                        )
                        Column(modifier = Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(name.ifBlank { chat.name }, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium)
                            Text(
                                tr("Edit Profile"),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(tr("Name")) },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(tr("Title")) },
                        placeholder = { Text(tr("Describe what your agent does")) },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = description,
                        onValueChange = { description = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(tr("Description")) },
                        placeholder = { Text(tr("What this agent is for")) },
                        minLines = 3,
                        maxLines = 6,
                    )
                    Text(tr("Role"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        MobileFilterChip(
                            label = "Auto",
                            selected = role == null,
                            onClick = { role = null },
                        )
                        BOT_PROFILE_ROLES.forEach { option ->
                            MobileFilterChip(
                                label = botRoleLabelKey(option),
                                selected = role == option,
                                onClick = { role = option },
                            )
                        }
                    }
                    Text(tr("Color"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        BOT_PROFILE_COLORS.forEach { option ->
                            val selected = color == option
                            Surface(
                                modifier = Modifier.size(36.dp).clickable { color = option },
                                shape = CircleShape,
                                color = crewColor(option),
                                border = if (selected) BorderStroke(3.dp, MaterialTheme.colorScheme.primary)
                                else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            ) {
                                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    if (selected) {
                                        Icon(
                                            Icons.Filled.Check,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Text(tr("Shape"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        MobileFilterChip(
                            label = "Auto",
                            selected = mascotShape == null,
                            onClick = { mascotShape = null },
                        )
                        BOT_PROFILE_SHAPES.forEach { option ->
                            MobileFilterChip(
                                label = botShapeLabelKey(option),
                                selected = mascotShape == option,
                                onClick = { mascotShape = option },
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                        Text(tr("Cancel"))
                    }
                    Button(
                        onClick = {
                            onSave(
                                BotProfileDraft(
                                    name = name.trim(),
                                    title = title,
                                    description = description,
                                    color = color,
                                    role = role,
                                    mascotShape = mascotShape,
                                ),
                            )
                        },
                        enabled = name.trim().isNotEmpty(),
                        modifier = Modifier.weight(1f),
                    ) { Text(tr("Save")) }
                }
            }
        }
    }
}

@Composable
private fun ChatSearchDialog(
    chat: ConversationRecord,
    developerMode: Boolean,
    onClose: () -> Unit,
    onOpenMessage: (String) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val trimmed = query.trim()
    val visibleMessages = remember(chat.messages, developerMode) {
        chat.messages.filter { shouldShowActivityMessage(it, developerMode) }
    }
    val results = remember(visibleMessages, trimmed) { searchChatMessages(visibleMessages, trimmed) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Search in chat"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    IconButton(onClick = onClose) {
                        Icon(Icons.Filled.Close, contentDescription = tr("Close"))
                    }
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text(tr("Search messages…")) },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = if (query.isNotEmpty()) {
                        {
                            IconButton(onClick = { query = "" }) {
                                Icon(
                                    Icons.Filled.Close,
                                    contentDescription = tr("Clear search"),
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    } else null,
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                )
                when {
                    trimmed.isEmpty() -> Text(
                        tr("Type to search this chat"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 16.dp),
                    )
                    results.isEmpty() -> Text(
                        tr("No matching messages"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 16.dp),
                    )
                    else -> LazyColumn(
                        modifier = Modifier.fillMaxSize().padding(top = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        items(results, key = { it.messageId }) { match ->
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { onOpenMessage(match.messageId) },
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)),
                            ) {
                                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                                    Text(
                                        match.senderName ?: if (match.role == "user") tr("You") else chat.name,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    Text(
                                        match.preview,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(top = 3.dp),
                                    )
                                }
                            }
                        }
                        item(key = "chat-search-bottom") { Spacer(Modifier.size(20.dp)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun TasksDialog(
    connection: CompanionConnection,
    chat: ConversationRecord,
    onClose: () -> Unit,
    onChanged: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val api = remember(connection) { CompanionApi(connection) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var showArchived by remember { mutableStateOf(false) }
    var menuFor by remember { mutableStateOf<String?>(null) }
    var renameTarget by remember { mutableStateOf<TaskSummaryRecord?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<TaskSummaryRecord?>(null) }

    val tasks = chat.tasks.filterNot { it.archived }
    val archived = chat.tasks.filter { it.archived }

    fun run(block: suspend () -> Unit, after: (() -> Unit)? = null) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                block()
                after?.invoke()
            } catch (failure: Exception) {
                error = failure.message ?: "That task action failed."
            } finally {
                busy = false
            }
        }
    }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Tasks"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    if (busy) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    IconButton(onClick = onClose) {
                        Icon(Icons.Filled.Close, contentDescription = tr("Close"))
                    }
                }
                error?.let {
                    Text(tr(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(tasks, key = { it.threadId }) { task ->
                        val active = task.threadId == chat.threadId
                        Card(
                            modifier = Modifier.fillMaxWidth().clickable(enabled = !busy) {
                                run(
                                    block = { api.switchTask(chat.id, task.threadId) },
                                    after = {
                                        onChanged()
                                        onClose()
                                    },
                                )
                            },
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 12.dp, end = 2.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (active) {
                                    Icon(
                                        Icons.Filled.Check,
                                        contentDescription = tr("Current task"),
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                } else {
                                    Spacer(Modifier.size(16.dp))
                                }
                                Column(modifier = Modifier.weight(1f).padding(horizontal = 10.dp)) {
                                    Text(
                                        task.title,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        formatTaskTime(task.createdAt) + if (task.unread) " · New" else "",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Box {
                                    IconButton(onClick = { menuFor = task.threadId }) {
                                        Icon(Icons.Filled.MoreVert, contentDescription = tr("Task actions"))
                                    }
                                    DropdownMenu(
                                        expanded = menuFor == task.threadId,
                                        onDismissRequest = { menuFor = null },
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text(tr("Rename")) },
                                            onClick = {
                                                menuFor = null
                                                renameTarget = task
                                                renameText = task.title
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text(tr("Archive")) },
                                            enabled = tasks.size > 1,
                                            onClick = {
                                                menuFor = null
                                                run(
                                                    block = { api.setTaskArchived(chat.id, task.threadId, true) },
                                                    after = { onChanged() },
                                                )
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text(tr("Delete"), color = MaterialTheme.colorScheme.error) },
                                            onClick = {
                                                menuFor = null
                                                deleteTarget = task
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (archived.isNotEmpty()) {
                        item {
                            TextButton(onClick = { showArchived = !showArchived }) {
                                Text(tr(if (showArchived) "Hide archived" else "Archived tasks (${archived.size})"))
                            }
                        }
                        if (showArchived) {
                            items(archived, key = { it.threadId }) { task ->
                                Card(modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier.padding(start = 12.dp, end = 2.dp, top = 6.dp, bottom = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(modifier = Modifier.weight(1f).padding(horizontal = 4.dp)) {
                                            Text(task.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(
                                                formatTaskTime(task.createdAt),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        TextButton(
                                            onClick = {
                                                run(
                                                    block = { api.setTaskArchived(chat.id, task.threadId, false) },
                                                    after = { onChanged() },
                                                )
                                            },
                                        ) { Text(tr("Restore")) }
                                        TextButton(
                                            onClick = { deleteTarget = task },
                                        ) { Text(tr("Delete"), color = MaterialTheme.colorScheme.error) }
                                    }
                                }
                            }
                        }
                    }
                }
                Button(
                    onClick = {
                        run(
                            block = { api.createTask(chat.id) },
                            after = {
                                onChanged()
                                onClose()
                            },
                        )
                    },
                    enabled = !busy && !chat.busy,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(tr("New task")) }
            }
        }
    }

    renameTarget?.let { task ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text(tr("Rename task")) },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    singleLine = true,
                    label = { Text(tr("Task name")) },
                )
            },
            confirmButton = {
                TextButton(
                    enabled = renameText.isNotBlank() && !busy,
                    onClick = {
                        run(
                            block = { api.renameTask(chat.id, task.threadId, renameText.trim()) },
                            after = {
                                renameTarget = null
                                onChanged()
                            },
                        )
                    },
                ) { Text(tr("Save")) }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text(tr("Cancel")) }
            },
        )
    }

    deleteTarget?.let { task ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text(tr("Delete this task?")) },
            text = { Text(tr("Its messages will be removed permanently. Archiving keeps them.")) },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        run(
                            block = { api.deleteTask(chat.id, task.threadId) },
                            after = {
                                deleteTarget = null
                                onChanged()
                            },
                        )
                    },
                ) { Text(tr("Delete"), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text(tr("Cancel")) }
            },
        )
    }
}

private fun formatTaskTime(value: Long): String {
    if (value <= 0L) return ""
    return java.text.SimpleDateFormat("d MMM, HH:mm", java.util.Locale.getDefault()).format(java.util.Date(value))
}

@Composable
private fun PagesDialog(
    connection: CompanionConnection,
    botId: String,
    onClose: () -> Unit,
    onOpen: (PageSummaryRecord) -> Unit,
) {
    var pages by remember(botId) { mutableStateOf<List<PageSummaryRecord>?>(null) }
    var error by remember(botId) { mutableStateOf<String?>(null) }
    LaunchedEffect(botId) {
        try {
            pages = CompanionApi(connection).pages(botId)
        } catch (failure: Exception) {
            error = failure.message ?: "Couldn't load the pages."
        }
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Pages"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    IconButton(onClick = onClose) {
                        Icon(Icons.Filled.Close, contentDescription = tr("Close"))
                    }
                }
                when {
                    error != null -> Text(
                        tr(error ?: "Couldn't load the pages."),
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                    pages == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                    pages.isNullOrEmpty() -> Text(tr("No pages yet. Ask this bot to build a dashboard, checklist, or report."),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                    else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(pages.orEmpty(), key = { it.name }) { page ->
                            Card(
                                modifier = Modifier.fillMaxWidth().clickable { onOpen(page) },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(page.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(tr("${page.name} · ${formatPageSize(page.bytes)}"),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Text(tr("Open"), color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PageViewer(connection: CompanionConnection, page: PageArtifactRecord, onClose: () -> Unit) {
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onClose) {
                        Icon(Icons.Filled.Close, contentDescription = tr("Close"))
                    }
                    Text(
                        page.title,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Box(modifier = Modifier.fillMaxSize()) {
                    AndroidView(
                        factory = { context ->
                            WebView(context).apply {
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = false
                                settings.allowFileAccess = false
                                settings.allowContentAccess = false
                                setBackgroundColor(android.graphics.Color.WHITE)
                                setDownloadListener { url, _, contentDisposition, mimeType, _ ->
                                    // A page can link a test APK or an export. The system
                                    // DownloadManager owns the progress notification; the
                                    // device token only travels to the paired companion.
                                    try {
                                        val fileName = android.webkit.URLUtil.guessFileName(
                                            url,
                                            contentDisposition,
                                            mimeType,
                                        )
                                        val request = android.app.DownloadManager.Request(android.net.Uri.parse(url))
                                            .setMimeType(mimeType)
                                            .setTitle(fileName)
                                            .setNotificationVisibility(
                                                android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED,
                                            )
                                        if (url.startsWith(connection.baseUrl)) {
                                            request.addRequestHeader("Authorization", "Bearer ${connection.token}")
                                        }
                                        try {
                                            request.setDestinationInExternalPublicDir(
                                                android.os.Environment.DIRECTORY_DOWNLOADS,
                                                fileName,
                                            )
                                        } catch (_: Exception) {
                                            // DownloadManager picks its own Downloads location.
                                        }
                                        val manager = context.applicationContext
                                            .getSystemService(Context.DOWNLOAD_SERVICE) as android.app.DownloadManager
                                        manager.enqueue(request)
                                        android.widget.Toast.makeText(
                                            context,
                                            AppStrings.t(LanguageStore.load(context), "Downloading $fileName…"),
                                            android.widget.Toast.LENGTH_SHORT,
                                        ).show()
                                    } catch (_: Exception) {
                                        android.widget.Toast.makeText(
                                            context,
                                            AppStrings.t(LanguageStore.load(context), "Couldn't start the download"),
                                            android.widget.Toast.LENGTH_LONG,
                                        ).show()
                                    }
                                }
                                webViewClient = object : WebViewClient() {
                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        loading = false
                                    }

                                    override fun onReceivedError(
                                        view: WebView?,
                                        request: android.webkit.WebResourceRequest?,
                                        errorResponse: android.webkit.WebResourceError?,
                                    ) {
                                        if (request?.isForMainFrame == true) {
                                            error = errorResponse?.description?.toString()
                                                ?: "Couldn't open the page."
                                            loading = false
                                        }
                                    }
                                }
                                val api = CompanionApi(connection)
                                loadUrl(api.pageUrl(page.botId, page.name), api.authHeaders())
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                    if (loading) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                    error?.let { message ->
                        Column(
                            modifier = Modifier.fillMaxSize().padding(24.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(tr("Couldn't open the page"), style = MaterialTheme.typography.titleMedium)
                            Text(tr(message), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

private fun formatPageSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    else -> String.format("%.1f MB", bytes / (1024.0 * 1024.0))
}

@Composable
private fun WorkingDots(
    modifier: Modifier = Modifier,
    color: Color? = null,
    dotSize: Dp = 6.dp,
) {
    val dotColor = color ?: MaterialTheme.colorScheme.primary
    val transition = rememberInfiniteTransition(label = "working")
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(3) { index ->
            val progress by transition.animateFloat(
                initialValue = 0.2f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 420, easing = LinearEasing),
                    repeatMode = RepeatMode.Reverse,
                    initialStartOffset = StartOffset(index * 140),
                ),
                label = "working-dot-$index",
            )
            Box(
                modifier = Modifier
                    .size(dotSize)
                    .graphicsLayer {
                        alpha = progress
                        val scale = 0.75f + progress * 0.25f
                        scaleX = scale
                        scaleY = scale
                    }
                    .background(dotColor, CircleShape),
            )
        }
    }
}

@Composable
private fun ActivityMessageRow(message: TranscriptMessage, busy: Boolean, developerMode: Boolean) {
    val raw = message.toolName.ifBlank { message.text.ifBlank { "Working" } }
    if (raw.startsWith("error:")) {
        val text = raw.removePrefix("error:").trim().ifBlank { raw }
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = kbErrorSurface(),
            border = BorderStroke(1.dp, kbErrorAccent().copy(alpha = 0.3f)),
        ) {
            Text(
                text,
                color = kbErrorOnSurface(),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            )
        }
        return
    }
    if (!developerMode) {
        Text(
            "⚒ " + tr(raw),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(start = 4.dp),
        )
        return
    }
    val failed = message.toolOk == false
    val running = message.toolOk == null && busy
    val tone = when {
        failed -> kbErrorAccent()
        running -> kbInfoAccent()
        else -> MaterialTheme.colorScheme.primary
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Box(modifier = Modifier.size(16.dp), contentAlignment = Alignment.Center) {
                when {
                    running -> CircularProgressIndicator(
                        modifier = Modifier.size(12.dp),
                        strokeWidth = 1.5.dp,
                        color = kbInfoAccent(),
                    )
                    failed -> Icon(
                        Icons.Filled.Close,
                        contentDescription = null,
                        tint = kbErrorAccent(),
                        modifier = Modifier.size(14.dp),
                    )
                    else -> Icon(
                        Icons.Filled.Check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                SelectionContainer {
                    Text(
                        raw,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = if (failed) kbErrorAccent() else MaterialTheme.colorScheme.onSurface,
                    )
                }
                Text(
                    when {
                        running -> tr("Running")
                        failed -> tr("Failed")
                        else -> tr("Done")
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = tone,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    }
}

@Composable
private fun DeveloperUsageStrip(usage: TaskUsageRecord?, cwd: String?) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(bottom = 6.dp),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    tr("Developer mode"),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    if (usage != null && (usage.turns > 0 || usage.totalTokens > 0)) {
                        tr("Tokens") + " " + formatTokenCount(usage.totalTokens) +
                            " · " + tr("Turns") + " " + usage.turns
                    } else {
                        tr("No token usage yet")
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (usage != null && (usage.turns > 0 || usage.totalTokens > 0)) {
                Text(
                    tr("Input tokens") + " " + formatTokenCount(usage.input) +
                        " · " + tr("Output tokens") + " " + formatTokenCount(usage.output) +
                        " · " + tr("Cost") + " " + formatUsageCost(usage.costUsd),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                usage.route?.let { route ->
                    val routeParts = listOf(route.skill, route.model, route.instanceId)
                        .filter(String::isNotBlank)
                        .distinct()
                    if (routeParts.isNotEmpty()) {
                        Text(
                            tr("Route") + ": " + routeParts.joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            if (!cwd.isNullOrBlank()) {
                Text(
                    tr("Working folder") + ": " + cwd,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun DeveloperReasoningCard(text: String) {
    val scroll = rememberScrollState()
    LaunchedEffect(text, scroll.maxValue) {
        scroll.scrollTo(scroll.maxValue)
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, kbInfoAccent().copy(alpha = 0.28f)),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(
                    modifier = Modifier.size(11.dp),
                    strokeWidth = 1.5.dp,
                    color = kbInfoAccent(),
                )
                Spacer(Modifier.width(7.dp))
                Text(
                    tr("Thought process"),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = kbInfoAccent(),
                )
            }
            Spacer(Modifier.size(6.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 220.dp)
                    .verticalScroll(scroll),
            ) {
                SelectionContainer {
                    Text(
                        text,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun ChatDateSeparator(label: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.Center,
    ) {
        Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceVariant) {
            Text(
                label,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun MessageItem(
    chat: ConversationRecord,
    message: TranscriptMessage,
    connection: CompanionConnection,
    busy: Boolean,
    developerMode: Boolean = false,
    highlighted: Boolean = false,
    onSendNow: ((Boolean) -> Unit) -> Unit,
    onRespond: (ApprovalCard, String) -> Unit,
    onOpenLink: (MessageLinkRecord) -> Unit,
    onOpenPage: (PageArtifactRecord) -> Unit,
) {
    when {
        message.page != null -> PageMessageCard(message.page, onOpenPage)
        message.kind == "options" && message.card != null -> ApprovalItem(message.card, onRespond)
        message.kind == "activity" -> ActivityMessageRow(message, busy, developerMode)
        message.text.isNotBlank() -> {
            // Product lists arrive as a fenced JSON block. On the phone they
            // become tappable merchant cards; the fence itself must not leak
            // into the bubble. A malformed block stays as plain text.
            val block = remember(message.text, message.role) {
                if (message.role == "user") ProductCardsBlock(message.text, emptyList())
                else extractProductCards(message.text)
            }
            var sendingNow by remember(message.id) { mutableStateOf(false) }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = if (message.role == "user") Arrangement.End else Arrangement.Start,
                verticalAlignment = Alignment.Top,
            ) {
                if (message.role != "user") {
                    if (chat.kind == "bot") {
                        ChatAvatar(chat, size = 28.dp)
                    } else {
                        Surface(
                            modifier = Modifier.size(28.dp),
                            shape = RoundedCornerShape(9.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
                        ) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(
                                    (message.senderName ?: chat.name).take(1).uppercase(),
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.width(7.dp))
                }
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = if (message.role == "user") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                    border = when {
                        highlighted -> BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                        message.role != "user" -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                        else -> null
                    },
                    modifier = if (message.role == "user") Modifier.fillMaxWidth(0.88f)
                    else Modifier.weight(1f, fill = false),
                ) {
                    Column(modifier = Modifier.padding(horizontal = 15.dp, vertical = 11.dp)) {
                        message.senderName?.takeIf(String::isNotBlank)?.let {
                            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        }
                        if (block.text.isNotBlank()) {
                            // Long-press to select and copy an answer, like any
                            // native text. Without this, a Compose Text is a
                            // single non-selectable drawing.
                            SelectionContainer {
                                Text(
                                    block.text,
                                    color = if (message.role == "user") MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                        if (block.items.isNotEmpty()) {
                            Spacer(Modifier.size(8.dp))
                            ProductCards(block.items, connection)
                        }
                        message.link?.let { link ->
                            Spacer(Modifier.size(8.dp))
                            OutlinedButton(onClick = { onOpenLink(link) }) {
                                Text(link.label)
                            }
                        }
                    }
                }
            }
            if (message.role == "user" && message.queued && busy) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp, end = 4.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        tr("Queued — sends when this turn finishes"),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(
                        enabled = !sendingNow,
                        onClick = {
                            sendingNow = true
                            onSendNow { sendingNow = false }
                        },
                    ) {
                        Text(if (sendingNow) tr("Sending…") else tr("Send now"))
                    }
                }
            }
        }
    }
}

@Composable
private fun PageMessageCard(page: PageArtifactRecord, onOpen: (PageArtifactRecord) -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Filled.List,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Column(modifier = Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text(page.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    page.name,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = { onOpen(page) }) { Text(tr("Open")) }
        }
    }
}

@Composable
private fun ApprovalItem(card: ApprovalCard, onRespond: (ApprovalCard, String) -> Unit) {
    var answer by rememberSaveable(card.requestId) { mutableStateOf("") }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr(card.title.ifBlank { if (card.permission) "Approval needed" else "Question" }), fontWeight = FontWeight.SemiBold)
            card.explanation?.takeIf(String::isNotBlank)?.let { explanation ->
                Text(tr("What this means: $explanation"), color = MaterialTheme.colorScheme.primary)
            }
            card.risk?.takeIf(String::isNotBlank)?.let { risk ->
                val tone = when (card.riskLevel) {
                    "high" -> MaterialTheme.colorScheme.error
                    "low" -> MaterialTheme.colorScheme.primary
                    else -> kbWarningAccent()
                }
                Text(tr("Why it needs approval: $risk"), color = tone)
            }
            card.purpose?.takeIf(String::isNotBlank)?.let { task ->
                Text(tr("Task: $task"), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
            if (card.subtitle.isNotBlank()) Text(tr(card.subtitle), color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (card.routineDraft) {
                Text(tr("Open KodBot on the desktop to save and edit this routine."),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (!card.routineDraft && card.pending && card.overdueAt != null) {
                Text(tr("The timer expired, but the bot is still waiting. You can answer now and it will continue."),
                    color = kbWarningAccent(),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (!card.routineDraft && card.pending) {
                if (card.options.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        card.options.forEach { option ->
                            val refusal = option.equals("deny", ignoreCase = true)
                            if (refusal) {
                                OutlinedButton(onClick = { onRespond(card, option) }) { Text(tr(option)) }
                            } else {
                                Button(onClick = { onRespond(card, option) }) { Text(tr(option)) }
                            }
                        }
                    }
                } else if (!card.permission) {
                    OutlinedTextField(
                        value = answer,
                        onValueChange = { answer = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(tr("Your answer")) },
                    )
                    Button(onClick = { if (answer.isNotBlank()) onRespond(card, answer.trim()) }, enabled = answer.isNotBlank()) {
                        Text(tr("Answer"))
                    }
                }
            } else if (!card.answered.isNullOrBlank()) {
                Text(tr("Answered: ${card.answered}"), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun BoxCenter(content: @Composable () -> Unit) {
    androidx.compose.foundation.layout.Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
        content = { content() },
    )
}
