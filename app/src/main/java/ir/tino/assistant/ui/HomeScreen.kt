package ir.tino.assistant.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.speech.tts.TextToSpeech
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ir.tino.assistant.assistant.AssistantStatus
import ir.tino.assistant.assistant.EngineState
import ir.tino.assistant.data.ChatChoice
import ir.tino.assistant.data.ChatMessage
import ir.tino.assistant.system.PermissionUtils
import ir.tino.assistant.system.TinoPermission
import ir.tino.assistant.ui.components.TinoOrb
import ir.tino.assistant.ui.theme.LocalIsDark
import ir.tino.assistant.ui.theme.TinoTheme
import ir.tino.assistant.util.PersianText
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun TinoRoot(
    viewModel: TinoViewModel,
    listenRequest: Int,
    onListenRequestConsumed: () -> Unit
) {
    val ui by viewModel.uiState.collectAsStateWithLifecycle()
    TinoTheme(themeMode = ui.settings.themeMode) {
        HomeContent(
            viewModel = viewModel,
            ui = ui,
            listenRequest = listenRequest,
            onListenRequestConsumed = onListenRequestConsumed
        )
    }
}

@Composable
private fun HomeContent(
    viewModel: TinoViewModel,
    ui: TinoUiState,
    listenRequest: Int,
    onListenRequestConsumed: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var permissionTick by remember { mutableIntStateOf(0) }
    var showSettings by remember { mutableStateOf(false) }
    var showPermissions by remember { mutableStateOf(false) }
    var showOnboarding by remember { mutableStateOf(false) }
    var pendingWakeAfterPermission by remember { mutableStateOf(false) }
    var pendingListenAfterPermission by remember { mutableStateOf(false) }

    val missingPermissions = remember(permissionTick) { PermissionUtils.missing(context) }
    val micGranted = remember(permissionTick) { PermissionUtils.isGranted(context, TinoPermission.RECORD_AUDIO) }
    val wakeOn = ui.settings.wakeWordEnabled && micGranted

    fun showMessage(message: String) {
        scope.launch { snackbarHostState.showSnackbar(message) }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        permissionTick++
        val micNow = PermissionUtils.isGranted(context, TinoPermission.RECORD_AUDIO)
        if (pendingWakeAfterPermission) {
            pendingWakeAfterPermission = false
            if (micNow) {
                viewModel.enableWakeWord()
            } else {
                showMessage("بدون دسترسی میکروفون، فعال‌سازی با صدا ممکن نیست.")
            }
        }
        if (pendingListenAfterPermission) {
            pendingListenAfterPermission = false
            if (micNow) {
                viewModel.startListening()
            } else {
                showMessage("برای شنیدن دستور، دسترسی میکروفون لازم است.")
            }
        }
    }

    val requestAllPermissions = {
        if (missingPermissions.isEmpty()) {
            showMessage("همه دسترسی‌ها فعال است.")
        } else {
            permissionLauncher.launch(missingPermissions.map { it.permission }.toTypedArray())
        }
    }

    val onWakeToggle: (Boolean) -> Unit = { wantsOn ->
        if (!wantsOn) {
            viewModel.disableWakeWord()
        } else {
            val needed = ArrayList<String>()
            if (!PermissionUtils.isGranted(context, TinoPermission.RECORD_AUDIO)) {
                needed.add(TinoPermission.RECORD_AUDIO.permission)
            }
            if (!PermissionUtils.isGranted(context, TinoPermission.POST_NOTIFICATIONS)) {
                needed.add(TinoPermission.POST_NOTIFICATIONS.permission)
            }
            if (needed.isEmpty()) {
                viewModel.enableWakeWord()
            } else {
                pendingWakeAfterPermission = true
                permissionLauncher.launch(needed.toTypedArray())
            }
        }
    }

    val startListeningWithPermission = {
        if (PermissionUtils.isGranted(context, TinoPermission.RECORD_AUDIO)) {
            viewModel.startListening()
        } else {
            pendingListenAfterPermission = true
            permissionLauncher.launch(arrayOf(TinoPermission.RECORD_AUDIO.permission))
        }
    }

    val activeInteraction = ui.engine.status == AssistantStatus.LISTENING ||
        ui.engine.status == AssistantStatus.PROCESSING ||
        ui.engine.status == AssistantStatus.SPEAKING

    val onOrbClick = {
        if (activeInteraction) viewModel.stopInteraction() else startListeningWithPermission()
    }

    LaunchedEffect(Unit) {
        viewModel.resumeWakeIfNeeded()
    }

    LaunchedEffect(listenRequest) {
        if (listenRequest > 0) {
            onListenRequestConsumed()
            startListeningWithPermission()
        }
    }

    LaunchedEffect(ui.loaded, ui.settings.onboardingDone) {
        if (ui.loaded && !ui.settings.onboardingDone) {
            showOnboarding = true
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    viewModel.setAppVisible(true)
                    permissionTick++
                }
                Lifecycle.Event.ON_RESUME -> permissionTick++
                Lifecycle.Event.ON_STOP -> viewModel.setAppVisible(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val listState = rememberLazyListState()
    var initialHistoryHandled by remember { mutableStateOf(false) }
    var previousHistorySize by remember { mutableIntStateOf(0) }

    LaunchedEffect(ui.loaded, ui.history.size) {
        if (!ui.loaded) return@LaunchedEffect
        if (!initialHistoryHandled) {
            initialHistoryHandled = true
            previousHistorySize = ui.history.size
            return@LaunchedEffect
        }
        if (ui.history.size > previousHistorySize) {
            delay(90)
            val lastIndex = listState.layoutInfo.totalItemsCount - 1
            if (lastIndex > 0) listState.animateScrollToItem(lastIndex)
        }
        previousHistorySize = ui.history.size
    }

    val dark = LocalIsDark.current
    val backgroundBrush = if (dark) {
        Brush.verticalGradient(listOf(Color(0xFF071022), Color(0xFF0A1124), Color(0xFF07161A)))
    } else {
        Brush.verticalGradient(listOf(Color(0xFFF8FBFF), Color(0xFFF1F6FD), Color(0xFFEAF7F5)))
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(backgroundBrush)
    ) {
        AmbientBackdrop(dark = dark)

        Scaffold(
            containerColor = Color.Transparent,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
        ) { _ ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .systemBarsPadding()
                    .imePadding()
            ) {
                TopBar(onSettings = { showSettings = true })

                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(bottom = 4.dp)
                ) {
                    item(key = "hero") {
                        HeroSection(
                            engine = ui.engine,
                            wakeOn = wakeOn,
                            missingPermissionCount = missingPermissions.size,
                            onOrbClick = onOrbClick,
                            onWakeToggle = onWakeToggle,
                            onOpenPermissions = { showPermissions = true }
                        )
                    }
                    item(key = "suggestions") {
                        SuggestionRow(onPick = { text -> viewModel.submitText(text) })
                    }
                    item(key = "history_header") {
                        HistoryHeader(
                            count = ui.history.size,
                            onClear = {
                                viewModel.clearHistory()
                                showMessage("تاریخچه گفتگو پاک شد.")
                            }
                        )
                    }
                    if (ui.history.isEmpty()) {
                        item(key = "empty_state") {
                            EmptyCapabilities()
                        }
                    } else {
                        itemsIndexed(
                            items = ui.history,
                            key = { _, message -> message.id }
                        ) { _, message ->
                            ChatBubble(
                                message = message,
                                onChoice = { id -> viewModel.onChoiceSelected(id) },
                                onCopyCode = { code ->
                                    if (viewModel.copyCode(code)) {
                                        showMessage("کد تأیید کپی شد.")
                                    } else {
                                        showMessage("کپی کد ممکن نشد.")
                                    }
                                }
                            )
                        }
                    }
                    item(key = "bottom_space") {
                        Spacer(Modifier.height(6.dp))
                    }
                }

                InputBar(onSend = { text -> viewModel.submitText(text) })
            }
        }
    }

    if (showSettings) {
        SettingsSheet(
            ui = ui,
            onDismiss = { showSettings = false },
            onSpeakRepliesChange = { viewModel.setSpeakReplies(it) },
            onConversationModeChange = { viewModel.setConversationMode(it) },
            onSpeechRateChange = { viewModel.setSpeechRate(it) },
            onThemeModeChange = { viewModel.setThemeMode(it) },
            onTtsLanguageChange = { viewModel.setTtsLanguage(it) },
            onRetryPersianTts = { viewModel.refreshPersianTts() },
            onOpenTtsSettings = { openTtsSettings(context) },
            onOpenPermissions = {
                showSettings = false
                showPermissions = true
            },
            onClearHistory = {
                viewModel.clearHistory()
                showMessage("تاریخچه گفتگو پاک شد.")
            }
        )
    }

    if (showPermissions) {
        PermissionsSheet(
            missing = missingPermissions,
            onDismiss = { showPermissions = false },
            onGrant = { requestAllPermissions() },
            onOpenSystemSettings = { openAppSettings(context) }
        )
    }

    if (showOnboarding && ui.loaded && !ui.settings.onboardingDone) {
        OnboardingDialog(
            onDismiss = {
                viewModel.completeOnboarding()
                showOnboarding = false
            },
            onGrant = {
                viewModel.completeOnboarding()
                showOnboarding = false
                requestAllPermissions()
            }
        )
    }
}

