import org.gradle.api.Plugin
import org.gradle.api.Project

/** A feature module: Android library + Compose + Hilt + type-safe navigation. */
class AndroidFeatureConventionPlugin : Plugin<Project> {
    override fun apply(target: Project): Unit = with(target) {
        pluginManager.apply("stikerin.android.library")
        pluginManager.apply("stikerin.android.compose")
        pluginManager.apply("stikerin.hilt")
        pluginManager.apply("org.jetbrains.kotlin.plugin.serialization")
        listOf(
            ":core:model",
            ":core:designsystem",
            ":core:data",
        ).forEach { dependencies.add("implementation", project(it)) }
        listOf(
            "androidx-lifecycle-runtime-compose",
            "androidx-lifecycle-viewmodel-compose",
            "androidx-navigation-compose",
            "androidx-hilt-lifecycle-viewmodel-compose",
            "kotlinx-serialization-json",
            "androidx-compose-material-icons-extended",
            "coil-compose",
        ).forEach { dependencies.add("implementation", libs.findLibrary(it).get()) }
        dependencies.add("testImplementation", libs.findLibrary("turbine").get())
        dependencies.add("testImplementation", libs.findLibrary("robolectric").get())
        dependencies.add("testImplementation", libs.findLibrary("androidx-compose-ui-test-junit4").get())
        dependencies.add("debugImplementation", libs.findLibrary("androidx-compose-ui-test-manifest").get())
    }
}
