plugins {
    alias(libs.plugins.kotlin.jvm) apply false
}

val easyLoggerVersion = libs.versions.easylogger.get()
val releaseCheckRepository = providers.gradleProperty("releaseCheckRepository")
    .map { layout.projectDirectory.dir(it) }

subprojects {
    group = "io.github.airdaydreamers.easylogger.plugin"
    version = easyLoggerVersion

    plugins.withId("maven-publish") {
        releaseCheckRepository.orNull?.let { directory ->
            extensions.configure<PublishingExtension> {
                repositories.maven {
                    name = "releaseCheck"
                    url = directory.asFile.toURI()
                }
            }
        }
    }
}
