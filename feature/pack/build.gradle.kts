plugins {
    alias(libs.plugins.stikerin.android.feature)
}

android {
    namespace = "com.ikanasinn.stikerin.feature.pack"
}

dependencies {
    implementation(project(":core:whatsapp"))
    implementation(libs.reorderable)
}

dependencies {
    testImplementation(project(":core:testing"))
}
