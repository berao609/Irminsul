import java.util.Properties
import java.util.zip.ZipFile

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.ksp)
}

val appVersionProperties = Properties().apply {
    val versionFile = rootProject.file("version.properties")
    require(versionFile.isFile) {
        "Missing version.properties at ${versionFile.absolutePath}"
    }
    versionFile.inputStream().use { load(it) }
}

// CI may override these values for uniquely numbered Debug builds. Official
// Release builds continue to use the values stored in version.properties.
val appVersionCode = providers.environmentVariable("APP_VERSION_CODE")
    .orNull
    ?.toIntOrNull()
    ?: appVersionProperties.getProperty("VERSION_CODE")
        ?.toIntOrNull()
        ?: error("VERSION_CODE must be a positive integer in version.properties")

val appVersionName = providers.environmentVariable("APP_VERSION_NAME")
    .orNull
    ?.takeIf { it.isNotBlank() }
    ?: appVersionProperties.getProperty("VERSION_NAME")
        ?.takeIf { it.isNotBlank() }
        ?: error("VERSION_NAME must be set in version.properties")

require(appVersionCode in 1..2_100_000_000) {
    "VERSION_CODE must be between 1 and 2,100,000,000"
}

val releaseKeystorePath = providers.environmentVariable("RELEASE_KEYSTORE_PATH").orNull
val releaseKeystorePassword = providers.environmentVariable("RELEASE_KEYSTORE_PASSWORD").orNull
val releaseKeyAlias = providers.environmentVariable("RELEASE_KEY_ALIAS").orNull
val releaseKeyPassword = providers.environmentVariable("RELEASE_KEY_PASSWORD").orNull

// CI supplies a dedicated persistent Debug keystore. Local development keeps
// Android's normal local Debug signing behavior when this path is absent.
val debugKeystorePath = providers.environmentVariable("DEBUG_KEYSTORE_PATH").orNull
val debugKeystorePassword = providers.environmentVariable("DEBUG_KEYSTORE_PASSWORD").orNull
val debugKeyAlias = providers.environmentVariable("DEBUG_KEY_ALIAS").orNull
val debugKeyPassword = providers.environmentVariable("DEBUG_KEY_PASSWORD").orNull

android {
    namespace = "com.irminsul.codex"

    // Android instrumentation tests use the platform MockContentResolver to
    // exercise provider failure and conflict behavior without a real vault.
    useLibrary("android.test.mock")
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.irminsul.codex"
        minSdk = 26
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = appVersionCode
        versionName = appVersionName
    }

    signingConfigs {
        create("release") {
            // A missing keystore deliberately points to a nonexistent file.
            // This makes release packaging fail instead of creating an unsigned APK.
            storeFile = file(releaseKeystorePath ?: "missing-release-keystore.jks")
            storePassword = releaseKeystorePassword.orEmpty()
            keyAlias = releaseKeyAlias.orEmpty()
            keyPassword = releaseKeyPassword.orEmpty()
        }

        if (debugKeystorePath != null) {
            create("persistentDebug") {
                storeFile = file(debugKeystorePath)
                storePassword = debugKeystorePassword.orEmpty()
                keyAlias = debugKeyAlias.orEmpty()
                keyPassword = debugKeyPassword.orEmpty()
            }
        }
    }

    buildTypes {
        debug {
            // GitHub Actions uses one persistent certificate across all Debug
            // artifacts. Local builds retain the standard local debug key.
            if (debugKeystorePath != null) {
                signingConfig = signingConfigs.getByName("persistentDebug")
            }
        }

        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    kotlin {
        compilerOptions {
            jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11
        }
    }

    buildFeatures {
        compose = true
    }

    sourceSets {
        getByName("androidTest").assets.directories.add("$projectDir/schemas")
    }

}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.lifecycleViewModelKtx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.lucide.android)
    implementation(libs.coil.compose)
    implementation(libs.okhttp)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.mlkit.text.recognition)
    implementation(libs.kxml2)
    implementation(libs.pdfbox.android)
    implementation(libs.markwon.core)
    implementation(libs.ratex.android)
    // Override PDFBox-Android's older transitive cryptography modules with the current patched line.
    implementation("org.bouncycastle:bcprov-jdk15to18:1.87")
    implementation("org.bouncycastle:bcpkix-jdk15to18:1.87")
    implementation("org.bouncycastle:bcutil-jdk15to18:1.87")

    testImplementation(libs.junit)
    testImplementation(libs.json)
    testImplementation(libs.mockwebserver)
    testImplementation(libs.okhttp.tls)
    testImplementation(libs.coroutinesTest)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.espresso.core)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}


// Verify the native RaTeX runtime is packaged for every supported release ABI.
// This catches successful Kotlin compilation with a missing JNI payload.
tasks.register("verifyDebugLatexNativePackaging") {
    dependsOn("assembleDebug")
    doLast {
        val apkFile = layout.buildDirectory.file("outputs/apk/debug/app-debug.apk").get().asFile
        check(apkFile.isFile) { "Debug APK was not produced: ${apkFile.absolutePath}" }
        ZipFile(apkFile).use { apk ->
            val supportedAbis = listOf("arm64-v8a", "armeabi-v7a", "x86_64")
            val nativeEntries = supportedAbis.map { abi ->
                val entryName = "lib/$abi/libratex_ffi.so"
                val entry = apk.getEntry(entryName)
                    ?: error("RaTeX native runtime is missing for supported ABI $abi")
                entryName to entry.size
            }
            val totalNativeBytes = nativeEntries.sumOf { it.second }
            println("RaTeX native packaging verified: $nativeEntries")
            println("RaTeX native payload across supported ABIs: $totalNativeBytes bytes")
        }
    }
}
