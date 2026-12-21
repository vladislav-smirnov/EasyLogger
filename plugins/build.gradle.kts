import com.vanniktech.maven.publish.MavenPublishBaseExtension
import org.gradle.api.publish.maven.MavenPublication

plugins {
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.maven.publish) apply false
}

val easyLoggerVersion = providers.gradleProperty("easyloggerVersion")
    .orNull
    ?.trim()
    ?.ifEmpty { null }
    ?: libs.versions.easylogger.get()
val centralRelease = providers.gradleProperty("centralRelease").isPresent
val releaseCheckRepository = providers.gradleProperty("releaseCheckRepository")
    .map { layout.projectDirectory.dir(it) }

subprojects {
    group = "io.github.airdaydreamers.easylogger.plugin"
    version = easyLoggerVersion

    plugins.withId("maven-publish") {
        tasks.withType<Jar>().configureEach {
            isPreserveFileTimestamps = false
            isReproducibleFileOrder = true
        }

        if (centralRelease) {
            apply(plugin = "com.vanniktech.maven.publish.base")
            extensions.configure<MavenPublishBaseExtension> {
                publishToMavenCentral(automaticRelease = false)
                signAllPublications()
            }
            extensions.configure<JavaPluginExtension> {
                withSourcesJar()
            }
            val documentationJar = tasks.register<Jar>("documentationJar") {
                archiveClassifier.set("javadoc")
                from(rootProject.layout.projectDirectory.file("../README.md"))
            }
            extensions.configure<PublishingExtension> {
                publications.withType<MavenPublication>().configureEach {
                    if (name == "maven" || name == "pluginMaven") {
                        artifact(documentationJar)
                    }
                    pom {
                        name.set("EasyLogger ${project.name}")
                        description.set("Kotlin compiler instrumentation for JVM and Android builds.")
                        url.set("https://github.com/vladislav-smirnov/EasyLogger")
                        licenses {
                            license {
                                name.set("Apache License, Version 2.0")
                                url.set("https://www.apache.org/licenses/LICENSE-2.0")
                            }
                        }
                        developers {
                            developer {
                                id.set("vladislav-smirnov")
                                name.set("Vladislav Smirnov")
                            }
                        }
                        scm {
                            connection.set("scm:git:https://github.com/vladislav-smirnov/EasyLogger.git")
                            developerConnection.set("scm:git:ssh://git@github.com/vladislav-smirnov/EasyLogger.git")
                            url.set("https://github.com/vladislav-smirnov/EasyLogger")
                        }
                    }
                }
            }
        }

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
