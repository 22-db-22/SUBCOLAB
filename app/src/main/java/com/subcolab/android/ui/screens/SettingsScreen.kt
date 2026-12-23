package com.subcolab.android.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Cookie
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.subcolab.android.colab.AuthUiState
import com.subcolab.android.model.AiModelCatalog
import com.subcolab.android.model.AppSettings
import com.subcolab.android.model.AudioQualityPreference
import com.subcolab.android.model.AudioScanStatus
import com.subcolab.android.model.ColabModelRecipe
import com.subcolab.android.model.GeminiModelTier
import com.subcolab.android.model.GeminiRegistryCache
import com.subcolab.android.model.ModelAdapterType
import com.subcolab.android.model.ModelRole
import com.subcolab.android.model.ProcessingEngine
import com.subcolab.android.model.SettingsCategoryId
import com.subcolab.android.model.SettingsSearchCatalog
import com.subcolab.android.model.SettingsTarget
import com.subcolab.android.model.SubtitleQualityMode
import com.subcolab.android.model.ThemeMode
import com.subcolab.android.model.UiStyle
import com.subcolab.android.model.WhisperLanguages
import com.subcolab.android.ui.theme.SubcolabColors
import com.subcolab.android.vault.VaultPinCrypto
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    initialTarget: SettingsTarget = SettingsTarget.NONE,
    onConsumeTarget: () -> Unit = {},
    authState: AuthUiState,
    settings: AppSettings,
    audioScanStatus: AudioScanStatus = AudioScanStatus(),
    geminiRegistry: GeminiRegistryCache = GeminiRegistryCache(),
    lastCrashText: String? = null,
    hiddenAudioCount: Int = 0,
    onSignInLoopback: () -> Unit,
    onLaunchCopyPasteAuth: () -> Unit,
    onCompleteCopyPasteAuth: (String) -> Unit,
    onDismissCopyPasteAuth: () -> Unit,
    onSignOut: () -> Unit,
    onImportCookies: (Uri) -> Boolean,
    onClearCookies: () -> Unit,
    onSetCleanAudio: (Boolean) -> Unit,
    onSetUseCustomTunnel: (Boolean) -> Unit,
    onSetCustomTunnelConfig: (String, String) -> Unit,
    onSetCustomOauthConfig: (String, String) -> Unit,
    onSetSubtitleFontSize: (Int) -> Unit,
    onSetModelId: (String) -> Unit,
    onSetThemeMode: (ThemeMode) -> Unit = {},
    onSetUiStyle: (UiStyle) -> Unit = {},
    onSetAudioQualityPreference: (AudioQualityPreference) -> Unit = {},
    onSetFloatingBarOpacity: (Float) -> Unit = {},
    onSaveGeminiApiKey: (String) -> Unit = {},
    onClearGeminiApiKey: () -> Unit = {},
    onRefreshGeminiModelsNow: ((Boolean, String) -> Unit) -> Unit = {},
    onSetProcessingEngine: (ProcessingEngine) -> Unit = {},
    onSetSubtitleQualityMode: (SubtitleQualityMode) -> Unit = {},
    onSetPreferColabOver10Min: (Boolean) -> Unit = {},
    onSetPreferColabThresholdMin: (Int) -> Unit = {},
    onSetRaceWhenColabWarm: (Boolean) -> Unit = {},
    onAddAudioFolder: (Uri) -> Unit = {},
    onRemoveAudioFolder: (String) -> Unit = {},
    onRescanAudioLibrary: () -> Unit = {},
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit = {},
    onRestoreHiddenAudioTracks: () -> Int = { 0 },
    onExportLayoutBackupToUri: (Uri) -> Boolean = { false },
    onImportLayoutBackupFromUri: (Uri, Boolean) -> Result<String> = { _, _ -> Result.failure(UnsupportedOperationException()) },
    onRestoreQuickTipsAndBanners: () -> Unit = {},
    onOpenDebugLogs: () -> Unit = {},
    onDownloadLogsTxt: () -> Unit = {},
    customModels: List<ColabModelRecipe> = emptyList(),
    isVaultUnlocked: Boolean = false,
    hasCustomVaultPin: () -> Boolean = { false },
    onUnlockVaultWithPin: (String) -> Boolean = { false },
    onSetupVaultPinAndUnlock: (String) -> Boolean = { false },
    onChangeVaultPin: (String, String) -> Boolean = { _, _ -> false },
    onLockVault: () -> Unit = {},
    onSetTranscribeModel: (String) -> Unit = {},
    onSetTranslateModel: (String) -> Unit = {},
    onSetAllowCloudFallbackForLocalModels: (Boolean) -> Unit = {},
    onSetStrictUncensoredLocal: (Boolean) -> Unit = {},
    onResolveHuggingFaceModel: (String, ModelRole, (Result<ColabModelRecipe>) -> Unit) -> Unit = { _, _, cb ->
        cb(Result.failure(UnsupportedOperationException()))
    },
    onSaveCustomModelRecipe: (ColabModelRecipe, Boolean) -> Unit = { _, _ -> },
    onDeleteCustomModelRecipe: (String) -> Boolean = { false },
    onClearAllCustomModels: ((Boolean, String) -> Unit) -> Unit = { cb -> cb(true, "") },
    onClearCachedColabModels: ((Boolean, String) -> Unit) -> Unit = { cb -> cb(true, "") },
    onCheckAndUpdateModels: ((Boolean, String) -> Unit) -> Unit = { cb -> cb(true, "") },
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val uriHandler = LocalUriHandler.current
    val canDrawOverlays = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
        runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false)

    var searchQuery by remember { mutableStateOf("") }
    var expandedCategories by remember { mutableStateOf(emptySet<SettingsCategoryId>()) }
    var highlightColabCard by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    var showLanguagePicker by remember { mutableStateOf(false) }
    var showVaultPinUnlockDialog by remember { mutableStateOf(false) }
    var showVaultPinChangeDialog by remember { mutableStateOf(false) }
    var showAddCustomModelDialog by remember { mutableStateOf(false) }

    var manualCodeInput by remember { mutableStateOf("") }
    var cookiesStatusMsg by remember { mutableStateOf<String?>(null) }
    var audioFolderStatusMsg by remember { mutableStateOf<String?>(null) }
    var restoreTipsMsg by remember { mutableStateOf<String?>(null) }
    var restoreHiddenMsg by remember { mutableStateOf<String?>(null) }
    var layoutBackupStatusMsg by remember { mutableStateOf<String?>(null) }
    var pendingImportLayoutUri by remember { mutableStateOf<Uri?>(null) }
    var vaultStatusMsg by remember { mutableStateOf<String?>(null) }

    val exportLayoutLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) {
            val ok = onExportLayoutBackupToUri(uri)
            val msg = if (ok) "Exported library layout (.json)" else "Could not write layout backup file."
            layoutBackupStatusMsg = msg
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        }
    }
    val importLayoutLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            pendingImportLayoutUri = uri
        }
    }

    var geminiKeyInput by remember { mutableStateOf("") }
    var showGeminiKeyPlaintext by remember { mutableStateOf(false) }
    var isRefreshingModels by remember { mutableStateOf(false) }
    var geminiStatusMsg by remember { mutableStateOf<String?>(null) }
    var isModelMaintenanceBusy by remember { mutableStateOf(false) }
    var modelMaintenanceStatusMsg by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(audioScanStatus.isScanning, audioScanStatus.message) {
        if (!audioScanStatus.isScanning && !audioScanStatus.message.isNullOrBlank()) {
            audioFolderStatusMsg = null
        }
    }

    var tunnelUrlInput by remember(settings.customTunnelUrl) { mutableStateOf(settings.customTunnelUrl) }
    var tunnelTokenInput by remember(settings.customTunnelToken) { mutableStateOf(settings.customTunnelToken) }
    var customClientIdInput by remember(settings.customOauthClientId) { mutableStateOf(settings.customOauthClientId) }
    var customClientSecretInput by remember(settings.customOauthClientSecret) { mutableStateOf(settings.customOauthClientSecret) }
    var showCustomOauth by remember(settings.customOauthClientId) { mutableStateOf(settings.customOauthClientId.isNotBlank()) }

    val cookiesPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            val ok = onImportCookies(uri)
            cookiesStatusMsg = if (ok) "cookies.txt imported to app internal storage" else "Failed to read selected file"
        }
    }

    val audioFolderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            audioFolderStatusMsg = "Folder added — scanning audio files..."
            onAddAudioFolder(uri)
        }
    }

    val isSearching = searchQuery.isNotBlank()
    val visibleCategories = remember(searchQuery) {
        SettingsSearchCatalog.visibleCategories(searchQuery)
    }

    LaunchedEffect(initialTarget) {
        if (initialTarget == SettingsTarget.COLAB_AUTH) {
            searchQuery = ""
            expandedCategories = expandedCategories + SettingsCategoryId.API_AND_ENGINE
            highlightColabCard = true
            onConsumeTarget()
            // Wait one frame for LazyColumn items inside expanded API_AND_ENGINE to compose
            withFrameNanos {}
            val catIdx = visibleCategories.indexOf(SettingsCategoryId.API_AND_ENGINE)
            if (catIdx >= 0) {
                // Header + models card precede "colab_account"
                val colabLazyIdx = catIdx + 2
                listState.animateScrollToItem(colabLazyIdx)
            }
        }
    }

    LaunchedEffect(highlightColabCard) {
        if (highlightColabCard) {
            delay(1500L)
            highlightColabCard = false
        }
    }

    Scaffold(
        containerColor = SubcolabColors.Obsidian,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = SubcolabColors.Obsidian,
                    titleContentColor = SubcolabColors.TextPrimary,
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = SubcolabColors.TextPrimary,
                        )
                    }
                },
                title = { Text("Settings", fontWeight = FontWeight.Bold) },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            // Sticky top Search Bar
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                placeholder = {
                    Text(
                        text = "Search settings (API key, theme, resolution, seek, audio...)",
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                        tint = SubcolabColors.GpuCyan,
                    )
                },
                trailingIcon = {
                    if (isSearching) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Clear search",
                                tint = SubcolabColors.TextSecondary,
                            )
                        }
                    }
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = SubcolabColors.GpuCyan,
                    unfocusedBorderColor = SubcolabColors.BorderSubtle,
                    focusedContainerColor = SubcolabColors.SurfaceDark,
                    unfocusedContainerColor = SubcolabColors.SurfaceDark,
                    focusedTextColor = SubcolabColors.TextPrimary,
                    unfocusedTextColor = SubcolabColors.TextPrimary,
                ),
            )

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (visibleCategories.isEmpty()) {
                    item(key = "empty_search") {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = SubcolabColors.SurfaceDark),
                            border = BorderStroke(1.dp, SubcolabColors.BorderSubtle),
                            shape = RoundedCornerShape(18.dp),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "No settings match \"$searchQuery\"",
                                    color = SubcolabColors.TextPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp,
                                )
                                TextButton(onClick = { searchQuery = "" }) {
                                    Text("Clear search", color = SubcolabColors.GpuCyan)
                                }
                            }
                        }
                    }
                } else {
                    visibleCategories.forEach { category ->
                        val visibleKeys = SettingsSearchCatalog.visibleItemKeysForCategory(category, searchQuery)
                        val isExpanded = isSearching || (category in expandedCategories)
                        val toggleCategory: () -> Unit = {
                            if (!isSearching) {
                                expandedCategories = if (category in expandedCategories) {
                                    expandedCategories - category
                                } else {
                                    expandedCategories + category
                                }
                            }
                        }

                        when (category) {
                            SettingsCategoryId.GENERAL -> {
                                item(key = "cat_GENERAL") {
                                    CollapsibleSettingsCategoryCard(
                                        title = category.title,
                                        summary = buildString {
                                            append("Lang: ${settings.defaultSourceLang}")
                                            append(" • Auto-open player: ${if (settings.autoOpenPlayerOnReady) "ON" else "OFF"}")
                                        },
                                        icon = Icons.Default.Settings,
                                        accentColor = SubcolabColors.SagePrimary,
                                        expanded = isExpanded,
                                        onToggleExpand = toggleCategory,
                                    ) {
                                        GeneralSettingsSectionContent(
                                            settings = settings,
                                            visibleKeys = visibleKeys,
                                            restoreTipsMsg = restoreTipsMsg,
                                            onSelectDefaultLang = { lang ->
                                                onUpdateSettings { it.copy(defaultSourceLang = lang) }
                                            },
                                            onOpenLanguagePicker = { showLanguagePicker = true },
                                            onToggleAutoOpenPlayer = { enabled ->
                                                onUpdateSettings { it.copy(autoOpenPlayerOnReady = enabled) }
                                            },
                                            onRestoreTips = {
                                                onRestoreQuickTipsAndBanners()
                                                restoreTipsMsg = "Quick tips & dismissed banners restored."
                                            },
                                        )
                                    }
                                }
                            }

                            SettingsCategoryId.API_AND_ENGINE -> {
                                val engineShort = when (settings.processingEngine) {
                                    ProcessingEngine.AUTO_GEMINI_THEN_COLAB -> "Auto (Gemini -> Colab)"
                                    ProcessingEngine.GEMINI_ONLY -> "Gemini Only"
                                    ProcessingEngine.COLAB_ONLY -> "Colab Only"
                                }
                                item(key = "cat_API_AND_ENGINE") {
                                    SettingsCategoryHeaderOnlyCard(
                                        title = category.title,
                                        summary = buildString {
                                            append(if (settings.hasGeminiApiKey) "API Key saved" else "No Gemini key")
                                            append(" • $engineShort")
                                            append(" • ${if (authState.isSignedIn) "Colab signed in" else "Colab signed out"}")
                                        },
                                        icon = Icons.Default.AutoAwesome,
                                        accentColor = SubcolabColors.SubtitleYellow,
                                        expanded = isExpanded,
                                        onToggleExpand = toggleCategory,
                                    )
                                }
                                if (isExpanded) {
                                    val hasModelsItems = visibleKeys.any {
                                        it != "colab_account" && it != "custom_tunnel"
                                    }
                                    if (hasModelsItems) {
                                        item(key = "api_engine_models") {
                                            Card(
                                                colors = CardDefaults.cardColors(containerColor = SubcolabColors.SurfaceDark),
                                                border = BorderStroke(1.dp, SubcolabColors.SubtitleYellow.copy(alpha = 0.3f)),
                                                shape = RoundedCornerShape(16.dp),
                                            ) {
                                                Column(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(16.dp),
                                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                                ) {
                                                    ApiAndEngineModelsContent(
                                                        settings = settings,
                                                        customModels = customModels,
                                                        geminiRegistry = geminiRegistry,
                                                        visibleKeys = visibleKeys,
                                                        geminiKeyInput = geminiKeyInput,
                                                        onGeminiKeyInputChange = { geminiKeyInput = it },
                                                        showGeminiKeyPlaintext = showGeminiKeyPlaintext,
                                                        onToggleGeminiKeyPlaintext = { showGeminiKeyPlaintext = !showGeminiKeyPlaintext },
                                                        isRefreshingModels = isRefreshingModels,
                                                        geminiStatusMsg = geminiStatusMsg,
                                                        onPasteGeminiKey = {
                                                            clipboard.getText()?.text?.let { geminiKeyInput = it.trim() }
                                                        },
                                                        onSaveGeminiKey = { cleaned ->
                                                            onSaveGeminiApiKey(cleaned)
                                                            geminiKeyInput = ""
                                                            geminiStatusMsg = "API key encrypted & saved; syncing models..."
                                                        },
                                                        onClearGeminiKey = {
                                                            onClearGeminiApiKey()
                                                            geminiKeyInput = ""
                                                            geminiStatusMsg = "Encrypted API key removed."
                                                        },
                                                        onSetProcessingEngine = onSetProcessingEngine,
                                                        onSetSubtitleQualityMode = onSetSubtitleQualityMode,
                                                        onSetPreferColabOver10Min = onSetPreferColabOver10Min,
                                                        onSetPreferColabThresholdMin = onSetPreferColabThresholdMin,
                                                        onSetRaceWhenColabWarm = onSetRaceWhenColabWarm,
                                                        onRefreshModelsNow = {
                                                            isRefreshingModels = true
                                                            geminiStatusMsg = "Refreshing available Gemini models..."
                                                            onRefreshGeminiModelsNow { _, msg ->
                                                                isRefreshingModels = false
                                                                geminiStatusMsg = msg
                                                            }
                                                        },
                                                        onSetTranscribeModel = onSetTranscribeModel,
                                                        onSetTranslateModel = onSetTranslateModel,
                                                        onSetAllowCloudFallbackForLocalModels = onSetAllowCloudFallbackForLocalModels,
                                                        onSetStrictUncensoredLocal = onSetStrictUncensoredLocal,
                                                        onOpenAddCustomModel = { showAddCustomModelDialog = true },
                                                        onDeleteCustomModel = onDeleteCustomModelRecipe,
                                                        isModelMaintenanceBusy = isModelMaintenanceBusy,
                                                        modelMaintenanceStatusMsg = modelMaintenanceStatusMsg,
                                                        onClearCachedColabModels = {
                                                            isModelMaintenanceBusy = true
                                                            modelMaintenanceStatusMsg = "Clearing loaded Colab models & disk cache..."
                                                            onClearCachedColabModels { _, msg ->
                                                                isModelMaintenanceBusy = false
                                                                modelMaintenanceStatusMsg = msg
                                                            }
                                                        },
                                                        onClearAllCustomModels = {
                                                            onClearAllCustomModels { _, msg ->
                                                                modelMaintenanceStatusMsg = msg
                                                            }
                                                        },
                                                        onCheckAndUpdateModels = {
                                                            isModelMaintenanceBusy = true
                                                            modelMaintenanceStatusMsg = "Checking & updating models, metadata, and Colab packages..."
                                                            onCheckAndUpdateModels { _, msg ->
                                                                isModelMaintenanceBusy = false
                                                                modelMaintenanceStatusMsg = msg
                                                            }
                                                        },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    if ("colab_account" in visibleKeys) {
                                        item(key = "colab_account") {
                                            val highlightBorderColor by animateColorAsState(
                                                targetValue = if (highlightColabCard) {
                                                    SubcolabColors.SubtitleYellow
                                                } else {
                                                    SubcolabColors.GpuCyan.copy(alpha = 0.4f)
                                                },
                                                label = "colabCardHighlightBorder",
                                            )
                                            Card(
                                                colors = CardDefaults.cardColors(containerColor = SubcolabColors.SurfaceDark),
                                                border = BorderStroke(
                                                    width = if (highlightColabCard) 2.dp else 1.dp,
                                                    color = highlightBorderColor,
                                                ),
                                                shape = RoundedCornerShape(16.dp),
                                            ) {
                                                Column(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(16.dp),
                                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                                ) {
                                                    ColabAccountContent(
                                                        authState = authState,
                                                        manualCodeInput = manualCodeInput,
                                                        onManualCodeInputChange = { manualCodeInput = it },
                                                        showCustomOauth = showCustomOauth,
                                                        onToggleCustomOauth = { showCustomOauth = !showCustomOauth },
                                                        customClientIdInput = customClientIdInput,
                                                        customClientSecretInput = customClientSecretInput,
                                                        onSignInLoopback = onSignInLoopback,
                                                        onLaunchCopyPasteAuth = onLaunchCopyPasteAuth,
                                                        onCompleteCopyPasteAuth = onCompleteCopyPasteAuth,
                                                        onDismissCopyPasteAuth = onDismissCopyPasteAuth,
                                                        onSignOut = onSignOut,
                                                        onSetCustomOauthConfig = { id, secret ->
                                                            customClientIdInput = id
                                                            customClientSecretInput = secret
                                                            onSetCustomOauthConfig(id, secret)
                                                        },
                                                        onPasteManualAuthCode = {
                                                            clipboard.getText()?.text?.let { manualCodeInput = it.trim() }
                                                        },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    if ("custom_tunnel" in visibleKeys) {
                                        item(key = "custom_tunnel") {
                                            Card(
                                                colors = CardDefaults.cardColors(containerColor = SubcolabColors.SurfaceDark),
                                                border = BorderStroke(1.dp, SubcolabColors.BorderSubtle),
                                                shape = RoundedCornerShape(16.dp),
                                            ) {
                                                Column(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(16.dp),
                                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                                ) {
                                                    CustomTunnelContent(
                                                        settings = settings,
                                                        tunnelUrlInput = tunnelUrlInput,
                                                        tunnelTokenInput = tunnelTokenInput,
                                                        onSetUseCustomTunnel = onSetUseCustomTunnel,
                                                        onSetCustomTunnelConfig = { url, token ->
                                                            tunnelUrlInput = url
                                                            tunnelTokenInput = token
                                                            onSetCustomTunnelConfig(url, token)
                                                        },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            SettingsCategoryId.DISPLAY_AND_SUBTITLES -> {
                                item(key = "cat_DISPLAY_AND_SUBTITLES") {
                                    val floatingLabel = if (settings.floatingMusicBarEnabled) {
                                        "Bar ${(settings.floatingBarOpacity.coerceIn(0.25f, 1.0f) * 100f).toInt()}%"
                                    } else {
                                        "Bar OFF"
                                    }
                                    CollapsibleSettingsCategoryCard(
                                        title = category.title,
                                        summary = "${settings.themeMode.label} • ${settings.uiStyle.label} • Sub ${settings.subtitleFontSize}px • Seek ${settings.playerSeekStepSec}s • $floatingLabel",
                                        icon = Icons.Default.Palette,
                                        accentColor = SubcolabColors.GpuCyan,
                                        expanded = isExpanded,
                                        onToggleExpand = toggleCategory,
                                    ) {
                                        DisplayAndSubtitlesSectionContent(
                                            settings = settings,
                                            canDrawOverlays = canDrawOverlays,
                                            visibleKeys = visibleKeys,
                                            onSetThemeMode = onSetThemeMode,
                                            onSetUiStyle = onSetUiStyle,
                                            onSetSubtitleFontSize = onSetSubtitleFontSize,
                                            onSetFloatingBarOpacity = onSetFloatingBarOpacity,
                                            onUpdateSettings = onUpdateSettings,
                                            onOpenOverlayPermissionSettings = {
                                                runCatching {
                                                    val intent = Intent(
                                                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                                        Uri.parse("package:${context.packageName}"),
                                                    ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                                                    context.startActivity(intent)
                                                }
                                            },
                                        )
                                    }
                                }
                            }

                            SettingsCategoryId.VIDEO_AND_TRANSLATION -> {
                                item(key = "cat_VIDEO_AND_TRANSLATION") {
                                    CollapsibleSettingsCategoryCard(
                                        title = category.title,
                                        summary = "${settings.defaultVideoMaxHeight}p • CleanAudio ${if (settings.cleanAudio) "ON" else "OFF"} • Beam ${if (settings.defaultHighPrecisionBeam) "8" else "5"} • Cookies ${if (settings.hasCookiesFile) "ON" else "OFF"}",
                                        icon = Icons.Default.Videocam,
                                        accentColor = SubcolabColors.SkyAccent,
                                        expanded = isExpanded,
                                        onToggleExpand = toggleCategory,
                                    ) {
                                        VideoAndTranslationSectionContent(
                                            settings = settings,
                                            customModels = customModels,
                                            visibleKeys = visibleKeys,
                                            cookiesStatusMsg = cookiesStatusMsg,
                                            onSetCleanAudio = onSetCleanAudio,
                                            onUpdateSettings = onUpdateSettings,
                                            onPickCookies = { cookiesPicker.launch(arrayOf("text/plain", "*/*")) },
                                            onClearCookies = {
                                                onClearCookies()
                                                cookiesStatusMsg = "Removed cookies.txt"
                                            },
                                        )
                                    }
                                }
                            }

                            SettingsCategoryId.DOWNLOADS -> {
                                item(key = "cat_DOWNLOADS") {
                                    CollapsibleSettingsCategoryCard(
                                        title = category.title,
                                        summary = "Turbo ${if (settings.turboMultiStreamEnabled) "${settings.resolvedNonYoutubeStreamCount}x (Non-YT)" else "OFF"} • Auto-Resume ${if (settings.autoResumeEnabled) "ON" else "OFF"}",
                                        icon = Icons.Default.Download,
                                        accentColor = SubcolabColors.GpuCyan,
                                        expanded = isExpanded,
                                        onToggleExpand = toggleCategory,
                                    ) {
                                        DownloadsSectionContent(
                                            settings = settings,
                                            visibleKeys = visibleKeys,
                                            onUpdateSettings = onUpdateSettings,
                                        )
                                    }
                                }
                            }

                            SettingsCategoryId.AUDIO_AND_LIBRARY -> {
                                item(key = "cat_AUDIO_AND_LIBRARY") {
                                    CollapsibleSettingsCategoryCard(
                                        title = category.title,
                                        summary = "${settings.audioQualityPreference.label} • ${settings.customAudioFolders.size + 1} folders • Podcast resume ${if (settings.podcastAutoResumeEnabled) "ON" else "OFF"}",
                                        icon = Icons.Default.LibraryMusic,
                                        accentColor = SubcolabColors.SagePrimary,
                                        expanded = isExpanded,
                                        onToggleExpand = toggleCategory,
                                    ) {
                                        AudioAndLibrarySectionContent(
                                            settings = settings,
                                            audioScanStatus = audioScanStatus,
                                            audioFolderStatusMsg = audioFolderStatusMsg,
                                            hiddenAudioCount = hiddenAudioCount,
                                            restoreHiddenMsg = restoreHiddenMsg,
                                            visibleKeys = visibleKeys,
                                            onSetAudioQualityPreference = onSetAudioQualityPreference,
                                            onAddFolderClick = { audioFolderPicker.launch(null) },
                                            onRemoveAudioFolder = { uriStr, name ->
                                                onRemoveAudioFolder(uriStr)
                                                audioFolderStatusMsg = "Removed $name"
                                            },
                                            onRescanAudioLibrary = {
                                                audioFolderStatusMsg = null
                                                onRescanAudioLibrary()
                                            },
                                            onTogglePodcastResume = { enabled ->
                                                onUpdateSettings { it.copy(podcastAutoResumeEnabled = enabled) }
                                            },
                                            onRestoreHiddenTracks = {
                                                val count = onRestoreHiddenAudioTracks()
                                                restoreHiddenMsg = if (count > 0) {
                                                    "Restored hidden track entries — rescanning library..."
                                                } else {
                                                    "No hidden tracks found."
                                                }
                                            },
                                            layoutBackupStatusMsg = layoutBackupStatusMsg,
                                            onExportLayoutClick = {
                                                exportLayoutLauncher.launch("subcolab_layout_backup.json")
                                            },
                                            onImportLayoutClick = {
                                                importLayoutLauncher.launch(arrayOf("application/json", "text/plain"))
                                            },
                                        )
                                    }
                                }
                            }

                            SettingsCategoryId.HIDDEN_VAULT -> {
                                item(key = "cat_HIDDEN_VAULT") {
                                    val hasPin = hasCustomVaultPin()
                                    CollapsibleSettingsCategoryCard(
                                        title = category.title,
                                        summary = buildString {
                                            append(if (isVaultUnlocked) "Unlocked" else "Locked")
                                            append(" • ")
                                            append(if (hasPin) "Custom PIN set" else "No custom PIN set")
                                        },
                                        icon = if (isVaultUnlocked) Icons.Default.LockOpen else Icons.Default.Lock,
                                        accentColor = if (isVaultUnlocked) SubcolabColors.SubtitleYellow else SubcolabColors.GpuCyan,
                                        expanded = isExpanded,
                                        onToggleExpand = toggleCategory,
                                    ) {
                                        HiddenVideoVaultSectionContent(
                                            isVaultUnlocked = isVaultUnlocked,
                                            hasCustomPin = hasPin,
                                            vaultStatusMsg = vaultStatusMsg,
                                            visibleKeys = visibleKeys,
                                            onToggleShowHiddenVideos = { wantUnlocked ->
                                                if (wantUnlocked) {
                                                    showVaultPinUnlockDialog = true
                                                } else {
                                                    onLockVault()
                                                    vaultStatusMsg = "Hidden Video Vault locked."
                                                }
                                            },
                                            onOpenChangePin = { showVaultPinChangeDialog = true },
                                        )
                                    }
                                }
                            }

                            SettingsCategoryId.LOGS_AND_DIAGNOSTICS -> {
                                item(key = "cat_LOGS_AND_DIAGNOSTICS") {
                                    val hasCrash = !lastCrashText.isNullOrBlank()
                                    CollapsibleSettingsCategoryCard(
                                        title = category.title,
                                        summary = if (hasCrash) "Crash log captured — tap to view or download .txt" else "Inspect Colab, yt-dlp, and libmpv logs",
                                        icon = Icons.Default.BugReport,
                                        accentColor = if (hasCrash) SubcolabColors.DangerRed else SubcolabColors.GpuCyan,
                                        borderOverride = if (hasCrash) SubcolabColors.DangerRed.copy(alpha = 0.6f) else null,
                                        expanded = isExpanded,
                                        onToggleExpand = toggleCategory,
                                    ) {
                                        LogsAndDiagnosticsSectionContent(
                                            lastCrashText = lastCrashText,
                                            onOpenDebugLogs = onOpenDebugLogs,
                                            onDownloadLogsTxt = onDownloadLogsTxt,
                                        )
                                    }
                                }
                            }

                            SettingsCategoryId.ABOUT -> {
                                item(key = "cat_ABOUT") {
                                    CollapsibleSettingsCategoryCard(
                                        title = category.title,
                                        summary = "SUBCOLAB v2.0 • Created by 22-db-22 • Open-source licenses",
                                        icon = Icons.Default.Info,
                                        accentColor = SubcolabColors.SagePrimary,
                                        borderOverride = SubcolabColors.WarmBorder,
                                        containerColorOverride = SubcolabColors.CardSurface,
                                        expanded = isExpanded,
                                        onToggleExpand = toggleCategory,
                                    ) {
                                        AboutSectionContent(
                                            onOpenGitHub = {
                                                runCatching {
                                                    uriHandler.openUri("https://github.com/22-db-22/SUBCOLAB")
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                item(key = "bottom_spacer") {
                    Spacer(modifier = Modifier.height(24.dp))
                }
            }
        }
    }

    if (showLanguagePicker) {
        SettingsLanguagePickerDialog(
            onSelect = { code ->
                onUpdateSettings { it.copy(defaultSourceLang = code.ifBlank { "auto" }) }
                showLanguagePicker = false
            },
            onDismiss = { showLanguagePicker = false },
        )
    }

    pendingImportLayoutUri?.let { importUri ->
        AlertDialog(
            onDismissRequest = { pendingImportLayoutUri = null },
            containerColor = SubcolabColors.SurfaceDark,
            titleContentColor = SubcolabColors.TextPrimary,
            textContentColor = SubcolabColors.TextSecondary,
            title = { Text("Import Library Layout", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Merge keeps your existing folders, podcast links, and resume progress while adding entries from the backup. " +
                        "Replace overwrites only layout metadata (never deletes media files or API keys).",
                    fontSize = 12.5.sp,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingImportLayoutUri = null
                        val res = onImportLayoutBackupFromUri(importUri, false)
                        val msg = res.getOrElse { it.message ?: "Could not import backup." }
                        layoutBackupStatusMsg = msg
                        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SubcolabColors.SagePrimary,
                        contentColor = Color.White,
                    ),
                ) {
                    Text("Merge (Safe)")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = {
                            pendingImportLayoutUri = null
                            val res = onImportLayoutBackupFromUri(importUri, true)
                            val msg = res.getOrElse { it.message ?: "Could not import backup." }
                            layoutBackupStatusMsg = msg
                            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                        },
                    ) {
                        Text("Replace", color = SubcolabColors.DangerRed)
                    }
                    TextButton(onClick = { pendingImportLayoutUri = null }) {
                        Text("Cancel", color = SubcolabColors.TextSecondary)
                    }
                }
            },
        )
    }

    if (showVaultPinUnlockDialog) {
        VaultPinUnlockOrSetupDialog(
            hasCustomPin = hasCustomVaultPin(),
            onUnlockWithPin = { pin ->
                val ok = onUnlockVaultWithPin(pin)
                if (ok) {
                    vaultStatusMsg = "Hidden Video Vault unlocked in Videos tab."
                    showVaultPinUnlockDialog = false
                }
                ok
            },
            onSetupPinAndUnlock = { newPin ->
                val ok = onSetupVaultPinAndUnlock(newPin)
                if (ok) {
                    vaultStatusMsg = "Hidden Vault PIN saved & unlocked."
                    showVaultPinUnlockDialog = false
                }
                ok
            },
            onDismiss = { showVaultPinUnlockDialog = false },
        )
    }

    if (showVaultPinChangeDialog) {
        VaultPinChangeDialog(
            hasCustomPin = hasCustomVaultPin(),
            onSetupNewPin = { newPin ->
                val ok = onSetupVaultPinAndUnlock(newPin)
                if (ok) {
                    vaultStatusMsg = "Hidden Vault PIN created."
                    showVaultPinChangeDialog = false
                }
                ok
            },
            onChangeExistingPin = { currentOrMaster, newPin ->
                val ok = onChangeVaultPin(currentOrMaster, newPin)
                if (ok) {
                    vaultStatusMsg = "Hidden Vault PIN updated."
                    showVaultPinChangeDialog = false
                }
                ok
            },
            onDismiss = { showVaultPinChangeDialog = false },
        )
    }

    if (showAddCustomModelDialog) {
        AddCustomHuggingFaceModelDialog(
            onResolveHuggingFaceModel = onResolveHuggingFaceModel,
            onSaveRecipe = { recipe, setAsDefault ->
                onSaveCustomModelRecipe(recipe, setAsDefault)
                showAddCustomModelDialog = false
            },
            onDismiss = { showAddCustomModelDialog = false },
        )
    }
}

@Composable
private fun CollapsibleSettingsCategoryCard(
    title: String,
    summary: String,
    icon: ImageVector,
    accentColor: Color,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    borderOverride: Color? = null,
    containerColorOverride: Color? = null,
    content: @Composable () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = containerColorOverride ?: SubcolabColors.SurfaceDark,
        ),
        border = BorderStroke(
            width = 1.dp,
            color = borderOverride ?: if (expanded) accentColor.copy(alpha = 0.5f) else SubcolabColors.BorderSubtle,
        ),
        shape = RoundedCornerShape(18.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpand)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    color = accentColor.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.size(36.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = SubcolabColors.TextPrimary,
                    )
                    Text(
                        text = summary,
                        color = SubcolabColors.TextSecondary,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (expanded) "Collapse" else "Expand",
                    tint = SubcolabColors.TextSecondary,
                )
            }

            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    HorizontalDivider(color = SubcolabColors.BorderSubtle.copy(alpha = 0.5f))
                    content()
                }
            }
        }
    }
}

@Composable
private fun SettingsCategoryHeaderOnlyCard(
    title: String,
    summary: String,
    icon: ImageVector,
    accentColor: Color,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = SubcolabColors.SurfaceDark),
        border = BorderStroke(
            width = 1.dp,
            color = if (expanded) accentColor.copy(alpha = 0.5f) else SubcolabColors.BorderSubtle,
        ),
        shape = RoundedCornerShape(18.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggleExpand)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                color = accentColor.copy(alpha = 0.14f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.size(36.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = SubcolabColors.TextPrimary,
                )
                Text(
                    text = summary,
                    color = SubcolabColors.TextSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = if (expanded) "Collapse" else "Expand",
                tint = SubcolabColors.TextSecondary,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GeneralSettingsSectionContent(
    settings: AppSettings,
    visibleKeys: Set<String>,
    restoreTipsMsg: String?,
    onSelectDefaultLang: (String) -> Unit,
    onOpenLanguagePicker: () -> Unit,
    onToggleAutoOpenPlayer: (Boolean) -> Unit,
    onRestoreTips: () -> Unit,
) {
    if ("default_language" in visibleKeys) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Default Spoken Source Language",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = SubcolabColors.TextPrimary,
                    )
                    Text(
                        text = "Default is auto. Used for new links & Share overlay when not overridden.",
                        color = SubcolabColors.TextSecondary,
                        fontSize = 11.sp,
                    )
                }
                TextButton(onClick = onOpenLanguagePicker) {
                    Text("All ~99", color = SubcolabColors.GpuCyan, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                WhisperLanguages.quickChips.forEach { lang ->
                    val selected = settings.defaultSourceLang.equals(lang.code, ignoreCase = true)
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectDefaultLang(lang.code) },
                        label = {
                            Text(
                                text = if (lang.code == "auto") "auto (Default)" else "${lang.code} • ${lang.name}",
                                fontSize = 12.sp,
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = SubcolabColors.SubtitleYellowDark,
                            selectedLabelColor = SubcolabColors.SubtitleYellow,
                            containerColor = SubcolabColors.SurfaceElevated,
                            labelColor = SubcolabColors.TextPrimary,
                        ),
                    )
                }
                if (WhisperLanguages.quickChips.none { it.code.equals(settings.defaultSourceLang, ignoreCase = true) }) {
                    FilterChip(
                        selected = true,
                        onClick = onOpenLanguagePicker,
                        label = { Text("Selected: ${settings.defaultSourceLang}", fontSize = 12.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = SubcolabColors.GpuCyanDark,
                            selectedLabelColor = SubcolabColors.GpuCyan,
                        ),
                    )
                }
            }
        }
    }

    if ("auto_open_player" in visibleKeys) {
        SettingsToggleRow(
            title = "Auto-Open Player When Watch Now Ready",
            subtitle = "Default ON. Automatically launches PlayerScreen once initial translated cues arrive.",
            checked = settings.autoOpenPlayerOnReady,
            activeTrackColor = SubcolabColors.SagePrimary,
            onCheckedChange = onToggleAutoOpenPlayer,
        )
    }

    if ("restore_tips" in visibleKeys) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "Quick Tips & Dismissed Banners",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = SubcolabColors.TextPrimary,
            )
            Text(
                text = if (settings.quickTipsDismissed) {
                    "Quick Tips are currently hidden. Tap below to bring back tips & banners on the home screen."
                } else {
                    "Quick Tips are visible on the General tab. Tap to also clear any dismissed job banners."
                },
                color = SubcolabColors.TextSecondary,
                fontSize = 11.sp,
            )
            restoreTipsMsg?.let { msg ->
                Text(text = msg, color = SubcolabColors.SuccessGreen, fontSize = 11.sp)
            }
            OutlinedButton(
                onClick = onRestoreTips,
                border = BorderStroke(1.dp, SubcolabColors.SkyAccent.copy(alpha = 0.7f)),
            ) {
                Text("Restore Quick Tips & Banners", color = SubcolabColors.SkyTextStrong, fontSize = 12.sp)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ApiAndEngineModelsContent(
    settings: AppSettings,
    customModels: List<ColabModelRecipe>,
    geminiRegistry: GeminiRegistryCache,
    visibleKeys: Set<String>,
    geminiKeyInput: String,
    onGeminiKeyInputChange: (String) -> Unit,
    showGeminiKeyPlaintext: Boolean,
    onToggleGeminiKeyPlaintext: () -> Unit,
    isRefreshingModels: Boolean,
    geminiStatusMsg: String?,
    onPasteGeminiKey: () -> Unit,
    onSaveGeminiKey: (String) -> Unit,
    onClearGeminiKey: () -> Unit,
    onSetProcessingEngine: (ProcessingEngine) -> Unit,
    onSetSubtitleQualityMode: (SubtitleQualityMode) -> Unit,
    onSetPreferColabOver10Min: (Boolean) -> Unit,
    onSetPreferColabThresholdMin: (Int) -> Unit,
    onSetRaceWhenColabWarm: (Boolean) -> Unit,
    onRefreshModelsNow: () -> Unit,
    onSetTranscribeModel: (String) -> Unit,
    onSetTranslateModel: (String) -> Unit,
    onSetAllowCloudFallbackForLocalModels: (Boolean) -> Unit,
    onSetStrictUncensoredLocal: (Boolean) -> Unit,
    onOpenAddCustomModel: () -> Unit,
    onDeleteCustomModel: (String) -> Boolean,
    isModelMaintenanceBusy: Boolean = false,
    modelMaintenanceStatusMsg: String? = null,
    onClearCachedColabModels: () -> Unit = {},
    onClearAllCustomModels: () -> Unit = {},
    onCheckAndUpdateModels: () -> Unit = {},
) {
    if ("gemini_api_key" in visibleKeys) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Default.Key, contentDescription = null, tint = SubcolabColors.SubtitleYellow, modifier = Modifier.size(16.dp))
                Text(
                    text = "Google AI Studio Gemini API Key",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = SubcolabColors.TextPrimary,
                )
            }
            Text(
                text = if (settings.hasGeminiApiKey) {
                    "Encrypted Google AI Studio key saved locally inside private app storage."
                } else {
                    "Add a free Google AI Studio key for fast instant subtitles & 3-line lyrics."
                },
                color = if (settings.hasGeminiApiKey) SubcolabColors.SuccessGreen else SubcolabColors.TextSecondary,
                fontSize = 11.sp,
            )
            Surface(
                color = SubcolabColors.SkyContainer,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, SubcolabColors.SkyAccent.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "Privacy Notice: Google AI Studio Free-Tier requests may be logged by Google to improve their products, whereas Colab Whisper runs privately on your own Colab session.",
                    color = SubcolabColors.TextPrimary,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                )
            }
            OutlinedTextField(
                value = geminiKeyInput,
                onValueChange = onGeminiKeyInputChange,
                modifier = Modifier.fillMaxWidth(),
                label = {
                    Text(
                        text = if (settings.hasGeminiApiKey) "Replace Google AI Studio API Key" else "Google AI Studio API Key",
                        fontSize = 12.sp,
                    )
                },
                placeholder = { Text("AIza...", fontSize = 12.sp) },
                singleLine = true,
                visualTransformation = if (showGeminiKeyPlaintext) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onToggleGeminiKeyPlaintext) {
                            Icon(
                                imageVector = if (showGeminiKeyPlaintext) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = "Toggle key visibility",
                                tint = SubcolabColors.TextSecondary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        IconButton(onClick = onPasteGeminiKey) {
                            Icon(
                                imageVector = Icons.Default.ContentPaste,
                                contentDescription = "Paste API Key",
                                tint = SubcolabColors.GpuCyan,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = SubcolabColors.SubtitleYellow,
                    unfocusedBorderColor = SubcolabColors.BorderSubtle,
                    focusedTextColor = SubcolabColors.TextPrimary,
                    unfocusedTextColor = SubcolabColors.TextPrimary,
                ),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        val cleaned = geminiKeyInput.trim()
                        if (cleaned.isNotEmpty()) onSaveGeminiKey(cleaned)
                    },
                    enabled = geminiKeyInput.trim().isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SubcolabColors.SagePrimary,
                        contentColor = Color.White,
                    ),
                ) {
                    Text("Save Key", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
                if (settings.hasGeminiApiKey) {
                    OutlinedButton(
                        onClick = onClearGeminiKey,
                        border = BorderStroke(1.dp, SubcolabColors.DangerRed.copy(alpha = 0.6f)),
                    ) {
                        Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = SubcolabColors.DangerRed, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Clear Key", color = SubcolabColors.DangerRed, fontSize = 12.sp)
                    }
                }
            }
        }
    }

    if ("processing_engine" in visibleKeys) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "Processing Engine",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = SubcolabColors.TextPrimary,
            )
            ProcessingEngine.entries.forEach { engine ->
                val selected = settings.processingEngine == engine
                Surface(
                    onClick = { onSetProcessingEngine(engine) },
                    color = if (selected) SubcolabColors.SagePrimary.copy(alpha = 0.16f) else SubcolabColors.SurfaceElevated,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(
                        1.dp,
                        if (selected) SubcolabColors.SagePrimary.copy(alpha = 0.8f) else SubcolabColors.BorderSubtle.copy(alpha = 0.5f),
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = engine.label,
                            color = if (selected) SubcolabColors.SagePrimary else SubcolabColors.TextPrimary,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                            fontSize = 13.sp,
                        )
                        Text(
                            text = engine.description,
                            color = SubcolabColors.TextSecondary,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                        )
                    }
                }
            }
        }
    }

    if ("quality_mode" in visibleKeys) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "Subtitle & Lyrics Quality Mode",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = SubcolabColors.TextPrimary,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SubtitleQualityMode.entries.forEach { mode ->
                    val selected = settings.subtitleQualityMode == mode
                    FilterChip(
                        selected = selected,
                        onClick = { onSetSubtitleQualityMode(mode) },
                        label = {
                            Text(
                                text = mode.label,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 12.sp,
                            )
                        },
                        modifier = Modifier.weight(1f),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = SubcolabColors.GpuCyanDark,
                            selectedLabelColor = SubcolabColors.GpuCyan,
                            containerColor = SubcolabColors.SurfaceElevated,
                            labelColor = SubcolabColors.TextPrimary,
                        ),
                    )
                }
            }
            Text(
                text = settings.subtitleQualityMode.description,
                color = SubcolabColors.TextSecondary,
                fontSize = 11.sp,
            )
        }
    }

    if ("prefer_colab_10min" in visibleKeys) {
        val currentThresholdMin = settings.resolvedPreferColabThresholdMin
        var thresholdInput by remember(currentThresholdMin) {
            mutableStateOf(currentThresholdMin.toString())
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingsToggleRow(
                title = "Prefer Colab for Videos > $currentThresholdMin min",
                subtitle = "Default OFF. Routes videos longer than $currentThresholdMin minutes directly to Colab Whisper instead of chunked Gemini calls.",
                checked = settings.preferColabOver10Min,
                activeTrackColor = SubcolabColors.GpuCyan,
                onCheckedChange = onSetPreferColabOver10Min,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = thresholdInput,
                    onValueChange = { raw ->
                        val digitsOnly = raw.filter { it.isDigit() }.take(4)
                        thresholdInput = digitsOnly
                        val parsed = digitsOnly.toIntOrNull()
                        if (parsed != null && parsed >= 1) {
                            onSetPreferColabThresholdMin(parsed.coerceIn(1, 1440))
                        }
                    },
                    label = { Text("Minutes", fontSize = 11.sp) },
                    placeholder = { Text("10", fontSize = 12.sp) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.width(108.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = SubcolabColors.GpuCyan,
                        unfocusedBorderColor = SubcolabColors.BorderSubtle,
                        focusedTextColor = SubcolabColors.TextPrimary,
                        unfocusedTextColor = SubcolabColors.TextPrimary,
                    ),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Colab Duration Threshold (min)",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = SubcolabColors.TextPrimary,
                    )
                    Text(
                        text = "Default 10 min (1–1440 min). Active when toggle above is ON.",
                        fontSize = 11.sp,
                        color = SubcolabColors.TextSecondary,
                    )
                }
            }
        }
    }

    if ("race_colab_warm" in visibleKeys) {
        SettingsToggleRow(
            title = "Race When Colab Warm (Experimental)",
            subtitle = "Default OFF. Runs Gemini & already-warm Colab in parallel and takes whichever finishes first.",
            checked = settings.raceWhenColabWarm,
            activeTrackColor = SubcolabColors.SubtitleYellow,
            onCheckedChange = onSetRaceWhenColabWarm,
        )
    }

    if ("gemini_catalog" in visibleKeys) {
        val nowMs = System.currentTimeMillis()
        val liteCount = geminiRegistry.models.count { it.tier == GeminiModelTier.FLASH_LITE }
        val flashCount = geminiRegistry.models.count { it.tier == GeminiModelTier.FLASH }
        val normalCount = geminiRegistry.models.count { it.tier == GeminiModelTier.NORMAL }
        val activeCooldowns = geminiRegistry.cooldowns.filterValues { it.expiresAtMs > nowMs }
        val syncLabel = if (geminiRegistry.lastSyncMs > 0L) {
            runCatching {
                SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(geminiRegistry.lastSyncMs))
            }.getOrDefault("Synced")
        } else {
            "Using cold-start catalog (auto-syncs weekly)"
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "Gemini Model Catalog (Auto-syncs every 7 days)",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = SubcolabColors.TextPrimary,
            )
            Text(
                text = "Flash-Lite: $liteCount • Flash: $flashCount • Pro/Normal: $normalCount • Last sync: $syncLabel",
                color = SubcolabColors.GpuCyan,
                fontSize = 11.sp,
            )
            if (activeCooldowns.isNotEmpty()) {
                Text(
                    text = "Cooldown active (${activeCooldowns.size}): ${activeCooldowns.keys.take(3).joinToString(", ")}",
                    color = SubcolabColors.SubtitleYellow,
                    fontSize = 11.sp,
                )
            }
            geminiStatusMsg?.let { msg ->
                Text(text = msg, color = SubcolabColors.SuccessGreen, fontSize = 11.sp)
            }
            OutlinedButton(
                enabled = !isRefreshingModels && settings.hasGeminiApiKey,
                onClick = onRefreshModelsNow,
                border = BorderStroke(1.dp, SubcolabColors.GpuCyan.copy(alpha = 0.65f)),
            ) {
                if (isRefreshingModels) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), color = SubcolabColors.GpuCyan, strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Default.Refresh, contentDescription = null, tint = SubcolabColors.GpuCyan, modifier = Modifier.size(16.dp))
                }
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (isRefreshingModels) "Refreshing..." else "Refresh Models Now",
                    color = SubcolabColors.GpuCyan,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }

    val allTranscribeModels = remember(customModels, settings.whisperJavUnlocked, settings.whisperJavVersion) {
        AiModelCatalog.transcribeModels(
            customModels,
            includeWhisperJav = settings.whisperJavUnlocked,
            whisperJavVersion = settings.whisperJavVersion,
        )
    }
    val allTranslateModels = remember(customModels) { AiModelCatalog.translateModels(customModels) }
    val activeAsrId = AiModelCatalog.normalizeAsrModelId(
        settings.transcribeModelId,
        customModels,
        includeWhisperJav = settings.whisperJavUnlocked,
    )
    val activeAsrRecipe = AiModelCatalog.findRecipe(
        activeAsrId,
        customModels,
        includeWhisperJav = settings.whisperJavUnlocked,
        whisperJavVersion = settings.whisperJavVersion,
    )
    val activeTransId = AiModelCatalog.normalizeTranslateModelId(settings.translateModelId, customModels)
    val effectiveTransId = AiModelCatalog.resolveEffectiveTranslateModelId(activeAsrId, activeTransId, customModels)
    val effectiveTransRecipe = AiModelCatalog.findRecipe(effectiveTransId, customModels)

    if ("transcribe_model" in visibleKeys) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Transcribe (ASR) Model",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = SubcolabColors.TextPrimary,
            )
            Text(
                text = "Select speech-to-text engine. Uncensored local models keep audio & text inside your Colab T4 session.",
                color = SubcolabColors.TextSecondary,
                fontSize = 11.sp,
            )
            allTranscribeModels.forEach { recipe ->
                val selected = activeAsrId.equals(recipe.id, ignoreCase = true)
                val deletable = AiModelCatalog.canDeleteCustomModel(recipe.id, customModels)
                ModelRecipeSelectionCard(
                    recipe = recipe,
                    selected = selected,
                    deletable = deletable,
                    autoPairedNote = null,
                    onClick = { onSetTranscribeModel(recipe.id) },
                    onDelete = { onDeleteCustomModel(recipe.id) },
                )
            }
        }
    }

    if (AiModelCatalog.hasCustomTranslateModels(customModels) && "translate_model" in visibleKeys) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Translate Model",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = SubcolabColors.TextPrimary,
            )
            val pairingNotice = if (activeAsrRecipe?.asrOnlyRequiresTranslator == true &&
                activeTransId == AiModelCatalog.BUILT_IN_TRANSLATE_ID
            ) {
                "Auto-paired for ${activeAsrRecipe.displayName}: ${effectiveTransRecipe?.displayName ?: effectiveTransId}"
            } else {
                "Pairs with your Transcribe model (or select Hybrid: Local ASR + Gemini Translate)."
            }
            Text(
                text = pairingNotice,
                color = if (activeAsrRecipe?.asrOnlyRequiresTranslator == true) SubcolabColors.GpuCyan else SubcolabColors.TextSecondary,
                fontSize = 11.sp,
            )
            allTranslateModels.forEach { recipe ->
                val selected = activeTransId.equals(recipe.id, ignoreCase = true)
                val deletable = AiModelCatalog.canDeleteCustomModel(recipe.id, customModels)
                val autoNote = if (recipe.id == AiModelCatalog.BUILT_IN_TRANSLATE_ID &&
                    activeAsrRecipe?.asrOnlyRequiresTranslator == true
                ) {
                    "Auto-selects ${effectiveTransRecipe?.displayName ?: effectiveTransId}"
                } else null
                ModelRecipeSelectionCard(
                    recipe = recipe,
                    selected = selected,
                    deletable = deletable,
                    autoPairedNote = autoNote,
                    onClick = { onSetTranslateModel(recipe.id) },
                    onDelete = { onDeleteCustomModel(recipe.id) },
                )
            }
        }
    }

    if ("uncensored_routing" in visibleKeys) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Default.Shield, contentDescription = null, tint = SubcolabColors.SuccessGreen, modifier = Modifier.size(16.dp))
                Text(
                    text = "Uncensored Local & Fallback Policy",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = SubcolabColors.TextPrimary,
                )
            }
            SettingsToggleRow(
                title = "Allow cloud fallback for uncensored local models",
                subtitle = "Default OFF. Strictly blocks Gemini API & Google Translate GTX whenever an Uncensored Local Transcribe + Translate pair is active.",
                checked = settings.allowCloudFallbackForLocalModels,
                activeTrackColor = SubcolabColors.SubtitleYellow,
                onCheckedChange = onSetAllowCloudFallbackForLocalModels,
            )
            SettingsToggleRow(
                title = "Force Strict Local Mode (Faster-Whisper Included)",
                subtitle = "Keeps default Faster-Whisper Large v3 purely on Colab T4 without Gemini pre-routing.",
                checked = settings.strictUncensoredLocal,
                activeTrackColor = SubcolabColors.SuccessGreen,
                onCheckedChange = onSetStrictUncensoredLocal,
            )
        }
    }

    if ("add_custom_hf_model" in visibleKeys) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Custom Models, Cache & Updates (${customModels.size} saved)",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = SubcolabColors.TextPrimary,
            )
            Text(
                text = "Add any Hugging Face or GitHub ASR/translator repo URL. You can also update saved models & Colab ML libraries or wipe previously loaded Colab model caches.",
                color = SubcolabColors.TextSecondary,
                fontSize = 11.sp,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onOpenAddCustomModel,
                    enabled = !isModelMaintenanceBusy,
                    border = BorderStroke(1.dp, SubcolabColors.GpuCyan.copy(alpha = 0.75f)),
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, tint = SubcolabColors.GpuCyan, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Add Custom Model", color = SubcolabColors.GpuCyan, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = onCheckAndUpdateModels,
                    enabled = !isModelMaintenanceBusy,
                    border = BorderStroke(1.dp, SubcolabColors.SagePrimary.copy(alpha = 0.8f)),
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, tint = SubcolabColors.SagePrimary, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = if (isModelMaintenanceBusy) "Updating..." else "Update Models & Runtime",
                        color = SubcolabColors.SagePrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp,
                    )
                }
                OutlinedButton(
                    onClick = onClearCachedColabModels,
                    enabled = !isModelMaintenanceBusy,
                    border = BorderStroke(1.dp, SubcolabColors.SubtitleYellow.copy(alpha = 0.75f)),
                ) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = SubcolabColors.SubtitleYellow, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(5.dp))
                    Text("Clear Loaded Colab Cache", color = SubcolabColors.SubtitleYellow, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                }
                if (customModels.isNotEmpty()) {
                    OutlinedButton(
                        onClick = onClearAllCustomModels,
                        enabled = !isModelMaintenanceBusy,
                        border = BorderStroke(1.dp, SubcolabColors.DangerRed.copy(alpha = 0.65f)),
                    ) {
                        Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = SubcolabColors.DangerRed, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("Remove All Custom Models", color = SubcolabColors.DangerRed, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    }
                }
            }
            if (!modelMaintenanceStatusMsg.isNullOrBlank()) {
                Text(
                    text = modelMaintenanceStatusMsg,
                    color = SubcolabColors.SkyTextStrong,
                    fontSize = 11.sp,
                )
            }
        }
    }
}

