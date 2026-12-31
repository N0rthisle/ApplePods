package io.github.n0rthisle.applepods.data

import android.content.SharedPreferences
import androidx.core.content.edit
import io.github.n0rthisle.applepods.utils.XposedServiceHolder
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf

class XposedRemotePrefImpl: XposedRemotePref {
    override fun isAvailable(): Boolean {
        return XposedServiceHolder.service != null
    }

    override fun getBoolean(key: String, def: Boolean): Boolean {
        val s = XposedServiceHolder.service ?: return def
        return s.getRemotePreferences("io.github.n0rthisle.applepods").getBoolean(key, def)
    }

    override fun putBoolean(key: String, value: Boolean) {
        val s = XposedServiceHolder.service ?: return
        s.getRemotePreferences("io.github.n0rthisle.applepods")
            .edit { putBoolean(key, value) }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeBoolean(key: String, def: Boolean): Flow<Boolean> =
        XposedServiceHolder.serviceState.flatMapLatest { service ->
            if (service == null) {
                flowOf(def)
            } else {
                callbackFlow {
                    val preferences = service.getRemotePreferences("io.github.n0rthisle.applepods")
                    val listener = SharedPreferences.OnSharedPreferenceChangeListener { changed, changedKey ->
                        if (changedKey == null || changedKey == key) {
                            trySend(changed.getBoolean(key, def))
                        }
                    }
                    preferences.registerOnSharedPreferenceChangeListener(listener)
                    trySend(preferences.getBoolean(key, def))
                    awaitClose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
                }
            }
        }.distinctUntilChanged()
}
