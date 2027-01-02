import com.android.build.api.artifact.SingleArtifact
import com.android.build.api.variant.BuiltArtifactsLoader
import com.google.devtools.ksp.gradle.KspAATask
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.bundling.Zip
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Properties
import java.util.zip.ZipFile

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.room)
}

room {
    schemaDirectory("$projectDir/schemas")
}

// Opt in for release-only characterization without slowing routine builds or checking generated
// reports into source control: ./gradlew :app:compileReleaseKotlin -PmotdComposeMetrics=true
if (providers.gradleProperty("motdComposeMetrics").map(String::toBoolean).getOrElse(false)) {
    composeCompiler {
        reportsDestination.set(layout.buildDirectory.dir("compose_compiler"))
        metricsDestination.set(layout.buildDirectory.dir("compose_compiler"))
    }
}

val motdPlay = providers.gradleProperty("motdPlay").map(String::toBooleanStrict).getOrElse(false)
val libboxSourceBuild = providers.gradleProperty("motdLibboxSource").orNull?.toBoolean() ?: false
val libboxAar =
    providers.gradleProperty("motdLibboxAar").orNull?.let(::file)
        ?: file("libs/libbox.aar")
val libboxManifest =
    providers.gradleProperty("motdLibboxManifest").orNull?.let(::file)
        ?: file("libs/libbox-v1.13.12.manifest")
val libboxNdkVersion =
    rootProject
        .file("third_party/sing-box/source.lock")
        .readLines()
        .singleOrNull { it.startsWith("ANDROID_NDK_VERSION=") }
        ?.substringAfter('=')
        ?.takeIf(String::isNotBlank)
        ?: error("third_party/sing-box/source.lock must pin ANDROID_NDK_VERSION")

val benchmarkAbi = providers.gradleProperty("motdBenchmarkAbi").getOrElse("arm64-v8a")
require(benchmarkAbi in setOf("arm64-v8a", "x86_64")) { "motdBenchmarkAbi must be arm64-v8a or x86_64" }

// The release/debug APKs ship the pinned arm64 native core. Hermetic UI tests exercise plain IRC
// on an x86_64 emulator, so derive an AAR that retains the generated Java API but omits JNI. This
// keeps the E2E build installable without pretending that embedded obfuscation supports x86_64.
val libboxE2eAar =
    tasks.register<Zip>("libboxE2eAar") {
        from(zipTree(libboxAar))
        exclude("jni/**")
        archiveFileName.set("libbox-e2e-no-jni.aar")
        destinationDirectory.set(layout.buildDirectory.dir("generated/e2e-libs"))
        isPreserveFileTimestamps = false
        isReproducibleFileOrder = true
    }

abstract class BundleThirdPartyNotices : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val documents: ConfigurableFileCollection

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val apacheLicense: RegularFileProperty

    @get:OutputDirectory abstract val assets: DirectoryProperty

    @TaskAction
    fun bundle() {
        for (document in documents.files) {
            document.copyTo(assets.file(document.name).get().asFile, overwrite = true)
        }
        apacheLicense.get().asFile.copyTo(assets.file("Apache-2.0.txt").get().asFile, overwrite = true)
    }
}

abstract class VerifyLibboxArtifact : DefaultTask() {
    @get:InputFile abstract val aar: RegularFileProperty

    @get:InputFile abstract val manifest: RegularFileProperty

    @get:Input abstract val expectedVersion: Property<String>

    @get:Input abstract val expectedNdkVersion: Property<String>

    @get:Input abstract val expectedSha256: Property<String>

    @get:Input abstract val enforcePinnedSha256: Property<Boolean>

