package io.github.n0rthisle.applepods.notifications

import io.github.n0rthisle.applepods.BuildConfig

internal object ConnectionRelay {
    const val UPDATE = BuildConfig.APPLICATION_ID + ".action.CONNECTION_NOTIFICATION"
    const val READY = BuildConfig.APPLICATION_ID + ".action.CONNECTION_HOST_READY"
    const val HOST_PERMISSION = "android.permission.BLUETOOTH_PRIVILEGED"
    const val OWNER = "owner"
    const val SURFACE = "surface"
    const val CARD = "CARD"
    const val NONE = "NONE"
    const val TITLE = "title"
    const val LEVELS = "levels"
    const val ICON = "icon"
    const val OPEN = "open"
    const val MODE_ACTION = "mode_action"
    const val VIEWS = "views"
}
