plugins {
    alias(libs.plugins.stikerin.android.feature)
}

android {
    namespace = "id.stikerin.feature.picker"
}

dependencies {
    testImplementation(project(":core:testing"))
}