@Composable
private fun ColabAccountContent(
    authState: AuthUiState,
    manualCodeInput: String,
    onManualCodeInputChange: (String) -> Unit,
    showCustomOauth: Boolean,
    onToggleCustomOauth: () -> Unit,
    customClientIdInput: String,
    customClientSecretInput: String,
    onSignInLoopback: () -> Unit,
    onLaunchCopyPasteAuth: () -> Unit,
    onCompleteCopyPasteAuth: (String) -> Unit,
    onDismissCopyPasteAuth: () -> Unit,
    onSignOut: () -> Unit,
    onSetCustomOauthConfig: (String, String) -> Unit,
    onPasteManualAuthCode: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Default.AccountCircle, contentDescription = null, tint = SubcolabColors.GpuCyan, modifier = Modifier.size(18.dp))
                Text(
                    text = "Google Colab Account (OAuth2)",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = SubcolabColors.TextPrimary,
                )
            }

            if (authState.isSignedIn) {
                Text(
                    text = "Signed in as ${authState.userEmail ?: "Google Colab user"}",
                    color = SubcolabColors.SuccessGreen,
                    fontSize = 13.sp,
                )
                OutlinedButton(
                    onClick = onSignOut,
                    border = BorderStroke(1.dp, SubcolabColors.DangerRed.copy(alpha = 0.6f)),
                ) {
                    Text("Sign Out", color = SubcolabColors.DangerRed)
                }
            } else {
                Text(
                    text = "One-time Google Colab OAuth2 sign-in for free T4 GPU Whisper fallback & long videos.",
                    color = SubcolabColors.TextSecondary,
                    fontSize = 11.sp,
                )
                Button(
                    onClick = onLaunchCopyPasteAuth,
                    enabled = !authState.isSigningIn,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SubcolabColors.SagePrimary,
                        contentColor = Color.White,
                    ),
                ) {
                    Text(
                        text = if (authState.isSigningIn) "Completing sign-in..." else "Sign in with Google (Colab)",
                        fontWeight = FontWeight.Bold,
                    )
                }

                if (customClientIdInput.isNotBlank()) {
                    OutlinedButton(
                        onClick = onSignInLoopback,
                        enabled = !authState.isSigningIn,
                        modifier = Modifier.fillMaxWidth(),
                        border = BorderStroke(1.dp, SubcolabColors.SubtitleYellow.copy(alpha = 0.7f)),
                    ) {
                        Text(
                            text = "Sign in via Custom OAuth Loopback",
                            color = SubcolabColors.SubtitleYellow,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp,
                        )
                    }
                }

                TextButton(onClick = onToggleCustomOauth) {
                    Text(
                        text = if (showCustomOauth) "Hide Optional Custom OAuth Client" else "Optional: Use Custom OAuth Client ID",
                        color = SubcolabColors.TextSecondary,
                        fontSize = 12.sp,
                    )
                }
            }

            if (showCustomOauth && !authState.isSignedIn) {
                OutlinedTextField(
                    value = customClientIdInput,
                    onValueChange = { onSetCustomOauthConfig(it, customClientSecretInput) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Custom Desktop OAuth Client ID") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = SubcolabColors.GpuCyan,
                        unfocusedBorderColor = SubcolabColors.BorderSubtle,
                        focusedTextColor = SubcolabColors.TextPrimary,
                        unfocusedTextColor = SubcolabColors.TextPrimary,
                    ),
                )
                OutlinedTextField(
                    value = customClientSecretInput,
                    onValueChange = { onSetCustomOauthConfig(customClientIdInput, it) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Custom OAuth Client Secret (if required)") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = SubcolabColors.GpuCyan,
                        unfocusedBorderColor = SubcolabColors.BorderSubtle,
                        focusedTextColor = SubcolabColors.TextPrimary,
                        unfocusedTextColor = SubcolabColors.TextPrimary,
                    ),
                )
            }

            if (authState.awaitingManualCode) {
                Text(
                    text = "Approve in the browser tab, copy the authorization code shown on Google's page, and paste it below:",
                    color = SubcolabColors.SubtitleYellow,
                    fontSize = 12.sp,
                )
                OutlinedTextField(
                    value = manualCodeInput,
                    onValueChange = onManualCodeInputChange,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Paste Google Authorization Code") },
                    singleLine = true,
                    trailingIcon = {
                        IconButton(onClick = onPasteManualAuthCode) {
                            Icon(Icons.Default.ContentPaste, contentDescription = "Paste Code", tint = SubcolabColors.SubtitleYellow)
                        }
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = SubcolabColors.SubtitleYellow,
                        unfocusedBorderColor = SubcolabColors.BorderSubtle,
                        focusedTextColor = SubcolabColors.TextPrimary,
                        unfocusedTextColor = SubcolabColors.TextPrimary,
                    ),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { onCompleteCopyPasteAuth(manualCodeInput) },
                        enabled = !authState.isSigningIn && manualCodeInput.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SubcolabColors.SagePrimary,
                            contentColor = Color.White,
                        ),
                    ) {
                        Text("Verify Code", fontWeight = FontWeight.Bold)
                    }
                    TextButton(onClick = onDismissCopyPasteAuth) {
                        Text("Cancel", color = SubcolabColors.TextSecondary)
                    }
                }
            }

            if (!authState.error.isNullOrBlank()) {
                Text(authState.error, color = SubcolabColors.DangerRed, fontSize = 12.sp)
            }
    }
}

