plugins {
    alias(libs.plugins.stikerin.android.library)
    alias(libs.plugins.stikerin.android.compose)
}

android {
    namespace = "com.ikanasinn.stikerin.core.designsystem"
}

dependencies {
    api(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.emoji2.emojipicker)
    implementation(libs.androidx.core.ktx)
}
