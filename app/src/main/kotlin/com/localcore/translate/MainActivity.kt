package com.localcore.translate

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.localcore.sdk.Capability
import com.localcore.sdk.FeatureStatus
import com.localcore.sdk.LocalCoreClient
import com.localcore.translate.data.SupportedLanguages
import com.localcore.translate.data.TranslateLanguage
import com.localcore.translate.data.TranslationEntry
import com.localcore.translate.data.TranslationRegister
import com.localcore.translate.ui.ConversationTab
import com.localcore.translate.ui.LocalTranslateTheme
import com.localcore.translate.ui.TranslateUiState
import com.localcore.translate.ui.TranslateViewModel
import java.io.File

private enum class LanguagePickerTarget {
    NONE,
    SOURCE,
    TARGET,
    CONV_A,
    CONV_B,
}

class MainActivity : ComponentActivity() {
    private val viewModel: TranslateViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntent(intent)
        setContent {
            LocalTranslateTheme {
                val state by viewModel.state.collectAsStateWithLifecycle()
                LocalTranslateApp(state = state, vm = viewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshCapabilities()
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            Intent.ACTION_PROCESS_TEXT -> {
                val selected = intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString().orEmpty()
                if (selected.isNotBlank()) viewModel.handleIncomingText(selected)
            }
            Intent.ACTION_SEND -> {
                if (intent.type?.startsWith("image/") == true) {
                    val uri = if (Build.VERSION.SDK_INT >= 33) {
                        intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(Intent.EXTRA_STREAM)
                    }
                    if (uri != null) viewModel.translateImageUri(uri)
                } else {
                    val shared = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
                    if (shared.isNotBlank()) viewModel.handleIncomingText(shared)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LocalTranslateApp(
    state: TranslateUiState,
    vm: TranslateViewModel,
) {
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var pickerTarget by remember { mutableStateOf(LanguagePickerTarget.NONE) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var showPhotoSourceDialog by remember { mutableStateOf(false) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
    var pendingMicAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    LaunchedEffect(state.snackbarMessage) {
        if (state.snackbarMessage.isNotBlank()) {
            snackbarHostState.showSnackbar(state.snackbarMessage)
            vm.clearSnackbar()
        }
    }

    val micPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            pendingMicAction?.invoke()
        } else {
            Toast.makeText(context, "Microphone permission is required for voice input", Toast.LENGTH_SHORT).show()
        }
        pendingMicAction = null
    }

    val galleryPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            selectedTab = 0
            vm.translateImageUri(uri)
        }
    }

    val takePictureLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
        val uri = pendingCameraUri
        pendingCameraUri = null
        if (saved && uri != null) {
            selectedTab = 0
            vm.translateImageUri(uri)
        }
    }

    fun launchCameraCapture() {
        val dir = File(context.cacheDir, "captures").apply { mkdirs() }
        val file = File(dir, "translate_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(context, "com.localcore.translate.fileprovider", file)
        pendingCameraUri = uri
        takePictureLauncher.launch(uri)
    }

    val cameraPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            launchCameraCapture()
        } else {
            Toast.makeText(context, "Camera permission is required to take a photo", Toast.LENGTH_SHORT).show()
        }
    }

    fun runWithMicPermission(action: () -> Unit) {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            action()
        } else {
            pendingMicAction = action
            micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    fun openLocalCoreSetup(cap: Capability) {
        runCatching { context.startActivity(LocalCoreClient.createSetupIntent(cap)) }
            .onFailure {
                Toast.makeText(context, "Install LocalCore to manage on-device models", Toast.LENGTH_LONG).show()
            }
    }

    if (showPhotoSourceDialog) {
        AlertDialog(
            onDismissRequest = { showPhotoSourceDialog = false },
            title = { Text("Translate photo") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            showPhotoSourceDialog = false
                            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                            if (granted) launchCameraCapture() else cameraPermLauncher.launch(Manifest.permission.CAMERA)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Outlined.PhotoCamera, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Take photo")
                    }
                    OutlinedButton(
                        onClick = {
                            showPhotoSourceDialog = false
                            galleryPicker.launch(arrayOf("image/*"))
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Outlined.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Choose from gallery")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showPhotoSourceDialog = false }) { Text("Cancel") }
            },
        )
    }

    if (pickerTarget != LanguagePickerTarget.NONE) {
        val includeAuto = pickerTarget == LanguagePickerTarget.SOURCE
        val currentCode = when (pickerTarget) {
            LanguagePickerTarget.SOURCE -> state.sourceLang.code
            LanguagePickerTarget.TARGET -> state.targetLang.code
            LanguagePickerTarget.CONV_A -> state.convLangA.code
            LanguagePickerTarget.CONV_B -> state.convLangB.code
            LanguagePickerTarget.NONE -> ""
        }
        LanguagePickerSheet(
            includeAuto = includeAuto,
            selectedCode = currentCode,
            onSelect = { lang ->
                when (pickerTarget) {
                    LanguagePickerTarget.SOURCE -> vm.setSourceLanguage(lang)
                    LanguagePickerTarget.TARGET -> vm.setTargetLanguage(lang)
                    LanguagePickerTarget.CONV_A -> vm.setConvLanguage(0, lang)
                    LanguagePickerTarget.CONV_B -> vm.setConvLanguage(1, lang)
                    LanguagePickerTarget.NONE -> Unit
                }
                pickerTarget = LanguagePickerTarget.NONE
            },
            onDismiss = { pickerTarget = LanguagePickerTarget.NONE },
        )
    }

    if (state.showExplainSheet) {
        ModalBottomSheet(onDismissRequest = { vm.dismissExplainSheet() }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .padding(bottom = 28.dp),
            ) {
                Text("Notes & phrasing", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(10.dp))
                if (state.isExplaining) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(12.dp))
                }
                Text(
                    text = state.explanationText.ifBlank { "Analyzing phrasing…" },
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                )
            }
        }
    }

    if (showSettingsSheet) {
        SettingsBottomSheet(
            state = state,
            onToggleTransliteration = { vm.setShowTransliteration(it) },
            onToggleAutoSpeak = { vm.setAutoSpeakConversation(it) },
            onOpenSetup = { cap ->
                showSettingsSheet = false
                openLocalCoreSetup(cap)
            },
            onClearHistory = {
                showSettingsSheet = false
                vm.clearRecentHistory()
            },
            onDismiss = { showSettingsSheet = false },
        )
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Outlined.Translate, contentDescription = null) },
                    label = { Text("Translate") },
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Outlined.Forum, contentDescription = null) },
                    label = { Text("Conversation") },
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Outlined.BookmarkBorder, contentDescription = null) },
                    label = { Text("Saved") },
                )
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            when (selectedTab) {
                0 -> TranslateTab(
                    state = state,
                    vm = vm,
                    onPickSource = { pickerTarget = LanguagePickerTarget.SOURCE },
                    onPickTarget = { pickerTarget = LanguagePickerTarget.TARGET },
                    onMicClick = { runWithMicPermission { vm.toggleTranslateMic() } },
                    onPhotoClick = { showPhotoSourceDialog = true },
                    onOpenSettings = { showSettingsSheet = true },
                    onOpenSetup = { openLocalCoreSetup(it) },
                )
                1 -> ConversationTab(
                    state = state,
                    onPickLangA = { pickerTarget = LanguagePickerTarget.CONV_A },
                    onPickLangB = { pickerTarget = LanguagePickerTarget.CONV_B },
                    onToggleMic = { side -> runWithMicPermission { vm.toggleConversationMic(side) } },
                    onToggleFlip = { vm.toggleConversationFlip() },
                    onClear = { vm.clearConversation() },
                    onSpeak = { txt, lang -> vm.speakText(txt, lang) },
                )
                else -> SavedAndHistoryTab(
                    state = state,
                    vm = vm,
                    onOpenEntry = { entry ->
                        vm.openHistoryEntry(entry)
                        selectedTab = 0
                    },
                )
            }
        }
    }
}