private fun openAppSettings(context: Context) {
    runCatching {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null)
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}

private fun openTtsSettings(context: Context) {
    val installed = runCatching {
        val intent = Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    }.getOrDefault(false)
    if (!installed) {
        openAppSettings(context)
    }
}

@Composable
private fun AmbientBackdrop(dark: Boolean) {
    val teal = if (dark) Color(0xFF2DD4BF) else Color(0xFF5EEAD4)
    val violet = if (dark) Color(0xFF8B5CF6) else Color(0xFFA78BFA)
    val sky = Color(0xFF38BDF8)
    Canvas(modifier = Modifier.fillMaxSize()) {
        val width = size.width
        val height = size.height

        val tealCenter = Offset(width * 0.92f, height * 0.02f)
        val tealRadius = width * 0.80f
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(teal.copy(alpha = if (dark) 0.20f else 0.20f), Color.Transparent),
                center = tealCenter,
                radius = tealRadius
            ),
            radius = tealRadius,
            center = tealCenter
        )

        val violetCenter = Offset(width * 0.02f, height * 0.55f)
        val violetRadius = width * 0.72f
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(violet.copy(alpha = if (dark) 0.16f else 0.13f), Color.Transparent),
                center = violetCenter,
                radius = violetRadius
            ),
            radius = violetRadius,
            center = violetCenter
        )

        val skyCenter = Offset(width * 0.55f, height * 0.96f)
        val skyRadius = width * 0.66f
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(sky.copy(alpha = if (dark) 0.10f else 0.10f), Color.Transparent),
                center = skyCenter,
                radius = skyRadius
            ),
            radius = skyRadius,
            center = skyCenter
        )
    }
}