    @TaskAction
    fun verify() {
        check(aar.get().asFile.isFile) { "libbox AAR does not exist: ${aar.get().asFile}" }
        check(manifest.get().asFile.isFile) {
            "libbox manifest does not exist: ${manifest.get().asFile}"
        }
        val values =
            Properties().also {
                manifest
                    .get()
                    .asFile
                    .inputStream()
                    .use(it::load)
            }
        check(values.getProperty("sing-box-version") == expectedVersion.get()) {
            "libbox manifest version must be ${expectedVersion.get()}"
        }
        check(values.getProperty("android-ndk-version") == expectedNdkVersion.get()) {
            "libbox manifest NDK must be ${expectedNdkVersion.get()}"
        }
        check(values.getProperty("abis") == "arm64-v8a") {
            "libbox manifest must declare only arm64-v8a"
        }
        val digest = MessageDigest.getInstance("SHA-256")
        aar.get().asFile.inputStream().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        val actualSha256 = digest.digest().joinToString("") { "%02x".format(it) }
        check(values.getProperty("libbox-aar-sha256") == actualSha256) {
            "libbox manifest SHA-256 does not match the generated AAR"
        }
        if (enforcePinnedSha256.get()) {
            check(actualSha256 == expectedSha256.get()) {
                "libbox AAR SHA-256 does not match the pinned value"
            }
        }
        ZipFile(aar.get().asFile).use { archive ->
            val nativeEntries =
                archive
                    .entries()
                    .asSequence()
                    .map { it.name }
                    .filter { it.startsWith("jni/") && !it.endsWith("/") }
                    .sorted()
                    .toList()
            check(nativeEntries == listOf("jni/arm64-v8a/libbox.so")) {
                "libbox AAR must contain only jni/arm64-v8a/libbox.so, found $nativeEntries"
            }
        }
    }
}

abstract class VerifyDebugAiNativeAars : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val whisperAar: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val nemotronAar: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val textAar: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val translateAar: RegularFileProperty

    @TaskAction
    fun verify() {
        AiNativeArtifactVerifier.verifyAar(whisperAar.get().asFile, "ai-whisper debug AAR", setOf("libmotd_whisper.so"))
        AiNativeArtifactVerifier.verifyAar(nemotronAar.get().asFile, "ai-nemotron debug AAR", setOf("libmotd_nemotron.so"))
        AiNativeArtifactVerifier.verifyAar(textAar.get().asFile, "ai-text debug AAR", setOf("libmotd_text.so"))
        AiNativeArtifactVerifier.verifyAar(translateAar.get().asFile, "ai-translate debug AAR", setOf("libmotd_translate.so"))
    }
}

object AiNativeArtifactVerifier {
    fun verifyAar(
        archive: File,
        label: String,
        libraryNames: Set<String>,
    ) {
        val entries = readEntries(archive, label)
        val expected =
            listOf("arm64-v8a", "x86_64")
                .flatMap { abi -> libraryNames.map { name -> "jni/$abi/$name" } }
                .sorted()
        val aiLibraries = entries.filter(::isAiRuntimeLibrary)
        check(aiLibraries == expected) {
            "$label must contain exactly $expected; found AI JNI entries $aiLibraries"
        }
        val jniEntries = entries.filter { it.startsWith("jni/") }
        check(jniEntries == expected) {
            "$label must contain no JNI files except $expected; found $jniEntries"
        }
        rejectLeakedRuntimeLibraries(label, entries)
        rejectModelWeights(label, entries)
    }

    fun verifyApk(
        archive: File,
        label: String,
        abi: String,
        rejectLibbox: Boolean,
    ) {
        val entries = readEntries(archive, label)
        val expectedAiLibraries =
            listOf(
                "lib/$abi/libmotd_nemotron.so",
                "lib/$abi/libmotd_text.so",
                "lib/$abi/libmotd_translate.so",
                "lib/$abi/libmotd_whisper.so",
            ).sorted()
        val aiLibraries = entries.filter(::isAiRuntimeLibrary)
        check(aiLibraries == expectedAiLibraries) {
            "$label must contain exactly $expectedAiLibraries; found AI JNI entries $aiLibraries"
        }
        val unexpectedAbiEntries =
            entries.filter {
                it.startsWith("lib/") &&
                    it.substringAfter("lib/").substringBefore('/') != abi
            }
        check(unexpectedAbiEntries.isEmpty()) {
            "$label must contain native files only for $abi; found $unexpectedAbiEntries"
        }
        if (rejectLibbox) {
            val libboxEntries = entries.filter { it.substringAfterLast('/') == "libbox.so" }
            check(libboxEntries.isEmpty()) {
                "$label must not package libbox.so; found $libboxEntries"
            }
        }
        rejectLeakedRuntimeLibraries(label, entries)
        rejectModelWeights(label, entries)
    }

    private fun readEntries(
        archive: File,
        label: String,
    ): List<String> {
        check(archive.isFile) { "$label does not exist: $archive" }
        return try {
            ZipFile(archive).use { zip ->
                zip
                    .entries()
                    .asSequence()
                    .filterNot { it.isDirectory }
                    .map { it.name }
                    .sorted()
                    .toList()
            }
        } catch (failure: IOException) {
            throw GradleException("$label is not a readable ZIP archive: $archive", failure)
        }
    }

