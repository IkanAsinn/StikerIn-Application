plugins {
    alias(libs.plugins.stikerin.android.library)
    alias(libs.plugins.stikerin.hilt)
}

android {
    namespace = "id.stikerin.core.webp"
}

dependencies {
    testImplementation(libs.robolectric)
}
