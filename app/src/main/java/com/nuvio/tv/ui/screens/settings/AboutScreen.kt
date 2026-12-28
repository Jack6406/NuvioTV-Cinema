@file:OptIn(ExperimentalTvMaterial3Api::class, ExperimentalFoundationApi::class)

package com.nuvio.tv.ui.screens.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import com.nuvio.tv.ui.theme.CinemaGlyphs

import com.nuvio.tv.ui.theme.NuvioTheme

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.R
import com.nuvio.tv.core.build.AppFeaturePolicy
import com.nuvio.tv.ui.components.MemberBrandWordmark
import androidx.compose.material.icons.automirrored.filled.OpenInNew

@Composable
fun AboutScreen(
    onNavigateToSupportersContributors: () -> Unit = {},
    onNavigateToLicensesAttributions: () -> Unit = {},
    onNavigateToSpeedTest: () -> Unit = {},
    onBackPress: () -> Unit = {}
) {
    BackHandler { onBackPress() }

    SettingsStandaloneScaffold(
        title = stringResource(R.string.about_title),
        subtitle = stringResource(R.string.about_subtitle)
    ) {
        AboutSettingsContent(
            onNavigateToSupportersContributors = onNavigateToSupportersContributors,
            onNavigateToLicensesAttributions = onNavigateToLicensesAttributions,
            onNavigateToSpeedTest = onNavigateToSpeedTest
        )
    }
}