    private fun rejectLeakedRuntimeLibraries(
        label: String,
        entries: List<String>,
    ) {
        val leaked =
            entries.filter {
                val name = it.substringAfterLast('/').lowercase()
                name.endsWith(".so") &&
                    (
                        name.startsWith("libggml") ||
                            name.startsWith("libllama") ||
                            name.startsWith("libwhisper") ||
                            name.startsWith("libtinyasr") ||
                            name.startsWith("libtranscribe") ||
                            name.startsWith("libleanmt") ||
                            name.startsWith("libruy") ||
                            name.startsWith("libcpuinfo") ||
                            name.startsWith("libsentencepiece") ||
                            name == "libc++_shared.so"
                    )
            }
        check(leaked.isEmpty()) {
            "$label must statically link private AI runtime dependencies; found leaked shared libraries $leaked"
        }
    }

    private fun rejectModelWeights(
        label: String,
        entries: List<String>,
    ) {
        val weights = entries.filter(::isModelWeight)
        check(weights.isEmpty()) {
            "$label must not package model weights under assets/resources/JNI; found $weights"
        }
    }

    private fun isAiRuntimeLibrary(path: String): Boolean {
        val name = path.substringAfterLast('/')
        return name.startsWith("libmotd_") && name.endsWith(".so")
    }

    private fun isModelWeight(path: String): Boolean {
        val normalized = path.lowercase()
        if (
            !normalized.startsWith("assets/") &&
            !normalized.startsWith("res/") &&
            !normalized.startsWith("resources/") &&
            !normalized.startsWith("jni/") &&
            !normalized.startsWith("lib/")
        ) {
            return false
        }
        if (normalized.endsWith(".tzf.gz") || normalized.endsWith(".onnx.gz")) return true
        return when (normalized.substringAfterLast('.', "")) {
            "bin",
            "ckpt",
            "ggml",
            "gguf",
            "model",
            "onnx",
            "pt",
            "ort",
            "pb",
            "pth",
            "safetensors",
            "spm",
            "tflite",
            "tzf",
            "weights",
            -> true

            else -> false
        }
    }
}

abstract class VerifyAiNativeApk : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val apkDirectory: DirectoryProperty

    @get:Internal
    abstract val builtArtifactsLoader: Property<BuiltArtifactsLoader>

    @get:Input abstract val apkLabel: Property<String>

    @get:Input abstract val abi: Property<String>

    @get:Input abstract val rejectLibbox: Property<Boolean>

    @TaskAction
    fun verify() {
        val label = apkLabel.get()
        val apk =
            builtArtifactsLoader
                .get()
                .load(apkDirectory.get())
                ?.elements
                ?.singleOrNull()
                ?: error("Expected exactly one $label in ${apkDirectory.get().asFile}")
        AiNativeArtifactVerifier.verifyApk(File(apk.outputFile), label, abi.get(), rejectLibbox.get())
    }
}

fun quotedBuildConfigValue(value: String): String = "\"${value.replace("\\", "\\\\").replace("\"", "\\\"")}\""

val configuredVersionName =
    System
        .getenv("MOTD_VERSION_NAME")
        ?.takeIf(String::isNotBlank)
        ?: providers.gradleProperty("motdVersionName").orNull?.takeIf(String::isNotBlank)
        ?: "0.10.2"
val configuredVersionCode =
    System.getenv("MOTD_VERSION_CODE")?.toIntOrNull()
        ?: providers.gradleProperty("motdVersionCode").orNull?.toIntOrNull()
        ?: 10002
val sourceCommit =
    System
        .getenv("MOTD_SOURCE_COMMIT")
        ?.takeIf(String::isNotBlank)
        ?: providers.gradleProperty("motdSourceCommit").orNull?.takeIf(String::isNotBlank)
        ?: "unknown"

