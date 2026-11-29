plugins {
    alias(libs.plugins.stikerin.android.feature)
}

android {
    namespace = "com.ikanasinn.stikerin.feature.settings"
}

dependencies {
    testImplementation(project(":core:testing"))
}
