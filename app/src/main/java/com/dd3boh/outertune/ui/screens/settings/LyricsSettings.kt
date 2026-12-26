/*
 * Copyright (C) 2025 O‌ute‌rTu‌ne Project
 *
 * SPDX-License-Identifier: GPL-3.0
 *
 * For any other attributions, refer to the git commit history
 */

package com.dd3boh.outertune.ui.screens.settings

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.dd3boh.outertune.R
import com.dd3boh.outertune.constants.TopBarInsets
import com.dd3boh.outertune.ui.component.ColumnWithContentPadding
import com.dd3boh.outertune.ui.component.PreferenceGroupTitle
import com.dd3boh.outertune.ui.component.button.IconButton
import com.dd3boh.outertune.ui.screens.settings.fragments.LyricAdvancedFrag
import com.dd3boh.outertune.ui.screens.settings.fragments.LyricFormatFrag
import com.dd3boh.outertune.ui.screens.settings.fragments.LyricParserFrag
import com.dd3boh.outertune.ui.screens.settings.fragments.LyricSourceFrag
import com.dd3boh.outertune.ui.screens.settings.fragments.DownloadedLyricsSyncCard
import com.dd3boh.outertune.lyrics.LyricsSyncProgress
import com.dd3boh.outertune.viewmodels.LyricsSyncViewModel
import com.dd3boh.outertune.ui.utils.backToMain
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.tooling.preview.Preview
import androidx.navigation.compose.rememberNavController
import com.dd3boh.outertune.LocalPlayerAwareWindowInsets

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LyricsSettings(
    navController: NavController,
    scrollBehavior: TopAppBarScrollBehavior,
    viewModel: LyricsSyncViewModel = hiltViewModel(),
) {
    val progress by viewModel.progress.collectAsState()
    val activity = LocalContext.current.lyricsSyncHostActivity()
    DisposableEffect(viewModel, activity) {
        // A recreated Activity uses the same navigation-scoped owner.
        // Query the old Activity at disposal, not at composition time.
        onDispose { viewModel.onScreenDisposed(activity?.isChangingConfigurations == true) }
    }
    LyricsSettingsContent(navController, scrollBehavior, progress, viewModel::start, viewModel::cancel)
}

private fun Context.lyricsSyncHostActivity(): Activity? {
    var context = this
    while (context is ContextWrapper) {
        if (context is Activity) return context
        val base = context.baseContext ?: return null
        if (base === context) return null
        context = base
    }
    return context as? Activity
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LyricsSettingsContent(
    navController: NavController,
    scrollBehavior: TopAppBarScrollBehavior,
    progress: LyricsSyncProgress,
    onSync: () -> Unit,
    onCancelSync: () -> Unit,
) {

    ColumnWithContentPadding(
        modifier = Modifier.fillMaxHeight(),
        columnModifier = Modifier
            .padding(horizontal = 16.dp)
            .verticalScroll(rememberScrollState())
    ) {
        PreferenceGroupTitle(
            title = stringResource(R.string.grp_lyrics_source)
        )

        ElevatedCard(
            modifier = Modifier.fillMaxWidth()
        ) {
            LyricSourceFrag()
        }
        Spacer(modifier = Modifier.height(16.dp))

        DownloadedLyricsSyncCard(progress, onSync, onCancelSync)
        Spacer(modifier = Modifier.height(16.dp))

        PreferenceGroupTitle(
            title = stringResource(R.string.grp_lyrics_parser)
        )

        ElevatedCard(
            modifier = Modifier.fillMaxWidth()
        ) {
            LyricParserFrag()
        }
        Spacer(modifier = Modifier.height(16.dp))

        PreferenceGroupTitle(
            title = stringResource(R.string.grp_lyrics_format)
        )

        ElevatedCard(
            modifier = Modifier.fillMaxWidth()
        ) {
            LyricFormatFrag()
        }
        Spacer(modifier = Modifier.height(16.dp))

        PreferenceGroupTitle(
            title = stringResource(R.string.advanced)
        )
        ElevatedCard(
            modifier = Modifier.fillMaxWidth()
        ) {
            LyricAdvancedFrag()
        }
        Spacer(modifier = Modifier.height(16.dp))
    }


    TopAppBar(
        title = { Text(stringResource(R.string.lyrics_settings_title)) },
        navigationIcon = {
            IconButton(
                onClick = navController::navigateUp,
                onLongClick = navController::backToMain
            ) {
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = null
                )
            }
        },
        windowInsets = TopBarInsets,
        scrollBehavior = scrollBehavior
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Preview(showBackground = true)
@Composable
private fun LyricsSettingsPreview() {
    CompositionLocalProvider(
        LocalPlayerAwareWindowInsets provides WindowInsets(0, 0, 0, 0),
    ) {
        LyricsSettingsContent(
            navController = rememberNavController(),
            scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior(),
            progress = LyricsSyncProgress(),
            onSync = {},
            onCancelSync = {},
        )
    }
}
