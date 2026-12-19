pluginManagement {
    repositories {
        exclusiveContent {
            forRepository {
                maven {
                    url = uri(file(providers.gradleProperty("releaseCheckRepository").get()))
                    metadataSources {
                        mavenPom()
                        ignoreGradleMetadataRedirection()
                    }
                }
            }
            filter { includeGroup("io.github.airdaydreamers.easylogger.plugin") }
        }
        mavenCentral()
        google()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        exclusiveContent {
            forRepository {
                maven {
                    url = uri(file(providers.gradleProperty("releaseCheckRepository").get()))
                    metadataSources {
                        mavenPom()
                        ignoreGradleMetadataRedirection()
                    }
                }
            }
            filter { includeGroup("io.github.airdaydreamers.easylogger.plugin") }
        }
        mavenCentral()
        google()
    }
}

rootProject.name = "easylogger-release-consumer"