@Composable
private fun CustomTunnelContent(
    settings: AppSettings,
    tunnelUrlInput: String,
    tunnelTokenInput: String,
    onSetUseCustomTunnel: (Boolean) -> Unit,
    onSetCustomTunnelConfig: (String, String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingsToggleRow(
                title = "Custom Colab Tunnel URL (Fallback)",
                subtitle = "Default OFF. Use a direct HTTP/SSE worker endpoint instead of Colab OAuth APIs.",
                checked = settings.useCustomTunnel,
                activeTrackColor = SubcolabColors.SkyAccent,
                onCheckedChange = onSetUseCustomTunnel,
            )
            if (settings.useCustomTunnel) {
                OutlinedTextField(
                    value = tunnelUrlInput,
                    onValueChange = { onSetCustomTunnelConfig(it, tunnelTokenInput) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Tunnel Base URL (e.g. https://xxx.trycloudflare.com)") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = SubcolabColors.GpuCyan,
                        unfocusedBorderColor = SubcolabColors.BorderSubtle,
                        focusedTextColor = SubcolabColors.TextPrimary,
                        unfocusedTextColor = SubcolabColors.TextPrimary,
                    ),
                )
                OutlinedTextField(
                    value = tunnelTokenInput,
                    onValueChange = { onSetCustomTunnelConfig(tunnelUrlInput, it) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Bearer Token (Optional)") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = SubcolabColors.GpuCyan,
                        unfocusedBorderColor = SubcolabColors.BorderSubtle,
                        focusedTextColor = SubcolabColors.TextPrimary,
                        unfocusedTextColor = SubcolabColors.TextPrimary,
                    ),
                )
            }
    }
}

@Composable
private fun DisplayAndSubtitlesSectionContent(
    settings: AppSettings,
    canDrawOverlays: Boolean,
    visibleKeys: Set<String>,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetUiStyle: (UiStyle) -> Unit,
    onSetSubtitleFontSize: (Int) -> Unit,
    onSetFloatingBarOpacity: (Float) -> Unit,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onOpenOverlayPermissionSettings: () -> Unit,
) {
    if ("app_theme" in visibleKeys) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "App Theme",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = SubcolabColors.TextPrimary,
            )
            Text(
                text = "Choose System (default), Soft Dark, Light, or Dark mode (video player stays cinema-black).",
                color = SubcolabColors.TextSecondary,
                fontSize = 11.sp,
            )
            ThemeMode.entries.chunked(2).forEach { rowModes ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    rowModes.forEach { mode ->
                        val selected = settings.themeMode == mode
                        FilterChip(
                            selected = selected,
                            onClick = { onSetThemeMode(mode) },
                            label = {
                                Text(
                                    text = mode.label,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                )
                            },
                            modifier = Modifier.weight(1f),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = SubcolabColors.SagePrimary,
                                selectedLabelColor = Color.White,
                                containerColor = SubcolabColors.SurfaceElevated,
                                labelColor = SubcolabColors.TextPrimary,
                            ),
                        )
                    }
                }
            }
        }
    }

    if ("ui_style" in visibleKeys) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "UI Style",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = SubcolabColors.TextPrimary,
            )
            Text(
                text = "Switch between Current, Industrial, Liquid Glass (zero blur lag), or Minimal (OLED true-black in dark mode). No library rescan needed.",
                color = SubcolabColors.TextSecondary,
                fontSize = 11.sp,
            )
            UiStyle.entries.chunked(2).forEach { rowStyles ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    rowStyles.forEach { style ->
                        val selected = settings.uiStyle == style
                        FilterChip(
                            selected = selected,
                            onClick = { onSetUiStyle(style) },
                            label = {
                                Text(
                                    text = style.label,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                )
                            },
                            modifier = Modifier.weight(1f),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = SubcolabColors.SagePrimary,
                                selectedLabelColor = Color.White,
                                containerColor = SubcolabColors.SurfaceElevated,
                                labelColor = SubcolabColors.TextPrimary,
                            ),
                        )
                    }
                }
            }
        }
    }

    if ("subtitle_font_size" in visibleKeys) {
        Column {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Subtitle Font Size (Default: 46px)", fontSize = 13.sp, color = SubcolabColors.TextPrimary)
                Text("${settings.subtitleFontSize}px", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = SubcolabColors.SubtitleYellow)
            }
            Slider(
                value = settings.subtitleFontSize.toFloat().coerceIn(28f, 72f),
                onValueChange = { onSetSubtitleFontSize(it.roundToInt().coerceIn(28, 72)) },
                valueRange = 28f..72f,
                colors = SliderDefaults.colors(
                    thumbColor = SubcolabColors.SubtitleYellow,
                    activeTrackColor = SubcolabColors.SubtitleYellow,
                ),
            )
        }
    }

    if ("subtitle_border" in visibleKeys) {
        Column {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Subtitle Outline Width (Default: 3px)", fontSize = 13.sp, color = SubcolabColors.TextPrimary)
                Text("${settings.subtitleBorderSize}px", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = SubcolabColors.GpuCyan)
            }
            Slider(
                value = settings.subtitleBorderSize.toFloat().coerceIn(0f, 6f),
                onValueChange = { next ->
                    val clamped = next.roundToInt().coerceIn(0, 6)
                    onUpdateSettings { it.copy(subtitleBorderSize = clamped) }
                },
                valueRange = 0f..6f,
                steps = 5,
                colors = SliderDefaults.colors(
                    thumbColor = SubcolabColors.GpuCyan,
                    activeTrackColor = SubcolabColors.GpuCyan,
                ),
            )
        }
    }

    if ("subtitle_box" in visibleKeys) {
        SettingsToggleRow(
            title = "Subtitle Dark Background Box",
            subtitle = "Default OFF (clean outlined text). Enable for a translucent dark box behind subtitles.",
            checked = settings.subtitleBoxEnabled,
            activeTrackColor = SubcolabColors.SubtitleYellow,
            onCheckedChange = { enabled -> onUpdateSettings { it.copy(subtitleBoxEnabled = enabled) } },
        )
    }

    if ("subtitle_delay" in visibleKeys) {
        val delayLabel = if (abs(settings.subtitleDelaySec) < 0.05f) {
            "0.0s (Default)"
        } else {
            String.format(Locale.US, "%+.1fs", settings.subtitleDelaySec)
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Default Subtitle Timing Delay: $delayLabel", fontSize = 13.sp, color = SubcolabColors.TextPrimary)
                if (abs(settings.subtitleDelaySec) >= 0.05f) {
                    TextButton(onClick = { onUpdateSettings { it.copy(subtitleDelaySec = 0f) } }) {
                        Text("Reset 0s", color = SubcolabColors.GpuCyan, fontSize = 12.sp)
                    }
                }
            }
            Slider(
                value = settings.subtitleDelaySec.coerceIn(-10f, 10f),
                onValueChange = { raw ->
                    val snapped = (raw * 2f).roundToInt() / 2f
                    onUpdateSettings { it.copy(subtitleDelaySec = snapped.coerceIn(-15f, 15f)) }
                },
                valueRange = -10f..10f,
                colors = SliderDefaults.colors(
                    thumbColor = SubcolabColors.SkyAccent,
                    activeTrackColor = SubcolabColors.SkyAccent,
                ),
            )
        }
    }

    if ("player_seek_step" in visibleKeys) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "Double-Tap Player Seek Step (Default: 10s)",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = SubcolabColors.TextPrimary,
            )
            Text(
                text = "Seconds skipped when double-tapping left/right or pressing rewind/forward in video player.",
                color = SubcolabColors.TextSecondary,
                fontSize = 11.sp,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(5, 10, 15, 30).forEach { sec ->
                    val selected = settings.playerSeekStepSec == sec
                    FilterChip(
                        selected = selected,
                        onClick = { onUpdateSettings { it.copy(playerSeekStepSec = sec) } },
                        label = {
                            Text(
                                text = "${sec}s",
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 12.sp,
                            )
                        },
                        modifier = Modifier.weight(1f),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = SubcolabColors.GpuCyanDark,
                            selectedLabelColor = SubcolabColors.GpuCyan,
                            containerColor = SubcolabColors.SurfaceElevated,
                            labelColor = SubcolabColors.TextPrimary,
                        ),
                    )
                }
            }
        }
    }

    if ("floating_bar_enabled" in visibleKeys) {
        SettingsToggleRow(
            title = "Show Floating Music Bar Over Apps",
            subtitle = "Default ON. Displays the compact floating music controller when pressing Home during playback.",
            checked = settings.floatingMusicBarEnabled,
            activeTrackColor = SubcolabColors.SagePrimary,
            onCheckedChange = { enabled -> onUpdateSettings { it.copy(floatingMusicBarEnabled = enabled) } },
        )
    }

    if ("floating_bar_opacity" in visibleKeys) {
        val opacityPercent = (settings.floatingBarOpacity.coerceIn(0.25f, 1.0f) * 100f).toInt()
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = "Floating Music Bar Opacity: $opacityPercent% (Default: 92%)",
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = SubcolabColors.TextPrimary,
            )
            Slider(
                value = settings.floatingBarOpacity.coerceIn(0.25f, 1.0f),
                onValueChange = { onSetFloatingBarOpacity(it.coerceIn(0.25f, 1.0f)) },
                valueRange = 0.25f..1.0f,
                colors = SliderDefaults.colors(
                    thumbColor = SubcolabColors.GpuCyan,
                    activeTrackColor = SubcolabColors.GpuCyan,
                ),
            )
        }
    }

    if ("overlay_permission" in visibleKeys && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = if (canDrawOverlays) {
                    "Display over other apps: Granted (needed for floating music bar & Watch Now auto-open over other apps)."
                } else {
                    "Display over other apps: Not granted. Enable if you want the floating music bar or Watch Now over other apps."
                },
                color = if (canDrawOverlays) SubcolabColors.SuccessGreen else SubcolabColors.TextSecondary,
                fontSize = 11.sp,
            )
            OutlinedButton(
                onClick = onOpenOverlayPermissionSettings,
                border = BorderStroke(1.dp, SubcolabColors.SkyAccent.copy(alpha = 0.7f)),
            ) {
                Text(
                    text = if (canDrawOverlays) "Manage Overlay Permission" else "Enable Overlay Permission",
                    color = SubcolabColors.SkyTextStrong,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.sp,
                )
            }
        }
    }
}

