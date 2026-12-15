plugins {
    alias(libs.plugins.android.library)
}

val pins = rootProject.file("third_party/ai/source.lock").readLines().associate { it.substringBefore('=') to it.substringAfter('=') }
val supportedAiAbis = listOf("arm64-v8a", "x86_64")
val aiAbis =
    providers
        .gradleProperty("motdAiAbis")
        .map { value -> value.split(',').map(String::trim) }
        .getOrElse(supportedAiAbis)
require(aiAbis.all { it in supportedAiAbis }) {
    "motdAiAbis must be a non-empty comma-separated list of arm64-v8a and/or x86_64"
}

android {
    namespace = "io.github.trevarj.motd.ai.nemotron"
    compileSdk {
        version =
            release(37) {
                minorApiLevel = 1
            }
    }
    ndkVersion = pins.getValue("ANDROID_NDK_VERSION")
    buildFeatures { buildConfig = true }
    defaultConfig {
        minSdk = 26
        ndk { abiFilters += aiAbis }
        val url = "https://huggingface.co/${pins.getValue("NEMOTRON_MODEL_REPOSITORY")}/resolve/${pins.getValue("NEMOTRON_MODEL_REVISION")}/${pins.getValue("NEMOTRON_MODEL_FILE")}"
        buildConfigField("String", "NEMOTRON_MODEL_URL", "\"$url\"")
        buildConfigField("String", "NEMOTRON_MODEL_SHA256", "\"${pins.getValue("NEMOTRON_MODEL_SHA256")}\"")
        buildConfigField("long", "NEMOTRON_MODEL_BYTES", "${pins.getValue("NEMOTRON_MODEL_BYTES")}L")
        externalNativeBuild {
            cmake {
                arguments +=
                    listOf(
                        "-DANDROID_STL=c++_static",
                        "-DMOTD_DEBUG_OPTIMIZATION=${pins.getValue("CMAKE_DEBUG_OPTIMIZATION")}",
                        "-DMOTD_CPU_TREE_SHA256=${pins.getValue("TRANSCRIBE_CPU_TREE_SHA256")}",
                        "-DMOTD_GGML_COMMIT=${pins.getValue("TRANSCRIBE_GGML_COMMIT")}",
                    )
                providers.environmentVariable("CMAKE_MAKE_PROGRAM").orNull?.let {
                    arguments += "-DCMAKE_MAKE_PROGRAM=$it"
                }
                providers.environmentVariable("CMAKE_BUILD_PARALLEL_LEVEL").orNull?.let { value ->
                    val jobs = value.toIntOrNull()
                    require(jobs != null && jobs > 0) { "CMAKE_BUILD_PARALLEL_LEVEL must be a positive integer" }
                    arguments +=
                        listOf(
                            "-DCMAKE_JOB_POOLS=motd_build=$jobs",
                            "-DCMAKE_JOB_POOL_COMPILE=motd_build",
                            "-DCMAKE_JOB_POOL_LINK=motd_build",
                        )
                }
            }
        }
    }
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = pins.getValue("CMAKE_VERSION")
        }
    }
}

kotlin { jvmToolchain(21) }

dependencies {
    implementation(project(":ai-whisper"))
    implementation(libs.coroutines.core)
    testImplementation(libs.junit)
}
