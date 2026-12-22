import java.net.URI
import java.security.MessageDigest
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

// Python for A0 Lite: python.org's official Android packages, pinned by version AND SHA-256 (python.org's
// release-file list publishes both). The build downloads each package once into the Gradle user home and checks
// its SHA-256 on every build: any other value fails the build. python.org ships 64-bit only.
val pythonVersion = "3.14.11"
val pythonPackages = mapOf(
    "arm64-v8a" to ("aarch64-linux-android" to "7d4ee7897a964d7045a4f0938d19491583a5e747165d69ad25dfa038189e8ab4"),
    "x86_64" to ("x86_64-linux-android" to "01b813a6500a0408a5294883dec293ccd8aff1c8a906e4701aa097176c4b0cd0"),
)
val pythonUnpacked = layout.buildDirectory.dir("python").get().asFile
fun pythonTarball(triplet: String) = File(gradle.gradleUserHomeDir, "a0pocket-python/python-$pythonVersion-$triplet.tar.gz")
// A0 Lite: ONE release, pinned by its tag and the SHA-256 of GitHub's archive of that tag; its files go into the APK
// as released, and the app adds only its own extensions (src/main/python-app: pocket.py, the bridge, and
// responses.py, OpenAI's Responses API).
val a0liteVersion = "0.19.0"
val a0liteTarball = File(gradle.gradleUserHomeDir, "a0pocket-python/a0lite-$a0liteVersion.tar.gz")
// X2: llama.cpp's server for the "phone model", from ONE pinned release; there is no x86_64 Android build of it.
val llamaVersion = "b13584"
val llamaTarball = File(gradle.gradleUserHomeDir, "a0pocket-python/llama-$llamaVersion-bin-android-arm64.tar.gz")
val pinnedDownloads = pythonPackages.values.map { (triplet, pinned) ->
    Triple("https://www.python.org/ftp/python/$pythonVersion/${pythonTarball(triplet).name}", pythonTarball(triplet), pinned)
} + Triple("https://github.com/agent0ai/a0lite/archive/refs/tags/v$a0liteVersion.tar.gz", a0liteTarball,
    "131a0bd2473d3744b009860af9a1c6dc4e36755eded488ca24594dc1a5af10ac") +
    Triple("https://github.com/ggml-org/llama.cpp/releases/download/$llamaVersion/${llamaTarball.name}", llamaTarball,
        "4eb6bf2dfec8889318b9c626d236dc1422c3935d79d394d4d0541e96bfc47de1")
fun sha256(file: File): String = MessageDigest.getInstance("SHA-256").let { digest ->
    file.inputStream().use { input ->
        val buffer = ByteArray(1 shl 16)
        while (true) { val n = input.read(buffer); if (n < 0) break; digest.update(buffer, 0, n) }
    }
    digest.digest().joinToString("") { "%02x".format(it) }
}

