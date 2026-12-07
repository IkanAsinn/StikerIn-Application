plugins {
    alias(libs.plugins.stikerin.android.library)
    alias(libs.plugins.stikerin.hilt)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.ikanasinn.stikerin.core.sync"

    defaultConfig {
        // AppAuth's redirect activity needs it when this module's manifest is merged on its own
        // (unit tests); the app sets the same value.
        manifestPlaceholders["appAuthRedirectScheme"] = "com.ikanasinn.stikerin"
    }
}

dependencies {
    api(project(":core:data"))
    implementation(project(":core:database"))
    implementation(libs.appauth)
    implementation(libs.okhttp)
    api(libs.androidx.work.runtime)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(project(":core:testing"))
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.turbine)
}
