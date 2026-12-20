import java.text.SimpleDateFormat
import java.util.Date
import java.util.Properties
import java.util.TimeZone

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.aboutlibraries)              // the About screen's licence list
}

// Release signing: the maintainer's own key, kept OUTSIDE every repo. Read from the environment, or from
// gradle.properties in the Gradle user home (~/.gradle), never from this repo. With no usable key every
// release build fails: a release is never debug-signed and never unsigned.
val userHomeProperties = Properties().apply {
    File(gradle.gradleUserHomeDir, "gradle.properties").takeIf { it.isFile }?.inputStream()?.use { load(it) }
}
fun signingValue(name: String): String? =
    (providers.environmentVariable(name).orNull ?: userHomeProperties.getProperty(name))?.takeIf { it.isNotBlank() }
val releaseStore = signingValue("A0POCKET_KEYSTORE")?.let { File(it) }
val releaseStorePassword = signingValue("A0POCKET_KEYSTORE_PASSWORD")
val releaseKeyProblem: String? = when {
    releaseStore == null || releaseStorePassword == null ->
        "no release key. Set A0POCKET_KEYSTORE and A0POCKET_KEYSTORE_PASSWORD in the environment or in " +
            "~/.gradle/gradle.properties (never in this repo). BUILD_GATE.md, Release steps, says how."
    !releaseStore.isFile -> "A0POCKET_KEYSTORE names no file: $releaseStore"
    releaseStore.canonicalPath.startsWith(rootDir.canonicalPath + File.separator) ->
        "the keystore is inside the repo folder. Keep it outside every repo."
    else -> null
}

android {
    namespace = "io.github.king0james0.a0pocket"
    compileSdk = 36
    compileSdkMinor = 1

    defaultConfig {
        applicationId = "io.github.king0james0.a0pocket"
        minSdk = 34
        targetSdk = 35
        versionCode = 5
        versionName = "0.3.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        val buildDate = SimpleDateFormat("yyyy-MM-dd").apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(Date())

        val gitSha: String = try {
            providers.exec {
                commandLine("git", "rev-parse", "--short", "HEAD")
                isIgnoreExitValue = true
            }.standardOutput.asText.get().trim().ifEmpty { "unknown" }
        } catch (_: Exception) {
            "unknown"
        }

        buildConfigField("String", "GIT_SHA", "\"$gitSha\"")
        buildConfigField("String", "BUILD_DATE", "\"$buildDate\"")
    }

    signingConfigs {
        if (releaseKeyProblem == null) create("release") {
            storeFile = releaseStore
            storePassword = releaseStorePassword
            keyAlias = signingValue("A0POCKET_KEY_ALIAS") ?: "a0pocket"
            keyPassword = signingValue("A0POCKET_KEY_PASSWORD") ?: releaseStorePassword
        }
    }

    buildTypes {
        release {
            if (releaseKeyProblem == null) signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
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
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

aboutLibraries {
    // Licence texts the libraries' own metadata does not carry (BSD for libyuv in camera-core, Bouncy Castle),
    // copied from each project's LICENSE file, so the About screen shows the text those licences ask for.
    configPath = "config"
}

val checkReleaseKey by tasks.registering {
    val problem = releaseKeyProblem
    doLast { if (problem != null) throw GradleException("Release signing: $problem") }
}
tasks.configureEach { if (name == "preReleaseBuild") dependsOn(checkReleaseKey) }

dependencies {
    testImplementation(libs.junit)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.aboutlibraries.compose.m3)
    implementation(libs.markdown.renderer.m3)          // A0 replies drawn as markdown (bold, lists, code, tables)
    implementation(libs.androidx.browser)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.fragment)
    implementation(libs.coil.compose)
    implementation(libs.coil.video)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.ui)
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.androidx.camera.video)          // already pulled in by camera-view; the recorder uses it directly
    implementation(libs.zxing.android.embedded)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.socketio.client) { exclude(group = "org.json", module = "json") }
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.sshj) {
        // sshj pulls in slf4j-api; we provide slf4j-nop to silence its logs
        // instead of adding a full logging backend.
        exclude(group = "org.slf4j", module = "slf4j-jdk14")
    }
    implementation(libs.bouncycastle.bcprov)
    implementation(libs.bouncycastle.bcpkix)
    implementation(libs.eddsa)
    implementation(libs.slf4j.simple)
    implementation(libs.termlib) {                     // the terminal's screen (B7): ConnectBot's emulator, libvterm inside
        // termlib 0.1.0 declares these, but no class of it refers to them (its resources are 9 strings);
        // they would only add the View-system Material and AppCompat libraries to the APK
        exclude(group = "com.google.android.material")
        exclude(group = "androidx.appcompat")
        exclude(group = "org.jetbrains.kotlin", module = "kotlin-parcelize-runtime")
    }
    debugImplementation(libs.androidx.ui.tooling)
    // The emulator walk (BUILD_GATE.md): WalkTest and its runner.
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