android {
    namespace = "io.github.king0james0.a0pocket"
    compileSdk = 36
    compileSdkMinor = 1

    defaultConfig {
        applicationId = "io.github.king0james0.a0pocket"
        minSdk = 34
        targetSdk = 35
        versionCode = 7
        versionName = "0.3.2"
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

        externalNativeBuild.cmake {
            abiFilters += pythonPackages.keys             // the other libraries keep their 32-bit builds; Python has none
            arguments += listOf("-DPYTHON_ROOT=${pythonUnpacked.invariantSeparatorsPath}", "-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON")
        }
    }

    ndkVersion = "27.3.13750724"                          // the NDK python.org builds the packages with (android-env.sh)
    externalNativeBuild.cmake {
        path = file("src/main/cpp/CMakeLists.txt")
        version = "3.22.1"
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

    sourceSets["androidTest"].assets.srcDir("src/test/resources/docs")      // the real Office files, read by both test kinds

    buildFeatures {
        compose = true
        buildConfig = true
    }

    // AGP's default list without "<dir>_*": that entry drops every asset folder whose name starts with "_", and
    // Python's library has such folders (compression/_common, zipfile/_path, _pyrepl, __phello__)
    androidResources.ignoreAssetsPattern = "!.svn:!.git:!.ds_store:!*.scc:.*:!CVS:!thumbs.db:!picasa.ini:!*~"

    // R5: Android extracts the native libraries into the app's library folder, the one place it lets an app run a
    // program from (liba0py.so, A0 Lite's python3); without this they stay inside the APK
    packaging.jniLibs.useLegacyPackaging = true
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
val offline = gradle.startParameter.isOffline
val fetchPython by tasks.registering {
    doLast {
        for ((url, file, pinned) in pinnedDownloads) {
            if (!file.isFile) {
                if (offline) throw GradleException("Download: ${file.name} is not downloaded yet. Run one build without --offline.")
                val part = File(file.path + ".part").apply { parentFile.mkdirs() }
                URI(url).toURL().openStream().use { input -> part.outputStream().use { input.copyTo(it) } }
                val got = sha256(part)
                if (got != pinned) { part.delete(); throw GradleException("Download: $url sent SHA-256 $got, not the pinned $pinned.") }
                part.renameTo(file)
            }
            val got = sha256(file)
            if (got != pinned) throw GradleException("Download: $file has SHA-256 $got, not the pinned $pinned. Delete the file and build again.")
        }
    }
}
val unpackPython by tasks.registering(Sync::class) {
    dependsOn(fetchPython)
    for ((abi, pkg) in pythonPackages) into(abi) {
        from(tarTree(pythonTarball(pkg.first))) {
            include("prefix/include/**", "prefix/lib/libpython3.14.so", "prefix/lib/lib*_python.so", "prefix/lib/python3.14/**")
        }
    }
    into("a0lite") { from(tarTree(a0liteTarball)) { include("a0lite-$a0liteVersion/a0lite/**", "a0lite-$a0liteVersion/LICENSE") } }
    into("llama") {
        // the server, the libraries it links, and one CPU library per kind of ARM processor (it picks one at its start)
        from(tarTree(llamaTarball)) {
            include(listOf("llama-server", "libllama-server-impl.so", "libllama-common.so", "libllama.so", "libmtmd.so",
                "libggml.so", "libggml-base.so", "libggml-cpu-*.so").map { "llama-$llamaVersion/$it" })
            // the program too is named like a library, so the APK packer puts it with them (as liba0py.so)
            eachFile { relativePath = RelativePath(true, "llama", if (name == "llama-server") "libllama-server.so" else name) }
            includeEmptyDirs = false
        }
    }
    into(pythonUnpacked)
    // The checksum list of A0 Lite's files, from the pinned archive: the app's test compares the phone's copy with it.
    doLast {
        val root = File(pythonUnpacked, "a0lite/a0lite-$a0liteVersion/a0lite")
        val sums = root.walkTopDown().filter { it.isFile }.map { "${sha256(it)}  ${it.relativeTo(root).invariantSeparatorsPath}" }
        File(pythonUnpacked, "a0lite.sha256").writeText(sums.sorted().joinToString("\n", postfix = "\n"))
    }
}

// What an app does not use stays out of the APK: the test suite and its modules, IDLE, Tk, ensurepip, pydoc's
// topics, and the build-time config folder. The rest of the library is the same for both ABIs except the files
// in pythonPerAbi, which go into python-abi/<abi>/; PythonRuntime puts the phone's own ABI over python/.
val pythonLeftOut = listOf("test/**", "idlelib/**", "tkinter/**", "turtledemo/**", "ensurepip/**", "pydoc_data/**",
    "config-3.14-*/**", "build-details.json", "lib-dynload/_test*", "lib-dynload/_ctypes_test*", "lib-dynload/xx*",
    "lib-dynload/_xxtestfuzz*", "**/__pycache__/**")
val pythonPerAbi = listOf("lib-dynload/**", "_sysconfigdata_*", "_sysconfig_vars_*")
abstract class PythonSync : Sync() {
    @get:OutputDirectory abstract val outputDir: DirectoryProperty
}
androidComponents.onVariants { variant ->
    val variantName = variant.name.replaceFirstChar(Char::uppercase)
    variant.sources.assets!!.addGeneratedSourceDirectory(tasks.register<PythonSync>("python${variantName}Assets") {
        dependsOn(unpackPython)
        into("python/lib/python3.14") {
            from(File(pythonUnpacked, "arm64-v8a/prefix/lib/python3.14")) { exclude(pythonLeftOut + pythonPerAbi) }
        }
        for (abi in pythonPackages.keys) into("python-abi/$abi/lib/python3.14") {
            from(File(pythonUnpacked, "$abi/prefix/lib/python3.14")) { include(pythonPerAbi); exclude(pythonLeftOut) }
        }
        // a test on the build PC leaves python-app/__pycache__ (with that PC's path inside); it never ships (2026-12-21)
        into("python-app") { from("src/main/python-app", File(pythonUnpacked, "a0lite.sha256")); exclude("**/__pycache__/**") }
        into("python-app/a0lite") { from(File(pythonUnpacked, "a0lite/a0lite-$a0liteVersion/a0lite")) }
        // the APK packer unzips a file whose name ends in .gz; python.org's library has none today
        eachFile { if (this.name.endsWith(".gz")) throw GradleException("Python: ${this.path} ends in .gz, which the APK packer changes") }
        into(outputDir)
    }, PythonSync::outputDir)
    variant.sources.jniLibs!!.addGeneratedSourceDirectory(tasks.register<PythonSync>("python${variantName}JniLibs") {
        dependsOn(unpackPython)
        for (abi in pythonPackages.keys) into(abi) {
            from(File(pythonUnpacked, "$abi/prefix/lib")) { include("libpython3.14.so", "lib*_python.so") }
        }
        into("arm64-v8a") { from(File(pythonUnpacked, "llama")) }
        into(outputDir)
    }, PythonSync::outputDir)
}

tasks.configureEach {
    if (name == "preReleaseBuild") dependsOn(checkReleaseKey)
    if (name.startsWith("configureCMake") || name.startsWith("buildCMake")) dependsOn(unpackPython)
}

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
