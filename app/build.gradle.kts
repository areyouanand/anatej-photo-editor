import java.util.Properties
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.anatej.photo"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "com.anatej.photo"
        minSdk = 29
        targetSdk = 37
        versionCode = 6
        versionName = "0.6.0"
        ndk {
            // Optimized APKs for phones, Chromebooks and emulators.
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }
    }

    // Per-ABI APKs: the bundled ML Kit + TensorFlow Lite native libraries are the bulk of
    // the download, and no device ever needs more than one slice. `universal` is kept for
    // adb installs on mixed test hardware.
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = true
        }
    }

    // Optional local release signing: create keystore.properties next to settings.gradle.kts
    // with storeFile, storePassword, keyAlias, keyPassword.
    val keystorePropertiesFile = rootProject.file("keystore.properties")
    val keystoreProperties = Properties()
    if (keystorePropertiesFile.exists()) {
        keystorePropertiesFile.inputStream().use { keystoreProperties.load(it) }
    }

    signingConfigs {
        if (keystorePropertiesFile.exists()) {
            create("release") {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (keystorePropertiesFile.exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    androidResources {
        noCompress += "tflite"
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.12.00")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.20.0")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")

    // Bundled, fully offline selfie/subject segmentation model.
    implementation("com.google.mlkit:segmentation-selfie:16.0.0-beta6")

    // Bundled MiDaS-small depth model for surface-aware relighting.
    implementation("com.google.ai.edge.litert:litert:2.5.0")
    implementation("androidx.exifinterface:exifinterface:1.4.2")

    testImplementation("junit:junit:4.13.2")

    debugImplementation("androidx.compose.ui:ui-tooling")
}

// Keep the full native library set in the universal APK. Publish only one
// architecture-specific APK, even when more ABIs are available for testing.
androidComponents {
    onVariants { variant ->
        variant.outputs.forEach { output ->
            if (output.filters.any {
                    it.filterType == com.android.build.api.variant.FilterConfiguration.FilterType.ABI &&
                        it.identifier != "arm64-v8a"
                }) {
                output.enabled.set(false)
            }
        }
    }
}

tasks.register<Sync>("collectReleaseApks") {
    dependsOn("assembleRelease")
    from(layout.buildDirectory.dir("outputs/apk/release")) {
        include("app-arm64-v8a-release.apk", "app-universal-release.apk")
    }
    into(layout.buildDirectory.dir("release-apks"))
    doFirst {
        check(source.files.size == 2) { "Expected signed ARM64 and universal APKs. Check release signing." }
    }
}
