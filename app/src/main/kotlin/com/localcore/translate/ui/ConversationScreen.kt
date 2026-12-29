package com.localcore.translate.ui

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.ScreenRotation
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.localcore.translate.data.ConversationTurn
import com.localcore.translate.data.SupportedLanguages
import com.localcore.translate.data.TranslateLanguage

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConversationTab(
    state: TranslateUiState,
    onPickLangA: () -> Unit,
    onPickLangB: () -> Unit,
    onToggleMic: (Int) -> Unit,
    onToggleFlip: () -> Unit,
    onClear: () -> Unit,
    onSpeak: (String, TranslateLanguage) -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Conversation") },
            actions = {
                IconButton(onClick = onToggleFlip) {
                    Icon(
                        Icons.Outlined.ScreenRotation,
                        contentDescription = "Face-to-face mode",
                        tint = if (state.convFlippedTop) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (state.convTurns.isNotEmpty()) {
                    IconButton(onClick = onClear) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Clear conversation")
                    }
                }
            },
        )

        // Conversation turns feed (optional 180-degree split when face-to-face is toggled)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            if (state.convTurns.isEmpty() && state.convLiveTranscript.isBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            Icons.Outlined.Forum,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.65f),
                            modifier = Modifier.size(52.dp),
                        )
                        Spacer(Modifier.height(14.dp))
                        Text("Tap a microphone to speak", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Take turns speaking in ${state.convLangA.name} and ${state.convLangB.name}.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(state.convTurns, key = { it.id }) { turn ->
                        ConversationTurnCard(
                            turn = turn,
                            showTransliteration = state.showTransliteration,
                            flipOtherSide = state.convFlippedTop && turn.speakerSide == 0,
                            onSpeak = onSpeak,
                        )
                    }
                    if (state.convLiveTranscript.isNotBlank()) {
                        item {
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = state.convLiveTranscript,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(16.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        // Bottom Dual-Language Mic Dock
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ConversationMicControl(
                    language = state.convLangA,
                    isListening = state.convListeningSide == 0,
                    onPickLanguage = onPickLangA,
                    onToggleMic = { onToggleMic(0) },
                    modifier = Modifier.weight(1f),
                )
                ConversationMicControl(
                    language = state.convLangB,
                    isListening = state.convListeningSide == 1,
                    onPickLanguage = onPickLangB,
                    onToggleMic = { onToggleMic(1) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun ConversationTurnCard(
    turn: ConversationTurn,
    showTransliteration: Boolean,
    flipOtherSide: Boolean,
    onSpeak: (String, TranslateLanguage) -> Unit,
) {
    val isSideA = turn.speakerSide == 0
    val dstLang = SupportedLanguages.byCode(turn.targetCode)
    val containerColor = if (isSideA) {
        MaterialTheme.colorScheme.surfaceContainerLow
    } else {
        MaterialTheme.colorScheme.primaryContainer
    }
    val contentColor = if (isSideA) {
        MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.onPrimaryContainer
    }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = containerColor,
        modifier = Modifier
            .fillMaxWidth()
            .rotate(if (flipOtherSide) 180f else 0f),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = turn.originalText,
                style = MaterialTheme.typography.bodyMedium,
                color = contentColor.copy(alpha = 0.72f),
            )
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = turn.translatedText,
                        style = MaterialTheme.typography.titleLarge,
                        color = contentColor,
                    )
                    if (showTransliteration && turn.transliteration.isNotBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = turn.transliteration,
                            style = MaterialTheme.typography.bodySmall,
                            color = contentColor.copy(alpha = 0.75f),
                        )
                    }
                }
                IconButton(onClick = { onSpeak(turn.translatedText, dstLang) }) {
                    Icon(
                        Icons.AutoMirrored.Outlined.VolumeUp,
                        contentDescription = "Listen",
                        tint = contentColor,
                    )
                }
            }
        }
    }
}

@Composable
private fun ConversationMicControl(
    language: TranslateLanguage,
    isListening: Boolean,
    onPickLanguage: () -> Unit,
    onToggleMic: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(
            shape = CircleShape,
            color = if (isListening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .size(62.dp)
                .clickable { onToggleMic() },
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (isListening) Icons.Outlined.Stop else Icons.Outlined.Mic,
                    contentDescription = if (isListening) "Stop" else "Speak ${language.name}",
                    tint = if (isListening) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(28.dp),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = if (isListening) "Listening…" else language.name,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .clickable { onPickLanguage() }
                .padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}
