/* Copyright (C) 2026 ApplePods contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package io.github.n0rthisle.applepods.utils

import android.content.SharedPreferences
import java.lang.reflect.Proxy

internal class MemoryPreferences {
    val values = mutableMapOf<String, Any?>()
    private val editor = Proxy.newProxyInstance(
        SharedPreferences.Editor::class.java.classLoader,
        arrayOf(SharedPreferences.Editor::class.java),
    ) { proxy, method, arguments ->
        when (method.name) {
            "putBoolean", "putString" -> {
                values[arguments!![0] as String] = arguments[1]
                proxy
            }
            "remove" -> {
                values.remove(arguments!![0])
                proxy
            }
            "apply" -> null
            "commit" -> true
            else -> throw UnsupportedOperationException(method.name)
        }
    } as SharedPreferences.Editor
    val instance = Proxy.newProxyInstance(
        SharedPreferences::class.java.classLoader,
        arrayOf(SharedPreferences::class.java),
    ) { _, method, arguments ->
        when (method.name) {
            "getAll" -> values.toMap()
            "getString", "getBoolean" -> values[arguments!![0]] ?: arguments[1]
            "contains" -> values.containsKey(arguments!![0])
            "edit" -> editor
            else -> throw UnsupportedOperationException(method.name)
        }
    } as SharedPreferences
}
