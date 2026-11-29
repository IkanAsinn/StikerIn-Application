plugins {
    alias(libs.plugins.stikerin.android.feature)
}

android {
    namespace = "id.stikerin.feature.pack"
}

dependencies {
    implementation(project(":core:whatsapp"))
    implementation(libs.reorderable)
}
