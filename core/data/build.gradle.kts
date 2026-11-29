plugins {
    alias(libs.plugins.stikerin.android.library)
    alias(libs.plugins.stikerin.hilt)
}

android {
    namespace = "com.ikanasinn.stikerin.core.data"
}

dependencies {
    api(project(":core:model"))
    api(project(":core:webp"))
    api(project(":core:segmentation"))
    api(project(":core:effects"))
    api(project(":core:fonts"))
    api(project(":core:media"))
    implementation(project(":core:database"))
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.turbine)
}
