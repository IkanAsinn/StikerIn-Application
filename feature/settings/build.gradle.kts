plugins {
    alias(libs.plugins.stikerin.android.feature)
}

android {
    namespace = "id.stikerin.feature.settings"
}

dependencies {
    testImplementation(project(":core:testing"))
}
