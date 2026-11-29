plugins {
    alias(libs.plugins.stikerin.android.library)
    alias(libs.plugins.stikerin.hilt)
}

android {
    namespace = "com.ikanasinn.stikerin.core.webp"
}

dependencies {
    testImplementation(libs.robolectric)
}
