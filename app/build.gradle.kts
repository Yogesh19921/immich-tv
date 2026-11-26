import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Optional local signing config (keystore.properties is git-ignored). Without it, release builds
// are signed with the debug key so they can still be sideloaded.
val keystoreProps = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

// The interactive map (MapLibre Native, the OpenGL build) is by far the biggest dependency of the app: its native
// library is 7.7 MiB (armeabi-v7a) and 10.6 MiB (arm64-v8a), stored uncompressed in the APK (minSdk 25 loads it from the
// APK without extracting it), so the release APK grows from 2.4 to 21.0 MiB. Default true. -Pimmichtv.map=false (or
// gradle.properties) turns it off: BuildConfig.MAP_ENABLED becomes false, MapLibre is only compiled against
// (compileOnly, not packaged) and the map code is unreachable, so R8 drops it. Guard every entry point with
// BuildConfig.MAP_ENABLED.
val mapEnabled = providers.gradleProperty("immichtv.map").map { it.toBoolean() }.getOrElse(true)

// The app is view-only by default: it browses and plays but never changes anything on the server (no favourites,
// archive, delete, albums, people, tags, sharing or multi-select). -Pimmichtv.manage=true (or gradle.properties) builds
// the editing and management features in as well. With it off, BuildConfig.MANAGE_ENABLED is false, every entry point to
// those features is guarded by it (R8 then removes the code) and the HTTP client refuses any request that could write
// (see ReadOnlyInterceptor).
val manageEnabled = providers.gradleProperty("immichtv.manage").map { it.toBoolean() }.getOrElse(false)

android {
    namespace = "app.immichtv"
    // Compose 1.13 requires API 37.1 or later.
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "app.immichtv"
        minSdk = 25
        targetSdk = 36
        versionCode = 2
        versionName = "0.1.1"
        buildConfigField("boolean", "MAP_ENABLED", mapEnabled.toString())
        buildConfigField("boolean", "MANAGE_ENABLED", manageEnabled.toString())
        ndk {
            // The only targets that matter: 32-bit Fire OS (Fire TV Stick 4K) and 64-bit Android TV.
            // Applies to every native library packaged into the app, not just MapLibre.
            abiFilters += listOf("armeabi-v7a", "arm64-v8a")
        }
    }

    signingConfigs {
        create("release") {
            if (keystoreProps.isNotEmpty()) {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            buildConfigField("boolean", "DEBUG_SCREENS", "true")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            buildConfigField("boolean", "DEBUG_SCREENS", "false")
            signingConfig = if (keystoreProps.isNotEmpty()) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
        // Release-like (R8, non-debuggable) build with the debug screens kept, for on-device profiling.
        create("perf") {
            initWith(getByName("release"))
            applicationIdSuffix = ".perf"
            versionNameSuffix = "-perf"
            buildConfigField("boolean", "DEBUG_SCREENS", "true")
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
        }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        buildConfig = true
    }

    lint {
        checkReleaseBuilds = false
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":mediaslider"))
    coreLibraryDesugaring(libs.desugar.jdk.libs)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.animation)
    implementation(libs.androidx.tv.material)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.exoplayer.hls)
    implementation(libs.androidx.media3.datasource.okhttp)
    implementation(libs.androidx.media3.ui.compose)
    implementation(libs.glide.okhttp3.integration)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)

    // Same pattern as :mediaslider's FFmpeg decoders: compileOnly keeps the AAR (and its native libraries) out of
    // the APK while the map sources still compile.
    if (mapEnabled) {
        implementation(libs.maplibre.android)
    } else {
        compileOnly(libs.maplibre.android)
    }

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    // QR codes of shared links (ui/sharing).
    implementation(libs.zxing.core)
}
