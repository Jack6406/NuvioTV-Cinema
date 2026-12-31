package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.ui.theme.CinemaGlyphs

import com.nuvio.tv.ui.theme.NuvioTheme

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowRgb565
import coil3.request.crossfade
import androidx.compose.ui.platform.LocalContext
import com.nuvio.tv.domain.model.MetaCastMember
import android.text.format.DateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.ui.util.contentTextDirection
import com.nuvio.tv.ui.util.localizeEpisodeTitle
import com.nuvio.tv.ui.util.toAbsoluteAlignment

private val pauseBackdropCache = java.util.concurrent.ConcurrentHashMap<String, List<String>>()

private val pauseRatingCache = java.util.concurrent.ConcurrentHashMap<String, Double>()

private suspend fun fetchTmdbPauseBackdrops(contentId: String?, type: String?): List<String> {
    val id = contentId?.trim()?.takeIf { it.isNotBlank() } ?: return emptyList()
    pauseBackdropCache[id]?.let { return it }
    val apiKey = com.nuvio.tv.BuildConfig.TMDB_API_KEY.trim()
    if (apiKey.isBlank()) return emptyList()
    return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        runCatching {
            val isTv = type.equals("series", ignoreCase = true) || type.equals("tv", ignoreCase = true)
            val tmdbId: String? = when {
                id.startsWith("tmdb:", ignoreCase = true) -> id.substringAfter(":").substringBefore(":")
                id.startsWith("tt", ignoreCase = true) -> {
                    val findUrl = "https://api.themoviedb.org/3/find/$id?api_key=$apiKey&external_source=imdb_id"
                    val json = org.json.JSONObject(java.net.URL(findUrl).readText())
                    val arr = if (isTv) json.optJSONArray("tv_results") else json.optJSONArray("movie_results")
                    val fallbackArr = if (isTv) json.optJSONArray("movie_results") else json.optJSONArray("tv_results")
                    val first = arr?.optJSONObject(0) ?: fallbackArr?.optJSONObject(0)
                    val voteAvg = first?.optDouble("vote_average", 0.0) ?: 0.0
                    if (voteAvg > 0.0) pauseRatingCache[id] = voteAvg
                    first?.optInt("id", -1)?.takeIf { it > 0 }?.toString()
                }
                id.all { it.isDigit() } -> id
                else -> null
            }
            if (tmdbId.isNullOrBlank()) return@runCatching emptyList()
            val mediaPath = if (isTv) "tv" else "movie"
            val imgUrl = "https://api.themoviedb.org/3/$mediaPath/$tmdbId/images?api_key=$apiKey"
            val imgJson = org.json.JSONObject(java.net.URL(imgUrl).readText())
            val backdropsArr = imgJson.optJSONArray("backdrops")
            val urls = buildList {
                if (backdropsArr != null) {
                    for (i in 0 until minOf(backdropsArr.length(), 10)) {
                        val path = backdropsArr.optJSONObject(i)?.optString("file_path")?.takeIf { it.isNotBlank() }
                        if (path != null) add("https://image.tmdb.org/t/p/w1280$path")
                    }
                }
            }
            if (urls.isNotEmpty()) pauseBackdropCache[id] = urls
            urls
        }.getOrDefault(emptyList())
    }
}

