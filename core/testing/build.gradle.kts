plugins {
    alias(libs.plugins.stikerin.android.library)
}

android {
    namespace = "com.ikanasinn.stikerin.core.testing"
}

dependencies {
    api(project(":core:model"))
    api(project(":core:data"))
    api(project(":core:whatsapp"))
    api(libs.kotlinx.coroutines.test)
    api(libs.junit)
    api(libs.turbine)
}
