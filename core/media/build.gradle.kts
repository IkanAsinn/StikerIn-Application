plugins {
    alias(libs.plugins.stikerin.android.library)
}

android {
    namespace = "com.ikanasinn.stikerin.core.media"
}

dependencies {
    testImplementation(libs.robolectric)
}
