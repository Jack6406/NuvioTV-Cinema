package com.nuvio.tv.ui.screens.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.MDBListRatings
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.RottenTomatoesStatus
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.theme.CinemaGlyphs
import com.nuvio.tv.ui.theme.CinemaTokens
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URL
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

// =========================================================================
// Item 7: Echo-Style Ratings Scorecard Section
// =========================================================================

private enum class RatingGroup { CRITICS, AUDIENCE }

private data class NormalizedRatingSource(
    val id: String,
    val label: String,
    val shortBadge: String,
    val displayScore: String,
    val normalized100: Int,
    val group: RatingGroup,
    val accentColor: Color,
    val drawableLogoRes: Int? = null
)

private fun buildNormalizedRatingSources(
    meta: Meta,
    isSeries: Boolean,
    tmdbRating: Float?,
    mdbListRatings: MDBListRatings?
): List<NormalizedRatingSource> {
    val list = mutableListOf<NormalizedRatingSource>()

    val imdbVal = mdbListRatings?.imdb ?: meta.imdbRating?.toDouble()?.takeIf { it > 0.0 }
    if (imdbVal != null && imdbVal > 0.0) {
        val norm = (imdbVal * 10.0).roundToInt().coerceIn(0, 100)
        list += NormalizedRatingSource(
            id = "imdb",
            label = "IMDb",
            shortBadge = "IMDb",
            displayScore = String.format(Locale.US, "%.1f", imdbVal),
            normalized100 = norm,
            group = RatingGroup.AUDIENCE,
            accentColor = Color(0xFFF5C518),
            drawableLogoRes = R.raw.imdb_logo_2016
        )
    }

    val rtVal = mdbListRatings?.tomatoes?.takeIf { it > 0.0 }
    if (rtVal != null) {
        val norm = rtVal.roundToInt().coerceIn(0, 100)
        val rtRes = when (mdbListRatings.tomatoesStatus) {
            RottenTomatoesStatus.CERTIFIED_FRESH -> R.raw.mdblist_tomatoes_certified
            RottenTomatoesStatus.ROTTEN -> R.raw.mdblist_tomatoes_rotten
            else -> R.raw.mdblist_tomatoes
        }
        list += NormalizedRatingSource(
            id = "rt",
            label = "Rotten Tomatoes",
            shortBadge = "RT",
            displayScore = "$norm%",
            normalized100 = norm,
            group = RatingGroup.CRITICS,
            accentColor = if (norm >= 60) Color(0xFFFA320A) else Color(0xFF5DBE4B),
            drawableLogoRes = rtRes
        )
    }

    val audienceVal = mdbListRatings?.audience?.takeIf { it > 0.0 }
    if (audienceVal != null) {
        val norm = audienceVal.roundToInt().coerceIn(0, 100)
        val res = when (mdbListRatings.audienceStatus) {
            RottenTomatoesStatus.VERIFIED_HOT -> R.drawable.mdblist_audience_verified_hot
            RottenTomatoesStatus.STALE -> R.drawable.mdblist_audience_stale
            else -> R.drawable.mdblist_audience
        }
        list += NormalizedRatingSource(
            id = "popcornmeter",
            label = "Popcornmeter",
            shortBadge = "POP",
            displayScore = "$norm%",
            normalized100 = norm,
            group = RatingGroup.AUDIENCE,
            accentColor = Color(0xFFFFB020),
            drawableLogoRes = res
        )
    }

    val metaVal = mdbListRatings?.metacritic?.takeIf { it > 0.0 }
    if (metaVal != null) {
        val norm = metaVal.roundToInt().coerceIn(0, 100)
        list += NormalizedRatingSource(
            id = "metacritic",
            label = "Metacritic",
            shortBadge = "MC",
            displayScore = "$norm",
            normalized100 = norm,
            group = RatingGroup.CRITICS,
            accentColor = Color(0xFFFFCC34),
            drawableLogoRes = R.drawable.mdblist_metacritic
        )
    }

    val traktVal = mdbListRatings?.trakt?.takeIf { it > 0.0 }
    if (traktVal != null) {
        val norm = (if (traktVal <= 10.0) traktVal * 10.0 else traktVal).roundToInt().coerceIn(0, 100)
        list += NormalizedRatingSource(
            id = "trakt",
            label = "Trakt",
            shortBadge = "TRK",
            displayScore = "$norm%",
            normalized100 = norm,
            group = RatingGroup.AUDIENCE,
            accentColor = Color(0xFFED1C24),
            drawableLogoRes = R.raw.mdblist_trakt
        )
    }

    val tmdbRaw = mdbListRatings?.tmdb ?: tmdbRating?.toDouble()?.takeIf { it > 0.0 }
    if (tmdbRaw != null && tmdbRaw > 0.0) {
        val norm = (if (tmdbRaw <= 10.0) tmdbRaw * 10.0 else tmdbRaw).roundToInt().coerceIn(0, 100)
        list += NormalizedRatingSource(
            id = "tmdb",
            label = "TMDB",
            shortBadge = "TMDB",
            displayScore = "$norm%",
            normalized100 = norm,
            group = RatingGroup.AUDIENCE,
            accentColor = Color(0xFF01B4E4),
            drawableLogoRes = R.raw.mdblist_tmdb
        )
    }

    if (!isSeries) {
        val lbVal = mdbListRatings?.letterboxd?.takeIf { it > 0.0 }
        if (lbVal != null) {
            val norm = (if (lbVal <= 5.0) lbVal * 20.0 else if (lbVal <= 10.0) lbVal * 10.0 else lbVal)
                .roundToInt().coerceIn(0, 100)
            list += NormalizedRatingSource(
                id = "letterboxd",
                label = "Letterboxd",
                shortBadge = "LB",
                displayScore = if (lbVal <= 5.0) String.format(Locale.US, "%.1f", lbVal) else "$norm%",
                normalized100 = norm,
                group = RatingGroup.AUDIENCE,
                accentColor = Color(0xFF00E054),
                drawableLogoRes = R.raw.mdblist_letterboxd
            )
        }
    }

    val malVal = mdbListRatings?.mal?.takeIf { it > 0.0 }
    if (malVal != null) {
        val norm = (if (malVal <= 10.0) malVal * 10.0 else malVal).roundToInt().coerceIn(0, 100)
        list += NormalizedRatingSource(
            id = "mal",
            label = "MyAnimeList",
            shortBadge = "MAL",
            displayScore = String.format(Locale.US, "%.1f", if (malVal <= 10.0) malVal else malVal / 10.0),
            normalized100 = norm,
            group = RatingGroup.AUDIENCE,
            accentColor = Color(0xFF2E51A2),
            drawableLogoRes = R.raw.mdblist_mal
        )
    }

    // Synthetic MDBList composite score when >= 2 sources exist
    if (list.size >= 2) {
        val avg = list.map { it.normalized100 }.average().roundToInt().coerceIn(0, 100)
        list += NormalizedRatingSource(
            id = "mdblist",
            label = "MDBList score",
            shortBadge = "M",
            displayScore = "$avg",
            normalized100 = avg,
            group = RatingGroup.AUDIENCE,
            accentColor = Color(0xFF4F9CF9),
            drawableLogoRes = R.raw.mdblist_logo
        )
    }

    return list
}