@Composable
private fun VideoAndTranslationSectionContent(
    settings: AppSettings,
    customModels: List<ColabModelRecipe>,
    visibleKeys: Set<String>,
    cookiesStatusMsg: String?,
    onSetCleanAudio: (Boolean) -> Unit,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onPickCookies: () -> Unit,
    onClearCookies: () -> Unit,
) {
    if ("default_video_res" in visibleKeys) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "Default Video Resolution (Default: 720p)",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = SubcolabColors.TextPrimary,
            )
            Text(
                text = "Applies to Download (with Subs) and Direct Video (No Sub) downloads.",
                color = SubcolabColors.TextSecondary,
                fontSize = 11.sp,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(480, 720, 1080).forEach { height ->
                    val selected = settings.defaultVideoMaxHeight == height
                    FilterChip(
                        selected = selected,
                        onClick = { onUpdateSettings { it.copy(defaultVideoMaxHeight = height) } },
                        label = {
                            Text(
                                text = if (height == 720) "720p (Default)" else "${height}p",
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 12.sp,
                            )
                        },
                        modifier = Modifier.weight(1f),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = SubcolabColors.GpuCyanDark,
                            selectedLabelColor = SubcolabColors.GpuCyan,
                            containerColor = SubcolabColors.SurfaceElevated,
                            labelColor = SubcolabColors.TextPrimary,
                        ),
                    )
                }
            }
        }
    }

    if ("clean_audio" in visibleKeys) {
        SettingsToggleRow(
            title = "Clean Noisy Audio",
            subtitle = "Default OFF for fast ~15-25s start. Runs afftdn noise reduction + loudnorm across Colab local models and on-device before Gemini upload.",
            checked = settings.cleanAudio,
            activeTrackColor = SubcolabColors.SagePrimary,
            onCheckedChange = onSetCleanAudio,
        )
    }

    if ("vocal_boost" in visibleKeys) {
        SettingsToggleRow(
            title = "Default Vocal Boost / Cut Music",
            subtitle = "Default OFF. Isolates spoken dialogue & vocals over BGM across Colab local models (Whisper, custom) and on-device for Gemini.",
            checked = settings.defaultVocalBoost,
            activeTrackColor = SubcolabColors.GpuCyan,
            onCheckedChange = { enabled -> onUpdateSettings { it.copy(defaultVocalBoost = enabled) } },
        )
    }

    if ("high_precision_beam" in visibleKeys) {
        val activeAsrId = settings.transcribeModelId.ifBlank { settings.modelId }
        val beamApplicable = AiModelCatalog.isWhisperBeamSearchApplicable(
            asrModelId = activeAsrId,
            processingEngine = settings.processingEngine,
            customModels = customModels,
        )
        val activeAsrName = AiModelCatalog.findRecipe(
            activeAsrId,
            customModels,
            includeWhisperJav = settings.whisperJavUnlocked,
            whisperJavVersion = settings.whisperJavVersion,
        )?.displayName ?: activeAsrId
        SettingsToggleRow(
            title = "Default High-Precision Beam Search (Whisper models only)",
            subtitle = if (beamApplicable) {
                "Default OFF (Beam 5). Enables Faster-Whisper Beam Width 8 + patience on Colab GPU."
            } else {
                "Disabled — active model ($activeAsrName / ${settings.processingEngine.label}) is not Whisper."
            },
            checked = settings.defaultHighPrecisionBeam,
            activeTrackColor = SubcolabColors.SubtitleYellow,
            enabled = beamApplicable,
            onCheckedChange = { enabled -> onUpdateSettings { it.copy(defaultHighPrecisionBeam = enabled) } },
        )
    }

    if ("include_orig_subs" in visibleKeys) {
        SettingsToggleRow(
            title = "Always Include Original-Language Subtitles",
            subtitle = "Default OFF (English only). Saves both original language & English subtitle tracks.",
            checked = settings.defaultIncludeOriginalSubs,
            activeTrackColor = SubcolabColors.SagePrimary,
            onCheckedChange = { enabled -> onUpdateSettings { it.copy(defaultIncludeOriginalSubs = enabled) } },
        )
    }

    if ("youtube_cookies" in visibleKeys) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Default.Cookie, contentDescription = null, tint = SubcolabColors.SubtitleYellow, modifier = Modifier.size(16.dp))
                Text("YouTube cookies.txt (Optional)", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = SubcolabColors.TextPrimary)
            }
            Text(
                text = if (settings.hasCookiesFile) {
                    "yt_cookies.txt stored in app no-backup storage. Never included in Layout .json backups or logs. Cookies expire periodically — re-import if private or Liked Music (LM) playlists stop working."
                } else {
                    "Optional: only needed for private/account-only playlists (like Liked Music LM), age-restricted, or rate-limited links. Stored in app no-backup storage; never included in Layout .json backups or logs."
                },
                color = if (settings.hasCookiesFile) SubcolabColors.SuccessGreen else SubcolabColors.TextSecondary,
                fontSize = 11.sp,
            )
            cookiesStatusMsg?.let { Text(it, color = SubcolabColors.GpuCyan, fontSize = 11.sp) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onPickCookies,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SubcolabColors.SurfaceElevated,
                        contentColor = SubcolabColors.TextPrimary,
                    ),
                ) {
                    Text("Import cookies.txt", fontSize = 12.sp)
                }
                if (settings.hasCookiesFile) {
                    OutlinedButton(
                        onClick = onClearCookies,
                        border = BorderStroke(1.dp, SubcolabColors.DangerRed.copy(alpha = 0.5f)),
                    ) {
                        Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = SubcolabColors.DangerRed, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Remove", color = SubcolabColors.DangerRed, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadsSectionContent(
    settings: AppSettings,
    visibleKeys: Set<String>,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
) {
    if ("turbo_multi_stream" in visibleKeys) {
        SettingsToggleRow(
            title = "Turbo Multi-Stream (Non-YouTube)",
            subtitle = "Uses up to 8 parallel streams on supported non-YouTube sites for fast large downloads; automatically steps down and resumes if a site rejects parallel connections. YouTube stays protected against 403/429 bans.",
            checked = settings.turboMultiStreamEnabled,
            activeTrackColor = SubcolabColors.GpuCyan,
            onCheckedChange = { enabled ->
                onUpdateSettings { it.copy(turboMultiStreamEnabled = enabled) }
            },
        )
    }

    if ("non_youtube_stream_count" in visibleKeys) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "Non-YouTube Stream Count (Hard Cap: 8)",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = SubcolabColors.TextPrimary,
            )
            Text(
                text = if (settings.turboMultiStreamEnabled) {
                    "Parallel connections for supported non-YouTube sites (aria2c HTTP / native HLS fragments)."
                } else {
                    "Enable Turbo Multi-Stream above to apply parallel connections (default: 8)."
                },
                color = SubcolabColors.TextSecondary,
                fontSize = 11.sp,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(4, 6, 8).forEach { count ->
                    val selected = settings.resolvedNonYoutubeStreamCount == count
                    FilterChip(
                        selected = selected,
                        enabled = settings.turboMultiStreamEnabled,
                        onClick = { onUpdateSettings { it.copy(nonYoutubeStreamCount = count) } },
                        label = {
                            Text(
                                text = if (count == 8) "8 (Default)" else "$count",
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 12.sp,
                            )
                        },
                        modifier = Modifier.weight(1f),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = SubcolabColors.GpuCyanDark,
                            selectedLabelColor = SubcolabColors.GpuCyan,
                            containerColor = SubcolabColors.SurfaceElevated,
                            labelColor = SubcolabColors.TextPrimary,
                        ),
                    )
                }
            }
        }
    }

    if ("auto_resume_recovery" in visibleKeys) {
        SettingsToggleRow(
            title = "Auto-Resume & Error Recovery",
            subtitle = "Default ON. Automatically diagnoses failures (step-down parallel -> native -> single stream, refresh expired URLs, wait for network reconnection, or clean restart on HTTP 416) while preserving partial .part progress.",
            checked = settings.autoResumeEnabled,
            activeTrackColor = SubcolabColors.SagePrimary,
            onCheckedChange = { enabled ->
                onUpdateSettings { it.copy(autoResumeEnabled = enabled) }
            },
        )
    }
}