// -----------------------------------------------------------------------------
// 1. TRANSLATE TAB — Calm Material You Source & Tinted Target Cards
// -----------------------------------------------------------------------------
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TranslateTab(
    state: TranslateUiState,
    vm: TranslateViewModel,
    onPickSource: () -> Unit,
    onPickTarget: () -> Unit,
    onMicClick: () -> Unit,
    onPhotoClick: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSetup: (Capability) -> Unit,
) {
    val context = LocalContext.current
    var swapTurns by remember { mutableFloatStateOf(0f) }
    val swapRotation by animateFloatAsState(targetValue = swapTurns * 180f, label = "swap_rot")
    var dismissedSetup by rememberSaveable { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Translate") },
            actions = {
                IconButton(onClick = onOpenSettings) {
                    Icon(Icons.Outlined.Tune, contentDescription = "Settings")
                }
            },
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (state.statusChecked && state.textStatus != FeatureStatus.AVAILABLE && !dismissedSetup) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Set up offline translation",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                            Text(
                                "Download TranslateGemma or a text model in LocalCore to translate.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
                            )
                        }
                        TextButton(onClick = { onOpenSetup(Capability.TEXT) }) {
                            Text("Set up")
                        }
                        IconButton(onClick = { dismissedSetup = true }) {
                            Icon(Icons.Outlined.Close, contentDescription = "Dismiss", modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            // Floating Language Bar
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LanguageChipButton(
                        label = state.sourceLang.name,
                        onClick = onPickSource,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = {
                            swapTurns += 1f
                            vm.swapLanguages()
                        },
                    ) {
                        Icon(
                            Icons.Outlined.SwapHoriz,
                            contentDescription = "Swap languages",
                            modifier = Modifier.rotate(swapRotation),
                        )
                    }
                    LanguageChipButton(
                        label = state.targetLang.name,
                        onClick = onPickTarget,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // Source Input Card
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = if (state.sourceLang.isAuto) "Source" else state.sourceLang.name,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        if (state.sourceText.isNotEmpty()) {
                            IconButton(
                                onClick = { vm.updateSourceText("") },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(Icons.Outlined.Close, contentDescription = "Clear", modifier = Modifier.size(18.dp))
                            }
                        } else {
                            TextButton(
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    val clip = cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                                    if (clip.isNotBlank()) {
                                        vm.updateSourceText(clip)
                                        vm.translateCurrent()
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Icon(Icons.Outlined.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Paste")
                            }
                        }
                    }

                    OutlinedTextField(
                        value = state.sourceText,
                        onValueChange = { vm.updateSourceText(it) },
                        placeholder = {
                            Text(
                                "Enter text",
                                style = MaterialTheme.typography.headlineSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            )
                        },
                        textStyle = MaterialTheme.typography.headlineSmall,
                        minLines = 3,
                        maxLines = 8,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { vm.translateCurrent() }),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color.Transparent,
                            unfocusedBorderColor = Color.Transparent,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilledTonalIconButton(
                            onClick = onMicClick,
                            colors = if (state.isListeningMic) {
                                IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = MaterialTheme.colorScheme.error,
                                    contentColor = MaterialTheme.colorScheme.onError,
                                )
                            } else {
                                IconButtonDefaults.filledTonalIconButtonColors()
                            },
                        ) {
                            Icon(
                                if (state.isListeningMic) Icons.Outlined.Stop else Icons.Outlined.Mic,
                                contentDescription = if (state.isListeningMic) "Stop listening" else "Voice input",
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        FilledTonalIconButton(onClick = onPhotoClick) {
                            Icon(Icons.Outlined.CameraAlt, contentDescription = "Translate photo")
                        }
                        Spacer(Modifier.weight(1f))
                        if (state.sourceText.isNotBlank()) {
                            Button(
                                onClick = { vm.translateCurrent() },
                                enabled = !state.isTranslating,
                            ) {
                                Text(if (state.isTranslating) "Translating…" else "Translate")
                            }
                        }
                    }
                }
            }

            if (state.isTranslating) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp),
                )
            }

            // Translated Output Card (distinct tinted tonal surface)
            if (state.translatedText.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = state.targetLang.name,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                onClick = { vm.speakText(state.translatedText, state.targetLang) },
                                modifier = Modifier.size(36.dp),
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Outlined.VolumeUp,
                                    contentDescription = "Listen",
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                            IconButton(
                                onClick = { vm.toggleSaveCurrent() },
                                modifier = Modifier.size(36.dp),
                            ) {
                                Icon(
                                    imageVector = if (state.isCurrentSaved) Icons.Outlined.Star else Icons.Outlined.StarOutline,
                                    contentDescription = if (state.isCurrentSaved) "Saved" else "Save",
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }

                        Spacer(Modifier.height(6.dp))
                        SelectionContainer {
                            Text(
                                text = state.translatedText,
                                style = MaterialTheme.typography.headlineSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }

                        if (state.showTransliteration && state.transliteration.isNotBlank()) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = state.transliteration,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f),
                            )
                        }

                        // Register switcher for languages with formal/casual distinction (ES, RU, DE, FR, etc.)
                        if (state.targetLang.supportsRegister) {
                            Spacer(Modifier.height(14.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TranslationRegister.entries.forEach { reg ->
                                    FilterChip(
                                        selected = state.register == reg,
                                        onClick = { vm.setRegister(reg) },
                                        label = { Text(reg.label) },
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(12.dp))
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.14f),
                        )
                        Spacer(Modifier.height(6.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TextButton(onClick = { vm.explainCurrentTranslation() }) {
                                Icon(
                                    Icons.Outlined.AutoAwesome,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Explain", color = MaterialTheme.colorScheme.onPrimaryContainer)
                            }
                            Spacer(Modifier.weight(1f))
                            IconButton(
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("Translation", state.translatedText))
                                    Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                                },
                            ) {
                                Icon(
                                    Icons.Outlined.ContentCopy,
                                    contentDescription = "Copy",
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                            IconButton(
                                onClick = {
                                    val intent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, state.translatedText)
                                    }
                                    context.startActivity(Intent.createChooser(intent, "Share translation"))
                                },
                            ) {
                                Icon(
                                    Icons.Outlined.Share,
                                    contentDescription = "Share",
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun LanguageChipButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = Color.Transparent,
        modifier = modifier.clickable { onClick() },
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// -----------------------------------------------------------------------------
// 3. SAVED & RECENT HISTORY TAB
// -----------------------------------------------------------------------------
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SavedAndHistoryTab(
    state: TranslateUiState,
    vm: TranslateViewModel,
    onOpenEntry: (TranslationEntry) -> Unit,
) {
    val context = LocalContext.current
    var subView by rememberSaveable { mutableIntStateOf(0) } // 0 = Saved, 1 = Recent
    val entries = if (subView == 0) state.savedEntries else state.recentEntries

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(title = { Text("Saved") })

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = subView == 0,
                        onClick = { subView = 0 },
                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                        label = { Text("Phrasebook") },
                    )
                    SegmentedButton(
                        selected = subView == 1,
                        onClick = { subView = 1 },
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                        label = { Text("Recent") },
                    )
                }
            }

            item {
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp),
                    ) {
                        Icon(
                            Icons.Outlined.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedTextField(
                            value = state.historySearch,
                            onValueChange = { vm.updateHistorySearch(it) },
                            placeholder = { Text("Search phrases") },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = Color.Transparent,
                                unfocusedBorderColor = Color.Transparent,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                        if (state.historySearch.isNotEmpty()) {
                            IconButton(onClick = { vm.updateHistorySearch("") }) {
                                Icon(Icons.Outlined.Close, contentDescription = "Clear")
                            }
                        }
                    }
                }
            }

            if (entries.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 68.dp, start = 24.dp, end = 24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                if (subView == 0) Icons.Outlined.Bookmark else Icons.Outlined.Translate,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                                modifier = Modifier.size(48.dp),
                            )
                            Spacer(Modifier.height(12.dp))
                            Text(
                                text = if (subView == 0) "No saved phrases yet" else "No recent translations",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = if (subView == 0) {
                                    "Star any translation to keep it in your offline phrasebook."
                                } else {
                                    "Your translations appear here and stay private on your device."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                items(entries, key = { it.id }) { entry ->
                    val dstLang = SupportedLanguages.byCode(entry.targetCode)
                    val srcLang = SupportedLanguages.byCode(entry.sourceCode)
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenEntry(entry) },
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "${if (srcLang.isAuto) "Auto" else srcLang.name} → ${dstLang.name}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(
                                    onClick = { vm.speakText(entry.translatedText, dstLang) },
                                    modifier = Modifier.size(32.dp),
                                ) {
                                    Icon(Icons.AutoMirrored.Outlined.VolumeUp, contentDescription = "Listen", modifier = Modifier.size(18.dp))
                                }
                                IconButton(
                                    onClick = {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        cm.setPrimaryClip(ClipData.newPlainText("Translation", entry.translatedText))
                                        Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                                    },
                                    modifier = Modifier.size(32.dp),
                                ) {
                                    Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy", modifier = Modifier.size(18.dp))
                                }
                                IconButton(
                                    onClick = { vm.toggleSaveEntry(entry.id) },
                                    modifier = Modifier.size(32.dp),
                                ) {
                                    Icon(
                                        imageVector = if (entry.isSaved) Icons.Outlined.Star else Icons.Outlined.StarOutline,
                                        contentDescription = "Save",
                                        tint = if (entry.isSaved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = entry.sourceText,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = entry.translatedText,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (state.showTransliteration && entry.transliteration.isNotBlank()) {
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = entry.transliteration,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// -----------------------------------------------------------------------------
// SHEETS: Language Picker & Settings / Model Overview
// -----------------------------------------------------------------------------
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LanguagePickerSheet(
    includeAuto: Boolean,
    selectedCode: String,
    onSelect: (TranslateLanguage) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(query, includeAuto) { SupportedLanguages.search(query, includeAuto) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
        ) {
            Text(
                "Choose language",
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search languages") },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            LazyColumn(
                modifier = Modifier.height(420.dp),
            ) {
                items(filtered, key = { it.code }) { lang ->
                    val isSelected = lang.code == selectedCode
                    ListItem(
                        headlineContent = {
                            Text(
                                lang.name,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        },
                        supportingContent = if (!lang.isAuto && lang.nativeName != lang.name) {
                            { Text(lang.nativeName) }
                        } else {
                            null
                        },
                        trailingContent = if (isSelected) {
                            { Icon(Icons.Outlined.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary) }
                        } else {
                            null
                        },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable { onSelect(lang) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsBottomSheet(
    state: TranslateUiState,
    onToggleTransliteration: (Boolean) -> Unit,
    onToggleAutoSpeak: (Boolean) -> Unit,
    onOpenSetup: (Capability) -> Unit,
    onClearHistory: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
        ) {
            Text(
                "Translate settings",
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
            Spacer(Modifier.height(8.dp))

            ListItem(
                headlineContent = { Text("Show pronunciation") },
                supportingContent = { Text("Display Latin transliteration for Cyrillic, Greek, Arabic, and Asian scripts") },
                trailingContent = {
                    Switch(checked = state.showTransliteration, onCheckedChange = onToggleTransliteration)
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            )
            ListItem(
                headlineContent = { Text("Speak replies in conversation") },
                supportingContent = { Text("Automatically read translations aloud via your offline TTS voice") },
                trailingContent = {
                    Switch(checked = state.autoSpeakConversation, onCheckedChange = onToggleAutoSpeak)
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            )

            HorizontalDivider(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp))

            ListItem(
                headlineContent = { Text("Translation model") },
                supportingContent = {
                    Text(if (state.textStatus == FeatureStatus.AVAILABLE) "Ready (LocalCore)" else "Set up TranslateGemma or Text model")
                },
                leadingContent = { Icon(Icons.Outlined.Translate, contentDescription = null) },
                trailingContent = { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.clickable { onOpenSetup(Capability.TEXT) },
            )
            ListItem(
                headlineContent = { Text("Voice recognition") },
                supportingContent = {
                    Text(if (state.speechStatus == FeatureStatus.AVAILABLE) "Ready (Parakeet / Speech)" else "Set up multilingual speech model")
                },
                leadingContent = { Icon(Icons.Outlined.Mic, contentDescription = null) },
                trailingContent = { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.clickable { onOpenSetup(Capability.SPEECH) },
            )
            ListItem(
                headlineContent = { Text("Photo translation") },
                supportingContent = {
                    Text(if (state.visionStatus == FeatureStatus.AVAILABLE) "Ready (Vision)" else "Set up Vision add-on in LocalCore")
                },
                leadingContent = { Icon(Icons.Outlined.CameraAlt, contentDescription = null) },
                trailingContent = { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.clickable { onOpenSetup(Capability.VISION) },
            )

            HorizontalDivider(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp))

            ListItem(
                headlineContent = { Text("Clear recent history") },
                supportingContent = { Text("Keeps starred phrases in your phrasebook") },
                leadingContent = { Icon(Icons.Outlined.DeleteOutline, contentDescription = null) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.clickable { onClearHistory() },
            )
            ListItem(
                headlineContent = { Text("On-device privacy") },
                supportingContent = {
                    val detail = if (state.lastMetricsDetail.isNotBlank()) {
                        "No network permission • Last run: ${state.lastMetricsDetail}"
                    } else {
                        "No network permission. Text, voice, and photos never leave your phone."
                    }
                    Text(detail)
                },
                leadingContent = { Icon(Icons.Outlined.Lock, contentDescription = null) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            )
        }
    }
}
