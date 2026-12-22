package com.example.ui.library

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.data.models.LocalAudioItem
import com.example.data.tts.PlayerState
import com.example.i18n.LocalAppStrings
import com.example.ui.MainViewModel
import com.example.ui.components.ProAudioPlayerCard

@Composable
fun LibraryScreen(
    items: List<LocalAudioItem>,
    playerState: PlayerState,
    viewModel: MainViewModel,
    onLoadToStudio: () -> Unit,
    modifier: Modifier = Modifier
) {
    val s = LocalAppStrings.current
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var filterLang by remember { mutableStateOf("all") }

    val filteredItems by remember(items, query, filterLang) {
        derivedStateOf {
            val q = query.trim().lowercase()
            items.filter { item ->
                val langOk = filterLang == "all" || item.detectedLanguage == filterLang
                val queryOk = q.isBlank() ||
                    item.title.lowercase().contains(q) ||
                    item.text.lowercase().contains(q) ||
                    item.voiceLabel.lowercase().contains(q)
                langOk && queryOk
            }
        }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 840.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = s.libraryTitle,
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold)
            )

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("library_search_field"),
                placeholder = { Text(s.librarySearchHint) },
                leadingIcon = {
                    Icon(Icons.Rounded.Search, contentDescription = null)
                },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(
                            onClick = { query = "" },
                            modifier = Modifier.testTag("library_search_clear")
                        ) {
                            Icon(Icons.Rounded.Clear, contentDescription = s.clearBtn)
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(16.dp)
            )

            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val filters = listOf(
                    "all" to s.filterAll,
                    "fa" to s.detectedLangFa,
                    "en" to s.detectedLangEn,
                    "mixed" to s.detectedLangMixed
                )
                items(filters) { (key, label) ->
                    FilterChip(
                        selected = filterLang == key,
                        onClick = { filterLang = key },
                        label = { Text(label) },
                        modifier = Modifier.testTag("library_filter_$key")
                    )
                }
            }

            if (filteredItems.isEmpty()) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 24.dp),
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.LibraryMusic,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(44.dp)
                        )
                        Text(
                            text = s.libraryEmptyTitle,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = s.libraryEmptyDesc,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(filteredItems, key = { it.id }) { item ->
                        ProAudioPlayerCard(
                            item = item,
                            playerState = playerState,
                            peaks = viewModel.getPeaks(item),
                            hasLocalFile = viewModel.hasLocalFile(item),
                            onPlayToggle = { viewModel.playItem(item) },
                            onSeek = { frac -> viewModel.playerController.seekTo(frac) },
                            onDownloadWav = { viewModel.exportItem(item, "wav", s.langCode) },
                            onDownloadCompressed = { viewModel.exportItem(item, "mp3", s.langCode) },
                            onShare = {
                                val file = viewModel.audioFileManager.resolveLocalFile(item.localFileName)
                                if (file != null) {
                                    val shareIntent = viewModel.audioFileManager.buildShareIntent(file, item.title)
                                    context.startActivity(Intent.createChooser(shareIntent, s.shareBtn))
                                }
                            },
                            onRegenerate = {
                                viewModel.loadItemIntoStudio(item)
                                onLoadToStudio()
                            },
                            onDelete = { viewModel.deleteItem(item, s.langCode) }
                        )
                    }
                }
            }
        }
    }
}