@Composable
fun AboutSettingsContent(
    onNavigateToSupportersContributors: () -> Unit = {},
    onNavigateToLicensesAttributions: () -> Unit = {},
    onNavigateToSpeedTest: () -> Unit = {},
    initialFocusRequester: FocusRequester? = null
) {
    val context = LocalContext.current
    val aboutScrollState = rememberScrollState()
    var firstRowFocused by remember { mutableStateOf(false) }
    val firstRowModifier = Modifier.onFocusChanged { firstRowFocused = it.isFocused }
    val defaultBringIntoViewSpec = LocalBringIntoViewSpec.current
    val aboutBringIntoViewSpec = remember(aboutScrollState, defaultBringIntoViewSpec) {
        @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
        object : BringIntoViewSpec {
            override val scrollAnimationSpec = defaultBringIntoViewSpec.scrollAnimationSpec

            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                return if (firstRowFocused && offset + aboutScrollState.value + size <= containerSize) {
                    -aboutScrollState.value.toFloat()
                } else {
                    defaultBringIntoViewSpec.calculateScrollDistance(offset, size, containerSize)
                }
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        SettingsDetailHeader(
            title = stringResource(R.string.about_title),
            subtitle = stringResource(R.string.about_subtitle)
        )

        SettingsGroupCard(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            title = null
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                CompositionLocalProvider(LocalBringIntoViewSpec provides aboutBringIntoViewSpec) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(aboutScrollState),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CompositionLocalProvider(LocalBringIntoViewSpec provides defaultBringIntoViewSpec) {
                            Spacer(modifier = Modifier.height(NuvioTheme.spacing.sm))

                            // Our own glass tile with its rim, as the About mark.
                            Image(
                                painter = painterResource(R.drawable.cinema_icon_tile),
                                contentDescription = stringResource(R.string.cd_nuvio_logo),
                                modifier = Modifier
                                    .size(96.dp)
                                    .clip(RoundedCornerShape(22.dp))
                            )

                            Text(
                                text = stringResource(R.string.about_made_with_love),
                                style = MaterialTheme.typography.labelLarge,
                                color = NuvioTheme.colors.TextSecondary,
                                textAlign = TextAlign.Center
                            )

                            Text(
                                text = stringResource(R.string.app_name) + "  ·  " +
                                    stringResource(R.string.about_version, BuildConfig.VERSION_NAME),
                                style = MaterialTheme.typography.labelSmall,
                                color = NuvioTheme.colors.TextSecondary,
                                textAlign = TextAlign.Center
                            )

                            Spacer(modifier = Modifier.height(NuvioTheme.spacing.sm))

                            if (AppFeaturePolicy.inAppUpdatesEnabled) {
                                UpdateChannelSettings(initialFocusRequester, modifier = firstRowModifier)
                            }

                            SettingsActionRow(
                                title = stringResource(R.string.about_privacy_policy),
                                subtitle = stringResource(R.string.about_privacy_policy_subtitle),
                                trailingIcon = CinemaGlyphs.OpenOut,
                                modifier = if (!AppFeaturePolicy.inAppUpdatesEnabled) {
                                    firstRowModifier.then(
                                        if (initialFocusRequester != null) Modifier.focusRequester(initialFocusRequester)
                                        else Modifier
                                    )
                                } else {
                                    Modifier
                                },
                                onClick = {
                                    val intent = Intent(
                                        Intent.ACTION_VIEW,
                                        Uri.parse("https://nuvio.tv/privacy-policy")
                                    )
                                    context.startActivity(intent)
                                }
                            )

                            if (AppFeaturePolicy.supportNuvioEnabled) {
                                SettingsActionRow(
                                    title = stringResource(R.string.support_nuvio_name),
                                    subtitle = stringResource(R.string.about_supporters_contributors_subtitle),
                                    trailingIcon = CinemaGlyphs.ChevronRight,
                                    onClick = onNavigateToSupportersContributors
                                )
                            }

                            var cacheInfo by remember { mutableStateOf(com.nuvio.tv.core.runtime.CacheStorageManager.inspect(context)) }
                            var recentCrashes by remember { mutableStateOf(com.nuvio.tv.core.diagnostics.CrashBreadcrumbStore.getRecent(context)) }
                            var autoTrimEnabled by remember { mutableStateOf(com.nuvio.tv.core.runtime.CacheStorageManager.isWeeklyAutoTrimEnabled(context)) }

                            SettingsActionRow(
                                title = "Speed Test & Diagnostics",
                                subtitle = "Test Cloudflare Mbps, TorBox ping, addon latency, 2 GB RAM & Airtel FUP",
                                trailingIcon = CinemaGlyphs.ChevronRight,
                                onClick = onNavigateToSpeedTest
                            )

                            SettingsActionRow(
                                title = "Disk Cache Cleaner (${cacheInfo.formatTotal()})",
                                subtitle = "${cacheInfo.formatSummary()} · Click to clean stale cache",
                                onClick = {
                                    cacheInfo = com.nuvio.tv.core.runtime.CacheStorageManager.cleanStaleCache(context)
                                }
                            )

                            SettingsToggleRow(
                                title = "Weekly Cache Auto-Trim",
                                subtitle = "Automatically clear stale caches over 120 MB once a week",
                                checked = autoTrimEnabled,
                                onToggle = {
                                    val next = !autoTrimEnabled
                                    autoTrimEnabled = next
                                    com.nuvio.tv.core.runtime.CacheStorageManager.setWeeklyAutoTrimEnabled(context, next)
                                }
                            )

                            SettingsActionRow(
                                title = "Crash / ANR Breadcrumbs (${recentCrashes.size}/3)",
                                subtitle = recentCrashes.firstOrNull()?.let {
                                    "${it.timestampLabel} · ${it.screen} · ${it.availRamMb} MB free · ${it.summary}"
                                } ?: "No recent crashes recorded · Click to clear/refresh",
                                onClick = {
                                    if (recentCrashes.isNotEmpty()) {
                                        com.nuvio.tv.core.diagnostics.CrashBreadcrumbStore.clear(context)
                                    }
                                    recentCrashes = com.nuvio.tv.core.diagnostics.CrashBreadcrumbStore.getRecent(context)
                                }
                            )

                            SettingsActionRow(
                                title = stringResource(R.string.about_licenses_attributions),
                                subtitle = stringResource(R.string.about_licenses_attributions_subtitle),
                                trailingIcon = CinemaGlyphs.ChevronRight,
                                onClick = onNavigateToLicensesAttributions
                            )
                        }
                    }
                }
                SettingsVerticalScrollIndicators(state = aboutScrollState)
            }
        }
    }
}