android {
    namespace = "io.github.trevarj.motd"
    compileSdk {
        version =
            release(37) {
                minorApiLevel = 1
            }
    }
    // The same pinned NDK builds libbox and performs final native packaging.
    ndkVersion = libboxNdkVersion

    // F-Droid rejects AGP's dependency metadata APK signing block. Dependency provenance is
    // pinned and published separately through the fdroiddata recipe and release source bundle.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    defaultConfig {
        applicationId = "io.github.trevarj.motd"
        minSdk = 26
        targetSdk = 36
        // Release CI and F-Droid supply these explicitly; the checked-in Gradle properties provide
        // a deterministic fallback for source builds outside either service.
        versionName = configuredVersionName
        versionCode = configuredVersionCode
        buildConfigField("String", "MOTD_SOURCE_COMMIT", quotedBuildConfigValue(sourceCommit))
        buildConfigField("boolean", "MOTD_PLAY", motdPlay.toString())
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        testInstrumentationRunnerArguments["clearPackageData"] = "true"
    }
    androidResources {
        // SoundPool opens configured cues through AssetManager.openFd, which requires stored WAVs.
        noCompress += "wav"
    }

    // Signing only when CI secrets are present; local/debug builds never fail on this.
    val signingPrefix = if (motdPlay) "MOTD_PLAY_UPLOAD_" else "MOTD_"
    val keystorePath = System.getenv("${signingPrefix}KEYSTORE_PATH")
    if (keystorePath != null) {
        signingConfigs {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("${signingPrefix}KEYSTORE_PASSWORD")
                keyAlias = System.getenv("${signingPrefix}KEY_ALIAS")
                keyPassword = System.getenv("${signingPrefix}KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            // Distinct applicationId so a debug build can coexist with the released APK
            // (they carry different signing keys; same id + different key = install failure).
            applicationIdSuffix = if (motdPlay) ".play.debug" else ".debug"
            versionNameSuffix = "-debug"
            isPseudoLocalesEnabled = true
            ndk { abiFilters += "arm64-v8a" }
        }
        release {
            // Optimize only Play DEX. Keep the reproducible GitHub/F-Droid APK on D8.
            isMinifyEnabled = motdPlay
            if (motdPlay) {
                proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "src/play/proguard-rules.pro")
            }
            if (keystorePath != null) signingConfig = signingConfigs.getByName("release")
            ndk { abiFilters += "arm64-v8a" }
        }
        create("e2e") {
            isDebuggable = true
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            isPseudoLocalesEnabled = true
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("debug")
            ndk { abiFilters += "x86_64" }
        }
        // Release twin for :benchmark: not debuggable, shell-profileable, debug-signed and installed
        // beside other builds. -PmotdBenchmarkAbi=x86_64 targets an emulator without libbox JNI.
        create("benchmark") {
            initWith(getByName("release"))
            isMinifyEnabled = false // Neither benchmark nor historybench is a Play release.
            isDebuggable = false
            isProfileable = true
            applicationIdSuffix = ".benchmark"
            versionNameSuffix = "-benchmark"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
            ndk {
                abiFilters.clear()
                abiFilters += benchmarkAbi
            }
        }
        // Disposable, profileable cold-start target. No overlap with the user's macrobenchmark APK.
        create("historybench") {
            initWith(getByName("benchmark"))
            applicationIdSuffix = ".historybench"
            versionNameSuffix = "-historybench"
            matchingFallbacks += listOf("release")
        }
    }
    // Production APKs remain arm64-only while this is the only packaged libbox artifact. The
    // debuggable E2E variant is deliberately x86_64 and contains no libbox JNI (see above).
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testBuildType = "e2e"
    testOptions {
        unitTests { isIncludeAndroidResources = true } // Robolectric
        execution = "ANDROIDX_TEST_ORCHESTRATOR"
    }
    sourceSets {
        getByName("test") {
            resources.directories.add("$projectDir/schemas")
            if (motdPlay) kotlin.directories.add("src/testPlay/kotlin")
        }
        if (motdPlay) {
            getByName("main") {
                kotlin.directories.add("src/play/kotlin")
                res.directories.add("src/play/res")
            }
        }
    }

    lint {
        warningsAsErrors = true
        ignoreTestSources = providers.gradleProperty("motdMainSourcesLint").orNull == "true"
        // Dependency versions are catalog-pinned; upgrade nags are intentional noise.
        disable += "GradleDependency"
        // The AGP version is catalog-pinned; the upgrade nag is intentional noise.
        disable += "AndroidGradlePluginVersion"
        // compileSdk 37.1 / targetSdk 36 is an intentional split: compile against the pinned SDK
        // while targeting the latest stable Android behavior. The resulting nag is noise.
        disable += "OldTargetApi"
        // The stock build can request a battery exemption for its always-on IRC connection.
        if (!motdPlay) disable += "BatteryLife"
        // The pinned libbox artifact is arm64-only; ChromeOS x86_64 translation support is outside
        // the current APK contract.
        disable += "ChromeOsAbiSupport"
    }
}

