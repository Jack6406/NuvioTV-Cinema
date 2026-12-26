package com.nuvio.tv.ui.screens.detail

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.nuvio.tv.core.player.JioStbPreferences
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.data.local.CustomBackdropsStore
import com.nuvio.tv.data.local.ReleaseReminder
import com.nuvio.tv.data.local.ReleaseRemindersStore
import com.nuvio.tv.ui.navigation.Screen
import com.nuvio.tv.ui.theme.NuvioTheme
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@EntryPoint
@InstallIn(SingletonComponent::class)
interface CinemaSyncAndReminderEntryPoint {
    fun releaseRemindersStore(): ReleaseRemindersStore
    fun customBackdropsStore(): CustomBackdropsStore
    fun profileManager(): ProfileManager
}

private const val REMINDER_CHECK_DELAY_MS = 2_800L
private const val REMINDER_BANNER_DURATION_MS = 6_500L

/**
 * App-wide Cinema host that:
 * 1. Mirrors Supabase-synced [CustomBackdropsStore] entries into [JioStbPreferences.customBackdrops]
 *    so custom per-title backdrops sync seamlessly across TVs.
 * 2. Announces due [ReleaseReminder]s on Home in a Cinema translucent frosted-glass banner, then clears them.
 */
@Composable
fun ReleaseReminderHost(navController: NavHostController) {
    val context = LocalContext.current
    val entryPoint = remember(context) {
        EntryPointAccessors.fromApplication(
            context.applicationContext,
            CinemaSyncAndReminderEntryPoint::class.java
        )
    }
    val remindersStore = entryPoint.releaseRemindersStore()
    val backdropsStore = entryPoint.customBackdropsStore()
    val profileId by entryPoint.profileManager().activeProfileId.collectAsState()
    val syncedBackdrops by backdropsStore.backdrops.collectAsState(initial = emptyMap())

    // Mirror Supabase-synced backdrops into JioStbPreferences for instant UI lookup everywhere.
    LaunchedEffect(syncedBackdrops) {
        if (syncedBackdrops.isNotEmpty()) {
            JioStbPreferences.mergeCustomBackdrops(context, syncedBackdrops)
        }
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val onHome = backStackEntry?.destination?.route == Screen.Home.route
    var checkedProfile by remember { mutableIntStateOf(-1) }
    var activeBanner by remember { mutableStateOf<ReleaseReminder?>(null) }

    LaunchedEffect(onHome, profileId) {
        if (!onHome || checkedProfile == profileId) return@LaunchedEffect
        delay(REMINDER_CHECK_DELAY_MS)
        val due = try {
            remindersStore.due()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
        checkedProfile = profileId
        if (due.isEmpty()) return@LaunchedEffect
        for (reminder in due) {
            activeBanner = reminder
            delay(REMINDER_BANNER_DURATION_MS)
            activeBanner = null
            delay(350L)
        }
        withContext(NonCancellable) {
            remindersStore.remove(due.map { it.key })
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 28.dp, end = 36.dp),
        contentAlignment = Alignment.TopEnd
    ) {
        AnimatedVisibility(
            visible = activeBanner != null,
            enter = fadeIn(tween(260)) + slideInVertically(tween(280)) { -it / 2 },
            exit = fadeOut(tween(220)) + slideOutVertically(tween(220)) { -it / 2 }
        ) {
            val item = activeBanner ?: return@AnimatedVisibility
            val subtitle = if (item.season != null && item.episode != null) {
                val epCode = "S${item.season}E${item.episode}"
                val epName = item.episodeTitle?.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
                "$epCode$epName is out now"
            } else {
                "Available to watch today"
            }
            val shape = RoundedCornerShape(16.dp)
            Row(
                modifier = Modifier
                    .widthIn(min = 260.dp, max = 420.dp)
                    .clip(shape)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color(0xCC1A1F2B),
                                Color(0xDC0E1118)
                            )
                        )
                    )
                    .border(1.dp, Color.White.copy(alpha = 0.18f), shape)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(NuvioTheme.colors.Secondary.copy(alpha = 0.22f))
                        .border(1.dp, NuvioTheme.colors.Secondary.copy(alpha = 0.55f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Notifications,
                        contentDescription = null,
                        tint = NuvioTheme.colors.Secondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Column(
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "RELEASE REMINDER",
                        color = NuvioTheme.colors.Secondary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp,
                        maxLines = 1
                    )
                    Text(
                        text = item.title,
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = subtitle,
                        color = Color.White.copy(alpha = 0.78f),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
