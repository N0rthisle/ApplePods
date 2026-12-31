import java.util.Properties

val appVersionName = "1.0.0"

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.aboutLibraries)
//    alias(libs.plugins.hilt)
    id("kotlin-parcelize")
}

val localPropsFile = rootProject.file("local.properties")
val props = Properties().apply {
    if (localPropsFile.exists()) {
        load(localPropsFile.inputStream())
    }
}

val sdkDir = (props["sdk.dir"]?.toString() ?: System.getenv("ANDROID_HOME"))?.let(::file)
val resolvedNdkVersion = props["ndk.version"]?.toString()?.takeIf { it.isNotBlank() }
    ?: "30.0.14904198".takeIf { sdkDir?.resolve("ndk/$it")?.isDirectory == true }
    ?: sdkDir?.resolve("ndk")?.listFiles()?.filter { it.isDirectory }?.maxOfOrNull { it.name }
    ?: "30.0.14904198"
val resolvedCmakeVersion = props["cmake.version"]?.toString()?.takeIf { it.isNotBlank() }
    ?: "3.22.1".takeIf { sdkDir?.resolve("cmake/$it")?.isDirectory == true }
    ?: sdkDir?.resolve("cmake")?.listFiles()?.filter { it.isDirectory }?.maxOfOrNull { it.name }
    ?: "3.22.1"

val releaseSigningAvailable = listOf(
    "RELEASE_STORE_FILE",
    "RELEASE_STORE_PASSWORD",
    "RELEASE_KEY_ALIAS",
    "RELEASE_KEY_PASSWORD"
).all { props[it]?.toString()?.isNotBlank() == true }

kotlin {
    compilerOptions {
        optIn.add(
            "androidx.compose.material3.ExperimentalMaterial3ExpressiveApi"
        )
    }
}

android {
    signingConfigs {
        if (releaseSigningAvailable) {
            create("release") {
                storeFile = file(props["RELEASE_STORE_FILE"] as String)
                storePassword = props["RELEASE_STORE_PASSWORD"] as String
                keyAlias = props["RELEASE_KEY_ALIAS"] as String
                keyPassword = props["RELEASE_KEY_PASSWORD"] as String
            }
        }
    }
    namespace = "io.github.n0rthisle.applepods"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "io.github.n0rthisle.applepods"
        targetSdk = 37
        versionCode = 2
        versionName = appVersionName
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro"
            )
            externalNativeBuild {
                cmake {
                    arguments += "-DCMAKE_BUILD_TYPE=Release"
                }
            }
            signingConfig = if (releaseSigningAvailable) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
            defaultConfig {
                minSdk = 33
            }
        }
        debug {
            signingConfig = if (releaseSigningAvailable) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
            defaultConfig {
                minSdk = 33
            }
        }
    }
    productFlavors {
        create("foss") {
            dimension = "env"
        }

    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    buildFeatures {
        compose = true
        viewBinding = true
        buildConfig = true
    }
    androidResources {
        generateLocaleConfig = true
        localeFilters += listOf("zh")
    }
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = resolvedCmakeVersion
            val resolvedBuildDir = layout.buildDirectory.get().asFile
            if (resolvedBuildDir.canonicalPath != file("build").canonicalPath) {
                buildStagingDirectory = File(resolvedBuildDir.parentFile, "${project.name}-cxx")
            }
        }
    }
    sourceSets {
        getByName("main") {
            res.directories += "src/main/res-apple"
        }
    }

    ndkVersion = resolvedNdkVersion

    flavorDimensions += "env"
}

dependencies {
    implementation(libs.hiddenapibypass)
    implementation(libs.miuix.ui)
    implementation(libs.miuix.preference)
    implementation(libs.miuix.icons.symbol)
    implementation(libs.miuix.material)
    implementation(libs.miuix.blur)
    implementation(libs.miuix.glass)
    implementation(libs.miuix.nav)
    implementation(libs.miuix.squircle)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.accompanist.permissions)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.annotations)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material.icons.core)
    debugImplementation(libs.androidx.compose.ui.tooling)
    implementation(libs.androidx.compose.foundation.layout)
//    implementation(libs.hilt)
//    implementation(libs.hilt.compiler)
    compileOnly(libs.libxposed.api)
    implementation(libs.libxposed.service)
    implementation(libs.dexkit)
    implementation(libs.androidx.navigationevent)
    implementation(libs.androidx.profileinstaller)
    testImplementation("junit:junit:4.13.2")
}

aboutLibraries {
    export {
        prettyPrint = true
        excludeFields = listOf("generated")
        outputFile = file("src/main/res/raw/aboutlibraries.json")
    }
}

val releaseApkName = "ApplePods-v$appVersionName.apk"

androidComponents {
    onVariants(selector().withBuildType("release")) { variant ->
        variant.outputs.forEach { output ->
            output.outputFileName.set(releaseApkName)
        }
    }
}

val collect = tasks.register<Copy>("collectReleaseArtifacts") {
    dependsOn("assembleFossRelease")
    from(layout.buildDirectory.file("outputs/apk/foss/release/$releaseApkName"))
    into(rootProject.file("../release"))
}

tasks.register("packageReleaseArtifacts") {
    dependsOn(collect)
}
