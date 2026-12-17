pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        exclusiveContent {
            forRepository {
                maven("https://repo1.maven.org/maven2") {
                    name = "MavenCentralGroovy"
                }
            }
            filter { includeGroup("org.apache.groovy") }
        }
    }
}
rootProject.name = "motd"
include(":irc", ":ai-whisper", ":ai-nemotron", ":ai-text", ":ai-translate", ":app", ":benchmark")
