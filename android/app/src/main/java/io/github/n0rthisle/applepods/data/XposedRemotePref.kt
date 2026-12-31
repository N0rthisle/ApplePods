package io.github.n0rthisle.applepods.data

import kotlinx.coroutines.flow.Flow

interface XposedRemotePref {
    fun isAvailable(): Boolean

    fun getBoolean(key: String, def: Boolean): Boolean
    fun putBoolean(key: String, value: Boolean)
    fun observeBoolean(key: String, def: Boolean): Flow<Boolean>
}
