import com.android.build.api.dsl.CommonExtension
import org.gradle.api.Plugin
import org.gradle.api.Project

class AndroidComposeConventionPlugin : Plugin<Project> {
    override fun apply(target: Project): Unit = with(target) {
        pluginManager.apply("org.jetbrains.kotlin.plugin.compose")
        val android = extensions.getByName("android") as CommonExtension
        android.buildFeatures.compose = true
        val bom = dependencies.platform(libs.findLibrary("androidx-compose-bom").get())
        dependencies.add("implementation", bom)
        dependencies.add("testImplementation", bom)
        dependencies.add("implementation", libs.findLibrary("androidx-compose-ui").get())
        dependencies.add("implementation", libs.findLibrary("androidx-compose-ui-graphics").get())
        dependencies.add("implementation", libs.findLibrary("androidx-compose-foundation").get())
        dependencies.add("implementation", libs.findLibrary("androidx-compose-material3").get())
        dependencies.add("implementation", libs.findLibrary("androidx-compose-ui-tooling-preview").get())
        dependencies.add("debugImplementation", libs.findLibrary("androidx-compose-ui-tooling").get())
    }
}
