plugins {
    alias(libs.plugins.stikerin.android.feature)
}

android {
    namespace = "com.ikanasinn.stikerin.feature.editor"
}

dependencies {
    implementation(project(":core:segmentation"))
    implementation(project(":core:effects"))
    implementation(project(":core:fonts"))
    implementation(libs.reorderable)

    testImplementation(project(":core:testing"))
}