@Composable
private fun AudioAndLibrarySectionContent(
    settings: AppSettings,
    audioScanStatus: AudioScanStatus,
    audioFolderStatusMsg: String?,
    hiddenAudioCount: Int,
    restoreHiddenMsg: String?,
    visibleKeys: Set<String>,
    onSetAudioQualityPreference: (AudioQualityPreference) -> Unit,
    onAddFolderClick: () -> Unit,
    onRemoveAudioFolder: (String, String) -> Unit,
    onRescanAudioLibrary: () -> Unit,
    onTogglePodcastResume: (Boolean) -> Unit,
    onRestoreHiddenTracks: () -> Unit,
    layoutBackupStatusMsg: String? = null,
    onExportLayoutClick: () -> Unit = {},
    onImportLayoutClick: () -> Unit = {},
) {
    if ("audio_quality" in visibleKeys) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Audio Download Quality (Default: Best Opus ~160k)",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = SubcolabColors.TextPrimary,
            )
            AudioQualityPreference.entries.forEach { pref ->
                val selected = settings.audioQualityPreference == pref
                Surface(
                    onClick = { onSetAudioQualityPreference(pref) },
                    color = if (selected) SubcolabColors.SagePrimary.copy(alpha = 0.16f) else SubcolabColors.SurfaceElevated,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(
                        1.dp,
                        if (selected) SubcolabColors.SagePrimary.copy(alpha = 0.8f) else SubcolabColors.BorderSubtle.copy(alpha = 0.5f),
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = pref.label,
                            color = if (selected) SubcolabColors.SagePrimary else SubcolabColors.TextPrimary,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                            fontSize = 13.sp,
                        )
                        Text(
                            text = pref.description,
                            color = SubcolabColors.TextSecondary,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                        )
                    }
                }
            }
        }
    }

    if ("audio_folders" in visibleKeys) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Audio Library Folders",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = SubcolabColors.TextPrimary,
            )
            Text(
                text = "Automatically includes Music/SUBCOLAB plus any custom folders added below.",
                color = SubcolabColors.TextSecondary,
                fontSize = 11.sp,
            )
            Surface(
                color = SubcolabColors.SurfaceElevated,
                shape = RoundedCornerShape(10.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null, tint = SubcolabColors.GpuCyan, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Music/SUBCOLAB", color = SubcolabColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Text("Built-in SUBCOLAB audio folder", color = SubcolabColors.TextSecondary, fontSize = 11.sp)
                    }
                }
            }

            settings.customAudioFolders.forEach { folder ->
                Surface(
                    color = SubcolabColors.SurfaceElevated,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, SubcolabColors.SagePrimary.copy(alpha = 0.35f)),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null, tint = SubcolabColors.SagePrimary, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(folder.displayName, color = SubcolabColors.TextPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        IconButton(
                            onClick = { onRemoveAudioFolder(folder.treeUriString, folder.displayName) },
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = "Remove folder", tint = SubcolabColors.DangerRed, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            val liveScanLine = when {
                audioScanStatus.isScanning -> audioScanStatus.message?.takeIf { it.isNotBlank() } ?: "Scanning audio folders..."
                audioFolderStatusMsg != null -> audioFolderStatusMsg
                !audioScanStatus.message.isNullOrBlank() -> audioScanStatus.message
                else -> null
            }
            liveScanLine?.let { msg ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (audioScanStatus.isScanning) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), color = SubcolabColors.GpuCyan, strokeWidth = 2.dp)
                    }
                    Text(
                        text = msg,
                        color = if (audioScanStatus.isScanning) SubcolabColors.GpuCyan else SubcolabColors.SuccessGreen,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onAddFolderClick,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SubcolabColors.SagePrimary,
                        contentColor = Color.White,
                    ),
                ) {
                    Icon(Icons.Default.CreateNewFolder, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Add Folder", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
                OutlinedButton(
                    enabled = !audioScanStatus.isScanning,
                    onClick = onRescanAudioLibrary,
                    border = BorderStroke(1.dp, SubcolabColors.GpuCyan.copy(alpha = 0.6f)),
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, tint = SubcolabColors.GpuCyan, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(if (audioScanStatus.isScanning) "Scanning..." else "Rescan", color = SubcolabColors.GpuCyan, fontSize = 12.sp)
                }
            }
        }
    }

    if ("podcast_resume" in visibleKeys) {
        SettingsToggleRow(
            title = "Remember Podcast Playback Position",
            subtitle = "Default ON. Automatically saves & resumes timestamps for tracks marked as Podcasts.",
            checked = settings.podcastAutoResumeEnabled,
            activeTrackColor = SubcolabColors.GpuCyan,
            onCheckedChange = onTogglePodcastResume,
        )
    }

    if ("unhide_tracks" in visibleKeys) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "Hidden Audio Tracks",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = SubcolabColors.TextPrimary,
            )
            Text(
                text = if (hiddenAudioCount > 0) {
                    "Some tracks are currently hidden from Audio tabs. Restore them to make them visible again."
                } else {
                    "No audio tracks are currently hidden."
                },
                color = SubcolabColors.TextSecondary,
                fontSize = 11.sp,
            )
            restoreHiddenMsg?.let { Text(it, color = SubcolabColors.SuccessGreen, fontSize = 11.sp) }
            OutlinedButton(
                onClick = onRestoreHiddenTracks,
                enabled = hiddenAudioCount > 0,
                border = BorderStroke(1.dp, SubcolabColors.SagePrimary.copy(alpha = 0.7f)),
            ) {
                Text("Restore Hidden Tracks", color = SubcolabColors.SagePrimary, fontSize = 12.sp)
            }
        }
    }

    if ("layout_backup" in visibleKeys) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "Library Layout Backup (.json)",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = SubcolabColors.TextPrimary,
            )
            Text(
                text = "Exports organization metadata only: nested folders, podcast links, saved upload dates, and resume progress. No media files or API keys.",
                color = SubcolabColors.TextSecondary,
                fontSize = 11.sp,
            )
            layoutBackupStatusMsg?.let { msg ->
                val isErr = msg.startsWith("Could not") || msg.startsWith("Malformed") || msg.startsWith("Invalid") || msg.startsWith("Unsupported") || msg.startsWith("Missing")
                Text(
                    text = msg,
                    color = if (isErr) SubcolabColors.DangerRed else SubcolabColors.SuccessGreen,
                    fontSize = 11.sp,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onExportLayoutClick,
                    border = BorderStroke(1.dp, SubcolabColors.GpuCyan.copy(alpha = 0.65f)),
                ) {
                    Text("Export Layout", color = SubcolabColors.GpuCyan, fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = onImportLayoutClick,
                    border = BorderStroke(1.dp, SubcolabColors.SagePrimary.copy(alpha = 0.7f)),
                ) {
                    Text("Import Layout", color = SubcolabColors.SagePrimary, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun LogsAndDiagnosticsSectionContent(
    lastCrashText: String?,
    onOpenDebugLogs: () -> Unit,
    onDownloadLogsTxt: () -> Unit,
) {
    Text(
        text = if (!lastCrashText.isNullOrBlank()) {
            "A crash log was captured in filesDir/last_crash.txt. Tap below to inspect or download a .txt log report."
        } else {
            "Inspect Colab, Gemini, yt-dlp, ForegroundService, and libmpv event logs or download as .txt."
        },
        color = if (!lastCrashText.isNullOrBlank()) SubcolabColors.DangerRed else SubcolabColors.TextSecondary,
        fontSize = 12.sp,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Button(
            onClick = onOpenDebugLogs,
            colors = ButtonDefaults.buttonColors(
                containerColor = SubcolabColors.SurfaceElevated,
                contentColor = SubcolabColors.TextPrimary,
            ),
        ) {
            Text("View Logs")
        }
        OutlinedButton(
            onClick = onDownloadLogsTxt,
            border = BorderStroke(1.dp, SubcolabColors.SubtitleYellow.copy(alpha = 0.7f)),
        ) {
            Icon(Icons.Default.Download, contentDescription = null, tint = SubcolabColors.SubtitleYellow)
            Spacer(modifier = Modifier.width(6.dp))
            Text("Download .txt", color = SubcolabColors.SubtitleYellow)
        }
    }
}

@Composable
private fun AboutSectionContent(
    onOpenGitHub: () -> Unit,
) {
    Text(
        text = "Live AI video translation & lyrics powered by Google Gemini API, Whisper large-v3 on Google Colab T4, and libmpv",
        color = SubcolabColors.TextSecondary,
        fontSize = 12.sp,
        lineHeight = 17.sp,
    )
    HorizontalDivider(color = SubcolabColors.WarmBorder.copy(alpha = 0.7f))
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Created by", color = SubcolabColors.TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        Text("22-db-22", color = SubcolabColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
    Surface(
        color = SubcolabColors.SkyContainer,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, SubcolabColors.SkyAccent.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenGitHub),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("GitHub Repository", color = SubcolabColors.TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                Text("github.com/22-db-22/SUBCOLAB", color = SubcolabColors.SkyTextStrong, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "Open GitHub Repository", tint = SubcolabColors.SkyTextStrong, modifier = Modifier.size(18.dp))
        }
    }
    HorizontalDivider(color = SubcolabColors.WarmBorder.copy(alpha = 0.7f))
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Credits & Open Source Licenses", color = SubcolabColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Text(
            text = "• Based on & inspired by OpenScribe Colab workflow by Faisal Saddique (https://github.com/faisal-saddique/openscribe, MIT License)\n" +
                "• Google Gemini API (@generativelanguage v1beta)\n" +
                "• OpenAI Whisper & SYSTRAN faster-whisper (MIT)\n" +
                "• google-colab-cli runtime protocol\n" +
                "• libmpv embedded hardware video player (LGPL/GPL)\n" +
                "• youtubedl-android — yt-dlp & FFmpeg (GPL/Unlicense)",
            color = SubcolabColors.TextSecondary,
            fontSize = 11.sp,
            lineHeight = 16.sp,
        )
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    activeTrackColor: Color,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (enabled) Modifier.clickable { onCheckedChange(!checked) } else Modifier)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(
                text = title,
                fontWeight = FontWeight.Medium,
                fontSize = 13.sp,
                color = if (enabled) SubcolabColors.TextPrimary else SubcolabColors.TextSecondary,
            )
            Text(
                text = subtitle,
                color = SubcolabColors.TextSecondary,
                fontSize = 11.sp,
                lineHeight = 15.sp,
            )
        }
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = activeTrackColor,
            ),
        )
    }
}

