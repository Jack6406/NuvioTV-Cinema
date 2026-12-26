package com.nuvio.tv.data.local

import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.nuvio.tv.core.profile.ProfileManager
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Per-profile custom detail backdrop overrides synced across TVs via Supabase
 * through [com.nuvio.tv.core.sync.ProfileSettingsSyncService].
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class CustomBackdropsStore @Inject constructor(
    private val factory: ProfileDataStoreFactory,
    private val profileManager: ProfileManager
) {
    val backdrops: Flow<Map<String, String>> = profileManager.activeProfileId.flatMapLatest(::observe)

    fun observe(profileId: Int): Flow<Map<String, String>> =
        factory.get(profileId, FEATURE).data.map(::readCustomBackdrops)

    suspend fun setBackdrop(contentId: String, url: String) {
        val cleanId = contentId.trim()
        val cleanUrl = url.trim()
        if (cleanId.isEmpty() || cleanUrl.isEmpty()) return
        factory.get(profileManager.activeProfileId.value, FEATURE).edit { prefs ->
            prefs[stringPreferencesKey(cleanId)] = cleanUrl
        }
    }

    suspend fun clearBackdrop(contentId: String) {
        val cleanId = contentId.trim()
        if (cleanId.isEmpty()) return
        factory.get(profileManager.activeProfileId.value, FEATURE).edit { prefs ->
            prefs.remove(stringPreferencesKey(cleanId))
        }
    }

    internal companion object {
        const val FEATURE = "custom_backdrops"
    }
}

private fun readCustomBackdrops(preferences: Preferences): Map<String, String> {
    val out = LinkedHashMap<String, String>()
    for ((key, value) in preferences.asMap()) {
        val url = (value as? String)?.trim()
        if (!url.isNullOrBlank()) {
            out[key.name] = url
        }
    }
    return out
}