@Composable
fun PauseOverlay(
    visible: Boolean,
    onClose: () -> Unit,
    title: String,
    logo: String?,
    episodeTitle: String?,
    season: Int?,
    episode: Int?,
    year: String?,
    type: String?,
    description: String?,
    cast: List<MetaCastMember>,
    modifier: Modifier = Modifier,
    showClock: Boolean = true,
    contentId: String? = null,
    backdrop: String? = null
) {
    var selectedCastMember by remember { mutableStateOf<MetaCastMember?>(null) }
    var rotatingBackdrops by remember(contentId, backdrop) {
        mutableStateOf(listOfNotNull(backdrop?.takeIf { it.isNotBlank() }))
    }
    var activeBackdropIndex by remember(contentId, rotatingBackdrops) { mutableStateOf(0) }

    LaunchedEffect(visible, contentId, type) {
        if (!visible || contentId.isNullOrBlank()) return@LaunchedEffect
        val fetched = fetchTmdbPauseBackdrops(contentId, type)
        if (fetched.isNotEmpty()) {
            rotatingBackdrops = (listOfNotNull(backdrop?.takeIf { it.isNotBlank() }) + fetched).distinct()
        }
    }

    LaunchedEffect(visible, rotatingBackdrops) {
        if (!visible || rotatingBackdrops.size <= 1) return@LaunchedEffect
        while (true) {
            delay(25_000L)
            activeBackdropIndex = (activeBackdropIndex + 1) % rotatingBackdrops.size
        }
    }

    val activeBackdropUrl = rotatingBackdrops.getOrNull(activeBackdropIndex)

    PlayerOverlayScaffold(
        visible = visible,
        onDismiss = onClose,
        modifier = modifier,
        captureKeys = false,
        dismissOnBackgroundClick = true,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
        topEndContent = {
            if (showClock) {
                PauseOverlayClock(modifier = Modifier.padding(top = 40.dp, end = NuvioTheme.spacing.huge))
            }
        }
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (!activeBackdropUrl.isNullOrBlank()) {
                val pauseCtx = LocalContext.current
                androidx.compose.animation.Crossfade(
                    targetState = activeBackdropUrl,
                    animationSpec = androidx.compose.animation.core.tween(900),
                    label = "pauseBackdropCrossfade",
                    modifier = Modifier.fillMaxSize()
                ) { targetUrl ->
                    AsyncImage(
                        model = ImageRequest.Builder(pauseCtx)
                            .data(targetUrl)
                            .size(1280, 720)
                            .allowRgb565(true)
                            .crossfade(true)
                            .build(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            androidx.compose.ui.graphics.Brush.horizontalGradient(
                                0f to Color.Black.copy(alpha = 0.70f),
                                0.50f to Color.Black.copy(alpha = 0.28f),
                                1f to Color.Black.copy(alpha = 0.06f)
                            )
                        )
                        .background(
                            androidx.compose.ui.graphics.Brush.verticalGradient(
                                0f to Color.Black.copy(alpha = 0.10f),
                                0.45f to Color.Transparent,
                                1f to Color.Black.copy(alpha = 0.68f)
                            )
                        )
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        start = NuvioTheme.spacing.huge,
                        end = NuvioTheme.spacing.huge,
                        top = 40.dp,
                        bottom = 44.dp
                    ),
                verticalArrangement = Arrangement.Bottom
            ) {
            if (selectedCastMember != null) {
                CastDetailView(
                    member = selectedCastMember!!,
                    onBack = { selectedCastMember = null }
                )
            } else {
                PauseMetadataView(
                    title = title,
                    logo = logo,
                    episodeTitle = episodeTitle,
                    season = season,
                    episode = episode,
                    year = year,
                    type = type,
                    description = description,
                    rating = contentId?.trim()?.let { pauseRatingCache[it] },
                    cast = cast,
                    onCastSelected = { selectedCastMember = it }
                )
            }
            }
        }
    }
}

@Composable
private fun PauseOverlayClock(modifier: Modifier = Modifier) {
    var nowMillis by remember { mutableStateOf(System.currentTimeMillis()) }
    val context = LocalContext.current
    val formatter = remember(context) { DateFormat.getTimeFormat(context) }

    LaunchedEffect(Unit) {
        while (true) {
            val current = System.currentTimeMillis()
            nowMillis = current
            val delayMs = (60_000L - (current % 60_000L)).coerceAtLeast(1_000L)
            delay(delayMs)
        }
    }

    Text(
        text = formatter.format(Date(nowMillis)),
        style = MaterialTheme.typography.headlineSmall.copy(
            fontWeight = FontWeight.Normal,
            fontSize = 34.sp
        ),
        color = Color.White.copy(alpha = 0.95f),
        modifier = modifier
    )
}

