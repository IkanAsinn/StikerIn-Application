plugins {
    alias(libs.plugins.stikerin.android.feature)
}

android {
    namespace = "com.ikanasinn.stikerin.feature.editor"
}

dependencies {
    implementation(project(":core:segmentation"))

    testImplementation(project(":core:testing"))
}
