// Top-level build file where you can add configuration options common to all sub-projects/modules.
buildscript {
    // Match the Kotlin metadata published by MIUIX and the Compose compiler.
    dependencies {
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:${libs.versions.kotlin.get()}")
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.aboutLibraries) apply false
//    alias(libs.plugins.hilt) apply false
}

// Keep Gradle build outputs out of iCloud-synced Documents on macOS to avoid sync conflicts.
val userHomeDir = File(System.getProperty("user.home"))
val inMacDocuments = System.getProperty("os.name").startsWith("Mac", ignoreCase = true) &&
    rootDir.canonicalPath.let { path ->
        path.startsWith(File(userHomeDir, "Documents").canonicalPath + File.separator) ||
            path.startsWith(File(userHomeDir, "Library/Mobile Documents").canonicalPath + File.separator)
    }

if (inMacDocuments) {
    val localBuildRoot = File(userHomeDir, "Library/Caches/AndroidBuilds/ApplePods")
    allprojects {
        val subPath = if (project == rootProject) "root" else project.path.trimStart(':').replace(':', '/')
        layout.buildDirectory.set(File(localBuildRoot, subPath))
    }
}
