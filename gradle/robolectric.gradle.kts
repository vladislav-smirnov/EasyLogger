// Robolectric resolves the Android runtime inside the test worker.
val testJdk = extensions.getByType<JavaToolchainService>().launcherFor {
    languageVersion.set(JavaLanguageVersion.of(21))
}
val runtimeCache = providers.gradleProperty("robolectricMavenLocal").orElse(".gradle/robolectric")
val mirror = providers.gradleProperty("robolectricRepoUrl").orNull?.takeIf { it.isNotBlank() }

tasks.withType<Test>().configureEach {
    javaLauncher.set(testJdk)
    systemProperty("maven.repo.local", rootProject.file(runtimeCache.get()))
    mirror?.let { systemProperty("robolectric.dependency.repo.url", it) }
}
