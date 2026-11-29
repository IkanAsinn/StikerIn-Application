plugins {
    alias(libs.plugins.stikerin.android.library)
}

android {
    namespace = "com.ikanasinn.stikerin.core.effects"
}

dependencies {
    api(project(":core:model"))

    testImplementation(libs.robolectric)
}
