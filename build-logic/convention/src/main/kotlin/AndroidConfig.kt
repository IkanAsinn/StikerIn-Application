import com.android.build.api.dsl.CommonExtension
import org.gradle.api.JavaVersion
import org.gradle.api.Project
import org.gradle.api.tasks.testing.Test
import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import org.gradle.api.tasks.testing.logging.TestLogEvent
import java.time.Duration
import org.gradle.api.artifacts.VersionCatalog
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.getByType
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinAndroidProjectExtension

internal object StikerinSdk {
    const val COMPILE = 37

    /** Compose 1.13 requires compiling against 37.1+. */
    const val COMPILE_MINOR = 2
    const val TARGET = 37
    const val MIN = 28
}

private const val TEST_TASK_TIMEOUT_MINUTES = 8L

internal val Project.libs: VersionCatalog
    get() = extensions.getByType<VersionCatalogsExtension>().named("libs")

internal fun Project.configureAndroidCommon(extension: CommonExtension) {
    extension.apply {
        compileSdk {
            version = release(StikerinSdk.COMPILE) { minorApiLevel = StikerinSdk.COMPILE_MINOR }
        }
        defaultConfig.minSdk = StikerinSdk.MIN
        compileOptions.sourceCompatibility = JavaVersion.VERSION_17
        compileOptions.targetCompatibility = JavaVersion.VERSION_17
        testOptions.unitTests.isIncludeAndroidResources = true
        testOptions.unitTests.isReturnDefaultValues = true
    }
    extensions.configure<KotlinAndroidProjectExtension> {
        compilerOptions.jvmTarget.set(JvmTarget.JVM_17)
    }
    dependencies.add("testImplementation", libs.findLibrary("junit").get())
    dependencies.add("testImplementation", libs.findLibrary("truth").get())
    dependencies.add("testImplementation", libs.findLibrary("kotlinx-coroutines-test").get())
    // Modules without tests yet (e.g. :core:database) must not fail the build.
    tasks.withType(Test::class.java).configureEach {
        failOnNoDiscoveredTests.set(false)
        // A module's tests take well under a minute; a deadlocked test must fail the build quickly
        // instead of holding CI until the job times out.
        timeout.set(Duration.ofMinutes(TEST_TASK_TIMEOUT_MINUTES))
        testLogging {
            events(TestLogEvent.FAILED)
            exceptionFormat = TestExceptionFormat.FULL
        }
    }
}