@Composable
private fun TopBar(onSettings: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(15.dp))
                .background(Brush.linearGradient(listOf(colors.primary, colors.secondary))),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.GraphicEq,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(24.dp)
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "تینو",
                style = MaterialTheme.typography.headlineMedium,
                color = colors.onBackground
            )
            Text(
                text = "دستیار صوتی فارسی",
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant
            )
        }
        Surface(
            onClick = onSettings,
            shape = CircleShape,
            color = colors.surface.copy(alpha = 0.78f),
            border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.6f)),
            modifier = Modifier.size(44.dp)
        ) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.Settings,
                    contentDescription = "تنظیمات",
                    tint = colors.onSurface,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
private fun HeroSection(
    engine: EngineState,
    wakeOn: Boolean,
    missingPermissionCount: Int,
    onOrbClick: () -> Unit,
    onWakeToggle: (Boolean) -> Unit,
    onOpenPermissions: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp, bottom = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        TinoOrb(
            status = engine.status,
            amplitude = engine.amplitude,
            onClick = onOrbClick
        )
        Text(
            text = statusTitle(engine.status, engine.replyLangEn),
            style = MaterialTheme.typography.titleLarge,
            color = colors.onBackground,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 24.dp)
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = engine.message,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 30.dp)
        )

        if (engine.partial.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = colors.primary.copy(alpha = 0.10f),
                border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.25f)),
                modifier = Modifier.padding(horizontal = 32.dp)
            ) {
                Text(
                    text = "«${engine.partial}»",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.primary,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        }

        Spacer(Modifier.height(14.dp))
        WakeWordCard(checked = wakeOn, onCheckedChange = onWakeToggle)

        if (missingPermissionCount > 0) {
            Spacer(Modifier.height(10.dp))
            PermissionsBanner(
                missingCount = missingPermissionCount,
                onClick = onOpenPermissions
            )
        }
    }
}

