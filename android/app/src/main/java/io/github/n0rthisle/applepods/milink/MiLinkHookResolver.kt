/*
 * Copyright (C) 2026 ApplePods contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.n0rthisle.applepods.milink

import java.lang.reflect.Method
import java.lang.reflect.Modifier
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.matchers.FieldMatcher
import org.luckypray.dexkit.query.matchers.MethodMatcher

/** Resolve semantic anchors rather than release numbers or R8-generated names. */
internal class MiLinkHookResolver(loader: ClassLoader, private val log: (String) -> Unit) : AutoCloseable {
    private val loader = loader
    private val bridge = runCatching {
        System.loadLibrary("dexkit")
        DexKitBridge.create(loader, false)
    }.onFailure { log("MiLink resolver unavailable: ${it.javaClass.simpleName}") }.getOrNull()

    fun anchored(scope: String, text: String, result: String, vararg parameters: String): Method? =
        anchoredStrings(scope, listOf(text), isStatic = false, result = result, parameters = parameters)

    fun anchoredStatic(
        scope: String,
        texts: List<String>,
        result: String,
        vararg parameters: String,
    ): Method? = anchoredStrings(scope, texts, isStatic = true, result = result, parameters = parameters)

    fun anchoredStrings(
        scope: String?,
        texts: List<String>,
        isStatic: Boolean,
        result: String? = null,
        paramCount: Int? = null,
        vararg parameters: String,
    ): Method? {
        val candidates = runCatching {
            val query = FindMethod.create().apply {
                if (!scope.isNullOrBlank()) searchPackages(scope)
            }
            val matcher = MethodMatcher.create().apply {
                if (texts.isNotEmpty()) usingStrings(*texts.toTypedArray())
                if (result != null) returnType(result)
                if (parameters.isNotEmpty()) paramTypes(*parameters)
                else if (paramCount != null) paramCount(paramCount)
            }
            bridge?.findMethod(query.matcher(matcher))
                ?.map { it.getMethodInstance(loader) }
                ?.filter { Modifier.isStatic(it.modifiers) == isStatic }
                .orEmpty()
        }.onFailure {
            log("MiLink resolver failed: anchor=${texts.joinToString("+")} error=${it.javaClass.simpleName}")
        }.getOrDefault(emptyList())
        val method = candidates.singleOrNull()?.apply { isAccessible = true }
        log("MiLink resolver: anchor=${texts.joinToString("+")} candidates=${candidates.size} resolved=${method?.toGenericString()}")
        return method
    }

    fun anchoredInClass(
        className: String,
        texts: List<String>,
        isStatic: Boolean,
        result: String? = null,
        paramCount: Int? = null,
        vararg parameters: String,
    ): Method? {
        val candidates = runCatching {
            val matcher = MethodMatcher.create().apply {
                declaredClass(className)
                if (texts.isNotEmpty()) usingStrings(*texts.toTypedArray())
                if (result != null) returnType(result)
                if (parameters.isNotEmpty()) paramTypes(*parameters)
                else if (paramCount != null) paramCount(paramCount)
            }
            bridge?.findMethod(FindMethod.create().matcher(matcher))
                ?.map { it.getMethodInstance(loader) }
                ?.filter { Modifier.isStatic(it.modifiers) == isStatic }
                .orEmpty()
        }.onFailure {
            log("MiLink resolver failed: class=$className anchor=${texts.joinToString("+")} error=${it.javaClass.simpleName}")
        }.getOrDefault(emptyList())
        val method = candidates.singleOrNull()?.apply { isAccessible = true }
        log("MiLink resolver: class=$className anchor=${texts.joinToString("+")} candidates=${candidates.size} resolved=${method?.toGenericString()}")
        return method
    }

    fun anchoredUsingField(
        scope: String,
        fieldOwnerClass: String,
        fieldName: String,
        isStatic: Boolean,
        result: String,
        paramCount: Int,
    ): Method? {
        val candidates = runCatching {
            val fieldMatcher = FieldMatcher.create()
                .declaredClass(fieldOwnerClass)
                .name(fieldName)
            val matcher = MethodMatcher.create()
                .addUsingField(fieldMatcher)
                .returnType(result)
                .paramCount(paramCount)
            bridge?.findMethod(FindMethod.create().searchPackages(scope).matcher(matcher))
                ?.map { it.getMethodInstance(loader) }
                ?.filter { Modifier.isStatic(it.modifiers) == isStatic }
                .orEmpty()
        }.onFailure {
            log("MiLink resolver failed: field=$fieldOwnerClass.$fieldName error=${it.javaClass.simpleName}")
        }.getOrDefault(emptyList())
        val method = candidates.singleOrNull()?.apply { isAccessible = true }
        log("MiLink resolver: field=$fieldOwnerClass.$fieldName candidates=${candidates.size} resolved=${method?.toGenericString()}")
        return method
    }

    override fun close() { bridge?.close() }
}
