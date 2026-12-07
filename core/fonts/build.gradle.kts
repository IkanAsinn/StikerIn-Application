plugins {
    alias(libs.plugins.stikerin.android.library)
    alias(libs.plugins.stikerin.hilt)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.ikanasinn.stikerin.core.fonts"
}

dependencies {
    // Inter, the UI font, doubles as the default sticker font.
    implementation(project(":core:designsystem"))
    implementation(project(":core:model"))
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.kotlinx.coroutines.test)
}
