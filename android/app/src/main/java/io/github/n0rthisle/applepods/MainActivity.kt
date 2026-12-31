/* Copyright (C) 2025 LibrePods contributors; Copyright (C) 2026 N0rthisle
 * SPDX-License-Identifier: GPL-3.0-or-later */
package io.github.n0rthisle.applepods

import android.app.ActivityManager
import android.content.*
import android.os.Bundle
import android.os.IBinder
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.edit
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.n0rthisle.applepods.data.ControlCommandRepository
import io.github.n0rthisle.applepods.presentation.navigation.NavigationRoot
import io.github.n0rthisle.applepods.presentation.theme.ApplePodsTheme
import io.github.n0rthisle.applepods.presentation.viewmodel.AirPodsViewModel
import io.github.n0rthisle.applepods.services.AirPodsService
import io.github.n0rthisle.applepods.utils.XposedState

const val PREFERENCE_HIDE_FROM_RECENTS = "hide_from_recents"
internal const val PREFERENCE_ONBOARDING_COMPLETE = "onboarding_complete"
class MainActivity : ComponentActivity() {
    companion object {
        init { if (XposedState.isAvailable && XposedState.bluetoothScopeEnabled) System.loadLibrary("l2c_fcr_hook") }
    }
    private lateinit var settingsPreferences: SharedPreferences
    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == PREFERENCE_HIDE_FROM_RECENTS) runOnUiThread(::updateRecentTasksVisibility)
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        io.github.n0rthisle.applepods.utils.BackgroundStartGuard.onUserLaunch(this)
        io.github.n0rthisle.applepods.services.NotificationAnnouncementService.resumeIfEnabled(this)
        enableEdgeToEdge()
        settingsPreferences = getSharedPreferences("settings", MODE_PRIVATE)
        settingsPreferences.registerOnSharedPreferenceChangeListener(preferenceListener)
        updateRecentTasksVisibility()
        setContent {
            var mode by remember { mutableStateOf(settingsPreferences.getString("theme_mode", "system")) }
            DisposableEffect(Unit) {
                val listener = SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
                    if (key == "theme_mode") mode = prefs.getString(key, "system")
                }
                settingsPreferences.registerOnSharedPreferenceChangeListener(listener)
                onDispose { settingsPreferences.unregisterOnSharedPreferenceChangeListener(listener) }
            }
            val dark = when (mode) { "light" -> false; "dark" -> true; else -> isSystemInDarkTheme() }
            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            ApplePodsTheme(darkTheme = dark) { Main() }
        }
    }
    override fun onResume() { super.onResume(); updateRecentTasksVisibility() }
    private fun updateRecentTasksVisibility() {
        getSystemService(ActivityManager::class.java).appTasks
            .firstOrNull { it.taskInfo?.taskId == taskId }
            ?.setExcludeFromRecents(settingsPreferences.getBoolean(PREFERENCE_HIDE_FROM_RECENTS, false))
    }
    override fun onDestroy() {
        settingsPreferences.unregisterOnSharedPreferenceChangeListener(preferenceListener)
        super.onDestroy()
    }
}

@Composable
fun Main() {
    val context = LocalContext.current
    val preferences = remember { context.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    val viewModel: AirPodsViewModel = viewModel()
    var onboardingComplete by remember { mutableStateOf(preferences.getBoolean(PREFERENCE_ONBOARDING_COMPLETE, false)) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(onboardingComplete, lifecycle) {
        var requested = false
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                val service = (binder as? AirPodsService.LocalBinder)?.getService() ?: return
                viewModel.init(service, ControlCommandRepository(service.aacpManager), preferences, context.applicationContext)
            }
            override fun onServiceDisconnected(name: ComponentName?) { viewModel.onServiceUnavailable() }
            override fun onBindingDied(name: ComponentName?) {
                runCatching { context.unbindService(this) }
                requested = false
                viewModel.onServiceUnavailable()
                if (onboardingComplete && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                    try {
                        requested = context.bindService(Intent(context, AirPodsService::class.java), this, Context.BIND_AUTO_CREATE)
                    } catch (e: SecurityException) {
                        Log.w("MainActivity", "Service binding permission unavailable", e)
                    }
                }
            }
            override fun onNullBinding(name: ComponentName?) {
                runCatching { context.unbindService(this) }
                requested = false
                viewModel.onServiceUnavailable()
            }
        }
        fun unbind() {
            if (requested) {
                runCatching { context.unbindService(connection) }
                requested = false
                viewModel.onServiceUnavailable()
            }
        }
        fun bind() {
            if (!onboardingComplete || requested) return
            try {
                context.startForegroundService(Intent(context, AirPodsService::class.java))
                requested = context.bindService(Intent(context, AirPodsService::class.java), connection, Context.BIND_AUTO_CREATE)
            } catch (e: SecurityException) {
                Log.w("MainActivity", "Service permission unavailable", e)
                viewModel.onServiceUnavailable()
            }
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> bind()
                Lifecycle.Event.ON_STOP -> unbind()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) bind()
        onDispose { lifecycle.removeObserver(observer); unbind() }
    }
    NavigationRoot(
        showOnboarding = !onboardingComplete,
        onboardingComplete = {
            preferences.edit { putBoolean(PREFERENCE_ONBOARDING_COMPLETE, true) }
            onboardingComplete = true
        },
        airPodsViewModel = viewModel,
    )
}