@Composable
private fun PauseMetadataView(
    title: String,
    logo: String?,
    episodeTitle: String?,
    season: Int?,
    episode: Int?,
    year: String?,
    type: String?,
    description: String?,
    rating: Double?,
    cast: List<MetaCastMember>,
    onCastSelected: (MetaCastMember) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Bottom
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = stringResource(R.string.pause_you_are_watching),
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                color = Color.White.copy(alpha = 0.7f)
            )

            Spacer(modifier = Modifier.height(6.dp))

            if (!logo.isNullOrBlank()) {
                var logoFailed by remember(logo) { mutableStateOf(false) }
                if (!logoFailed) {
                    AsyncImage(
                        model = ImageRequest.Builder(LocalContext.current)
                            .data(logo)
                            .memoryCacheKey(logo)
                            .crossfade(true)
                            .build(),
                        contentDescription = title,
                        contentScale = ContentScale.Fit,
                        alignment = Alignment.BottomStart,
                        modifier = Modifier
                            .height(62.dp)
                            .widthIn(max = 310.dp),
                        onError = { logoFailed = true }
                    )
                } else {
                    Text(
                        text = title,
                        modifier = Modifier.align(title.contentTextDirection().toAbsoluteAlignment()),
                        style = MaterialTheme.typography.headlineMedium.copy(fontSize = 28.sp),
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            } else {
                Text(
                    text = title,
                    modifier = Modifier.align(title.contentTextDirection().toAbsoluteAlignment()),
                    style = MaterialTheme.typography.headlineMedium.copy(fontSize = 28.sp),
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            val episodeLabel = if (type in listOf("series", "tv") && season != null && episode != null) {
                stringResource(R.string.season_episode_format, season, episode)
            } else {
                null
            }
            val metaLine = listOfNotNull(year?.takeIf { it.isNotBlank() }, episodeLabel).joinToString("  •  ")
            if (metaLine.isNotBlank() || (rating != null && rating > 0.0)) {
                Row(
                    modifier = Modifier.padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (metaLine.isNotBlank()) {
                        Text(
                            text = metaLine,
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp),
                            color = Color.White.copy(alpha = 0.84f)
                        )
                    }
                    if (rating != null && rating > 0.0) {
                        if (metaLine.isNotBlank()) {
                            Text("•", color = Color.White.copy(alpha = 0.45f), fontSize = 12.sp)
                        }
                        AsyncImage(
                            model = ImageRequest.Builder(LocalContext.current)
                                .data(R.raw.imdb_logo_2016)
                                .decoderFactory(coil3.svg.SvgDecoder.Factory())
                                .crossfade(false)
                                .build(),
                            contentDescription = "IMDb",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.width(24.dp).height(13.dp)
                        )
                        Text(
                            text = String.format(java.util.Locale.US, "%.1f", rating),
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp),
                            color = Color(0xFFF5C518)
                        )
                    }
                }
            }

            if (!episodeTitle.isNullOrBlank()) {
                val context = LocalContext.current
                Text(
                    text = episodeTitle.localizeEpisodeTitle(context),
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }

            if (!description.isNullOrBlank()) {
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 13.5.sp,
                        lineHeight = 19.sp,
                        textDirection = description.contentTextDirection()
                    ),
                    color = Color.White.copy(alpha = 0.76f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth(0.58f)
                        .padding(top = 8.dp)
                )
            }

            if (cast.isNotEmpty()) {
                Spacer(modifier = Modifier.height(20.dp))

                Text(
                    text = stringResource(R.string.pause_cast_label),
                    style = MaterialTheme.typography.titleSmall,
                    color = NuvioTheme.colors.TextTertiary
                )

                Spacer(modifier = Modifier.height(NuvioTheme.spacing.md))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    mergePauseCast(cast).take(6).forEach { member ->
                        CastChip(member = member, onClick = { onCastSelected(member) })
                    }
                }
            }
        }
    }
}