@Composable
private fun SettingsLanguagePickerDialog(
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var langQuery by remember { mutableStateOf("") }
    val filtered = remember(langQuery) { WhisperLanguages.search(langQuery) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = SubcolabColors.SurfaceDark,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, SubcolabColors.BorderSubtle),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 460.dp),
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text(
                    text = "Default Source Language",
                    color = SubcolabColors.TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = langQuery,
                    onValueChange = { langQuery = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Type language or ISO code") },
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = SubcolabColors.GpuCyan,
                        unfocusedBorderColor = SubcolabColors.BorderSubtle,
                        focusedTextColor = SubcolabColors.TextPrimary,
                        unfocusedTextColor = SubcolabColors.TextPrimary,
                    ),
                )
                Spacer(modifier = Modifier.height(6.dp))
                LazyColumn(modifier = Modifier.weight(1f, fill = false)) {
                    items(filtered) { lang ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(lang.code) }
                                .padding(vertical = 10.dp, horizontal = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(lang.name, color = SubcolabColors.TextPrimary, fontSize = 14.sp)
                            Text(lang.code, color = SubcolabColors.GpuCyan, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        HorizontalDivider(color = SubcolabColors.BorderSubtle.copy(alpha = 0.4f))
                    }
                }
            }
        }
    }
}

