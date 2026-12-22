package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.AppPreferences
import com.example.data.configureAppCheck
import com.example.data.local.LocalHistoryStore
import com.example.data.tts.AudioFileManager
import com.example.data.tts.DeviceTtsEngine
import com.example.data.tts.GeminiAiEngine
import com.example.i18n.EnglishStrings
import com.example.i18n.LocalAppStrings
import com.example.i18n.PersianStrings
import com.example.ui.MainViewModel
import com.example.ui.components.FreeBadgePill
import com.example.ui.components.MogapBrandMark
import com.example.ui.library.LibraryScreen
import com.example.ui.studio.StudioScreen
import com.example.ui.theme.MogapVoiceTheme
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

private enum class AppTab {
    STUDIO,
    LIBRARY
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Must initialize App Check before any Firebase AI Logic call or ViewModel creation.
        configureAppCheck(this, intent)
        enableEdgeToEdge()

        val prefs = AppPreferences(applicationContext)

        setContent {
            val isDark by prefs.darkThemeFlow.collectAsStateWithLifecycle(initialValue = true)
            val langCode by prefs.languageFlow.collectAsStateWithLifecycle(initialValue = "fa")
            val strings = if (langCode == "en") EnglishStrings else PersianStrings
            val layoutDir = if (strings.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
            val scope = rememberCoroutineScope()

            CompositionLocalProvider(
                LocalAppStrings provides strings,
                LocalLayoutDirection provides layoutDir
            ) {
                MogapVoiceTheme(darkTheme = isDark) {
                    MogapOpenShell(
                        isDark = isDark,
                        onToggleTheme = { scope.launch { prefs.setDarkTheme(!isDark) } },
                        onToggleLanguage = {
                            scope.launch { prefs.setLanguage(if (langCode == "fa") "en" else "fa") }
                        }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MogapOpenShell(
    isDark: Boolean,
    onToggleTheme: () -> Unit,
    onToggleLanguage: () -> Unit
) {
    val context = LocalContext.current
    val appContext = remember(context) { context.applicationContext }
    val s = LocalAppStrings.current

    val vm: MainViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                val audioFileManager = AudioFileManager(appContext)
                MainViewModel(
                    geminiEngine = GeminiAiEngine(audioFileManager),
                    deviceTtsEngine = DeviceTtsEngine(appContext, audioFileManager),
                    audioFileManager = audioFileManager,
                    historyStore = LocalHistoryStore(appContext)
                )
            }
        }
    )

    val studioState by vm.studioState.collectAsStateWithLifecycle()
    val playerState by vm.playerState.collectAsStateWithLifecycle()
    val history by vm.history.collectAsStateWithLifecycle()

    var currentTab by rememberSaveable { mutableStateOf(AppTab.STUDIO) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(vm) {
        vm.toastEvent.collectLatest { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    BackHandler(enabled = currentTab != AppTab.STUDIO) {
        currentTab = AppTab.STUDIO
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 700.dp

        Scaffold(
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        Row {
                            MogapBrandMark()
                            if (useRail) {
                                Spacer(Modifier.width(12.dp))
                                FreeBadgePill(label = s.freeBadge)
                            }
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = onToggleLanguage,
                            modifier = Modifier.testTag("toggle_language_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Translate,
                                contentDescription = s.languageLabel
                            )
                        }
                        IconButton(
                            onClick = onToggleTheme,
                            modifier = Modifier.testTag("toggle_theme_button")
                        ) {
                            Icon(
                                imageVector = if (isDark) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                                contentDescription = s.darkThemeLabel
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    )
                )
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer
                    ) {
                        NavigationBarItem(
                            selected = currentTab == AppTab.STUDIO,
                            onClick = { currentTab = AppTab.STUDIO },
                            icon = {
                                Icon(
                                    imageVector = if (currentTab == AppTab.STUDIO) Icons.Rounded.GraphicEq
                                    else Icons.Outlined.GraphicEq,
                                    contentDescription = s.navStudio
                                )
                            },
                            label = { Text(s.navStudio) },
                            modifier = Modifier.testTag("nav_studio_tab")
                        )
                        NavigationBarItem(
                            selected = currentTab == AppTab.LIBRARY,
                            onClick = { currentTab = AppTab.LIBRARY },
                            icon = {
                                Icon(
                                    imageVector = if (currentTab == AppTab.LIBRARY) Icons.Rounded.LibraryMusic
                                    else Icons.Outlined.LibraryMusic,
                                    contentDescription = s.navLibrary
                                )
                            },
                            label = { Text(s.navLibrary) },
                            modifier = Modifier.testTag("nav_library_tab")
                        )
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        Spacer(Modifier.padding(top = 12.dp))
                        NavigationRailItem(
                            selected = currentTab == AppTab.STUDIO,
                            onClick = { currentTab = AppTab.STUDIO },
                            icon = {
                                Icon(
                                    imageVector = if (currentTab == AppTab.STUDIO) Icons.Rounded.GraphicEq
                                    else Icons.Outlined.GraphicEq,
                                    contentDescription = s.navStudio
                                )
                            },
                            label = { Text(s.navStudio) },
                            modifier = Modifier.testTag("rail_studio_tab")
                        )
                        NavigationRailItem(
                            selected = currentTab == AppTab.LIBRARY,
                            onClick = { currentTab = AppTab.LIBRARY },
                            icon = {
                                Icon(
                                    imageVector = if (currentTab == AppTab.LIBRARY) Icons.Rounded.LibraryMusic
                                    else Icons.Outlined.LibraryMusic,
                                    contentDescription = s.navLibrary
                                )
                            },
                            label = { Text(s.navLibrary) },
                            modifier = Modifier.testTag("rail_library_tab")
                        )
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    when (currentTab) {
                        AppTab.STUDIO -> StudioScreen(
                            state = studioState,
                            playerState = playerState,
                            viewModel = vm
                        )
                        AppTab.LIBRARY -> LibraryScreen(
                            items = history,
                            playerState = playerState,
                            viewModel = vm,
                            onLoadToStudio = { currentTab = AppTab.STUDIO }
                        )
                    }
                }
            }
        }
    }
}
