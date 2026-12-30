import org.gradle.api.artifacts.VersionCatalogsExtension

val catalog = extensions.getByType<VersionCatalogsExtension>().named("libs")

dependencies {
    addProvider("implementation", catalog.findBundle("google-play").get())
}