private fun statusTitle(status: AssistantStatus, english: Boolean): String = when (status) {
    AssistantStatus.IDLE -> if (english) "How can I help you?" else "چه کاری برایتان انجام دهم؟"
    AssistantStatus.STANDBY -> if (english) "Tino is listening" else "تینو گوش می‌دهد"
    AssistantStatus.LISTENING -> if (english) "Listening…" else "گوش می‌دهم…"
    AssistantStatus.PROCESSING -> if (english) "Working on it…" else "در حال انجام…"
    AssistantStatus.SPEAKING -> if (english) "Replying…" else "در حال پاسخگویی…"
    AssistantStatus.ERROR -> if (english) "I need your attention" else "به توجه شما نیاز دارم"
}

@Composable
private fun WakeWordCard(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = if (checked) colors.primary.copy(alpha = 0.12f) else colors.surface.copy(alpha = 0.78f),
        border = BorderStroke(
            1.dp,
            if (checked) colors.primary.copy(alpha = 0.40f) else colors.outlineVariant.copy(alpha = 0.55f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(value = checked, onValueChange = onCheckedChange, role = Role.Switch)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(if (checked) colors.primary.copy(alpha = 0.18f) else colors.surfaceVariant.copy(alpha = 0.7f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = null,
                    tint = if (checked) colors.primary else colors.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "فعال‌سازی با صدای «تینو»",
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.onSurface,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = if (checked) {
                        "روشن است؛ در پس‌زمینه به «تینو» گوش می‌دهم."
                    } else {
                        "بدون باز کردن برنامه، با گفتن «تینو» فعال می‌شوم."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(6.dp))
            Switch(
                checked = checked,
                onCheckedChange = null,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = colors.onPrimary,
                    checkedTrackColor = colors.primary,
                    uncheckedThumbColor = colors.onSurfaceVariant,
                    uncheckedTrackColor = colors.surfaceVariant,
                    uncheckedBorderColor = colors.outline
                )
            )
        }
    }
}

@Composable
private fun PermissionsBanner(
    missingCount: Int,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = colors.tertiary.copy(alpha = 0.11f),
        border = BorderStroke(1.dp, colors.tertiary.copy(alpha = 0.35f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.Lock,
                contentDescription = null,
                tint = colors.tertiary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "${PersianText.toPersianDigits(missingCount.toString())} دسترسی برای کار کامل برنامه لازم است",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurface,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "مدیریت",
                style = MaterialTheme.typography.labelLarge,
                color = colors.tertiary,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

private data class QuickSuggestion(
    val label: String,
    val command: String,
    val icon: ImageVector
)

private val QUICK_SUGGESTIONS = listOf(
    QuickSuggestion("تماس با محمد رضایی", "با محمد رضایی تماس بگیر", Icons.Rounded.Phone),
    QuickSuggestion("آخرین پیامک", "آخرین پیامک دریافتی را بخوان", Icons.Rounded.Sms),
    QuickSuggestion("کد تأیید و کپی", "کد تایید را در آخرین پیامک دریافتی بخوان و کپی کن", Icons.Rounded.Key),
    QuickSuggestion("ساعت چند است؟", "ساعت چند است", Icons.Rounded.Schedule),
    QuickSuggestion("پخش آهنگ تصادفی", "یک آهنگ پخش کن", Icons.Rounded.MusicNote),
    QuickSuggestion("باز کردن تلگرام", "تلگرام را باز کن", Icons.Rounded.Apps),
    QuickSuggestion("شارژ باتری", "شارژ باتری چقدر است", Icons.Rounded.Bolt),
    QuickSuggestion("راهنمای دستورها", "چه کارهایی می‌تونی انجام بدی", Icons.Rounded.HelpOutline)
)

@Composable
private fun SuggestionRow(onPick: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
    ) {
        Text(
            text = "پیشنهاد سریع",
            style = MaterialTheme.typography.labelLarge,
            color = colors.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 22.dp, vertical = 4.dp)
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(items = QUICK_SUGGESTIONS, key = { it.command }) { suggestion ->
                Surface(
                    onClick = { onPick(suggestion.command) },
                    shape = RoundedCornerShape(16.dp),
                    color = colors.surface.copy(alpha = 0.78f),
                    border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.55f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = suggestion.icon,
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = suggestion.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.onSurface
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryHeader(count: Int, onClear: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 22.dp, end = 14.dp, top = 14.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "گفتگو",
                style = MaterialTheme.typography.titleMedium,
                color = colors.onBackground,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = if (count == 0) {
                    "هنوز گفتگویی شروع نشده است"
                } else {
                    "${PersianText.toPersianDigits(count.toString())} پیام در تاریخچه"
                },
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant
            )
        }
        if (count > 0) {
            TextButton(
                onClick = onClear,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text("پاک کردن", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun EmptyCapabilities() {
    val colors = MaterialTheme.colorScheme
    val items = listOf(
        Triple(Icons.Rounded.Phone, "تماس با مخاطب", "«با محمد رضایی تماس بگیر»"),
        Triple(Icons.Rounded.Sms, "خواندن آخرین پیامک", "«آخرین پیامک دریافتی را بخوان»"),
        Triple(Icons.Rounded.Key, "پیدا کردن کد تأیید", "«کد تأیید را بخوان و کپی کن»"),
        Triple(Icons.Rounded.Send, "ارسال پیامک با تأیید شما", "«به محمد رضایی پیامک بده که فردا می‌آیم»"),
        Triple(Icons.Rounded.Schedule, "ساعت، تاریخ و باتری", "«ساعت چنده؟» یا «امروز چندومه؟»"),
        Triple(Icons.Rounded.MusicNote, "پخش آهنگ", "«یک آهنگ پخش کن» یا «آخرین آهنگ را پخش کن»"),
        Triple(Icons.Rounded.Apps, "باز کردن برنامه‌ها", "«تلگرام را باز کن»")
    )
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = colors.surface.copy(alpha = 0.68f),
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 6.dp)
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
            items.forEachIndexed { index, item ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .background(colors.primary.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = item.first,
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.second,
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.onSurface,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = item.third,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant
                        )
                    }
                }
                if (index != items.lastIndex) {
                    HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.45f))
                }
            }
        }
    }
}

@Composable
private fun ChatBubble(
    message: ChatMessage,
    onChoice: (String) -> Unit,
    onCopyCode: (String) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val isUser = message.isUser
    val isWarning = message.kind == "error" || message.kind == "permission"

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Top
    ) {
        if (!isUser) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(colors.primary.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "ت",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.primary,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(Modifier.width(7.dp))
        }

        Column(
            horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
            modifier = Modifier.widthIn(max = 318.dp)
        ) {
            val bubbleShape = if (isUser) {
                RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 6.dp)
            } else {
                RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 6.dp, bottomEnd = 20.dp)
            }
            Surface(
                shape = bubbleShape,
                color = if (isUser) colors.primary else colors.surface.copy(alpha = 0.88f),
                border = if (isUser) {
                    null
                } else {
                    BorderStroke(
                        1.dp,
                        if (isWarning) colors.error.copy(alpha = 0.35f) else colors.outlineVariant.copy(alpha = 0.55f)
                    )
                }
            ) {
                Column(modifier = Modifier.padding(horizontal = 13.dp, vertical = 10.dp)) {
                    when {
                        isUser -> {
                            Text(
                                text = message.text,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onPrimary
                            )
                        }
                        message.kind == "otp" -> OtpContent(message = message, onCopyCode = onCopyCode)
                        message.kind == "sms" -> SmsContent(message = message)
                        message.kind == "call" -> CallContent(message = message)
                        message.kind == "error" -> StatusContent(
                            message = message,
                            icon = Icons.Rounded.Warning,
                            tint = colors.error
                        )
                        message.kind == "permission" -> StatusContent(
                            message = message,
                            icon = Icons.Rounded.Lock,
                            tint = colors.tertiary
                        )
                        else -> {
                            Text(
                                text = message.text,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurface
                            )
                            if (!message.detail.isNullOrBlank()) {
                                Spacer(Modifier.height(8.dp))
                                QuoteBox(message.detail)
                            }
                        }
                    }

                    if (message.choices.isNotEmpty()) {
                        Spacer(Modifier.height(9.dp))
                        ChoiceList(choices = message.choices, onChoice = onChoice)
                    }
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = formatMessageTime(message.timestamp),
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant.copy(alpha = 0.75f),
                modifier = Modifier.padding(horizontal = 6.dp)
            )
        }
    }
}

