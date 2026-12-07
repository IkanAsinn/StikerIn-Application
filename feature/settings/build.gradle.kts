plugins {
    alias(libs.plugins.stikerin.android.feature)
}

android {
    namespace = "com.ikanasinn.stikerin.feature.settings"

    defaultConfig {
        // core:sync's manifest (AppAuth's redirect activity) needs it in the merged test manifest.
        manifestPlaceholders["appAuthRedirectScheme"] = "com.ikanasinn.stikerin"
    }
}

dependencies {
    implementation(project(":core:sync"))

    testImplementation(project(":core:testing"))
}
