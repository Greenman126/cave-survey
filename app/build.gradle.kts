import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Survex's cavern, built from survex/ with the Android NDK for each processor type the app
// supports: 32-bit ARM (the Galaxy Tab Active2 runs 32-bit Android), 64-bit ARM (newer
// phones and tablets) and x86_64 (emulators). See survex/README.md.
val cavernAbis = listOf("armeabi-v7a", "arm64-v8a", "x86_64")
val cavernLibs = layout.buildDirectory.dir("cavern/jniLibs").get().asFile

fun findNdk(): String? {
    listOf("ANDROID_NDK_HOME", "ANDROID_NDK_ROOT", "ANDROID_NDK_LATEST_HOME").forEach { name ->
        System.getenv(name)?.takeIf { File(it).isDirectory }?.let { return it }
    }
    val props = rootProject.file("local.properties").takeIf { it.exists() }?.readLines().orEmpty()
    props.firstOrNull { it.startsWith("ndk.dir=") }?.substringAfter('=')?.trim()?.let { return it }
    val sdk = props.firstOrNull { it.startsWith("sdk.dir=") }?.substringAfter('=')?.trim()
        ?: System.getenv("ANDROID_HOME") ?: System.getenv("ANDROID_SDK_ROOT")
    return sdk?.let { File(it, "ndk").listFiles()?.filter { d -> d.isDirectory }?.maxByOrNull { d -> d.name }?.path }
}

val buildCavern by tasks.registering(Exec::class) {
    description = "Builds Survex's cavern for Android with the NDK"
    val survex = rootProject.file("survex")
    inputs.dir(survex.resolve("src"))
    inputs.dir(survex.resolve("stub"))
    inputs.file(survex.resolve("config.h"))
    inputs.file(survex.resolve("build.sh"))
    outputs.dir(cavernLibs)
    findNdk()?.let { environment("ANDROID_NDK_HOME", it) }
    commandLine(listOf("sh", survex.resolve("build.sh").path, cavernLibs.path) + cavernAbis)
}
tasks.named("preBuild") { dependsOn(buildCavern) }

android {
    namespace = "cavesurvey.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "cavesurvey.app"
        // Android 8.0. The Galaxy Tab Active2 shipped with 7.1 and was updated to 9 (its last),
        // so this covers it once updated, and every newer Tab Active. 8.0 is also where
        // java.nio.file's atomic rename, which the safety layer relies on, arrived.
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
    }

    // One fixed debug key, kept in the repository, so every build from GitHub installs over
    // the last one. A new key each build made Android refuse the update, and removing the app
    // to install it cut the new copy off from the survey files the old one made.
    // It is a debug key only: never use it for a release.
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debug")
        }
        release {
            isMinifyEnabled = false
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

    sourceSets["main"].jniLibs.srcDir(cavernLibs)
    // Survex's message file, copied out at first use (see CaveSurveyApp.makeCavern).
    sourceSets["main"].assets.srcDir(rootProject.file("survex/assets"))

    packaging {
        jniLibs {
            // Install libcavern.so as a real file in the app's library folder, so it can be run.
            useLegacyPackaging = true
        }
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.systemProperty("roborazzi.test.record", "true")
                // The screen pictures run the real cavern built for this computer, when there is one.
                it.dependsOn(":lib:survex:buildHostCavern")
                it.systemProperty("cavern.exe", rootProject.file("lib/survex/build/cavern-host/cavern").path)
                it.systemProperty("survex.lib", rootProject.file("survex/assets/survex").path)
                // A failed check's whole message in the build log, since the reports are hard to reach.
                it.testLogging {
                    events("failed")
                    exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
                }
            }
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":core"))
    implementation(platform("androidx.compose:compose-bom:2025.06.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.10.1")
    // FileProvider, for sharing exported files.
    implementation("androidx.core:core:1.15.0")

    // Screen pictures at the Tab Active2's size, drawn on the computer by Robolectric.
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.15.1")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.46.1")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.46.1")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