private fun formatMessageTime(timestamp: Long): String {
    val formatter = SimpleDateFormat("HH:mm", Locale.US)
    return PersianText.toPersianDigits(formatter.format(Date(timestamp)))
}

@Composable
private fun OtpContent(
    message: ChatMessage,
    onCopyCode: (String) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val isDark = LocalIsDark.current
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Rounded.Key,
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = message.text,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
        }
        if (!message.detail.isNullOrBlank()) {
            Spacer(Modifier.height(8.dp))
            QuoteBox(message.detail)
        }
        if (message.code != null) {
            Spacer(Modifier.height(10.dp))
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = colors.primary.copy(alpha = if (isDark) 0.14f else 0.09f),
                border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.32f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "کد تأیید",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant
                        )
                        Text(
                            text = PersianText.toPersianDigits(message.code),
                            style = MaterialTheme.typography.headlineMedium,
                            color = colors.primary,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 2.sp
                        )
                    }
                    Surface(
                        onClick = { onCopyCode(message.code) },
                        shape = RoundedCornerShape(12.dp),
                        color = colors.primary.copy(alpha = 0.16f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = null,
                                tint = colors.primary,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "کپی",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.primary,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SmsContent(message: ChatMessage) {
    val colors = MaterialTheme.colorScheme
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Rounded.Sms,
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = message.text,
                style = MaterialTheme.typography.titleSmall,
                color = colors.onSurface,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f)
            )
        }
        if (!message.detail.isNullOrBlank()) {
            Spacer(Modifier.height(8.dp))
            QuoteBox(message.detail)
        }
    }
}