@Composable
private fun CastChip(
    member: MetaCastMember,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val cardShape = RoundedCornerShape(12.dp)
    val portraitShape = RoundedCornerShape(8.dp)
    Card(
        onClick = onClick,
        colors = CardDefaults.colors(
            containerColor = Color.Black.copy(alpha = 0.44f),
            focusedContainerColor = Color.White.copy(alpha = 0.22f)
        ),
        shape = CardDefaults.shape(shape = cardShape)
    ) {
        Column(
            modifier = Modifier
                .width(108.dp)
                .padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(width = 64.dp, height = 90.dp)
                    .clip(portraitShape)
                    .background(Color.White.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                val photoUrl = member.photo?.takeIf { it.isNotBlank() }
                if (photoUrl != null) {
                    val request = remember(context, photoUrl) {
                        ImageRequest.Builder(context)
                            .data(photoUrl)
                            .size(160, 224)
                            .memoryCacheKey("pause_cast_rect_$photoUrl")
                            .crossfade(true)
                            .build()
                    }
                    AsyncImage(
                        model = request,
                        contentDescription = member.name,
                        contentScale = ContentScale.Crop,
                        alignment = Alignment.TopCenter,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    val initials = member.name
                        .split(" ")
                        .mapNotNull { it.firstOrNull()?.uppercaseChar() }
                        .take(2)
                        .joinToString("")
                    Text(
                        text = initials.ifBlank { "?" },
                        color = Color.White.copy(alpha = 0.82f),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
            Spacer(modifier = Modifier.height(5.dp))
            Text(
                text = member.name,
                color = Color.White,
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp),
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
            val role = member.character?.takeIf { it.isNotBlank() }
            if (role != null) {
                Text(
                    text = role,
                    color = Color.White.copy(alpha = 0.72f),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun CastDetailView(
    member: MetaCastMember,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onBack)
                .semantics { role = Role.Button }
                .padding(bottom = 28.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = CinemaGlyphs.ArrowLeft,
                contentDescription = null,
                tint = NuvioTheme.colors.TextSecondary,
                modifier = Modifier.size(NuvioTheme.spacing.xl)
            )
            Spacer(modifier = Modifier.width(NuvioTheme.spacing.md))
            Text(
                text = stringResource(R.string.pause_back_to_details),
                style = MaterialTheme.typography.bodyMedium,
                color = NuvioTheme.colors.TextSecondary
            )
        }

        Row(
            verticalAlignment = Alignment.Top
        ) {
            if (!member.photo.isNullOrBlank()) {
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(member.photo)
                        .size(320, 480)
                        .allowRgb565(true)
                        .crossfade(true)
                        .build(),
                    contentDescription = member.name,
                    modifier = Modifier
                        .size(width = 160.dp, height = 240.dp)
                        .clip(RoundedCornerShape(NuvioTheme.radii.xl)),
                    contentScale = ContentScale.Crop
                )

                Spacer(modifier = Modifier.width(28.dp))
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = member.name,
                    style = MaterialTheme.typography.headlineMedium,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                if (!member.character.isNullOrBlank()) {
                    Text(
                        text = stringResource(R.string.pause_as_character, member.character ?: ""),
                        style = MaterialTheme.typography.bodyLarge,
                        color = NuvioTheme.colors.TextSecondary,
                        modifier = Modifier.padding(top = NuvioTheme.spacing.sm),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * Directors, writers and actors arrive as one list, so a person credited more than once (for example
 * a director who also acts) would get one chip per credit. Keep one entry per person, in first-seen
 * order, with their roles joined.
 */
internal fun mergePauseCast(cast: List<MetaCastMember>): List<MetaCastMember> {
    val merged = LinkedHashMap<String, MetaCastMember>()
    for (member in cast) {
        val key = member.tmdbId?.let { "tmdb:$it" } ?: "name:${member.name.trim().lowercase()}"
        val existing = merged[key]
        if (existing == null) {
            merged[key] = member
            continue
        }
        val roles = listOfNotNull(existing.character, member.character)
            .flatMap { it.split(" / ") }
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase() }
        merged[key] = existing.copy(
            character = roles.joinToString(" / ").ifEmpty { null },
            photo = existing.photo ?: member.photo
        )
    }
    return merged.values.toList()
}
