package com.nuvio.tv.ui.screens.speedtest

import android.content.Context
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.core.player.FupUsageTracker
import com.nuvio.tv.core.runtime.DeviceMemoryTier
import com.nuvio.tv.domain.model.enabledAddons
import com.nuvio.tv.domain.repository.AddonRepository
import com.nuvio.tv.ui.screens.player.PlayerMemoryReporter
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.inject.Inject

enum class SpeedTestStatus { PENDING, RUNNING, PASS, WARN, FAIL }

data class SpeedTestRow(
    val id: String,
    val title: String,
    val detail: String = "Waiting...",
    val status: SpeedTestStatus = SpeedTestStatus.PENDING
)

data class SpeedTestUiState(
    val running: Boolean = false,
    val finished: Boolean = false,
    val rows: List<SpeedTestRow> = emptyList(),
    val summary: String = "Tests Cloudflare CDN throughput, TorBox API latency, installed addons, and 2 GB STB RAM health."
)

@HiltViewModel
class SpeedTestViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val addonRepository: AddonRepository,
    private val okHttpClient: OkHttpClient
) : ViewModel() {

    private val _uiState = MutableStateFlow(SpeedTestUiState())
    val uiState: StateFlow<SpeedTestUiState> = _uiState.asStateFlow()

    private var testJob: Job? = null

    fun startOrStop() {
        if (_uiState.value.running) {
            testJob?.cancel()
            testJob = null
            _uiState.update { it.copy(running = false, summary = "Speed test stopped.") }
            return
        }

        val initialRows = listOf(
            SpeedTestRow("cdn_dl", "Internet Download Speed (Cloudflare 25 MB)"),
            SpeedTestRow("torbox", "TorBox API Latency"),
            SpeedTestRow("addons", "Installed Stream Addon Manifests"),
            SpeedTestRow("memory", "Device RAM & Low-RAM Tier"),
            SpeedTestRow("fup", "Airtel Monthly FUP Usage")
        )
        _uiState.value = SpeedTestUiState(
            running = true,
            finished = false,
            rows = initialRows,
            summary = "Running diagnostics..."
        )

        testJob = viewModelScope.launch {
            val testClient = okHttpClient.newBuilder()
                .connectTimeout(8, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                .callTimeout(20, TimeUnit.SECONDS)
                .build()

            // 1. Download speed (25 MB Cloudflare speed endpoint)
            updateRow("cdn_dl", SpeedTestStatus.RUNNING, "Downloading 25 MB payload...")
            val dlResult = withContext(Dispatchers.IO) {
                runCatching {
                    val req = Request.Builder()
                        .url("https://speed.cloudflare.com/__down?bytes=26214400")
                        .build()
                    val t0 = SystemClock.elapsedRealtime()
                    var totalBytes = 0L
                    var ttfbMs = 0L
                    testClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) error("HTTP ${resp.code}")
                        ttfbMs = (SystemClock.elapsedRealtime() - t0).coerceAtLeast(1L)
                        val buf = ByteArray(64 * 1024)
                        val body = resp.body?.byteStream() ?: error("Empty body")
                        while (true) {
                            val read = body.read(buf)
                            if (read <= 0) break
                            totalBytes += read
                        }
                    }
                    val elapsedMs = (SystemClock.elapsedRealtime() - t0).coerceAtLeast(1L)
                    val mbps = (totalBytes * 8.0) / (elapsedMs / 1000.0) / 1_000_000.0
                    Triple(mbps, ttfbMs, totalBytes)
                }
            }
            dlResult.onSuccess { (mbps, ttfbMs, _) ->
                val status = when {
                    mbps >= 60.0 -> SpeedTestStatus.PASS
                    mbps >= 20.0 -> SpeedTestStatus.WARN
                    else -> SpeedTestStatus.FAIL
                }
                updateRow(
                    "cdn_dl",
                    status,
                    String.format(Locale.US, "%.1f Mbps  ·  Ping %d ms", mbps, ttfbMs)
                )
            }.onFailure { err ->
                updateRow("cdn_dl", SpeedTestStatus.FAIL, "Failed: ${err.message ?: "network error"}")
            }

            // 2. TorBox API latency
            updateRow("torbox", SpeedTestStatus.RUNNING, "Measuring TLS + API response...")
            val tbResult = withContext(Dispatchers.IO) {
                runCatching {
                    val req = Request.Builder().url("https://api.torbox.app/v1/api/").get().build()
                    val t0 = SystemClock.elapsedRealtime()
                    testClient.newCall(req).execute().use { resp ->
                        val ms = (SystemClock.elapsedRealtime() - t0).coerceAtLeast(1L)
                        ms to resp.code
                    }
                }
            }
            tbResult.onSuccess { (ms, _) ->
                val status = when {
                    ms <= 450L -> SpeedTestStatus.PASS
                    ms <= 1200L -> SpeedTestStatus.WARN
                    else -> SpeedTestStatus.FAIL
                }
                updateRow("torbox", status, "${ms} ms round-trip")
            }.onFailure { err ->
                updateRow("torbox", SpeedTestStatus.FAIL, "Unreachable: ${err.message ?: "error"}")
            }

            // 3. Installed addons latency
            updateRow("addons", SpeedTestStatus.RUNNING, "Pinging enabled addons...")
            val addonsResult = withContext(Dispatchers.IO) {
                runCatching {
                    val addons = addonRepository.getInstalledAddons().first().enabledAddons()
                    if (addons.isEmpty()) return@runCatching "No enabled addons"
                    val timings = addons.take(5).map { addon ->
                        val url = addon.baseUrl.trimEnd('/') + "/manifest.json"
                        val t0 = SystemClock.elapsedRealtime()
                        val ms = runCatching {
                            testClient.newCall(Request.Builder().url(url).get().build()).execute().use {
                                (SystemClock.elapsedRealtime() - t0).coerceAtLeast(1L)
                            }
                        }.getOrDefault(-1L)
                        if (ms >= 0L) "${addon.displayName}: ${ms}ms" else "${addon.displayName}: timeout"
                    }
                    timings.joinToString("  ·  ")
                }
            }
            addonsResult.onSuccess { text ->
                val hasTimeout = text.contains("timeout", ignoreCase = true)
                updateRow("addons", if (hasTimeout) SpeedTestStatus.WARN else SpeedTestStatus.PASS, text)
            }.onFailure { err ->
                updateRow("addons", SpeedTestStatus.FAIL, "Error: ${err.message}")
            }

            // 4. Device RAM & Low-RAM Tier
            updateRow("memory", SpeedTestStatus.RUNNING, "Sampling process memory...")
            val memDetail = withContext(Dispatchers.IO) {
                PlayerMemoryReporter.snapshot(appContext)
                val snap = PlayerMemoryReporter.latestSnapshot.value
                val tier = if (DeviceMemoryTier.isFireStick1GbMode) "1 GB Low-RAM Mode" else "${DeviceMemoryTier.totalDeviceRamMb} MB RAM"
                "RSS ${snap.rssMb} MB  ·  Avail ${snap.deviceAvailMb} MB  ·  $tier"
            }
            val memSnap = PlayerMemoryReporter.latestSnapshot.value
            val memStatus = if (memSnap.deviceLowMemory || memSnap.deviceAvailMb in 1L..220L) {
                SpeedTestStatus.WARN
            } else {
                SpeedTestStatus.PASS
            }
            updateRow("memory", memStatus, memDetail)

            // 5. Airtel Monthly FUP Usage
            val fup = FupUsageTracker.sample(appContext)
            val fupStatus = if (fup.percentUsed >= 85) SpeedTestStatus.WARN else SpeedTestStatus.PASS
            updateRow("fup", fupStatus, "${fup.formatSummary()} (${fup.monthKey})")

            _uiState.update {
                it.copy(
                    running = false,
                    finished = true,
                    summary = "Diagnostics complete. Press Run Again to re-test."
                )
            }
        }
    }

    private fun updateRow(id: String, status: SpeedTestStatus, detail: String) {
        _uiState.update { state ->
            state.copy(
                rows = state.rows.map { row ->
                    if (row.id == id) row.copy(status = status, detail = detail) else row
                }
            )
        }
    }
}
