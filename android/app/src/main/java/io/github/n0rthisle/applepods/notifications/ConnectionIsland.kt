package io.github.n0rthisle.applepods.notifications

import android.content.SharedPreferences
import androidx.core.content.edit

internal object ConnectionIsland {
    const val KEY = "native_airpods_island_enabled"
    private const val LEGACY_KEY = "connection_island"

    fun enabled(settings: SharedPreferences): Boolean = settings.getBoolean(KEY, true)

    fun migrate(settings: SharedPreferences) {
        if (!settings.contains(LEGACY_KEY)) return
        val enabled = settings.getBoolean(KEY, fromLegacy(settings.getString(LEGACY_KEY, null)))
        settings.edit {
            putBoolean(KEY, enabled)
            remove(LEGACY_KEY)
        }
    }

    internal fun fromLegacy(mode: String?): Boolean = mode != "OFF"
}
