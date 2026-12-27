package com.nuvio.tv.ui.screens.player

import android.app.ActivityManager
import android.content.Context
import android.os.Debug
import android.util.Log
import androidx.media3.common.util.UnstableApi
import coil3.SingletonImageLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class PlayerMemorySnapshot(
    val rssMb: Int = 0,
    val peakRssMb: Int = 0,
    val deviceAvailMb: Long = 0L,
    val deviceLowMemory: Boolean = false
)

object PlayerMemoryReporter {

    private const val TAG = "PlayerMemory"
    private const val SAMPLE_INTERVAL_MS = 10_000L
    private const val LOW_AVAIL_TRIM_THRESHOLD_MB = 220L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var samplerJob: Job? = null

    @Volatile
    private var peakRssMb: Int = 0

    @Volatile
    var bufferedAheadProvider: (() -> Long)? = null

    private val _latestSnapshot = MutableStateFlow(PlayerMemorySnapshot())
    val latestSnapshot: StateFlow<PlayerMemorySnapshot> = _latestSnapshot.asStateFlow()

    @androidx.annotation.OptIn(UnstableApi::class)
    fun snapshot(context: Context): String {
        val info = Debug.MemoryInfo()
        Debug.getMemoryInfo(info)
        val rssMb = info.totalPss / 1024
        if (rssMb > peakRssMb) peakRssMb = rssMb

        val activityManager =
            context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val system = ActivityManager.MemoryInfo()
        activityManager?.getMemoryInfo(system)
        val availMb = system.availMem / (1024L * 1024L)

        _latestSnapshot.value = PlayerMemorySnapshot(
            rssMb = rssMb,
            peakRssMb = peakRssMb,
            deviceAvailMb = availMb,
            deviceLowMemory = system.lowMemory
        )

        // Proactive 2 GB STB protection: trim Coil memory cache before Android LMK kills playback.
        if (system.lowMemory || (availMb in 1L..LOW_AVAIL_TRIM_THRESHOLD_MB)) {
            runCatching {
                SingletonImageLoader.get(context.applicationContext).memoryCache?.clear()
            }
        }

        val allocator = NuvioExoPlayerPerformanceHelper.liveAllocator
        val allocStats = if (allocator == null) {
            "allocHeldMb=- allocIdleMb=- allocFootprintMb=-"
        } else {
            "allocHeldMb=${allocator.totalBytesAllocated / (1024 * 1024)} " +
                "allocIdleMb=${allocator.availableBytes / (1024 * 1024)} " +
                "allocFootprintMb=${allocator.memoryFootprint / (1024 * 1024)}"
        }

        return "rssMb=$rssMb peakMb=$peakRssMb " +
            "javaMb=${info.dalvikPrivateDirty / 1024} nativeMb=${info.nativePrivateDirty / 1024} " +
            "$allocStats arenaPoolMb=${NuvioExoPlayerPerformanceHelper.NATIVE_ARENA_POOL_BYTES / (1024 * 1024)} " +
            "deviceAvailMb=$availMb deviceLow=${system.lowMemory}"
    }

    fun startSampling(context: Context) {
        if (samplerJob?.isActive == true) return
        peakRssMb = 0
        val appContext = context.applicationContext
        samplerJob = scope.launch {
            while (isActive) {
                val aheadMs = withContext(Dispatchers.Main) {
                    runCatching { bufferedAheadProvider?.invoke() }.getOrNull() ?: -1L
                }
                Log.i(TAG, "MEM_SAMPLE: aheadMs=$aheadMs ${snapshot(appContext)}")
                delay(SAMPLE_INTERVAL_MS)
            }
        }
    }

    fun stopSampling(context: Context) {
        samplerJob?.cancel()
        samplerJob = null
        Log.i(TAG, "MEM_FINAL: ${snapshot(context.applicationContext)}")
    }
}
