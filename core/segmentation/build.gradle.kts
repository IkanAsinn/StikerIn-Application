plugins {
    alias(libs.plugins.stikerin.android.library)
    alias(libs.plugins.stikerin.hilt)
}

android {
    namespace = "com.ikanasinn.stikerin.core.segmentation"
}

dependencies {
    implementation(libs.mlkit.subject.segmentation)
    implementation(libs.play.services.base)
    implementation(libs.kotlinx.coroutines.play.services)

    testImplementation(libs.robolectric)
}