@Composable
private fun HiddenVideoVaultSectionContent(
    isVaultUnlocked: Boolean,
    hasCustomPin: Boolean,
    vaultStatusMsg: String?,
    visibleKeys: Set<String>,
    onToggleShowHiddenVideos: (Boolean) -> Unit,
    onOpenChangePin: () -> Unit,
) {
    if ("show_hidden_videos" in visibleKeys) {
        SettingsToggleRow(
            title = "Show Hidden Videos",
            subtitle = if (isVaultUnlocked) {
                "Vault UNLOCKED — hidden videos appear in Videos tab until you lock the vault or leave SUBCOLAB."
            } else {
                "Default OFF. Enter your Vault PIN to reveal hidden videos in the Videos tab."
            },
            checked = isVaultUnlocked,
            activeTrackColor = SubcolabColors.SubtitleYellow,
            onCheckedChange = onToggleShowHiddenVideos,
        )
    }

    if ("change_vault_pin" in visibleKeys) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = if (hasCustomPin) "Vault PIN Security" else "Set Vault PIN",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = SubcolabColors.TextPrimary,
            )
            Text(
                text = if (hasCustomPin) {
                    "PIN is stored with salted SHA-256 in EncryptedSharedPreferences."
                } else {
                    "Set a 4–8 digit PIN to protect your Hidden Video Vault."
                },
                color = SubcolabColors.TextSecondary,
                fontSize = 11.sp,
                lineHeight = 15.sp,
            )
            vaultStatusMsg?.let { msg ->
                Text(text = msg, color = SubcolabColors.SuccessGreen, fontSize = 11.sp)
            }
            OutlinedButton(
                onClick = onOpenChangePin,
                border = BorderStroke(1.dp, SubcolabColors.GpuCyan.copy(alpha = 0.7f)),
            ) {
                Icon(Icons.Default.Key, contentDescription = null, tint = SubcolabColors.GpuCyan, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (hasCustomPin) "Set / Change Hidden Vault PIN" else "Create Hidden Vault PIN",
                    color = SubcolabColors.GpuCyan,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.sp,
                )
            }
        }
    }

    if ("vault_warning" in visibleKeys) {
        Surface(
            color = SubcolabColors.SubtitleYellowDark.copy(alpha = 0.55f),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, SubcolabColors.SubtitleYellow.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = "Uninstall Notice: Hidden videos live inside SUBCOLAB's private storage (.subcolab_vault) and are removed from public galleries & Audio tabs. Unhide (Restore) any videos before uninstalling SUBCOLAB or they will be deleted with app data.",
                color = SubcolabColors.TextPrimary,
                fontSize = 11.sp,
                lineHeight = 15.sp,
                modifier = Modifier.padding(12.dp),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModelRecipeSelectionCard(
    recipe: ColabModelRecipe,
    selected: Boolean,
    deletable: Boolean,
    autoPairedNote: String?,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        onClick = onClick,
        color = if (selected) SubcolabColors.GpuCyanDark.copy(alpha = 0.35f) else SubcolabColors.SurfaceElevated,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(
            1.dp,
            if (selected) SubcolabColors.GpuCyan else SubcolabColors.BorderSubtle.copy(alpha = 0.55f),
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = recipe.displayName,
                        color = if (selected) SubcolabColors.GpuCyan else SubcolabColors.TextPrimary,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                        fontSize = 13.sp,
                    )
                    if (recipe.repoId.isNotBlank() && recipe.repoId != recipe.displayName) {
                        Text(
                            text = recipe.repoId,
                            color = SubcolabColors.TextSecondary,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (deletable) {
                    IconButton(onClick = onDelete, modifier = Modifier.size(28.dp)) {
                        Icon(
                            imageVector = Icons.Default.DeleteOutline,
                            contentDescription = "Delete custom model",
                            tint = SubcolabColors.DangerRed,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                ModelBadgePill(
                    text = if (recipe.uncensored) "Uncensored" else "CENSORED",
                    color = if (recipe.uncensored) SubcolabColors.SuccessGreen else SubcolabColors.DangerRed,
                )
                if (recipe.version.isNotBlank()) {
                    ModelBadgePill(
                        text = "v${recipe.version.removePrefix("v")}",
                        color = SubcolabColors.SagePrimary,
                    )
                }
                if (recipe.speedNote.isNotBlank()) {
                    ModelBadgePill(text = recipe.speedNote, color = SubcolabColors.SubtitleYellow)
                }
                if (recipe.isJapaneseOnly) {
                    ModelBadgePill(text = "Japanese Only", color = SubcolabColors.GpuCyan)
                } else {
                    ModelBadgePill(text = recipe.languagesLabel, color = SubcolabColors.SkyTextStrong)
                }
                if (recipe.asrOnlyRequiresTranslator) {
                    ModelBadgePill(text = "ASR Only — requires Translator", color = SubcolabColors.SubtitleYellow)
                }
                if (recipe.vramNote.isNotBlank()) {
                    ModelBadgePill(text = recipe.vramNote, color = SubcolabColors.TextSecondary)
                }
            }

            autoPairedNote?.let { note ->
                Text(text = note, color = SubcolabColors.GpuCyan, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            }
            if (recipe.promptFormatNotes.isNotBlank()) {
                Text(
                    text = recipe.promptFormatNotes,
                    color = SubcolabColors.TextSecondary,
                    fontSize = 10.sp,
                    lineHeight = 14.sp,
                )
            }
        }
    }
}

@Composable
private fun ModelBadgePill(text: String, color: Color) {
    Surface(
        color = color.copy(alpha = 0.14f),
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(0.5.dp, color.copy(alpha = 0.45f)),
    ) {
        Text(
            text = text,
            color = color,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun VaultPinUnlockOrSetupDialog(
    hasCustomPin: Boolean,
    onUnlockWithPin: (String) -> Boolean,
    onSetupPinAndUnlock: (String) -> Boolean,
    onDismiss: () -> Unit,
) {
    var pinInput by remember { mutableStateOf("") }
    var confirmInput by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = SubcolabColors.SurfaceDark,
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.dp, SubcolabColors.BorderSubtle),
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Lock, contentDescription = null, tint = SubcolabColors.SubtitleYellow)
                    Text(
                        text = if (hasCustomPin) "Unlock Hidden Video Vault" else "Create Hidden Vault PIN",
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                Text(
                    text = if (hasCustomPin) {
                        "Enter your Vault PIN (4–8 digits)."
                    } else {
                        "Set a 4–8 digit Vault PIN to unlock hidden videos."
                    },
                    fontSize = 12.sp,
                    color = SubcolabColors.TextSecondary,
                )
                OutlinedTextField(
                    value = pinInput,
                    onValueChange = {
                        pinInput = it.filter(Char::isDigit).take(8)
                        errorMsg = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(if (hasCustomPin) "Vault PIN" else "New PIN (4–8 digits)") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                )
                if (!hasCustomPin) {
                    OutlinedTextField(
                        value = confirmInput,
                        onValueChange = {
                            confirmInput = it.filter(Char::isDigit).take(8)
                            errorMsg = null
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Confirm PIN") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    )
                }
                errorMsg?.let { Text(it, color = SubcolabColors.DangerRed, fontSize = 12.sp) }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("Cancel", color = SubcolabColors.TextSecondary) }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = {
                            if (hasCustomPin || (confirmInput.isEmpty() && VaultPinCrypto.verifyPinAgainstRecord(pinInput, null, null))) {
                                if (!onUnlockWithPin(pinInput)) {
                                    errorMsg = "Incorrect PIN. Please try again."
                                }
                            } else {
                                when {
                                    !VaultPinCrypto.isValidPinFormat(pinInput) -> errorMsg = "PIN must be 4–8 digits."
                                    pinInput != confirmInput -> errorMsg = "PINs do not match."
                                    !onSetupPinAndUnlock(pinInput) -> errorMsg = "Could not save PIN."
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SubcolabColors.SubtitleYellow,
                            contentColor = SubcolabColors.Obsidian,
                        ),
                    ) {
                        Text(if (hasCustomPin) "Unlock" else "Save & Unlock", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun VaultPinChangeDialog(
    hasCustomPin: Boolean,
    onSetupNewPin: (String) -> Boolean,
    onChangeExistingPin: (String, String) -> Boolean,
    onDismiss: () -> Unit,
) {
    var currentPin by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = SubcolabColors.SurfaceDark,
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.dp, SubcolabColors.BorderSubtle),
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = if (hasCustomPin) "Change Hidden Vault PIN" else "Create Hidden Vault PIN",
                    style = MaterialTheme.typography.titleMedium,
                )
                if (hasCustomPin) {
                    Text(
                        text = "Verify your current PIN.",
                        fontSize = 12.sp,
                        color = SubcolabColors.TextSecondary,
                    )
                    OutlinedTextField(
                        value = currentPin,
                        onValueChange = {
                            currentPin = it.filter(Char::isDigit).take(8)
                            errorMsg = null
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Current PIN") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    )
                }
                OutlinedTextField(
                    value = newPin,
                    onValueChange = {
                        newPin = it.filter(Char::isDigit).take(8)
                        errorMsg = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("New PIN (4–8 digits)") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                )
                OutlinedTextField(
                    value = confirmPin,
                    onValueChange = {
                        confirmPin = it.filter(Char::isDigit).take(8)
                        errorMsg = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Confirm New PIN") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                )
                errorMsg?.let { Text(it, color = SubcolabColors.DangerRed, fontSize = 12.sp) }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("Cancel", color = SubcolabColors.TextSecondary) }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = {
                            when {
                                !VaultPinCrypto.isValidPinFormat(newPin) -> errorMsg = "New PIN must be 4–8 digits."
                                newPin != confirmPin -> errorMsg = "New PINs do not match."
                                hasCustomPin -> {
                                    if (!onChangeExistingPin(currentPin, newPin)) {
                                        errorMsg = "Current/Master PIN incorrect."
                                    }
                                }
                                else -> {
                                    if (!onSetupNewPin(newPin)) errorMsg = "Could not save PIN."
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SubcolabColors.GpuCyan,
                            contentColor = SubcolabColors.Obsidian,
                        ),
                    ) {
                        Text("Save PIN", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddCustomHuggingFaceModelDialog(
    onResolveHuggingFaceModel: (String, ModelRole, (Result<ColabModelRecipe>) -> Unit) -> Unit,
    onSaveRecipe: (ColabModelRecipe, Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var repoUrlInput by remember { mutableStateOf("") }
    var preferredRole by remember { mutableStateOf(ModelRole.TRANSLATE) }
    var isResolving by remember { mutableStateOf(false) }
    var resolveError by remember { mutableStateOf<String?>(null) }

    var resolvedRecipe by remember { mutableStateOf<ColabModelRecipe?>(null) }
    var displayNameInput by remember { mutableStateOf("") }
    var roleState by remember { mutableStateOf(ModelRole.TRANSLATE) }
    var adapterState by remember { mutableStateOf(ModelAdapterType.HF_CAUSAL_MT) }
    var languagesInput by remember { mutableStateOf("") }
    var isJapaneseOnlyState by remember { mutableStateOf(false) }
    var asrOnlyState by remember { mutableStateOf(false) }
    var uncensoredState by remember { mutableStateOf(true) }
    var ggufInput by remember { mutableStateOf("") }
    var dtypeInput by remember { mutableStateOf("float16") }
    var pipInput by remember { mutableStateOf("") }
    var promptTemplateInput by remember { mutableStateOf("") }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = SubcolabColors.SurfaceDark,
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.dp, SubcolabColors.BorderSubtle),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 620.dp),
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Add Custom Hugging Face Model",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = "Enter a Hugging Face or GitHub repo URL or `owner/repo`. Resolves pipeline, GGUF quants, dtype, and Colab worker adapter automatically.",
                    fontSize = 11.sp,
                    color = SubcolabColors.TextSecondary,
                )
                OutlinedTextField(
                    value = repoUrlInput,
                    onValueChange = {
                        repoUrlInput = it
                        resolveError = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("HF / GitHub Repo or URL") },
                    placeholder = { Text("https://huggingface.co/owner/model-name") },
                    singleLine = true,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ModelRole.entries.forEach { role ->
                        FilterChip(
                            selected = preferredRole == role,
                            onClick = { preferredRole = role },
                            label = { Text(role.label, fontSize = 11.sp) },
                        )
                    }
                }
                Button(
                    onClick = {
                        isResolving = true
                        resolveError = null
                        onResolveHuggingFaceModel(repoUrlInput, preferredRole) { result ->
                            isResolving = false
                            result.onSuccess { r ->
                                resolvedRecipe = r
                                displayNameInput = r.displayName
                                roleState = r.role
                                adapterState = r.adapterType
                                languagesInput = r.languagesLabel
                                isJapaneseOnlyState = r.isJapaneseOnly
                                asrOnlyState = r.asrOnlyRequiresTranslator
                                uncensoredState = r.uncensored
                                ggufInput = r.ggufFilename.orEmpty()
                                dtypeInput = r.torchDtype
                                pipInput = r.pipPackages.joinToString(", ")
                                promptTemplateInput = r.promptTemplate
                            }.onFailure { err ->
                                resolveError = err.message ?: "Failed to resolve Hugging Face repository."
                            }
                        }
                    },
                    enabled = repoUrlInput.isNotBlank() && !isResolving,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SubcolabColors.GpuCyan,
                        contentColor = SubcolabColors.Obsidian,
                    ),
                ) {
                    if (isResolving) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = SubcolabColors.Obsidian)
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(if (isResolving) "Resolving..." else "Resolve Model Info", fontWeight = FontWeight.Bold)
                }

                resolveError?.let { Text(it, color = SubcolabColors.DangerRed, fontSize = 12.sp) }

                resolvedRecipe?.let { base ->
                    HorizontalDivider(color = SubcolabColors.BorderSubtle)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Editable Model Info Card", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = SubcolabColors.SubtitleYellow)
                        if (base.version.isNotBlank()) {
                            ModelBadgePill(
                                text = "v${base.version.removePrefix("v")}",
                                color = SubcolabColors.SagePrimary,
                            )
                        }
                    }
                    OutlinedTextField(
                        value = displayNameInput,
                        onValueChange = { displayNameInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Display Name") },
                        singleLine = true,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ModelRole.entries.forEach { r ->
                            FilterChip(
                                selected = roleState == r,
                                onClick = { roleState = r },
                                label = { Text(r.label, fontSize = 11.sp) },
                            )
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val relevantAdapters = if (roleState == ModelRole.TRANSCRIBE) {
                            listOf(
                                ModelAdapterType.FASTER_WHISPER,
                                ModelAdapterType.WHISPER_JAV,
                                ModelAdapterType.HF_ASR_PIPELINE,
                            )
                        } else {
                            listOf(
                                ModelAdapterType.LLAMA_CPP_GGUF,
                                ModelAdapterType.HF_SEQ2SEQ_MT,
                                ModelAdapterType.HF_CAUSAL_MT,
                            )
                        }
                        relevantAdapters.forEach { ad ->
                            FilterChip(
                                selected = adapterState == ad,
                                onClick = { adapterState = ad },
                                label = { Text(ad.label, fontSize = 10.sp) },
                            )
                        }
                    }
                    OutlinedTextField(
                        value = languagesInput,
                        onValueChange = { languagesInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Languages Label") },
                        singleLine = true,
                    )
                    SettingsToggleRow(
                        title = "Japanese Only",
                        subtitle = "Marks model specialized for Japanese audio/text",
                        checked = isJapaneseOnlyState,
                        activeTrackColor = SubcolabColors.GpuCyan,
                        onCheckedChange = { isJapaneseOnlyState = it },
                    )
                    if (roleState == ModelRole.TRANSCRIBE) {
                        SettingsToggleRow(
                            title = "ASR Only (Requires Translator)",
                            subtitle = "Pairs automatically with Gemini Text Translate (or a custom translator)",
                            checked = asrOnlyState,
                            activeTrackColor = SubcolabColors.SubtitleYellow,
                            onCheckedChange = { asrOnlyState = it },
                        )
                    }
                    SettingsToggleRow(
                        title = "Uncensored Local Model",
                        subtitle = "Runs privately in Colab without cloud content filters",
                        checked = uncensoredState,
                        activeTrackColor = SubcolabColors.SuccessGreen,
                        onCheckedChange = { uncensoredState = it },
                    )
                    if (adapterState == ModelAdapterType.LLAMA_CPP_GGUF) {
                        OutlinedTextField(
                            value = ggufInput,
                            onValueChange = { ggufInput = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("GGUF File Pattern") },
                            placeholder = { Text("*Q4_K_M*.gguf") },
                            singleLine = true,
                        )
                    }
                    OutlinedTextField(
                        value = dtypeInput,
                        onValueChange = { dtypeInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("torch_dtype (float16 / float32)") },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = pipInput,
                        onValueChange = { pipInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Pip Dependencies (comma separated)") },
                    )
                    if (adapterState == ModelAdapterType.HF_CAUSAL_MT) {
                        OutlinedTextField(
                            value = promptTemplateInput,
                            onValueChange = { promptTemplateInput = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Prompt Template ({source_text})") },
                        )
                    }

                    val buildFinalRecipe = {
                        base.copy(
                            displayName = displayNameInput.trim().ifBlank { base.displayName },
                            role = roleState,
                            adapterType = adapterState,
                            languagesLabel = languagesInput.trim().ifBlank { base.languagesLabel },
                            isJapaneseOnly = isJapaneseOnlyState,
                            asrOnlyRequiresTranslator = asrOnlyState,
                            uncensored = uncensoredState,
                            ggufFilename = ggufInput.trim().takeIf { it.isNotEmpty() },
                            torchDtype = dtypeInput.trim().ifBlank { "float16" },
                            pipPackages = pipInput.split(',').map { it.trim() }.filter { it.isNotEmpty() },
                            promptTemplate = promptTemplateInput,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = { onSaveRecipe(buildFinalRecipe(), false) },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Save", fontSize = 12.sp)
                        }
                        Button(
                            onClick = { onSaveRecipe(buildFinalRecipe(), true) },
                            modifier = Modifier.weight(1.4f),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = SubcolabColors.SagePrimary,
                                contentColor = Color.White,
                            ),
                        ) {
                            Text("Save & Set Default", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) {
                        Text("Close", color = SubcolabColors.TextSecondary)
                    }
                }
            }
        }
    }
}
