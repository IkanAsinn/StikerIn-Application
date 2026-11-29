plugins {
    alias(libs.plugins.stikerin.android.feature)
}

android {
    namespace = "com.ikanasinn.stikerin.feature.picker"
}

dependencies {
    testImplementation(project(":core:testing"))
}
