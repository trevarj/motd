plugins {
    alias(libs.plugins.android.library)
}

val aiPins =
    rootProject
        .file("third_party/ai/source.lock")
        .readLines()
        .filter { it.isNotBlank() && !it.startsWith('#') }
        .associate { it.substringBefore('=') to it.substringAfter('=') }
val supportedAiAbis = aiPins.getValue("ANDROID_ABIS").split(',')
val aiAbis =
    providers
        .gradleProperty("motdAiAbis")
        .map { value -> value.split(',').map(String::trim) }
        .getOrElse(supportedAiAbis)
require(aiAbis.all { it in supportedAiAbis }) {
    "motdAiAbis must be a non-empty comma-separated list of arm64-v8a and/or x86_64"
}

android {
    namespace = "io.github.trevarj.motd.ai.translate"
    compileSdk {
        version =
            release(37) {
                minorApiLevel = 1
            }
    }
    ndkVersion = aiPins.getValue("ANDROID_NDK_VERSION")
    defaultConfig {
        minSdk = 26
        ndk { abiFilters += aiAbis }
        consumerProguardFiles("consumer-rules.pro")
        externalNativeBuild {
            cmake {
                arguments += listOf("-DANDROID_STL=c++_static", "-DMOTD_DEBUG_OPTIMIZATION=${aiPins.getValue("CMAKE_DEBUG_OPTIMIZATION")}")
                targets += "motd_translate"
                providers.environmentVariable("CMAKE_MAKE_PROGRAM").orNull?.let {
                    arguments += "-DCMAKE_MAKE_PROGRAM=$it"
                }
                // AGP invokes Ninja directly instead of honoring cmake --build's environment cap.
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
            version = aiPins.getValue("CMAKE_VERSION")
        }
    }
}

kotlin { jvmToolchain(21) }

dependencies {
    implementation(libs.coroutines.core)
}