@Composable
internal fun CinemaRatingsScorecardSection(
    meta: Meta,
    isSeries: Boolean,
    tmdbRating: Float?,
    mdbListRatings: MDBListRatings?,
    modifier: Modifier = Modifier
) {
    val sources = remember(meta.id, meta.imdbRating, isSeries, tmdbRating, mdbListRatings) {
        buildNormalizedRatingSources(meta, isSeries, tmdbRating, mdbListRatings)
    }
    if (sources.isEmpty()) return

    val realSources = remember(sources) { sources.filter { it.id != "mdblist" }.ifEmpty { sources } }
    val avgScore = remember(realSources) { realSources.map { it.normalized100 }.average().roundToInt() }
    val criticsSources = remember(realSources) { realSources.filter { it.group == RatingGroup.CRITICS } }
    val audienceSources = remember(realSources) { realSources.filter { it.group == RatingGroup.AUDIENCE } }
    val criticsAvg = remember(criticsSources) {
        criticsSources.takeIf { it.isNotEmpty() }?.map { it.normalized100 }?.average()?.roundToInt()
    }
    val audienceAvg = remember(audienceSources) {
        audienceSources.takeIf { it.isNotEmpty() }?.map { it.normalized100 }?.average()?.roundToInt()
    }
    val lowest = remember(realSources) { realSources.minByOrNull { it.normalized100 } }
    val highest = remember(realSources) { realSources.maxByOrNull { it.normalized100 } }

    val agreementLabel = remember(criticsAvg, audienceAvg) {
        when {
            criticsAvg == null || audienceAvg == null -> "Consensus across ${realSources.size} sources"
            abs(criticsAvg - audienceAvg) <= 8 -> "Critics and audience agree"
            criticsAvg > audienceAvg -> "Critics rate higher (+${criticsAvg - audienceAvg})"
            else -> "Audience rates higher (+${audienceAvg - criticsAvg})"
        }
    }

    var ratingsFocused by remember { mutableStateOf(false) }
    val glassFill = Color(0xB811141C)
    val glassBorder = if (ratingsFocused) Color.White.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.12f)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = CinemaTokens.SideMargin, vertical = 14.dp)
            .onFocusChanged { ratingsFocused = it.isFocused }
            .focusable(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Ratings",
            color = Color.White,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.Top
        ) {
            // Left summary card
            Column(
                modifier = Modifier
                    .width(248.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(glassFill)
                    .border(1.dp, glassBorder, RoundedCornerShape(14.dp))
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "$avgScore",
                        color = Color.White,
                        fontSize = 42.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 44.sp
                    )
                    Column(modifier = Modifier.padding(bottom = 4.dp)) {
                        Text(
                            text = "out of 100",
                            color = Color.White.copy(alpha = 0.85f),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "Average of ${realSources.size} ${if (realSources.size == 1) "source" else "sources"}",
                            color = Color.White.copy(alpha = 0.56f),
                            fontSize = 11.sp
                        )
                    }
                }

                if (criticsAvg != null || audienceAvg != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (criticsAvg != null) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(4.dp)
                                        .clip(CircleShape)
                                        .background(Color.White.copy(alpha = 0.14f))
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(criticsAvg / 100f)
                                            .fillMaxHeight()
                                            .clip(CircleShape)
                                            .background(Color(0xFF4CC9F0))
                                    )
                                }
                                Text(
                                    text = "$criticsAvg Critics",
                                    color = Color.White.copy(alpha = 0.86f),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        if (audienceAvg != null) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(4.dp)
                                        .clip(CircleShape)
                                        .background(Color.White.copy(alpha = 0.14f))
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(audienceAvg / 100f)
                                            .fillMaxHeight()
                                            .clip(CircleShape)
                                            .background(Color(0xFF7B8CDE))
                                    )
                                }
                                Text(
                                    text = "$audienceAvg Audience",
                                    color = Color.White.copy(alpha = 0.86f),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }

                Text(
                    text = agreementLabel,
                    color = Color.White.copy(alpha = 0.82f),
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium
                )

                if (lowest != null && highest != null && lowest.id != highest.id) {
                    Text(
                        text = "Lowest: ${lowest.label} ${lowest.normalized100} · Highest: ${highest.label} ${highest.normalized100}",
                        color = Color.White.copy(alpha = 0.54f),
                        fontSize = 10.5.sp,
                        lineHeight = 14.sp
                    )
                }
            }

            // Right 2-column grid of provider cards
            val rows = remember(sources) { sources.chunked(2) }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                rows.forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        pair.forEach { src ->
                            RatingProviderTile(
                                source = src,
                                average = avgScore,
                                glassFill = glassFill,
                                glassBorder = glassBorder,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (pair.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RatingProviderTile(
    source: NormalizedRatingSource,
    average: Int,
    glassFill: Color,
    glassBorder: Color,
    modifier: Modifier = Modifier
) {
    val delta = source.normalized100 - average
    val deltaText = when {
        source.id == "mdblist" -> ""
        delta > 0 -> "+$delta"
        delta < 0 -> "$delta"
        else -> "0"
    }
    val deltaColor = when {
        delta > 0 -> Color(0xFF4ADE80)
        delta < 0 -> Color(0xFFF87171)
        else -> Color.White.copy(alpha = 0.55f)
    }

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(glassFill)
            .border(1.dp, glassBorder, RoundedCornerShape(12.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val tileCtx = LocalContext.current
                if (source.drawableLogoRes != null) {
                    AsyncImage(
                        model = remember(tileCtx, source.drawableLogoRes) {
                            ImageRequest.Builder(tileCtx)
                                .data(source.drawableLogoRes)
                                .crossfade(false)
                                .build()
                        },
                        contentDescription = source.label,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.size(if (source.id == "imdb") 24.dp else 18.dp)
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(source.accentColor.copy(alpha = 0.22f))
                            .padding(horizontal = 5.dp, vertical = 2.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = source.shortBadge,
                            color = source.accentColor,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Black,
                            maxLines = 1
                        )
                    }
                }
                Text(
                    text = source.label,
                    color = Color.White.copy(alpha = 0.90f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = source.displayScore,
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.14f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(source.normalized100 / 100f)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(
                            Brush.horizontalGradient(
                                listOf(source.accentColor.copy(alpha = 0.72f), source.accentColor)
                            )
                        )
                )
            }
            if (deltaText.isNotEmpty()) {
                Text(
                    text = deltaText,
                    color = deltaColor,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

// =========================================================================
// Item 8: Echo-Style "How long to binge" Section (TV Series & Anime)
// =========================================================================

private data class CinemaBingeStats(
    val totalHoursValue: String,
    val nonstopDaysValue: String,
    val threeHoursDaysValue: String,
    val episodesCount: Int,
    val seasonsCount: Int
)

@Composable
internal fun CinemaBingeTimeSection(
    meta: Meta,
    modifier: Modifier = Modifier
) {
    val bingeStats = remember(meta.id, meta.videos, meta.runtime) {
        val regularEpisodes = meta.videos.filter { (it.season ?: 0) > 0 }
        val targetEpisodes = regularEpisodes.ifEmpty { meta.videos }
        if (targetEpisodes.isEmpty()) return@remember null
        val fallbackRuntime = meta.runtime
            ?.let { Regex("(\\d+)").find(it)?.groupValues?.getOrNull(1)?.toIntOrNull() }
            ?.takeIf { it in 5..240 }
            ?: 42
        val totalMinutes = targetEpisodes.sumOf { ep ->
            ep.runtime?.takeIf { it in 3..240 } ?: fallbackRuntime
        }
        if (totalMinutes <= 0) return@remember null
        val seasonCount = targetEpisodes.mapNotNull { it.season }.filter { it > 0 }.distinct().size.coerceAtLeast(1)
        val totalHours = totalMinutes / 60.0
        val nonstopDays = totalHours / 24.0
        val threeHoursPerDayDays = ceil(totalHours / 3.0).toInt().coerceAtLeast(1)
        val totalLabel = if (totalHours >= 10.0) {
            "${totalHours.roundToInt()}"
        } else {
            String.format(Locale.US, "%.1f", totalHours)
        }
        val nonstopLabel = String.format(Locale.US, "%.1f", nonstopDays)
        CinemaBingeStats(
            totalHoursValue = totalLabel,
            nonstopDaysValue = nonstopLabel,
            threeHoursDaysValue = "$threeHoursPerDayDays",
            episodesCount = targetEpisodes.size,
            seasonsCount = seasonCount
        )
    } ?: return

    var bingeFocused by remember { mutableStateOf(false) }
    val glassFill = Color(0xB811141C)
    val glassBorder = if (bingeFocused) Color.White.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.12f)
    val dividerColor = Color.White.copy(alpha = 0.16f)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = CinemaTokens.SideMargin, vertical = 10.dp)
            .onFocusChanged { bingeFocused = it.isFocused }
            .focusable(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "How long to binge",
            color = Color.White,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(glassFill)
                .border(1.dp, glassBorder, RoundedCornerShape(14.dp))
                .padding(horizontal = 22.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BingeStatColumn(
                value = bingeStats.totalHoursValue,
                unit = "hours",
                subtitle = "total watch time",
                modifier = Modifier.weight(1f)
            )
            Box(modifier = Modifier.width(1.dp).height(34.dp).background(dividerColor))
            BingeStatColumn(
                value = bingeStats.nonstopDaysValue,
                unit = "days",
                subtitle = "watching nonstop",
                modifier = Modifier.weight(1f)
            )
            Box(modifier = Modifier.width(1.dp).height(34.dp).background(dividerColor))
            BingeStatColumn(
                value = bingeStats.threeHoursDaysValue,
                unit = "days",
                subtitle = "at 3 h a day",
                modifier = Modifier.weight(1f)
            )
            Box(modifier = Modifier.width(1.dp).height(34.dp).background(dividerColor))
            BingeStatColumn(
                value = "${bingeStats.episodesCount}",
                unit = "episodes",
                subtitle = "in ${bingeStats.seasonsCount} ${if (bingeStats.seasonsCount == 1) "season" else "seasons"}",
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun BingeStatColumn(
    value: String,
    unit: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(
                text = value,
                color = Color.White,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = unit,
                color = Color.White.copy(alpha = 0.78f),
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(bottom = 2.dp)
            )
        }
        Text(
            text = subtitle,
            color = Color.White.copy(alpha = 0.52f),
            fontSize = 11.sp
        )
    }
}

// =========================================================================
// Item 4: Detail Options Dialog + TMDB Backdrop Picker Dialog
// =========================================================================

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun CinemaDetailOptionsDialog(
    title: String,
    isInLibrary: Boolean,
    canToggleWatched: Boolean,
    isMovieWatched: Boolean,
    isMovieWatchedPending: Boolean,
    showRandomEpisodeButton: Boolean,
    shuffleEnabled: Boolean,
    hasCustomBackdrop: Boolean,
    onChangeBackdrop: () -> Unit,
    onToggleLibrary: () -> Unit,
    onManageLists: () -> Unit,
    onToggleWatched: () -> Unit,
    onReadFullDescription: () -> Unit,
    onRandomEpisode: () -> Unit,
    canRemindRelease: Boolean = false,
    hasReleaseReminder: Boolean = false,
    releaseReminderLabel: String? = null,
    onToggleReleaseReminder: () -> Unit = {},
    onDismiss: () -> Unit
) {
    NuvioDialog(
        onDismiss = onDismiss,
        title = "Options",
        subtitle = title,
        width = 440.dp
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OptionActionRow(
                label = if (hasCustomBackdrop) "Change Backdrop (Custom Active)" else "Change Backdrop",
                onClick = {
                    onDismiss()
                    onChangeBackdrop()
                }
            )
            if (canRemindRelease) {
                val suffix = releaseReminderLabel?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
                OptionActionRow(
                    label = if (hasReleaseReminder) "Cancel Release Reminder$suffix" else "Remind Me on Release$suffix",
                    onClick = {
                        onToggleReleaseReminder()
                        onDismiss()
                    }
                )
            }
            OptionActionRow(
                label = if (isInLibrary) "Remove from Library" else "Add to Library",
                onClick = {
                    onToggleLibrary()
                    onDismiss()
                }
            )
            OptionActionRow(
                label = "Manage Lists",
                onClick = {
                    onDismiss()
                    onManageLists()
                }
            )
            if (canToggleWatched) {
                OptionActionRow(
                    label = if (isMovieWatched) "Mark as Unwatched" else "Mark as Watched",
                    enabled = !isMovieWatchedPending,
                    onClick = {
                        onToggleWatched()
                        onDismiss()
                    }
                )
            }
            OptionActionRow(
                label = "Read Full Description",
                onClick = {
                    onDismiss()
                    onReadFullDescription()
                }
            )
            if (showRandomEpisodeButton) {
                OptionActionRow(
                    label = if (shuffleEnabled) "Stop Episode Shuffle" else "Play Random Episode",
                    onClick = {
                        onDismiss()
                        onRandomEpisode()
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun OptionActionRow(
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
        colors = ButtonDefaults.colors(
            containerColor = NuvioTheme.colors.BackgroundCard,
            contentColor = NuvioTheme.colors.TextPrimary,
            focusedContainerColor = Color.White,
            focusedContentColor = Color(0xFF111113)
        )
    ) {
        Text(
            text = label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private val detailBackdropCache = ConcurrentHashMap<String, List<String>>()

private suspend fun fetchTmdbDetailBackdrops(meta: Meta): List<String> {
    val cacheKey = "${meta.apiType}:${meta.id}"
    detailBackdropCache[cacheKey]?.let { return it }
    val apiKey = BuildConfig.TMDB_API_KEY.trim()
    if (apiKey.isBlank()) return emptyList()
    return withContext(Dispatchers.IO) {
        runCatching {
            val isTv = meta.apiType.equals("series", ignoreCase = true) ||
                meta.apiType.equals("tv", ignoreCase = true)
            val idCandidate = meta.imdbId?.takeIf { it.isNotBlank() } ?: meta.id
            val tmdbId: String? = when {
                idCandidate.startsWith("tmdb:", ignoreCase = true) ->
                    idCandidate.substringAfter(":").substringBefore(":")
                meta.id.startsWith("tmdb:", ignoreCase = true) ->
                    meta.id.substringAfter(":").substringBefore(":")
                idCandidate.startsWith("tt", ignoreCase = true) -> {
                    val findUrl = "https://api.themoviedb.org/3/find/$idCandidate?api_key=$apiKey&external_source=imdb_id"
                    val json = JSONObject(URL(findUrl).readText())
                    val arr = if (isTv) json.optJSONArray("tv_results") else json.optJSONArray("movie_results")
                    val fallbackArr = if (isTv) json.optJSONArray("movie_results") else json.optJSONArray("tv_results")
                    val first = arr?.optJSONObject(0) ?: fallbackArr?.optJSONObject(0)
                    first?.optInt("id", -1)?.takeIf { it > 0 }?.toString()
                }
                idCandidate.all { it.isDigit() } -> idCandidate
                else -> null
            }
            if (tmdbId.isNullOrBlank()) return@runCatching emptyList()
            val mediaPath = if (isTv) "tv" else "movie"
            val imgUrl = "https://api.themoviedb.org/3/$mediaPath/$tmdbId/images?api_key=$apiKey"
            val imgJson = JSONObject(URL(imgUrl).readText())
            val backdropsArr = imgJson.optJSONArray("backdrops")
            val urls = buildList {
                if (backdropsArr != null) {
                    for (i in 0 until minOf(backdropsArr.length(), 18)) {
                        val path = backdropsArr.optJSONObject(i)?.optString("file_path")?.takeIf { it.isNotBlank() }
                        if (path != null) add("https://image.tmdb.org/t/p/w1280$path")
                    }
                }
            }
            if (urls.isNotEmpty()) detailBackdropCache[cacheKey] = urls
            urls
        }.getOrDefault(emptyList())
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun CinemaBackdropPickerDialog(
    meta: Meta,
    currentBackdropUrl: String?,
    hasCustomBackdrop: Boolean,
    onSelectBackdrop: (String) -> Unit,
    onResetDefault: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val firstCardFocus = remember { FocusRequester() }
    var loading by remember(meta.id) { mutableStateOf(true) }
    var backdrops by remember(meta.id) {
        mutableStateOf(listOfNotNull(meta.backdropUrl?.takeIf { it.isNotBlank() }))
    }

    LaunchedEffect(meta.id) {
        loading = true
        val fetched = fetchTmdbDetailBackdrops(meta)
        val merged = (listOfNotNull(meta.backdropUrl?.takeIf { it.isNotBlank() }) + fetched).distinct()
        backdrops = merged
        loading = false
    }

    LaunchedEffect(backdrops.isNotEmpty(), loading) {
        if (backdrops.isNotEmpty()) {
            kotlinx.coroutines.delay(80)
            runCatching { firstCardFocus.requestFocus() }
        }
    }

    NuvioDialog(
        onDismiss = onDismiss,
        title = "Change Backdrop",
        subtitle = if (loading) "Loading TMDB backdrops..." else "${backdrops.size} backdrops available",
        width = 740.dp
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (backdrops.isEmpty() && !loading) {
                Text(
                    text = "No alternate TMDB backdrops found for this title.",
                    color = NuvioTheme.colors.TextSecondary,
                    style = MaterialTheme.typography.bodyMedium
                )
            } else {
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp)
                ) {
                    itemsIndexed(backdrops, key = { idx, url -> "${idx}_$url" }) { idx, url ->
                        val isSelected = url == currentBackdropUrl
                        Card(
                            onClick = {
                                onSelectBackdrop(url)
                                onDismiss()
                            },
                            modifier = Modifier
                                .size(width = 216.dp, height = 122.dp)
                                .then(if (idx == 0) Modifier.focusRequester(firstCardFocus) else Modifier),
                            shape = CardDefaults.shape(RoundedCornerShape(10.dp)),
                            border = CardDefaults.border(
                                border = if (isSelected) {
                                    Border(androidx.compose.foundation.BorderStroke(2.dp, Color(0xFF4CC9F0)))
                                } else {
                                    Border.None
                                },
                                focusedBorder = Border(
                                    androidx.compose.foundation.BorderStroke(2.5.dp, Color.White),
                                    shape = RoundedCornerShape(10.dp)
                                )
                            )
                        ) {
                            Box(modifier = Modifier.fillMaxSize()) {
                                AsyncImage(
                                    model = ImageRequest.Builder(context)
                                        .data(url)
                                        .size(640, 360)
                                        .crossfade(true)
                                        .build(),
                                    contentDescription = meta.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                if (isSelected) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(6.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(Color.Black.copy(alpha = 0.72f))
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = "Active",
                                            color = Color(0xFF4CC9F0),
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)
            ) {
                if (hasCustomBackdrop) {
                    Button(
                        onClick = {
                            onResetDefault()
                            onDismiss()
                        },
                        colors = ButtonDefaults.colors(
                            containerColor = NuvioTheme.colors.BackgroundCard,
                            contentColor = NuvioTheme.colors.TextPrimary
                        )
                    ) {
                        Text("Reset Default")
                    }
                }
                Button(
                    onClick = onDismiss,
                    colors = ButtonDefaults.colors(
                        containerColor = NuvioTheme.colors.BackgroundCard,
                        contentColor = NuvioTheme.colors.TextPrimary
                    )
                ) {
                    Text("Close")
                }
            }
        }
    }
}