val verifyLibboxArtifact =
    tasks.register<VerifyLibboxArtifact>("verifyLibboxArtifact") {
        group = "verification"
        description = "Verifies the libbox AAR against its manifest and pinned source contract."
        aar.set(libboxAar)
        manifest.set(libboxManifest)
        expectedVersion.set("v1.13.12")
        expectedNdkVersion.set(libboxNdkVersion)
        expectedSha256.set("9feeb74fb1312322dd1eb95e45e47f98d4c69b57ec9298d643a1e8dd076f419e")
        enforcePinnedSha256.set(!libboxSourceBuild)
    }

tasks.register<VerifyDebugAiNativeAars>("verifyDebugAiNativeAars") {
    group = "verification"
    description = "Verifies the four debug AI runtime AARs for both supported ABIs."
    dependsOn(
        ":ai-whisper:bundleDebugAar",
        ":ai-nemotron:bundleDebugAar",
        ":ai-text:bundleDebugAar",
        ":ai-translate:bundleDebugAar",
    )
    whisperAar.set(
        rootProject.layout.projectDirectory.file(
            "ai-whisper/build/outputs/aar/ai-whisper-debug.aar",
        ),
    )
    nemotronAar.set(rootProject.layout.projectDirectory.file("ai-nemotron/build/outputs/aar/ai-nemotron-debug.aar"))
    textAar.set(rootProject.layout.projectDirectory.file("ai-text/build/outputs/aar/ai-text-debug.aar"))
    translateAar.set(rootProject.layout.projectDirectory.file("ai-translate/build/outputs/aar/ai-translate-debug.aar"))
}

tasks.register("verifyAiNativeArtifacts") {
    group = "verification"
    description = "Verifies the debug AI runtime AARs and the debug and E2E app APKs."
    dependsOn("verifyDebugAiNativeAars", "verifyDebugAiNativeArtifacts", "verifyE2eAiNativeArtifacts")
}

if (motdPlay) apply(from = "src/play/dependencies.gradle.kts")

androidComponents.onVariants { variant ->
    if (motdPlay) variant.sources.manifests.addStaticManifestFile("src/play/AndroidManifest.xml")
    val bundleNotices =
        tasks.register<BundleThirdPartyNotices>("bundle${variant.name.replaceFirstChar(Char::uppercaseChar)}ThirdPartyNotices") {
            documents.from(rootProject.file("THIRD_PARTY_NOTICES.md"), rootProject.file("LICENSE"))
            apacheLicense.set(rootProject.file("third_party/material-icons/LICENSE"))
        }
    variant.sources.assets?.addGeneratedSourceDirectory(bundleNotices, BundleThirdPartyNotices::assets)
}

androidComponents.onVariants { variant ->
    val buildType = variant.buildType ?: return@onVariants
    val expectedAbi =
        when (buildType) {
            "debug", "release" -> "arm64-v8a"
            "e2e" -> "x86_64"
            else -> return@onVariants
        }
    val variantSuffix = variant.name.replaceFirstChar(Char::uppercaseChar)
    tasks.register<VerifyAiNativeApk>("verify${variantSuffix}AiNativeArtifacts") {
        group = "verification"
        description = "Verifies $buildType APK native packaging."
        dependsOn("assemble$variantSuffix")
        apkDirectory.set(variant.artifacts.get(SingleArtifact.APK))
        builtArtifactsLoader.set(variant.artifacts.getBuiltArtifactsLoader())
        apkLabel.set("app $buildType APK")
        abi.set(expectedAbi)
        rejectLibbox.set(buildType == "e2e")
    }
}

tasks.matching { it.name == "check" || it.name.startsWith("assemble") }.configureEach {
    dependsOn(verifyLibboxArtifact)
}

kotlin { jvmToolchain(21) }

