import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Vendored MediaSliderView (Apache-2.0), see NOTICE. A View-based photo/video slideshow and viewer
// on top of Glide (images) and Media3 ExoPlayer (videos).
plugins {
    alias(libs.plugins.android.library)
}

// FFmpeg software decoders (nextlib-media3ext): 5.4 to 6.6 MiB per ABI compressed, 11.3 MiB (armeabi-v7a) to
// 16.5 MiB (x86_64) once packaged uncompressed. Default true, like upstream. Set immichtv.mediaslider.ffmpeg=false
// (gradle.properties or -P) to leave the dependency out of the app; the slider then uses
// AmlogicSafeMediaCodecRenderersFactory.
val ffmpegDecoders = providers.gradleProperty("immichtv.mediaslider.ffmpeg").map { it.toBoolean() }.getOrElse(true)

android {
    namespace = "nl.giejay.mediaslider"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        minSdk = 25
        consumerProguardFiles("consumer-rules.pro")
        buildConfigField("boolean", "FFMPEG_DECODERS", ffmpegDecoders.toString())
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        // Upstream's zh-rCN strings lack "time" and "current_date"; they fall back to English.
        disable += "MissingTranslation"
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    // Types from these show up in the public API (MediaSliderView is a ConstraintLayout, plugins get a
    // CoroutineScope / ExoPlayer, GlideTransformations wraps Glide transformations, ...).
    api(libs.androidx.constraintlayout)
    api(libs.androidx.fragment.ktx)
    api(libs.androidx.media3.exoplayer)
    api(libs.androidx.media3.ui)
    api(libs.glide)
    api(libs.gson)
    api(libs.kotlinx.coroutines.android)
    api(libs.timber)

    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.core.ktx)

    // AmlogicSafeRenderersFactory is the only class that needs NextLib at run time. compileOnly keeps it out of
    // the host app (no native libraries, no transitive dependency) while the sources still compile.
    if (ffmpegDecoders) {
        implementation(libs.nextlib.media3ext)
    } else {
        compileOnly(libs.nextlib.media3ext)
    }

    testImplementation(libs.junit)
}
