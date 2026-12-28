package com.nuvio.tv.core.streams

import android.content.Context
import com.nuvio.tv.domain.model.Stream
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * Persists recently verified cached/uncached stream keys (infoHash or normalized stream URL)
 * with separate TTLs (6 hours for cached, 15 minutes for uncached) so reopening a title
 * with Meteor/TorBox skips redundant cache-status waits.
 */
object MeteorCacheHistory {
    private const val PREFS_NAME = "nuvio_cinema_meteor_cache_history"
    private const val KEY_ENTRIES = "entries_json"
    private const val CACHED_TTL_MS = 6L * 60L * 60L * 1000L
    private const val UNCACHED_TTL_MS = 15L * 60L * 1000L
    private const val MAX_ENTRIES = 300

    private data class Entry(val cached: Boolean, val expiresAtMs: Long)

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var initialized = false

    private val entries = ConcurrentHashMap<String, Entry>()

    fun init(context: Context) {
        if (initialized) return
        val ctx = context.applicationContext
        appContext = ctx
        val prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_ENTRIES, null)
        if (!raw.isNullOrBlank()) {
            val now = System.currentTimeMillis()
            runCatching {
                val obj = JSONObject(raw)
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = obj.optJSONObject(k) ?: continue
                    val expires = v.optLong("e", 0L)
                    if (expires > now) {
                        entries[k] = Entry(cached = v.optBoolean("c", false), expiresAtMs = expires)
                    }
                }
            }
        }
        initialized = true
    }

    private fun keyFor(stream: Stream): String? {
        val hash = stream.getEffectiveInfoHash()?.trim()?.lowercase()?.takeIf { it.isNotBlank() }
        if (hash != null) return "h:$hash"
        val url = (stream.getStreamUrl() ?: stream.url)?.trim()?.takeIf { it.isNotBlank() } ?: return null
        return "u:${url.substringBefore('?').lowercase()}"
    }

    fun lookup(stream: Stream): Boolean? {
        val key = keyFor(stream) ?: return null
        val entry = entries[key] ?: return null
        if (entry.expiresAtMs <= System.currentTimeMillis()) {
            entries.remove(key)
            return null
        }
        return entry.cached
    }

    fun record(stream: Stream, cached: Boolean) {
        val key = keyFor(stream) ?: return
        val now = System.currentTimeMillis()
        val ttl = if (cached) CACHED_TTL_MS else UNCACHED_TTL_MS
        entries[key] = Entry(cached = cached, expiresAtMs = now + ttl)
        pruneIfNeeded(now)
        persist()
    }

    fun recordAll(streams: List<Stream>, isUncached: (Stream) -> Boolean, isKnownCached: (Stream) -> Boolean) {
        val now = System.currentTimeMillis()
        var changed = false
        for (s in streams) {
            val key = keyFor(s) ?: continue
            when {
                isUncached(s) -> {
                    entries[key] = Entry(cached = false, expiresAtMs = now + UNCACHED_TTL_MS)
                    changed = true
                }
                isKnownCached(s) -> {
                    entries[key] = Entry(cached = true, expiresAtMs = now + CACHED_TTL_MS)
                    changed = true
                }
            }
        }
        if (changed) {
            pruneIfNeeded(now)
            persist()
        }
    }

    private fun pruneIfNeeded(now: Long) {
        entries.entries.removeIf { it.value.expiresAtMs <= now }
        if (entries.size > MAX_ENTRIES) {
            val overflow = entries.entries
                .sortedBy { it.value.expiresAtMs }
                .take(entries.size - MAX_ENTRIES)
            for (item in overflow) {
                entries.remove(item.key)
            }
        }
    }

    private fun persist() {
        val ctx = appContext ?: return
        runCatching {
            val obj = JSONObject()
            for ((k, v) in entries) {
                obj.put(k, JSONObject().put("c", v.cached).put("e", v.expiresAtMs))
            }
            ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_ENTRIES, obj.toString())
                .apply()
        }
    }

    fun clear() {
        entries.clear()
        appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            ?.edit()
            ?.remove(KEY_ENTRIES)
            ?.apply()
    }
}
