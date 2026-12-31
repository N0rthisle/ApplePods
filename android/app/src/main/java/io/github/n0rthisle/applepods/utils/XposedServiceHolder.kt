package io.github.n0rthisle.applepods.utils

import io.github.libxposed.service.XposedService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

object XposedServiceHolder {
    private val currentService = MutableStateFlow<XposedService?>(null)
    val serviceState = currentService.asStateFlow()
    var service: XposedService?
        get() = currentService.value
        set(value) { currentService.value = value }
}
