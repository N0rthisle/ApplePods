package io.github.n0rthisle.applepods.utils

private fun String.shellArgument() = "'" + replace("'", "'\\''") + "'"

internal fun rootApkCommand(apkPath: String, entry: Class<*>, vararg arguments: String): String =
    "CLASSPATH=${apkPath.shellArgument()} exec /system/bin/app_process /system/bin " +
        entry.name + arguments.joinToString(" ", prefix = " ") { it.shellArgument() }

internal fun headTrackerCommand(apkPath: String, argument: String) =
    rootApkCommand(apkPath, HeadTrackerRootCommand::class.java, argument)