@Composable
private fun CallContent(message: ChatMessage) {
    val colors = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(colors.primary.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Phone,
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.size(18.dp)
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = message.text,
                style = MaterialTheme.typography.titleSmall,
                color = colors.onSurface,
                fontWeight = FontWeight.Medium
            )
            if (!message.detail.isNullOrBlank()) {
                Text(
                    text = PersianText.toPersianDigits(message.detail),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun StatusContent(
    message: ChatMessage,
    icon: ImageVector,
    tint: Color
) {
    val colors = MaterialTheme.colorScheme
    Column {
        Row(verticalAlignment = Alignment.Top) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier
                    .padding(top = 3.dp)
                    .size(18.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = message.text,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurface,
                modifier = Modifier.weight(1f)
            )
        }
        if (!message.detail.isNullOrBlank()) {
            Spacer(Modifier.height(8.dp))
            QuoteBox(message.detail)
        }
    }
}

@Composable
private fun QuoteBox(text: String) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = colors.onSurface.copy(alpha = 0.05f),
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        SelectionContainer {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurface,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 11.dp, vertical = 8.dp)
            )
        }
    }
}

@Composable
private fun ChoiceList(
    choices: List<ChatChoice>,
    onChoice: (String) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        choices.forEach { choice ->
            val container = when (choice.style) {
                "primary" -> colors.primary
                "danger" -> colors.error.copy(alpha = 0.14f)
                else -> colors.surfaceVariant.copy(alpha = 0.65f)
            }
            val contentColor = when (choice.style) {
                "primary" -> colors.onPrimary
                "danger" -> colors.error
                else -> colors.onSurface
            }
            Surface(
                onClick = { onChoice(choice.id) },
                shape = RoundedCornerShape(12.dp),
                color = container,
                border = if (choice.style == "secondary") {
                    BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.6f))
                } else {
                    null
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = choice.label,
                    style = MaterialTheme.typography.labelLarge,
                    color = contentColor,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp)
                )
            }
        }
    }
}

@Composable
private fun InputBar(onSend: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    var text by remember { mutableStateOf("") }
    val send = {
        val trimmed = text.trim()
        if (trimmed.isNotEmpty()) {
            onSend(trimmed)
            text = ""
        }
    }

    Surface(
        shape = RoundedCornerShape(26.dp),
        color = colors.surface.copy(alpha = 0.90f),
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.65f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier.padding(start = 8.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BasicTextField(
                value = text,
                onValueChange = { text = it.replace("\n", " ") },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
                cursorBrush = SolidColor(colors.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { send() }),
                modifier = Modifier.weight(1f),
                decorationBox = { innerTextField ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (text.isEmpty()) {
                            Text(
                                text = "دستور خود را بنویسید…",
                                style = MaterialTheme.typography.bodyLarge,
                                color = colors.onSurfaceVariant.copy(alpha = 0.65f)
                            )
                        }
                        innerTextField()
                    }
                }
            )
            Spacer(Modifier.width(6.dp))
            FilledIconButton(
                onClick = send,
                enabled = text.isNotBlank(),
                modifier = Modifier.size(44.dp),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = colors.primary,
                    contentColor = colors.onPrimary,
                    disabledContainerColor = colors.surfaceVariant,
                    disabledContentColor = colors.onSurfaceVariant.copy(alpha = 0.55f)
                )
            ) {
                Icon(
                    imageVector = Icons.Rounded.Send,
                    contentDescription = "ارسال دستور",
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}
