package com.lossydragon.modplayer.ui

import android.annotation.SuppressLint
import android.content.pm.ActivityInfo
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.annotation.StringRes
import androidx.compose.animation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.*
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.vector.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.*
import androidx.compose.ui.tooling.preview.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lossydragon.modplayer.R
import com.lossydragon.modplayer.di.appModule
import com.lossydragon.modplayer.player.PlayerViewModel
import com.lossydragon.modplayer.ui.components.AppSnackbarHostState
import com.lossydragon.modplayer.ui.components.PlayerErrorEffect
import com.lossydragon.modplayer.ui.components.collectPref
import com.lossydragon.modplayer.ui.components.rememberAppPreferences
import com.lossydragon.modplayer.ui.screens.browser.FileBrowserScreen
import com.lossydragon.modplayer.ui.screens.composer.ComposerScreen
import com.lossydragon.modplayer.ui.screens.downloads.NavDownloads
import com.lossydragon.modplayer.ui.screens.player.components.MiniPlayerBar
import com.lossydragon.modplayer.ui.screens.playlists.NavPlaylists
import com.lossydragon.modplayer.ui.screens.preferences.NavPreferences
import com.lossydragon.modplayer.ui.theme.AppTheme
import org.koin.android.ext.koin.androidContext
import org.koin.compose.KoinApplicationPreview

private enum class MainTab(
    @param:StringRes val title: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    Browser(R.string.nav_browser, Icons.Filled.Folder, Icons.Outlined.Folder),
    Playlists(
        R.string.nav_playlists,
        Icons.AutoMirrored.Filled.List,
        Icons.AutoMirrored.Outlined.List
    ),
    Downloads(R.string.nav_downloads, Icons.Filled.Download, Icons.Outlined.Download),
    Settings(R.string.nav_settings, Icons.Filled.Settings, Icons.Outlined.Settings),
    Composer(R.string.nav_composer, Icons.Filled.Edit, Icons.Outlined.Edit)
}

/**
 * The tab shell. Tabs are not a nav back stack: NavDisplay drops a popped entry's saved state
 * and ViewModelStore, so switching tabs would reset every tab. Instead the selected tab index is
 * saveable, each tab's content lives in a [SaveableStateHolder] slot that is kept while hidden
 * (sub back stacks, scroll positions), and the tab ViewModels are activity scoped.
 */
@SuppressLint("SourceLockedOrientationActivity")
@Composable
fun MainNavigation(
    onNavigateToPlayer: () -> Unit,
    onBack: () -> Unit,
    snackbarHostState: SnackbarHostState = AppSnackbarHostState
) {
    val playerViewModel = activityViewModel<PlayerViewModel>()
    val playerState by playerViewModel.state.collectAsStateWithLifecycle()

    var tabIndex by rememberSaveable { mutableIntStateOf(0) }
    val currentTab = MainTab.entries[tabIndex]
    val selectTab = { tab: MainTab -> tabIndex = tab.ordinal }
    val tabStateHolder = rememberSaveableStateHolder()
    val activity = LocalActivity.current
    val prefs = rememberAppPreferences()
    val orientation by prefs.collectPref("auto") { getComposerOrientationFlow() }
    val isComposer = currentTab == MainTab.Composer
    DisposableEffect(activity, isComposer) {
        val previous = activity?.requestedOrientation
        onDispose {
            if (isComposer && previous != null) activity.requestedOrientation = previous
        }
    }
    LaunchedEffect(activity, isComposer, orientation) {
        if (isComposer && activity != null) {
            activity.requestedOrientation = when (orientation) {
                "portrait" -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                "landscape" -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }

    BackHandler(enabled = currentTab != MainTab.Browser) { selectTab(MainTab.Browser) }

    PlayerErrorEffect(playerState.errorMessage, snackbarHostState)

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        bottomBar = {
            if (currentTab != MainTab.Composer) {
                Column {
                    AnimatedVisibility(
                        visible = playerState.currentModule != null,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut(),
                    ) {
                        MiniPlayerBar(
                            state = playerState,
                            frameInfo = playerViewModel.frameInfo,
                            onTap = onNavigateToPlayer,
                            onPlayPause = playerViewModel::togglePlayPause,
                            onNext = playerViewModel::next,
                            onPrevious = playerViewModel::previous,
                            onDismiss = playerViewModel::stop,
                        )
                    }
                    ShortNavigationBar {
                        MainTab.entries.forEach { destination ->
                            ShortNavigationBarItem(
                                selected = currentTab == destination,
                                label = { Text(text = stringResource(destination.title)) },
                                icon = {
                                    Icon(
                                        imageVector = if (currentTab == destination) {
                                            destination.selectedIcon
                                        } else {
                                            destination.unselectedIcon
                                        },
                                        contentDescription = stringResource(destination.title),
                                    )
                                },
                                onClick = { selectTab(destination) }
                            )
                        }
                    }
                }
            }
        }
    ) { padding ->
        AnimatedContent(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
            targetState = currentTab,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "tab",
        ) { tab ->
            tabStateHolder.SaveableStateProvider(tab.title) {
                val contentModifier = Modifier.consumeWindowInsets(padding)
                when (tab) {
                    MainTab.Browser -> FileBrowserScreen(
                        modifier = contentModifier,
                        snackbarHostState = snackbarHostState,
                        onNavigateToPlayer = onNavigateToPlayer,
                        onBack = onBack,
                    )

                    MainTab.Playlists -> NavPlaylists(
                        modifier = contentModifier,
                        snackbarHostState = snackbarHostState,
                        onBack = { selectTab(MainTab.Browser) },
                        onNavigateToPlayer = onNavigateToPlayer,
                    )

                    MainTab.Downloads -> NavDownloads(
                        modifier = contentModifier,
                        snackbarHostState = snackbarHostState,
                        onBack = { selectTab(MainTab.Browser) },
                        onNavigateToPlayer = onNavigateToPlayer,
                    )

                    MainTab.Composer -> ComposerScreen(
                        modifier = contentModifier,
                        onNavigateToPlayer = onNavigateToPlayer,
                        onBack = { selectTab(MainTab.Browser) },
                    )

                    MainTab.Settings -> NavPreferences(
                        modifier = contentModifier,
                        snackbarHostState = snackbarHostState,
                        onBack = { selectTab(MainTab.Browser) },
                    )
                }
            }
        }
    }
}

@Preview
@Composable
private fun Preview() {
    val context = LocalContext.current
    KoinApplicationPreview(
        application = {
            androidContext(context)
            modules(appModule)
        }
    ) {
        AppTheme {
            MainNavigation(
                onNavigateToPlayer = {},
                onBack = {},
            )
        }
    }
}
