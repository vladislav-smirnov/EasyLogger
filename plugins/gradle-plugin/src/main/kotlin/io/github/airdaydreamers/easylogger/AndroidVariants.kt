package io.github.airdaydreamers.easylogger

import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import org.gradle.api.Project

internal fun registerDebugVariants(project: Project, names: MutableSet<String>) {
    val components = project.extensions.getByType(ApplicationAndroidComponentsExtension::class.java)
    components.onVariants(components.selector().withBuildType("debug")) { variant ->
        // Built-in Kotlin uses the component name for its compilation. Tests are separate components.
        names.add(variant.name)
    }
}