dependencies {
    implementation(project(":irc"))
    implementation(project(":ai-whisper"))
    implementation(project(":ai-nemotron"))
    implementation(project(":ai-text"))
    implementation(project(":ai-translate"))
    debugImplementation(files(libboxAar))
    releaseImplementation(files(libboxAar))
    add("e2eImplementation", files(libboxE2eAar))
    add("benchmarkImplementation", files(if (benchmarkAbi == "x86_64") libboxE2eAar else libboxAar))
    add("historybenchImplementation", files(if (benchmarkAbi == "x86_64") libboxE2eAar else libboxAar))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.material3.adaptive)
    implementation(libs.compose.material3.adaptive.layout)
    implementation(libs.compose.material3.adaptive.navigation)
    implementation(libs.compose.material.icons)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
    implementation(libs.activity.compose)
    implementation(libs.navigation.compose)
    implementation(libs.lifecycle.runtime.ktx)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.service)
    implementation(libs.lifecycle.process)
    implementation(libs.core.ktx)
    implementation(libs.exifinterface)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    ksp(libs.kotlin.metadata.jvm)
    implementation(libs.hilt.lifecycle.viewmodel.compose)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    implementation(libs.room.paging)
    ksp(libs.room.compiler)
    add("historybenchImplementation", libs.sqlite.bundled)
    add("historybenchImplementation", libs.sqlite.framework)
    implementation(libs.paging.runtime)
    implementation(libs.paging.compose)
    implementation(libs.datastore.preferences)
    // Three hand-authored bodymovin assets in res/raw carry motion that Compose specs cannot draw
    // (stroke trim draw-on). Runtime-only: no new networking, and colors stay theme-driven.
    implementation(libs.lottie.compose)
    // QR invite generation/decoding stays entirely on-device. CameraX supplies only preview/frame capture.
    implementation(libs.zxing.core)
    implementation(libs.camera.core)
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.view)
    implementation(libs.coil.compose)
    implementation(libs.coil.gif)
    implementation(libs.coil.video)
    implementation(libs.telephoto.zoomable.image.coil)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.session)
    implementation(libs.media3.datasource)
    implementation(libs.media3.datasource.okhttp)
    implementation(libs.media3.transformer)
    implementation(libs.media3.ui)
    // Explicit for the IRC-over-WebSocket transport; already present transitively
    // via Coil, pinned to the same resolved version in libs.versions.toml so nothing new resolves.
    implementation(libs.okhttp)
    implementation(libs.coroutines.android)
    implementation(libs.serialization.json)
    implementation(libs.unifiedpush.connector)
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.turbine)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    // Robolectric-driven Compose UI regression tests (chat-list scroll/placement behavior).
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    add("e2eImplementation", libs.compose.ui.test.manifest)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestUtil(libs.androidx.test.orchestrator)
    // Real WebSocket handshake for the WSS transport framing test.
    testImplementation(libs.okhttp.mockwebserver)
}

tasks.configureEach {
    when (name) {
        "installDebug" -> {
            tasks.named<KotlinCompile>("compileDebugKotlin").get().apply {
                incremental = false
                outputs.upToDateWhen { false }
            }
            tasks.named<KspAATask>("kspDebugKotlin").get().apply {
                kspConfig.incremental.set(false)
                outputs.upToDateWhen { false }
            }
        }

        "compileBenchmarkKotlin", "compileHistorybenchKotlin" -> {
            (this as KotlinCompile).incremental = false
            outputs.upToDateWhen { false }
        }

        "kspBenchmarkKotlin", "kspHistorybenchKotlin" -> {
            (this as KspAATask).kspConfig.incremental.set(false)
            outputs.upToDateWhen { false }
        }
    }
}

// Generated JUnit cases are deterministic only for the selected profile/seed/replay inputs.
tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
    // Robolectric 4.17's FileDescriptor interceptor uses SharedSecrets on JDK 21.
    jvmArgs("--add-exports=java.base/jdk.internal.access=ALL-UNNAMED")
    systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
    if (name == "testDebugUnitTest") {
        // Native Compose state degrades paging within ten shared Robolectric classes.
        forkEvery = 5
        if (providers.gradleProperty("motdParallelAppTests").map(String::toBoolean).getOrElse(false)) {
            maxParallelForks = 2
            jvmArgs("-XX:ActiveProcessorCount=2")
        }
    }
    listOf(
        "MOTD_FUZZ_PROFILE",
        "MOTD_FUZZ_SEED",
        "MOTD_FUZZ_CASE",
        "MOTD_FUZZ_CASES",
        "MOTD_FUZZ_STEPS",
        "MOTD_FUZZ_SHARD",
    ).forEach { name -> inputs.property(name, providers.environmentVariable(name).orElse("")) }
}
